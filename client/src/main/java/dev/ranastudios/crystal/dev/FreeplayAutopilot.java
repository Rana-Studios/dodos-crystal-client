package dev.ranastudios.crystal.dev;

import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import dev.ranastudios.crystal.drills.DrillManager;
import dev.ranastudios.crystal.drills.Dummy;
import dev.ranastudios.crystal.drills.FreeplayDrill;
import dev.ranastudios.crystal.mode.CrystalMode;
import dev.ranastudios.crystal.practice.PracticeSession;
import dev.ranastudios.crystal.practice.PracticeWorlds;
import dev.ranastudios.crystal.practice.WorldMeta;
import dev.ranastudios.crystal.practice.WorldStore;
import dev.ranastudios.crystal.practice.WorldZip;
import dev.ranastudios.crystal.ui.PracticeScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Relative;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/**
 * Dev-only (-Dcrystal.freeplayTest=true): Freeplay and its dummy (M7 stage 1)
 * in a vanilla and a Delve world. The dummy appears in CC's skin and out of the
 * player list, wears the Tier Test kit, looks at the player, takes damage, pops
 * and re-totems, goes back to its spot, dies and comes back; the HUD shows it.
 * "Crystal freeplay check" lines in the log.
 */
public final class FreeplayAutopilot {
    private static final Logger LOGGER = LogUtils.getLogger();

    private static boolean enabled = Boolean.getBoolean("crystal.freeplayTest");
    private static int step;
    private static long stepStart;
    private static boolean sawCountdown;
    private static final List<String> results = new ArrayList<>();

    private FreeplayAutopilot() {}

    private static void check(String what, boolean ok) {
        String line = "Crystal freeplay check: " + (ok ? "PASS " : "FAIL ") + what;
        results.add(line);
        LOGGER.info(line);
    }

    private static void next(long now) {
        step++;
        stepStart = now;
    }

    private static void shot(String name) {
        Minecraft mc = Minecraft.getInstance();
        Screenshot.grab(mc.gameDirectory, "crystal_" + name + ".png", mc.getMainRenderTarget(), 1, msg -> {});
    }

    private static WorldStore.Entry world(String name, String ruleset) {
        WorldStore store = PracticeWorlds.store();
        for (WorldStore.Entry e : store.list()) {
            if (e.meta().name.equals(name)) {
                WorldZip.deleteTree(e.dir());
            }
        }
        WorldMeta m = new WorldMeta();
        m.name = name;
        m.ruleset = ruleset;
        m.preset = "freeplay";
        return store.create(m, System.currentTimeMillis());
    }

    /** Runs on the integrated server and waits for the answer. */
    private static <T> T server(Function<ServerPlayer, T> f) {
        MinecraftServer s = Minecraft.getInstance().getSingleplayerServer();
        return s.submit(() -> f.apply(s.getPlayerList().getPlayers().getFirst())).join();
    }

    private static String hud(String label) {
        for (var f : PracticeSession.hud().fields()) {
            if (f.label().equals(label)) {
                return f.value();
            }
        }
        return "?";
    }

    private static Vec3 home() {
        return new Vec3(0.5, 1.0, 2.5).add(Vec3.atLowerCornerOf(DrillManager.ORIGIN));
    }

