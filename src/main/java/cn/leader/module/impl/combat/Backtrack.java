package cn.leader.module.impl.combat;

import cn.leader.event.base.annotation.EventPriority;
import cn.leader.event.base.annotation.EventTarget;
import cn.leader.event.impl.Render3DEvent;
import cn.leader.event.impl.TickEvent;
import cn.leader.event.impl.UpdateEvent;
import cn.leader.event.impl.WorldEvent;
import cn.leader.module.Category;
import cn.leader.module.Module;
import cn.leader.module.value.impl.BoolValue;
import cn.leader.module.value.impl.ColorValue;
import cn.leader.module.value.impl.NumberValue;
import cn.leader.module.impl.visual.HUD;
import cn.leader.util.player.EntityUtil;
import cn.leader.util.render.BacktrackBoxRenderer;
import cn.leader.util.render.MonolithTheme;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.*;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

import java.awt.Color;

/** Selectively delays the target's movement; all state and packet replay stay on the client thread. */
public final class Backtrack extends Module {
    private final NumberValue delay = new NumberValue("Delay", 200, 0, 500, 10);
    private final BoolValue adaptiveDelay = new BoolValue("Adaptive Delay", true);
    private final NumberValue distanceMin = new NumberValue("Distance Min", 2, 0, 6, 0.1F);
    private final NumberValue distanceMax = new NumberValue("Distance Max", 3.5F, 0, 6, 0.1F);
    private final NumberValue cooldown = new NumberValue("Cooldown", 100, 0, 1000, 10);
    private final NumberValue fov = new NumberValue("FOV", 180, 10, 360, 5);
    private final BoolValue teams = new BoolValue("Teams", true);
    private final BoolValue weaponOnly = new BoolValue("Weapon Only", false);
    private final BoolValue onlyHittable = new BoolValue("Only Hittable", false);
    private final BoolValue flushOnDamage = new BoolValue("Flush On Damage", true);
    private final BoolValue render = new BoolValue("Render", true);
    private final BoolValue themeColor = new BoolValue("Theme Color", false, render::getValue);
    private final ColorValue color = new ColorValue("Box Color", new Color(0x13F5FF),
            () -> render.getValue() && !themeColor.getValue());
    private final NumberValue opacity = new NumberValue("Box Opacity", 0.22F, 0.05F, 1F, 0.01F, render::getValue);
    private final NumberValue glow = new NumberValue("Glow", 0.75F, 0F, 1F, 0.05F, render::getValue);
    private final NumberValue lineWidth = new NumberValue("Line Width", 1F, 0.5F, 3F, 0.1F,
            () -> render.getValue() && glow.getValue() > 0F);
    private final BoolValue throughWalls = new BoolValue("Through Walls", false, render::getValue);
    private final AuraTeams allies = new AuraTeams();

    private Player target;
    private ClientLevel level;
    private ClientPacketListener listener;
    private BacktrackWindow<Packet<?>> window;
    private boolean replaying;
    private boolean delayedPosition;
    private long nextStart;

    public Backtrack() {
        super("Backtrack", Category.Combat);
        setDescription("Delay retreating enemies and show their latest server hitbox");
    }

    @Override
    public void onEnable() {
        discard();
        nextStart = 0;
    }

    @Override
    public void onDisable() {
        stop(true);
    }

    @EventTarget
    public void onWorld(WorldEvent event) {
        // setLevel fires before Minecraft swaps levels. Never replay into a leaving world.
        discard();
        nextStart = 0;
    }

    @EventTarget
    @EventPriority(0)
    public void onTick(TickEvent event) {
        if (!ready()) {
            stop(sameSession());
            return;
        }
        // Correct a reversed position before validity checks discard its tracking state.
        maintain();
        Player selected = selectTarget();
        if (selected != target) {
            stop(sameSession());
            if (selected != null) {
                target = selected;
                level = mc.level;
                listener = mc.getConnection();
                window = new BacktrackWindow<>(target.getPositionCodec().getBase(), serverPosition(target));
            }
        }
    }

    @EventTarget
    public void onRender(Render3DEvent event) {
        // Deadlines are serviced every frame too, avoiding tick-quantized delays at low TPS.
        maintain();
    }

    @EventTarget
    @EventPriority(-100)
    public void onUpdate(UpdateEvent event) {
        // Local movement can reverse the distance advantage without another enemy packet.
        // Service that change before KillAura chooses a target or aims at its delayed box.
        maintain();
    }

