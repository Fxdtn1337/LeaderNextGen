package cn.leader.util.render;

import cn.leader.Client;
import com.mojang.blaze3d.PrimitiveTopology;
import com.mojang.blaze3d.pipeline.BindGroupLayout;
import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.ColorTargetState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTextureView;
import net.minecraft.resources.Identifier;

import java.util.Optional;

public final class RaindropGlow {
    private static final RenderPipeline HAND = pipeline("hand_glow", "HAND_DEPTH");
    private static final RenderPipeline PLAYER = pipeline("player_glow", null);
    private static final RenderPipeline MONOLITH = pipeline("monolith_glow", "MONOLITH");
    private static boolean handFailed;
    private static boolean playerFailed;
    private static boolean monolithFailed;

    private static RenderPipeline pipeline(String name, String define) {
        var builder = RenderPipeline.builder()
                .withLocation(Identifier.fromNamespaceAndPath("leadernextgen", "pipeline/" + name))
                .withVertexShader(Identifier.withDefaultNamespace("core/screenquad"))
                .withFragmentShader(Identifier.fromNamespaceAndPath("leadernextgen", "core/raindrop_glow"))
                .withBindGroupLayout(BindGroupLayout.builder().withSampler("MaskSampler").build())
                .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                .withDepthStencilState(Optional.empty())
                .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
                .withCull(false);
        if (define != null) builder.withShaderDefine(define);
        return builder.build();
    }

    public static void hand(RenderTarget main) {
        if (handFailed) return;
        try {
            // Vanilla clears the depth buffer immediately before rendering the first-person hands.
            draw(main, main.getDepthTextureView(), HAND);
        } catch (RuntimeException error) {
            handFailed = true;
            Client.logger.warn("Raindrop hand glow is unavailable", error);
        }
    }

    public static void player(RenderTarget main, RenderTarget outline, boolean monolith) {
        if (outline == null || (monolith ? monolithFailed : playerFailed)) return;
        try {
            draw(main, outline.getColorTextureView(), monolith ? MONOLITH : PLAYER);
        } catch (RuntimeException error) {
            if (monolith) monolithFailed = true;
            else playerFailed = true;
            Client.logger.warn("Entity outline glow is unavailable", error);
        }
    }

    private static void draw(RenderTarget target, GpuTextureView mask, RenderPipeline pipeline) {
        if (mask == null) return;
        var encoder = RenderSystem.getDevice().createCommandEncoder();
        var sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        try (var pass = encoder.createRenderPass(() -> "Leader outline glow", target.getColorTextureView(), Optional.empty())) {
            pass.setPipeline(pipeline);
            pass.bindTexture("MaskSampler", mask, sampler);
            pass.draw(3, 1, 0, 0);
        }
    }

    private RaindropGlow() {}
}
