package dev.ranastudios.crystal.mixin.ai;

import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * The AI Combat engine (D-56) reads vanilla's hit protection: for 0.5 s after a blow only damage
 * above the last blow counts, so it needs the last blow's size.
 */
@Mixin(LivingEntity.class)
public interface LivingEntityHurtAccessor {
    @Accessor("lastHurt")
    float crystal$lastHurt();
}
