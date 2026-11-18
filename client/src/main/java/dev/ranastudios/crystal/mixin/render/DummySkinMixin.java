package dev.ranastudios.crystal.mixin.render;

import dev.ranastudios.crystal.drills.Dummy;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.core.ClientAsset;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.PlayerModelType;
import net.minecraft.world.entity.player.PlayerSkin;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The practice dummy wears CC's skin (D-49), whatever its player info says. */
@Mixin(AbstractClientPlayer.class)
abstract class DummySkinMixin {
    @Unique
    private static final PlayerSkin CRYSTAL_DUMMY = PlayerSkin.insecure(
        new ClientAsset.ResourceTexture(Identifier.fromNamespaceAndPath("crystal", "entity/dummy")), null, null, PlayerModelType.WIDE);

    @Inject(method = "getSkin", at = @At("HEAD"), cancellable = true)
    private void crystal$dummySkin(CallbackInfoReturnable<PlayerSkin> cir) {
        if (Dummy.ID.equals(((AbstractClientPlayer) (Object) this).getUUID())) {
            cir.setReturnValue(CRYSTAL_DUMMY);
        }
    }
}
