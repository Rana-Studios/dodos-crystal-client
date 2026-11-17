package dev.ranastudios.crystal.mixin.combat;

import dev.ranastudios.crystal.combat.Combat;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Food optimizer: your eating stops on the tick it finishes, not when the server's answer arrives. */
@Mixin(LivingEntity.class)
abstract class UseTickMixin {
    @Shadow protected int useItemRemaining;

    @Inject(method = "updateUsingItem", at = @At("TAIL"))
    private void crystal$finishedEating(ItemStack stack, CallbackInfo ci) {
        if ((Object) this instanceof LocalPlayer local && local.level().isClientSide()) {
            Combat.useTicked(local, stack, useItemRemaining);
        }
    }
}
