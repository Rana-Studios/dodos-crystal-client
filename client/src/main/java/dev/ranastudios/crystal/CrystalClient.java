package dev.ranastudios.crystal;

import dev.ranastudios.crystal.bridge.BridgeClient;
import dev.ranastudios.crystal.dev.Autopilot;
import dev.ranastudios.crystal.drills.DrillManager;
import dev.ranastudios.crystal.mode.CrystalMode;
import dev.ranastudios.crystal.practice.PracticeWorlds;
import dev.ranastudios.crystal.render.PanoramaPass;
import net.fabricmc.api.ClientModInitializer;

public final class CrystalClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        CrystalMode.load();
        PanoramaPass.init();
        BridgeClient.init();
        PracticeWorlds.init();
        DrillManager.init();
        Autopilot.initIfRequested();
    }
}