    public static void onFrame() {
        if (!enabled) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        long now = System.nanoTime();
        double t = (now - stepStart) / 1e9;
        if (PracticeSession.active() && PracticeSession.hud().phase() == PracticeSession.Phase.COUNTDOWN) {
            sawCountdown = true;
        }
        switch (step) {
            case 0 -> {
                if (mc.screen instanceof TitleScreen && mc.getOverlay() == null) {
                    if (!CrystalMode.on()) {
                        CrystalMode.toggle();
                    }
                    next(now);
                    PracticeWorlds.play(world("Autopilot Freeplay vanilla", WorldMeta.VANILLA), TitleScreen::new);
                }
            }
            case 1 -> {
                if (mc.player != null && mc.screen == null && PracticeSession.hud().phase() == PracticeSession.Phase.RUNNING && t > 0.1) {
                    next(now);
                }
            }
            case 2 -> {
                if (t > 1.5) {
                    checkSpawn(mc, "vanilla");
                    shot("freeplay_dummy");
                    next(now);
                }
            }
            case 3 -> {
                // Head: the player steps three blocks to the side
                server(p -> {
                    Vec3 h = home();
                    p.teleportTo(p.level(), h.x + 3.0, h.y, h.z - 3.0, Set.<Relative>of(), 0.0f, 0.0f, true);
                    return null;
                });
                next(now);
            }
            case 4 -> {
                if (t > 1.0) {
                    String head = server(p -> {
                        Dummy d = FreeplayDrill.dummy();
                        Vec3 to = p.getEyePosition().subtract(d.getEyePosition());
                        float want = (float) Math.toDegrees(Math.atan2(-to.x, to.z));
                        return String.format("%.1f %.1f %.1f", want, d.getYHeadRot(), d.getYRot());
                    });
                    String[] v = head.split(" ");
                    float want = Float.parseFloat(v[0]), headYaw = Float.parseFloat(v[1]), body = Float.parseFloat(v[2]);
                    check("the head follows the player (wants " + v[0] + ", head " + v[1] + ")", Math.abs(Mth.wrapDegrees(want - headYaw)) < 3.0f);
                    check("the body stays within 75 degrees of where it faced (" + v[2] + ")", Math.abs(Mth.wrapDegrees(body - 180.0f)) <= 75.5f);
                    Entity client = mc.level.getEntity(clientDummyId(mc));
                    check("the client sees the head turn too (" + (client == null ? "no dummy" : String.format("%.1f", client.getYHeadRot())) + ")",
                        client != null && Math.abs(Mth.wrapDegrees(client.getYHeadRot() - headYaw)) < 6.0f);
                    shot("freeplay_head");
                    server(p -> {
                        Vec3 h = home();
                        p.teleportTo(p.level(), h.x, h.y, h.z - 3.0, Set.<Relative>of(), 0.0f, 0.0f, true);
                        return null;
                    });
                    next(now);
                }
            }
            case 5 -> {
                if (t > 0.5) {
                    checkHit("vanilla");
                    next(now);
                }
            }
            case 6 -> {
                if (t > 0.4) {
                    checkPop("vanilla");
                    next(now);
                }
            }
            case 7 -> {
                if (t > 0.3) {
                    String back = server(p -> {
                        Dummy d = FreeplayDrill.dummy();
                        return String.format("%.2f %b %s", d.position().distanceTo(home()), d.getOffhandItem().is(Items.TOTEM_OF_UNDYING), hud("crystal.hud.pops"));
                    });
                    String[] v = back.split(" ");
                    check("re-totemed after the pop (off-hand totem " + v[1] + ")", "true".equals(v[1]));
                    check("the HUD counts the pop (" + v[2] + ")", "1".equals(v[2]));
                    // Knockback: shove it, it lands and is back on its spot
                    server(p -> {
                        FreeplayDrill.dummy().setDeltaMovement(0.9, 0.45, 0.6);
                        FreeplayDrill.dummy().hurtMarked = true;
                        return null;
                    });
                    next(now);
                }
            }
            case 8 -> {
                if (t > 2.0) {
                    double off = server(p -> FreeplayDrill.dummy().position().distanceTo(home()));
                    check(String.format("knocked away, it's back on its spot once it lands (%.2f blocks off)", off), off < 0.06);
                    // One totem only: pop it, then kill it
                    JsonObject settings = new JsonObject();
                    settings.addProperty("infinite_totems", false);
                    settings.addProperty("totems", 1);
                    PracticeWorlds.saveSettings(settings);
                    server(p -> {
                        DrillManager.get().restart(settings);
                        return null;
                    });
                    next(now);
                }
            }
            case 9 -> {
                if (t > 1.0) {
                    String r = server(p -> {
                        long dummies = p.level().players().stream().filter(x -> x.getUUID().equals(Dummy.ID)).count();
                        Dummy d = FreeplayDrill.dummy();
                        d.hurtServer(p.level(), d.damageSources().playerAttack(p), 1000.0f);
                        return dummies + " " + d.pops();
                    });
                    String[] v = r.split(" ");
                    check("a restart leaves exactly one dummy (" + v[0] + ")", "1".equals(v[0]));
                    check("one totem: the first lethal hit pops it (" + v[1] + ")", "1".equals(v[1]));
                    next(now);
                }
            }
            case 10 -> {
                if (t > 0.5) {
                    String r = server(p -> {
                        Dummy d = FreeplayDrill.dummy();
                        boolean noTotem = !d.getOffhandItem().is(Items.TOTEM_OF_UNDYING);
                        d.hurtServer(p.level(), d.damageSources().playerAttack(p), 1000.0f);
                        return noTotem + " " + d.isDeadOrDying();
                    });
                    String[] v = r.split(" ");
                    check("out of totems, the off-hand stays empty (" + v[0] + ")", "true".equals(v[0]));
                    check("the next lethal hit kills it (" + v[1] + ")", "true".equals(v[1]));
                    shot("freeplay_death");
                    next(now);
                }
            }
            case 11 -> {
                if (t > 1.0) {
                    String r = server(p -> {
                        Dummy d = FreeplayDrill.dummy();
                        return String.valueOf(d != null && d.isDeadOrDying());
                    });
                    check("still down a second after dying (" + r + ")", "true".equals(r));
                    check("the HUD shows the kill time (" + hud("crystal.hud.kill_time") + ")", hud("crystal.hud.kill_time").endsWith(" s"));
                    next(now);
                }
            }
            case 12 -> {
                if (t > 1.5) {
                    String r = server(p -> {
                        Dummy d = FreeplayDrill.dummy();
                        long dummies = p.level().players().stream().filter(x -> x.getUUID().equals(Dummy.ID)).count();
                        return d.isAlive() + " " + d.getOffhandItem().is(Items.TOTEM_OF_UNDYING) + " " + dummies
                            + String.format(" %.2f", d.position().distanceTo(home()));
                    });
                    String[] v = r.split(" ");
                    check("back two seconds after dying, alive (" + v[0] + "), with its totem (" + v[1] + ")", "true".equals(v[0]) && "true".equals(v[1]));
                    check("still one dummy (" + v[2] + ") on its spot (" + v[3] + ")", "1".equals(v[2]) && Double.parseDouble(v[3]) < 0.06);
                    check("Freeplay never counted down", !sawCountdown);
                    next(now);
                    mc.disconnectFromWorld(ClientLevel.DEFAULT_QUIT_MESSAGE);
                }
            }
            // ---- Delve
            case 13 -> {
                if (mc.screen instanceof PracticeScreen && mc.level == null) {
                    next(now);
                    PracticeWorlds.play(world("Autopilot Freeplay delve", WorldMeta.DELVE), TitleScreen::new);
                }
            }
            case 14 -> {
                if (mc.player != null && mc.screen == null && PracticeSession.hud().phase() == PracticeSession.Phase.RUNNING && t > 0.1) {
                    next(now);
                }
            }
            case 15 -> {
                if (t > 1.5) {
                    checkSpawn(mc, "delve");
                    checkHit("delve");
                    next(now);
                }
            }
            case 16 -> {
                if (t > 0.4) {
                    checkPop("delve");
                    next(now);
                }
            }
            case 17 -> {
                if (t > 0.5) {
                    float h = server(p -> FreeplayDrill.dummy().getHealth());
                    // Set to 6 a tick after the pop, then food heals it like any player (about 1 every 10 ticks)
                    check(String.format("delve: a pop leaves it at 6 health, like live, then food heals it (%.1f half a second later)", h), h >= 6.0f && h < 7.6f);
                    shot("freeplay_delve");
                    next(now);
                }
            }
            case 18 -> {
                results.forEach(LOGGER::info);
                LOGGER.info("Crystal freeplay check: {} of {} passed", results.stream().filter(r -> r.contains("PASS")).count(), results.size());
                enabled = false;
                mc.stop();
            }
            default -> {}
        }
    }

