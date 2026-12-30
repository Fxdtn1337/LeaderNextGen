package cn.leader.module.impl.combat;

import cn.injection.accessor.LivingEntityAccessor;
import cn.leader.Client;
import cn.leader.event.base.annotation.EventPriority;
import cn.leader.event.base.annotation.EventTarget;
import cn.leader.event.impl.MoveInputEvent;
import cn.leader.event.impl.MotionEvent;
import cn.leader.event.impl.PacketEvent;
import cn.leader.event.impl.UpdateEvent;
import cn.leader.event.impl.WorldEvent;
import cn.leader.manager.RotationManager;
import cn.leader.manager.rotation.Priority;
import cn.leader.manager.rotation.SmoothMode;
import cn.leader.manager.movement.MovementCorrection;
import cn.leader.module.Category;
import cn.leader.module.Module;
import cn.leader.module.impl.movement.speed.DashSession;
import cn.leader.module.impl.movement.NoSlow;
import cn.leader.module.impl.movement.Scaffold;
import cn.leader.module.value.impl.BoolValue;
import cn.leader.module.value.impl.ModeValue;
import cn.leader.module.value.impl.NumberValue;
import cn.leader.util.network.ActionWindow;
import cn.leader.util.network.GuardBlink;
import cn.leader.util.network.IncomingPacketGate;
import cn.leader.util.player.AimUtil;
import cn.leader.util.player.EntityUtil;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundDisconnectPacket;
import net.minecraft.network.protocol.game.*;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

public class Velocity extends Module implements IncomingPacketGate.Interceptor {
    private static final int INPUT_RECOVERY_TICKS = 3;
    private static final int COUNTER_TICKS = 6;
    private static final int AIR_BRAKE_TICKS = 12;
    private static final double COUNTER_STOP = 0.016D;
    private static final int SPRINT_JUMP_TICKS = 12;
    private static final double MIN_INPUT_KNOCKBACK = 0.085D;
    private static final double MIN_REMAINING_KNOCKBACK = 0.055D;
    private static final double RESPONSE_RANGE = 6.0D;

    private final ModeValue mode = new ModeValue("Mode", "Jump Reset", "Modify", "Jump Reset", "Hypixel", "Grim", "Delay");
    private final BoolValue syncGuard = new BoolValue("Sync Auto Block", true, () -> mode.is("Grim"));
    private final BoolValue counterHit = new BoolValue("Counter Hit", true, () -> mode.is("Grim"));
    private final BoolValue groundContact = new BoolValue("Ground Contact", true, () -> mode.is("Grim"));
    private final BoolValue landingSprint = new BoolValue("Landing Sprint", true, () -> mode.is("Grim"));

    private final NumberValue horizontal = new NumberValue("Horizontal", 0, 0, 100, 1,
            () -> this.mode.is("Modify"));
    private final NumberValue vertical = new NumberValue("Vertical", 0, 0, 100, 1,
            () -> this.mode.is("Modify"));
    private final NumberValue delayApply = new NumberValue("Apply Delay", 0, 0, 20, 1,
            () -> this.mode.is("Modify"));
    private final NumberValue chance = new NumberValue("Chance", 100, 0, 100, 1,
            () -> this.mode.is("Modify"));

    private final NumberValue pauseOnFlag = new NumberValue("Pause On Flag", 0, 0, 20, 1);
    private final BoolValue rangeCheck = new BoolValue("Range Check", true, () -> !this.mode.is("Modify"));
    private final BoolValue onlySprinting = new BoolValue("Only Sprinting", true,
            () -> this.mode.is("Jump Reset"));
    private final BoolValue minimizeVertical = new BoolValue("Minimize vertical", false);
    private final NumberValue verticalRetain = new NumberValue("Vertical Retain", 80, 0, 100, 1,
            () -> mode.is("Hypixel") && minimizeVertical.getValue() && localPhysics());
    private final BoolValue counterMove = new BoolValue("Counter Move", true,
            () -> this.mode.is("Jump Reset"));

    private final BoolValue delay = new BoolValue("Delay", true, () -> this.mode.is("Hypixel"));
    private final BoolValue airPush = new BoolValue("Air Push", false, this::supportsPush);
    private final BoolValue reverse = new BoolValue("Reverse", false, this::supportsPush);
    private final BoolValue airBrake = new BoolValue("Air Brake", true, () -> mode.is("Hypixel"));
    private final NumberValue airRetain = new NumberValue("Air Horizontal Retain", 85, 0, 100, 1,
            () -> mode.is("Hypixel") && airBrake.getValue() && localPhysics());
    private final NumberValue reversePercent = new NumberValue("Reverse Percent", -100, -100, 0, 1,
            () -> supportsPush() && reverse.getValue());
    private final NumberValue reverseTicks = new NumberValue("Reverse Ticks", 16, 1, 20, 1,
            () -> supportsPush() && reverse.getValue());
    private final BoolValue minimize = new BoolValue("Minimize", true, () -> supportsPush() && reverse.getValue());
    private final NumberValue delayTicks = new NumberValue("DelayTicks", 3, 0, 20, 1,
            () -> this.mode.is("Hypixel") && delay.getValue());
    private final BoolValue pushForward = new BoolValue("Push Forward", false,
            () -> this.mode.is("Hypixel"));
    private final NumberValue pushTicks = new NumberValue("Push Ticks", 3, 1, 5, 1,
            () -> this.mode.is("Hypixel") && pushForward.getValue());
    private final BoolValue extraAttack = new BoolValue("Extra Attack", false,
            () -> this.mode.is("Hypixel"));
    private final NumberValue attackCounts = new NumberValue("Attack Counts", 1, 1, 5, 1,
            () -> this.mode.is("Hypixel") && extraAttack.getValue());

    private final NumberValue delayModeTicks = new NumberValue("Delay Ticks", 3, 1, 5, 1,
            () -> this.mode.is("Delay"));
    private final BoolValue delayModeJump = new BoolValue("Jump Reset", false,
            () -> this.mode.is("Delay"));
    private final BoolValue releaseOnGround = new BoolValue("Release On Ground", true,
            () -> this.mode.is("Delay") || this.mode.is("Hypixel"));

    private final ArrayDeque<Packet<ClientGamePacketListener>> heldPackets = new ArrayDeque<>();
    private final Object holdLock = new Object();
    private final HypixelBuffer buffer = new HypixelBuffer();
    private final HypixelBuffer followUp = new HypixelBuffer();
    private volatile boolean bufferAllowed;
    private volatile boolean localBuffer;
    private record HypixelImpulse(Vec3 motion, Vec3 before, boolean explosion) {}
    private HypixelImpulse hypixelImpulse;
    private int hypixelDamageTick = -1;
    private int consumedHurtUntil = -1;

    private volatile GroundContact.Plan landing;
    private final GroundContact contact = new GroundContact();
    private boolean aligning;

    private volatile Vec3 pendingVelocity;
    private volatile int pendingTicks;
    private volatile int pause;
    private volatile long localDamageAt;
    private volatile boolean environmentalDamage;
    private int environmentalUntil = -1;
    private volatile boolean nearbyForMotion;

