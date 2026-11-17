package dev.ranastudios.crystal.mixin.combat;

import dev.ranastudios.crystal.combat.Combat;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.EnderpearlItem;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Pearl optimizer: the client's own run of the throw (it only plays the sound in vanilla) shows a pearl too. */
@Mixin(EnderpearlItem.class)
abstract class PearlItemMixin {

    @Inject(method = "use", at = @At("HEAD"))
    private void crystal$predict(Level level, Player player, InteractionHand hand, CallbackInfoReturnable<InteractionResult> cir) {
        if (level.isClientSide() && player instanceof LocalPlayer local) {
            Combat.pearlThrown(local, player.getItemInHand(hand));
        }
    }
}
