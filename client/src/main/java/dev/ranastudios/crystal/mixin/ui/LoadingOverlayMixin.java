package dev.ranastudios.crystal.mixin.ui;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import dev.ranastudios.crystal.ui.LoadingLook;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.LoadingOverlay;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.IntSupplier;

/**
 * Crystal mode's start-up and resource-reload screen (D-73): CC's dark background in place of Mojang's red (or
 * black), CC's logo in place of the Mojang Studios logo, and a purple progress bar. Crystal mode off: vanilla's.
 */
@Mixin(LoadingOverlay.class)
abstract class LoadingOverlayMixin {
    @Shadow private float currentProgress;

    /** Mojang's logo is drawn as two halves: CC's logo goes in with the first, the second is skipped. */
    @Unique private boolean crystal$secondHalf;

    //? if >=26.1 {
    /*@WrapOperation(method = "extractRenderState", at = @At(value = "INVOKE", target = "Ljava/util/function/IntSupplier;getAsInt()I"))
    *///?} else {
    @WrapOperation(method = "render", at = @At(value = "INVOKE", target = "Ljava/util/function/IntSupplier;getAsInt()I"))
    //?}
    private int crystal$background(IntSupplier brand, Operation<Integer> original) {
        return LoadingLook.on() ? LoadingLook.BACKGROUND : original.call(brand);
    }

    //? if >=26.1 {
    /*@WrapOperation(method = "extractRenderState", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/gui/GuiGraphics;blit(Lcom/mojang/blaze3d/pipeline/RenderPipeline;Lnet/minecraft/resources/Identifier;IIFFIIIIIII)V"))
    *///?} else {
    @WrapOperation(method = "render", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/gui/GuiGraphics;blit(Lcom/mojang/blaze3d/pipeline/RenderPipeline;Lnet/minecraft/resources/Identifier;IIFFIIIIIII)V"))
    //?}
    private void crystal$logo(GuiGraphics g, RenderPipeline pipeline, Identifier texture, int x, int y, float u, float v, int w, int h,
                              int uw, int vh, int tw, int th, int colour, Operation<Void> original) {
        if (!LoadingLook.on() || !texture.equals(LoadingOverlay.MOJANG_STUDIOS_LOGO_LOCATION)) {
            original.call(g, pipeline, texture, x, y, u, v, w, h, uw, vh, tw, th, colour);
            return;
        }
        // The first half starts at the logo's left edge and is half its width
        if (!crystal$secondHalf) {
            LoadingLook.overlayLogo(g, g.guiWidth(), g.guiHeight(), w * 2f, ARGB.alpha(colour) / 255f);
        }
        crystal$secondHalf = !crystal$secondHalf;
    }

    //? if >=26.1 {
    /*@Inject(method = "extractProgressBar", at = @At("HEAD"), cancellable = true)
    *///?} else {
    @Inject(method = "drawProgressBar", at = @At("HEAD"), cancellable = true)
    //?}
    private void crystal$bar(GuiGraphics g, int x0, int y0, int x1, int y1, float alpha, CallbackInfo ci) {
        if (LoadingLook.on()) {
            // Vanilla's is 10 high: CC's is a thin 4 in its middle
            LoadingLook.bar(g, x0, y0 + 3, x1, y1 - 3, currentProgress, alpha);
            ci.cancel();
        }
    }
}
