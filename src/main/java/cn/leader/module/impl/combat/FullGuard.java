package cn.leader.module.impl.combat;

import cn.injection.accessor.MultiPlayerGameModeAccessor;
import cn.leader.event.base.annotation.EventPriority;
import cn.leader.event.base.annotation.EventTarget;
import cn.leader.event.impl.PacketEvent;
import cn.leader.event.impl.UpdateEvent;
import cn.leader.event.impl.WorldEvent;
import cn.leader.manager.RotationManager;
import cn.leader.util.IMinecraft;
import cn.leader.util.network.ActionWindow;
import cn.leader.util.network.BlinkUtils;
import cn.leader.util.network.GuardBlink;
import cn.leader.util.network.PacketUtil;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundAttackPacket;
import net.minecraft.network.protocol.game.ServerboundClientTickEndPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemUseAnimation;

import java.util.function.BooleanSupplier;

/** Legacy sword blocking. Keep listening after disable to finish a deferred release. */
final class FullGuard implements IMinecraft {
    private LocalPlayer owner;
    private ClientLevel level;
    private int slot;
    private final GuardCycle cycle = new GuardCycle();
    private final GuardBlink buffer = new GuardBlink();
    private LocalPlayer releasedPlayer;
    private int releasedSlot;
    private ServerboundUseItemPacket request;

    FullGuard() {
        instance.getEventManager().register(this);
    }

    boolean holding() {
        return owner != null && owner == mc.player && level == mc.level && owner.isAlive()
                && owner.getInventory().getSelectedSlot() == slot && owner.getMainHandItem().is(ItemTags.SWORDS);
    }

    boolean moving() {
        return cycle.moving();
    }

    boolean buffering() {
        return buffer.active();
    }

    boolean canAttack() {
        return cycle.canAttack();
    }

    void flush() {
        releasedPlayer = null;
        buffer.flush();
    }

    void update(BooleanSupplier attack, int moveTicks, boolean blink, boolean recovering, boolean blinkRecovery) {
        // If movement ends or the buffer was interrupted, renew at the first legal tick.
        if (moveTicks == 0 || (cycle.moving() && blink != buffering())) cycle.startMoving(0);
        if (!cycle.canUse() || BlinkUtils.blinking) {
            flush();
            return;
        }
        // A hit can arrive just after a buffered release. Complete the release
        // before the first recovery step, without raising the sword for one tick.
        if (recovering && moveTicks > 0 && !blink && buffering() && !holding()
                && releasedPlayer == mc.player && releasedSlot == mc.player.getInventory().getSelectedSlot()
                && (!mc.player.isUsingItem() || blinkRecovery && retainsInput())) {
            // A legacy use echo can arrive with the landing velocity. The
            // matching release is already queued, so do not send it twice.
            if (blinkRecovery && retainsInput()) releasedPlayer.stopUsingItem();
            buffer.flush();
            cycle.startMoving(moveTicks);
        }
        if (cycle.moving()) {
            // A real release respects the server's item state. Only a buffered
            // release may still have its previous use echoed back to the client.
            if (blink && releasedPlayer != null && retainsInput()) releasedPlayer.stopUsingItem();
            if (canAttack()) attack.getAsBoolean();
            return;
        }
        if (holding() && (!recovering || moveTicks > 0) && cycle.releaseDue(moveTicks)) {
            if (moveTicks > 0 && !blink) {
                LocalPlayer player = owner;
                int selected = slot;
                cycle.requestRelease();
                flushRelease();
                if (!holding() && player == mc.player && selected == player.getInventory().getSelectedSlot()) {
                    if (recovering) {
                        releasedPlayer = player;
                        releasedSlot = selected;
                    }
                    cycle.startMoving(moveTicks);
                }
                return;
            }
            if (!buffer.begin(owner.connection.getConnection())) return;
            releasedPlayer = owner;
            releasedSlot = slot;
            cycle.requestRelease();
            flushRelease();
            if (holding() || releasedPlayer != mc.player || !buffering()) {
                flush();
                return;
            }
            // The release, intervening movement and next use share one ordered flush.
            cycle.startMoving(moveTicks);
            return;
        }
        LocalPlayer player = mc.player;
        int selected = player.getInventory().getSelectedSlot();
        try {
            PacketUtil.batchActions(() -> {
                // Legacy servers may end item use on attack. Renew only after an
                // accepted hit, or when the previous tick released the sword.
                boolean attacked = canAttack() && attack.getAsBoolean();
                if (player == mc.player && player.getInventory().getSelectedSlot() == selected
                        && (attacked || !holding())) requestBlock();
            });
        } finally {
            flush();
        }
    }

