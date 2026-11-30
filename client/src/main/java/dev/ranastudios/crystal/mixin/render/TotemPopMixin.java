package dev.ranastudios.crystal.mixin.render;

//? if >=26.1 {
/*import dev.ranastudios.crystal.render.TotemPop;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/^* Models tab: totem pop style. On 1.21.x this hook is in ScreenEffectsMixin; 26.1 moved it to LocalPlayer. ^/
@Mixin(LocalPlayer.class)
abstract class TotemPopMixin {
    @Inject(method = "displayItemActivation", at = @At("HEAD"), cancellable = true)
    private void crystal$totemPop(ItemStack stack, CallbackInfo ci) {
        if (stack.is(Items.TOTEM_OF_UNDYING) && TotemPop.pop()) {
            ci.cancel();
        }
    }
}
*///?}
