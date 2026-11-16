package dev.ranastudios.crystal.mixin.delve;

import dev.ranastudios.crystal.drills.DrillManager;
import dev.ranastudios.crystal.render.DelveAnchorRenderer;
import dev.ranastudios.crystal.rules.DelveAnchors;
import dev.ranastudios.crystal.rules.DelveWorld;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Every block change goes to the running drill (server side). Every anchor
 * appearing or vanishing, however it happens (placed, mined,
 * exploded, pushed): the server drops its charges, the client tracks where to
 * draw the Delve texture.
 */
@Mixin(LevelChunk.class)
abstract class LevelChunkMixin {

    @Inject(method = "setBlockState", at = @At("RETURN"))
    private void crystal$anchorChanged(BlockPos pos, BlockState state, int flags, CallbackInfoReturnable<BlockState> cir) {
        BlockState old = cir.getReturnValue();
        if (old == null) {
            return;
        }
        var level = ((LevelChunk) (Object) this).getLevel();
        if (!level.isClientSide()) {
            DrillManager.blockChanged(level, pos, state);
        }
        boolean was = old.is(Blocks.RESPAWN_ANCHOR);
        boolean is = state.is(Blocks.RESPAWN_ANCHOR);
        if (was == is) {
            return;
        }
        if (level instanceof ServerLevel server) {
            if (was && DelveWorld.on(server)) {
                DelveAnchors.clear(server, pos);
            }
        } else {
            DelveAnchorRenderer.changed(pos, is);
        }
    }
}
