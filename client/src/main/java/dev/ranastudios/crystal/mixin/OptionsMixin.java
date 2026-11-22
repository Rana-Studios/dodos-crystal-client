package dev.ranastudios.crystal.mixin;

import dev.ranastudios.crystal.dev.Autopilot;
import net.minecraft.client.Options;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Options.class)
abstract class OptionsMixin {

    // RETURN, not TAIL: with no options.txt yet (a fresh test folder) load returns early
    @Inject(method = "load", at = @At("RETURN"))
    private void crystal$loaded(CallbackInfo ci) {
        Autopilot.onOptionsLoaded((Options) (Object) this);
    }
}
