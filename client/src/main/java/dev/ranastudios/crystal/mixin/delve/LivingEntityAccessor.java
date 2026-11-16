package dev.ranastudios.crystal.mixin.delve;

import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Dev self test only: sets a fake attacker's swing charge. */
@Mixin(LivingEntity.class)
public interface LivingEntityAccessor {
    @Accessor("attackStrengthTicker")
    void crystal$setAttackStrengthTicker(int ticks);
}
