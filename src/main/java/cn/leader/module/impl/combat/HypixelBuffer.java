package cn.leader.module.impl.combat;

import net.minecraft.world.phys.Vec3;

/** Timing for one inbound batch. Velocity owns the packet queue and its lock. */
final class HypixelBuffer {
    private int remaining;

    static boolean qualifyingHit(Vec3 motion) {
        double speed = motion.horizontalDistance();
        return Double.isFinite(speed) && speed >= 0.1D && Double.isFinite(motion.y) && motion.y > 0;
    }

    void start(int ticks) {
        remaining = ticks;
    }

    boolean waiting() {
        return remaining > 0;
    }

    boolean due(boolean untilGround, boolean grounded, boolean sprinting, boolean canSprint, boolean sprintPaused) {
        boolean ready = untilGround ? grounded : sprinting;
        if (remaining <= 1 || !canSprint || ready && !sprintPaused) {
            clear();
            return true;
        }
        remaining--;
        return false;
    }

    void clear() {
        remaining = 0;
    }
}