    private static java.util.UUID clientDummyIdValue() {
        return Dummy.ID;
    }

    /** The client entity id of the dummy, or -1. */
    private static int clientDummyId(Minecraft mc) {
        for (Entity e : mc.level.entitiesForRendering()) {
            if (e.getUUID().equals(clientDummyIdValue())) {
                return e.getId();
            }
        }
        return -1;
    }

    private static void checkSpawn(Minecraft mc, String ruleset) {
        int id = clientDummyId(mc);
        Entity e = id < 0 ? null : mc.level.getEntity(id);
        check(ruleset + ": the client sees the dummy", e instanceof AbstractClientPlayer);
        if (e instanceof AbstractClientPlayer c) {
            String skin = c.getSkin().body().texturePath().toString();
            check(ruleset + ": it wears CC's skin (" + skin + ")", skin.equals("crystal:textures/entity/dummy.png"));
        }
        boolean listed = mc.getConnection().getListedOnlinePlayers().stream().anyMatch(i -> i.getProfile().id().equals(Dummy.ID));
        check(ruleset + ": it isn't in the player list", !listed);
        String kit = server(p -> {
            Dummy d = FreeplayDrill.dummy();
            if (d == null) {
                return "none";
            }
            var reg = p.level().registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
            int prot = d.getItemBySlot(EquipmentSlot.HEAD).getEnchantments().getLevel(reg.getOrThrow(Enchantments.PROTECTION));
            return d.getItemBySlot(EquipmentSlot.HEAD).is(Items.NETHERITE_HELMET) + " " + d.getItemBySlot(EquipmentSlot.CHEST).is(Items.NETHERITE_CHESTPLATE)
                + " " + d.getItemBySlot(EquipmentSlot.LEGS).is(Items.NETHERITE_LEGGINGS) + " " + d.getItemBySlot(EquipmentSlot.FEET).is(Items.NETHERITE_BOOTS)
                + " " + d.getMainHandItem().is(Items.NETHERITE_SWORD) + " " + d.getOffhandItem().is(Items.TOTEM_OF_UNDYING) + " " + prot
                + String.format(" %.2f", d.position().distanceTo(home()));
        });
        String[] v = kit.split(" ");
        check(ruleset + ": Tier Test armour, sword and an off-hand totem (" + kit + ")",
            v.length == 8 && "true".equals(v[0]) && "true".equals(v[1]) && "true".equals(v[2]) && "true".equals(v[3]) && "true".equals(v[4]) && "true".equals(v[5]));
        check(ruleset + ": its helmet has Protection IV like the kit (" + (v.length == 8 ? v[6] : "?") + ")", v.length == 8 && "4".equals(v[6]));
        check(ruleset + ": it stands on its spot, three blocks in front (" + (v.length == 8 ? v[7] : "?") + ")",
            v.length == 8 && Double.parseDouble(v[7]) < 0.06);
    }

