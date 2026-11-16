package dev.ranastudios.crystal.mixin.delve;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.ranastudios.crystal.rules.DelveExplosions;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerExplosion;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;

/** Delve anchor craters: shaped block list, no drops. Other explosions pass through unchanged. */
@Mixin(ServerExplosion.class)
abstract class ServerExplosionMixin {
    @Shadow @Final private ServerLevel level;
    @Shadow @Final private Vec3 center;

    @ModifyExpressionValue(method = "explode", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/ServerExplosion;calculateExplodedPositions()Ljava/util/List;"))
    private List<BlockPos> crystal$crater(List<BlockPos> blocks) {
        return DelveExplosions.shape(level, center, blocks);
    }

    @WrapOperation(method = "interactWithBlocks", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/block/Block;popResource(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/item/ItemStack;)V"))
    private void crystal$noDrops(Level level, BlockPos pos, ItemStack stack, Operation<Void> original) {
        if (!DelveExplosions.noDrops()) {
            original.call(level, pos, stack);
        }
    }
}
