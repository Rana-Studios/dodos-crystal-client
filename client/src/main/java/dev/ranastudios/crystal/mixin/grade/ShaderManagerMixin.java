package dev.ranastudios.crystal.mixin.grade;

import com.google.common.collect.ImmutableMap;
import dev.ranastudios.crystal.render.grade.ShaderPatch;
import net.minecraft.client.renderer.ShaderManager;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;


/** Vanilla world shaders get the CrystalGrade field and grading (ShaderPatch). */
@Mixin(ShaderManager.class)
abstract class ShaderManagerMixin {

    @WrapOperation(method = "loadShader", at = @At(value = "INVOKE",
        target = "Lcom/google/common/collect/ImmutableMap$Builder;put(Ljava/lang/Object;Ljava/lang/Object;)Lcom/google/common/collect/ImmutableMap$Builder;"))
    private static ImmutableMap.Builder<?, ?> crystal$patch(ImmutableMap.Builder<?, ?> builder, Object key, Object source,
                                                         Operation<ImmutableMap.Builder<?, ?>> original,
                                                         @Local(argsOnly = true) Identifier file) {
        Object patched = "minecraft".equals(file.getNamespace()) ? ShaderPatch.patch(file.getPath(), (String) source) : source;
        //? if >=26.1 {
        /*// Sodium 0.9 (26.1) loads its terrain shaders here too
        if ("sodium".equals(file.getNamespace()) && dev.ranastudios.crystal.render.compat.SodiumCompat.usable()) {
            if (file.getPath().endsWith("blocks/block_layer_opaque.fsh")) {
                patched = dev.ranastudios.crystal.render.compat.sodium.TerrainSaturation.patchFragment09((String) source);
            } else if (file.getPath().endsWith("blocks/block_layer_opaque.vsh")) {
                patched = dev.ranastudios.crystal.render.compat.sodium.TerrainSaturation.patchVertex09((String) source);
            }
        }
        *///?}
        return original.call(builder, key, patched);
    }

    //? if >=26.1 {
    /*// 26.1 loads includes on their own: the fog include gets the CrystalGrade field and the grading functions
    @WrapOperation(method = "loadInclude", at = @At(value = "INVOKE",
        target = "Lcom/mojang/renderpearl/api/pipeline/ShaderSource$CachedIncludeSource;create(Lnet/minecraft/resources/Identifier;Ljava/lang/String;)Lcom/mojang/renderpearl/api/pipeline/ShaderSource$CachedIncludeSource;"))
    private static com.mojang.renderpearl.api.pipeline.ShaderSource.CachedIncludeSource crystal$patchInclude(Identifier id, String source,
            Operation<com.mojang.renderpearl.api.pipeline.ShaderSource.CachedIncludeSource> original) {
        return original.call(id, "minecraft".equals(id.getNamespace()) ? ShaderPatch.patchInclude(id.getPath(), source) : source);
    }
    *///?}
}
