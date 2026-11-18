package dev.ranastudios.crystal.mixin.render;

import dev.ranastudios.crystal.drills.Dummy;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.world.entity.Avatar;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The practice dummy shows no name tag (D-49). */
@Mixin(AvatarRenderer.class)
abstract class DummyNameMixin {
    @Inject(method = "shouldShowName(Lnet/minecraft/world/entity/Avatar;D)Z", at = @At("HEAD"), cancellable = true)
    private void crystal$hideDummyName(Avatar avatar, double distance, CallbackInfoReturnable<Boolean> cir) {
        if (Dummy.ID.equals(avatar.getUUID())) {
            cir.setReturnValue(false);
        }
    }
}
