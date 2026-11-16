package dev.ranastudios.crystal.mixin;

import dev.ranastudios.crystal.practice.PracticeSession;
import net.minecraft.client.server.IntegratedServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(IntegratedServer.class)
abstract class IntegratedServerMixin {

    /** D-09: practice worlds skip the per-chunk disk flush (Windows default); vanilla worlds keep the user's setting. */
    @Inject(method = "forceSynchronousWrites", at = @At("HEAD"), cancellable = true)
    private void crystal$asyncPracticeWrites(CallbackInfoReturnable<Boolean> cir) {
        if (PracticeSession.active()) {
            cir.setReturnValue(false);
        }
    }
}
