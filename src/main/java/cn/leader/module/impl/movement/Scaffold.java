package cn.leader.module.impl.movement;

import cn.injection.accessor.MultiPlayerGameModeAccessor;
import cn.leader.event.base.annotation.EventTarget;
import cn.leader.event.impl.EarlyPlaceEvent;
import cn.leader.event.impl.MoveEvent;
import cn.leader.event.impl.MoveInputEvent;
import cn.leader.event.impl.PacketEvent;
import cn.leader.event.impl.UpdateEvent;
import cn.leader.event.impl.WorldEvent;
import cn.leader.manager.RotationManager;
import cn.leader.manager.movement.MovementCorrection;
import cn.leader.module.Category;
import cn.leader.module.Module;
import cn.leader.module.impl.combat.AutoProjectiles;
import cn.leader.manager.rotation.Priority;
import cn.leader.manager.rotation.SmoothMode;
import cn.leader.module.value.impl.BoolValue;
import cn.leader.module.value.impl.ModeValue;
import cn.leader.module.value.impl.NumberValue;
import cn.leader.util.misc.TimerUtil;
import cn.leader.util.network.ActionWindow;
import cn.leader.util.network.PacketOrderGuard;
import cn.leader.util.player.ItemUtils;
import cn.leader.util.player.MovementUtil;
import cn.leader.util.player.PlaceInfo;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ServerboundSwingPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.TntBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

import java.util.Random;

public final class Scaffold extends Module {

    private static final int NO_BLOCK = -1;
    private static final int OFFHAND = -2;
    private static final int[] JUMP_YAW_OFFSETS = {0, -45, 45};

    private final ModeValue mode = new ModeValue("Mode", "Normal", "Normal", "Telly", "Snap");

    private final BoolValue tellyUp = new BoolValue("Telly Up", false, () -> !this.mode.is("Telly"));
    private final ModeValue rotationMode = new ModeValue("Rotation Mode", "Static", "Static", "Strict", "Hypixel", "Heypixel");
    private final NumberValue rotationSpeed = new NumberValue("Rotation Speed", 127, 10, 180, 1,
            () -> !this.rotationMode.is("Hypixel"));
    private final NumberValue rotationSpeed2 = new NumberValue("Rotation Speed 2", 36, 10, 180, 1,
            () -> this.rotationMode.is("Heypixel"));
    private final NumberValue rotationBackSpeed = new NumberValue("Rotation Back Speed", 180, 10, 180, 1,
            this::showTellySettings);
    private final NumberValue tellyTicks = new NumberValue("Telly Ticks", 1, 0, 6, 1,
            this::showTellySettings);
    private final BoolValue degrees45 = new BoolValue("45 Degrees", false,
            this::showTellySettings);

    private final ModeValue raycast = new ModeValue("Raycast", "Normal", "Off", "Normal", "Strict");
    private final BoolValue airRescue = new BoolValue("Air Rescue", true);
    private final BoolValue selfRescue = new BoolValue("Self Rescue", true);
    private final BoolValue clutch = new BoolValue("Clutch", true, this.selfRescue::getValue);
    private final BoolValue onlyVoid = new BoolValue("Only Void", false,
            () -> this.selfRescue.getValue() && this.clutch.getValue());
    private final BoolValue toggleOnTeleport = new BoolValue("Toggle On Teleport", false);

    private final ModeValue swapMode = new ModeValue("Swap Mode", "Normal", "Normal", "Silent", "None");
    private final BoolValue swapBack = new BoolValue("Swap Back", true,
            () -> this.swapMode.is("Normal"));

    private final ModeValue switchMode = new ModeValue("Switch Block", "Biggest", "Normal", "Biggest", "Threshold");
    private final NumberValue switchThreshold = new NumberValue("Switch Threshold", 5, 0, 64, 1,
            () -> this.switchMode.is("Threshold"));

    private final NumberValue placeDelayMin = new NumberValue("Min Place Delay", 0, 0, 200, 1);
    private final NumberValue placeDelayMax = new NumberValue("Max Place Delay", 50, 0, 200, 1);

    private final NumberValue snapRange = new NumberValue("Search Range", 0.6F, 0.1F, 1.0F, 0.05F,
            () -> this.mode.is("Snap"));
    private final NumberValue snapPlaceDelay = new NumberValue("Snap Place Delay", 0, 0, 5, 1,
            () -> this.mode.is("Snap"));
    private final BoolValue snapEdgeGuard = new BoolValue("Edge Guard", true, () -> this.mode.is("Snap"));
    private final BoolValue stableBackRotation = new BoolValue("Stable Back Rotation", false, () -> this.mode.is("Snap"));

    private final BoolValue holdDiagonal = new BoolValue("Hold Diagonal Rotation", false, () -> this.mode.is("Snap"));

    private final BoolValue keepY = new BoolValue("Keep Y", false);
    private final BoolValue autoSneak = new BoolValue("Auto Sneak", false);

    private final ModeValue moveFix = new ModeValue("Move Fix", "Silent", "Silent", "Strict", "None");
    private final ModeValue swingMode = new ModeValue("Swing", "Client", "Client", "Server", "Off");

    private final TimerUtil placeTimer = new TimerUtil();
    private final Random random = new Random();

    private int airTicks;
    private int yLevel;
    private double surfaceY;
    private BlockPos blockPos;
    private Direction direction;
    private float[] rotation;
    private static final int CLUTCH_TICKS = 10;
    private LocalPlayer clutchPlayer;
    private Vec3 clutchMotion;
    private int clutchUntil;
    private float forwardInput;
    private float strafeInput;
    private float rawInputYaw;
    private double lengthSqr = 4.5D * 4.5D;

    private int blockSlot = NO_BLOCK;
    private int previousSlot = -1;
    private boolean restoreAfterPlace;
    private boolean restorePending;
    private boolean restoreOnDisable;
    private boolean emergencyPlacement;
    private boolean pearlSent;

    private static final double[] FACE_SAMPLES = {0.15D, 0.5D, 0.85D};
    private static final double[] EDGE_SAMPLES = {0.02D, 0.15D, 0.5D, 0.85D, 0.98D};
    private static final double[] RESCUE_SAMPLES = java.util.stream.IntStream.range(0, 16)
            .mapToDouble(i -> (i + 0.5D) / 16D).toArray();
    private static final int SNAP_MAX_DROP = 6;
    private static final double SNAP_PATH_INSET = 0.001D;
    private float snapPitch;
    private int snapDelay;
    private boolean snapRescuePending;
    private boolean snapModeActive;
    private boolean tellyUpActive;
    private boolean hasGroundLevel;
    private String activeMode;
    private BlockPos snapDelayTarget;
    private int nextPlaceDelay;
    private int lastPlaceTick = Integer.MIN_VALUE;
    private boolean snapJump;
    private boolean steppedUp;
    private boolean snapReady;
    private int jumpSlot = NO_BLOCK;

    private record SnapPlacement(BlockPos support, Direction face, float[] rotation) {}

    private record SnapSearch(Vec3 eye, float[] reference, BlockHitResult referenceHit,
                              InteractionHand hand, ItemStack stack, boolean rescue) {}

    public Scaffold() {
        super("Scaffold", Category.Movement);
        setDescription("Automatic bridging");
    }

    @Override
    public void onEnable() {
        // Config loading can enable Scaffold before the rotation manager exists.
        if (instance.getRotationManager() != null) getModule(AutoProjectiles.class).pauseForScaffold();
        resetState();
        setSuffix(this.mode.getValue());
    }

    @Override
    public void onDisable() {
        endClutch(true);
        if (this.restoreOnDisable || this.restoreAfterPlace || this.restorePending) {
            restoreSlot();
        }

        resetState();

        if (instance != null && instance.getRotationManager() != null) {
            instance.getRotationManager().clearRequest(this);
        }

        if (this.autoSneak.getValue() && mc.options != null) {
            mc.options.keyShift.setDown(false);
        }
    }

    private void resetState() {
        this.airTicks = 0;
        this.yLevel = 0;
        this.surfaceY = 0D;
        this.hasGroundLevel = false;
        this.blockPos = null;
        this.direction = null;
        this.rotation = null;
        endClutch(false);
        this.blockSlot = NO_BLOCK;
        this.previousSlot = -1;
        this.restoreAfterPlace = false;
        this.restoreOnDisable = false;
        this.restorePending = false;
        this.emergencyPlacement = false;
        this.pearlSent = false;
        this.forwardInput = 0.0F;
        this.strafeInput = 0.0F;
        this.tellyUpActive = false;
        this.snapPitch = Float.NaN;
        this.snapDelay = 0;
        this.snapRescuePending = mc.player != null && this.mode.is("Snap") && !mc.player.onGround();
        this.snapModeActive = this.mode.is("Snap");
        this.activeMode = this.mode.getValue();
        this.snapDelayTarget = null;
        this.nextPlaceDelay = samplePlaceDelay();
        this.lastPlaceTick = Integer.MIN_VALUE;
        this.snapJump = false;
        this.steppedUp = false;
        this.snapReady = false;
        this.jumpSlot = NO_BLOCK;
        if (mc.player != null) {
            this.yLevel = ScaffoldAim.below(mc.player.getY(), mc.player.onGround());
            this.surfaceY = mc.player.onGround() ? mc.player.getY() : this.yLevel + 1D;
            this.hasGroundLevel = mc.player.onGround();
        }
        this.placeTimer.reset();
    }

