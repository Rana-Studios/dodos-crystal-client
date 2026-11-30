package dev.ranastudios.crystal.mixin.delve;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.ranastudios.crystal.drills.DrillManager;
import dev.ranastudios.crystal.rules.DelveCombat;
import dev.ranastudios.crystal.rules.DelveWorld;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Delve damage for every living entity in a Delve world; player-only parts check for Player. */
@Mixin(LivingEntity.class)
abstract class LivingEntityMixin {

    private LivingEntity crystal$self() {
        return (LivingEntity) (Object) this;
    }

    @WrapMethod(method = "hurtServer")
    private boolean crystal$delveHurt(ServerLevel level, DamageSource source, float amount, Operation<Boolean> original) {
        // Drills like Obi Cycle train hands, not survival: no damage at all, in any ruleset
        if (DrillManager.protects(crystal$self())) {
            // Safe Anchor wants to know what the blow would have done
            DrillManager.damageBlocked(crystal$self(), source, amount);
            return false;
        }
        if (!DelveWorld.on(level)) {
            return original.call(level, source, amount);
        }
        float delve = DelveCombat.beforeHurt(level, crystal$self(), source, amount);
        if (Float.isNaN(delve)) {
            return false;
        }
        boolean hurt = original.call(level, source, delve);
        DelveCombat.afterHurt(crystal$self(), source, hurt);
        return hurt;
    }

    @Inject(method = "getDamageAfterArmorAbsorb", at = @At("HEAD"), cancellable = true)
    private void crystal$delveArmour(DamageSource source, float amount, CallbackInfoReturnable<Float> cir) {
        if (crystal$self() instanceof Player p && DelveWorld.on(p.level())) {
            cir.setReturnValue(DelveCombat.afterArmour(p, amount));
        }
    }

    /** Protection enchantments and Resistance do nothing in Delve. */
    @Inject(method = "getDamageAfterMagicAbsorb", at = @At("HEAD"), cancellable = true)
    private void crystal$noMagicAbsorb(DamageSource source, float amount, CallbackInfoReturnable<Float> cir) {
        if (crystal$self() instanceof Player p && DelveWorld.on(p.level())) {
            cir.setReturnValue(amount);
        }
    }

    /** Shields don't block in Delve. */
    @Inject(method = "applyItemBlocking", at = @At("HEAD"), cancellable = true)
    private void crystal$noBlocking(ServerLevel level, DamageSource source, float amount, CallbackInfoReturnable<Float> cir) {
        if (crystal$self() instanceof Player && DelveWorld.on(level)) {
            cir.setReturnValue(0.0f);
        }
    }

    /** A Delve blast pushes once, itself; the hurt knockback of each blow is dropped. */
    //? if >=26.1 {
    /*@Inject(method = "knockback(DDDLnet/minecraft/world/damagesource/DamageSource;FZ)V", at = @At("HEAD"), cancellable = true)
    private void crystal$blastPushesOnce(double strength, double x, double z, net.minecraft.world.damagesource.DamageSource source,
                                         float amount, boolean b, CallbackInfo ci) {
    *///?} else {
    @Inject(method = "knockback", at = @At("HEAD"), cancellable = true)
    private void crystal$blastPushesOnce(double strength, double x, double z, CallbackInfo ci) {
    //?}
        if (DrillManager.protects(crystal$self())
                || (crystal$self() instanceof Player p && DelveCombat.dealing() && DelveWorld.on(p.level()))) {
            ci.cancel();
        }
    }

    @Inject(method = "checkTotemDeathProtection", at = @At("RETURN"))
    private void crystal$wardStone(DamageSource source, CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ() && DelveWorld.on(crystal$self().level())) {
            DelveCombat.popped(crystal$self());
        }
        if (cir.getReturnValueZ() && !crystal$self().level().isClientSide()) {
            // The AI Combat engine counts pops it could see (D-56); only a counter
            dev.ranastudios.crystal.drills.ai.Pops.popped(crystal$self());
        }
    }
}
