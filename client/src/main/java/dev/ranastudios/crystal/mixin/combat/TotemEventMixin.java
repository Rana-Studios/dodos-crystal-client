package dev.ranastudios.crystal.mixin.combat;

import dev.ranastudios.crystal.combat.Combat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Totem optimizer: your popped totem leaves your hand the moment the pop arrives. */
@Mixin(ClientPacketListener.class)
abstract class TotemEventMixin {

    @Inject(method = "handleEntityEvent", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
        //? if >=26.1 {
        /*target = "Lnet/minecraft/client/player/LocalPlayer;displayItemActivation(Lnet/minecraft/world/item/ItemStack;)V"))
        *///?} else {
        target = "Lnet/minecraft/client/renderer/GameRenderer;displayItemActivation(Lnet/minecraft/world/item/ItemStack;)V"))
        //?}
    private void crystal$popped(ClientboundEntityEventPacket packet, CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            Combat.totemPopped(mc.player);
        }
    }
}
