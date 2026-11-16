package dev.ranastudios.crystal.mixin.sodium;

import com.mojang.blaze3d.textures.GpuSampler;
import dev.ranastudios.crystal.render.compat.sodium.TerrainSaturation;
import net.caffeinemc.mods.sodium.client.gl.shader.uniform.GlUniformFloat;
import net.caffeinemc.mods.sodium.client.render.chunk.shader.ChunkShaderOptions;
import net.caffeinemc.mods.sodium.client.render.chunk.shader.DefaultShaderInterface;
import net.caffeinemc.mods.sodium.client.render.chunk.shader.ShaderBindingContext;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.TerrainRenderPass;
import net.caffeinemc.mods.sodium.client.util.FogParameters;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = DefaultShaderInterface.class, remap = false)
abstract class DefaultShaderInterfaceMixin {
    /** Null when the shader wasn't patched: then there is nothing to set. */
    @Unique private @Nullable GlUniformFloat crystal$saturation;

    @Inject(method = "<init>", at = @At("TAIL"))
    private void crystal$bind(ShaderBindingContext context, ChunkShaderOptions options, CallbackInfo ci) {
        crystal$saturation = context.bindUniformOptional(TerrainSaturation.UNIFORM, GlUniformFloat::new);
    }

    @Inject(method = "setupState", at = @At("TAIL"))
    private void crystal$set(TerrainRenderPass pass, FogParameters fog, GpuSampler sampler, CallbackInfo ci) {
        if (crystal$saturation != null) {
            crystal$saturation.setFloat(TerrainSaturation.saturation);
        }
    }
}
