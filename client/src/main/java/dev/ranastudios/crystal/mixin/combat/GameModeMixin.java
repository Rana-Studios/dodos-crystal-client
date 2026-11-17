package dev.ranastudios.crystal.mixin.combat;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.ranastudios.crystal.combat.Combat;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Crystal and anchor optimizers: hooked where the client sends the hit or the block use. */
@Mixin(MultiPlayerGameMode.class)
abstract class GameModeMixin {

    @Inject(method = "attack", at = @At("TAIL"))
    private void crystal$crystalHit(Player player, Entity target, CallbackInfo ci) {
        if (player instanceof LocalPlayer local) {
            Combat.attacked(local, target);
        }
    }

    @WrapOperation(method = "performUseItemOn", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/block/state/BlockState;useWithoutItem(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/phys/BlockHitResult;)Lnet/minecraft/world/InteractionResult;"))
    private InteractionResult crystal$anchorUse(BlockState state, Level level, Player player, BlockHitResult hit, Operation<InteractionResult> original) {
        InteractionResult result = original.call(state, level, player, hit);
        if (result.consumesAction()) {
            Combat.anchorUsed(hit.getBlockPos(), state);
        }
        return result;
    }
}
