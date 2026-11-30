package dev.ranastudios.crystal.mixin.sodium;

//? if >=26.1 {
/*import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import dev.ranastudios.crystal.render.compat.sodium.TerrainSaturation;
import dev.ranastudios.crystal.render.compat.sodium.TerrainUniforms;
import net.caffeinemc.mods.sodium.client.render.chunk.DefaultChunkRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/^* Sodium 0.9 (26.1+): CC's CrystalTerrain uniform block is bound right after Sodium binds its own globals. ^/
@Mixin(value = DefaultChunkRenderer.class, remap = false)
abstract class DefaultChunkRendererMixin {
    @WrapOperation(method = "render", at = @At(value = "INVOKE",
        target = "Lcom/mojang/renderpearl/api/commands/RenderPass;setUniform(Ljava/lang/String;Lcom/mojang/blaze3d/buffers/GpuBufferSlice;)V"))
    private void crystal$bind(RenderPass pass, String name, GpuBufferSlice value, Operation<Void> original) {
        original.call(pass, name, value);
        if ("u_Globals".equals(name) && TerrainSaturation.patched()) {
            pass.setUniform(TerrainSaturation.BLOCK, TerrainUniforms.slice());
        }
    }
}
*///?}
