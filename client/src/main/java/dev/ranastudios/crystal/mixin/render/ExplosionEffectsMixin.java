package dev.ranastudios.crystal.mixin.render;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.ranastudios.crystal.render.RenderTweaks;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.particles.ExplosionParticleInfo;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.util.random.WeightedList;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Render tab: explosion particles (neutral / reduced / off) and your own explosion's flash. */
@Mixin(ClientPacketListener.class)
abstract class ExplosionEffectsMixin {

    @WrapOperation(method = "handleExplosion", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/multiplayer/ClientLevel;addParticle(Lnet/minecraft/core/particles/ParticleOptions;DDDDDD)V"))
    private void crystal$puff(ClientLevel level, ParticleOptions particle, double x, double y, double z, double dx, double dy, double dz,
                              Operation<Void> original) {
        // A crystal's explosion shatters it instead, when Shatter is on (D-73); explosion particles off means none
        Vec3 at = new Vec3(x, y, z);
        boolean shatter = RenderTweaks.explosionParticles() > 0f && dev.ranastudios.crystal.render.model.CrystalShatter.explosion(at);
        if (!shatter && RenderTweaks.explosionPuff(at)) {
            original.call(level, particle, x, y, z, dx, dy, dz);
        }
    }

    @WrapOperation(method = "handleExplosion", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/multiplayer/ClientLevel;trackExplosionEffects(Lnet/minecraft/world/phys/Vec3;FILnet/minecraft/util/random/WeightedList;)V"))
    private void crystal$blockParticles(ClientLevel level, Vec3 centre, float radius, int count, WeightedList<ExplosionParticleInfo> list,
                                        Operation<Void> original) {
        float k = RenderTweaks.explosionParticles();
        if (k > 0f) {
            original.call(level, centre, radius, Math.round(count * k), list);
        }
    }
}