    private static void checkHit(String ruleset) {
        String r = server(p -> {
            Dummy d = FreeplayDrill.dummy();
            float before = d.getHealth();
            p.getInventory().setSelectedSlot(0);
            // The player has been standing for over a second: the swing is fully charged
            p.attack(d);
            return String.format("%.2f %.2f", before, d.getHealth());
        });
        String[] v = r.split(" ");
        check(ruleset + ": a sword hit hurts it (" + v[0] + " -> " + v[1] + ")", Float.parseFloat(v[1]) < Float.parseFloat(v[0]));

    }

    private static void checkPop(String ruleset) {
        // Read a beat after the hit: the HUD updates 10 times a second
        String dps = hud("crystal.hud.dps");
        check(ruleset + ": the HUD shows damage per second (" + dps + ")", !dps.equals("-") && !dps.equals("?"));
        String r = server(p -> {
            Dummy d = FreeplayDrill.dummy();
            int before = d.pops();
            // Plain damage: in Delve a melee hit's amount is the sword's, whatever the test asks for
            d.hurtServer(p.level(), d.damageSources().generic(), 1000.0f);
            return before + " " + d.pops() + " " + d.isAlive();
        });
        String[] v = r.split(" ");
        check(ruleset + ": a lethal hit pops a totem (pops " + v[0] + " -> " + v[1] + ", alive " + v[2] + ")",
            Integer.parseInt(v[1]) == Integer.parseInt(v[0]) + 1 && "true".equals(v[2]));
    }
}
