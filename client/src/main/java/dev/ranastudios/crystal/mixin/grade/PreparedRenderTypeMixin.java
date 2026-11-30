package dev.ranastudios.crystal.mixin.grade;

//? if >=26.1 {
/*import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import dev.ranastudios.crystal.render.grade.Grade;
import dev.ranastudios.crystal.render.grade.Keep;
import net.minecraft.client.renderer.StagedVertexBuffer;
import net.minecraft.client.renderer.rendertype.PreparedRenderType;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/^*
 * A keep-colour twin's draws (render.grade.Keep) use CC's keep or rim fog buffer instead of the world's graded one,
 * then hand the pass back with the world's fog. 26.1 binds fog per render pass, so this is per draw. The draw itself
 * binds RenderSystem's fog (bindDefaultUniforms, just before drawIndexed), so that is what is swapped: setting the
 * pass's uniform first would be overwritten.
 ^/
@Mixin(PreparedRenderType.class)
abstract class PreparedRenderTypeMixin {
    @Shadow
    @Final
    private String name;

    @WrapMethod(method = "draw")
    private void crystal$keepFog(StagedVertexBuffer.ExecuteInfo info, RenderPass pass, RenderPipeline pipeline, Operation<Void> original) {
        Keep.Mode mode = Keep.mode(name);
        GpuBufferSlice fog = mode == null ? null : Grade.fogFor(mode);
        GpuBufferSlice world = RenderSystem.getShaderFog();
        if (mode != null) {
            Keep.counted(fog != null && world != null);
        }
        if (fog == null || world == null) {
            original.call(info, pass, pipeline);
            return;
        }
        RenderSystem.setShaderFog(fog);
        try {
            original.call(info, pass, pipeline);
        } finally {
            RenderSystem.setShaderFog(world);
            pass.setUniform("Fog", world);
        }
    }
}
*///?}
