# Decisions

Resolved decisions with their reasoning. Check here before re-opening anything.

## D-01 — Install: one jar plus fast restart (Nov 16, 2026)

**Decision:** CC ships as a single jar in `mods/`. When the mod set has to change (first-launch downloads, Replaced by X, Mods screen toggles), CC restarts the game in `preLaunch`, before the window opens.

**Why:** Fabric decides which mods load before any mod code runs, so a mod in `mods/` can't add Sodium or drop its own copy in the same launch. An installer with its own launcher profile would avoid the restart, but Edo chose the simpler install. The restart happens before the window exists and only when something changed, so the cost is one JVM + Fabric start on those launches and zero otherwise.

**Accepted cost:** the first process stays alive as a wrapper while the game runs (launchers watch it), holding some memory. Launch arguments, including the session token, pass through a short-lived argfile readable only by the user.

**Measured (M0):** +3.8–3.9 s per restart, equal to one Fabric startup; CC's overhead ~130 ms. Killing the wrapper closes the game (tested: gone within 3 s; it polls every second). That is the floor for this approach: "faster" would need either the installer (no restart) or deferring mod changes to the next launch (no restart, but the first session runs without the bundled mods).

**Risk:** only tested in the Loom dev launcher so far. The vanilla launcher, Prism, Modrinth App and CurseForge must each be checked before M7 ships it.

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

**Decided:** the bottom row (Options, Quit, Accessibility) and copyright stay still in both modes; only the three main buttons slide, and the language button cross-fades with the crystal button. Buttons other mods add to the title screen belong to the vanilla set and slide out in crystal mode. Practice and Mods were greyed with "Not built yet"; Practice works since M1, Mods comes in M7.

**Why:** sliding Options out only to slide an identical Options back in reads as a glitch. Quit and Accessibility were missing from the v0.1 crystal menu; a menu without Quit is a dead end.

**Crystal button in both modes (Nov 16, Edo):** the crystal button replaces the language button for good, with crystal mode off too. Language settings stay in Options → Language.

**Why:** with crystal mode off the RShift hotkey was the only way in, and new players wouldn't find it. **Accepted cost:** the button is a visible trace of CC with crystal mode off, the one exception to "off = no trace".

**Splash text (Nov 16, Edo):** the yellow splash text stays in full colour on the grey crystal-mode panorama. Left as is.

## D-09 — Practice worlds save with sync chunk writes off (Nov 16, 2026)

**Decision:** practice worlds (`.crystal/worlds`) turn Minecraft's sync chunk writes off. Vanilla worlds keep the user's own setting. Built in M1 with the world manager.

**Why:** on Windows Minecraft defaults to flushing every chunk to disk one by one. On Edo's hard drive, saving the 23 MB test world took 36 s for the overworld alone. Practice worlds are small arenas that reset anyway.

**Accepted risk:** a power cut or OS crash right after a save can lose the last seconds of a practice world. A game crash can't (the data is already handed to Windows).

## D-10 — The Delve ruleset is what runs on the live server (Nov 16, 2026)

**Decision:** CC's Delve rules copy what players get on delvepvp today: the `crystal-combat` and `crystal-optimizer` plugins in `Edo1811/delve-pvp-mc`, their live config files in that repo's `server/plugins/`, and the plugins' built-in defaults for every setting a live file leaves out. DESIGN §Rulesets has the table.

**Why:** Edo chose the live config over the plugin's own default config. The two differ (anchor damage-multiplier 1.0 live vs 0.7 default; the live file still has a totem grace window that the plugin ignores). delve-pvp-mc deploys from its `server/` folder, so "live" is a file CC's tests can read.

**Known:** `totem-grace-ticks: 20` is ignored by the plugin since 1.2.1, and anchor `damage-multiplier` may not be read any more since the plugin deals anchor damage itself. M2 checks both in the code.

## D-11 — Drill arenas are built from code (Nov 16, 2026)

**Decision:** each drill builds its arena with code (block lists), reset in one tick by clearing the arena's box and placing every block again.

**Why:** no structure files to keep in sync, any size, instant reset; the arenas these drills need are simple (an obsidian floor, a dummy spot). Edo's choice over hand-built structure files.

## D-12 — Practice screens in the final CC style (Nov 16, 2026)

**Decision:** the Practice, Create/Edit, Drill and confirm screens are built in CC's final style now: panels `#141419`, cards `#1C1C24`, accent `#9B5CFF`, red `#E5484D` for destructive actions only, white text. The Esc menu stays vanilla-styled: it's a vanilla screen with three buttons swapped.

**Why:** building them vanilla-looking now would mean building them twice when the dark GUIs arrive in M5.

## D-13 — Delete moves practice worlds to the Recycle Bin (Nov 16, 2026)

**Decision:** Delete asks once, then moves the world folder to the Recycle Bin / Trash. Nothing in CC deletes a world for good.

**Why:** a deleted world can always be restored from the Recycle Bin. Minecraft runs headless (no java.awt.Desktop), so CC calls the OS shell; the path goes through an environment variable, never into the command text, so a world name can't inject a command.

## D-14 — Delve rules get their own milestone, right after M1 (Nov 16, 2026)

**Decision:** M2 is "Delve rules": the client's copy of the live Delve combat on the integrated server, plus a test that reads delve-pvp-mc's live config and fails if CC's numbers differ. The old M2–M6 become M3–M7.

**Why:** v0.1 gave every world a ruleset but no milestone ever built one. Doing it before the first real drill means every drill from M3 on is tested under both rulesets from the start. Edo's choice over doing it late in M7.
