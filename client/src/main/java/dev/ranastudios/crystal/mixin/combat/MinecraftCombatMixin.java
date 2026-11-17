package dev.ranastudios.crystal.mixin.combat;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.ranastudios.crystal.combat.Combat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Totem optimizer (swap hands) and fast crystal (no right-click delay with crystals). */
@Mixin(Minecraft.class)
abstract class MinecraftCombatMixin {
    @Shadow private int rightClickDelay;
    @Shadow public @Nullable LocalPlayer player;

    @WrapOperation(method = "handleKeybinds", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/multiplayer/ClientPacketListener;send(Lnet/minecraft/network/protocol/Packet;)V"))
    private void crystal$swap(ClientPacketListener connection, Packet<?> packet, Operation<Void> original) {
        original.call(connection, packet);
        if (player != null && packet instanceof ServerboundPlayerActionPacket p
            && p.getAction() == ServerboundPlayerActionPacket.Action.SWAP_ITEM_WITH_OFFHAND) {
            Combat.swappedHands(player);
        }
    }

    @Inject(method = "startUseItem", at = @At("TAIL"))
    private void crystal$fastCrystal(CallbackInfo ci) {
        if (player != null && Combat.noCrystalDelay(player)) {
            rightClickDelay = 0;
        }
    }
}
