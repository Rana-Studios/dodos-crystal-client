package dev.ranastudios.crystal.mixin.combat;

import dev.ranastudios.crystal.combat.Combat;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Anchor optimizer: a spent anchor waiting for the server can be placed into, like grass. */
@Mixin(BlockBehaviour.BlockStateBase.class)
abstract class ReplaceGhostMixin {

    @Inject(method = "canBeReplaced(Lnet/minecraft/world/item/context/BlockPlaceContext;)Z", at = @At("HEAD"), cancellable = true)
    private void crystal$ghost(BlockPlaceContext ctx, CallbackInfoReturnable<Boolean> cir) {
        if (ctx.getLevel().isClientSide()
            && Combat.ghostAnchor(((UseOnContextAccessor) ctx).crystal$hitResult().getBlockPos(), (BlockState) (Object) this)) {
            cir.setReturnValue(true);
        }
    }
}
