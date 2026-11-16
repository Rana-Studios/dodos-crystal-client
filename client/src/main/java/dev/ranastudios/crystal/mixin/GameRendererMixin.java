package dev.ranastudios.crystal.mixin;

import dev.ranastudios.crystal.dev.Autopilot;
import dev.ranastudios.crystal.dev.DelveAutopilot;
import dev.ranastudios.crystal.dev.ObiAutopilot;
import dev.ranastudios.crystal.dev.PracticeAutopilot;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
abstract class GameRendererMixin {

    // TAIL: the frame is drawn, so screenshots capture it; frame-to-frame timing is the same
    @Inject(method = "render", at = @At("TAIL"))
    private void crystal$frame(DeltaTracker deltaTracker, boolean renderLevel, CallbackInfo ci) {
        Autopilot.onFrame();
        PracticeAutopilot.onFrame();
        DelveAutopilot.onFrame();
        ObiAutopilot.onFrame();
        dev.ranastudios.crystal.dev.KitAutopilot.onFrame();
    }
}
