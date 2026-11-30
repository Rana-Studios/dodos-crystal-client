package dev.ranastudios.crystal.mixin.sodium;

// Sodium 0.6-0.8 (Minecraft 1.21.x) only: Sodium 0.9 for 26.1 has no GL shader classes (M10, D-68)
//? if <26.1 {

import dev.ranastudios.crystal.render.compat.sodium.TerrainSaturation;
import net.caffeinemc.mods.sodium.client.gl.shader.ShaderLoader;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = ShaderLoader.class, remap = false)
abstract class ShaderLoaderMixin {

    @Inject(method = "getShaderSource", at = @At("RETURN"), cancellable = true)
    private static void crystal$patchTerrain(Identifier name, CallbackInfoReturnable<String> cir) {
        if (!"sodium".equals(name.getNamespace())) {
            return;
        }
        switch (name.getPath()) {
            case "blocks/block_layer_opaque.fsh" -> cir.setReturnValue(TerrainSaturation.patchFragment(cir.getReturnValue()));
            case "blocks/block_layer_opaque.vsh" -> cir.setReturnValue(TerrainSaturation.patchVertex(cir.getReturnValue()));
            default -> { }
        }
    }
}
//?}
