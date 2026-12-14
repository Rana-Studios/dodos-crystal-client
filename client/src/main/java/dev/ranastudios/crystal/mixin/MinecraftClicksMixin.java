package dev.ranastudios.crystal.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.ranastudios.crystal.drills.DrillClicks;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Counts fresh attack and use presses for drill misses. consumeClick only
 * returns true per press, so holding a button down isn't a stream of clicks.
 */
@Mixin(Minecraft.class)
abstract class MinecraftClicksMixin {

    @WrapOperation(method = "handleKeybinds", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/KeyMapping;consumeClick()Z"))
    private boolean crystal$countClick(KeyMapping key, Operation<Boolean> original) {
        boolean pressed = original.call(key);
        Minecraft mc = (Minecraft) (Object) this;
        if (pressed && (key == mc.options.keyAttack || key == mc.options.keyUse)) {
            DrillClicks.click();
        }
        // Crosshair Placement (D-77): a fresh click of any mouse key is a shot where the crosshair is
        if (pressed && (key == mc.options.keyAttack || key == mc.options.keyUse || key == mc.options.keyPickItem)) {
            dev.ranastudios.crystal.drills.CrosshairTargets.click(mc.hitResult);
        }
        return pressed;
    }
}
