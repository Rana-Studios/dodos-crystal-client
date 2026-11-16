package dev.ranastudios.crystal.mixin.sodium;

import dev.ranastudios.crystal.dev.TerrainGpuTimer;
import net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Bench only: times terrain draws on the GPU (no-op unless the bench enables it). */
@Mixin(value = SodiumWorldRenderer.class, remap = false)
abstract class SodiumWorldRendererMixin {

    @Inject(method = "drawChunkLayer", at = @At("HEAD"))
    private void crystal$begin(CallbackInfo ci) {
        TerrainGpuTimer.begin();
    }

    @Inject(method = "drawChunkLayer", at = @At("RETURN"))
    private void crystal$end(CallbackInfo ci) {
        TerrainGpuTimer.end();
    }
}
