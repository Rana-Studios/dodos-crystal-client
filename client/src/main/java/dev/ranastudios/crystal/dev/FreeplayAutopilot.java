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
                    double moved = server(p -> FreeplayDrill.dummy().position().distanceTo(home()));
                    check(String.format("a sword hit knocks it back (%.2f blocks)", moved), moved > 0.3);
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
                    double off = Double.parseDouble(v[0]);
                    check(String.format("it stays where the knockback left it (%.2f blocks from its spot)", off), off > 0.3);
                    // Knocked far away, it stays there: only Restart puts it back
                    server(p -> {
                        Dummy d = FreeplayDrill.dummy();
                        d.snapTo(home().x + 20.0, home().y, home().z, d.getYRot(), d.getXRot());
                        return null;
                    });
                    next(now);
                }
            }
            case 8 -> {
                if (t > 2.0) {
                    double off = server(p -> FreeplayDrill.dummy().position().distanceTo(home()));
                    check(String.format("knocked 20 blocks away, it stays there (%.2f blocks from its spot)", off), Math.abs(off - 20.0) < 0.5);
                    // Holes inside the repaired patch and outside it
                    server(p -> {
                        p.level().setBlockAndUpdate(DrillManager.ORIGIN.offset(2, 0, 2), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
                        p.level().setBlockAndUpdate(DrillManager.ORIGIN.offset(2, -1, 2), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
                        p.level().setBlockAndUpdate(DrillManager.ORIGIN.offset(30, 0, 0), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
                        return null;
                    });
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
                    String ground = server(p -> p.level().getBlockState(DrillManager.ORIGIN.offset(2, 0, 2)).getBlock() + " "
                        + p.level().getBlockState(DrillManager.ORIGIN.offset(2, -1, 2)).getBlock() + " "
                        + p.level().getBlockState(DrillManager.ORIGIN.offset(30, 0, 0)).getBlock());
                    String[] g = ground.split(" ");
                    check("a restart repairs the ground near the dummy (" + g[0] + ", " + g[1] + ")", g[0].contains("mycelium") && g[1].contains("dirt"));
                    check("and never touches the ground further out (" + g[2] + ")", g[2].contains("air"));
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
                    float h = server(p -> {
                        p.hurtServer(p.level(), p.damageSources().generic(), 5.0f);
                        return p.getHealth();
                    });
                    check(String.format("Take damage off: the player takes none (%.1f)", h), h >= 20.0f);
                    JsonObject settings = new JsonObject();
                    settings.addProperty("take_damage", true);
                    PracticeWorlds.saveSettings(settings);
                    server(p -> {
                        DrillManager.get().restart(settings);
                        return null;
                    });
                    next(now);
                }
            }
            case 13 -> {
                if (t > 1.0) {
                    float h = server(p -> {
                        p.hurtServer(p.level(), p.damageSources().generic(), 5.0f);
                        return p.getHealth();
                    });
                    check(String.format("Take damage on: the player is hurt (%.1f)", h), h < 20.0f);
                    String pop = server(p -> {
                        Dummy before = FreeplayDrill.dummy();
                        p.setItemSlot(EquipmentSlot.OFFHAND, new net.minecraft.world.item.ItemStack(Items.TOTEM_OF_UNDYING));
                        p.hurtServer(p.level(), p.damageSources().generic(), 1000.0f);
                        return (FreeplayDrill.dummy() == before) + " " + p.getOffhandItem().isEmpty() + " " + p.isAlive();
                    });
                    String[] q = pop.split(" ");
                    check("Take damage on: a lethal hit with a totem pops it and the drill keeps running (same dummy "
                        + q[0] + ", totem used " + q[1] + ", alive " + q[2] + ")", "true".equals(q[0]) && "true".equals(q[1]) && "true".equals(q[2]));
                    next(now);
                }
            }
            case 14 -> {
                if (t > 0.6) {
                    String r = server(p -> {
                        // No totems anywhere, then a lethal hit
                        p.getInventory().clearContent();
                        p.hurtServer(p.level(), p.damageSources().generic(), 1000.0f);
                        return p.isAlive() + " " + p.getHealth();
                    });
                    String[] v = r.split(" ");
                    check("dying restarts the drill instead: no death (alive " + v[0] + ", health " + v[1] + ")",
                        "true".equals(v[0]) && Float.parseFloat(v[1]) >= 20.0f);
                    next(now);
                }
            }
            case 15 -> {
                if (t > 1.0) {
                    String r = server(p -> {
                        long dummies = p.level().players().stream().filter(x -> x.getUUID().equals(Dummy.ID)).count();
                        boolean kit = !p.getInventory().isEmpty();
                        return dummies + " " + kit + " " + (mc.screen == null);
                    });
                    String[] v = r.split(" ");
                    check("after the restart: one fresh dummy (" + v[0] + "), the kit back (" + v[1] + "), no death screen (" + v[2] + ")",
                        "1".equals(v[0]) && "true".equals(v[1]) && "true".equals(v[2]));
                    shot("freeplay_ground");
                    startBlast();
                    next(now);
                }
            }
            case 16 -> {
                if (t > 0.5) {
                    checkBlast("vanilla");
                    next(now);
                    mc.disconnectFromWorld(ClientLevel.DEFAULT_QUIT_MESSAGE);
                }
            }
            // ---- Delve
            case 17 -> {
                if (mc.screen instanceof PracticeScreen && mc.level == null) {
                    next(now);
                    PracticeWorlds.play(world("Autopilot Freeplay delve", WorldMeta.DELVE), TitleScreen::new);
                }
            }
            case 18 -> {
                if (mc.player != null && mc.screen == null && PracticeSession.hud().phase() == PracticeSession.Phase.RUNNING && t > 0.1) {
                    next(now);
                }
            }
            case 19 -> {
                if (t > 1.5) {
                    checkSpawn(mc, "delve");
                    checkHit("delve");
                    next(now);
                }
            }
            case 20 -> {
                if (t > 0.4) {
                    checkPop("delve");
                    next(now);
                }
            }
            case 21 -> {
                if (t > 0.5) {
                    float h = server(p -> FreeplayDrill.dummy().getHealth());
                    // Set to 6 a tick after the pop, then food heals it like any player (about 1 every 10 ticks)
                    check(String.format("delve: a pop leaves it at 6 health, like live, then food heals it (%.1f half a second later)", h), h >= 6.0f && h < 7.6f);
                    shot("freeplay_delve");
                    // Delve has no hit protection, so several blows can land in one tick
                    String r = server(p -> {
                        Dummy d = FreeplayDrill.dummy();
                        int before = d.pops();
                        // A Delve blast that strikes three times in one tick (like a charged anchor), at 1 health
                        d.setHealth(1.0f);
                        dev.ranastudios.crystal.rules.DelveCombat.blast(p.level(), d.position(), p, 13.0, 0.5, 6.0, 3);
                        return d.isAlive() + " " + (d.pops() - before);
                    });
                    String[] v = r.split(" ");
                    check("infinite totems: delve: three lethal blows in the same tick pop three totems and never kill it (alive "
                        + v[0] + ", pops " + v[1] + ")", "true".equals(v[0]) && "3".equals(v[1]));
                    startBlast();
                    next(now);
                }
            }
            case 22 -> {
                if (t > 0.5) {
                    checkBlast("delve");
                    next(now);
                }
            }
            case 23 -> {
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
        checkGround(ruleset);
        int id = clientDummyId(mc);
        Entity e = id < 0 ? null : mc.level.getEntity(id);
        check(ruleset + ": the client sees the dummy", e instanceof AbstractClientPlayer);
        if (e instanceof AbstractClientPlayer c) {
            String skin = c.getSkin().body().texturePath().toString();
            check(ruleset + ": it wears CC's skin (" + skin + ")", skin.equals("crystal:textures/entity/dummy.png"));
        }
        if (e != null) {
            check(ruleset + ": no name tag over it", !nameShown(mc, e));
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
            var blast = reg.getOrThrow(Enchantments.BLAST_PROTECTION);
            var protection = reg.getOrThrow(Enchantments.PROTECTION);
            int blasts = 0;
            for (EquipmentSlot s : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
                if (d.getItemBySlot(s).getEnchantments().getLevel(blast) > 0) {
                    blasts++;
                }
            }
            String single = blasts + "/" + d.getItemBySlot(EquipmentSlot.LEGS).getEnchantments().getLevel(blast)
                + "/" + d.getItemBySlot(EquipmentSlot.FEET).getEnchantments().getLevel(protection);
            singleBlast = single;
            return d.getItemBySlot(EquipmentSlot.HEAD).is(Items.NETHERITE_HELMET) + " " + d.getItemBySlot(EquipmentSlot.CHEST).is(Items.NETHERITE_CHESTPLATE)
                + " " + d.getItemBySlot(EquipmentSlot.LEGS).is(Items.NETHERITE_LEGGINGS) + " " + d.getItemBySlot(EquipmentSlot.FEET).is(Items.NETHERITE_BOOTS)
                + " " + d.getMainHandItem().is(Items.NETHERITE_SWORD) + " " + d.getOffhandItem().is(Items.TOTEM_OF_UNDYING) + " " + prot
                + String.format(" %.2f", d.position().distanceTo(home()));
        });
        String[] v = kit.split(" ");
        check(ruleset + ": Tier Test armour, sword and an off-hand totem (" + kit + ")",
            v.length == 8 && "true".equals(v[0]) && "true".equals(v[1]) && "true".equals(v[2]) && "true".equals(v[3]) && "true".equals(v[4]) && "true".equals(v[5]));
        check(ruleset + ": its helmet has Protection IV like the kit (" + (v.length == 8 ? v[6] : "?") + ")", v.length == 8 && "4".equals(v[6]));
        check(ruleset + ": single blast: one piece with Blast Protection, the leggings at IV, the boots Protection IV ("
            + singleBlast + ")", "1/4/4".equals(singleBlast));
        check(ruleset + ": it stands on its spot, three blocks in front (" + (v.length == 8 ? v[7] : "?") + ")",
            v.length == 8 && Double.parseDouble(v[7]) < 0.06);
    }

    /** Asks the dummy's renderer whether it would draw the name tag. */
    private static boolean nameShown(Minecraft mc, Entity e) {
        try {
            var renderer = mc.getEntityRenderDispatcher().getRenderer(e);
            for (Class<?> c = renderer.getClass(); c != null; c = c.getSuperclass()) {
                for (var m : c.getDeclaredMethods()) {
                    if (m.getName().equals("shouldShowName") && m.getParameterCount() == 2) {
                        m.setAccessible(true);
                        return (Boolean) m.invoke(renderer, e, 9.0);
                    }
                }
            }
        } catch (ReflectiveOperationException ex) {
            LOGGER.warn("name tag check", ex);
        }
        return true;
    }

    private static void checkGround(String ruleset) {
        String g = server(p -> {
            var level = p.level();
            return level.getBlockState(DrillManager.ORIGIN.offset(0, 0, 2)).getBlock() + " "
                + level.getBlockState(DrillManager.ORIGIN.offset(60, 0, -45)).getBlock() + " "
                + level.getBiome(DrillManager.ORIGIN.above()).unwrapKey().map(k -> k.identifier().getPath()).orElse("?");
        });
        String[] v = g.split(" ");
        check(ruleset + ": it stands on mycelium (" + v[0] + ")", v[0].contains("mycelium"));
        check(ruleset + ": the ground goes on far past the patch (" + v[1] + " 60 blocks out)", v[1].contains("mycelium"));
        check(ruleset + ": mushroom fields (" + v[2] + ")", v[2].equals("mushroom_fields"));
    }

    private static Vec3 blastFrom = Vec3.ZERO;
    private static volatile String singleBlast = "?";

    /** A crystal a block and a half to the dummy's side, broken by the player. */
    private static void startBlast() {
        blastFrom = server(p -> {
            Dummy d = FreeplayDrill.dummy();
            var crystal = new net.minecraft.world.entity.boss.enderdragon.EndCrystal(p.level(), d.getX() - 1.5, d.getY(), d.getZ());
            crystal.setShowBottom(false);
            p.level().addFreshEntity(crystal);
            Vec3 from = d.position();
            p.attack(crystal);
            return from;
        });
    }

    private static void checkBlast(String ruleset) {
        double moved = server(p -> FreeplayDrill.dummy().position().distanceTo(blastFrom));
        check(String.format("%s: a crystal blast pushes it (%.2f blocks)", ruleset, moved), moved > 0.3);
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
