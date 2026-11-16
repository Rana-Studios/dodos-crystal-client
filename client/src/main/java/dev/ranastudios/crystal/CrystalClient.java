package dev.ranastudios.crystal;

import dev.ranastudios.crystal.bridge.BridgeClient;
import dev.ranastudios.crystal.dev.Autopilot;
import dev.ranastudios.crystal.drills.DrillManager;
import dev.ranastudios.crystal.mode.CrystalMode;
import dev.ranastudios.crystal.practice.PracticeWorlds;
import dev.ranastudios.crystal.render.DelveAnchorRenderer;
import dev.ranastudios.crystal.render.PanoramaPass;
import dev.ranastudios.crystal.rules.DelveAnchors;
import dev.ranastudios.crystal.rules.DelveWorld;
import dev.ranastudios.crystal.ui.DrillHud;
import net.fabricmc.api.ClientModInitializer;

public final class CrystalClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        CrystalMode.load();
        PanoramaPass.init();
        BridgeClient.init();
        PracticeWorlds.init();
        dev.ranastudios.crystal.kits.KitLoader.init();
        DrillManager.init();
        DelveAnchors.init();
        DelveWorld.init();
        DelveAnchorRenderer.init();
        DrillHud.init();
        Autopilot.initIfRequested();
    }
}
