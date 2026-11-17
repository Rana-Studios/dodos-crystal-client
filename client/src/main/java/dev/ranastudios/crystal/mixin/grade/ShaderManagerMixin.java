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
        return original.call(builder, key, patched);
    }
}
