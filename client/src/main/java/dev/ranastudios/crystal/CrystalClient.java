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
        if (Boolean.getBoolean("crystal.mixinAudit")) {
            // -PmixinAudit (dev only): loads every mixin target now so all failures are logged, then quits
            org.spongepowered.asm.mixin.MixinEnvironment.getCurrentEnvironment().audit();
            org.slf4j.LoggerFactory.getLogger("crystal").info("Crystal mixin audit done");
            Runtime.getRuntime().halt(0);
        }
        CrystalMode.load();
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(mc -> dev.ranastudios.crystal.config.CrystalConfig.tick());
        dev.ranastudios.crystal.render.grade.Grade.init();
        dev.ranastudios.crystal.render.TotemPop.init();
        dev.ranastudios.crystal.render.model.PearlRenderer.init();
        dev.ranastudios.crystal.combat.Combat.init();
        dev.ranastudios.crystal.mp.Servers.init();
        dev.ranastudios.crystal.render.preview.PreviewRenderer.init();
        dev.ranastudios.crystal.ui.DarkGui.init();
        dev.ranastudios.crystal.ui.MenuGrey.init();
        dev.ranastudios.crystal.ui.TitleArrange.init();
        PanoramaPass.init();
        BridgeClient.init();
        PracticeWorlds.init();
        dev.ranastudios.crystal.practice.custom.CustomWorlds.init();
        dev.ranastudios.crystal.kits.KitLoader.init();
        DrillManager.init();
        DelveAnchors.init();
        DelveWorld.init();
        DelveAnchorRenderer.init();
        dev.ranastudios.crystal.render.model.CrystalShatter.init();
        dev.ranastudios.crystal.render.CrosshairRenderer.init();
        DrillHud.init();
        Autopilot.initIfRequested();
    }
}
