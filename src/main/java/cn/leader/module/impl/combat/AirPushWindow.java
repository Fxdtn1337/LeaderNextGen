package cn.leader.module.impl.combat;

import cn.leader.util.player.MovementUtil;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;

/** One local impact. A release may defer a send, but cannot increase the send budget. */
final class AirPushWindow {
    private static final double BRAKE_STOP = .016D;
    private Vec3 origin;
    private Vec3 direction;
    private double strength;
    private int start;
    private int firstInput;
    private int remaining;
    private int deadline;
    private int reverseTicks;
    private int brakeTicks;
    private int lastSent;

    void start(int tick, Vec3 motion, Vec3 position, boolean send, int duration) {
        start(tick, motion, position, send, duration, false);
    }

    void startHypixel(int tick, Vec3 motion, Vec3 position, boolean send, int duration, int airTicks) {
        start(tick, motion, position, send, duration, true);
        if (direction != null) brakeTicks = airTicks;
    }

    private void start(int tick, Vec3 motion, Vec3 position, boolean send, int duration, boolean duringUpdate) {
        clear();
        double speed = motion.horizontalDistance();
        if (!Double.isFinite(speed) || speed < 1E-6 || !Double.isFinite(motion.y)) return;
        start = tick;
        firstInput = duringUpdate ? tick : tick + 1;
        origin = position;
        direction = new Vec3(motion.x / speed, 0, motion.z / speed);
        strength = speed;
        reverseTicks = Math.clamp(duration, 0, 20);
        lastSent = tick - 1;
        if (send && HypixelBuffer.qualifyingHit(motion)) {
            remaining = Math.clamp(Math.round(0.000408163D * 8000D * speed + 0.7142857D), 1, 5);
            deadline = firstInput + remaining - 1;
        }
    }

    static boolean eligible(double distanceToBox) {
        return Double.isFinite(distanceToBox) && distanceToBox >= 11D;
    }

    boolean available(int tick) {
        return remaining > 0 && tick >= start && tick <= deadline && tick != lastSent;
    }

    boolean pushing(int tick) {
        // Keyboard input follows the attack event, including on the final send.
        return available(tick) || direction != null && tick >= start && tick == lastSent;
    }

    boolean stillPushed(Vec3 motion) {
        return direction != null && KnockbackInput.horizontalDot(motion, direction) > BRAKE_STOP;
    }

    static boolean confirmedAirHit(Vec3 motion, boolean grounded, boolean confirmed) {
        return !grounded && confirmed && Double.isFinite(motion.lengthSqr())
                && motion.horizontalDistanceSqr() > BRAKE_STOP * BRAKE_STOP;
    }

    boolean active(int tick) {
        int duration = Math.max(brakeTicks, reverseTicks);
        return pushing(tick) || tick >= start && duration > 0 && tick - firstInput < duration;
    }

    void sent(int tick) {
        if (!available(tick)) return;
        lastSent = tick;
        remaining--;
    }

    Vec2 input(int tick, Vec3 position, Vec3 motion, float yaw, boolean grounded, boolean canSprint,
               float percent, boolean minimize) {
        boolean braking = brakeActive(tick, grounded, motion, yaw);
        // With both enabled, include drift in the same keyboard decision. If the
        // player is moving sideways, braking the live velocity takes priority.
        boolean returningToOrigin = braking && minimize && tick - firstInput < reverseTicks
                && KnockbackInput.horizontalDot(motion, direction) >= motion.horizontalDistance() * .5D;
        if (braking && !returningToOrigin) {
            return KnockbackInput.choose(motion, Vec2.ZERO, yaw, .02F, canSprint ? .026F : .02F,
                    true, false).movement();
        }
        return reverse(tick, position, motion, yaw, percent, minimize, grounded, canSprint);
    }

    void disableInputs(boolean reverse, boolean brake) {
        if (!reverse) reverseTicks = 0;
        if (!brake) brakeTicks = 0;
    }

    private boolean brakeActive(int tick, boolean grounded, Vec3 motion, float yaw) {
        if (brakeTicks == 0 || tick < firstInput) return false;
        if (tick - firstInput >= brakeTicks || !stillPushed(motion) || !Float.isFinite(yaw)
                || !Double.isFinite(motion.horizontalDistanceSqr()) || grounded && tick > firstInput) {
            brakeTicks = 0;
            return false;
        }
        // A grounded hit may launch the player on the next physics step.
        return !grounded;
    }

    // ClientLevel increments tickCount before LocalPlayer.tick. A replay in
    // UpdateEvent can already affect keyboard input in that same tick.
    Vec2 reverse(int tick, Vec3 position, Vec3 motion, float yaw, float percent, boolean minimize) {
        return reverse(tick, position, motion, yaw, percent, minimize, false, false);
    }

    private Vec2 reverse(int tick, Vec3 position, Vec3 motion, float yaw, float percent, boolean minimize,
                         boolean grounded, boolean canSprint) {
        if (direction == null || reverseTicks == 0 || tick < firstInput) return null;
        double speed = KnockbackInput.horizontalDot(motion, direction);
        double target = strength * Math.clamp(percent, -100F, 0F) / 100D;
        Vec3 displacement = position.subtract(origin);
        double offset = KnockbackInput.horizontalDot(displacement, direction);
        if (tick - firstInput >= reverseTicks || !Float.isFinite(yaw) || !Double.isFinite(speed)
                || !Double.isFinite(target) || !Double.isFinite(offset) || speed <= target
                || (minimize && speed <= 0D && offset + speed <= 0D)) {
            reverseTicks = 0;
            return null;
        }
        if (minimize && offset + speed > 1E-6D) {
            // Aim for the origin after coasting, including the current tick.
            // A shorter coast on the ground lets us brake later after landing.
            int left = reverseTicks - (tick - firstInput);
            double drag = grounded ? .546D : .91D;
            double coast = 1D;
            for (int i = 1; i < Math.min(left, grounded ? 3 : 4); i++) coast = 1D + coast * drag;
            Vec3 error = motion.add(displacement.scale(1D / coast));
            float walk = grounded ? .1F : .02F;
            return KnockbackInput.choose(error, Vec2.ZERO, yaw, walk, canSprint ? walk * 1.3F : walk,
                    true, false).movement();
        }
        float reverseYaw = (float) Math.toDegrees(Math.atan2(direction.z, direction.x)) + 90F;
        return MovementUtil.correctedInput(1F, 0F, reverseYaw - yaw);
    }

    void clear() {
        direction = origin = null;
        remaining = reverseTicks = brakeTicks = 0;
    }
}
