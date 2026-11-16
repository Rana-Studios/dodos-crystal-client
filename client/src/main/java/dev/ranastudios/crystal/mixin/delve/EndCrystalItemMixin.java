package dev.ranastudios.crystal.mixin.delve;

import dev.ranastudios.crystal.rules.DelveCombat;
import dev.ranastudios.crystal.rules.DelveWorld;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.EndCrystalItem;
import net.minecraft.world.item.context.UseOnContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(EndCrystalItem.class)
abstract class EndCrystalItemMixin {

    /** 3-tick placement cooldown after every crystal placed. */
    @Inject(method = "useOn", at = @At("RETURN"))
    private void crystal$cooldown(UseOnContext context, CallbackInfoReturnable<InteractionResult> cir) {
        if (cir.getReturnValue() == InteractionResult.SUCCESS && context.getPlayer() != null && DelveWorld.on(context.getLevel())) {
            DelveCombat.crystalPlaced(context.getPlayer());
        }
    }
}
