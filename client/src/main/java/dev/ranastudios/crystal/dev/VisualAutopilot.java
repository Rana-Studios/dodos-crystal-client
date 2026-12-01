package dev.ranastudios.crystal.dev;

import dev.ranastudios.crystal.compat.Mc;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import dev.ranastudios.crystal.config.CrystalConfig;
import dev.ranastudios.crystal.config.Opt;
import dev.ranastudios.crystal.config.Settings;
import dev.ranastudios.crystal.drills.DrillManager;
import dev.ranastudios.crystal.mode.CrystalMode;
import dev.ranastudios.crystal.practice.PracticeSession;
import dev.ranastudios.crystal.practice.PracticeWorlds;
import dev.ranastudios.crystal.practice.WorldMeta;
import dev.ranastudios.crystal.practice.WorldStore;
import dev.ranastudios.crystal.practice.WorldZip;
import dev.ranastudios.crystal.render.model.CrystalModel;
import dev.ranastudios.crystal.ui.CrystalOptionsScreen;
import dev.ranastudios.crystal.ui.ResultsScreen;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ARGB;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Slime;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Dev-only (-Dcrystal.visualTest=true): checks M5 in the real game and
 * measures it. Desaturation is checked by reading real pixels (a red wall
 * keeps the set share of its colour, a slime goes grey, the player and GUI
 * items keep theirs, obsidian turns the accent colour); the optimizers are
 * checked with a 150 ms simulated ping, so "instant" can be told apart from
 * the server's answer; the simulated ping itself is timed; the frame's GPU
 * time is measured with desaturation off and on. Screenshots of every look.
 * "Crystal visual check" lines in the log; config.json is restored at the end.
 */
public final class VisualAutopilot {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static boolean enabled = Boolean.getBoolean("crystal.visualTest");
    private static int step;
    private static long stepStart;
    private static int shatteredBefore;
    private static boolean shatterShot;
    private static final List<String> results = new ArrayList<>();
    private static Path backup;

    /** Where the test stands and looks (+Z): away from the drill arena. */
    private static final BlockPos STAND = DrillManager.ORIGIN.offset(0, 0, 14);
    private static final int WALL_Z = 5;

    // Pixel capture: one screenshot at a time
    private static NativeImage captured;
    private static boolean capturing;
    private static double chromaA, chromaB;
    private static int sampleA;
    private static long t0;
    private static int crystalId = -1;
    private static int timing;
    private static double gpuOff;
    private static boolean sentAtZero;

    private VisualAutopilot() {}

    private static void check(String what, boolean ok) {
        String line = "Crystal visual check: " + (ok ? "PASS " : "FAIL ") + what;
        results.add(line);
        LOGGER.info(line);
    }

    private static void next(long now) {
        step++;
        stepStart = now;
    }

    private static void shot(String name) {
        Minecraft mc = Minecraft.getInstance();
        Screenshot.grab(mc.gameDirectory, "crystal_m5_" + name + ".png", mc.getMainRenderTarget(), 1, msg -> {});
    }

