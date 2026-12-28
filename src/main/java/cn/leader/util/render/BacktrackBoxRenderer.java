package cn.leader.util.render;

import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.ColorTargetState;
import com.mojang.blaze3d.pipeline.DepthStencilState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.CompareOp;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.AABB;

import java.util.Arrays;
import java.util.Comparator;

/** A glass shell at the exact server AABB, with the same additive falloff as ChestESP. */
public final class BacktrackBoxRenderer {
    private static final RenderType SURFACE = surface("backtrack_glass", CompareOp.GREATER_THAN_OR_EQUAL);
    private static final RenderType SURFACE_THROUGH = surface("backtrack_glass_through", CompareOp.ALWAYS_PASS);
    private static final RenderType GLOW = glow("backtrack_glow", CompareOp.GREATER_THAN_OR_EQUAL);
    private static final RenderType GLOW_THROUGH = glow("backtrack_glow_through", CompareOp.ALWAYS_PASS);

    private static RenderType surface(String name, CompareOp depth) {
        return RenderType.create("leader_" + name, RenderSetup.builder(
                RenderPipeline.builder(RenderPipelines.DEBUG_FILLED_SNIPPET)
                        .withLocation(Identifier.fromNamespaceAndPath("leadernextgen", "pipeline/" + name))
                        .withDepthStencilState(new DepthStencilState(depth, false))
                        .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
                        .withCull(false).build()).createRenderSetup());
    }

    private static RenderType glow(String name, CompareOp depth) {
        return RenderType.create("leader_" + name, RenderSetup.builder(
                RenderPipeline.builder(RenderPipelines.LINES_SNIPPET)
                        .withLocation(Identifier.fromNamespaceAndPath("leadernextgen", "pipeline/" + name))
                        .withDepthStencilState(new DepthStencilState(depth, false))
                        .withColorTargetState(new ColorTargetState(BlendFunction.LIGHTNING))
                        .build()).createRenderSetup());
    }

    public static void submit(LevelRenderContext context, AABB worldBox, int color, float opacity,
                              float strength, float width, boolean throughWalls) {
        var camera = context.levelState().cameraRenderState;
        if (camera.cullFrustum != null && !camera.cullFrustum.isVisible(worldBox.inflate(0.05))) return;
        var eye = camera.pos;
        AABB box = worldBox.move(-eye.x, -eye.y, -eye.z);
        int tint = 0xFF000000 | (color & 0xFFFFFF);
        context.submitNodeCollector().submitCustomGeometry(context.poseStack(),
                throughWalls ? SURFACE_THROUGH : SURFACE,
                (pose, out) -> shell(pose, out, box, tint, opacity));
        if (strength <= 0F) return;
        // Screen-pixel falloff avoids enlarging the real hitbox or creating ghost entities.
        context.submitNodeCollector().submitCustomGeometry(context.poseStack(),
                throughWalls ? GLOW_THROUGH : GLOW,
                (pose, out) -> silhouette(pose, out, box, tint, strength * opacity / 0.22F, width));
    }