    private volatile boolean holding;
    private long holdUntil;
    private long lagTime;
    private float knockbackYaw;
    private volatile int attackQueue;
    private int extraAttackDeadline;
    private volatile boolean extraAttackThisTick;
    private final AirPushWindow pushWindow = new AirPushWindow();
    private LocalPlayer pushPlayer;
    private boolean pushGrim;
    private ServerboundAttackPacket pushRequest;
    private boolean pushAccepted;
    private boolean wasSprinting;
    private boolean sprintAtUpdate;
    private int sprintQueue;
    private boolean jumpPending;
    private int hypixelJumpUntil = -1;
    private boolean replaying;
    private InputKnockback inputKnockback;
    private final SprintRecovery impact = new SprintRecovery();
    private LocalPlayer impactPlayer;
    private Vec3 impactDirection;
    private int counterJump = -1;
    private int previousHit = -1;
    private boolean rapid;

    private record InputKnockback(LocalPlayer player, int tick, Vec3 direction, int steps, boolean jumped,
                                  boolean sprintingAtHit) {}

    public Velocity() {
        super("Velocity", Category.Combat);
        setDescription("Reduces knockback");
    }

    @Override
    public void onEnable() {
        clearHold();
        this.pendingVelocity = null;
        this.pendingTicks = 0;
        this.pause = 0;
        this.localDamageAt = 0L;
        this.environmentalDamage = false;
        resetResponse();
        this.replaying = false;
        updateMotionRange();
        IncomingPacketGate.add(this);
    }

    @Override
    public void onDisable() {
        IncomingPacketGate.remove(this);
        releaseHeld();
        clearExtraAttacks();
        this.pendingVelocity = null;
        this.pendingTicks = 0;
        this.localDamageAt = 0L;
        this.environmentalDamage = false;
        resetResponse();
        this.replaying = false;
        resetAirPush();
    }

    @EventTarget
    public void onPacket(PacketEvent event) {
        if (DashSession.controlsMotion()) return;
        LocalPlayer player = mc.player;
        if (player == null || event.getType() != PacketEvent.Type.Received || event.isCancelled()) return;

        Packet<?> packet = event.getPacket();
        if (isPositionReset(packet) || isSessionReset(packet)) {
            resetResponse();
            return;
        }
        // Observe damage in game-thread delivery order, including a delayed batch. A fall can
        // arrive after its motion packet, or while the previous jump/turn is still pending.
        if (packet instanceof ClientboundDamageEventPacket damage && damage.entityId() == player.getId()) {
            this.environmentalUntil = isEnvironmentalDamage(damage) ? player.tickCount + 5 : -1;
            if (this.environmentalUntil >= 0) {
                hypixelDamageTick = -1;
                consumedHurtUntil = player.tickCount + 10;
                clearResponse();
            } else if (mode.is("Hypixel")) {
                hypixelDamageTick = player.tickCount;
            } else if ((!this.replaying || aligning) && mode.is("Grim")) {
                bindImpact(player);
                impact.damage(player.tickCount);
                int interval = player.tickCount - previousHit;
                if (interval > 0) rapid = previousHit >= 0 && interval < SPRINT_JUMP_TICKS;
                previousHit = player.tickCount;
            }
            return;
        }
        if (mode.is("Hypixel")) {
            // Direct and replayed packets arrive here in game-thread delivery order.
            if (packet instanceof ClientboundSetEntityMotionPacket motion && motion.id() == player.getId()) {
                // Consecutive absolute motion packets replace each other before the next physics step.
                Vec3 before = hypixelImpulse == null || hypixelImpulse.explosion()
                        ? player.getDeltaMovement() : hypixelImpulse.before();
                hypixelImpulse = new HypixelImpulse(motion.movement(), before, false);
            } else if (packet instanceof ClientboundExplodePacket explosion && explosion.playerKnockback().isPresent()) {
                hypixelImpulse = new HypixelImpulse(explosion.playerKnockback().orElseThrow(), player.getDeltaMovement(), true);
            }
            return;
        }
        if ((this.replaying && !aligning) || (!this.mode.is("Jump Reset") && !mode.is("Grim"))) return;
        if (!(packet instanceof ClientboundSetEntityMotionPacket motion) || motion.id() != player.getId()) return;

        Vec3 movement = motion.movement();
        double speed = Math.hypot(movement.x, movement.z);
        if (mode.is("Grim")) {
            bindImpact(player);
            if (!Double.isFinite(speed) || speed < MIN_INPUT_KNOCKBACK || !canCounter(player)) {
                clearImpact();
                return;
            }
            // Match either delivery order, including the source-less legacy damage event.
            impactDirection = new Vec3(movement.x / speed, 0D, movement.z / speed);
            impact.motion(player.tickCount, player.hurtTime);
            armPush(player, movement, true);
            return;
        }
        if (this.pause > 0 || !Double.isFinite(speed) || speed < MIN_INPUT_KNOCKBACK || !canRespond()) {
            this.inputKnockback = null;
            return;
        }
        Vec3 direction = new Vec3(movement.x / speed, 0D, movement.z / speed);
        this.inputKnockback = new InputKnockback(player, player.tickCount, direction, 0, false,
                player.isSprinting() || this.sprintAtUpdate);
    }

    @Override
    public boolean shouldHold(Packet<?> packet) {
        if (DashSession.controlsMotion()) return false;
        if (mode.is("Grim") || contact.active()) return waitForContact(packet);
        if (mc.player == null || mc.player.isDeadOrDying()) {
            if (holding && mode.is("Hypixel")) return holdBuffer(packet);
            return false;
        }

        if (packet instanceof ClientboundDamageEventPacket damage
                && damage.entityId() == mc.player.getId()) {
            this.localDamageAt = System.currentTimeMillis();
            this.environmentalDamage = isEnvironmentalDamage(damage);
        }

        if (packet instanceof ClientboundPlayerPositionPacket) {
            this.pause = this.pauseOnFlag.getValue().intValue();
            this.lagTime = System.currentTimeMillis();
        }
        if (this.mode.is("Hypixel")) return holdBuffer(packet);
        if (this.pause > 0) return false;

        if (this.mode.is("Delay")) return holdDelay(packet);
        if (this.mode.is("Modify")) return dropModified(packet);
        return false;
    }

    @EventTarget
    public void onLanding(MotionEvent event) {
        if (!event.isPost()) return;
        landing = null;
        LocalPlayer p = mc.player;
        if (!mode.is("Grim") || !groundContact.getValue() || contact.active() || p == null
                || p != impactPlayer || impactDirection == null || previousHit < 0 || p.tickCount - previousHit > 14
                || p.onGround() || p.isNoGravity() || p.horizontalCollision || !canCounter(p)
                || p.hasEffect(MobEffects.SLOW_FALLING) || p.hasEffect(MobEffects.LEVITATION)) return;
        double modifier = p.getAttributeValue(Attributes.AIR_DRAG_MODIFIER);
        // Blink recovery can begin with the first counter-jump. The existing
        // GroundContact deadline still applies.
        boolean combo = counterJump >= 0 && p.tickCount - counterJump <= SPRINT_JUMP_TICKS
                && (rapid || blinkRecoveryEnabled() && getModule(KillAura.class).ownsFullAutoBlock());
        int steps = GroundContact.predict(p.getDeltaMovement(), p.getGravity(), modifier, combo, offset ->
                mc.level.getBlockCollisions(p, p.getBoundingBox().move(offset)).iterator().hasNext());
        if (steps > 0) landing = new GroundContact.Plan(p.getId(), steps, System.nanoTime());
    }

