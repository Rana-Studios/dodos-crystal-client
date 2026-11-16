# Decisions

Resolved decisions with their reasoning. Check here before re-opening anything.

## D-01 — Install: one jar plus fast restart (Nov 16, 2026)

**Decision:** CC ships as a single jar in `mods/`. When the mod set has to change (first-launch downloads, Replaced by X, Mods screen toggles), CC restarts the game in `preLaunch`, before the window opens.

**Why:** Fabric decides which mods load before any mod code runs, so a mod in `mods/` can't add Sodium or drop its own copy in the same launch. An installer with its own launcher profile would avoid the restart, but Edo chose the simpler install. The restart happens before the window exists and only when something changed, so the cost is one JVM + Fabric start on those launches and zero otherwise.

**Accepted cost:** the first process stays alive as a wrapper while the game runs (launchers watch it), holding some memory. Launch arguments, including the session token, pass through a short-lived argfile readable only by the user.

**Measured (M0):** +3.8–3.9 s per restart, equal to one Fabric startup; CC's overhead ~130 ms. Killing the wrapper closes the game (tested: gone within 3 s; it polls every second). That is the floor for this approach: "faster" would need either the installer (no restart) or deferring mod changes to the next launch (no restart, but the first session runs without the bundled mods).

**Risk:** only tested in the Loom dev launcher so far. The vanilla launcher, Prism, Modrinth App and CurseForge must each be checked before M6 ships it.

## D-02 — Kit loading on remote servers: the server's rules decide (Nov 16, 2026)

**Decision:** CrystalCore validates every `kit.load` against vanilla limits (enchant levels, enchant compatibility, stack sizes, potion types, item data allowlist) and against the kit rule sets the server allows. One failing item refuses the whole kit. Permission `crystal.kit.load`, one load per player per 3 s.

**Why:** v0.1 had the server give whatever items the client sent. Any modified client could then spawn Sharpness 255 swords on every CrystalCore server, and server owners would ban the plugin. Server-only fixed kits were the alternative; rules are more flexible and still safe. (Edo: "your call".)

## D-03 — Combat optimizers on everywhere (Nov 16, 2026)

**Decision:** anchor, totem, pearl and food optimizers default on, remote servers included. Fast crystal defaults off with a warning.

**Why:** Edo: only fast crystal is considered a cheat on servers.

## D-04 — Invite Friends is LAN only (Nov 16, 2026)

**Decision:** no tunnel or relay in v1. Custom worlds rebind from 127.0.0.1 to the LAN when inviting; the dialog warns about the one-time Windows firewall prompt.

**Why:** internet play needs a relay service, a large separate piece. LAN covers playing with friends in the same place.

## D-05 — Desaturation keeps only players and highlighted items in colour (Nov 16, 2026)

**Decision:** the mask buffer holds players, highlighted items and the hand. Terrain is desaturated once, in the patched Sodium shader (accent blocks get their accent colour there), and is never sent through the post shader.

**Why:** v0.1 put all entities in the mask (zombies and boats stayed full colour) and ran the post shader over terrain too, which would have greyed the purple obsidian and orange anchors a second time.

## D-06 — Kit contents and enchantments (Nov 16, 2026)

**Decision:** EXCrystal holds 4 pearl stacks in the inventory (from Edo's screenshot of the real kit). Enchantments and potions for all kits are in DESIGN §Kits.

**Why:** v0.1's EXCrystal needed 29 inventory slots out of 27. A script counted every kit: TT, HT3+, Meta Tier and SMP fit exactly; EXCrystal fits after the fix.

## D-07 — Spring damping 35 (Nov 16, 2026)

**Decision:** stiffness 300, damping 35.

**Why:** simulated: damping 30 is under-damped (ζ 0.87) and overshoots 0.4%, about one pixel, so not "no bounce". 35 is just past critical (ζ 1.01): no overshoot, settles in ~490 ms against the 450 ms target. Unit-tested in `SpringTest`.

## D-08 — Title screen layout (Nov 16, 2026)

**Decided:** the bottom row (Options, Quit, Accessibility) and copyright stay still in both modes; only the three main buttons slide, and the language button cross-fades with the crystal button. Buttons other mods add to the title screen belong to the vanilla set and slide out in crystal mode. Practice and Mods are greyed with "Not built yet" until M1/M6.

**Why:** sliding Options out only to slide an identical Options back in reads as a glitch. Quit and Accessibility were missing from the v0.1 crystal menu; a menu without Quit is a dead end.

**Crystal button in both modes (Nov 16, Edo):** the crystal button replaces the language button for good, with crystal mode off too. Language settings stay in Options → Language.

**Why:** with crystal mode off the RShift hotkey was the only way in, and new players wouldn't find it. **Accepted cost:** the button is a visible trace of CC with crystal mode off, the one exception to "off = no trace".

**Still open:** the yellow splash text stays in full colour on the grey crystal-mode panorama.

## D-09 — Practice worlds save with sync chunk writes off (Nov 16, 2026)

**Decision:** practice worlds (`.crystal/worlds`) turn Minecraft's sync chunk writes off. Vanilla worlds keep the user's own setting. Built in M1 with the world manager.

**Why:** on Windows Minecraft defaults to flushing every chunk to disk one by one. On Edo's hard drive, saving the 23 MB test world took 36 s for the overworld alone. Practice worlds are small arenas that reset anyway.

**Accepted risk:** a power cut or OS crash right after a save can lose the last seconds of a practice world. A game crash can't (the data is already handed to Windows).
