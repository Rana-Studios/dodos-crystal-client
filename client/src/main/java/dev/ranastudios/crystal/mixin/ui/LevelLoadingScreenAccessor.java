package dev.ranastudios.crystal.mixin.ui;

import net.minecraft.client.gui.screens.LevelLoadingScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Why the world is loading: portal travel keeps its portal picture in crystal mode too (D-73). */
@Mixin(LevelLoadingScreen.class)
public interface LevelLoadingScreenAccessor {
    @Accessor("reason")
    LevelLoadingScreen.Reason crystal$reason();
}