    /** Called at the actual client handler HEAD, after vanilla has dispatched onto the main thread. */
    public boolean intercept(Packet<?> packet) {
        if (!isEnabled() || replaying || target == null || window == null) return false;
        if (!sameSession()) {
            discard();
            return false;
        }
        if (packet instanceof ClientboundRespawnPacket) {
            discard();
            return false;
        }
        if (packet instanceof ClientboundPlayerPositionPacket) {
            stop(true);
            return false;
        }
        if (packet instanceof ClientboundRemoveEntitiesPacket removed && removed.getEntityIds().contains(target.getId())) {
            stop(true);
            return false;
        }
        if (packet instanceof ClientboundTeleportEntityPacket teleport && teleport.id() == target.getId()) {
            // Let vanilla resolve relative flags and interpolation after replaying older moves.
            // Its teleport handler deliberately does not reset the relative-movement codec.
            flush();
            replay(packet);
            if (window != null && target != null && sameSession()) {
                window.teleport(serverPosition(target));
                finishWindow();
            }
            return true;
        }
        if (damagesSelf(packet)) {
            flush();
            return false;
        }
        if (packet instanceof ClientboundEntityEventPacket status && status.getEntity(level) == target
                && status.getEventId() == 3) {
            stop(true);
            return false;
        }
        if (packet instanceof ClientboundSetEntityDataPacket data && data.id() == target.getId()) {
            // Pose/dimension metadata must not overtake the old position history.
            flush();
            return false;
        }
        boolean relative = packet instanceof ClientboundMoveEntityPacket move && move.getEntity(level) == target;
        boolean absolute = packet instanceof ClientboundEntityPositionSyncPacket sync && sync.id() == target.getId();
        if (!relative && !absolute) return false;
        if (!ready()) {
            stop(true);
            return false;
        }

        Vec3 previous = window.position();
        boolean moves = absolute || ((ClientboundMoveEntityPacket) packet).hasPosition();
        if (absolute) window.sync(((ClientboundEntityPositionSyncPacket) packet).values().position());
        else if (moves) {
            var move = (ClientboundMoveEntityPacket) packet;
            window.move(move.getXa(), move.getYa(), move.getZa());
        }
        if (!moves) {
            if (window.isEmpty()) return false;
            return enqueue(packet, System.nanoTime());
        }

        Vec3 server = window.position();
        Vec3 eye = mc.player.getEyePosition();
        AABB clientBox = target.getBoundingBox();
        double visibleDistance = BacktrackWindow.distance(eye, clientBox);
        double oldDistance = BacktrackWindow.distance(eye, BacktrackWindow.boxAt(clientBox, target.position(), previous));
        double realDistance = BacktrackWindow.distance(eye, realBox());
        if (delayedPosition && shouldCatchUp(visibleDistance, oldDistance, realDistance)) {
            // Replay the current approach too, then cancel the interpolation left by replay.
            // Passing it to vanilla afterwards would start another three-tick interpolation.
            flush();
            replay(packet);
            catchUp();
            return true;
        }
        if (!valid(target)) {
            stop(true);
            return false;
        }
        boolean holding = !window.isEmpty();
        long now = System.nanoTime();
        boolean useful = server.distanceToSqr(previous) <= 64.0
                && BacktrackWindow.useful(visibleDistance, oldDistance, realDistance,
                distanceMin.getValue(), distanceMax.getValue(), mc.player.entityInteractionRange(), holding);
        if (!useful || delay.getValue() <= 0 || !holding && now < nextStart) {
            flush();
            return false;
        }
        return enqueue(packet, now);
    }

    private boolean damagesSelf(Packet<?> packet) {
        if (!flushOnDamage.getValue()) return false;
        return packet instanceof ClientboundDamageEventPacket damage && damage.entityId() == mc.player.getId()
                || packet instanceof ClientboundSetEntityMotionPacket motion && motion.id() == mc.player.getId()
                || packet instanceof ClientboundSetHealthPacket health && health.getHealth() < mc.player.getHealth()
                || packet instanceof ClientboundExplodePacket;
    }

    private boolean enqueue(Packet<?> packet, long now) {
        double advantage = BacktrackWindow.distance(mc.player.getEyePosition(), realBox())
                - BacktrackWindow.distance(mc.player.getEyePosition(), target.getBoundingBox());
        long nanos = BacktrackWindow.delayNanos(delay.getValue(), advantage, adaptiveDelay.getValue());
        if (!window.offer(packet, now, nanos)) {
            flush();
            return false;
        }
        delayedPosition = true;
        setSuffix(window.size() + " pkts");
        return true;
    }

    private void maintain() {
        if (target == null || window == null) return;
        if (!sameSession()) {
            discard();
            return;
        }
        double visible = BacktrackWindow.distance(mc.player.getEyePosition(), target.getBoundingBox());
        double actual = BacktrackWindow.distance(mc.player.getEyePosition(), realBox());
        if (delayedPosition && shouldCatchUp(visible, actual, actual)) {
            flush();
            catchUp();
        }
        if (!ready() || !valid(target)) {
            stop(true);
            return;
        }
        if (window.isEmpty()) {
            if (!target.isInterpolating()) delayedPosition = false;
            return;
        }
        if (!BacktrackWindow.useful(visible, actual, actual, distanceMin.getValue(), distanceMax.getValue(),
                mc.player.entityInteractionRange(), true)) {
            flush();
            return;
        }
        window.release(System.nanoTime(), (long) (delay.getValue() * 1_000_000), this::replay);
        if (window.isEmpty()) finishWindow();
        else setSuffix(window.size() + " pkts");
    }

