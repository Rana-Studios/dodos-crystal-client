package dev.ranastudios.crystal.mixin.sodium;

//? if >=26.1 {
/*import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import dev.ranastudios.crystal.render.compat.sodium.TerrainSaturation;
import dev.ranastudios.crystal.render.compat.sodium.TerrainUniforms;
import net.caffeinemc.mods.sodium.client.render.chunk.ShaderChunkRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/^* Sodium 0.9 (26.1+): its terrain pipelines also take CC's CrystalTerrain uniform block (TerrainUniforms), when CC's patch went into its shaders. ^/
@Mixin(value = ShaderChunkRenderer.class, remap = false)
abstract class ShaderChunkRendererMixin {
    @ModifyExpressionValue(method = {"createShader", "createOITShader"}, at = @At(value = "INVOKE",
        target = "Lcom/mojang/blaze3d/pipeline/RenderPipeline;builder([Lcom/mojang/renderpearl/api/pipeline/RenderPipeline$Snippet;)Lcom/mojang/renderpearl/api/pipeline/RenderPipeline$Builder;"))
    private RenderPipeline.Builder crystal$block(RenderPipeline.Builder builder) {
        return TerrainSaturation.patched() ? builder.withBindGroupLayout(TerrainUniforms.LAYOUT) : builder;
    }
}
*///?}
