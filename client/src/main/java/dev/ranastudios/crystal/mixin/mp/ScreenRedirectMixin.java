package dev.ranastudios.crystal.mixin.mp;

import dev.ranastudios.crystal.mode.CrystalMode;
import dev.ranastudios.crystal.mp.Reconnect;
import dev.ranastudios.crystal.ui.ServersScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Crystal mode: vanilla's server list becomes CC's wherever Minecraft opens
 * it (title screen, back from a server, the Disconnected screen's button),
 * and a lost connection shows the reconnect countdown instead of
 * "Disconnected". Crystal mode off: untouched.
 */
//? if >=26.1 {
/*@Mixin(net.minecraft.client.gui.Gui.class)
*///?} else {
@Mixin(Minecraft.class)
//?}
abstract class ScreenRedirectMixin {

    @ModifyVariable(method = "setScreen", at = @At("HEAD"), argsOnly = true)
    private @Nullable Screen crystal$redirect(@Nullable Screen screen) {
        if (!CrystalMode.on() || screen == null) {
            return screen;
        }
        if (screen instanceof JoinMultiplayerScreen join) {
            return new ServersScreen(((JoinMultiplayerScreenAccessor) join).crystal$lastScreen());
        }
        if (screen instanceof DisconnectedScreen d) {
            Screen countdown = Reconnect.replace(d.getTitle(), ((DisconnectedScreenAccessor) d).crystal$details().reason());
            return countdown != null ? countdown : screen;
        }
        return screen;
    }
}
