package dev.ranastudios.crystal.mixin.mp;

import dev.ranastudios.crystal.mp.Reconnect;
import net.minecraft.client.gui.screens.ConnectScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Every connection Minecraft starts: a kick belongs to the one before, and the player's own start fresh. */
@Mixin(ConnectScreen.class)
abstract class ConnectMixin {

    @Inject(method = "startConnecting", at = @At("HEAD"))
    private static void crystal$connecting(CallbackInfo ci) {
        Reconnect.connecting();
    }
}
