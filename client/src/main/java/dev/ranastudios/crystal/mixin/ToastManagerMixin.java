package dev.ranastudios.crystal.mixin;

import dev.ranastudios.crystal.practice.PracticeSession;
import net.minecraft.client.gui.components.toasts.AdvancementToast;
import net.minecraft.client.gui.components.toasts.RecipeToast;
import net.minecraft.client.gui.components.toasts.Toast;
import net.minecraft.client.gui.components.toasts.ToastManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * No advancement or recipe pop-ups in practice worlds: loading a kit hands
 * out netherite and elytras, and every fresh practice world would bury the
 * drill HUD under "Cover Me in Debris". Other worlds are untouched.
 */
@Mixin(ToastManager.class)
abstract class ToastManagerMixin {
    @Inject(method = "addToast", at = @At("HEAD"), cancellable = true)
    private void crystal$quietPractice(Toast toast, CallbackInfo ci) {
        if (PracticeSession.active() && (toast instanceof AdvancementToast || toast instanceof RecipeToast)) {
            ci.cancel();
        }
    }
}
