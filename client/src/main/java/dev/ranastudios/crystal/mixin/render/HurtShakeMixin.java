package dev.ranastudios.crystal.mixin.render;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.ranastudios.crystal.render.RenderTweaks;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Render tab: hurt camera shake (neutral / reduced / off), on top of vanilla's own Damage Tilt option. */
@Mixin(GameRenderer.class)
abstract class HurtShakeMixin {

    //? if >=26.1 {
    /*// 26.1 reads the Damage Tilt option from the frame's options render state
    @ModifyExpressionValue(method = "bobHurt", at = @At(value = "FIELD",
        target = "Lnet/minecraft/client/renderer/state/OptionsRenderState;damageTiltStrength:D"))
    private double crystal$shake(double tilt) {
        return tilt * RenderTweaks.hurtShake();
    }
    *///?} else {
    @ModifyExpressionValue(method = "bobHurt", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/OptionInstance;get()Ljava/lang/Object;"))
    private Object crystal$shake(Object tilt) {
        return tilt instanceof Double d ? d * RenderTweaks.hurtShake() : tilt;
    }
    //?}
}