    private boolean waitForContact(Packet<?> packet) {
        synchronized (holdLock) {
            if (isSessionReset(packet)) {
                landing = null;
                if (contact.active()) clearHold();
                return false;
            }
            if (isPositionReset(packet) || packet instanceof ClientboundExplodePacket) {
                landing = null;
                if (packet instanceof ClientboundPlayerPositionPacket) pause = pauseOnFlag.getValue().intValue();
                contact.interrupt();
            }
            // Preserve delivery order and never restart the deadline for another hit.
            if (contact.active()) {
                if ((packet instanceof ClientboundSetEntityMotionPacket m && contact.matches(m.id()))
                        || heldPackets.size() >= 128) contact.interrupt();
                return hold(packet);
            }
            GroundContact.Plan plan = landing;
            if (plan == null || holding || pause > 0 || !groundContact.getValue()) return false;
            if (packet instanceof ClientboundDamageEventPacket d && d.entityId() == plan.id()
                    && isEnvironmentalDamage(d)) landing = null;
            if (!(packet instanceof ClientboundSetEntityMotionPacket m) || m.id() != plan.id()) return false;
            landing = null;
            if (!contact.begin(plan, m.movement(), System.nanoTime())) return false;
            holding = true;
            return hold(packet);
        }
    }

    private void applyOnContact(UpdateEvent event) {
        synchronized (holdLock) {
            if (!contact.active()) return;
            boolean valid = mode.is("Grim") && groundContact.getValue() && !event.isCancelled()
                    && impactPlayer == mc.player && contact.matches(mc.player.getId()) && canCounter(mc.player);
            if (!contact.due(mc.player.onGround(), valid, System.nanoTime())) return;
            aligning = valid;
        }
        try {
            releaseHeld();
        } finally {
            aligning = false;
        }
    }

    private boolean holdDelay(Packet<?> packet) {
        synchronized (this.holdLock) {
            if (isSessionReset(packet)) {
                clearHold();
                return false;
            }

            if (this.holding) {
                if (isPositionReset(packet) && this.pauseOnFlag.getValue().intValue() > 0) {
                    releaseNextTick();
                } else if (isKnockback(packet)) {
                    startHold(this.delayModeTicks.getValue().intValue());
                }
                return hold(packet);
            }

            if (isKnockback(packet)) {
                startHold(this.delayModeTicks.getValue().intValue());
                return hold(packet);
            }
            return false;
        }
    }

    private boolean holdBuffer(Packet<?> packet) {
        synchronized (this.holdLock) {
            if (isSessionReset(packet)) {
                clearHold();
                return false;
            }

            boolean interrupt = isPositionReset(packet) || packet instanceof ClientboundExplodePacket;
            if (interrupt) {
                this.lagTime = System.currentTimeMillis();
            }

            if (this.holding) {
                if (interrupt) releaseNextTick();
                return hold(packet);
            }

            // On a network connection, keep the original delivery order. Only
            // optional follow-up actions wait for sprint or ground contact.
            if (!localBuffer || !bufferAllowed || pause > 0 || !delay.getValue() || delayTicks.getValue() <= 0
                    || !(packet instanceof ClientboundSetEntityMotionPacket motion)
                    || !HypixelBuffer.qualifyingHit(motion.movement()) || !isKnockback(packet)) return false;
            holding = true;
            buffer.start(delayTicks.getValue().intValue());
            return hold(packet);
        }
    }

    private boolean dropModified(Packet<?> packet) {
        if (!(packet instanceof ClientboundSetEntityMotionPacket motion)) return false;
        if (!isKnockback(motion)) return false;
        if (!rollChance()) return false;

        Vec3 movement = motion.movement();
        this.pendingVelocity = new Vec3(
                movement.x * percent(this.horizontal),
                movement.y * percent(this.vertical),
                movement.z * percent(this.horizontal));
        this.pendingTicks = Math.max(1, this.delayApply.getValue().intValue());
        return true;
    }

    @SuppressWarnings("unchecked")
    private boolean hold(Packet<?> packet) {
        this.heldPackets.add((Packet<ClientGamePacketListener>) packet);
        if (this.heldPackets.size() > 256) {
            releaseNextTick();
        }
        return true;
    }

    private void startHold(int ticks) {
        long deadline = System.currentTimeMillis() + Math.max(0, ticks) * 50L;
        this.holding = true;
        if (deadline > this.holdUntil) {
            this.holdUntil = deadline;
        }
    }

    private void releaseNextTick() {
        buffer.clear();
        this.holdUntil = System.currentTimeMillis();
    }

    @EventTarget
    @EventPriority(20)
    public void onUpdate(UpdateEvent event) {
        if (DashSession.controlsMotion()) {
            if (holding || contact.active()) releaseHeld();
            pendingVelocity = null;
            pendingTicks = 0;
            resetResponse();
            resetAirPush();
            return;
        }
        beginExtraAttackTick();
        if (!this.mode.is("Hypixel")) {
            hypixelImpulse = null;
            followUp.clear();
            hypixelDamageTick = consumedHurtUntil = -1;
            this.hypixelJumpUntil = -1;
            this.sprintQueue = 0;
        }
        if (mc.player == null) {
            if (contact.active() || holding) clearHold();
            clearExtraAttacks();
            resetAirPush();
            resetResponse();
            return;
        }

        if (!mode.is("Grim")) landing = null;
        if (contact.active()) applyOnContact(event);
        if (mc.player == null || mc.level == null) {
            resetResponse();
            return;
        }
        updateMotionRange();
        this.wasSprinting = this.sprintAtUpdate;
        this.sprintAtUpdate = mc.player.isSprinting();
        if (this.pause > 0) this.pause--;
        if (pushPlayer != null && (event.isCancelled() || !validPush())) clearPush();

        if (impactPlayer != null) {
            if (!mode.is("Grim") || event.isCancelled() || impactPlayer != mc.player
                    || !canCounter(impactPlayer) || (previousHit >= 0 && mc.player.tickCount - previousHit > 20)) {
                clearImpact();
            } else {
                impact.combatTick(impactPlayer.tickCount);
            }
        }
        if (this.mode.is("Jump Reset") || mode.is("Grim")) {
            if (mode.is("Grim")) inputKnockback = null;
            releaseHeldUnlessWaiting();
            this.pendingVelocity = null;
            this.pendingTicks = 0;
            this.jumpPending = false;
            this.sprintQueue = 0;
            return;
        }

        this.inputKnockback = null;
        releaseHold();

        if (this.mode.is("Hypixel")) {
            if (holding || event.isCancelled()) {
                clearResponse();
                clearExtraAttacks();
                return;
            }
            if (hypixelImpulse != null) armHypixelResponse(hypixelImpulse);
            if (followUp.waiting()) {
                if (!canCounter(mc.player)) followUp.clear();
                else if (responseDue(followUp)) queueFollowUp(mc.player);
            }
            if (this.attackQueue > 0 && !withinExtraAttackRange(killAuraTarget())) clearExtraAttacks();
            applyPushRotation();
        }

        if (this.pendingVelocity != null) {
            if (--this.pendingTicks <= 0) {
                apply(this.pendingVelocity);
                this.pendingVelocity = null;
            }
        }
    }