    private static void capture() {
        capturing = true;
        captured = null;
        Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget(), img -> {
            captured = img;
            capturing = false;
        });
    }

    /** Mean chroma (max - min channel, 0-255) in a square around (x, y) of the captured frame. */
    private static double chroma(int x, int y, int r) {
        double sum = 0;
        int n = 0;
        for (int dy = -r; dy <= r; dy++) {
            for (int dx = -r; dx <= r; dx++) {
                int c = captured.getPixel(x + dx, y + dy);
                int max = Math.max(ARGB.red(c), Math.max(ARGB.green(c), ARGB.blue(c)));
                int min = Math.min(ARGB.red(c), Math.min(ARGB.green(c), ARGB.blue(c)));
                sum += max - min;
                n++;
            }
        }
        return sum / n;
    }

    /** HSV saturation, 0 (grey) to 1 (pure colour). */
    private static double saturation(int c) {
        int max = Math.max(ARGB.red(c), Math.max(ARGB.green(c), ARGB.blue(c)));
        int min = Math.min(ARGB.red(c), Math.min(ARGB.green(c), ARGB.blue(c)));
        return max == 0 ? 0 : (max - min) / (double) max;
    }

    private static int pixel(int x, int y) {
        return captured.getPixel(x, y);
    }

    private static void onServer(Consumer<ServerPlayer> f) {
        MinecraftServer s = Minecraft.getInstance().getSingleplayerServer();
        s.submit(() -> f.accept(s.getPlayerList().getPlayers().getFirst())).join();
    }

    private static void wall(ServerLevel level, BlockState state) {
        for (int x = -9; x <= 9; x++) {
            for (int y = -3; y <= 8; y++) {
                level.setBlock(STAND.offset(x, y, WALL_Z), state, 2);
            }
        }
    }

    private static void clearScene(ServerLevel level) {
        for (int x = -9; x <= 9; x++) {
            for (int y = 0; y <= 8; y++) {
                for (int z = 1; z < WALL_Z; z++) {
                    level.setBlock(STAND.offset(x, y, z), Blocks.AIR.defaultBlockState(), 2);
                }
            }
        }
        for (Entity e : level.getEntities((Entity) null, new net.minecraft.world.phys.AABB(STAND).inflate(12), e -> !(e instanceof ServerPlayer))) {
            e.discard();
        }
    }

    private static <T> void set(Opt<T> opt, T value) {
        CrystalConfig.set(opt, value);
    }

    public static void onFrame() {
        if (!enabled) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        long now = System.nanoTime();
        double t = (now - stepStart) / 1e9;
        if (mc.screen instanceof ResultsScreen) {
            mc.setScreen(null);
        }
        if (capturing) {
            return;
        }
        int w = mc.getWindow().getWidth(), h = mc.getWindow().getHeight();
        switch (step) {
            // ---------------------------------------------------------------- title: Crystal Options
            case 0 -> {
                if (mc.screen instanceof TitleScreen && mc.getOverlay() == null) {
                    backupConfig();
                    if (!CrystalMode.on()) {
                        CrystalMode.toggle();
                    }
                    mc.setScreen(new OptionsScreen(mc.screen, mc.options));
                    next(now);
                }
            }
            case 1 -> {
                if (t > 0.8) {
                    boolean found = mc.screen.children().stream().anyMatch(c -> c instanceof AbstractWidget aw
                        && aw.getMessage().getString().equals("Crystal Options"));
                    check("vanilla Options has the purple Crystal Options button in crystal mode", found);
                    shot("vanilla_options");
                    CrystalOptionsScreen.showTab(Opt.Tab.GENERAL, "crystal");
                    mc.setScreen(new CrystalOptionsScreen(mc.screen));
                    next(now);
                }
            }
            case 2 -> optionsShot(t, now, "general", Opt.Tab.AESTHETIC, "crystal");
            case 3 -> optionsShot(t, now, "aesthetic", Opt.Tab.MODELS, "crystal");
            case 4 -> {
                if (t > 0.9) {
                    shot("options_models_crystal");
                    // The crystal's Extras page with every extra on (D-73)
                    // The ring belongs to the crystal model: Pebble with a ring is a Custom crystal
                    CrystalModel.preset("pebble").toCustom();
                    set(Settings.CRYSTAL_RING, true);
                    set(Settings.RING_COUNT, 2);
                    set(Settings.SPARKLES, true);
                    set(Settings.HALO, true);
                    set(Settings.BASE_GLOW, true);
                    set(Settings.ORBS, 2);
                    set(Settings.BEAM, true);
                    CrystalOptionsScreen.showTab(Opt.Tab.MODELS, "crystal", "extras");
                    mc.setScreen(new CrystalOptionsScreen(new TitleScreen()));
                    step = 950;
                    stepStart = now;
                }
            }
            case 950 -> {
                if (t > 1.2) {
                    shot("options_models_crystal_extras");
                    for (var o : java.util.List.of(Settings.CRYSTAL_RING, Settings.SPARKLES, Settings.HALO, Settings.BASE_GLOW, Settings.BEAM)) {
                        set(o, false);
                    }
                    set(Settings.CRYSTAL_MODEL, "pebble");
                    set(Settings.ORBS, 0);
                    set(Settings.RING_COUNT, 1);
                    // Through the screen, as a player's change: picking a core shape on a preset starts a Custom crystal
                    if (mc.screen instanceof CrystalOptionsScreen o) {
                        o.changeForTest(Settings.CORE_SHAPE, "octahedron");
                        o.changeForTest(Settings.CRYSTAL_OPACITY, 20);
                    }
                    CrystalOptionsScreen.showTab(Opt.Tab.MODELS, "crystal", "core");
                    mc.setScreen(new CrystalOptionsScreen(new TitleScreen()));
                    step = 951;
                    stepStart = now;
                }
            }
            case 951 -> {
                if (t > 1.2) {
                    shot("options_models_crystal_core");
                    check("a core or opacity change makes the crystal Custom (D-73)", "custom".equals(CrystalConfig.s(Settings.CRYSTAL_MODEL)));
                    set(Settings.CRYSTAL_MODEL, "pebble");
                    set(Settings.PIP_STYLE, "ring");
                    set(Settings.PIP_SIDES, true);
                    set(Settings.ANCHOR_TOP_GLOW, true);
                    set(Settings.ANCHOR_FACE, true);
                    CrystalOptionsScreen.showTab(Opt.Tab.MODELS, "anchor", "crystal");
                    mc.setScreen(new CrystalOptionsScreen(new TitleScreen()));
                    step = 952;
                    stepStart = now;
                }
            }
            case 952 -> {
                if (t > 1.2) {
                    shot("options_models_anchor_styles");
                    set(Settings.PIP_STYLE, "number");
                    step = 953;
                    stepStart = now;
                }
            }
            case 953 -> {
                if (t > 0.6) {
                    shot("options_models_anchor_number");
                    set(Settings.PIP_STYLE, "squares");
                    for (var o : java.util.List.of(Settings.PIP_SIDES, Settings.ANCHOR_TOP_GLOW, Settings.ANCHOR_FACE)) {
                        set(o, false);
                    }
                    CrystalOptionsScreen.showTab(Opt.Tab.MODELS, "anchor", "crystal");
                    mc.setScreen(new CrystalOptionsScreen(new TitleScreen()));
                    step = 5;
                    stepStart = now;
                }
            }
            case 5 -> optionsShot(t, now, "models_anchor", Opt.Tab.MODELS, "blocks");
            case 6 -> optionsShot(t, now, "models_blocks", Opt.Tab.MODELS, "pearl");
            case 7 -> optionsShot(t, now, "models_pearl", Opt.Tab.RENDER, "crystal");
            case 8 -> optionsShot(t, now, "render", Opt.Tab.COMBAT, "crystal");
            case 9 -> optionsShot(t, now, "combat", Opt.Tab.HUD, "crystal");
            case 10 -> {
                if (t > 0.8) {
                    shot("options_hud");
                    String code = CrystalConfig.exportCode();
                    set(Settings.SATURATION, 40);
                    boolean back = CrystalConfig.importCode(code) && CrystalConfig.i(Settings.SATURATION) == 25;
                    check("a settings code exported and imported gives the same settings back", back);
                    check("a bad code is refused and changes nothing", !CrystalConfig.importCode("CO1.nope") && CrystalConfig.i(Settings.SATURATION) == 25);
                    // The Aesthetic preview must react to every setting: measured on its pixels
                    CrystalOptionsScreen.showTab(Opt.Tab.AESTHETIC, "crystal");
                    mc.setScreen(new CrystalOptionsScreen(new TitleScreen()));
                    set(Settings.SATURATION, 100);
                    step = 100;
                    stepStart = now;
                }
            }
            case 100 -> { if (t > 0.8) { capture(); next(now); } }
            case 101 -> {
                chromaA = previewChroma(mc);
                shot("preview_sat100");
                set(Settings.SATURATION, 0);
                next(now);
            }
            case 102 -> { if (t > 0.5) { capture(); next(now); } }
            case 103 -> {
                chromaB = previewChroma(mc);
                shot("preview_sat0");
                check(String.format("the Aesthetic preview greys with the saturation setting (colour %.1f at 100%%, %.1f at 0%%)", chromaA, chromaB),
                    chromaB < chromaA * 0.6);
                set(Settings.SATURATION, 25);
                set(Settings.ACCENT_CRYSTAL, "cyan");
                set(Settings.RIM_LIGHT, "strong");
                set(Settings.REFILL_ITEMS, java.util.Set.of("totem", "pearl", "crystal"));
                set(Settings.DARK_GUIS, false);
                next(now);
            }
            case 104 -> { if (t > 0.8) { shot("preview_changed"); next(now); } }
            case 105 -> {
                set(Settings.ACCENT_CRYSTAL, "purple");
                set(Settings.RIM_LIGHT, "subtle");
                set(Settings.REFILL_ITEMS, java.util.Set.of("totem"));
                set(Settings.DARK_GUIS, true);
                set(Settings.CRYSTAL_MODEL, "vanilla");
                set(Settings.PEARL_MODEL, "vanilla");
                set(Settings.BLOCK_FACE, "grid");
                CrystalOptionsScreen.showTab(Opt.Tab.MODELS, "crystal");
                mc.setScreen(new CrystalOptionsScreen(new TitleScreen()));
                next(now);
            }
            case 106 -> { if (t > 0.8) { shot("models_vanilla_crystal"); CrystalOptionsScreen.showTab(Opt.Tab.MODELS, "pearl");
                mc.setScreen(new CrystalOptionsScreen(new TitleScreen())); next(now); } }
            case 107 -> { if (t > 0.8) { shot("models_vanilla_pearl"); CrystalOptionsScreen.showTab(Opt.Tab.MODELS, "blocks");
                mc.setScreen(new CrystalOptionsScreen(new TitleScreen())); next(now); } }
            case 108 -> {
                if (t > 0.8) {
                    shot("models_grid");
                    set(Settings.CRYSTAL_MODEL, "pebble");
                    set(Settings.PEARL_MODEL, "sphere");
                    set(Settings.BLOCK_FACE, "bevel");
                    CrystalOptionsScreen.showTab(Opt.Tab.MODELS, "crystal");
                    mc.setScreen(new CrystalOptionsScreen(new TitleScreen()));
                    next(now);
                }
            }
            case 109 -> {
                if (t > 0.6) {
                    // Click Orb with the mouse, as a player does
                    CrystalOptionsScreen screen = (CrystalOptionsScreen) mc.screen;
                    int[] c = screen.presetButtonCentre("orb");
                    // What the click lands on, so a failing check says why
                    LOGGER.info("Crystal visual: Orb click at {},{} lands on {}", c[0], c[1], screen.getChildAt(c[0], c[1])
                        .map(hit -> hit.getClass().getSimpleName() + (hit instanceof net.minecraft.client.gui.components.AbstractWidget a
                            ? " '" + a.getMessage().getString() + "' " + a.getX() + "," + a.getY() + " " + a.getWidth() + "x" + a.getHeight() : ""))
                        .orElse("nothing"));
                    screen.clickForTest(c[0], c[1]);
                    LOGGER.info("Crystal visual: after the Orb click the model is {}", CrystalConfig.s(Settings.CRYSTAL_MODEL));
                    if (!"orb".equals(CrystalConfig.s(Settings.CRYSTAL_MODEL))) {
                        // Which link breaks: the button's own action, or the setting itself
                        screen.pressPresetForTest("orb");
                        LOGGER.info("Crystal visual: after pressing the Orb button directly the model is {}", CrystalConfig.s(Settings.CRYSTAL_MODEL));
                        CrystalConfig.set(Settings.CRYSTAL_MODEL, "orb");
                        LOGGER.info("Crystal visual: after setting it directly the model is {}", CrystalConfig.s(Settings.CRYSTAL_MODEL));
                        set(Settings.CRYSTAL_MODEL, "pebble");
                    }
                    check("clicking Orb picks it, lights only Orb and leaves no focus border (" + screen.litPresets() + " lit, focus "
                        + (screen.getFocused() == null ? "none" : "kept") + ")",
                        "orb".equals(CrystalConfig.s(Settings.CRYSTAL_MODEL)) && screen.litPresets() == 1 && screen.getFocused() == null);
                    check("while Orb is picked the rows show Orb's values (roundness " + CrystalOptionsScreen.shownValue(Settings.CRYSTAL_RADIUS) + ", glow "
                        + CrystalOptionsScreen.shownValue(Settings.CRYSTAL_GLOW) + ")",
                        Integer.valueOf(100).equals(CrystalOptionsScreen.shownValue(Settings.CRYSTAL_RADIUS))
                            && Integer.valueOf(100).equals(CrystalOptionsScreen.shownValue(Settings.CRYSTAL_GLOW)));
                    // Then move one slider the way the screen does
                    screen.changeForTest(Settings.CRYSTAL_SIZE, 120);
                    next(now);
                }
            }
            case 110 -> {
                if (t > 0.5) {
                    CrystalOptionsScreen screen = (CrystalOptionsScreen) mc.screen;
                    check("a changed crystal is Custom and no preset button is lit (" + screen.litPresets() + " lit)",
                        "custom".equals(CrystalConfig.s(Settings.CRYSTAL_MODEL)) && screen.litPresets() == 0);
                    check("...and it starts from Orb: roundness stays " + CrystalOptionsScreen.shownValue(Settings.CRYSTAL_RADIUS) + ", size is 120",
                        Integer.valueOf(100).equals(CrystalOptionsScreen.shownValue(Settings.CRYSTAL_RADIUS)) && CrystalConfig.i(Settings.CRYSTAL_SIZE) == 120);
                    shot("models_custom");
                    screen.changeForTest(Settings.CRYSTAL_HEIGHT, 10);
                    check("Height moves the crystal 1 block up and keeps it Custom (" + CrystalModel.current().height() + ")",
                        CrystalModel.current().height() == 1f && screen.litPresets() == 0);
                    set(Settings.CRYSTAL_MODEL, "pebble");
                    CrystalOptionsScreen.showTab(Opt.Tab.COMBAT, "crystal");
                    mc.setScreen(new CrystalOptionsScreen(new TitleScreen()));
                    next(now);
                }
            }
            case 111 -> {
                if (t > 0.8) {
                    shot("combat_warning");
                    mc.setScreen(new TitleScreen());
                    step = 11;
                    stepStart = now;
                    PracticeWorlds.play(world(), TitleScreen::new);
                }
            }
            // ---------------------------------------------------------------- in a world: build the scene
            case 11 -> {
                if (mc.player != null && mc.level != null && PracticeSession.hud().phase() == PracticeSession.Phase.RUNNING) {
                    Mc.hideGui(mc, true);
                    mc.options.setCameraType(CameraType.FIRST_PERSON);
                    onServer(p -> {
                        ServerLevel level = p.level();
                        Mc.setDayTime(level, 6000);
                        p.setGameMode(GameType.CREATIVE);
                        for (int x = -9; x <= 9; x++) {
                            for (int z = -3; z <= WALL_Z; z++) {
                                level.setBlock(STAND.offset(x, -1, z), Blocks.STONE.defaultBlockState(), 2);
                            }
                        }
                        clearScene(level);
                        wall(level, Blocks.RED_WOOL.defaultBlockState());
                        p.connection.teleport(STAND.getX() + 0.5, STAND.getY(), STAND.getZ() + 0.5, 0f, 0f);
                    });
                    next(now);
                }
            }
            // Red wall: desaturation keeps the set share of colour
            case 12 -> {
                if (t > 2.5) {
                    hold(mc);
                    capture();
                    next(now);
                }
            }
            case 13 -> {
                chromaA = chroma(w / 2, h / 2 + 60, 6);
                shot("wall_desat");
                set(Settings.DESATURATION, false);
                next(now);
            }
            case 14 -> {
                if (t > 0.4) {
                    hold(mc);
                    capture();
                    next(now);
                }
            }
            case 15 -> {
                chromaB = chroma(w / 2, h / 2 + 60, 6);
                double ratio = chromaA / Math.max(1, chromaB);
                check(String.format("terrain keeps 25%% of its colour (red wall chroma %.0f vs %.0f off: %.2f, expected 0.25)", chromaA, chromaB, ratio),
                    Math.abs(ratio - 0.25) < 0.06);
                set(Settings.DESATURATION, true);
                onServer(p -> wall(p.level(), Blocks.OBSIDIAN.defaultBlockState()));
                set(Settings.BLOCK_FACE, "flat");
                next(now);
            }
            // Obsidian wall: accent purple, then vanilla
            case 16 -> { if (t > 1.0) { hold(mc); capture(); next(now); } }
            case 17 -> {
                int c = pixel(w / 2, h / 2 + 60);
                check(String.format("obsidian takes the purple accent (%d, %d, %d)", ARGB.red(c), ARGB.green(c), ARGB.blue(c)),
                    ARGB.blue(c) > ARGB.green(c) + 15 && ARGB.red(c) > ARGB.green(c));
                shot("obsidian_flat");
                set(Settings.ACCENT_CRYSTAL, "vanilla");
                next(now);
            }
            case 18 -> { if (t > 0.4) { hold(mc); capture(); next(now); } }
            case 19 -> {
                int c = pixel(w / 2, h / 2 + 60);
                check(String.format("accent Vanilla leaves obsidian dark (%d, %d, %d)", ARGB.red(c), ARGB.green(c), ARGB.blue(c)),
                    ARGB.red(c) + ARGB.green(c) + ARGB.blue(c) < 3 * 60);
                set(Settings.ACCENT_CRYSTAL, "purple");
                for (String style : List.of("bevel", "grid")) {
                    set(Settings.BLOCK_FACE, style);
                }
                onServer(p -> wall(p.level(), Blocks.WHITE_WOOL.defaultBlockState()));
                // A big slime in front of the white wall: a mob, so it greys
                onServer(p -> {
                    Slime slime = EntityType.SLIME.create(p.level(), EntitySpawnReason.COMMAND);
                    slime.setSize(6, true);
                    slime.setNoAi(true);
                    slime.snapTo(STAND.getX() + 0.5, STAND.getY() - 1, STAND.getZ() + 3.2, 180f, 0f);
                    p.level().addFreshEntity(slime);
                });
                next(now);
            }
            case 20 -> { if (t > 1.5) { hold(mc); capture(); next(now); } }
            case 21 -> {
                chromaA = chroma(w / 2, h / 2 + 40, 5);
                shot("slime_grey");
                set(Settings.DESATURATION, false);
                next(now);
            }
            case 22 -> { if (t > 0.4) { hold(mc); capture(); next(now); } }
            case 23 -> {
                chromaB = chroma(w / 2, h / 2 + 40, 5);
                check(String.format("mobs grey with the world (slime chroma %.0f vs %.0f off)", chromaA, chromaB), chromaA < chromaB * 0.4);
                set(Settings.DESATURATION, true);
                // A red leather chestplate: the kit's netherite is grey in any light, so it can't show colour kept
                onServer(p -> {
                    clearScene(p.level());
                    ItemStack chest = new ItemStack(Items.LEATHER_CHESTPLATE);
                    chest.set(net.minecraft.core.component.DataComponents.DYED_COLOR, new net.minecraft.world.item.component.DyedItemColor(0xC0281E));
                    p.setItemSlot(net.minecraft.world.entity.EquipmentSlot.CHEST, chest);
                });
                mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
                next(now);
            }
            // Third person: the player keeps colour. Sampled mid-torso: 26.1 frames the player closer than 1.21.x
            case 24 -> { if (t > 1.0) { hold(mc); capture(); next(now); } }
            case 25 -> {
                chromaA = chroma(w / 2, h / 2 + 35, 6);
                //? if >=26.1 {
                /*LOGGER.info("Crystal visual: player frame twin draws: {}", dev.ranastudios.crystal.render.grade.Keep.lastFrame());
                *///?}
                shot("player_third_person");
                set(Settings.DESATURATION, false);
                next(now);
            }
            case 26 -> { if (t > 0.4) { hold(mc); capture(); next(now); } }
            case 27 -> {
                chromaB = chroma(w / 2, h / 2 + 35, 6);
                check(String.format("players keep their colour (chroma %.0f vs %.0f off)", chromaA, chromaB), chromaA > chromaB * 0.8 && chromaB > 15);
                set(Settings.DESATURATION, true);
                mc.options.setCameraType(CameraType.FIRST_PERSON);
                Mc.hideGui(mc, false);
                onServer(p -> {
                    p.getInventory().setItem(0, new ItemStack(Items.RED_WOOL));
                    p.getInventory().setSelectedSlot(4);
                });
                next(now);
            }
            // GUI items keep colour
            case 28 -> { if (t > 1.0) { capture(); next(now); } }
            case 29 -> {
                double scale = mc.getWindow().getGuiScale();
                int gx = (int) ((mc.getWindow().getGuiScaledWidth() / 2.0 - 91 + 3 + 8) * scale);
                int gy = (int) ((mc.getWindow().getGuiScaledHeight() - 22 + 3 + 8) * scale);
                int px = pixel(gx - (int) (4 * scale), gy - (int) (4 * scale));
                double sat = saturation(px);
                check(String.format("items in the hotbar keep their colour (red wool %d, %d, %d: saturation %.2f; the world at 25%% would be under 0.3)",
                    ARGB.red(px), ARGB.green(px), ARGB.blue(px), sat), sat > 0.6);
                shot("hotbar");
                Mc.hideGui(mc, true);
                next(now);
            }
            // ---------------------------------------------------------------- models
            case 30 -> {
                onServer(p -> {
                    ServerLevel level = p.level();
                    wall(level, Blocks.STONE.defaultBlockState());
                    BlockPos base = STAND.offset(0, 0, 3);
                    level.setBlock(base, Blocks.OBSIDIAN.defaultBlockState(), 2);
                    EndCrystal crystal = new EndCrystal(level, base.getX() + 0.5, base.getY() + 1, base.getZ() + 0.5);
                    crystal.setShowBottom(false);
                    level.addFreshEntity(crystal);
                    for (int i = 0; i <= 4; i++) {
                        BlockPos a = STAND.offset(-4 + 2 * i, -1, 2);
                        level.setBlock(a, Blocks.RESPAWN_ANCHOR.defaultBlockState().setValue(RespawnAnchorBlock.CHARGE, i), 2);
                    }
                    level.setBlock(STAND.offset(-3, 0, 3), Blocks.GLOWSTONE.defaultBlockState(), 2);
                    level.setBlock(STAND.offset(3, 0, 3), Blocks.OBSIDIAN.defaultBlockState(), 2);
                    ItemEntity totem = new ItemEntity(level, STAND.getX() + 1.6, STAND.getY() + 0.2, STAND.getZ() + 2.4, new ItemStack(Items.TOTEM_OF_UNDYING));
                    totem.setNoGravity(true);
                    totem.setDeltaMovement(Vec3.ZERO);
                    level.addFreshEntity(totem);
                });
                set(Settings.BLOCK_FACE, "bevel");
                next(now);
            }
            case 31 -> modelShot(t, now, "pebble");
            case 32 -> modelShot(t, now, "orb");
            case 33 -> modelShot(t, now, "prism");
            case 34 -> modelShot(t, now, "shard");
            case 35 -> {
                modelShot(t, now, "halo");
                if (step == 36) {
                    // Every extra on, in the world (D-73)
                    set(Settings.CRYSTAL_MODEL, "pebble");
                    set(Settings.SPARKLES, true);
                    set(Settings.HALO, true);
                    set(Settings.BASE_GLOW, true);
                    set(Settings.ORBS, 3);
                    set(Settings.BEAM, true);
                    step = 960;
                }
            }
            case 960 -> {
                hold(mc, 22f);
                if (t > 1.2) {
                    shot("crystal_extras");
                    for (var o : java.util.List.of(Settings.SPARKLES, Settings.HALO, Settings.BASE_GLOW, Settings.BEAM)) {
                        set(o, false);
                    }
                    set(Settings.ORBS, 0);
                    step = 36;
                    stepStart = now;
                }
            }
            case 36 -> modelShot(t, now, "vanilla");
            case 37 -> {
                if (t > 0.6) {
                    hold(mc, 35f);
                    set(Settings.CRYSTAL_MODEL, "pebble");
                    set(Settings.BLOCK_FACE, "grid");
                    next(now);
                }
            }
            case 38 -> { if (t > 0.6) { hold(mc, 35f); shot("anchors_pips_grid"); set(Settings.ANCHOR_MODEL, "vanilla"); set(Settings.BLOCK_FACE, "vanilla"); next(now); } }
            case 39 -> { if (t > 0.6) { hold(mc, 35f); shot("anchors_vanilla"); set(Settings.SHATTER, true); set(Settings.ANCHOR_MODEL, "pips"); set(Settings.BLOCK_FACE, "bevel"); set(Settings.SIM_PING, 150); next(now); } }
            // ---------------------------------------------------------------- optimizers, with 150 ms of simulated ping (the most)
            case 40 -> {
                if (t > 1.0) {
                    EndCrystal c = mc.level.getEntitiesOfClass(EndCrystal.class, new net.minecraft.world.phys.AABB(STAND).inflate(8)).stream().findFirst().orElse(null);
                    if (c == null) {
                        check("a crystal to hit", false);
                        next(now);
                        return;
                    }
                    crystalId = c.getId();
                    shatteredBefore = dev.ranastudios.crystal.render.model.CrystalShatter.total();
                    shatterShot = false;
                    mc.gameMode.attack(mc.player, c);
                    check("crystal optimizer: a hit crystal is gone at once, with 150 ms ping", mc.level.getEntity(crystalId) == null);
                    t0 = now;
                    next(now);
                }
            }
            case 41 -> {
                if (t > 0.3 && !shatterShot) {
                    shatterShot = true;
                    shot("shatter");
                }
                if (t > 1.2) {
                    check("shatter: the crystal's explosion broke it into shards (D-73)",
                        dev.ranastudios.crystal.render.model.CrystalShatter.total() > shatteredBefore);
                    set(Settings.SHATTER, false);
                    boolean gone = Minecraft.getInstance().getSingleplayerServer().submit(() ->
                        Minecraft.getInstance().getSingleplayerServer().overworld().getEntity(crystalId) == null).join();
                    check("...and the server broke it too (not restored)", gone && mc.level.getEntity(crystalId) == null);
                    BlockPos anchor = STAND.offset(0, -1, 2);
                    onServer(p -> p.getInventory().setItem(4, ItemStack.EMPTY));
                    // The selected slot is the client's: it tells the server with its next action
                    mc.player.getInventory().setSelectedSlot(4);
                    next(now);
                }
            }
            case 42 -> {
                if (t > 1.0) {
                    BlockPos anchor = STAND.offset(0, -1, 2);
                    BlockState before = mc.level.getBlockState(anchor);
                    mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND,
                        new BlockHitResult(Vec3.atCenterOf(anchor).add(0, 0.5, 0), Direction.UP, anchor, false));
                    BlockState after = mc.level.getBlockState(anchor);
                    check("anchor optimizer: a blown anchor shows spent at once (" + before.getValue(RespawnAnchorBlock.CHARGE) + " -> "
                        + (after.hasProperty(RespawnAnchorBlock.CHARGE) ? after.getValue(RespawnAnchorBlock.CHARGE) : -1) + ")",
                        before.getValue(RespawnAnchorBlock.CHARGE) > 0 && after.is(Blocks.RESPAWN_ANCHOR) && after.getValue(RespawnAnchorBlock.CHARGE) == 0);
                    next(now);
                }
            }
            case 43 -> {
                if (t > 1.2) {
                    check("...and the server's explosion then removes it", mc.level.getBlockState(STAND.offset(0, -1, 2)).isAir());
                    onServer(p -> p.getInventory().setItem(4, new ItemStack(Items.ENDER_PEARL, 16)));
                    next(now);
                }
            }
            case 44 -> {
                if (t > 1.0) {
                    mc.player.setXRot(-20f);
                    mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
                    boolean predicted = false;
                    for (Entity e : mc.level.entitiesForRendering()) {
                        predicted |= e instanceof ThrownEnderpearl && e.getId() < 0;
                    }
                    check("pearl optimizer: a thrown pearl shows at once, with 150 ms ping", predicted);
                    next(now);
                }
            }
            case 45 -> {
                if (t > 2.0) {
                    boolean left = false;
                    for (Entity e : mc.level.entitiesForRendering()) {
                        left |= e instanceof ThrownEnderpearl && e.getId() < 0;
                    }
                    check("...and the predicted pearl is cleaned up once the server has its own", !left);
                    onServer(p -> {
                        p.getInventory().setItem(4, new ItemStack(Items.TOTEM_OF_UNDYING));
                        p.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
                    });
                    next(now);
                }
            }
            case 46 -> {
                if (t > 1.0) {
                    // The real key path: Minecraft handles the press on its next tick and sends the swap
                    net.minecraft.client.KeyMapping.click(com.mojang.blaze3d.platform.InputConstants.getKey(
                        new net.minecraft.client.input.KeyEvent(com.mojang.blaze3d.platform.InputConstants.KEY_F, 0, 0)));
                    next(now);
                }
            }
            case 47 -> {
                // The press is handled on the next tick; the server's answer is at least 150 ms away
                if (mc.player.getOffhandItem().is(Items.TOTEM_OF_UNDYING) || t > 0.6) {
                    check(String.format("totem optimizer: F puts the totem in the offhand at once (%.0f ms; the server's answer takes 150 ms or more)", t * 1000),
                        mc.player.getOffhandItem().is(Items.TOTEM_OF_UNDYING) && t < 0.14);
                    next(now);
                }
            }
            case 48 -> {
                if (t > 1.0) {
                    check("...and the server agrees", mc.player.getOffhandItem().is(Items.TOTEM_OF_UNDYING) && mc.player.getMainHandItem().isEmpty());
                    // Simulated ping: the server moves the player; time until the client sees it
                    t0 = System.nanoTime();
                    onServer(p -> p.connection.teleport(STAND.getX() + 3.5, STAND.getY(), STAND.getZ() + 0.5, 0f, 0f));
                    next(now);
                }
            }
            case 49 -> {
                if (Math.abs(mc.player.getX() - (STAND.getX() + 3.5)) < 0.05 || t > 3) {
                    double ms = (System.nanoTime() - t0) / 1e6;
                    check(String.format("simulated ping 150 ms: the server's move arrives after %.0f ms (half the ping, 75 ms, plus at most a tick)", ms), ms >= 70 && ms < 150);
                    set(Settings.SIM_PING, 0);
                    sentAtZero = false;
                    next(now);
                }
            }
            case 50 -> {
                // Packets already waiting still go first when the ping is lowered (D-38): let them out, then measure
                if (!sentAtZero && t > 0.5) {
                    sentAtZero = true;
                    t0 = System.nanoTime();
                    onServer(p -> p.connection.teleport(STAND.getX() - 2.5, STAND.getY(), STAND.getZ() + 0.5, 0f, 0f));
                } else if (sentAtZero && (Math.abs(mc.player.getX() - (STAND.getX() - 2.5)) < 0.05 || t > 3.5)) {
                    double ms = (System.nanoTime() - t0) / 1e6;
                    check(String.format("simulated ping 0: the move arrives after %.0f ms", ms), ms < 80);
                    next(now);
                }
            }
            // ---------------------------------------------------------------- explosion particles
            case 51 -> {
                if (t > 0.5) {
                    sampleA = particles(mc);
                    onServer(p -> p.level().explode(null, STAND.getX() + 0.5, STAND.getY() + 1, STAND.getZ() + 3.5, 3f, Level.ExplosionInteraction.NONE));
                    next(now);
                }
            }
            case 52 -> {
                if (t > 0.3) {
                    int made = particles(mc) - sampleA;
                    set(Settings.EXPLOSION_PARTICLES, "off");
                    sampleA = particles(mc);
                    onServer(p -> p.level().explode(null, STAND.getX() + 0.5, STAND.getY() + 1, STAND.getZ() + 3.5, 3f, Level.ExplosionInteraction.NONE));
                    chromaA = made;
                    next(now);
                }
            }
            case 53 -> {
                if (t > 0.3) {
                    int made = particles(mc) - sampleA;
                    check("explosion particles off: none made (" + made + ", vs " + (int) chromaA + " neutral)", made <= 0 && chromaA > 0);
                    set(Settings.EXPLOSION_PARTICLES, "neutral");
                    Mc.hideGui(mc, false);
                    // Refill highlight: the selected kit fills slot 0; empty it
                    onServer(p -> {
                        p.setGameMode(GameType.SURVIVAL);
                        p.getInventory().setItem(0, ItemStack.EMPTY);
                    });
                    mc.setScreen(new InventoryScreen(mc.player));
                    next(now);
                }
            }
            // ---------------------------------------------------------------- dark GUIs and refill highlight
            case 54 -> { if (t > 0.8) { capture(); next(now); } }
            case 55 -> {
                InventoryScreen inv = (InventoryScreen) mc.screen;
                double scale = mc.getWindow().getGuiScale();
                int left = (mc.getWindow().getGuiScaledWidth() - 176) / 2, top = (mc.getWindow().getGuiScaledHeight() - 166) / 2;
                int panel = pixel((int) ((left + 90) * scale), (int) ((top + 4) * scale));
                int luma = (ARGB.red(panel) + ARGB.green(panel) + ARGB.blue(panel)) / 3;
                check("dark GUIs: the inventory panel is dark (" + luma + ")", luma < 60);
                // Hotbar slot 8 holds a totem in the Tier Test kit: its corner, behind the item, is tinted red
                int bg = pixel((int) ((left + 8 + 8 * 18) * scale) + 1, (int) ((top + 142) * scale) + 1);
                int plain = pixel((int) ((left + 8 + 2 * 18) * scale) + 1, (int) ((top + 142) * scale) + 1);
                check(String.format("refill highlight: a totem's slot has a red background (%d, %d, %d; an unwatched slot %d, %d, %d)",
                    ARGB.red(bg), ARGB.green(bg), ARGB.blue(bg), ARGB.red(plain), ARGB.green(plain), ARGB.blue(plain)),
                    ARGB.red(bg) > ARGB.green(bg) + 25 && Math.abs(ARGB.red(plain) - ARGB.green(plain)) < 12);
                shot("inventory_dark");
                set(Settings.DARK_GUIS, false);
                sampleA = luma;
                next(now);
            }
            case 56 -> { if (t > 0.5) { capture(); next(now); } }
            case 57 -> {
                double scale = mc.getWindow().getGuiScale();
                int left = (mc.getWindow().getGuiScaledWidth() - 176) / 2, top = (mc.getWindow().getGuiScaledHeight() - 166) / 2;
                int panel = pixel((int) ((left + 90) * scale), (int) ((top + 4) * scale));
                int luma = (ARGB.red(panel) + ARGB.green(panel) + ARGB.blue(panel)) / 3;
                check("dark GUIs off: vanilla's light panel is back (" + luma + ")", luma > 150);
                set(Settings.DARK_GUIS, true);
                mc.setScreen(null);
                Mc.hideGui(mc, true);
                next(now);
            }
            // ---------------------------------------------------------------- GPU cost
            case 58 -> {
                if (t > 1.0) {
                    hold(mc, 10f);
                    set(Settings.DESATURATION, false);
                    FrameGpuTimer.enabled = true;
                    FrameGpuTimer.takeNanos();
                    timing = 0;
                    next(now);
                }
            }
            case 59 -> {
                hold(mc, 10f);
                FrameGpuTimer.poll();
                if (t > 1.0 && timing == 0) {
                    FrameGpuTimer.takeNanos();
                    timing = 1;
                } else if (t > 6.0) {
                    int n = Math.max(1, FrameGpuTimer.frames());
                    gpuOff = FrameGpuTimer.takeNanos() / 1e6 / n;
                    set(Settings.DESATURATION, true);
                    timing = 0;
                    next(now);
                }
            }
            case 60 -> {
                hold(mc, 10f);
                FrameGpuTimer.poll();
                if (t > 1.0 && timing == 0) {
                    FrameGpuTimer.takeNanos();
                    timing = 1;
                } else if (t > 6.0) {
                    int n = Math.max(1, FrameGpuTimer.frames());
                    double gpuOn = FrameGpuTimer.takeNanos() / 1e6 / n;
                    String line = String.format("whole-frame GPU time: desaturation off %.3f ms, on %.3f ms (difference %.3f ms)", gpuOff, gpuOn, gpuOn - gpuOff);
                    LOGGER.info("Crystal visual bench: " + line);
                    check(line + "; must stay under 0.25 ms", gpuOn - gpuOff < 0.25);
                    FrameGpuTimer.enabled = false;
                    shot("bench_view");
                    next(now);
                }
            }
            default -> finish(mc);
        }
    }

    /** Mean chroma over the Options preview, on the captured frame. */
    private static double previewChroma(Minecraft mc) {
        int[] r = ((CrystalOptionsScreen) mc.screen).previewRect();
        double scale = mc.getWindow().getGuiScale();
        double sum = 0;
        int n = 0;
        for (int y = r[1] + 2; y < r[1] + r[3] - 2; y += 2) {
            for (int x = r[0] + 2; x < r[0] + r[2] - 2; x += 2) {
                int c = pixel((int) (x * scale), (int) (y * scale));
                sum += Math.max(ARGB.red(c), Math.max(ARGB.green(c), ARGB.blue(c))) - Math.min(ARGB.red(c), Math.min(ARGB.green(c), ARGB.blue(c)));
                n++;
            }
        }
        return sum / Math.max(1, n);
    }

    /** Live particles. 1.21.x gives one number; 26.1 a count per particle kind ("kind: n, ..."), added up here. */
    private static int particles(Minecraft mc) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\d+").matcher(mc.particleEngine.countParticles());
        int total = 0;
        boolean any = false;
        while (m.find()) {
            total += Integer.parseInt(m.group());
            any = true;
        }
        return any ? total : -1;
    }

    private static void optionsShot(double t, long now, String name, Opt.Tab nextTab, String nextItem) {
        Minecraft mc = Minecraft.getInstance();
        if (t > 0.9) {
            shot("options_" + name);
            CrystalOptionsScreen.showTab(nextTab, nextItem);
            mc.setScreen(new CrystalOptionsScreen(new TitleScreen()));
            next(now);
        }
    }

    private static void modelShot(double t, long now, String preset) {
        Minecraft mc = Minecraft.getInstance();
        hold(mc, 22f);
        if (t > 0.3 && t < 0.4) {
            set(Settings.CRYSTAL_MODEL, preset);
        }
        if (t > 1.2) {
            shot("crystal_" + preset);
            next(now);
        }
    }

    private static void hold(Minecraft mc) {
        hold(mc, 0f);
    }

    private static void hold(Minecraft mc, float pitch) {
        if (mc.player != null) {
            mc.player.setYRot(0f);
            mc.player.setXRot(pitch);
            mc.player.yRotO = 0f;
            mc.player.xRotO = pitch;
        }
    }

    private static WorldStore.Entry world() {
        WorldStore store = PracticeWorlds.store();
        for (WorldStore.Entry e : store.list()) {
            if (e.meta().name.equals("Autopilot Visuals")) {
                WorldZip.deleteTree(e.dir());
            }
        }
        WorldMeta m = new WorldMeta();
        m.name = "Autopilot Visuals";
        m.ruleset = WorldMeta.VANILLA;
        // The stand-still test drill: it leaves the scene alone (Obi Cycle reacts to obsidian)
        m.preset = "stand_still";
        m.settings.addProperty("duration", 60);
        return store.create(m, System.currentTimeMillis());
    }

    private static void backupConfig() {
        Path cfg = CrystalMode.dir().resolve("config.json");
        try {
            backup = Files.exists(cfg) ? Files.createTempFile("crystal-config", ".json") : null;
            if (backup != null) {
                Files.copy(cfg, backup, StandardCopyOption.REPLACE_EXISTING);
            }
            // Start from CC's defaults
            for (Opt.Tab tab : Opt.Tab.values()) {
                CrystalConfig.resetTab(tab);
            }
        } catch (IOException e) {
            LOGGER.warn("Crystal: could not back up config.json", e);
        }
    }

    private static void finish(Minecraft mc) {
        enabled = false;
        long passed = results.stream().filter(l -> l.contains("PASS")).count();
        LOGGER.info("Crystal visual check: {} of {} passed", passed, results.size());
        results.forEach(LOGGER::info);
        CrystalConfig.save();
        Path cfg = CrystalMode.dir().resolve("config.json");
        try {
            if (backup != null) {
                Files.copy(backup, cfg, StandardCopyOption.REPLACE_EXISTING);
                Files.deleteIfExists(backup);
            } else {
                Files.deleteIfExists(cfg);
            }
        } catch (IOException e) {
            LOGGER.warn("Crystal: could not restore config.json", e);
        }
        mc.stop();
    }
}
