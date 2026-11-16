package dev.ranastudios.crystal.mixin;

import dev.ranastudios.crystal.dev.Autopilot;
import net.minecraft.client.Options;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Options.class)
abstract class OptionsMixin {

    @Inject(method = "load", at = @At("TAIL"))
    private void crystal$loaded(CallbackInfo ci) {
        Autopilot.onOptionsLoaded((Options) (Object) this);
    }
}