    private boolean responseDue(HypixelBuffer window) {
        KillAura aura = getModule(KillAura.class);
        boolean sprintPaused = aura != null && aura.pausedSprintLastTick();
        boolean canSprint = bufferAllowed && delay.getValue() && delayTicks.getValue() > 0
                && !mc.player.hasEffect(MobEffects.BLINDNESS) && !mc.player.hasEffect(MobEffects.SLOWNESS)
                && !mc.player.isCrouching() && !mc.player.horizontalCollision && !mc.player.isMobilityRestricted()
                && (mc.player.getFoodData().hasEnoughFood() || mc.player.getAbilities().mayfly);
        return window.due(releaseOnGround.getValue(), mc.player.onGround(),
                sprintAtUpdate || wasSprinting, canSprint, sprintPaused);
    }

    private void releaseHold() {
        if (!holding) return;
        List<Packet<ClientGamePacketListener>> release = null;

        synchronized (this.holdLock) {
            if (!this.holding) return;

            if (mode.is("Hypixel")) {
                if (!responseDue(buffer)) return;
            } else if (!buffer.waiting() && !(releaseOnGround.getValue() && mc.player.onGround())
                    && System.currentTimeMillis() < holdUntil) return;

            this.holding = false;
            buffer.clear();
            holdUntil = 0L;
            if (!this.heldPackets.isEmpty()) {
                release = new ArrayList<>(this.heldPackets);
                this.heldPackets.clear();
            }
        }

        if (release != null) replay(release);
        if (mode.is("Delay")) jumpPending = delayModeJump.getValue() && canRespond();
    }

    public boolean isExtraAttackActive() {
        return isEnabled() && (this.extraAttackThisTick
                || this.mode.is("Hypixel") && this.extraAttack.getValue() && this.attackQueue > 0);
    }

    private void beginExtraAttackTick() {
        this.extraAttackThisTick = false;
        if (!isEnabled() || !this.mode.is("Hypixel") || !this.extraAttack.getValue()
                || mc.player == null || mc.player.tickCount >= this.extraAttackDeadline) this.attackQueue = 0;
    }

    private void clearExtraAttacks() {
        this.attackQueue = 0;
        this.extraAttackThisTick = false;
    }

    boolean canExtraAttack(LivingEntity target) {
        return isExtraAttackActive() && !this.extraAttackThisTick && withinExtraAttackRange(target);
    }

    // KillAura owns the attack, including unblocking, swing and reblocking.
    void onExtraAttackAccepted() {
        if (this.extraAttackThisTick || this.attackQueue <= 0) return;
        this.extraAttackThisTick = true;
        this.attackQueue--;
    }

    private boolean withinExtraAttackRange(LivingEntity target) {
        return mc.player != null && mc.gameMode != null && target != null
                && target.isAlive() && AimUtil.distanceToReachBox(mc.player.getEyePosition(), target.getBoundingBox()) <= 3.0D;
    }

    private void resetAirPush() {
        clearPush();
        this.wasSprinting = false;
        this.sprintAtUpdate = false;
    }

    private boolean supportsPush() {
        return mode.is("Hypixel") || mode.is("Grim");
    }

    private void clearPush() {
        pushPlayer = null;
        pushWindow.clear();
    }

    private void armPush(LocalPlayer player, Vec3 movement, boolean melee) {
        clearPush();
        boolean brake = mode.is("Hypixel") && airBrake.getValue() && (!player.onGround() || movement.y > 0D);
        boolean send = melee && airPush.getValue();
        if (!send && !reverse.getValue() && !brake) return;
        pushPlayer = player;
        pushGrim = mode.is("Grim");
        int duration = reverse.getValue() ? reverseTicks.getValue().intValue() : 0;
        if (pushGrim) {
            pushWindow.start(player.tickCount, movement, player.position(), send, duration);
        } else {
            pushWindow.startHypixel(player.tickCount, movement, player.position(), send, duration, brake ? AIR_BRAKE_TICKS : 0);
        }
    }

    private boolean validPush() {
        return isEnabled() && pushPlayer != null && pushPlayer == mc.player && supportsPush()
                && pushGrim == mode.is("Grim") && mc.level != null && mc.gameMode != null
                && pushWindow.active(pushPlayer.tickCount) && canUseInput(pushPlayer)
                && (!pushGrim && !pushPlayer.onGround() && pushWindow.stillPushed(pushPlayer.getDeltaMovement())
                    || canRespond());
    }

    private boolean airPushActive() {
        return airPush.getValue() && validPush() && pushWindow.pushing(pushPlayer.tickCount)
                && (pushGrim || !holding && pushWindow.stillPushed(pushPlayer.getDeltaMovement()) && canRespond())
                && (!pushGrim || impact.active(pushPlayer.tickCount, COUNTER_TICKS));
    }

    @EventTarget
    @EventPriority(Integer.MAX_VALUE)
    public void onPushPacket(PacketEvent event) {
        if (pushRequest != null && event.getType() == PacketEvent.Type.Send
                && event.getPacket() == pushRequest && !event.isCancelled()) pushAccepted = true;
    }

    @EventTarget
    @EventPriority(1150)
    public void processAirPush(UpdateEvent event) {
        // KillAura finishes at 1100. Let a normal melee interaction take priority.
        if (event.isCancelled() || !airPushActive() || !pushWindow.available(pushPlayer.tickCount)
                || ActionWindow.attackedThisWindow() || ActionWindow.releasedThisWindow()
                || extraAttackThisTick || pushRequest != null || mc.getConnection() == null
                || !(mc.player.isSprinting() || wasSprinting || sprintAtUpdate)) return;
        if (!pushGrim && (ActionWindow.isUsed() || GuardBlink.holding(mc.getConnection().getConnection())
                || withinExtraAttackRange(killAuraTarget()))) return;
        float[] rotation = instance.getRotationManager().isActive() ? RotationManager.currentRotations
                : new float[]{mc.player.getYRot(), mc.player.getXRot()};
        Player nearest = null;
        double nearestDistance = Double.POSITIVE_INFINITY;
        for (Player player : mc.level.players()) {
            if (player == mc.player || !player.isAlive() || player.isSpectator() || player.isRemoved()) continue;
            double distance = AimUtil.distanceToBox(player);
            if (!pushGrim && distance <= 3.0D) {
                double reach = AimUtil.reach(player, rotation);
                if (reach >= 0D && reach <= 3.0D && mc.player.hasLineOfSight(player)) return;
            }
            if (AirPushWindow.eligible(distance) && distance < nearestDistance && EntityUtil.isSelected(player)) {
                nearestDistance = distance;
                nearest = player;
            }
        }
        if (nearest == null || !pushGrim && !ActionWindow.tryClaimAttack()) return;
        pushAccepted = false;
        pushRequest = new ServerboundAttackPacket(nearest.getId());
        try {
            mc.getConnection().send(pushRequest);
        } finally {
            pushRequest = null;
        }
        if (!pushAccepted) return;
        pushWindow.sent(mc.player.tickCount);
        mc.getConnection().send(new ServerboundSwingPacket(InteractionHand.MAIN_HAND));
        mc.player.setDeltaMovement(mc.player.getDeltaMovement().multiply(0.6D, 1D, 0.6D));
    }

