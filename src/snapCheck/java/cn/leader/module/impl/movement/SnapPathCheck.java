package cn.leader.module.impl.movement;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Standalone checks for the path geometry. Run with the Gradle snapPathCheck task. */
public final class SnapPathCheck {
    private static void checkSideHits() {
        for (int base : new int[]{-33, 0, 31}) {
            BlockPos block = new BlockPos(base, 4, base);
            for (Direction face : new Direction[]{Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST}) {
                Vec3 normal = face.getUnitVec3();
                Vec3 center = Vec3.atCenterOf(block).add(normal.scale(.5));
                Vec3 eye = center.add(normal.scale(.5)).add(0, 2, 0);
                Vec3 edge = center.add(normal.z * .48, .48, normal.x * .48);
                Vec3 first = SnapPath.insetSideHit(eye, block, face, edge, Float.NaN);
                check(first.subtract(center).dot(normal) == 0, "stay on " + face);
                check(Math.abs(first.subtract(center).horizontalDistance() - .42) < 1e-6, "lateral inset");
                check(Math.abs(first.y - 4.92) < 1e-6, "upper inset");
                Vec3 stable = SnapPath.insetSideHit(eye, block, face, center, (float)Math.toDegrees(Math.atan(4)));
                check(stable.distanceTo(center) < 1e-5, "reuse reachable pitch");
                check(Math.abs(SnapPath.insetSideHit(eye, block, face, center, 89).y - 4.08) < 1e-6, "lower inset");
            }
        }
    }

    private static void check(boolean ok, String scenario) {
        if (!ok) throw new AssertionError(scenario);
    }

    public static void main(String[] args) {
        ScaffoldAimCheck.run();
        checkSideHits();
        checkJumpConnections();
        checkStuckRescue();
        check(!SnapPath.diagonalHeading(0, 0), "no idle hold");
        for (int sx : new int[]{-1, 1}) {
            for (int sz : new int[]{-1, 1}) {
                check(SnapPath.diagonalHeading(sx, sz), "diagonal heading");
                check(SnapPath.diagonalHeading(sx * 0.42, sz), "diagonal boundary");
                check(!SnapPath.diagonalHeading(sx, sz * 0.41), "straight boundary");
                check(!SnapPath.diagonalHeading(0, sz), "straight heading");
            }
        }
        for (int base : new int[]{-100, 0, 100}) {
            for (int sx : new int[]{-1, 1}) {
                for (int sz : new int[]{-1, 1}) {
                    double x = base + sx * 0.08;
                    double z = base + sz * 0.18;
                    String first = SnapPath.besideFeet(x, z, 0.3, 0.3, (dx, dz) -> dx + "," + dz);
                    check(first.equals(-sx + ",0"), "nearest side of diagonal");
                    String second = SnapPath.besideFeet(x, z, 0.3, 0.3,
                            (dx, dz) -> dx == 0 && dz == -sz ? "hit" : null);
                    check("hit".equals(second), "blocked first side");
                    var path = SnapPath.ahead(x, z, -sx, -sz, 0.3, true);
                    check(path.diagonal() && path.firstX() == -sx && path.firstZ() == 0, "diagonal order");
                    check(SnapPath.ahead(x, z, -sx, 0, 0.3, true).x() == -sx, "straight crossing");
                }
            }
        }
        check(SnapPath.besideFeet(0.5, 0.5, 0.3, 0.3, (dx, dz) -> 1) == null, "no stray blocks");
        check(SnapPath.besideFeet(0.3, 0.7, 0.3, 0.3, (dx, dz) -> 1) == null, "touch is not overlap");
        check(SnapPath.besideFeet(-0.5, -0.05, 0.3, 0.3, (dx, dz) -> dz) == 1, "single Z side");
        check(!SnapPath.ahead(0.5, 0.5, 0, 0, 0.3, true).crossesEdge(), "stationary");
        check(SnapPath.supportedFraction(t -> false) == 1D, "already airborne");
        for (int i = 0; i < 1000; i++) {
            double safe = i / 1000D;
            double stop = SnapPath.supportedFraction(t -> t <= safe);
            check(stop <= safe && safe - stop < 1D / 256, "safe edge " + i);
        }
        System.out.println("SnapPath checks passed");
    }

