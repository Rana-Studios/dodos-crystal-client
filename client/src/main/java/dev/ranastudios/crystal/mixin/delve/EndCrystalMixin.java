package dev.ranastudios.crystal.mixin.delve;

import dev.ranastudios.crystal.drills.DrillManager;
import dev.ranastudios.crystal.rules.DelveCombat;
import dev.ranastudios.crystal.rules.DelveWorld;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(EndCrystal.class)
abstract class EndCrystalMixin {

    /** Where vanilla would remove the crystal and explode: Delve blast instead. Explosions included, so crystals chain. */
    @Inject(method = "hurtServer", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/entity/boss/enderdragon/EndCrystal;remove(Lnet/minecraft/world/entity/Entity$RemovalReason;)V"),
        cancellable = true)
    private void crystal$delveBlast(ServerLevel level, DamageSource source, float amount, CallbackInfoReturnable<Boolean> cir) {
        EndCrystal self = (EndCrystal) (Object) this;
        if (source.getEntity() != null) {
            DrillManager.crystalBroken(level, self, source.getEntity());
        }
        if (DelveWorld.on(level)) {
            DelveCombat.crystalHit(level, self, source);
            cir.setReturnValue(true);
        }
    }
}
