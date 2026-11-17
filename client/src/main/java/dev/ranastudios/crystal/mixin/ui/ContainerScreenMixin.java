package dev.ranastudios.crystal.mixin.ui;

import dev.ranastudios.crystal.ui.RefillHighlight;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.AbstractContainerMenu;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Refill highlight: outlines kit slots that need refilling, drawn over the slots. */
@Mixin(AbstractContainerScreen.class)
abstract class ContainerScreenMixin {
    @Shadow @Final protected AbstractContainerMenu menu;

    @Inject(method = "renderSlots", at = @At("TAIL"))
    private void crystal$refill(GuiGraphics g, int mouseX, int mouseY, CallbackInfo ci) {
        RefillHighlight.render(g, menu.slots);
    }
}
