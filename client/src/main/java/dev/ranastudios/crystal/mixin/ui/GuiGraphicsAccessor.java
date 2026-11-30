package dev.ranastudios.crystal.mixin.ui;

//? if >=26.1 {
/*import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.render.state.GuiRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/^* 26.1 made the GUI's render state private; the Crystal Options preview adds its 3D scene to it. ^/
@Mixin(GuiGraphics.class)
public interface GuiGraphicsAccessor {
    @Accessor("guiRenderState")
    GuiRenderState crystal$guiRenderState();
}
*///?}
