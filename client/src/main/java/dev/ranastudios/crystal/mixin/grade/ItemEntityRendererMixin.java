package dev.ranastudios.crystal.mixin.grade;

import dev.ranastudios.crystal.render.grade.Grade;
import net.minecraft.client.renderer.entity.ItemEntityRenderer;
import net.minecraft.client.renderer.entity.state.ItemEntityRenderState;
import net.minecraft.world.entity.item.ItemEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Dropped highlighted items keep their colour. */
@Mixin(ItemEntityRenderer.class)
abstract class ItemEntityRendererMixin {

    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/item/ItemEntity;Lnet/minecraft/client/renderer/entity/state/ItemEntityRenderState;F)V", at = @At("TAIL"))
    private void crystal$keep(ItemEntity entity, ItemEntityRenderState state, float partialTick, CallbackInfo ci) {
        state.setData(Grade.KEEP, Grade.highlighted(entity.getItem()));
    }
}
