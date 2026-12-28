package cn.leader.module.impl.movement;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.function.Predicate;

final class ScaffoldAim {
    private ScaffoldAim() {
    }

    static double mouseStep(double sensitivity) {
        double value = Mth.clamp(sensitivity, 0D, 1D) * 0.6D + 0.2D;
        return value * value * value * 1.2D;
    }

    static float[] quantize(float[] current, float[] target, double sensitivity) {
        double step = mouseStep(sensitivity);
        return new float[]{
                Mth.wrapDegrees((float) (current[0] + Math.round(Mth.wrapDegrees(target[0] - current[0]) / step) * step)),
                Mth.clamp((float) (current[1] + Math.round((target[1] - current[1]) / step) * step), -90F, 90F)
        };
    }

    static float[] matching(float[] current, float[] target, double sensitivity, Predicate<float[]> valid) {
        float[] fixed = quantize(current, target, sensitivity);
        if (valid.test(fixed)) return fixed;
        double step = mouseStep(sensitivity);
        for (int yaw = -1; yaw <= 1; yaw++) {
            for (int pitch = -1; pitch <= 1; pitch++) {
                if (yaw == 0 && pitch == 0) continue;
                float[] neighbor = {
                        Mth.wrapDegrees((float) (fixed[0] + yaw * step)),
                        Mth.clamp((float) (fixed[1] + pitch * step), -90F, 90F)
                };
                if (valid.test(neighbor)) return neighbor;
            }
        }
        return null;
    }

    static float nearestDiagonalYaw(float cameraYaw, float silentYaw) {
        float left = Mth.wrapDegrees(cameraYaw - 45F);
        float right = Mth.wrapDegrees(cameraYaw + 45F);
        return Math.abs(Mth.wrapDegrees(silentYaw - left)) <= Math.abs(Mth.wrapDegrees(silentYaw - right))
                ? left : right;
    }

    static boolean hitsFace(BlockHitResult hit, BlockPos support, Direction face) {
        if (hit == null || hit.getType() != HitResult.Type.BLOCK || hit.isInside()
                || !hit.getBlockPos().equals(support) || hit.getDirection() != face) return false;
        Vec3 point = hit.getLocation().subtract(Vec3.atLowerCornerOf(support));
        double epsilon = 0.00001D;
        return Double.isFinite(point.x) && Double.isFinite(point.y) && Double.isFinite(point.z)
                && point.x >= -epsilon && point.x <= 1D + epsilon
                && point.y >= -epsilon && point.y <= 1D + epsilon
                && point.z >= -epsilon && point.z <= 1D + epsilon;
    }

    static AABB feet(AABB bounds, double bottom) {
        return new AABB(bounds.minX + 1.0E-7D, bottom, bounds.minZ + 1.0E-7D,
                bounds.maxX - 1.0E-7D, bounds.minY + 1.0E-7D, bounds.maxZ - 1.0E-7D);
    }

    static int below(double feetY, boolean grounded) {
        return grounded ? Mth.ceil(feetY - 0.00001D) - 1 : Mth.floor(feetY + 0.00001D) - 1;
    }

    static boolean preciseHit(boolean slab, boolean stairs, BlockPos target, BlockHitResult hit,
                              boolean keepY, double surfaceY) {
        if (hit == null) return false;
        if (!slab && !stairs) return true;
        Direction face = hit.getDirection();
        double localY = hit.getLocation().y - target.getY();
        if (face.getAxis() != Direction.Axis.Y && Math.abs(localY - 0.5D) < 0.015625D) return false;
        if (!keepY) return true;
        if (slab && face.getAxis() == Direction.Axis.Y) return false;
        boolean upper = face == Direction.DOWN || face != Direction.UP && localY > 0.5D;
        return upper == (surfaceY - target.getY() > 0.75D);
    }
}