    private void applyPushRotation() {
        if (this.sprintQueue < 1) return;
        if (!this.pushForward.getValue() || !canRespond()) {
            this.sprintQueue = 0;
            return;
        }

        instance.getRotationManager().request(this,
                new float[]{this.knockbackYaw, RotationManager.currentRotations[1]},
                180.0F, MovementCorrection.Strict, SmoothMode.LINEAR, Priority.VELOCITY);
    }

    private void releaseHeldUnlessWaiting() {
        releaseHeld(true);
    }

    private void releaseHeld() {
        releaseHeld(false);
    }

    private void releaseHeld(boolean preserveContact) {
        List<Packet<ClientGamePacketListener>> release = null;

        synchronized (this.holdLock) {
            if (preserveContact && contact.active()) return;
            contact.reset();
            buffer.clear();
            holdUntil = 0L;
            this.holding = false;
            if (!this.heldPackets.isEmpty()) {
                release = new ArrayList<>(this.heldPackets);
                this.heldPackets.clear();
            }
        }

        if (release != null) replay(release);
    }

    private void clearHold() {
        synchronized (this.holdLock) {
            buffer.clear();
            contact.reset();
            landing = null;
            this.heldPackets.clear();
            this.holding = false;
            this.holdUntil = 0L;
            this.lagTime = 0L;
            this.knockbackYaw = 0.0F;
            resetAirPush();
            clearExtraAttacks();
            this.sprintQueue = 0;
        }
    }

    private void replay(List<Packet<ClientGamePacketListener>> packets) {
        ClientPacketListener connection = mc.getConnection();
        if (connection == null) return;

        this.replaying = true;
        try {
            for (Packet<ClientGamePacketListener> packet : packets) {
                try {
                    packet.handle(connection);
                } catch (Exception exception) {
                    Client.logger.debug("Failed to replay {}: {}",
                            packet.getClass().getSimpleName(), exception.getMessage());
                }
            }
        } finally {
            this.replaying = false;
        }
    }

    @EventTarget
    public void onWorld(WorldEvent event) {
        clearHold();
        this.pendingVelocity = null;
        this.pendingTicks = 0;
        this.localDamageAt = 0L;
        this.environmentalDamage = false;
        resetResponse();
    }

    // Forward overrides are raw key inputs. Apply them before RotationManager corrects the vector at 999.
    @EventTarget
    @EventPriority(998)
    public void onHypixelInput(MoveInputEvent event) {
        if (mc.player == null || !this.mode.is("Hypixel") || event.isCancelled() || event.isSneaking()) return;
        bufferInput(event);
        if (!reverse.getValue() && airPushActive()) {
            event.setForward(1F);
            if (this.wasSprinting || this.sprintAtUpdate) event.setSprint(true);
        }
    }

    @EventTarget
    @EventPriority(1001)
    public void onMoveInput(MoveInputEvent event) {
        if (mc.player == null || this.mode.is("Hypixel")) return;
        if (this.mode.is("Jump Reset")) {
            recoverWithInput(event);
            return;
        }
        if (!this.jumpPending) return;

        this.jumpPending = false;
        if (!mc.player.onGround() || !canRespond() || !allowsKnockbackJump()) return;
        if (this.mode.is("Delay") && !mc.player.isSprinting()) return;

        event.setJumping(true);
    }

    private void bindImpact(LocalPlayer player) {
        if (player != impactPlayer) {
            clearImpact();
            impactPlayer = player;
        }
    }

    private void clearImpact() {
        if (pushGrim) clearPush();
        landing = null;
        impact.clear();
        impactDirection = null;
        impactPlayer = null;
        counterJump = -1;
        previousHit = -1;
        rapid = false;
    }

    private boolean canCounter(LocalPlayer player) {
        return canUseInput(player) && canRespond();
    }

    private boolean canUseInput(LocalPlayer player) {
        return pause == 0 && player.tickCount >= environmentalUntil && player.isAlive() && !player.isSpectator() && !player.isPassenger()
                && !player.getAbilities().flying && !player.isFallFlying() && !player.isInWater()
                && !player.isInLava() && !player.onClimbable() && mc.gui.screen() == null
                && !mc.options.keyShift.isDown() && !busyUsingItem(player) && !isScaffoldEnabled();
    }

    private boolean countering() {
        LocalPlayer player = mc.player;
        return isEnabled() && mode.is("Grim") && player != null && player == impactPlayer && impactDirection != null
                && impact.active(player.tickCount, COUNTER_TICKS) && canCounter(player)
                && KnockbackInput.horizontalDot(player.getDeltaMovement(), impactDirection) > COUNTER_STOP;
    }

    boolean syncGuard() {
        return isEnabled() && mode.is("Grim") && syncGuard.getValue() && impactPlayer != null
                && impactPlayer == mc.player && previousHit >= 0 && impactDirection != null
                && impact.active(impactPlayer.tickCount, SPRINT_JUMP_TICKS + 1) && canCounter(impactPlayer);
    }

    boolean blinkRecoveryEnabled() {
        return isEnabled() && mode.is("Grim") && syncGuard.getValue() && pause == 0
                && getModule(NoSlow.class).blinkRecovery();
    }

    boolean approachingGround() {
        return contact.active() && !mc.player.onGround() && mc.player.getDeltaMovement().y < 0;
    }

    int guardRecoveryTicks(LivingEntity target, boolean moving, boolean recovery) {
        LocalPlayer player = mc.player;
        // The damage event may precede or follow motion. Bound the interval by both clocks.
        int age = player.tickCount - previousHit;
        boolean sprintHit = !player.onGround() && player.isSprinting();
        boolean reserve = recovery && GuardCycle.reserveCounter(age, player.onGround(),
                player.getDeltaMovement().y, player.isSprinting());
        boolean reachable = !moving && (sprintHit || reserve) && counterHit.getValue() && countering()
                && withinExtraAttackRange(target) && player.hasLineOfSight(target);
        if (reserve && reachable) return 0;
        return GuardCycle.recoveryGap(age, player.hurtTime, sprintHit && reachable, recovery);
    }

    boolean saveCounterHit(boolean holding) {
        LocalPlayer player = mc.player;
        if (!counterHit.getValue() || player == null || player != impactPlayer || previousHit < 0) return false;
        // The guard can already be moving while the next impulse waits for the floor.
        // Keep one attack available for that impulse instead of spending it in midair.
        if (contact.active()) {
            synchronized (holdLock) {
                if (contact.lastStep(player.getId())) return true;
            }
        }
        int age = player.tickCount - previousHit;
        return holding && age >= 8 && age <= SPRINT_JUMP_TICKS && !player.onGround()
                && player.getDeltaMovement().y < 0D && player.hurtTime <= 2;
    }

    boolean wantsCounterHit(LivingEntity target) {
        LocalPlayer player = mc.player;
        if (!isEnabled() || player == null || !player.isSprinting()) return false;
        if (mode.is("Jump Reset")) {
            // Keep Sprint would otherwise stop the sprint just before the jump.
            // Only use a real melee target during the current damage response.
            InputKnockback hit = inputKnockback;
            if (hit == null || hit.player() != player || player.hurtTime <= 0
                    || player.tickCount - hit.tick() > INPUT_RECOVERY_TICKS || !canCounter(player)
                    || KnockbackInput.horizontalDot(player.getDeltaMovement(), hit.direction()) < MIN_REMAINING_KNOCKBACK)
                return false;
        } else if (!counterHit.getValue() || !countering()) return false;
        return withinExtraAttackRange(target) && player.hasLineOfSight(target);
    }

