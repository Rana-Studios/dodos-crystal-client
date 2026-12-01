package dev.ranastudios.crystal.mixin.ui;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.ranastudios.crystal.ui.LoadingLook;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Crystal mode's loading screens ("Connecting", "Saving world", "Loading terrain", CC's Custom-world start):
 * CC's dark background with the logo in place of the panorama (D-73). Caught where every screen's background
 * is drawn, so screens that draw their own background are covered too. Portal travel keeps its portal picture.
 */
@Mixin(Screen.class)
abstract class LoadingScreenMixin {

    //? if >=26.1 {
    /*@WrapOperation(method = "extractRenderStateWithTooltipAndSubtitles", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/gui/screens/Screen;renderBackground(Lnet/minecraft/client/gui/GuiGraphics;IIF)V"))
    *///?} else {
    @WrapOperation(method = "renderWithTooltipAndSubtitles", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/gui/screens/Screen;renderBackground(Lnet/minecraft/client/gui/GuiGraphics;IIF)V"))
    //?}
    private void crystal$loadingBackground(Screen screen, GuiGraphics g, int mx, int my, float partialTick, Operation<Void> original) {
        if (LoadingLook.on() && LoadingLook.loadingScreen(screen)
            && !(screen instanceof LevelLoadingScreen l && ((LevelLoadingScreenAccessor) l).crystal$reason() != LevelLoadingScreen.Reason.OTHER)) {
            LoadingLook.screenBackground(g, screen.width, screen.height);
            return;
        }
        original.call(screen, g, mx, my, partialTick);
    }
}