    private static void checkJumpConnections() {
        for (int origin : new int[]{-50, 0, 50}) {
            for (int sx : new int[]{-1, 1}) {
                for (int sz : new int[]{-1, 1}) {
                    BlockPos base = new BlockPos(origin, 70, origin);
                    Vec3 feet = Vec3.atCenterOf(base).add(-sx * .4D, .8D, -sz * .4D);
                    Vec3 velocity = new Vec3(sx * .22D, -.1D, sz * .22D);
                    BlockPos support = base.offset(-sx, 0, -sz);
                    BlockPos first = SnapPath.connection(base, feet, velocity, support::equals, pos -> pos);
                    check(first != null && first.distManhattan(support) == 1 && first.distManhattan(base) == 1,
                            "one face-connected corner step");
                    BlockPos alternate = SnapPath.connection(base, feet, velocity, support::equals,
                            pos -> first.equals(pos) ? null : pos);
                    check(alternate != null && alternate.distManhattan(support) == 1
                            && alternate.distManhattan(base) == 1, "other corner when first face is hidden");
                    for (BlockPos side : List.of(support.offset(-sx, 0, 0), support.offset(0, 0, -sz))) {
                        var existing = Set.of(side, support.offset(-sx, 0, -sz));
                        check(support.equals(SnapPath.connection(base, feet, velocity, existing::contains, pos -> pos)),
                                "use existing corner instead of widening a delayed bridge");
                    }
                    check(SnapPath.connection(base, feet, velocity, base.offset(sx, 0, sz)::equals, pos -> pos) == null,
                            "no unrelated side support");
                    BlockPos straight = base.offset(-2 * sx, 0, 0);
                    check(base.offset(-sx, 0, 0).equals(SnapPath.connection(base, feet, new Vec3(sx, 0, 0),
                            straight::equals, pos -> pos)), "recover skipped cell along jump");
                    check(SnapPath.connection(base, feet, Vec3.ZERO, straight::equals, pos -> pos) == null,
                            "stationary jump cannot create a horizontal branch");
                }
            }
        }
    }

    private record Block(int x, int drop, int z) {
        boolean adjacent(Block other) {
            return drop == other.drop && Math.abs(x - other.x) + Math.abs(z - other.z) == 1;
        }
    }

    private static Block next(Set<Block> solid, int budget) {
        return SnapRescuePath.find(0, 0, 0, 0, 2, 4, budget,
                (x, d, z) -> !solid.contains(new Block(x, d, z)),
                (x, d, z) -> {
                    Block target = new Block(x, d, z);
                    return solid.stream().anyMatch(target::adjacent) ? target : null;
                });
    }

    private static void checkStuckRescue() {
        // Start stationary, beyond the footprint of a horizontal log or ledge.
        for (int x = -3; x <= 3; x++) {
            for (int z = -3; z <= 3; z++) {
                int steps = Math.abs(x) + Math.abs(z);
                if (steps == 0 || steps > 4) continue;
                for (int drop = 0; drop <= 2; drop++) {
                    Set<Block> world = new HashSet<>();
                    world.add(new Block(x, drop, z));
                    check(next(world, steps - 1) == null, "insufficient time or blocks");
                    for (int left = steps; left > 0; left--) {
                        Block target = next(world, left);
                        check(target != null && target.drop == drop, "lost side support");
                        check(Math.abs(target.x) + Math.abs(target.z) == left - 1, "step must approach feet");
                        check(world.add(target), "duplicate placement");
                    }
                    check(world.contains(new Block(0, drop, 0)), "missing landing");
                }
            }
        }
        check(next(Set.of(), 10) == null, "air cannot be clicked");
        check(new Block(0, 1, 0).equals(next(Set.of(new Block(2, 0, 0), new Block(1, 1, 0)), 3)),
                "prefer immediate lower landing to a long side path");
        Block corner = SnapRescuePath.find(-1, 0, 0, 1, 1, 4, 1,
                (x, d, z) -> true, (x, d, z) -> x == -1 && z == 1 ? new Block(x, d, z) : null);
        check(new Block(-1, 0, 1).equals(corner), "corner of footprint is already a landing");
        Block blocked = SnapRescuePath.find(0, 0, 0, 0, 0, 4, 3,
                (x, d, z) -> x != 1, (x, d, z) -> x == 2 ? new Block(x, d, z) : null);
        check(blocked == null, "cannot extend through blocked cells");
        Block visible = SnapRescuePath.find(0, 0, 0, 0, 0, 4, 2,
                (x, d, z) -> true, (x, d, z) -> x == 1 && z == 0 ? new Block(x, d, z) : null);
        check(new Block(1, 0, 0).equals(visible), "retry the opposite face after an occluded one");
    }
}

final class ScaffoldAimCheck {
    private static int checks;

