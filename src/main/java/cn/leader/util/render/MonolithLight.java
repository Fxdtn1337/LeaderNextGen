package cn.leader.util.render;

import cn.leader.Client;
import com.mojang.blaze3d.PrimitiveTopology;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.Std140Builder;
import com.mojang.blaze3d.pipeline.BindGroupLayout;
import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.ColorTargetState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.shaders.UniformType;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.lwjgl.system.MemoryStack;

import java.util.Optional;

/** Light visible world surfaces before the hand pass clears level depth. */
public final class MonolithLight {
    private static final RenderPipeline LIGHT = RenderPipeline.builder()
            .withLocation(Identifier.fromNamespaceAndPath("leadernextgen", "pipeline/monolith_light"))
            .withVertexShader(Identifier.withDefaultNamespace("core/screenquad"))
            .withFragmentShader(Identifier.fromNamespaceAndPath("leadernextgen", "core/monolith_light"))
            .withBindGroupLayout(BindGroupLayout.builder().withSampler("SceneDepth")
                    .withUniform("TargetLight", UniformType.UNIFORM_BUFFER).build())
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
            .withDepthStencilState(Optional.empty())
            .withColorTargetState(new ColorTargetState(BlendFunction.ADDITIVE))
            .withCull(false).build();
    private static boolean unavailable;

    public static void draw(RenderTarget main, Matrix4fc projection, Matrix4fc view, Vec3 center,
                            float radius, float strength) {
        if (unavailable || main.getDepthTextureView() == null) return;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            var inverse = new Matrix4f(projection).mul(RenderSystem.getModelViewMatrixCopy()).mul(view).invert();
            var device = RenderSystem.getDevice().getDeviceInfo();
            var data = Std140Builder.onStack(stack, 96).putMat4f(inverse)
                    .putVec4((float) center.x, (float) center.y, (float) center.z, strength)
                    .putVec4(device.isZZeroToOne() ? 1F : 2F, device.isZZeroToOne() ? 0F : -1F,
                            1F / (radius * radius), 0F);
            var encoder = RenderSystem.getDevice().createCommandEncoder();
            var uniforms = encoder.transientMemory().uploadGpu(data.get(), device.limits().minUniformOffsetAlignment(),
                    GpuBuffer.USAGE_UNIFORM);
            var sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
            try (var pass = encoder.createRenderPass(() -> "Leader target light", main.getColorTextureView(), Optional.empty())) {
                pass.setPipeline(LIGHT);
                pass.bindTexture("SceneDepth", main.getDepthTextureView(), sampler);
                pass.setUniform("TargetLight", uniforms);
                pass.draw(3, 1, 0, 0);
            }
        } catch (RuntimeException error) {
            unavailable = true;
            Client.logger.warn("Monolith target light is unavailable", error);
        }
    }

    private MonolithLight() {}
}