    private boolean ready() {
        if (mc.player == null || mc.level == null || mc.getConnection() == null || mc.gameMode == null
                || !mc.player.isAlive() || mc.player.isSpectator() || mc.gui.screen() != null) return false;
        var held = mc.player.getMainHandItem();
        return !weaponOnly.getValue() || held.is(ItemTags.SWORDS) || held.is(ItemTags.AXES)
                || held.is(ItemTags.SPEARS) || held.is(Items.MACE) || held.is(Items.TRIDENT);
    }

    private boolean sameSession() {
        return listener != null && listener == mc.getConnection() && level == mc.level && mc.player != null
                && listener.getConnection().isConnected();
    }

    private boolean valid(Player player) {
        if (player == mc.player || player.level() != mc.level || player.isRemoved() || player.isPassenger()
                || !EntityUtil.isSelected(player) || !mc.player.hasLineOfSight(player)
                || teams.getValue() && allies.friendly(player) || onlyHittable.getValue() && player.hurtTime > 8) return false;
        double scan = Math.max(distanceMin.getValue(), distanceMax.getValue()) + 2;
        AABB box = player == target && window != null ? realBox() : player.getBoundingBox();
        if (BacktrackWindow.distance(mc.player.getEyePosition(), box) > scan) return false;
        Vec3 direction = box.getCenter().subtract(mc.player.getEyePosition());
        double yaw = Math.toDegrees(Math.atan2(-direction.x, direction.z));
        double difference = Math.abs(net.minecraft.util.Mth.wrapDegrees(yaw - mc.player.getYRot()));
        return difference <= fov.getValue() * 0.5;
    }

    private Player selectTarget() {
        var aura = getModule(KillAura.class);
        if (aura.isEnabled() && aura.getTarget() instanceof Player player && valid(player)) return player;
        if (mc.hitResult instanceof EntityHitResult hit && hit.getEntity() instanceof Player player && valid(player)) return player;
        // Keep an eligible target to avoid flushing history every time two players cross.
        if (target != null && valid(target)) return target;
        Player best = null;
        double nearest = Double.POSITIVE_INFINITY;
        for (Player player : mc.level.players()) {
            if (!valid(player)) continue;
            double distance = BacktrackWindow.distance(mc.player.getEyePosition(), player.getBoundingBox());
            if (distance < nearest) {
                nearest = distance;
                best = player;
            }
        }
        return best;
    }

    private AABB realBox() {
        return BacktrackWindow.boxAt(target.getBoundingBox(), target.position(), window.position());
    }

    private boolean shouldCatchUp(double visible, double previous, double server) {
        Vec3 observer = mc.player.position();
        return BacktrackWindow.shouldCatchUp(visible, previous, server,
                observer.distanceToSqr(target.position()), observer.distanceToSqr(window.position()));
    }

    private void catchUp() {
        if (!sameSession() || target == null || window == null) return;
        var interpolation = target.getInterpolation();
        boolean active = interpolation != null && interpolation.hasActiveInterpolation();
        float yaw = active ? interpolation.yRot() : target.getYRot();
        float pitch = active ? interpolation.xRot() : target.getXRot();
        if (interpolation != null) interpolation.cancel();
        // snapTo resets render history and the AABB, but preserves vanilla's packet codec.
        target.snapTo(window.position(), yaw, pitch);
        delayedPosition = false;
        finishWindow();
    }

    private static Vec3 serverPosition(Player player) {
        var interpolation = player.getInterpolation();
        return interpolation != null && interpolation.hasActiveInterpolation()
                ? interpolation.position() : player.position();
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private void replay(Packet<?> packet) {
        if (!sameSession()) return;
        boolean previous = replaying;
        replaying = true;
        try {
            ((Packet) packet).handle(listener);
        } finally {
            replaying = previous;
        }
    }

    private void flush() {
        if (window == null || window.isEmpty()) return;
        window.flush(this::replay);
        finishWindow();
    }

    private void finishWindow() {
        nextStart = System.nanoTime() + (long) (cooldown.getValue() * 1_000_000);
        setSuffix("");
    }

    private void stop(boolean apply) {
        if (apply) flush();
        discard();
    }

    private void discard() {
        if (window != null) window.clear();
        target = null;
        level = null;
        listener = null;
        window = null;
        delayedPosition = false;
        setSuffix("");
    }

    public void submit(LevelRenderContext context) {
        if (!render.getValue() || target == null || window == null || !sameSession()) return;
        int tint = themeColor.getValue()
                ? (MonolithTheme.active() ? MonolithTheme.OUTLINE : getModule(HUD.class).getColor())
                : color.getValue().getRGB();
        BacktrackBoxRenderer.submit(context, realBox(), tint, opacity.getValue(), glow.getValue(),
                lineWidth.getValue(), throughWalls.getValue());
    }
}
