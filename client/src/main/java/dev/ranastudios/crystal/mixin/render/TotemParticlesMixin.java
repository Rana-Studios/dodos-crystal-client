package dev.ranastudios.crystal.mixin.render;

import dev.ranastudios.crystal.render.RenderTweaks;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Render tab: totem pop particles (neutral / reduced / off). */
@Mixin(ParticleEngine.class)
abstract class TotemParticlesMixin {

    @ModifyVariable(method = "createTrackingEmitter(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/core/particles/ParticleOptions;I)V",
        at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private int crystal$totemTicks(int ticks, Entity entity, ParticleOptions particle) {
        return particle.getType() == ParticleTypes.TOTEM_OF_UNDYING ? RenderTweaks.totemParticleTicks(ticks) : ticks;
    }

    @Inject(method = "createTrackingEmitter(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/core/particles/ParticleOptions;I)V",
        at = @At("HEAD"), cancellable = true)
    private void crystal$totemOff(Entity entity, ParticleOptions particle, int ticks, CallbackInfo ci) {
        if (particle.getType() == ParticleTypes.TOTEM_OF_UNDYING && RenderTweaks.totemParticleTicks(30) == 0) {
            ci.cancel();
        }
    }
}
