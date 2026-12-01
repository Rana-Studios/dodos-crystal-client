package dev.ranastudios.crystal.mixin.ui;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.ranastudios.crystal.ui.anim.ScreenSwipe;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Moves a CC screen's contents while it swipes or rises in (D-73); its background stays put. */
@Mixin(Screen.class)
abstract class ScreenSwipeMixin {

    //? if >=26.1 {
    /*@WrapOperation(method = "extractRenderStateWithTooltipAndSubtitles", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/gui/screens/Screen;extractRenderState(Lnet/minecraft/client/gui/GuiGraphics;IIF)V"))
    *///?} else {
    @WrapOperation(method = "renderWithTooltipAndSubtitles", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/gui/screens/Screen;render(Lnet/minecraft/client/gui/GuiGraphics;IIF)V"))
    //?}
    private void crystal$swipe(Screen screen, GuiGraphics g, int mx, int my, float partialTick, Operation<Void> original) {
        ScreenSwipe.render(screen, g, mx, my, partialTick, () -> original.call(screen, g, mx, my, partialTick));
    }
}
