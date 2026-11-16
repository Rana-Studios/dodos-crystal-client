package dev.ranastudios.crystal.mixin.delve;

import net.minecraft.world.food.FoodData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Delve gapples reset exhaustion, which vanilla has no setter for. */
@Mixin(FoodData.class)
public interface FoodDataAccessor {
    @Accessor("exhaustionLevel")
    void crystal$setExhaustion(float exhaustion);
}
