package dev.ranastudios.crystal.mixin;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import dev.ranastudios.crystal.render.PanoramaPass;
import net.minecraft.client.renderer.CubeMap;
import net.minecraft.client.renderer.RenderPipelines;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(CubeMap.class)
abstract class CubeMapMixin {
    @Unique private static boolean crystal$page;

    /** While the crystal-mode switch moves: two panorama pages, the vanilla one pushed up by the crystal one (D-73). */
    //? if >=26.1 {
    /*@Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void crystal$pages(float xRot, float yRot, CallbackInfo ci) {
        if (crystal$page || !PanoramaPass.split()) {
            return;
        }
        crystal$page = true;
        try {
            for (int page = 0; page < 2; page++) {
                PanoramaPass.page(page);
                ((CubeMap) (Object) this).render(xRot, yRot);
            }
        } finally {
            PanoramaPass.page(-1);
            crystal$page = false;
        }
        ci.cancel();
    }
    *///?} else {
    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void crystal$pages(net.minecraft.client.Minecraft minecraft, float xRot, float yRot, CallbackInfo ci) {
        if (crystal$page || !PanoramaPass.split()) {
            return;
        }
        crystal$page = true;
        try {
            for (int page = 0; page < 2; page++) {
                PanoramaPass.page(page);
                ((CubeMap) (Object) this).render(minecraft, xRot, yRot);
            }
        } finally {
            PanoramaPass.page(-1);
            crystal$page = false;
        }
        ci.cancel();
    }
    //?}

    @Redirect(method = "render", at = @At(value = "FIELD", target = "Lnet/minecraft/client/renderer/RenderPipelines;PANORAMA:Lcom/mojang/blaze3d/pipeline/RenderPipeline;"))
    private RenderPipeline crystal$pipeline() {
        return PanoramaPass.pipeline(RenderPipelines.PANORAMA);
    }

    //? if >=26.1 {
    /*// 26.1 writes the panorama's transform with the model-view matrix only: CC's version adds the colour modulator
    @Redirect(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/DynamicGpuData;writeTransform(Lorg/joml/Matrix4f;)Lcom/mojang/blaze3d/buffers/GpuBufferSlice;"))
    private com.mojang.blaze3d.buffers.GpuBufferSlice crystal$modulator(net.minecraft.client.renderer.DynamicGpuData data, org.joml.Matrix4f modelView) {
        return data.writeTransform(modelView, PanoramaPass.modulator(new Vector4f(1f, 1f, 1f, 1f)));
    }
    *///?} else {
    @ModifyArg(method = "render", index = 1, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/DynamicUniforms;writeTransform(Lorg/joml/Matrix4fc;Lorg/joml/Vector4fc;Lorg/joml/Vector3fc;Lorg/joml/Matrix4fc;)Lcom/mojang/blaze3d/buffers/GpuBufferSlice;"))
    private org.joml.Vector4fc crystal$modulator(org.joml.Vector4fc vanilla) {
        return PanoramaPass.modulator(new Vector4f(vanilla));
    }
    //?}
}
