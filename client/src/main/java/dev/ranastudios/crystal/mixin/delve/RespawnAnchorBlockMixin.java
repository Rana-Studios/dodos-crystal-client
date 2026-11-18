package dev.ranastudios.crystal.mixin.delve;

import dev.ranastudios.crystal.practice.PracticeWorlds;
import dev.ranastudios.crystal.practice.WorldMeta;
import dev.ranastudios.crystal.rules.DelveAnchors;
import dev.ranastudios.crystal.rules.DelveWorld;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(RespawnAnchorBlock.class)
abstract class RespawnAnchorBlockMixin {

    @Inject(method = "useItemOn", at = @At("HEAD"), cancellable = true)
    private void crystal$delveAnchor(ItemStack held, BlockState state, Level level, BlockPos pos, Player player,
                                     InteractionHand hand, BlockHitResult hit, CallbackInfoReturnable<InteractionResult> cir) {
        if (level instanceof ServerLevel server && DelveWorld.on(server)) {
            InteractionResult result = DelveAnchors.use(server, pos, state, player, held);
            if (result != null) {
                cir.setReturnValue(result);
            }
        } else if (level.isClientSide() && crystal$delveClient()) {
            // No vanilla prediction (a lit anchor, a set spawn): the server answers
            if (!(player.isShiftKeyDown() && !held.isEmpty()) && (held.is(Items.GLOWSTONE) || DelveAnchors.clientCharges(pos) > 0)) {
                cir.setReturnValue(InteractionResult.SUCCESS);
            }
        }
    }

    /** Vanilla charging (Delve worlds charge through DelveAnchors): the drill hears it. */
    @Inject(method = "charge", at = @At("TAIL"))
    private static void crystal$charged(net.minecraft.world.entity.Entity entity, Level level, BlockPos pos, BlockState state, CallbackInfo ci) {
        if (!level.isClientSide()) {
            dev.ranastudios.crystal.drills.DrillManager.anchorCharged(level, pos);
        }
    }

    /** Vanilla detonation, before its blast: the drill hears it. */
    @Inject(method = "explode", at = @At("HEAD"))
    private void crystal$detonating(BlockState state, ServerLevel level, BlockPos pos, CallbackInfo ci) {
        dev.ranastudios.crystal.drills.DrillManager.anchorDetonated(level, pos);
    }

    private static boolean crystal$delveClient() {
        var playing = PracticeWorlds.playing();
        return playing != null && WorldMeta.DELVE.equals(playing.meta().ruleset);
    }
}
