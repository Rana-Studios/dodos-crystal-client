package dev.ranastudios.crystal.mixin.delve;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.ranastudios.crystal.rules.DelveCombat;
import dev.ranastudios.crystal.rules.DelveWorld;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Player.class)
abstract class PlayerMixin {

    private Player crystal$self() {
        return (Player) (Object) this;
    }

    /** Delve melee scales with the charge the swing started at. */
    @Inject(method = "attack", at = @At("HEAD"))
    private void crystal$swing(Entity target, CallbackInfo ci) {
        if (DelveWorld.on(crystal$self().level())) {
            DelveCombat.swingStarts(crystal$self(), crystal$self().getAttackStrengthScale(0.5f));
        }
    }

    @Inject(method = "doSweepAttack", at = @At("HEAD"))
    private void crystal$sweepStart(Entity target, float damage, DamageSource source, float strength, CallbackInfo ci) {
        DelveCombat.sweep(true);
    }

    @Inject(method = "doSweepAttack", at = @At("RETURN"))
    private void crystal$sweepEnd(Entity target, float damage, DamageSource source, float strength, CallbackInfo ci) {
        DelveCombat.sweep(false);
    }

    /** Absorption doesn't soak Delve damage. Only the first read: the second keeps the bar unchanged. */
    @WrapOperation(method = "actuallyHurt", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/entity/player/Player;getAbsorptionAmount()F", ordinal = 0))
    private float crystal$noAbsorption(Player self, Operation<Float> original) {
        return DelveWorld.on(self.level()) ? 0.0f : original.call(self);
    }
}