    @EventTarget
    @EventPriority(1003)
    public void onReverseInput(MoveInputEvent event) {
        boolean fullReverse = reverse.getValue();
        if (!fullReverse && (!mode.is("Hypixel") || !airBrake.getValue())) return;
        if (!validPush() || event.isCancelled() || event.isSneaking() || !pushGrim && holding
                || (pushGrim && !impact.active(pushPlayer.tickCount, reverseTicks.getValue().intValue() + 1))) return;
        float yaw = instance.getRotationManager().getMovementYaw(pushPlayer.getYRot());
        Vec3 motion = pushPlayer.getDeltaMovement();
        boolean canSprint = !pushGrim && !pushPlayer.onGround() && !pushPlayer.horizontalCollision
                && !pushPlayer.isMobilityRestricted() && !pushPlayer.hasEffect(MobEffects.BLINDNESS)
                && (pushPlayer.getFoodData().hasEnoughFood() || pushPlayer.getAbilities().mayfly);
        pushWindow.disableInputs(fullReverse, !pushGrim && airBrake.getValue());
        Vec2 keys = pushWindow.input(pushPlayer.tickCount, pushPlayer.position(), motion, yaw,
                pushPlayer.onGround(), canSprint, reversePercent.getValue(), minimize.getValue());
        if (keys == null) return;
        event.setForward(keys.y);
        event.setStrafe(keys.x);
        if (keys.y <= 0F) event.setSprint(false);
        else if (canSprint) event.setSprint(true);
    }

    // Use the yaw committed by RotationManager, including a higher-priority Aura turn.
    @EventTarget
    @EventPriority(1002)
    public void onCounterInput(MoveInputEvent event) {
        if (!mode.is("Grim") || event.isCancelled() || event.isSneaking()) return;
        if (event.isJumping() && !(blinkRecoveryEnabled() && getModule(KillAura.class).ownsFullAutoBlock())) return;
        if (!countering()) {
            resumeBeforeLanding(event);
            return;
        }
        LocalPlayer player = mc.player;
        Vec3 motion = player.getDeltaMovement();
        boolean ground = player.onGround();
        KillAura aura = getModule(KillAura.class);
        boolean guarding = aura.appliesSwordSlowdown() || aura.requiresBlockSlowdown();
        boolean sprint = !player.horizontalCollision && (!guarding || aura.allowsItemSprint());
        float scale = guarding ? aura.blockSlowdownMultiplier() : 1F;
        float walk = ground ? groundAcceleration(player) / (player.isSprinting() ? 1.3F : 1F) : 0.02F;
        // Do not stretch a short vertical impulse into a full jump during a combo.
        boolean recovery = blinkRecoveryEnabled() && aura.ownsFullAutoBlock();
        boolean delayed = recovery && previousHit >= 0 && player.tickCount - previousHit > 1;
        boolean fullImpulse = recovery && motion.horizontalDistanceSqr() >= .31D * .31D;
        boolean jump = ground && sprint && !event.isJumping() && motion.y > (rapid && !fullImpulse ? 0.34D : 0.12D)
                && !(delayed && motion.horizontalDistanceSqr() < .27D * .27D) && allowsKnockbackJump();
        var choice = KnockbackInput.choose(motion, new Vec2(event.getStrafe(), event.getForward()),
                instance.getRotationManager().getMovementYaw(player.getYRot()), walk * scale,
                walk * scale * (sprint ? 1.3F : 1F), true, jump);
        event.setForward(choice.movement().y);
        event.setStrafe(choice.movement().x);
        if (sprint && event.getForward() > 0F) event.setSprint(true);
        if (choice.jump()) {
            event.setJumping(true);
            counterJump = player.tickCount;
        }
    }

    // A sprint jump may outlast melee damage immunity. Restore forward input
    // on descent so a second hit can be countered even before touching ground.
    private void resumeBeforeLanding(MoveInputEvent event) {
        LocalPlayer player = mc.player;
        if (player == null || !landingSprint.getValue() || player.horizontalCollision
                || event.getForward() < 0 || event.getStrafe() != 0) return;
        KillAura aura = getModule(KillAura.class);
        boolean recovery = blinkRecoveryEnabled() && aura.ownsFullAutoBlock() && aura.allowsItemSprint()
                && (approachingGround() || !player.onGround() && player.getDeltaMovement().y > 0D
                && event.isSprint() && (player.hurtTime <= 2 || !syncGuard()) && aura.hasBlockWindow());
        int age = player.tickCount - counterJump;
        if (age >= SPRINT_JUMP_TICKS || player.onGround()) {
            counterJump = -1;
        }
        if (!recovery && (counterJump < 0 || player != impactPlayer || age < 6 || player.getDeltaMovement().y >= 0)) return;
        if (!canCounter(player)) return;
        LivingEntity target = killAuraTarget();
        if (!withinExtraAttackRange(target) || !player.hasLineOfSight(target)
                || player.distanceToSqr(target) < (recovery ? 1D : 1.4D * 1.4D)) return;
        if (!aura.allowsItemSprint() && (player.isUsingItem() || aura.appliesSwordSlowdown())) return;
        float yaw = instance.getRotationManager().getMovementYaw(player.getYRot());
        Vec3 direction = target.position().subtract(player.position());
        if (KnockbackInput.horizontalDot(Vec3.directionFromRotation(0F, yaw), direction)
                < 0.9D * direction.horizontalDistance()) return;
        event.setForward(1F);
        event.setSprint(true);
    }

    private void bufferInput(MoveInputEvent event) {
        if (holding) {
            if (canCounter(mc.player)) event.setForward(1F);
            return;
        }
        if ((this.jumpPending || this.sprintQueue > 0) && !canRespond()) {
            this.jumpPending = false;
            this.sprintQueue = 0;
            return;
        }
        boolean settled = System.currentTimeMillis() - this.lagTime >= 100L;

        if (this.jumpPending && mc.player.onGround() && this.pushForward.getValue() && settled) {
            event.setForward(1.0F);
            event.setStrafe(0.0F);
        }

        if (this.sprintQueue > 0) {
            if (settled && instance.getRotationManager().isActiveFor(this)) {
                event.setForward(1.0F);
                event.setStrafe(0.0F);
            }
            this.sprintQueue--;
        }
    }

    @EventTarget
    @EventPriority(1001)
    public void onHypixelJumpReset(MoveInputEvent event) {
        if (!this.mode.is("Hypixel")) return;
        this.jumpPending = false;

        LocalPlayer player = mc.player;
        if (this.hypixelJumpUntil < 0) return;
        if (player == null || player.tickCount > this.hypixelJumpUntil || this.pause > 0 || !canRespond()
                || event.isJumping() || event.isSneaking()
                || !player.isAlive() || player.isSpectator() || player.isPassenger() || player.getAbilities().flying
                || player.isFallFlying()
                || player.isInWater() || player.isInLava() || player.onClimbable()
                || busyUsingItem(player) || mc.gui.screen() != null) {
            this.hypixelJumpUntil = -1;
            return;
        }
        if (!player.onGround()) return;

        this.hypixelJumpUntil = -1;
        if (allowsKnockbackJump()) event.setJumping(true);
    }

