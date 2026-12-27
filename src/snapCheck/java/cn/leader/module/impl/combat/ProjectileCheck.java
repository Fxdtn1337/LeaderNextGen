package cn.leader.module.impl.combat;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public final class ProjectileCheck {
    private static final Vec3 EYE = new Vec3(0, 1.52, 0);

    public static void main(String[] args) {
        checkHookPass();
        var track = new ProjectileIntercept.Track();
        for (int tick = 0; tick < 14; tick++) {
            double x = ((tick / 2) * 2 - 12) * 0.25;
            track.sample(new Vec3(x, 0, 6), Vec3.ZERO, tick, tick == 0);
        }
        check(Math.abs(track.velocity().x - 0.25) < 0.001, "batched movement");
        check(track.age() == 1 && track.predictable(EYE, 5), "straight sprint");
        track.sample(new Vec3(-0.4, 0, 6), Vec3.ZERO, 14, false);
        check(!track.predictable(EYE, 5), "direction reversal");
        for (int tick = 15; tick < 28; tick++) {
            track.sample(new Vec3(-0.4, 0, 6), Vec3.ZERO, tick, false);
        }
        check(track.velocity().horizontalDistance() == 0 && track.predictable(EYE, 5), "stopped");
        track.sample(new Vec3(3, 0, 6), Vec3.ZERO, 28, true);
        check(!track.predictable(EYE, 5), "target switch");
        for (int tick = 0; tick < 80; tick++) {
            track.sample(new Vec3(0.06 * tick, 0, 7), Vec3.ZERO, tick, tick == 0);
        }
        check(track.predictable(EYE, 5), "slow movement after ring wrap");
        for (boolean rod : new boolean[]{false, true}) {
            var flight = ProjectileIntercept.Flight.legacy(rod);
            var aim = ProjectileIntercept.solve(flight, EYE, Vec3.ZERO,
                    t -> new Vec3(1 - 0.24 * t, 1.2, 7)).getFirst();
            Vec3 point = flight.position(aim.start(), aim.launch(), aim.ticks());
            check(point.distanceTo(new Vec3(1 - 0.24 * aim.ticks(), 1.2, 7)) < 0.003, "legacy intercept");
        }
        System.out.println("Projectile checks passed");
    }

    private static void checkHookPass() {
        AABB body = new AABB(-.3, 0, 5.7, .3, 1.8, 6.3);
        Vec3 forward = new Vec3(0, 0, 1);
        check(!ProjectileIntercept.pastTarget(forward, new Vec3(5, 4, 5.9), body), "sideways miss is not behind");
        check(!ProjectileIntercept.pastTarget(forward, new Vec3(0, 1, 6.3), body), "still at back edge");
        check(ProjectileIntercept.pastTarget(forward, new Vec3(-1, 1, 6.31), body), "passed back edge");
        check(!ProjectileIntercept.pastTarget(forward, new Vec3(-1, 1, 6.31), body.move(0, 0, 1)), "moving target");
        for (int sx : new int[]{-1, 1}) {
            for (int sz : new int[]{-1, 1}) {
                Vec3 diagonal = new Vec3(sx, 0, sz).normalize();
                Vec3 center = body.getCenter();
                check(!ProjectileIntercept.pastTarget(diagonal, center.add(diagonal.scale(.4)), body), "inside corner");
                check(ProjectileIntercept.pastTarget(diagonal, center.add(diagonal.scale(.45)), body), "past corner");
            }
        }
    }

    private static void check(boolean success, String test) {
        if (!success) throw new AssertionError(test);
    }
}
