package dev.ranastudios.crystal.mixin;

import dev.ranastudios.crystal.dev.Autopilot;
import dev.ranastudios.crystal.dev.DelveAutopilot;
import dev.ranastudios.crystal.dev.ObiAutopilot;
import dev.ranastudios.crystal.dev.PracticeAutopilot;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
abstract class GameRendererMixin {

    //? if >=26.1 {
    /*@Inject(method = "render()V", at = @At("HEAD"))
    private void crystal$frameStart(CallbackInfo ci) {
    *///?} else {
    @Inject(method = "render", at = @At("HEAD"))
    private void crystal$frameStart(DeltaTracker deltaTracker, boolean renderLevel, CallbackInfo ci) {
    //?}
        dev.ranastudios.crystal.dev.FrameGpuTimer.begin();
        // Crystal mode hides Essential's menu UI on every screen, checked each frame so none of it flashes (D-73)
        dev.ranastudios.crystal.ui.EssentialTitle.update(dev.ranastudios.crystal.mode.CrystalMode.progress() > 0f);
    }

    // TAIL: the frame is drawn, so screenshots capture it; frame-to-frame timing is the same
    //? if >=26.1 {
    /*@Inject(method = "render()V", at = @At("TAIL"))
    private void crystal$frame(CallbackInfo ci) {
    *///?} else {
    @Inject(method = "render", at = @At("TAIL"))
    private void crystal$frame(DeltaTracker deltaTracker, boolean renderLevel, CallbackInfo ci) {
    //?}
        dev.ranastudios.crystal.dev.FrameGpuTimer.end();
        dev.ranastudios.crystal.dev.VisualAutopilot.onFrame();
        dev.ranastudios.crystal.dev.MpAutopilot.onFrame();
        Autopilot.onFrame();
        PracticeAutopilot.onFrame();
        DelveAutopilot.onFrame();
        ObiAutopilot.onFrame();
        dev.ranastudios.crystal.dev.FreeplayAutopilot.onFrame();
        dev.ranastudios.crystal.dev.AnchorAutopilot.onFrame();
        dev.ranastudios.crystal.dev.Stage3Autopilot.onFrame();
        dev.ranastudios.crystal.dev.AiAutopilot.onFrame();
        dev.ranastudios.crystal.dev.CustomAutopilot.onFrame();
        dev.ranastudios.crystal.dev.KitAutopilot.onFrame();
        dev.ranastudios.crystal.dev.SetupAutopilot.onFrame();
        dev.ranastudios.crystal.dev.ModsAutopilot.onFrame();
    }

    //? if >=26.1 {
    /*// The hand and screen effects keep their colour: 26.1 draws each in a render pass of its own, after the world. Every
    // draw binds RenderSystem's fog again (bindDefaultUniforms), so the keep fog goes there, as on 1.21.x
    @com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = {"renderItemInHand", "render3dHud"}, at = @At(value = "INVOKE",
        target = "Lcom/mojang/blaze3d/systems/RenderSystem;bindDefaultUniforms(Lcom/mojang/renderpearl/api/commands/RenderPass;)V"))
    private void crystal$keepHand(com.mojang.renderpearl.api.commands.RenderPass pass,
                                  com.llamalad7.mixinextras.injector.wrapoperation.Operation<Void> original) {
        if (dev.ranastudios.crystal.render.grade.Grade.active() && dev.ranastudios.crystal.render.grade.Grade.keepFog() != null) {
            com.mojang.blaze3d.systems.RenderSystem.setShaderFog(dev.ranastudios.crystal.render.grade.Grade.keepFog());
        }
        original.call(pass);
    }
    *///?} else {
    // The hand and screen effects keep their colour: after the world's leftovers are flushed, draw with the keep fog
    @Inject(method = "renderItemInHand", at = @At(value = "INVOKE", shift = At.Shift.AFTER, ordinal = 0,
        target = "Lnet/minecraft/client/renderer/MultiBufferSource$BufferSource;endBatch()V"))
    private void crystal$keepHand(float partialTick, boolean sleeping, org.joml.Matrix4f view, CallbackInfo ci) {
        if (dev.ranastudios.crystal.render.grade.Grade.active() && dev.ranastudios.crystal.render.grade.Grade.keepFog() != null) {
            com.mojang.blaze3d.systems.RenderSystem.setShaderFog(dev.ranastudios.crystal.render.grade.Grade.keepFog());
        }
    }
    //?}
}