    void antiVoidRollback() {
        endClutch(false);
        clearPlacement();
        rotation = null;
        snapRescuePending = false;
        instance.getRotationManager().clearRequest(this);
    }

    private void clearPlacement() {
        this.blockPos = null;
        this.direction = null;
        this.emergencyPlacement = false;
        this.snapDelay = 0;
        this.snapDelayTarget = null;
        this.snapJump = false;
        this.steppedUp = false;
        this.jumpSlot = NO_BLOCK;
    }

    @EventTarget
    public void onUpdate(UpdateEvent event) {
        this.snapReady = false;
        if (mc.player == null || mc.level == null || mc.gameMode == null) {
            endClutch(false);
            clearPlacement();
            if (instance.getRotationManager() != null) instance.getRotationManager().clearRequest(this);
            return;
        }

        if (!this.mode.getValue().equals(this.activeMode)) {
            endClutch(true);
            clearPlacement();
            this.rotation = null;
            this.snapPitch = Float.NaN;
            this.snapRescuePending = this.mode.is("Snap") && !mc.player.onGround();
            this.activeMode = this.mode.getValue();
        }

        // Snap handles its own upward step without entering Telly's wider search.
        this.tellyUpActive = this.mode.is("Normal") && this.tellyUp.getValue() && jumpKeyDown()
                && (mc.options.keyUp.isDown() != mc.options.keyDown.isDown()
                || mc.options.keyLeft.isDown() != mc.options.keyRight.isDown());
        if (this.snapModeActive != snapActive()) {
            this.rotation = null;
            this.snapPitch = Float.NaN;
            this.snapDelay = 0;
            this.snapDelayTarget = null;
        }
        if (mc.player.onGround()) {
            this.snapRescuePending = false;
            this.snapJump = snapActive() && jumpKeyDown();
            this.steppedUp = false;
            this.yLevel = ScaffoldAim.below(mc.player.getY(), true);
            this.surfaceY = mc.player.getY();
            this.hasGroundLevel = true;
        } else if (snapActive() && !this.snapModeActive) {
            this.snapRescuePending = true;
        }
        this.snapModeActive = snapActive();
        setSuffix(this.mode.getValue());

        restorePendingSlot();

        this.emergencyPlacement = false;

        // Keep the chosen stack through consecutive jumps. Re-evaluate as soon as it runs out.
        if (!this.snapJump || !this.switchMode.is("Biggest") || this.swapMode.is("None")) {
            this.jumpSlot = NO_BLOCK;
        }
        this.blockSlot = findBlockSlot();
        if (this.snapJump && this.switchMode.is("Biggest") && !this.swapMode.is("None")) {
            this.jumpSlot = this.blockSlot;
        }
        if (this.blockSlot == NO_BLOCK) {
            endClutch(true);
            this.blockSlot = NO_BLOCK;
            instance.getRotationManager().clearRequest(this);
            this.blockPos = null;
            this.direction = null;
            this.snapDelay = 0;
            this.snapDelayTarget = null;
            return;
        }

        if (mc.player.onGround()) {
            this.airTicks = 0;
        } else {
            this.airTicks++;
        }

        if (this.autoSneak.getValue()) {
            updateSneak();
        }

        if (snapActive() && this.snapJump && mc.player.onGround()) {
            endClutch(false);
            this.blockPos = null;
            this.direction = null;
            requestRotation(new float[]{mc.player.getYRot(), mc.player.getXRot()}, 180F);
            return;
        }

        if (tellyActive()) endClutch(true);
        else updateClutch();
        if (snapActive() && this.clutchPlayer == mc.player) {
            // A frozen player has no useful forward path. Replan from the real feet each
            // tick so a side block placed last tick becomes a support for the next one.
            this.blockPos = null;
            this.direction = null;
            this.snapDelay = 0;
            if (!handleSelfRescue()) {
                endClutch(true);
                instance.getRotationManager().clearRequest(this);
            }
            return;
        }
        getBlockInfo();

        if (snapActive()) {
            if ((this.selfRescue.getValue() || this.airRescue.getValue()) && handleSelfRescue()) return;
            handleSnap();
            return;
        }

        if (tellyActive()) {
            handleTelly();
            return;
        }

        if ((this.selfRescue.getValue() || this.airRescue.getValue()) && handleSelfRescue()) return;
        handleNormal();
    }

    // Adapted from Leader Lite's Scaffold.updateClutch and Air Rescue.
    private void updateClutch() {
        LocalPlayer player = mc.player;
        if (player != this.clutchPlayer && this.clutchPlayer != null) {
            endClutch(false);
        }
        if (this.clutchPlayer == player && snapActive() && hasSupportBelow(2)) {
            endClutch(false);
            return;
        }
        if (!this.selfRescue.getValue() || !this.clutch.getValue() || tellyActive() || !player.isAlive() || player.onGround()
                || player.isPassenger() || player.getAbilities().flying || player.isInWater() || player.isFallFlying()
                || mc.gui.screen() != null || !canUseBlockResult() || (player.horizontalCollision && !snapActive())
                || player.fallDistance <= 2D || hasSupportBelow(this.onlyVoid.getValue() ? 128 : 2)) {
            endClutch(true);
            return;
        }
        if (this.clutchPlayer != null) {
            if (player.tickCount >= this.clutchUntil || player.getDeltaMovement().y > 0D
                    || player.getDeltaMovement().horizontalDistanceSqr() > 0.01D) endClutch(true);
            return;
        }
        if (player.getDeltaMovement().y >= 0D
                || !mc.level.noCollision(player, player.getBoundingBox().move(0D, 1D, 0D))) return;
        this.clutchPlayer = player;
        this.clutchMotion = player.getDeltaMovement();
        this.clutchUntil = player.tickCount + CLUTCH_TICKS;
    }

    private boolean hasSupportBelow(int depth) {
        return hasLandingAbove(mc.player.getY() - depth);
    }

    private boolean hasLandingAbove(double bottom) {
        AABB feet = mc.player.getBoundingBox();
        if (bottom >= feet.minY + 1.0E-7D) return false;
        AABB landing = ScaffoldAim.feet(feet, bottom);
        return !mc.level.noBlockCollision(mc.player, landing);
    }

    private void endClutch(boolean restore) {
        if (restore && this.clutchPlayer != null && this.clutchPlayer == mc.player
                && mc.player.isAlive() && !mc.player.onGround() && !mc.player.isPassenger()
                && !mc.player.getAbilities().flying && !mc.player.isFallFlying() && !mc.player.isInWater()
                && mc.player.getDeltaMovement().y <= 0D && mc.player.getDeltaMovement().lengthSqr() < 0.01D) {
            mc.player.setDeltaMovement(this.clutchMotion);
        }
        this.clutchPlayer = null;
        this.clutchMotion = null;
    }

    @EventTarget
    public void onClutchMove(MoveEvent event) {
        if (this.clutchPlayer == null || this.clutchPlayer != mc.player) {
            if (snapActive() && this.snapEdgeGuard.getValue()) guardSnapEdge(event);
            return;
        }
        if (mc.player.onGround() || event.getY() > 0D) {
            endClutch(false);
            return;
        }
        event.setX(0D);
        event.setY(0D);
        event.setZ(0D);
        mc.player.setDeltaMovement(Vec3.ZERO);
    }

    private void guardSnapEdge(MoveEvent event) {
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null || !player.onGround() || !player.isAlive()
                || player.isPassenger() || player.getAbilities().flying || player.isFallFlying()
                || player.isInWater() || player.isInLava() || player.onClimbable() || player.noPhysics
                || event.getY() > 0D || jumpKeyDown() || mc.gui.screen() != null) return;
        double dx = event.getX(), dz = event.getZ();
        if (dx * dx + dz * dz < 1.0E-10D) return;