    private void requestBlock() {
        LocalPlayer player = mc.player;
        if (!cycle.canUse() || !player.getMainHandItem().is(ItemTags.SWORDS)
                || (player.isUsingItem() && !nativeBlock(player))) return;
        var access = (MultiPlayerGameModeAccessor) mc.gameMode;
        access.callSyncSelectedSlot();
        float[] angles = RotationManager.currentRotations;
        try {
            access.callSendSequencedPacket(mc.level, seq -> request = new ServerboundUseItemPacket(
                    InteractionHand.MAIN_HAND, seq, RotationManager.toSentYaw(angles[0]), angles[1]));
        } finally {
            request = null;
        }
    }

    boolean retainsInput() {
        return (holding() || ((buffering() || moving()) && releasedPlayer == mc.player && releasedPlayer != null
                && releasedPlayer.getInventory().getSelectedSlot() == releasedSlot)) && nativeBlock(mc.player);
    }

    private boolean nativeBlock(LocalPlayer player) {
        return player.isUsingItem() && player.getUsedItemHand() == InteractionHand.MAIN_HAND
                && player.getUseItem().is(ItemTags.SWORDS) && player.getUseItem().getUseAnimation() == ItemUseAnimation.BLOCK;
    }

    void stop() {
        scheduleStop();
        flushRelease();
    }

    // A keybind or GUI can disable the module after movement, outside the player update.
    void scheduleStop() {
        flush();
        cycle.startMoving(0);
        if (!holding()) {
            forget();
            return;
        }
        cycle.requestRelease();
    }

    private void flushRelease() {
        if (!cycle.canRelease() || BlinkUtils.blinking) return;
        if (!holding() || mc.getConnection() == null || mc.gameMode == null || (owner.isUsingItem() && !nativeBlock(owner))) {
            forget();
            return;
        }
        ActionWindow.tryUse();
        if (nativeBlock(owner)) {
            mc.gameMode.releaseUsingItem(owner);
            return;
        }
        owner.connection.send(new ServerboundPlayerActionPacket(
                ServerboundPlayerActionPacket.Action.RELEASE_USE_ITEM, BlockPos.ZERO, Direction.DOWN));
    }

    @EventTarget
    @EventPriority(-1)
    public void onUpdate(UpdateEvent event) {
        if (owner != null && !holding()) forget();
        else flushRelease();
    }

    @EventTarget
    @EventPriority(Integer.MAX_VALUE)
    public void onPacket(PacketEvent event) {
        if (event.getType() != PacketEvent.Type.Send || event.isCancelled()) return;
        var packet = event.getPacket();
        if (packet instanceof ServerboundClientTickEndPacket) {
            cycle.endTick();
        } else if (packet instanceof ServerboundAttackPacket) {
            cycle.attacked();
        } else if (packet instanceof ServerboundUseItemPacket || packet instanceof ServerboundUseItemOnPacket) {
            cycle.used(packet == request);
            if (packet == request) {
                owner = mc.player;
                level = mc.level;
                slot = owner.getInventory().getSelectedSlot();
            }
        } else if (packet instanceof ServerboundSetCarriedItemPacket) {
            forget();
        } else if (packet instanceof ServerboundPlayerActionPacket action) {
            if (action.getAction() == ServerboundPlayerActionPacket.Action.RELEASE_USE_ITEM) {
                forget();
                cycle.released();
            } else if (action.getAction() == ServerboundPlayerActionPacket.Action.STAB) {
                cycle.attacked();
            } else if (action.getAction() == ServerboundPlayerActionPacket.Action.SWAP_ITEM_WITH_OFFHAND) {
                forget();
            }
        }
    }

    @EventTarget
    public void onWorld(WorldEvent event) {
        releasedPlayer = null;
        buffer.discard();
        forget();
        cycle.reset();
    }

    private void forget() {
        owner = null;
        level = null;
        cycle.clearBlock();
    }
}
