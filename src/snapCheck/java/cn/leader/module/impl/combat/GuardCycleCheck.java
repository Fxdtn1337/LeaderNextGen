package cn.leader.module.impl.combat;

import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;

public final class GuardCycleCheck {
    public static void main(String[] args) {
        checkAirPush();
        checkGroundContact();
        checkCounterInput();
        checkRecoveryGap();
        for (int gap : new int[]{0, 2, 3, 5, 8}) verifyCycle(gap);
        GuardCycle cycle = new GuardCycle();
        cycle.attacked();
        check(!cycle.canAttack(), "duplicate attack");
        cycle.requestRelease();
        check(!cycle.canRelease(), "disable during attack must defer release");
        cycle.endTick();
        check(cycle.canRelease(), "pending release lost");
        cycle.endTick();
        check(cycle.canRelease(), "cancelled release must retry");
        cycle.released();
        check(!cycle.canAttack(), "attack during cleanup release");
        check(!cycle.canUse(), "immediate re-enable after release");
        cycle.clearBlock();
        check(!cycle.canUse(), "cleanup must preserve tick boundary");
        cycle.endTick();
        check(cycle.canUse() && cycle.canAttack(), "can't re-enable");
        cycle.used(false);
        cycle.requestRelease();
        check(!cycle.canRelease(), "foreign use and release");
        cycle.endTick();
        check(!cycle.releaseDue(0), "adopted another use");
        cycle.reset();
        check(cycle.canUse() && !cycle.canRelease(), "world reset");
        System.out.println("Guard tick checks passed");
    }

    private static void checkAirPush() {
        check(!AirPushWindow.eligible(10.999D) && AirPushWindow.eligible(11D), "far player boundary");
        check(!AirPushWindow.eligible(Double.POSITIVE_INFINITY), "invalid target");
        var w = new AirPushWindow();
        Vec3 hit = new Vec3(0, .36, -.4);
        w.start(50, hit, Vec3.ZERO, true, 16);
        check(w.available(50) && w.available(51), "release may defer a push");
        w.sent(51);
        check(!w.available(51) && w.available(52), "only one send per tick");
        w.sent(52);
        check(!w.available(53) && w.active(53), "reverse outlives the send budget");
        for (float yaw : new float[]{0, 45, 90, 135, 180, -90, -135}) {
            Vec2 keys = w.reverse(51, Vec3.ZERO, hit, yaw, -100, false);
            Vec3 world = cn.leader.util.player.MovementUtil.movementInputToVelocity(
                    new Vec3(keys.x, 0, keys.y), 1, yaw);
            check(world.z > 0.999D, "reverse at yaw " + yaw);
        }
        var recoil = new Vec3(0, 0, .2);
        check(w.reverse(52, hit, recoil, 0, -50, false) == null, "signed target reached");
        check(!w.active(53) && w.reverse(53, hit, hit, 0, -50, false) == null, "do not restart");
        w.start(60, hit, Vec3.ZERO, false, 2);
        check(!w.available(60), "reverse without packets");
        check(w.reverse(61, hit, recoil, 0, -100, true) != null, "still displaced");
        check(w.reverse(62, hit.scale(.25), recoil, 0, -100, true) == null, "avoid overshoot");
        w.start(70, hit, Vec3.ZERO, true, 2);
        check(w.active(72) && !w.active(73), "expire unused sends");
        check(w.reverse(73, hit, hit, 0, -100, false) == null && !w.available(73), "deadline");
        w.start(80, new Vec3(Double.NaN, 1, 0), Vec3.ZERO, true, 16);
        check(!w.available(80) && w.reverse(81, hit, hit, 0, 0, false) == null, "invalid velocity");
        w.start(90, hit, Vec3.ZERO, true, 16);
        w.clear();
        check(!w.available(90) && w.reverse(91, hit, hit, 0, -100, true) == null, "reset");
    }