    private void armHypixelResponse(HypixelImpulse impulse) {
        LocalPlayer player = mc.player;
        clearResponse();
        clearExtraAttacks();
        if (player == null || !canUseInput(player)) return;
        Vec3 movement = impulse.motion();
        if (!Double.isFinite(movement.lengthSqr())) return;
        // A remote server owns the complete impulse. Keep braking and jump
        // decisions in the input handlers, even when an old profile contains retention values.
        boolean confirmed = !impulse.explosion() && player.getDeltaMovement().equals(movement)
                && movement.lengthSqr() > 0D && consumeHypixelDamage(player);
        boolean airHit = AirPushWindow.confirmedAirHit(movement, player.onGround(), confirmed);
        if (!canRespond()) {
            // On a follow-up hit the attacker's rendered position may still be
            // outside the cone while the incoming interpolation target is in it.
            if (airHit && incomingPlayerInRange(player)) armPush(player, movement, false);
            return;
        }
        if (localPhysics() && confirmed) {
            double horizontal = airBrake.getValue() && !player.onGround() ? percent(airRetain) : 1D;
            double vertical = minimizeVertical.getValue() ? percent(verticalRetain) : 1D;
            Vec3 adjusted = KnockbackInput.retainImpulse(impulse.before(), movement, horizontal, vertical);
            if (!adjusted.equals(movement)) player.setDeltaMovement(adjusted);
        }
        if (movement.horizontalDistance() < 0.1D) {
            if (airHit) armPush(player, movement, false);
            return;
        }
        armPush(player, movement, !impulse.explosion());
        if (!HypixelBuffer.qualifyingHit(movement)) return;
        knockbackYaw = Mth.wrapDegrees((float) Math.toDegrees(Math.atan2(movement.z, movement.x)) + 90F);
        // An airborne hit should not start a second jump when the player lands.
        hypixelJumpUntil = player.onGround() ? player.tickCount : -1;
        jumpPending = player.onGround();
        if (impulse.explosion() || System.currentTimeMillis() - lagTime < 100L) return;
        if (!localPhysics() && delay.getValue() && delayTicks.getValue() > 0) {
            followUp.start(delayTicks.getValue().intValue());
        } else queueFollowUp(player);
    }

    private void queueFollowUp(LocalPlayer player) {
        if (pushForward.getValue()) sprintQueue = pushTicks.getValue().intValue();
        if (extraAttack.getValue()) {
            attackQueue = attackCounts.getValue().intValue();
            extraAttackDeadline = player.tickCount + attackQueue * 2 + 3;
        }
    }

    private boolean localPhysics() {
        return mc.hasSingleplayerServer() && mc.getConnection() != null
                && mc.getConnection().getConnection().isMemoryConnection();
    }

    private boolean incomingPlayerInRange(LocalPlayer player) {
        Vec3 forward = Vec3.directionFromRotation(0F, player.getYRot());
        for (Player other : mc.level.players()) {
            if (other == player || other.isRemoved() || player.isAlliedTo(other)) continue;
            var interpolation = other.getInterpolation();
            if (interpolation == null || !interpolation.hasActiveInterpolation()) continue;
            Vec3 offset = interpolation.position().subtract(player.position());
            if (offset.lengthSqr() > RESPONSE_RANGE * RESPONSE_RANGE) continue;
            double dot = KnockbackInput.horizontalDot(forward, offset);
            if (dot > 0 && 2D * dot * dot >= offset.horizontalDistanceSqr()
                    && EntityUtil.isSelected(other) && player.hasLineOfSight(other)) return true;
        }
        return false;
    }

    private boolean consumeHypixelDamage(LocalPlayer player) {
        int age = player.tickCount - hypixelDamageTick;
        int matchTicks = delay.getValue() ? Math.max(2, delayTicks.getValue().intValue() + 1) : 2;
        boolean damaged = hypixelDamageTick >= 0 && age >= 0 && age <= matchTicks;
        boolean freshHurt = player.hurtTime > 0 && player.tickCount >= consumedHurtUntil;
        if (!damaged && !freshHurt) return false;
        hypixelDamageTick = -1;
        consumedHurtUntil = player.tickCount + Math.max(10, player.hurtTime);
        return true;
    }

    private boolean busyUsingItem(LocalPlayer player) {
        if (!player.isUsingItem()) return false;
        KillAura aura = getModule(KillAura.class);
        return aura == null || !aura.requiresBlockSlowdown();
    }

    private void recoverWithInput(MoveInputEvent event) {
        InputKnockback hit = this.inputKnockback;
        if (hit == null) return;

        LocalPlayer player = mc.player;
        int age = player.tickCount - hit.tick();
        if (player != hit.player() || event.isCancelled() || age < 0 || age > INPUT_RECOVERY_TICKS || this.pause > 0 || !canRespond()
                || !player.isAlive() || player.isSpectator() || player.isPassenger() || player.getAbilities().flying
                || player.isFallFlying() || player.isInWater() || player.isInLava() || player.onClimbable()
                || busyUsingItem(player) || event.isSneaking() || mc.gui.screen() != null || isScaffoldEnabled()) {
            this.inputKnockback = null;
            return;
        }

        long damageAge = System.currentTimeMillis() - this.localDamageAt;
        boolean recentDamage = this.localDamageAt > 0L && damageAge >= 0L && damageAge <= 250L;
        if (recentDamage && this.environmentalDamage) {
            this.inputKnockback = null;
            return;
        }
        if (!recentDamage && player.hurtTime <= 0) return;

        Vec3 motion = player.getDeltaMovement();
        if (KnockbackInput.horizontalDot(motion, hit.direction()) < MIN_REMAINING_KNOCKBACK) {
            this.inputKnockback = null;
            return;
        }
        // An attack can clear the sprint flag before KeyboardInput.tick. Vanilla
        // consumes the updated sprint key before it runs the ground jump.
        KillAura aura = getModule(KillAura.class);
        boolean guarding = aura.appliesSwordSlowdown() || aura.requiresBlockSlowdown();
        boolean canResumeForward = hit.sprintingAtHit() && counterMove.getValue() && event.getForward() == 0F;
        boolean sprinting = KnockbackInput.sprintReady(player.isSprinting(), event.isSprint(),
                canResumeForward ? 1F : event.getForward(),
                !player.horizontalCollision && !player.isMobilityRestricted()
                        && (player.getFoodData().hasEnoughFood() || player.getAbilities().mayfly)
                        && (!guarding || aura.allowsItemSprint()));
        if (hit.steps() == 0 && onlySprinting.getValue() && !hit.sprintingAtHit() && !sprinting) {
            this.inputKnockback = null;
            return;
        }
        boolean jumped = hit.jumped() || event.isJumping();
        if (!event.isJumping()) {
            boolean grounded = player.onGround();
            float scale = guarding ? aura.blockSlowdownMultiplier() : 1F;
            float walkAcceleration = grounded ? groundAcceleration(player) / (player.isSprinting() ? 1.3F : 1F) : 0.02F;
            float sprintAcceleration = sprinting ? walkAcceleration * 1.3F : walkAcceleration;
            boolean canJump = !jumped && grounded && sprinting && motion.y > 0.12D
                    && allowsKnockbackJump();
            var input = KnockbackInput.choose(motion, new Vec2(event.getStrafe(), event.getForward()),
                    instance.getRotationManager().getMovementYaw(player.getYRot()),
                    walkAcceleration * scale, sprintAcceleration * scale, this.counterMove.getValue(), canJump);
            event.setForward(input.movement().y);
            event.setStrafe(input.movement().x);
            if (input.jump()) {
                event.setJumping(true);
                jumped = true;
            }
        }

        int steps = hit.steps() + 1;
        this.inputKnockback = steps >= INPUT_RECOVERY_TICKS ? null
                : new InputKnockback(player, hit.tick(), hit.direction(), steps, jumped, hit.sprintingAtHit());
    }

