package dev.ranastudios.crystal.mixin.model;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.ranastudios.crystal.render.model.PearlRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.ThrownItemRenderer;
import net.minecraft.client.renderer.entity.state.ThrownItemRenderState;
import net.minecraft.client.renderer.state.CameraRenderState;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** CC's pearl: a glowing sphere with a trail instead of the flat item sprite. */
@Mixin(ThrownItemRenderer.class)
abstract class ThrownItemRendererMixin {

    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/client/renderer/entity/state/ThrownItemRenderState;F)V", at = @At("TAIL"))
    private void crystal$id(Entity entity, ThrownItemRenderState state, float partialTick, CallbackInfo ci) {
        if (entity.getType() == EntityType.ENDER_PEARL) {
            state.setData(PearlRenderer.ID, entity.getId());
        }
    }

    @Inject(method = "submit(Lnet/minecraft/client/renderer/entity/state/ThrownItemRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/CameraRenderState;)V",
        at = @At("HEAD"), cancellable = true)
    private void crystal$pearl(ThrownItemRenderState state, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera, CallbackInfo ci) {
        if (state.entityType == EntityType.ENDER_PEARL && PearlRenderer.active()) {
            PearlRenderer.submit(state, pose, collector, camera);
            ci.cancel();
        }
    }
}
