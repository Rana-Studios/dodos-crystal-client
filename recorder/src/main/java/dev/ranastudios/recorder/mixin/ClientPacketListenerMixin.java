package dev.ranastudios.recorder.mixin;

import dev.ranastudios.recorder.FightRecorder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundAnimatePacket;
import net.minecraft.network.protocol.game.ClientboundDamageEventPacket;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.network.protocol.game.ClientboundExplodePacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * What the server tells the game about the fight: entity events (pops and others), explosions with
 * the push they gave, damage with its cause, swings and crits. TAIL: on the main thread, after the
 * game has handled the packet.
 */
@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerMixin {
    @Inject(method = "handleEntityEvent", at = @At("TAIL"))
    private void recorder$entityEvent(ClientboundEntityEventPacket packet, CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null) {
            FightRecorder.entityEvent(packet.getEntity(mc.level), packet.getEventId());
        }
    }

    @Inject(method = "handleExplosion", at = @At("TAIL"))
    private void recorder$explosion(ClientboundExplodePacket packet, CallbackInfo ci) {
        FightRecorder.explosion(packet.center(), packet.playerKnockback().orElse(null));
    }

    @Inject(method = "handleDamageEvent", at = @At("TAIL"))
    private void recorder$damage(ClientboundDamageEventPacket packet, CallbackInfo ci) {
        FightRecorder.damage(packet.entityId(), packet.sourceType().unwrapKey().map(k -> k.identifier().getPath()).orElse("?"),
            packet.sourceCauseId(), packet.sourceDirectId(), packet.sourcePosition().orElse(null));
    }

    @Inject(method = "handleAnimate", at = @At("TAIL"))
    private void recorder$animate(ClientboundAnimatePacket packet, CallbackInfo ci) {
        FightRecorder.animate(packet.getId(), packet.getAction());
    }
}
