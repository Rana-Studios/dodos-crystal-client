package dev.ranastudios.crystal.render;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.ranastudios.crystal.mode.CrystalMode;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import org.joml.Vector4f;

/**
 * The title panorama in crystal mode: blurred slightly and faded to grayscale,
 * both following the crystal-mode spring. With crystal mode fully off the
 * vanilla pipeline is used untouched.
 */
public final class PanoramaPass {
    /** Blur radius at full crystal mode, as an angle on the cube map. ~4 px at 1080p. */
    private static final float MAX_BLUR_RADIANS = 0.005f;

    /** Vanilla's panorama pipeline with our fragment shader; reads ColorModulator as (saturation, blur, -, -). */
    public static final RenderPipeline PIPELINE = RenderPipelines.register(
        //? if >=26.1 {
        /*// Built like vanilla's 26.1 panorama pipeline (same bind groups, same order); the 26.1 shader language needs its own file
        RenderPipeline.builder()
            .withBindGroupLayout(net.minecraft.client.renderer.BindGroupLayouts.GLOBALS)
            .withBindGroupLayout(net.minecraft.client.renderer.BindGroupLayouts.PROJECTION)
            .withBindGroupLayout(net.minecraft.client.renderer.BindGroupLayouts.DYNAMIC_TRANSFORMS)
            .withLocation(Identifier.fromNamespaceAndPath("crystal", "pipeline/panorama"))
            .withVertexShader("core/panorama")
            .withFragmentShader(Identifier.fromNamespaceAndPath("crystal", "core/panorama_v26"))
            .withBindGroupLayout(net.minecraft.client.renderer.BindGroupLayouts.SAMPLER0)
            .withVertexBinding(0, DefaultVertexFormat.POSITION)
            .withPrimitiveTopology(com.mojang.renderpearl.api.pipeline.PrimitiveTopology.QUADS)
            .withColorTargetState(com.mojang.renderpearl.api.pipeline.ColorTargetState.DEFAULT)
            .build()
        *///?} else {
        RenderPipeline.builder(RenderPipelines.MATRICES_PROJECTION_SNIPPET)
            .withLocation(Identifier.fromNamespaceAndPath("crystal", "pipeline/panorama"))
            .withVertexShader("core/panorama")
            .withFragmentShader(Identifier.fromNamespaceAndPath("crystal", "core/panorama"))
            .withSampler("Sampler0")
            .withDepthWrite(false)
            .withColorWrite(true, false)
            .withVertexFormat(DefaultVertexFormat.POSITION, VertexFormat.Mode.QUADS)
            .build()
        //?}
    );

    private PanoramaPass() {}

    /** Forces class init, which registers the pipeline before the first resource load. */
    public static void init() {}

    public static RenderPipeline pipeline(RenderPipeline vanilla) {
        return CrystalMode.progress() > 0.0f ? PIPELINE : vanilla;
    }

    public static Vector4f modulator(Vector4f vanilla) {
        float p = CrystalMode.progress();
        return p > 0.0f ? new Vector4f(1.0f - p, p * MAX_BLUR_RADIANS, 0.0f, 1.0f) : vanilla;
    }
}
