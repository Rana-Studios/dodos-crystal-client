package dev.ranastudios.crystal.mixin.model;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.ranastudios.crystal.mode.CrystalMode;
import dev.ranastudios.crystal.render.model.CrystalModel;
import dev.ranastudios.crystal.render.model.CrystalRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EndCrystalRenderer;
import net.minecraft.client.renderer.entity.state.EndCrystalRenderState;
import net.minecraft.client.renderer.state.CameraRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * CC's crystal models in every world, Delve worlds included (D-17). Only
 * what is drawn changes: the entity, its hitbox and its shadow stay vanilla.
 * Crystals tied to a beam (the dragon fight) keep the vanilla look.
 */
@Mixin(EndCrystalRenderer.class)
abstract class EndCrystalRendererMixin {

    @Inject(method = "submit(Lnet/minecraft/client/renderer/entity/state/EndCrystalRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/CameraRenderState;)V",
        at = @At("HEAD"), cancellable = true)
    private void crystal$model(EndCrystalRenderState state, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera, CallbackInfo ci) {
        if (!CrystalMode.on() || state.beamOffset != null) {
            return;
        }
        dev.ranastudios.crystal.render.model.CrystalShatter.seen(state.x, state.y, state.z);
        CrystalModel model = CrystalModel.current();
        if (model == null) {
            return;
        }
        CrystalRenderer.draw(model, pose, collector::submitCustomGeometry, state.ageInTicks, state.lightCoords, camera.orientation);
        ci.cancel();
    }
}
