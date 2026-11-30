package dev.ranastudios.crystal.mixin.render;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.ranastudios.crystal.render.RenderTweaks;
import dev.ranastudios.crystal.render.TotemPop;
import net.minecraft.client.renderer.ScreenEffectRenderer;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Render tab: fire overlay height; Models tab: totem pop style. */
@Mixin(ScreenEffectRenderer.class)
abstract class ScreenEffectsMixin {

    //? if >=26.1 {
    /*@WrapOperation(method = "submit", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/renderer/ScreenEffectRenderer;submitFire(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/texture/TextureAtlasSprite;)V"))
    private void crystal$fire(PoseStack pose, net.minecraft.client.renderer.SubmitNodeCollector buffers, TextureAtlasSprite sprite, Operation<Void> original) {
    *///?} else {
    @WrapOperation(method = "renderScreenEffect", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/renderer/ScreenEffectRenderer;renderFire(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;Lnet/minecraft/client/renderer/texture/TextureAtlasSprite;)V"))
    private void crystal$fire(PoseStack pose, net.minecraft.client.renderer.MultiBufferSource buffers, TextureAtlasSprite sprite, Operation<Void> original) {
    //?}
        float drop = RenderTweaks.fireDrop();
        if (drop < 0f) {
            return;
        }
        pose.pushPose();
        pose.translate(0f, -drop, 0f);
        original.call(pose, buffers, sprite);
        pose.popPose();
    }

    // 26.1 moved the item activation to LocalPlayer (render.TotemPopMixin)
    //? if <26.1 {
    @Inject(method = "displayItemActivation", at = @At("HEAD"), cancellable = true)
    private void crystal$totemPop(ItemStack stack, RandomSource random, CallbackInfo ci) {
        if (stack.is(Items.TOTEM_OF_UNDYING) && TotemPop.pop()) {
            ci.cancel();
        }
    }
    //?}
}