    private boolean allowsKnockbackJump() {
        return !this.minimizeVertical.getValue() || KnockbackInput.jumpPreservesHeight(
                mc.player.getDeltaMovement().y, ((LivingEntityAccessor) mc.player).leaderNextgen$getJumpPower());
    }

    private static float groundAcceleration(LocalPlayer player) {
        float friction = player.level().getBlockState(player.getBlockPosBelowThatAffectsMyMovement())
                .getBlock().getFriction();
        return player.getSpeed() * (friction > 0.6F ? 0.21600002F / (friction * friction * friction) : 1F);
    }

    private void apply(Vec3 velocity) {
        if (mc.player == null) return;
        mc.player.setDeltaMovement(velocity);
    }

    private LivingEntity killAuraTarget() {
        KillAura aura = getModule(KillAura.class);
        return aura != null && aura.isEnabled() ? aura.getTarget() : null;
    }

    private void clearResponse() {
        followUp.clear();
        hypixelImpulse = null;
        clearPush();
        clearImpact();
        this.inputKnockback = null;
        this.jumpPending = false;
        this.hypixelJumpUntil = -1;
        this.sprintQueue = 0;
    }

    private void resetResponse() {
        clearResponse();
        hypixelDamageTick = consumedHurtUntil = -1;
        clearExtraAttacks();
        bufferAllowed = false;
        localBuffer = false;
        this.environmentalUntil = -1;
        this.nearbyForMotion = false;
    }

    private boolean canRespond() {
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || player.tickCount < this.environmentalUntil) return false;
        if (!this.rangeCheck.getValue()) return true;

        LivingEntity target = killAuraTarget();
        if (target != null && target != player && target.level() == mc.level && !target.isRemoved()
                && target.isAlive() && !target.isSpectator()) return true;

        // Test a 90-degree horizontal cone against the player's own view, before any push rotation.
        Vec3 forward = Vec3.directionFromRotation(0F, player.getYRot());
        for (LivingEntity entity : mc.level.getEntitiesOfClass(LivingEntity.class,
                player.getBoundingBox().inflate(RESPONSE_RANGE))) {
            if (entity == player || entity.isRemoved() || player.distanceToSqr(entity) > RESPONSE_RANGE * RESPONSE_RANGE) continue;
            double dx = entity.getX() - player.getX(), dz = entity.getZ() - player.getZ();
            double dot = forward.x * dx + forward.z * dz;
            if (dot <= 0D || 2D * dot * dot < dx * dx + dz * dz) continue;
            if (EntityUtil.isSelected(entity) && !player.isAlliedTo(entity) && player.hasLineOfSight(entity)) return true;
        }
        return false;
    }

    private boolean isScaffoldEnabled() {
        Scaffold scaffold = getModule(Scaffold.class);
        return scaffold != null && scaffold.isEnabled();
    }

    private boolean isKnockback(Packet<?> packet) {
        if (mc.player == null) return false;
        if (!this.mode.is("Hypixel") && !this.nearbyForMotion) {
            this.localDamageAt = 0L;
            this.environmentalDamage = false;
            return false;
        }

        if (packet instanceof ClientboundSetEntityMotionPacket motion) {
            if (motion.id() != mc.player.getId()) return false;

            long damageAge = System.currentTimeMillis() - this.localDamageAt;
            boolean fromEnvironment = this.localDamageAt > 0L && damageAge <= 250L && this.environmentalDamage;
            this.localDamageAt = 0L;
            this.environmentalDamage = false;
            return motion.movement().lengthSqr() > 0.0D && !fromEnvironment;
        }
        if (packet instanceof ClientboundExplodePacket explode) {
            return explode.playerKnockback().isPresent();
        }
        return false;
    }

    // Snapshot on the game thread so the network gate never iterates the live entity list.
    private void updateMotionRange() {
        localBuffer = mode.is("Hypixel") && localPhysics();
        bufferAllowed = mode.is("Hypixel") && mc.player != null && mc.level != null && mc.player.tickCount > 60
                && mc.player.isAlive() && !mc.player.isSpectator() && !mc.player.isPassenger()
                && !mc.player.isInWater() && !mc.player.isInLava() && !mc.player.onClimbable()
                && !mc.player.getAbilities().flying && !mc.player.isFallFlying() && !isScaffoldEnabled();
        this.nearbyForMotion = (this.mode.is("Delay") || this.mode.is("Modify"))
                && (hasNearbyPlayer() || this.mode.is("Delay") && this.delayModeJump.getValue()
                && this.rangeCheck.getValue() && canRespond());
    }

    private boolean hasNearbyPlayer() {
        if (mc.player == null || mc.level == null) return false;

        for (Player player : mc.level.players()) {
            if (player == mc.player || !player.isAlive() || player.isSpectator()) continue;
            if (isWithinPlayerRange(mc.player.distanceToSqr(player))) return true;
        }
        return false;
    }

    private static boolean isWithinPlayerRange(double distanceSquared) {
        return distanceSquared <= 16.0D;
    }

    private boolean isEnvironmentalDamage(ClientboundDamageEventPacket damage) {
        return damage.sourceType().is(DamageTypes.IN_FIRE)
                || damage.sourceType().is(DamageTypes.ON_FIRE)
                || damage.sourceType().is(DamageTypes.CAMPFIRE)
                || damage.sourceType().is(DamageTypes.LAVA)
                || damage.sourceType().is(DamageTypes.HOT_FLOOR)
                || damage.sourceType().is(DamageTypes.FALL)
                || damage.sourceType().is(DamageTypes.FLY_INTO_WALL)
                || damage.sourceType().is(DamageTypes.FELL_OUT_OF_WORLD)
                || damage.sourceType().is(DamageTypes.STALAGMITE)
                || damage.sourceType().is(DamageTypes.FALLING_BLOCK)
                || damage.sourceType().is(DamageTypes.FALLING_ANVIL)
                || damage.sourceType().is(DamageTypes.FALLING_STALACTITE);
    }

    private boolean isPositionReset(Packet<?> packet) {
        return packet instanceof ClientboundPlayerPositionPacket
                || packet instanceof ClientboundRespawnPacket
                || packet instanceof ClientboundLoginPacket;
    }

    private boolean isSessionReset(Packet<?> packet) {
        return packet instanceof ClientboundDisconnectPacket
                || packet instanceof ClientboundStartConfigurationPacket;
    }

    private static double percent(NumberValue value) {
        return value.getValue().doubleValue() / 100.0D;
    }

    private boolean rollChance() {
        float value = this.chance.getValue();
        return value >= 100.0F || ThreadLocalRandom.current().nextFloat() * 100.0F < value;
    }
}
