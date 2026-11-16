package dev.ranastudios.crystal.mixin.delve;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.ranastudios.crystal.drills.DrillManager;
import dev.ranastudios.crystal.rules.DelveCombat;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.level.Level;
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

    @WrapOperation(method = "useOn", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/Level;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"))
    private boolean crystal$placed(Level level, Entity entity, Operation<Boolean> original) {
        boolean added = original.call(level, entity);
        if (added && entity instanceof EndCrystal crystal) {
            DrillManager.crystalPlaced(level, crystal);
        }
        return added;
    }

    /** 3-tick placement cooldown after every crystal placed. */
    @Inject(method = "useOn", at = @At("RETURN"))
    private void crystal$cooldown(UseOnContext context, CallbackInfoReturnable<InteractionResult> cir) {
        if (cir.getReturnValue() == InteractionResult.SUCCESS && context.getPlayer() != null && DelveWorld.on(context.getLevel())) {
            DelveCombat.crystalPlaced(context.getPlayer());
        }
    }
}