    private static void checkGroundContact() {
        var fall = new Vec3(0.03, -0.32, 0);
        check(GroundContact.predict(fall, .08, 1, p -> p.y < -.1) == 1, "floor next tick");
        check(GroundContact.predict(fall, .08, 1, p -> p.y < -.5) == 2, "floor in two ticks");
        check(GroundContact.predict(fall, .08, 1, p -> p.y < -1) == 0, "no distant floor");
        check(GroundContact.predict(fall, .08, 1, true, p -> p.y < -1) == 3, "combo descent");
        check(GroundContact.predict(fall, .08, 1, true, p -> p.y < -1.5) == 0, "no fourth step");
        check(GroundContact.predict(fall, .08, 1, p -> p.x > .02) == 0, "wall is not floor");
        check(GroundContact.predict(fall, .08, 1, p -> p.y < -.5 && p.x < .05) == 0, "leave ledge");
        check(GroundContact.predict(fall.scale(-1), .08, 1, p -> true) == 0, "ascending");
        var clock = new GroundContact();
        var plan = new GroundContact.Plan(37, 2, 0L);
        var hit = new Vec3(.4, .3, 0);
        check(clock.begin(new GroundContact.Plan(37, 3, 0L), hit, 0L), "three-step combo");
        check(!clock.due(false, true, 0L) && clock.due(false, true, 150_000_000L), "unchanged real-time cap");
        clock.reset();
        check(!clock.begin(plan, hit, 120_000_000L), "expired prediction");
        check(!clock.begin(plan, Vec3.ZERO, 0L), "no impulse");
        check(clock.begin(plan, hit, 0L) && clock.matches(37) && !clock.matches(38), "local contact");
        check(!clock.due(false, true, 0L), "first step");
        check(!clock.lastStep(37), "keep earlier attacks available");
        check(!clock.begin(plan, hit, 1L), "second hit cannot extend wait");
        check(!clock.due(false, true, 50_000_000L), "second step");
        check(clock.lastStep(37) && !clock.lastStep(38), "reserve only the final approach step");
        check(clock.due(false, true, 100_000_000L), "missing floor deadline");
        clock.reset();
        check(!clock.active() && !clock.lastStep(37), "world reset");
        check(clock.begin(new GroundContact.Plan(37, 1, 0L), hit, 0L), "single step contact");
        check(!clock.due(false, true, 0L) && clock.lastStep(37), "reserve one tick on a short descent");
        check(clock.due(true, true, 50_000_000L), "landing ends wait");
        check(!clock.lastStep(37), "no reservation once due");
        clock.reset();
        check(!clock.lastStep(37), "release the attack on landing");
        for (int reason = 0; reason < 4; reason++) {
            check(clock.begin(plan, hit, 0L), "arm contact");
            if (reason == 0) clock.interrupt();
            check(!clock.lastStep(37), "interruption must not reserve an attack");
            check(clock.due(reason == 1, reason != 2, reason == 3 ? 150_000_000L : 0L), "early release " + reason);
            clock.reset();
        }
    }

    private static void checkRecoveryGap() {
        check(GuardCycle.reserveCounter(0, true, .36, true), "ground sprint counter");
        check(!GuardCycle.reserveCounter(0, true, .24, true), "short grounded impulse");
        check(!GuardCycle.reserveCounter(0, true, .36, false), "no standing sprint");
        check(!GuardCycle.reserveCounter(1, true, .36, true), "no stale ground counter");
        check(GuardCycle.reserveCounter(2, false, .12, false), "keep rising counter");
        check(!GuardCycle.reserveCounter(3, false, .12, true), "bound rising counter");
        check(!GuardCycle.reserveCounter(2, false, -.12, true), "descending recovery");
        check(GuardCycle.recoveryGap(0, 10, false) > 0, "grounded recovery");
        check(GuardCycle.recoveryGap(0, 10, true) == 0, "reserve airborne counter");
        check(GuardCycle.recoveryGap(1, 9, true) == 0, "second airborne counter");
        check(GuardCycle.recoveryGap(2, 8, true) > 0, "recover after counter");
        check(GuardCycle.recoveryGap(-1, 10, false) == 0, "reversed clock");
        check(GuardCycle.recoveryGap(7, 10, false) == 0, "stale damage");
        check(GuardCycle.recoveryGap(6, 4, false) == 1, "last recovery step");
        check(GuardCycle.recoveryGap(0, 10, false, true) == 8, "blink movement interval");
        check(GuardCycle.recoveryGap(7, 3, false, true) == 1, "extra blink movement step");
        check(GuardCycle.recoveryGap(8, 10, false, true) == 0, "blink reblock deadline");
        check(GuardCycle.recoveryGap(0, 2, false, true) == 0, "respect short hurt time");
        check(GuardCycle.recoveryGap(0, 10, true, true) == 0, "keep first counter");
        for (int age = 0; age <= 6; age++) {
            for (int hurt = 0; hurt <= 10; hurt++) {
                int gap = GuardCycle.recoveryGap(age, hurt, false);
                check(gap >= 0 && gap <= Math.max(0, hurt - 3), "reblock before next hit");
                check(age + gap <= 7, "recovery cannot extend itself");
            }
        }
    }

