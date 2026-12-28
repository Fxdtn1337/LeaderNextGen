package cn.leader.module.impl.combat;

import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;

public final class GuardCycleCheck {
    public static void main(String[] args) {
        checkAirPush();
        checkHypixelBuffer();
        checkAirRecovery();
        checkImpulseRetention();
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

    private static void checkHypixelBuffer() {
        check(HypixelBuffer.qualifyingHit(new Vec3(.1, .01, 0)), "minimum horizontal impulse");
        check(!HypixelBuffer.qualifyingHit(new Vec3(.099, .4, 0)), "weak motion");
        check(!HypixelBuffer.qualifyingHit(new Vec3(.4, 0, 0)), "horizontal correction");
        check(!HypixelBuffer.qualifyingHit(new Vec3(.4, -.2, 0)), "falling motion");
        check(!HypixelBuffer.qualifyingHit(new Vec3(Double.NaN, .4, 0)), "invalid horizontal motion");
        var buffer = new HypixelBuffer();
        buffer.start(3);
        check(!buffer.due(true, false, true, true, false), "wait for ground despite sprint");
        check(buffer.due(true, true, false, true, false) && !buffer.waiting(), "landed early");
        buffer.start(3);
        check(!buffer.due(false, true, false, true, false), "wait for sprint on ground");
        check(buffer.due(false, false, true, true, false), "sprint restored");
        buffer.start(3);
        check(buffer.due(true, false, false, false, false), "cannot sprint");
        buffer.start(2);
        check(!buffer.due(true, false, false, true, false) && buffer.due(true, false, false, true, false), "hard tick limit");
        buffer.start(2);
        check(!buffer.due(false, false, true, true, true), "aura sprint pause");
        check(buffer.due(false, false, true, true, true), "aura cannot extend the deadline");
        buffer.start(20);
        buffer.clear();
        check(buffer.due(true, false, false, true, false), "correction interrupts buffer");
    }

    private static void checkAirRecovery() {
        var window = new AirPushWindow();
        Vec3 hit = new Vec3(0, .4, -.4);
        window.startHypixel(10, hit, Vec3.ZERO, true, 6, 0);
        check(window.available(10) && window.available(11) && !window.available(12), "no late Air Push");
        window.sent(10);
        window.sent(11);
        check(window.pushing(11) && !window.available(11) && !window.pushing(12), "final forward input");
        check(window.stillPushed(hit) && !window.stillPushed(hit.scale(-1)), "stop after reversal");
        check(window.reverse(10, Vec3.ZERO, hit, 0, 0, true).y == 1F, "input on replay tick");
        check(window.reverse(11, new Vec3(1, 0, -.3), hit, 0, 0, true).x < 0, "correct lateral drift");
        check(window.reverse(12, hit, Vec3.ZERO, 0, 0, true) == null, "zero speed brake");
        check(!window.active(13), "no restart after braking");
        window.startHypixel(15, hit, Vec3.ZERO, true, 0, 6);
        check(window.input(15, Vec3.ZERO, hit, 0, false, true, -100, true).y > 0, "brake on release");
        check(window.input(16, hit, hit, 0, true, true, -100, true) == null && window.available(16),
                "landing ends brake only");
        check(!window.active(17), "brake cannot resume on the next jump");
        window.startHypixel(20, hit, Vec3.ZERO, false, 4, 6);
        Vec3 sideways = new Vec3(.3, .2, -.05);
        check(window.input(20, Vec3.ZERO, sideways, 0, false, true, -100, false).x < 0,
                "brake uses actual velocity before reverse");
        Vec3 returning = new Vec3(0, 0, .08);
        check(window.input(21, hit, returning, 0, false, true, -100, true).y > 0, "reverse takes over in air");
        check(window.input(22, hit, returning, 0, true, true, -100, true).y > 0, "reverse survives landing");
        check(window.input(24, hit, returning, 0, true, true, -100, true) == null, "no duration reset");
        window.startHypixel(30, hit, Vec3.ZERO, false, 8, 6);
        check(window.input(30, Vec3.ZERO, hit, 0, true, false, 0, true).y > 0, "ground reverse");
        check(window.input(31, hit, sideways, 0, false, true, 0, true).x < 0, "brake after launch");
        check(window.input(32, hit, returning, 0, false, true, 0, true) == null, "zero percent stops at reversal");
        check(!KnockbackInput.jumpPreservesHeight(.4, .42F), "do not raise ordinary knockback");
        check(!KnockbackInput.jumpPreservesHeight(.45, .52F), "jump boost");
        check(KnockbackInput.jumpPreservesHeight(.42F, .42F), "equal jump height");
        check(!KnockbackInput.jumpPreservesHeight(-.08, .42F), "no delayed jump on landing");

        double free = 0, braking = 0, oldReverse = 0, newReverse = 0, combined = 0;
        for (int yaw = -180; yaw < 180; yaw += 5) {
            free += airDistance(hit, yaw, AirInput.NONE);
            braking += airDistance(hit, yaw, AirInput.BRAKE);
            oldReverse += airDistance(hit, yaw, AirInput.PREVIOUS);
            newReverse += airDistance(hit, yaw, AirInput.REVERSE);
            combined += airDistance(hit, yaw, AirInput.BOTH);
        }
        check(braking < free && newReverse < oldReverse, "airborne displacement");
        check(combined <= newReverse && combined <= braking, "combined air recovery");
        System.out.printf("Six-tick mean distance, 72 angles: free %.4f, brake %.4f, old reverse %.4f, new reverse %.4f, both %.4f%n",
                free / 72, braking / 72, oldReverse / 72, newReverse / 72, combined / 72);
    }

    private static void checkImpulseRetention() {
        Vec3 hit = new Vec3(0, .4, -.4);
        Vec3 retained = KnockbackInput.retainImpulse(Vec3.ZERO, hit, .85, .8);
        check(retained.distanceTo(new Vec3(0, .32, -.34)) < 1E-8, "airborne impulse retention");
        Vec3 rising = new Vec3(0, .2, -.2);
        Vec3 combo = KnockbackInput.retainImpulse(rising, hit, .85, .8);
        check(combo.distanceTo(new Vec3(0, .36, -.37)) < 1E-8, "preserve existing lift and speed");
        check(KnockbackInput.retainImpulse(hit, rising, .5, .5).equals(rising), "weaker second velocity");
        check(KnockbackInput.retainImpulse(Vec3.ZERO, hit, 1, 1).equals(hit), "full retention");
        Vec3 falling = new Vec3(0, -.25, 0);
        check(KnockbackInput.retainImpulse(hit, falling, .5, 0).equals(falling), "preserve descent");
        check(KnockbackInput.retainImpulse(falling, hit, 0, 0).lengthSqr() == 0, "no artificial downward velocity");
        var window = new AirPushWindow();
        window.startHypixel(10, hit, Vec3.ZERO, false, 0, 12);
        check(window.input(17, hit, hit, 0, false, true, 0, true).y > 0, "strong airborne hit after tick six");
        check(window.input(18, hit, Vec3.ZERO, 0, false, true, 0, true) == null && !window.active(19),
                "brake ends once outward speed is gone");
        window.startHypixel(30, hit, Vec3.ZERO, false, 16, 0);
        Vec2 coast = window.input(40, new Vec3(0, 0, -.18), new Vec3(0, 0, .1), 0, true, false, -100, true);
        check(coast.equals(Vec2.ZERO), "coast when ground friction already stops near the origin");
    }

    private enum AirInput { NONE, BRAKE, PREVIOUS, REVERSE, BOTH }

    private static double airDistance(Vec3 hit, float yaw, AirInput mode) {
        var window = new AirPushWindow();
        if (mode == AirInput.PREVIOUS) window.start(0, hit, Vec3.ZERO, false, 6);
        else window.startHypixel(0, hit, Vec3.ZERO, false,
                mode == AirInput.REVERSE || mode == AirInput.BOTH ? 6 : 0,
                mode == AirInput.BRAKE || mode == AirInput.BOTH ? 6 : 0);
        Vec3 position = Vec3.ZERO;
        Vec3 motion = hit;
        for (int tick = 0; tick < 6; tick++) {
            Vec2 keys = window.input(tick, position, motion, yaw, false, true, -100, mode != AirInput.PREVIOUS);
            if (keys != null) {
                float acceleration = keys.y > 0 ? .026F : .02F;
                motion = motion.add(cn.leader.util.player.MovementUtil.movementInputToVelocity(
                        new Vec3(keys.x, 0, keys.y), acceleration, yaw));
            }
            position = position.add(motion);
            motion = motion.scale(.91);
        }
        return position.horizontalDistance();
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
