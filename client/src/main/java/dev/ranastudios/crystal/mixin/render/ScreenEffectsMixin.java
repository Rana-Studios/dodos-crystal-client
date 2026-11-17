package dev.ranastudios.crystal.mixin.render;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.ranastudios.crystal.render.RenderTweaks;
import dev.ranastudios.crystal.render.TotemPop;
import net.minecraft.client.renderer.MultiBufferSource;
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

    @WrapOperation(method = "renderScreenEffect", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/renderer/ScreenEffectRenderer;renderFire(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;Lnet/minecraft/client/renderer/texture/TextureAtlasSprite;)V"))
    private void crystal$fire(PoseStack pose, MultiBufferSource buffers, TextureAtlasSprite sprite, Operation<Void> original) {
        float drop = RenderTweaks.fireDrop();
        if (drop < 0f) {
            return;
        }
        pose.pushPose();
        pose.translate(0f, -drop, 0f);
        original.call(pose, buffers, sprite);
        pose.popPose();
    }

    @Inject(method = "displayItemActivation", at = @At("HEAD"), cancellable = true)
    private void crystal$totemPop(ItemStack stack, RandomSource random, CallbackInfo ci) {
        if (stack.is(Items.TOTEM_OF_UNDYING) && TotemPop.pop()) {
            ci.cancel();
        }
    }
}