    private static void checkCounterInput() {
        check(KnockbackInput.sprintReady(false, true, 1F, true), "sprint resumes after attack");
        check(KnockbackInput.sprintReady(true, false, 1F, true), "existing sprint");
        check(!KnockbackInput.sprintReady(false, false, 1F, true), "walking stays walking");
        check(!KnockbackInput.sprintReady(false, true, -1F, true), "no backward restart");
        check(!KnockbackInput.sprintReady(false, true, 1F, false), "respect sprint restrictions");
        var guarded = KnockbackInput.choose(new Vec3(0, .36, -.24), new Vec2(0, 1),
                0, .02F, .026F, true, true);
        check(guarded.jump() && guarded.movement().y > 0, "guarded sprint hit");
        for (float yaw : new float[]{0F, 90F, 180F, -90F}) {
            Vec3 forward = Vec3.directionFromRotation(0F, yaw);
            Vec3 push = forward.scale(-0.4D);
            var ground = KnockbackInput.choose(push, Vec2.ZERO, yaw, 0.1F, 0.13F, true, true);
            check(ground.jump() && ground.movement().y > 0F, "counter front hit at " + yaw);
            var air = KnockbackInput.choose(push, Vec2.ZERO, yaw, 0.02F, 0.026F, true, false);
            check(!air.jump() && air.movement().y > 0F, "airborne counter at " + yaw);
            var rear = KnockbackInput.choose(forward.scale(0.4D), Vec2.ZERO, yaw, 0.1F, 0.13F, true, true);
            check(!rear.jump() && rear.movement().y < 0F, "avoid boosting rear hit at " + yaw);
            var small = KnockbackInput.choose(forward.scale(-0.09D), Vec2.ZERO, yaw, 0.1F, 0.13F, true, true);
            check(!small.jump(), "avoid overshooting small impulse");
        }
    }

    private static void verifyCycle(int gap) {
        GuardCycle cycle = new GuardCycle();
        int period = gap == 0 ? 3 : gap + 1;
        int hits = 0, moving = 0;
        for (int t = 0; t < period * 100; t++) {
            check(cycle.canUse(), "stuck at " + t);
            boolean release = cycle.releaseDue(gap);
            check(release == (t % period == (gap == 0 ? 2 : 1)), "phase at " + t);
            if (release) {
                cycle.requestRelease();
                check(cycle.canRelease(), "release denied");
                cycle.released();
                cycle.startMoving(gap);
                check(!cycle.canAttack() && !cycle.canUse(), "conflicting release");
            } else {
                check(cycle.canAttack(), "missed attack opportunity");
                cycle.attacked();
                hits++;
                if (!cycle.moving()) cycle.used(true);
            }
            if (cycle.moving()) moving++;
            cycle.endTick();
        }
        check(hits == (period - 1) * 100, "attack opportunities");
        check(moving == gap * 100, "wrong movement duration");
        cycle.startMoving(5);
        cycle.reset();
        check(!cycle.moving(), "stale movement");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