    private static void shell(PoseStack.Pose pose, VertexConsumer out, AABB box, int tint, float opacity) {
        float x0 = (float) box.minX, x1 = (float) box.maxX;
        float y0 = (float) box.minY, y1 = (float) box.maxY;
        float z0 = (float) box.minZ, z1 = (float) box.maxZ;
        Face[] faces = {
                new Face(new float[]{x0,y0,z0, x0,y1,z0, x0,y1,z1, x0,y0,z1}),
                new Face(new float[]{x1,y0,z1, x1,y1,z1, x1,y1,z0, x1,y0,z0}),
                new Face(new float[]{x0,y0,z1, x1,y0,z1, x1,y0,z0, x0,y0,z0}),
                new Face(new float[]{x0,y1,z0, x1,y1,z0, x1,y1,z1, x0,y1,z1}),
                new Face(new float[]{x1,y0,z0, x1,y1,z0, x0,y1,z0, x0,y0,z0}),
                new Face(new float[]{x0,y0,z1, x0,y1,z1, x1,y1,z1, x1,y0,z1})
        };
        // Draw the far glass before the near glass; both sides remain visible through the shell.
        Arrays.sort(faces, Comparator.comparingDouble(Face::distanceSquared).reversed());
        int bright = ColorUtil.interpolate(tint, 0xFFFFFFFF, 0.24F);
        float height = Math.max(0.001F, y1 - y0);
        for (Face face : faces) {
            for (int i = 0; i < 12; i += 3) {
                float y = face.xyz()[i + 1];
                float fraction = Math.clamp((y - y0) / height, 0F, 1F);
                int gradient = ColorUtil.interpolate(tint, bright, fraction);
                int color = ColorUtil.applyAlpha(gradient, (double) (opacity * (0.65F + 0.35F * fraction)));
                out.addVertex(pose, face.xyz()[i], y, face.xyz()[i + 2]).setColor(color);
            }
        }
    }

    private static void silhouette(PoseStack.Pose pose, VertexConsumer out, AABB box, int tint,
                                   float strength, float width) {
        float x0 = (float) box.minX, x1 = (float) box.maxX;
        float y0 = (float) box.minY, y1 = (float) box.maxY;
        float z0 = (float) box.minZ, z1 = (float) box.maxZ;
        // Only silhouette edges bloom. Hidden internal/back edges do not form a wire skeleton.
        for (int x = 0; x < 2; x++) {
            for (int y = 0; y < 2; y++) {
                boolean faceX = x == 0 ? x0 > 0 : x1 < 0;
                boolean faceY = y == 0 ? y0 > 0 : y1 < 0;
                if (faceX != faceY) edge(pose, out, x == 0 ? x0 : x1, y == 0 ? y0 : y1, z0,
                        x == 0 ? x0 : x1, y == 0 ? y0 : y1, z1, tint, strength, width);
            }
            for (int z = 0; z < 2; z++) {
                boolean faceX = x == 0 ? x0 > 0 : x1 < 0;
                boolean faceZ = z == 0 ? z0 > 0 : z1 < 0;
                if (faceX != faceZ) edge(pose, out, x == 0 ? x0 : x1, y0, z == 0 ? z0 : z1,
                        x == 0 ? x0 : x1, y1, z == 0 ? z0 : z1, tint, strength, width);
            }
        }
        for (int y = 0; y < 2; y++) {
            for (int z = 0; z < 2; z++) {
                boolean faceY = y == 0 ? y0 > 0 : y1 < 0;
                boolean faceZ = z == 0 ? z0 > 0 : z1 < 0;
                if (faceY != faceZ) edge(pose, out, x0, y == 0 ? y0 : y1, z == 0 ? z0 : z1,
                        x1, y == 0 ? y0 : y1, z == 0 ? z0 : z1, tint, strength, width);
            }
        }
    }

    private static void edge(PoseStack.Pose pose, VertexConsumer out, float x, float y, float z,
                             float x2, float y2, float z2, int tint, float strength, float width) {
        for (int layer = 4; layer >= 0; layer--) {
            float radius = width * (1.25F + 0.82F * layer * layer);
            int color = ColorUtil.applyAlpha(tint, (double) (Math.min(1F, strength) * 0.46F / (1F + layer * layer)));
            WorldHighlights.line(pose, out, x, y, z, x2, y2, z2, radius, color, color);
        }
    }

    private record Face(float[] xyz) {
        double distanceSquared() {
            double x = (xyz[0] + xyz[3] + xyz[6] + xyz[9]) * 0.25;
            double y = (xyz[1] + xyz[4] + xyz[7] + xyz[10]) * 0.25;
            double z = (xyz[2] + xyz[5] + xyz[8] + xyz[11]) * 0.25;
            return x * x + y * y + z * z;
        }
    }

    private BacktrackBoxRenderer() {}
}
