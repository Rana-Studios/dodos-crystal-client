package dev.ranastudios.crystal.mixin.delve;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.ranastudios.crystal.drills.DrillManager;
import dev.ranastudios.crystal.rules.DelveExplosions;
import net.minecraft.world.entity.Entity;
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
import java.util.Map;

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

    /** A drill-protected player isn't pushed by explosions (and the client isn't told to push them). */
    @WrapOperation(method = "hurtEntities", at = @At(value = "INVOKE",
        //? if >=26.1 {
        /*target = "Lnet/minecraft/world/entity/Entity;pushFromExplosion(Lnet/minecraft/world/phys/Vec3;)V"))
        *///?} else {
        target = "Lnet/minecraft/world/entity/Entity;push(Lnet/minecraft/world/phys/Vec3;)V"))
        //?}
    private void crystal$noPush(Entity entity, Vec3 push, Operation<Void> original) {
        if (!DrillManager.protects(entity)) {
            original.call(entity, push);
        }
    }

    @WrapOperation(method = "hurtEntities", at = @At(value = "INVOKE",
        target = "Ljava/util/Map;put(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;"))
    private Object crystal$noClientPush(Map<Object, Object> map, Object player, Object push, Operation<Object> original) {
        return DrillManager.protects((Entity) player) ? null : original.call(map, player, push);
    }

    @WrapOperation(method = "interactWithBlocks", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/block/Block;popResource(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/item/ItemStack;)V"))
    private void crystal$noDrops(Level level, BlockPos pos, ItemStack stack, Operation<Void> original) {
        if (!DelveExplosions.noDrops()) {
            original.call(level, pos, stack);
        }
    }
}
