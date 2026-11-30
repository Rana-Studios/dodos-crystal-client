package dev.ranastudios.crystal.mixin.ui;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import dev.ranastudios.crystal.ui.DarkGui;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Dark GUIs: vanilla widget sprites and container textures go through CC's dark pipeline. */
@Mixin(GuiGraphics.class)
abstract class GuiGraphicsDarkMixin {

    @ModifyVariable(method = "blitSprite(Lcom/mojang/blaze3d/pipeline/RenderPipeline;Lnet/minecraft/resources/Identifier;IIIII)V",
        at = @At("HEAD"), argsOnly = true)
    private RenderPipeline crystal$sprite(RenderPipeline pipeline, RenderPipeline same, Identifier sprite) {
        return DarkGui.sprite(pipeline, sprite);
    }

    @ModifyVariable(method = "blitSprite(Lcom/mojang/blaze3d/pipeline/RenderPipeline;Lnet/minecraft/resources/Identifier;IIIIIIIII)V",
        at = @At("HEAD"), argsOnly = true)
    private RenderPipeline crystal$spritePart(RenderPipeline pipeline, RenderPipeline same, Identifier sprite) {
        return DarkGui.sprite(pipeline, sprite);
    }

    @ModifyVariable(method = "blit(Lcom/mojang/blaze3d/pipeline/RenderPipeline;Lnet/minecraft/resources/Identifier;IIFFIIIIIII)V",
        at = @At("HEAD"), argsOnly = true)
    private RenderPipeline crystal$texture(RenderPipeline pipeline, RenderPipeline same, Identifier texture) {
        return DarkGui.texture(pipeline, texture);
    }

    @ModifyVariable(method = "drawString(Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/Component;IIIZ)V",
        at = @At("HEAD"), argsOnly = true, ordinal = 2)
    private int crystal$title(int colour) {
        return DarkGui.textColour(colour);
    }
}
