package dev.ranastudios.crystal.mixin.ui;

import dev.ranastudios.crystal.ui.RefillHighlight;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Refill highlight: a soft background behind watched items, drawn before the item itself. */
@Mixin(AbstractContainerScreen.class)
abstract class ContainerScreenMixin {

    //? if >=26.1 {
    /*@Inject(method = "extractSlot", at = @At("HEAD"))
    *///?} else {
    @Inject(method = "renderSlot", at = @At("HEAD"))
    //?}
    private void crystal$refill(GuiGraphics g, Slot slot, int mouseX, int mouseY, CallbackInfo ci) {
        RefillHighlight.slot(g, slot.x, slot.y, slot.getItem());
    }
}
