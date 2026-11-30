package dev.ranastudios.crystal.mixin.sodium;

// Sodium 0.6-0.8 (Minecraft 1.21.x) only: Sodium 0.9 for 26.1 has no GL shader classes (M10, D-68)
//? if <26.1 {

import com.mojang.blaze3d.textures.GpuSampler;
import dev.ranastudios.crystal.render.compat.sodium.GlUniformVec4Array;
import dev.ranastudios.crystal.render.compat.sodium.TerrainSaturation;
import net.caffeinemc.mods.sodium.client.gl.shader.uniform.GlUniformFloat4v;
import net.caffeinemc.mods.sodium.client.gl.shader.uniform.GlUniformInt;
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
    /** All null when the shader wasn't patched: then there is nothing to set. */
    @Unique private @Nullable GlUniformFloat4v crystal$grade;
    @Unique private @Nullable GlUniformInt crystal$count;
    @Unique private @Nullable GlUniformVec4Array crystal$rects;
    @Unique private @Nullable GlUniformVec4Array crystal$info;
    @Unique private final float[] crystal$gradeValue = new float[4];

    @Inject(method = "<init>", at = @At("TAIL"))
    private void crystal$bind(ShaderBindingContext context, ChunkShaderOptions options, CallbackInfo ci) {
        crystal$grade = context.bindUniformOptional(TerrainSaturation.GRADE, GlUniformFloat4v::new);
        crystal$count = context.bindUniformOptional(TerrainSaturation.COUNT, GlUniformInt::new);
        crystal$rects = context.bindUniformOptional(TerrainSaturation.RECTS, GlUniformVec4Array::new);
        crystal$info = context.bindUniformOptional(TerrainSaturation.INFO, GlUniformVec4Array::new);
    }

    @Inject(method = "setupState", at = @At("TAIL"))
    private void crystal$set(TerrainRenderPass pass, FogParameters fog, GpuSampler sampler, CallbackInfo ci) {
        if (crystal$grade == null || crystal$count == null) {
            return;
        }
        TerrainSaturation.grade(crystal$gradeValue);
        crystal$grade.set(crystal$gradeValue);
        int n = TerrainSaturation.count();
        crystal$count.setInt(n);
        if (n > 0) {
            if (crystal$rects != null) {
                crystal$rects.set(TerrainSaturation.rects());
            }
            if (crystal$info != null) {
                crystal$info.set(TerrainSaturation.info());
            }
        }
    }
}
//?}
