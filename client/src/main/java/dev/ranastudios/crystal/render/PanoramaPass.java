package dev.ranastudios.crystal.render;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.ranastudios.crystal.mode.CrystalMode;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import org.joml.Vector4f;

/**
 * The title panorama in crystal mode: blurred slightly and grey. While the switch
 * moves, the panorama is two pages (D-73): the vanilla one, in colour, pushed up
 * off the screen, and the crystal one, grey and blurred, coming up from below
 * right under it, so the seam between them is a straight line moving up. With
 * crystal mode fully off the vanilla pipeline is used untouched.
 */
public final class PanoramaPass {
    /** Blur radius at full crystal mode, as an angle on the cube map. ~4 px at 1080p. */
    private static final float MAX_BLUR_RADIANS = 0.005f;

    /** Vanilla's panorama pipeline with our shaders; reads ColorModulator as (saturation, blur, shift up, page cut). */
    public static final RenderPipeline PIPELINE = RenderPipelines.register(
        //? if >=26.1 {
        /*// Built like vanilla's 26.1 panorama pipeline (same bind groups, same order); the 26.1 shader language needs its own file
        RenderPipeline.builder()
            .withBindGroupLayout(net.minecraft.client.renderer.BindGroupLayouts.GLOBALS)
            .withBindGroupLayout(net.minecraft.client.renderer.BindGroupLayouts.PROJECTION)
            .withBindGroupLayout(net.minecraft.client.renderer.BindGroupLayouts.DYNAMIC_TRANSFORMS)
            .withLocation(Identifier.fromNamespaceAndPath("crystal", "pipeline/panorama"))
            .withVertexShader(Identifier.fromNamespaceAndPath("crystal", "core/panorama_v26"))
            .withFragmentShader(Identifier.fromNamespaceAndPath("crystal", "core/panorama_v26"))
            .withBindGroupLayout(net.minecraft.client.renderer.BindGroupLayouts.SAMPLER0)
            .withVertexBinding(0, DefaultVertexFormat.POSITION)
            .withPrimitiveTopology(com.mojang.renderpearl.api.pipeline.PrimitiveTopology.QUADS)
            .withColorTargetState(com.mojang.renderpearl.api.pipeline.ColorTargetState.DEFAULT)
            .build()
        *///?} else {
        RenderPipeline.builder(RenderPipelines.MATRICES_PROJECTION_SNIPPET)
            .withLocation(Identifier.fromNamespaceAndPath("crystal", "pipeline/panorama"))
            .withVertexShader(Identifier.fromNamespaceAndPath("crystal", "core/panorama"))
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

    /** Which page CubeMap is drawing: -1 the one panorama, 0 the vanilla page, 1 the crystal page. */
    private static int page = -1;

    /** While the switch moves the panorama is drawn twice, once per page. */
    public static boolean split() {
        float p = CrystalMode.progress();
        return p > 0.0f && p < 1.0f;
    }

    public static void page(int which) {
        page = which;
    }

    public static RenderPipeline pipeline(RenderPipeline vanilla) {
        return page >= 0 || CrystalMode.progress() > 0.0f ? PIPELINE : vanilla;
    }

    public static Vector4f modulator(Vector4f vanilla) {
        float p = CrystalMode.progress();
        // The seam between the pages, in screen space (-1 bottom, 1 top): the vanilla page's bottom edge. The
        // panorama surrounds the camera, so a moved picture still fills the screen: each page is cut at the seam
        float seam = 2.0f * p - 1.0f;
        if (page == 0) {
            // In colour and sharp, p of a screen up (screen space is 2 tall), only above the seam
            return new Vector4f(1.0f, 0.0f, 2.0f * p, 10.0f + seam);
        }
        if (page == 1) {
            // Grey and blurred, the rest of a screen down, only below the seam
            return new Vector4f(0.0f, MAX_BLUR_RADIANS, -2.0f * (1.0f - p), -10.0f + seam);
        }
        return p > 0.0f ? new Vector4f(1.0f - p, p * MAX_BLUR_RADIANS, 0.0f, 1.0f) : vanilla;
    }
}
