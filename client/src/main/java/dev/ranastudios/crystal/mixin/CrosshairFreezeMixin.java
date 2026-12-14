package dev.ranastudios.crystal.mixin;

import dev.ranastudios.crystal.drills.CrosshairTargets;
import net.minecraft.client.player.ClientInput;
import net.minecraft.client.player.KeyboardInput;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.phys.Vec2;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Crosshair Placement (D-77): the player stands still and only looks around, so the
 * movement keys (walk, jump, sneak, sprint) do nothing while its run is up. Nothing
 * changes anywhere else: the flag is only ever set by that drill in a practice world.
 */
@Mixin(KeyboardInput.class)
abstract class CrosshairFreezeMixin extends ClientInput {

    @Inject(method = "tick", at = @At("TAIL"))
    private void crystal$freeze(CallbackInfo ci) {
        if (CrosshairTargets.frozen()) {
            this.keyPresses = Input.EMPTY;
            this.moveVector = Vec2.ZERO;
        }
    }
}
