package dev.ranastudios.crystal.mixin.mp;

import dev.ranastudios.crystal.mp.Reconnect;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.network.protocol.common.ClientboundDisconnectPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The server sent us away on purpose (play or configuration): never reconnected (D-41). */
@Mixin(ClientCommonPacketListenerImpl.class)
abstract class KickMixins {

    @Inject(method = "handleDisconnect", at = @At("HEAD"))
    private void crystal$kicked(ClientboundDisconnectPacket packet, CallbackInfo ci) {
        Reconnect.kicked();
    }
}
