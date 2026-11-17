package dev.ranastudios.crystal.mixin.mp;

import dev.ranastudios.crystal.mp.Reconnect;
import net.minecraft.client.multiplayer.ClientHandshakePacketListenerImpl;
import net.minecraft.network.protocol.login.ClientboundLoginDisconnectPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Refused at login (banned, whitelist, full): a kick, never reconnected (D-41). */
@Mixin(ClientHandshakePacketListenerImpl.class)
abstract class LoginKickMixin {

    @Inject(method = "handleDisconnect", at = @At("HEAD"))
    private void crystal$refused(ClientboundLoginDisconnectPacket packet, CallbackInfo ci) {
        Reconnect.kicked();
    }
}
