package dev.ranastudios.crystal.mixin.ui;

import dev.ranastudios.crystal.ui.anim.ScreenSwipe;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Where the open screen changes (Minecraft up to 1.21.x, its Gui from 26.1): starts a swipe between CC screens (D-73). */
//? if >=26.1 {
/*@Mixin(net.minecraft.client.gui.Gui.class)
*///?} else {
@Mixin(Minecraft.class)
//?}
abstract class ScreenSetMixin {
    @Inject(method = "setScreen", at = @At("HEAD"))
    private void crystal$swipe(@Nullable Screen next, CallbackInfo ci) {
        ScreenSwipe.start(Minecraft.getInstance().screen, next);
    }
}