    static void run() {
        for (double sensitivity : new double[]{0, 0.1, 0.5, 0.9, 1}) {
            float[] current = {179.9F, 10F};
            float[] fixed = ScaffoldAim.quantize(current, new float[]{-179.7F, 78.3F}, sensitivity);
            double step = ScaffoldAim.mouseStep(sensitivity);
            aligned(Mth.wrapDegrees(fixed[0] - current[0]) / step, "yaw sensitivity grid");
            aligned((fixed[1] - current[1]) / step, "pitch sensitivity grid");
            check(Math.abs(Mth.wrapDegrees(fixed[0] - current[0])) < 1F, "short turn across yaw boundary");
            check(ScaffoldAim.quantize(current, new float[]{0, 100}, sensitivity)[1] <= 90F, "pitch limit");
            float[] recovered = ScaffoldAim.matching(current, fixed, sensitivity,
                    candidate -> candidate[0] > fixed[0] + step * 0.5D);
            check(recovered != null, "neighboring mouse dot recovered narrow face");
            check(ScaffoldAim.matching(current, fixed, sensitivity, candidate -> false) == null,
                    "occluded face rejected");
        }
        for (int base : new int[]{-33, 0, 31}) {
            BlockPos block = new BlockPos(base, 64, base);
            for (Direction face : Direction.values()) {
                for (AABB shape : List.of(new AABB(0, 0, 0, 1, 1, 1),
                        new AABB(0, 0, 0, 1, 0.5D, 1), new AABB(0, 0.5D, 0, 1, 1, 1),
                        new AABB(0.5D, 0.5D, 0, 1, 1, 1))) {
                    Vec3 center = Scaffold.facePoint(block, face, shape, 0.5D, 0.5D);
                    Vec3 eye = center.add(face.getUnitVec3().scale(2D));
                    Vec3 delta = center.subtract(eye);
                    float[] target = {
                            (float) (Math.toDegrees(Math.atan2(delta.z, delta.x)) - 90D),
                            (float) -Math.toDegrees(Math.atan2(delta.y, delta.horizontalDistance()))
                    };
                    for (double sensitivity : new double[]{0, 0.5, 1}) {
                        float[] matched = ScaffoldAim.matching(new float[]{179F, 15F}, target, sensitivity, candidate -> {
                            Vec3 end = eye.add(Vec3.directionFromRotation(candidate[1], candidate[0]).scale(4.5D));
                            return ScaffoldAim.hitsFace(AABB.clip(List.of(shape), eye, end, block), block, face);
                        });
                        check(matched != null, "real ray hits partial shape " + face + " at " + base);
                    }
                }
            }
            BlockHitResult inside = new BlockHitResult(Vec3.atCenterOf(block), Direction.UP, block, true);
            check(!ScaffoldAim.hitsFace(inside, block, Direction.UP), "inside hit rejected");
            BlockHitResult miss = BlockHitResult.miss(Vec3.atCenterOf(block), Direction.UP, block);
            check(!ScaffoldAim.hitsFace(miss, block, Direction.UP), "miss rejected");
            BlockHitResult invalid = new BlockHitResult(new Vec3(Double.NaN, 64, base), Direction.UP, block, false);
            check(!ScaffoldAim.hitsFace(invalid, block, Direction.UP), "non-finite hit rejected");
            BlockHitResult middle = new BlockHitResult(new Vec3(base + 1D, 64.5D, base + 0.5D), Direction.EAST, block, false);
            check(!ScaffoldAim.preciseHit(true, false, block.relative(Direction.EAST), middle, false, 65D),
                    "ambiguous slab half rejected");
        }
        for (int y : new int[]{-64, 0, 64, 300}) {
            check(ScaffoldAim.below(y, true) == y - 1, "full block ground height");
            check(ScaffoldAim.below(y + 0.5D, true) == y, "slab ground height");
            check(ScaffoldAim.below(y + 0.5D, false) == y - 1, "airborne layer");
            check(ScaffoldAim.below(y - 1.0E-7D, false) == y - 1, "vertical boundary tolerance");
        }
        AABB player = new AABB(0.75D, 65D, 0.2D, 1.35D, 66.8D, 0.8D);
        AABB sole = ScaffoldAim.feet(player, 64.45D);
        check(sole.intersects(new AABB(0, 64, 0, 1, 65, 1)), "edge support outside center cell");
        check(sole.intersects(new AABB(0, 64, 0, 1, 64.5D, 1)), "half slab supports feet");
        check(!sole.intersects(new AABB(2, 64, 0, 3, 65, 1)), "distant support rejected");
        check(!ScaffoldAim.feet(player.move(0.25D, 0, 0), 64.45D)
                .intersects(new AABB(0, 64, 0, 1, 65, 1)), "touching edge is not support");
        check(ScaffoldAim.nearestDiagonalYaw(0, 0) == -45F, "left diagonal on tie");
        check(ScaffoldAim.nearestDiagonalYaw(179, -179) == -136F, "wrapped diagonal distance");
        System.out.println("ScaffoldAim checks passed: " + checks);
    }

    private static void aligned(double value, String message) {
        check(Math.abs(value - Math.rint(value)) < 0.003D, message);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        checks++;
    }
}
