package dev.ranastudios.crystal.mixin.ui;

import com.llamalad7.mixinextras.sugar.Local;
import dev.ranastudios.crystal.mode.CrystalMode;
import dev.ranastudios.crystal.ui.CButton;
import dev.ranastudios.crystal.ui.CrystalOptionsScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.layouts.GridLayout;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Crystal mode: a purple Crystal Options button under vanilla's option buttons. Off mode: untouched. */
@Mixin(OptionsScreen.class)
abstract class OptionsScreenMixin {

    @Inject(method = "init", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/gui/layouts/HeaderAndFooterLayout;addToContents(Lnet/minecraft/client/gui/layouts/LayoutElement;)Lnet/minecraft/client/gui/layouts/LayoutElement;"))
    private void crystal$button(CallbackInfo ci, @Local GridLayout.RowHelper rows) {
        if (!CrystalMode.on()) {
            return;
        }
        Screen self = (Screen) (Object) this;
        rows.addChild(new CButton(0, 0, 310, 20, Component.translatable("crystal.options.title"), CButton.Kind.PRIMARY,
            b -> Minecraft.getInstance().setScreen(new CrystalOptionsScreen(self))), 2);
    }
}
