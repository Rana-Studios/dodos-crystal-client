package dev.ranastudios.crystal.mixin.delve;

import dev.ranastudios.crystal.rules.DelveCombat;
import dev.ranastudios.crystal.rules.DelveWorld;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.Consumable;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Consumable.class)
abstract class ConsumableMixin {

    /** Delve gapples replace vanilla's eating effects entirely. */
    @Inject(method = "onConsume", at = @At("HEAD"), cancellable = true)
    private void crystal$delveApple(Level level, LivingEntity entity, ItemStack stack, CallbackInfoReturnable<ItemStack> cir) {
        if (entity instanceof ServerPlayer p && DelveWorld.on(level) && DelveCombat.eat(p, stack)) {
            cir.setReturnValue(stack);
        }
    }
}
