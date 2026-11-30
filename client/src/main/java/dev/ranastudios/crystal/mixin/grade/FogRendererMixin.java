package dev.ranastudios.crystal.mixin.grade;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.ranastudios.crystal.render.grade.Grade;
import net.minecraft.client.renderer.fog.FogRenderer;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.nio.ByteBuffer;

/**
 * The fog uniform block gets one vec4, CrystalGrade (ShaderPatch). The
 * world fog carries the grade; the GUI's empty fog is all zeros, so GUI
 * items never grey. The fog colour itself is greyed at the source, so the
 * sky, the fog on every shader and the clear colour all agree.
 */
@Mixin(FogRenderer.class)
abstract class FogRendererMixin {

    @ModifyExpressionValue(method = "<clinit>", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/buffers/Std140SizeCalculator;get()I"))
    private static int crystal$size(int vanilla) {
        if (vanilla > Grade.OFFSET) {
            throw new IllegalStateException("Crystal: fog block grew to " + vanilla + " bytes");
        }
        return Grade.FOG_SIZE;
    }

    //? if >=26.1 {
    /*@Inject(method = "updateBuffer(Ljava/nio/ByteBuffer;ILorg/joml/Vector4f;FFFFFF)V", at = @At("TAIL"))
    *///?} else {
    @Inject(method = "updateBuffer", at = @At("TAIL"))
    //?}
    private void crystal$grade(ByteBuffer b, int base, Vector4f colour, float f0, float f1, float f2, float f3, float f4, float f5, CallbackInfo ci) {
        Grade.writeGrade(b, base, colour, f0, f1, f2, f3, f4, f5);
    }

    //? if >=26.1 {
    /*// 26.1 fills the colour into the fog's data, and writes the world fog in its own step after setupFog
    @Inject(method = "computeFogColor", at = @At("TAIL"))
    private void crystal$greyFog(net.minecraft.client.Camera camera, float partialTick, net.minecraft.client.multiplayer.ClientLevel level,
                                 int renderDistance, float darken, Vector4f colour, CallbackInfo ci) {
        Grade.grade(colour);
    }

    @Inject(method = "updateBuffer(Lnet/minecraft/client/renderer/fog/FogData;)V", at = @At("HEAD"))
    private void crystal$beginWorld(net.minecraft.client.renderer.fog.FogData data, CallbackInfo ci) {
        Grade.beginWorldFog();
    }

    @Inject(method = "updateBuffer(Lnet/minecraft/client/renderer/fog/FogData;)V", at = @At("RETURN"))
    private void crystal$endWorld(net.minecraft.client.renderer.fog.FogData data, CallbackInfo ci) {
        Grade.endWorldFog();
    }
    *///?} else {
    @ModifyExpressionValue(method = "setupFog", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/renderer/fog/FogRenderer;computeFogColor(Lnet/minecraft/client/Camera;FLnet/minecraft/client/multiplayer/ClientLevel;IF)Lorg/joml/Vector4f;"))
    private Vector4f crystal$greyFog(Vector4f colour) {
        Grade.grade(colour);
        return colour;
    }

    @Inject(method = "setupFog", at = @At("HEAD"))
    private void crystal$beginWorld(CallbackInfoReturnable<Vector4f> cir) {
        Grade.beginWorldFog();
    }

    @Inject(method = "setupFog", at = @At("RETURN"))
    private void crystal$endWorld(CallbackInfoReturnable<Vector4f> cir) {
        Grade.endWorldFog();
    }
    //?}

    @Inject(method = "endFrame", at = @At("TAIL"))
    private void crystal$rotate(CallbackInfo ci) {
        Grade.endFrame();
    }
}