        // Placement already ran this tick. Check actual collision, including slabs and stairs,
        // rather than assuming a selected face means a block was successfully placed.
        AABB feet = player.getBoundingBox();
        AABB sole = ScaffoldAim.feet(feet, feet.minY - 0.55D);
        if (!mc.level.noBlockCollision(player, sole.move(dx, 0D, dz))) return;
        double fraction = SnapPath.supportedFraction(t ->
                !mc.level.noBlockCollision(player, sole.move(dx * t, 0D, dz * t)));
        event.setX(dx * fraction);
        event.setZ(dz * fraction);
    }

    private boolean handleSelfRescue() {
        if (mc.gui.screen() != null || !canUseBlockResult() || !mc.player.isAlive() || mc.player.isPassenger()
                || mc.player.getAbilities().flying || mc.player.isInWater() || mc.player.isFallFlying()) return false;
        boolean snap = snapActive();
        boolean hasTarget = this.blockPos != null && this.direction != null;

        Vec3 motion = mc.player.getDeltaMovement();
        boolean grounded = mc.player.onGround();
        boolean falling = this.clutchPlayer != null || !grounded && motion.y < -0.1D;
        BlockPos base = mc.player.blockPosition().below();
        // An ordinary jump over the bridge is not a rescue. Do not replace a planned
        // placement with a neighbouring one or skip Snap's configured delay.
        if (snap && (grounded || hasTarget || this.snapJump && mc.player.getY() >= this.surfaceY - 0.01D
                || (!falling && !this.snapRescuePending)
                || hasSupportBelow(2))) return false;
        // Normal bridges already have a target under the feet. An open side
        // or a regular jump is not a reason to search the surrounding cells.
        if (normalActive() && (grounded || hasTarget || !falling
                || hasLandingAbove(mc.player.getY() - 2D))) return false;
        boolean edge = grounded && !tellyActive() && atBridgeEdge(base);
        boolean fast = !tellyActive() && motion.horizontalDistanceSqr() >= 2.25D;
        boolean urgent = this.selfRescue.getValue() && (falling || fast || edge && !hasSupportBelow(1));
        boolean fallback = this.airRescue.getValue() && !tellyActive() && (!grounded || edge);
        if (!urgent && !fallback) return false;
        if (tellyActive() && !falling) return false;

        Vec3 eye = mc.player.getEyePosition();
        float[] reference = RotationManager.currentRotations;
        BlockHitResult hit = raycast(reference);
        boolean snapRescue = snap && !grounded && (this.snapRescuePending || falling);
        if (hasTarget && !snapRescue && this.clutchPlayer == null && !fast && this.blockPos.getY() <= predictY(2)
                && hitsFace(hit, this.blockPos, this.direction)
                && canPlaceSnap(hit, this.blockPos.relative(this.direction), snapHand(), snapStack())) return false;
        if (hasTarget && !snapRescue && !urgent && this.rotation != null) {
            BlockPos target = this.blockPos.relative(this.direction);
            BlockHitResult planned = raycast(this.rotation);
            if (hitsFace(planned, this.blockPos, this.direction)
                    && canPlaceSnap(planned, target, snapHand(), snapStack())) return false;
        }

        // Keep the bridge height while jumping. A falling player needs support at their actual feet.
        if (!falling || normalActive()) base = base.atY(getYLevel());
        var search = new SnapSearch(eye, reference, hit, snapHand(), snapStack(), fallback || snapRescue);
        SnapPlacement rescue = findSnapPlacement(base, search);
        if (rescue == null && hasTarget) {
            rescue = checkSnapBlock(this.blockPos.relative(this.direction), search, null);
        }
        if (rescue == null) return false;
        this.emergencyPlacement = true;
        this.blockPos = rescue.support();
        this.direction = rescue.face();
        this.rotation = rescue.rotation();
        if (snap) handleSnap();
        else requestRotation(this.rotation, 180F);
        return true;
    }

    // Leader Lite also retries when the player's centre is within 0.15 blocks of an open edge.
    private boolean atBridgeEdge(BlockPos base) {
        if (mc.level.getBlockState(base).canBeReplaced()) return true;
        int dx = edgeOffset(mc.player.getX() - base.getX());
        int dz = edgeOffset(mc.player.getZ() - base.getZ());
        return (dx != 0 || dz != 0) && mc.level.getBlockState(base.offset(dx, 0, dz)).canBeReplaced();
    }

    private static int edgeOffset(double fraction) {
        return fraction < 0.15D ? -1 : fraction > 0.85D ? 1 : 0;
    }

    private void handleTelly() {
        if (mc.player.onGround() && (this.strafeInput != 0.0F || this.forwardInput != 0.0F)) {
            float pitch = this.rotation != null ? this.rotation[1] : mc.player.getXRot();
            float yaw = this.degrees45.getValue() ? snap45(this.rawInputYaw) : this.rawInputYaw;
            requestRotation(new float[]{yaw, pitch}, this.rotationBackSpeed.getValue());
            return;
        }

        this.rotation = getRotation(this.blockPos, this.direction);
        if (this.rotation == null) return;

        float speed = this.rotationSpeed.getValue();
        if (this.rotationMode.is("Hypixel")) {
            speed = this.airTicks <= 1 ? 127.0F : 35.0F;
        } else if (this.rotationMode.is("Heypixel")) {
            speed = this.airTicks <= 1 ? this.rotationSpeed.getValue() : this.rotationSpeed2.getValue();
        }

        requestRotation(this.rotation, speed);
    }

    private void handleNormal() {
        if (this.rotationMode.is("Strict")) {
            if (this.blockPos != null && this.direction != null) {
                float[] target = findRotation(this.blockPos, this.direction,
                        this.rotation != null ? this.rotation
                                : new float[]{mc.player.getYRot(), mc.player.getXRot()});
                if (target != null) this.rotation = target;
            }

            if (this.rotation == null) {
                this.rotation = new float[]{Mth.wrapDegrees(mc.player.getYRot() - 135.0F), 82.0F};
            }
            requestRotation(this.rotation, 180.0F);
            return;
        }

        if (this.blockPos == null || this.direction == null) return;

        requestRotation(this.rotation, this.rotationSpeed.getValue());
    }

    private void handleSnap() {
        if (this.blockPos != null && this.direction != null && this.rotation != null) {
            BlockPos target = this.blockPos.relative(this.direction);
            if (!target.equals(this.snapDelayTarget)) {
                this.snapDelayTarget = target;
                this.snapDelay = 0;
            }
            this.snapPitch = this.rotation[1];
            boolean landing = this.snapJump && !this.emergencyPlacement && landingNeedsBlock(target);
            if (landing && (this.airRescue.getValue() || this.selfRescue.getValue())) {
                this.emergencyPlacement = true;
            }
            if (this.snapJump && !this.emergencyPlacement && !landing) {
                BlockHitResult previous = raycast(RotationManager.serverRotations);
                if (previous == null || !previous.getBlockPos().equals(this.blockPos)) {
                    prepareJumpAim(this.blockPos);
                    return;
                }
            }
            this.snapReady = true;
            requestRotation(this.rotation, 180F);
            return;
        }
        this.snapDelay = 0;
        this.snapDelayTarget = null;
        if (this.snapJump && this.hasGroundLevel && mc.player.getY() >= this.surfaceY) {
            BlockPos base = BlockPos.containing(mc.player.getX(), getYLevel(), mc.player.getZ());
            if (!mc.level.getBlockState(base).canBeReplaced()) {
                prepareJumpAim(base);
                return;
            }
        }
        // Only replace the idle return. Target acquisition and sprint scoring stay unchanged.
        if (this.holdDiagonal.getValue() && this.rotation != null) {
            Vec3 input = predictMovement();
            if (SnapPath.diagonalHeading(input.x, input.z)) {
                requestRotation(this.rotation, 180F);
                return;
            }
        }
        float[] current = RotationManager.currentRotations;
        if (Float.isNaN(this.snapPitch)) this.snapPitch = current[1];
        float yaw = ScaffoldAim.nearestDiagonalYaw(mc.player.getYRot(), current[0]);
        requestRotation(new float[]{yaw, this.snapPitch}, this.rotationSpeed.getValue());
    }

    private boolean landingNeedsBlock(BlockPos target) {
        Vec3 velocity = mc.player.getDeltaMovement();
        if (velocity.y >= 0D) return false;
        AABB feet = mc.player.getBoundingBox();
        double top = target.getY() + 1D;
        for (int tick = 0; tick < 2; tick++) {
            feet = feet.move(velocity);
            if (feet.minY <= top) {
                AABB landing = ScaffoldAim.feet(feet.move(0D, top - feet.minY, 0D), top - 0.55D);
                return mc.level.noBlockCollision(mc.player, landing);
            }
            velocity = new Vec3(velocity.x * 0.91D, (velocity.y - 0.08D) * 0.98D, velocity.z * 0.91D);
        }
        return false;
    }

    private void prepareJumpAim(BlockPos support) {
        Vec3 eye = mc.player.getEyePosition().add(mc.player.getDeltaMovement());
        Vec3 center = Vec3.atCenterOf(support);
        float[] aim = PlaceInfo.rotationTo(eye, center);
        float aligned = mc.player.getYRot() + snap45(Mth.wrapDegrees(aim[0] - mc.player.getYRot()));
        Vec3 projected = eye.add(Vec3.directionFromRotation(aim[1], aligned).scale(mc.player.blockInteractionRange()));
        if (new AABB(support).clip(eye, projected).isPresent()) aim[0] = aligned;
        requestRotation(ScaffoldAim.quantize(RotationManager.currentRotations, aim, mc.options.sensitivity().get()), 180F);
    }

    @EventTarget
    public void onEarlyPlace(EarlyPlaceEvent event) {
        if (mc.player == null || mc.level == null || mc.gameMode == null || this.blockPos == null) return;
        if (this.lastPlaceTick == mc.player.tickCount || event.isPlaced()) return;
        if (snapActive() && !this.snapReady) return;
        if (!instance.getRotationManager().isActiveFor(this)) return;
        if (!this.emergencyPlacement && tellyActive() && this.airTicks <= this.tellyTicks.getValue().intValue()) return;
        if (!this.emergencyPlacement && snapActive() && this.snapDelay < this.snapPlaceDelay.getValue().intValue()) {
            this.snapDelay++;
            return;
        }
        if (place(new float[]{event.getYaw(), event.getPitch()})) {
            if (snapActive() && this.snapJump && this.blockPos.relative(this.direction).getY() > this.yLevel) {
                this.steppedUp = true;
            }
            event.markPlaced();
            if (this.clutchPlayer != null) {
                if (snapActive()) {
                    BlockPos placed = this.blockPos.relative(this.direction);
                    // A side step is not a landing. Release only once the new collision
                    // actually intercepts the fall, including a landing on a lower layer.
                    if (hasLandingAbove(placed.getY())) endClutch(false);
                } else if (hasSupportBelow(2)) endClutch(true);
            }
            this.snapDelay = 0;
            this.snapDelayTarget = null;
            this.snapRescuePending = false;
            this.blockPos = null;
            this.direction = null;
        }
    }

    private BlockHitResult raycast(float[] rotation) {
        Vec3 eye = mc.player.getEyePosition();
        Vec3 end = eye.add(Vec3.directionFromRotation(rotation[1], rotation[0])
                .scale(mc.player.blockInteractionRange()));

        BlockHitResult hit = mc.level.clip(new ClipContext(eye, end,
                ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));

        return hit.getType() == HitResult.Type.BLOCK ? hit : null;
    }

    private static float snap45(float yaw) {
        return Mth.wrapDegrees(Math.round(yaw / 45.0F) * 45.0F);
    }

    private void requestRotation(float[] target, float speed) {
        Priority priority = this.emergencyPlacement ? Priority.RESCUE
                : this.blockPos != null && this.direction != null ? Priority.SCAFFOLD : Priority.LOW;
        instance.getRotationManager().request(this, target, speed, correction(), SmoothMode.LINEAR, priority);
    }

    private boolean place(float[] rotations) {
        if (this.blockPos == null || this.direction == null || !canUseBlockResult()
                || this.lastPlaceTick == mc.player.tickCount || mc.gui.screen() != null
                || !mc.player.isAlive() || mc.player.isSpectator() || mc.player.isUsingItem()) return false;
        if (!mc.level.getBlockState(this.blockPos.relative(this.direction)).canBeReplaced()) return false;
        if (!this.emergencyPlacement && isPlaceDelayed()) return false;

        BlockHitResult hit = raycast(rotations);
        if (hitsFace(hit, this.blockPos, this.direction)) {
            if (!canPlaceSnap(hit, this.blockPos.relative(this.direction), snapHand(), snapStack(), rotations[0])) return false;
            return performPlace(hit, rotations);
        }
        if (this.emergencyPlacement || snapActive() || this.rotationMode.is("Strict") || this.raycast.is("Strict")) return false;
        if (this.raycast.is("Normal") && (hit == null || !this.blockPos.equals(hit.getBlockPos()))) return false;
        BlockHitResult fallback = new BlockHitResult(getFaceCenter(this.blockPos, this.direction), this.direction, this.blockPos, false);
        return canPlaceSnap(fallback, this.blockPos.relative(this.direction), snapHand(), snapStack(), rotations[0])
                && performPlace(fallback, rotations);
    }

    private boolean performPlace(BlockHitResult hit, float[] rotations) {
        if (ActionWindow.isUsed()) return false;
        InteractionHand hand = swap();
        if (hand == null) return false;
        float yaw = mc.player.getYRot();
        float pitch = mc.player.getXRot();
        try {
            if (!ActionWindow.tryUse()) return false;
            mc.player.setYRot(rotations[0]);
            mc.player.setXRot(rotations[1]);
            InteractionResult result = mc.gameMode.useItemOn(mc.player, hand, hit);
            if (result.consumesAction()) {
                this.lastPlaceTick = mc.player.tickCount;
                swing(hand);
                this.placeTimer.reset();
                this.nextPlaceDelay = samplePlaceDelay();
            }
            return result.consumesAction();
        } finally {
            mc.player.setYRot(yaw);
            mc.player.setXRot(pitch);
            swapBack();
        }
    }

    private boolean isPlaceDelayed() {
        return this.placeTimer.getTime() < this.nextPlaceDelay;
    }

    private int samplePlaceDelay() {
        int min = Math.min(this.placeDelayMin.getValue().intValue(), this.placeDelayMax.getValue().intValue());
        int max = Math.max(this.placeDelayMin.getValue().intValue(), this.placeDelayMax.getValue().intValue());
        return min == max ? min : min + this.random.nextInt(max - min + 1);
    }

    private void getBlockInfo() {
        this.lengthSqr = mc.player.blockInteractionRange() * mc.player.blockInteractionRange();
        this.blockPos = null;
        this.direction = null;

        Vec3 eye = mc.player.getEyePosition();
        int baseY = getYLevel();
        BlockPos base = BlockPos.containing(eye.x, baseY, eye.z);
        if (snapActive()) {
            float[] reference = RotationManager.currentRotations;
            var search = new SnapSearch(eye, reference, raycast(reference), snapHand(), snapStack(), false);
            SnapPlacement placement = null;
            if (this.snapJump && !this.steppedUp && !this.keepY.getValue() && jumpKeyDown()
                    && (this.tellyUp.getValue() || !walking() && !moving())
                    && mc.player.getY() >= this.surfaceY + 1D && mc.player.getDeltaMovement().y >= 0D
                    && !mc.level.getBlockState(base).canBeReplaced()) {
                placement = checkSnapBlock(base.above(), search, null);
            }
            if (placement == null) placement = findSnapPlacement(base, search);
            if (placement != null) {
                this.blockPos = placement.support();
                this.direction = placement.face();
                this.rotation = this.stableBackRotation.getValue() ? flatSnapRotation(placement, search) : placement.rotation();
            }
            return;
        }

        if (normalActive()) {
            findNormalPlacement(eye, base);
            return;
        }
        if (!mc.level.getBlockState(base).canBeReplaced()) {
            if (!mc.player.onGround()) return;

            Vec3 intendedMovement = predictMovement();
            Vec3 predictedMovement = mc.player.getDeltaMovement().add(intendedMovement.x, 0.0D,
                    intendedMovement.z);
            double horizontal = Math.hypot(predictedMovement.x, predictedMovement.z);
            if (horizontal < 1.0E-4D) return;
            double lookAhead = 0.75D / horizontal;
            BlockPos next = BlockPos.containing(eye.x + predictedMovement.x * lookAhead, baseY,
                    eye.z + predictedMovement.z * lookAhead);
            if (next.equals(base) || !mc.level.getBlockState(next).canBeReplaced()) return;
            checkBlock(eye, next);
            return;
        }

        if (checkBlock(eye, base)) return;

        for (int d = 1; d <= 6; d++) {
            if (checkBlock(eye, new BlockPos(base.getX(), baseY - d, base.getZ()))) {
                return;
            }

            for (int x = 0; x <= d; x++) {
                for (int z = 0; z <= (d - x); z++) {
                    int y = d - x - z;

                    for (int revX = 0; revX <= 1; revX++) {
                        for (int revZ = 0; revZ <= 1; revZ++) {
                            BlockPos pos = new BlockPos(
                                    base.getX() + (revX == 0 ? x : -x),
                                    baseY - y,
                                    base.getZ() + (revZ == 0 ? z : -z));

                            checkBlock(eye, pos);
                        }
                    }
                }
            }
        }
    }

    private void findNormalPlacement(Vec3 eye, BlockPos base) {
        if (!mc.level.getBlockState(base).canBeReplaced()) return;
        if (checkBlock(eye, base)) return;
        // Crossing a corner needs one connecting block. Only consider cells
        // that actually overlap the player, never the old six-block shell.
        AABB feet = mc.player.getBoundingBox();
        SnapPath.besideFeet(eye.x, eye.z, feet.getXsize() / 2, feet.getZsize() / 2,
                (x, z) -> checkBlock(eye, base.offset(x, 0, z)) ? Boolean.TRUE : null);
    }

    private SnapPlacement findSnapPlacement(BlockPos base, SnapSearch search) {
        if (!usableBlock(search.stack())) return null;
        if (snapActive()) return findSnapPathPlacement(base, search);
        if (normalActive()) {
            // Emergency placements must actually catch the player.
            for (int drop = 0; drop <= SNAP_MAX_DROP; drop++) {
                BlockPos below = base.below(drop);
                SnapPlacement result = checkSnapBlock(below, search, null);
                if (result != null) return result;
                AABB feet = mc.player.getBoundingBox();
                result = SnapPath.besideFeet(search.eye().x, search.eye().z, feet.getXsize() / 2, feet.getZsize() / 2,
                        (x, z) -> checkSnapBlock(below.offset(x, 0, z), search, null));
                if (result != null) return result;
            }
            return null;
        }

        boolean baseReplaceable = mc.level.getBlockState(base).canBeReplaced();
        Vec3 movement = mc.player.getDeltaMovement().add(predictMovement());
        double horizontal = Math.hypot(movement.x, movement.z);
        double reach = horizontal < 1.0E-4D ? 0.0D : 0.75D / horizontal;
        double dx = movement.x * reach;
        double dz = movement.z * reach;
        if (!baseReplaceable && dx == 0.0D && dz == 0.0D && !search.rescue()) return null;

        if (baseReplaceable) {
            SnapPlacement underfoot = checkSnapBlock(base, search, null);
            if (underfoot != null) return underfoot;
        }

        // During an air rescue the player can have no horizontal input. Keep looking at
        // the adjacent cells around the player so an existing bridge can be used as a
        // side support instead of restricting the search to the predicted movement path.
        if (search.rescue()) {
            int radius = 1;
            for (int drop = 0; drop <= SNAP_MAX_DROP; drop++) {
                SnapPlacement best = null;
                for (int x = base.getX() - radius; x <= base.getX() + radius; x++) {
                    for (int z = base.getZ() - radius; z <= base.getZ() + radius; z++) {
                        best = checkSnapBlock(new BlockPos(x, base.getY() - drop, z), search, best);
                    }
                }
                if (best != null) return best;
            }
        }

        AABB box = mc.player.getBoundingBox();
        int minX = Mth.floor(box.minX + Math.min(0.0D, dx));
        int maxX = Mth.floor(box.maxX + Math.max(0.0D, dx));
        int minZ = Mth.floor(box.minZ + Math.min(0.0D, dz));
        int maxZ = Mth.floor(box.maxZ + Math.max(0.0D, dz));
        int maxDrop = baseReplaceable || search.rescue() ? SNAP_MAX_DROP : 0;
        for (int drop = 0; drop <= maxDrop; drop++) {
            SnapPlacement best = null;
            for (int x = minX; x <= maxX; x++) {
                for (int z = minZ; z <= maxZ; z++) {
                    if (drop == 0 && x == base.getX() && z == base.getZ()) continue;
                    if (!baseReplaceable && (!search.rescue() || horizontal >= 1.0E-4D)
                            && (x - base.getX()) * dx + (z - base.getZ()) * dz <= 0.0D) continue;
                    if (!snapPathIntersects(box, dx, dz, x, z)) continue;
                    best = checkSnapBlock(new BlockPos(x, base.getY() - drop, z), search, best);
                }
            }
            if (best != null) return best;
        }
        return null;
    }

    // Refine only the winning side face.
    private float[] flatSnapRotation(SnapPlacement placement, SnapSearch search) {
        float[] original = placement.rotation();
        BlockPos support = placement.support();
        Direction face = placement.face();
        if (!mc.player.onGround() || jumpKeyDown() || !walking() || face.getStepY() != 0
                || support.getY() != Mth.floor(mc.player.getY()) - 1
                || mc.player.getDeltaMovement().dot(face.getUnitVec3()) <= 0D) return original;
        var shape = mc.level.getBlockState(support).getShape(mc.level, support, CollisionContext.of(mc.player));
        if (!Block.isShapeFullBlock(shape)) return original;

        BlockHitResult hit = raycast(original);
        if (!hitsFace(hit, support, face)) return original;
        Vec3 point = SnapPath.insetSideHit(search.eye(), support, face, hit.getLocation(), this.snapPitch);
        float[] refined = matchingSnapRotation(PlaceInfo.rotationTo(search.eye(), point), support.relative(face), support, face, search);
        if (refined == null) return original;
        // A lateral shift can cross a movement-correction boundary, even when
        // both candidates still allow sprinting. Keep the same input sector.
        if (correction() == MovementCorrection.Silent) {
            float camera = mc.player.getYRot();
            var oldKeys = MovementUtil.correctedInput(forwardInput, strafeInput, camera - original[0]);
            var newKeys = MovementUtil.correctedInput(forwardInput, strafeInput, camera - refined[0]);
            if (oldKeys.x != newKeys.x || oldKeys.y != newKeys.y) return original;
        }
        if (this.rotation != null && aimCost(refined, this.rotation) > aimCost(original, this.rotation)) return original;
        BlockHitResult checked = raycast(refined);
        return hitsFace(checked, support, face)
                && canPlaceSnap(checked, support.relative(face), search.hand(), search.stack()) ? refined : original;
    }

    private SnapPlacement findSnapPathPlacement(BlockPos base, SnapSearch search) {
        if (search.rescue() && this.clutchPlayer == mc.player) {
            return findClutchPlacement(base, search);
        }
        if (mc.level.getBlockState(base).canBeReplaced()) {
            SnapPlacement underfoot = checkSnapBlock(base, search, null);
            if (underfoot != null) return underfoot;
            if (!search.rescue()) {
                if (this.snapJump) return findJumpConnection(base, search);
                AABB feet = mc.player.getBoundingBox();
                return SnapPath.besideFeet(mc.player.getX(), mc.player.getZ(),
                        feet.getXsize() * 0.5D, feet.getZsize() * 0.5D,
                        (x, z) -> checkSnapBlock(base.offset(x, 0, z), search, null));
            }
        } else if (search.rescue()) {
            return null;
        }

        if (search.rescue()) {
            // Only a block overlapping the actual footprint can arrest a vertical fall.
            AABB box = mc.player.getBoundingBox();
            for (int drop = 0; drop <= SNAP_MAX_DROP; drop++) {
                SnapPlacement best = null;
                for (int x = Mth.floor(box.minX + SNAP_PATH_INSET); x <= Mth.floor(box.maxX - SNAP_PATH_INSET); x++) {
                    for (int z = Mth.floor(box.minZ + SNAP_PATH_INSET); z <= Mth.floor(box.maxZ - SNAP_PATH_INSET); z++) {
                        if (drop == 0 && x == base.getX() && z == base.getZ()) continue;
                        best = checkSnapBlock(new BlockPos(x, base.getY() - drop, z), search, best);
                    }
                }
                if (best != null) return best;
            }
            return null;
        }

        Vec3 input = predictMovement();
        Vec3 velocity = mc.player.getDeltaMovement().add(input);
        SnapPath path = SnapPath.ahead(mc.player.getX(), mc.player.getZ(), velocity.x, velocity.z,
                snapRange.getValue(), input.horizontalDistanceSqr() > 0D);
        if (!path.crossesEdge()) return null;
        BlockPos next = base.offset(path.x(), 0, path.z());
        if (!mc.level.getBlockState(next).canBeReplaced()) return null;
        SnapPlacement direct = checkSnapBlock(next, search, null);
        if (direct != null || !path.diagonal()) return direct;
        // A diagonal gap needs just one side support. Never fill both sides of the corner.
        BlockPos first = base.offset(path.firstX(), 0, path.firstZ());
        BlockPos other = base.offset(path.x() - path.firstX(), 0, path.z() - path.firstZ());
        if (!mc.level.getBlockState(first).canBeReplaced() || !mc.level.getBlockState(other).canBeReplaced()) return null;
        SnapPlacement step = checkSnapBlock(first, search, null);
        return step != null ? step : checkSnapBlock(other, search, null);
    }

    private SnapPlacement findJumpConnection(BlockPos base, SnapSearch search) {
        Vec3 motion = mc.player.getDeltaMovement();
        if (motion.horizontalDistanceSqr() < 1.0E-6D) return null;
        return SnapPath.connection(base, mc.player.position(), motion,
                pos -> !mc.level.getBlockState(pos).canBeReplaced(),
                pos -> checkSnapBlock(pos, search, null));
    }

    private SnapPlacement findClutchPlacement(BlockPos base, SnapSearch search) {
        AABB feet = mc.player.getBoundingBox();
        double reach = mc.player.blockInteractionRange();
        this.lengthSqr = reach * reach;
        int budget = this.clutchUntil - mc.player.tickCount;
        if (!mc.player.getAbilities().instabuild) {
            int blocks = 0;
            ItemStack offhand = mc.player.getOffhandItem();
            if (usableBlock(offhand)) blocks += offhand.getCount();
            var inventory = mc.player.getInventory();
            for (int i = 0; i < 9 && blocks < budget; i++) {
                if (this.swapMode.is("None") && i != inventory.getSelectedSlot()) continue;
                ItemStack stack = inventory.getItem(i);
                if (usableBlock(stack)) blocks += stack.getCount();
            }
            budget = Math.min(budget, blocks);
        }
        // A path can only pass through replaceable cells. The outermost cell must be
        // placeable now; never use a hypothetical support for a click.
        return SnapRescuePath.find(
                Mth.floor(feet.minX + SNAP_PATH_INSET) - base.getX(),
                Mth.floor(feet.maxX - SNAP_PATH_INSET) - base.getX(),
                Mth.floor(feet.minZ + SNAP_PATH_INSET) - base.getZ(),
                Mth.floor(feet.maxZ - SNAP_PATH_INSET) - base.getZ(),
                Math.min(SNAP_MAX_DROP, Mth.floor(reach)), Math.min(4, Mth.floor(reach)), budget,
                (x, drop, z) -> {
                    BlockPos pos = base.offset(x, -drop, z);
                    return mc.level.isInWorldBounds(pos) && mc.level.getWorldBorder().isWithinBounds(pos)
                            && mc.level.getBlockState(pos).canBeReplaced()
                            && new AABB(pos).distanceToSqr(search.eye()) <= reach * reach;
                },
                (x, drop, z) -> checkSnapBlock(base.offset(x, -drop, z), search, null));
    }

    static boolean snapPathIntersects(AABB box, double dx, double dz, int x, int z) {
        Vec3 center = box.getCenter();
        double halfWidth = box.getXsize() * 0.5D;
        double halfDepth = box.getZsize() * 0.5D;
        // The center enters this expanded cell exactly when the player's footprint overlaps it.
        AABB cell = new AABB(x - halfWidth + SNAP_PATH_INSET, -1.0D, z - halfDepth + SNAP_PATH_INSET,
                x + 1.0D + halfWidth - SNAP_PATH_INSET, 1.0D, z + 1.0D + halfDepth - SNAP_PATH_INSET);
        Vec3 start = new Vec3(center.x, 0.0D, center.z);
        Vec3 end = start.add(dx, 0.0D, dz);

        return cell.contains(start) || cell.contains(end) || cell.clip(start, end).isPresent();
    }

    private SnapPlacement checkSnapBlock(BlockPos target, SnapSearch search, SnapPlacement best) {
        if (!mc.level.isInWorldBounds(target) || !mc.level.getWorldBorder().isWithinBounds(target)
                || !mc.level.getBlockState(target).canBeReplaced()) return best;

        for (Direction face : Direction.values()) {
            BlockPos support = target.relative(face.getOpposite());
            BlockState state = mc.level.getBlockState(support);
            if (state.canBeReplaced() || state.getCollisionShape(mc.level, support).isEmpty()
                    || state.hasBlockEntity() || state.getMenuProvider(mc.level, support) != null
                    || state.is(Blocks.NOTE_BLOCK) || state.is(Blocks.RESPAWN_ANCHOR)) continue;

            float[] candidate = findSnapRotation(target, support, face, state, search);
            if (candidate != null && (best == null || betterRotation(candidate, best.rotation(), search))) {
                best = new SnapPlacement(support, face, candidate);
            }
        }
        return best;
    }

    private float[] findSnapRotation(BlockPos target, BlockPos support, Direction face, BlockState state,
                                     SnapSearch search) {
        if (this.snapJump && !search.rescue() && state.isCollisionShapeFullBlock(mc.level, support)) {
            float[] aligned = jumpFaceRotation(target, support, face, search);
            if (aligned != null) return aligned;
        }
        float[] best = hitsFace(search.referenceHit(), support, face)
                && canPlaceSnap(search.referenceHit(), target, search.hand(), search.stack())
                ? search.reference() : null;
        boolean rescue = search.rescue();
        if (rescue && best != null) return best;
        boolean clutchSearch = rescue && snapActive() && this.clutchPlayer == mc.player;
        boolean sideStep = clutchSearch && !snapPathIntersects(mc.player.getBoundingBox(), 0, 0,
                target.getX(), target.getZ());
        double[] samples = rescue && !sideStep ? RESCUE_SAMPLES : EDGE_SAMPLES;
        for (AABB bounds : state.getShape(mc.level, support, CollisionContext.of(mc.player)).toAabbs()) {
            Vec3 center = facePoint(support, face, bounds, 0.5D, 0.5D);
            if (search.eye().subtract(center).dot(face.getUnitVec3()) < 0.0D) continue;
            if (clutchSearch) {
                // Try the centre before probing edges. Bound raycasts when checking many cells.
                float[] rotation = matchingSnapRotation(PlaceInfo.rotationTo(search.eye(), center), target, support, face, search);
                if (rotation != null) return rotation;
            }
            for (double u : samples) {
                for (double v : samples) {
                    Vec3 point = facePoint(support, face, bounds, u, v);
                    if (rescue) point = point.subtract(face.getUnitVec3().scale(0.001D));
                    if (search.eye().distanceToSqr(point) > this.lengthSqr + 0.01D) continue;
                    float[] candidate = PlaceInfo.rotationTo(search.eye(), point);
                    candidate = ScaffoldAim.quantize(search.reference(), candidate, mc.options.sensitivity().get());
                    if (!betterRotation(candidate, best, search)) continue;
                    candidate = matchingSnapRotation(candidate, target, support, face, search);
                    if (candidate != null && betterRotation(candidate, best, search)) {
                        if (clutchSearch) return candidate;
                        best = candidate;
                    }
                }
            }
        }
        return best;
    }

    private float[] jumpFaceRotation(BlockPos target, BlockPos support, Direction face, SnapSearch search) {
        Vec3 eye = search.eye();
        Vec3 center = getFaceCenter(support, face);
        Vec3 normal = face.getUnitVec3();
        double distance = eye.subtract(center).dot(normal);
        if (distance <= 0D) return null;
        float camera = mc.player.getYRot();
        float direct = PlaceInfo.rotationTo(eye, center)[0];
        float nearest = camera + snap45(Mth.wrapDegrees(direct - camera));
        for (int offset : JUMP_YAW_OFFSETS) {
            float yaw = nearest + offset;
            Vec3 horizontal = Vec3.directionFromRotation(0F, yaw);
            double run;
            if (face.getAxis().isVertical()) {
                run = Math.max(0D, center.subtract(eye).dot(horizontal));
            } else {
                double forward = -horizontal.dot(normal);
                if (forward < 1.0E-4D) continue;
                run = distance / forward;
            }
            Vec3 intersection = eye.add(horizontal.scale(run));
            if (Math.abs(intersection.x - center.x) > 0.5D || Math.abs(intersection.z - center.z) > 0.5D) continue;
            float pitch = (float) Math.toDegrees(Math.atan2(eye.y - center.y, run));
            float[] result = matchingSnapRotation(new float[]{yaw, pitch}, target, support, face, search);
            if (result != null) return result;
        }
        return null;
    }

    private boolean canPlaceSnap(BlockHitResult hit, BlockPos target, InteractionHand hand, ItemStack stack) {
        if (hit == null) return false;
        Vec3 delta = hit.getLocation().subtract(mc.player.getEyePosition());
        float yaw = (float) (Math.toDegrees(Math.atan2(delta.z, delta.x)) - 90D);
        return canPlaceSnap(hit, target, hand, stack, yaw);
    }

    private float[] matchingSnapRotation(float[] targetRotation, BlockPos target, BlockPos support, Direction face,
                                         SnapSearch search) {
        return ScaffoldAim.matching(search.reference(), targetRotation, mc.options.sensitivity().get(), candidate -> {
            BlockHitResult hit = raycast(candidate);
            return hitsFace(hit, support, face) && canPlaceSnap(hit, target, search.hand(), search.stack(), candidate[0]);
        });
    }

    private boolean canPlaceSnap(BlockHitResult hit, BlockPos target, InteractionHand hand, ItemStack stack, float yaw) {
        if (hit == null || hit.getType() != HitResult.Type.BLOCK || hit.isInside() || !usableBlock(stack)
                || !(stack.getItem() instanceof BlockItem item)
                || !mc.level.isInWorldBounds(target) || !mc.level.getWorldBorder().isWithinBounds(target)
                || mc.player.getEyePosition().distanceToSqr(hit.getLocation())
                        > mc.player.blockInteractionRange() * mc.player.blockInteractionRange()) return false;
        boolean lockHeight = this.keepY.getValue() && !this.emergencyPlacement && !this.tellyUpActive;
        double top = this.hasGroundLevel ? this.surfaceY : target.getY() + 1D;
        if (!ScaffoldAim.preciseHit(item.getBlock() instanceof SlabBlock, item.getBlock() instanceof StairBlock,
                target, hit, lockHeight, top)) return false;

        BlockPlaceContext context = new BlockPlaceContext(mc.player, hand, stack, hit) {
            @Override
            public Direction getHorizontalDirection() {
                return Direction.fromYRot(yaw);
            }

            @Override
            public float getRotation() {
                return yaw;
            }
        };
        if (!context.canPlace()) return false;
        context = item.updatePlacementContext(context);
        if (context == null || !context.getClickedPos().equals(target)) return false;

        BlockState placement = item.getBlock().getStateForPlacement(context);
        return placement != null && placement.canSurvive(mc.level, target)
                && mc.level.isUnobstructed(placement, target, CollisionContext.of(mc.player));
    }

    private InteractionHand snapHand() {
        return this.blockSlot == OFFHAND ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
    }

    private ItemStack snapStack() {
        if (this.blockSlot == OFFHAND) return mc.player.getOffhandItem();
        if (this.blockSlot < 0) return ItemStack.EMPTY;
        var inventory = mc.player.getInventory();
        return this.swapMode.is("None") ? inventory.getSelectedItem() : inventory.getItem(this.blockSlot);
    }

    private boolean checkBlock(Vec3 eye, BlockPos pos) {
        if (pos.getY() > getYLevel()) return false;
        if (!mc.level.getBlockState(pos).canBeReplaced()) return false;

        if (!mc.level.isInWorldBounds(pos) || !mc.level.getWorldBorder().isWithinBounds(pos)) return false;
        boolean found = false;
        float[] reference = RotationManager.currentRotations;
        float bestCost = Float.MAX_VALUE;

        for (Direction dir : Direction.values()) {
            BlockPos support = pos.relative(dir);

            BlockState state = mc.level.getBlockState(support);
            if (state.getCollisionShape(mc.level, support).isEmpty()) continue;
            if (state.canBeReplaced() || state.getMenuProvider(mc.level, support) != null || state.hasBlockEntity()
                    || state.is(Blocks.NOTE_BLOCK) || state.is(Blocks.RESPAWN_ANCHOR)) continue;

            Direction face = dir.getOpposite();
            if (face == Direction.UP && moving() && !jumpKeyDown()) continue;

            float[] candidate = findRotation(support, face, reference);
            if (candidate == null) continue;

            float cost = aimCost(candidate, reference);
            if (cost >= bestCost) continue;
            bestCost = cost;
            this.blockPos = support;
            this.direction = face;
            this.rotation = candidate;
            found = true;
        }

        return found;
    }

    private float[] getRotation(BlockPos pos, Direction face) {
        if (this.rotation == null) {
            return new float[]{Mth.wrapDegrees(mc.player.getYRot() - 135.0F), 82.0F};
        }
        if (!onAir() || pos == null || face == null) return this.rotation;

        return findRotation(pos, face, this.rotation);
    }

    private static float aimCost(float[] candidate, float[] reference) {
        return Math.abs(Mth.wrapDegrees(candidate[0] - reference[0])) + Math.abs(candidate[1] - reference[1]);
    }

    private static float rescueCost(float[] candidate, float[] reference) {
        float yaw = Mth.wrapDegrees(candidate[0] - reference[0]);
        float pitch = candidate[1] - reference[1];
        return yaw * yaw + pitch * pitch;
    }

    private boolean betterRotation(float[] candidate, float[] best, SnapSearch search) {
        if (best == null) return true;
        float[] reference = search.reference();
        if (search.rescue()) return rescueCost(candidate, reference) < rescueCost(best, reference);
        if (snapActive()) {
            boolean candidateKeepsSprint = preservesSprint(candidate[0]);
            if (candidateKeepsSprint != preservesSprint(best[0])) return candidateKeepsSprint;
        }
        return aimCost(candidate, reference) < aimCost(best, reference);
    }

    private boolean preservesSprint(float yaw) {
        if (correction() != MovementCorrection.Silent) return this.forwardInput > 0.0F;
        float delta = Mth.wrapDegrees(mc.player.getYRot() - yaw);
        return MovementUtil.correctedForward(this.forwardInput, this.strafeInput, delta) > 0;
    }

    private float[] findRotation(BlockPos pos, Direction face, float[] reference) {
        if (mc.level == null || mc.player == null) return null;

        BlockState state = mc.level.getBlockState(pos);
        var shape = state.getShape(mc.level, pos, CollisionContext.of(mc.player));
        if (shape.isEmpty()) return null;

        Vec3 eye = mc.player.getEyePosition();
        float[] best = null;
        for (AABB bounds : shape.toAabbs()) {
            Vec3 center = facePoint(pos, face, bounds, 0.5D, 0.5D);
            if (eye.subtract(center).dot(face.getUnitVec3()) < 0D) continue;
            for (double u : FACE_SAMPLES) {
                for (double v : FACE_SAMPLES) {
                    Vec3 point = facePoint(pos, face, bounds, u, v);
                    if (eye.distanceToSqr(point) > this.lengthSqr + 0.01D) continue;
                    float[] candidate = ScaffoldAim.matching(reference, PlaceInfo.rotationTo(eye, point),
                            mc.options.sensitivity().get(), rotation -> {
                                BlockHitResult hit = raycast(rotation);
                                return hitsFace(hit, pos, face)
                                        && canPlaceSnap(hit, pos.relative(face), snapHand(), snapStack(), rotation[0]);
                            });
                    if (candidate != null && (best == null || aimCost(candidate, reference) < aimCost(best, reference))) {
                        best = candidate;
                    }
                }
            }
        }

        return best;
    }

    static Vec3 facePoint(BlockPos pos, Direction face, AABB bounds, double u, double v) {
        double x = Mth.lerp(u, bounds.minX, bounds.maxX);
        double y = Mth.lerp(u, bounds.minY, bounds.maxY);
        double z = Mth.lerp(v, bounds.minZ, bounds.maxZ);
        return switch (face) {
            case WEST -> new Vec3(pos.getX() + bounds.minX, pos.getY() + y, pos.getZ() + z);
            case EAST -> new Vec3(pos.getX() + bounds.maxX, pos.getY() + y, pos.getZ() + z);
            case DOWN -> new Vec3(pos.getX() + x, pos.getY() + bounds.minY, pos.getZ() + z);
            case UP -> new Vec3(pos.getX() + x, pos.getY() + bounds.maxY, pos.getZ() + z);
            case NORTH -> new Vec3(pos.getX() + x, pos.getY() + Mth.lerp(v, bounds.minY, bounds.maxY),
                    pos.getZ() + bounds.minZ);
            case SOUTH -> new Vec3(pos.getX() + x, pos.getY() + Mth.lerp(v, bounds.minY, bounds.maxY),
                    pos.getZ() + bounds.maxZ);
        };
    }

    private static boolean hitsFace(BlockHitResult hit, BlockPos pos, Direction face) {
        return ScaffoldAim.hitsFace(hit, pos, face);
    }

    private static Vec3 getFaceCenter(BlockPos pos, Direction face) {
        return Vec3.atCenterOf(pos).add(face.getUnitVec3().scale(0.5D));
    }

    private boolean onAir() {
        Vec3 eye = mc.player.getEyePosition();
        BlockPos base = BlockPos.containing(eye.x, getYLevel(), eye.z);

        return mc.level.getBlockState(base).canBeReplaced();
    }

    private int getYLevel() {
        int current = ScaffoldAim.below(mc.player.getY(), mc.player.onGround());

        if (snapActive() && this.snapJump && this.hasGroundLevel && mc.player.getY() >= this.surfaceY - 0.01D) {
            return this.steppedUp ? this.yLevel + 1 : this.yLevel;
        }

        if (this.keepY.getValue() && this.hasGroundLevel && !this.tellyUpActive) {
            if (Math.abs(this.yLevel - current) <= 1.25D) {
                return this.yLevel;
            }
            return current;
        }

        if (!jumpKeyDown() && moving() && tellyActive()
                && Math.abs(this.yLevel - current) <= 1.25D) {
            return this.yLevel;
        }

        return current;
    }

    private Vec3 predictMovement() {
        float strafe = inputAxis(mc.options.keyLeft.isDown(), mc.options.keyRight.isDown()) * 0.98F;
        float forward = inputAxis(mc.options.keyUp.isDown(), mc.options.keyDown.isDown()) * 0.98F;

        float magnitude = strafe * strafe + forward * forward;
        if (magnitude < 1.0E-4F) return Vec3.ZERO;

        float scale = allowedHorizontalDistance() / Math.max(Mth.sqrt(magnitude), 1.0F);
        strafe *= scale;
        forward *= scale;

        float sin = Mth.sin(mc.player.getYRot() * ((float) Math.PI / 180.0F));
        float cos = Mth.cos(mc.player.getYRot() * ((float) Math.PI / 180.0F));

        return new Vec3(strafe * cos - forward * sin, 0.0D, forward * cos + strafe * sin);
    }

    private float allowedHorizontalDistance() {
        BlockPos below = mc.player.getBlockPosBelowThatAffectsMyMovement();
        float friction = mc.level.getBlockState(below).getBlock().getFriction();

        return mc.player.getSpeed() * (0.21600002F / (friction * friction * friction));
    }

    private static float inputAxis(boolean positive, boolean negative) {
        if (positive == negative) return 0.0F;
        return positive ? 1.0F : -1.0F;
    }

    private void updateSneak() {
        BlockPos under = BlockPos.containing(mc.player.getX(), mc.player.getY() - 0.1D, mc.player.getZ());

        if (mc.level.getBlockState(under).isAir()) {
            if (mc.player.onGround()) mc.options.keyShift.setDown(true);
        } else if (mc.player.onGround()) {
            mc.options.keyShift.setDown(false);
        }
    }

    private double predictY(int ticks) {
        double y = mc.player.getY();
        double motion = mc.player.getDeltaMovement().y;

        for (int i = 0; i < ticks; i++) {
            motion = (motion - 0.08D) * 0.98D;
            y += motion;
        }

        return y;
    }

    private int findBlockSlot() {
        if (usableBlock(mc.player.getOffhandItem())) {
            return OFFHAND;
        }

        if (this.jumpSlot >= 0 && usableBlock(mc.player.getInventory().getItem(this.jumpSlot))) {
            return this.jumpSlot;
        }
        return bestBlockSlot();
    }

    static boolean usableBlock(ItemStack stack) {
        if (stack == null || stack.isEmpty() || !ItemUtils.isValidItem(stack)
                || !(stack.getItem() instanceof BlockItem item)) return false;
        Block block = item.getBlock();
        BlockState state = block.defaultBlockState();
        return !(block instanceof FallingBlock) && !(block instanceof TntBlock) && !state.hasBlockEntity()
                && block != Blocks.CRAFTING_TABLE && block != Blocks.RESPAWN_ANCHOR
                && (block instanceof SlabBlock || block instanceof StairBlock
                        || state.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO));
    }

    private int bestBlockSlot() {
        int current = mc.player.getInventory().getSelectedSlot();
        if (this.swapMode.is("None")) {
            return usableBlock(mc.player.getInventory().getSelectedItem()) ? current : NO_BLOCK;
        }

        if (this.switchMode.is("Normal")) {
            for (int slot = 0; slot < 9; slot++) {
                if (usableBlock(mc.player.getInventory().getItem(slot))) return slot;
            }
            return NO_BLOCK;
        }

        if (this.switchMode.is("Threshold")) {
            ItemStack held = mc.player.getInventory().getItem(current);
            if (usableBlock(held) && held.getCount() > this.switchThreshold.getValue()) {
                return current;
            }
        }

        int best = NO_BLOCK;
        int bestCount = -1;
        int bestDistance = Integer.MAX_VALUE;

        for (int slot = 0; slot < 9; slot++) {
            ItemStack stack = mc.player.getInventory().getItem(slot);
            if (!usableBlock(stack)) continue;

            int count = stack.getCount();
            int distance = Math.abs(slot - current);

            if (count > bestCount || (count == bestCount && distance < bestDistance)) {
                bestCount = count;
                bestDistance = distance;
                best = slot;
            }
        }

        return best;
    }

    private boolean canUseBlockResult() {
        if (this.blockSlot == OFFHAND) {
            return usableBlock(mc.player.getOffhandItem());
        }
        if (this.blockSlot < 0) {
            return false;
        }
        if (this.swapMode.is("None")) {
            return usableBlock(mc.player.getInventory().getSelectedItem());
        }

        return usableBlock(mc.player.getInventory().getItem(this.blockSlot));
    }

    private InteractionHand swap() {
        if (this.blockSlot == OFFHAND) {
            return usableBlock(mc.player.getOffhandItem()) ? InteractionHand.OFF_HAND : null;
        }
        if (this.blockSlot < 0 || !usableBlock(mc.player.getInventory().getItem(this.blockSlot))) return null;

        if (this.swapMode.is("None")) {
            return usableBlock(mc.player.getInventory().getSelectedItem())
                    ? InteractionHand.MAIN_HAND : null;
        }

        int selected = mc.player.getInventory().getSelectedSlot();
        if (this.blockSlot == selected) {
            return InteractionHand.MAIN_HAND;
        }
        if (PacketOrderGuard.isDirty()) return null;

        if (this.previousSlot < 0) {
            this.previousSlot = selected;
        }

        mc.player.getInventory().setSelectedSlot(this.blockSlot);
        syncSelectedSlot();

        if (this.swapMode.is("Silent")) {
            this.restoreAfterPlace = true;
        } else if (this.swapBack.getValue()) {
            this.restoreOnDisable = true;
        }

        return InteractionHand.MAIN_HAND;
    }

    private void swapBack() {
        if (this.restoreAfterPlace) {
            this.restorePending = true;
        }
    }

    private void restorePendingSlot() {
        if (!this.restorePending || PacketOrderGuard.isDirty()) return;

        this.restorePending = false;
        restoreSlot();
    }

    private void restoreSlot() {
        if (mc.player != null && this.previousSlot >= 0 && this.previousSlot < 9) {
            mc.player.getInventory().setSelectedSlot(this.previousSlot);
            syncSelectedSlot();
        }

        this.previousSlot = -1;
        this.restoreAfterPlace = false;
        this.restoreOnDisable = false;
    }

    private void syncSelectedSlot() {
        if (mc.gameMode != null) {
            ((MultiPlayerGameModeAccessor) mc.gameMode).callSyncSelectedSlot();
        }
    }

    private void swing(InteractionHand hand) {
        switch (this.swingMode.getValue()) {
            case "Client" -> mc.player.swing(hand);
            case "Server" -> {
                if (mc.getConnection() != null) {
                    mc.getConnection().send(new ServerboundSwingPacket(hand));
                }
            }
            default -> {
            }
        }
    }

    @EventTarget
    public void onMoveInput(MoveInputEvent event) {
        if (mc.player == null) return;
        if (this.clutchPlayer == mc.player) {
            event.setForward(0F);
            event.setStrafe(0F);
            event.setJumping(false);
            event.setSprint(false);
            return;
        }

        this.forwardInput = event.getForward();
        this.strafeInput = event.getStrafe();

        float moveYaw = (float) Math.toDegrees(Math.atan2(-this.strafeInput, this.forwardInput));
        this.rawInputYaw = Mth.wrapDegrees(Math.round(mc.player.getYRot() + moveYaw));

        if (tellyActive() && mc.player.onGround() && !jumpKeyDown() && walking()) {
            event.setJumping(true);
        }
    }

    @EventTarget
    public void onPacket(PacketEvent event) {
        if (event.getType() == PacketEvent.Type.Received && event.getPacket() instanceof ClientboundPlayerPositionPacket) {
            endClutch(false);
            clearPlacement();
            this.rotation = null;
            this.snapPitch = Float.NaN;
            this.snapRescuePending = snapActive();
            this.hasGroundLevel = false;
            this.lastPlaceTick = Integer.MIN_VALUE;
            instance.getRotationManager().clearRequest(this);
        }
        if (!this.toggleOnTeleport.getValue()) return;

        if (event.getType() == PacketEvent.Type.Send
                && event.getPacket() instanceof ServerboundUseItemPacket packet) {
            ItemStack used = mc.player != null ? mc.player.getItemInHand(packet.getHand()) : ItemStack.EMPTY;
            if (used.is(net.minecraft.world.item.Items.ENDER_PEARL)) {
                this.pearlSent = true;
            }
            return;
        }

        if (event.getType() == PacketEvent.Type.Received
                && event.getPacket() instanceof ClientboundPlayerPositionPacket) {
            if (this.pearlSent) {
                this.pearlSent = false;
                setEnabled(false);
            }
        }
    }

    @EventTarget
    public void onWorldChange(WorldEvent event) {
        resetState();
        if (instance.getRotationManager() != null) instance.getRotationManager().clearRequest(this);
        setSuffix(this.mode.getValue());
    }

    private boolean showTellySettings() {
        return this.mode.is("Telly") || this.mode.is("Normal") && this.tellyUp.getValue();
    }

    private boolean tellyActive() {
        return this.mode.is("Telly") || this.tellyUpActive;
    }

    private boolean snapActive() {
        return this.mode.is("Snap") && !this.tellyUpActive;
    }

    private boolean normalActive() {
        return this.mode.is("Normal") && !this.tellyUpActive;
    }

    private boolean moving() {
        Vec3 velocity = mc.player.getDeltaMovement();
        return Math.abs(velocity.x) > 0.005D || Math.abs(velocity.z) > 0.005D;
    }

    private boolean walking() {
        return Math.abs(this.forwardInput) > 0.01F || Math.abs(this.strafeInput) > 0.01F;
    }

    private boolean jumpKeyDown() {
        return mc.options.keyJump.isDown();
    }

    private MovementCorrection correction() {
        return switch (this.moveFix.getValue()) {
            case "Strict" -> MovementCorrection.Strict;
            case "None" -> MovementCorrection.None;
            default -> MovementCorrection.Silent;
        };
    }

}
