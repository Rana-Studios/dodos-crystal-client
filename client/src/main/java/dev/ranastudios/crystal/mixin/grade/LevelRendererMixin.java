package dev.ranastudios.crystal.mixin.grade;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.ranastudios.crystal.render.grade.Grade;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.state.CameraRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Keep-colour entities leave the normal (graded) entity step; Grade draws them later (D-34). 26.1: see render.grade.Keep. */
@Mixin(LevelRenderer.class)
abstract class LevelRendererMixin {

    @WrapOperation(method = "submitEntities", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/renderer/entity/EntityRenderDispatcher;submit(Lnet/minecraft/client/renderer/entity/state/EntityRenderState;Lnet/minecraft/client/renderer/state/CameraRenderState;DDDLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;)V"))
    private void crystal$deferKeep(EntityRenderDispatcher dispatcher, EntityRenderState state, CameraRenderState camera,
                                   double x, double y, double z, PoseStack pose, SubmitNodeCollector collector, Operation<Void> original) {
        //? if >=26.1 {
        /*// 26.1: drawn in place, through twins of their render types that keep the colour
        dev.ranastudios.crystal.render.grade.Keep.Mode mode = dev.ranastudios.crystal.render.grade.Keep.mode(state);
        original.call(dispatcher, state, camera, x, y, z, pose,
            mode == null ? collector : dev.ranastudios.crystal.render.grade.Keep.collector(collector, mode));
        *///?} else {
        if (!Grade.defer(state, x, y, z)) {
            original.call(dispatcher, state, camera, x, y, z, pose, collector);
        }
        //?}
    }
}
