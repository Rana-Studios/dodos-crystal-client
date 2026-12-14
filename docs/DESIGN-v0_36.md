# Dodo's Crystal Client — Design Doc v0.36

Dec 14, 2026 · Edoardo Buccilli

v0.36 = v0.35 with Crosshair Placement in place of Refill (D-77) and a bigger, freer Safe Anchor (D-78). v0.35 = v0.34 with the first public release numbered 0.9.1 (1.0.0 kept for when every planned version is out), CCC in release builds, and the screen swipe and the title page push one tick slower (D-76). v0.34 = v0.33 with the AI Combat bot finding its way to the player (walking, jumping up, dropping down, bridging and towering with obsidian, a pearl as the last resort) and the Obi Cycle score topping out at 10 actions a second on a gentler curve (D-75). v0.33 = v0.32 with the crystal's core, shell opacity, ring and extras, and the anchor's charge styles (D-74). v0.32 = v0.31 with the menu polish of D-73: the crystal title pushed in like a new page with a bigger logo, CC's own loading screens, screens that swipe, the Esc menu's Mods button and Options gear, Essential hidden on every screen, and fixes to the results card, the Mods screen and Crystal Options. v0.31 = v0.30 with M10 stage 1's self tests run on both versions and what they found (D-72), and the AI Combat bot walking in with the sword once it's out of crystals and anchors (D-71). v0.30 = v0.29 with crystal mode's title screen cut to six buttons (D-70).
Every change is listed in the changelog at the end and reasoned in
`DECISIONS.md`.

## Overview

Dodo's Crystal Client (CC) is a Fabric client for crystal PvP that looks like plain vanilla until crystal mode is switched on. With crystal mode on it becomes a full practice platform: drill worlds that run as normal singleplayer worlds, native kits, an upgraded server list and a low-saturation look where everything crystal-related stands out.

- **Target:** Minecraft 1.21.11, Fabric, Java 21, Mojang mappings; 26.3 (Java 25) and 1.21.5 follow in M10 (D-68), one jar per version from one codebase, every feature on every version
- **Release version:** 0.9.1, the first public release (Modrinth and GitHub, one jar per Minecraft version, D-76). 1.0.0 comes when M10 is done: 26.3 played by Edo and 1.21.5 out. CC and CrystalCore share the version number (`gradle.properties`)
- **Licence:** MIT, "Copyright (c) 2026 Rana Studios" (`LICENSE`, also inside both jars); credited to Edo1811 in the mod's metadata, Mod Menu and CrystalCore's plugin.yml (D-67)
- **Two modes:** crystal mode off = no trace of CC; crystal mode on = the full CC experience
- **Main pieces:** Practice, Kits, drill HUD + results, Multiplayer, Crystal Options, visuals/models, bundled optimization mods
- **Server side:** drills run inside the client on the singleplayer server. Only Custom worlds run as a local Paper server with CrystalCore, which also handles kit loading on remote servers
- **Install:** one jar in `mods/`. Mod set changes use a fast restart before the window opens (see Bundled mods)

## Crystal mode toggle

Crystal mode is switched with the crystal button or the RShift hotkey (rebindable). The crystal button replaces the language button on the title screen in both modes; language settings stay reachable in Options → Language. Both only work on the title screen.

**Animation**

- Off to on: the whole screen is pushed up like a page, and the crystal page comes in from below (D-73): the vanilla page (its logo, every button, other mods' buttons, the version and copyright lines) leaves through the top, the crystal page (CC's logo and splash, Practice / Multiplayer / Mods, crystal button, Options, Quit, CC's version line) rises into its place. No fading and no depth: both pages are flat and move together, the panorama included, with a clean cut where they meet (the vanilla page's panorama in colour above it, the crystal page's blurred grey one below).
- Each page has its own Options, Quit and crystal button, so nothing stays still while the rest moves. Crystal mode shows only Practice, Multiplayer, Mods, the crystal button, Options and Quit (D-70).
- On to off: the exact reverse.
- Spring: stiffness 250, damping 32 (just past critical, 31.62): no bounce, 99% there in 440 ms, fully at rest in 642 ms; one tick slower than the 300 / 35 every other CC spring uses (D-76). Damping 30 at 300 overshot by 0.4%.
- Driven by frame delta time, not ticks; a frame hitch longer than 100 ms counts as 100 ms. Interruptible: the hotkey mid-animation reverses from the current position. Buttons ignore clicks while moving.
- Both pages render in the vanilla title screen with a y offset, so there is no screen switch and no flicker. Any button another mod adds to the title screen belongs to the vanilla set.
- The logo and the splash fade with the same spring (D-65): crystal mode shows **Dodo's Crystal Client** (Anton as pixel art: a 256 x 37 picture drawn 256 GUI wide, one picture pixel per Minecraft pixel like Minecraft's logo; CC's purple in three bands, light top, purple middle, darker bottom, a dark outline and a one-pixel shadow; D-66) in place of MINECRAFT / JAVA EDITION, and the version as the yellow splash ("v0.9.1", read from the mod). Since D-73 the logo fills the space between the window's top and the buttons (up to 90% of the window's width), in whole screen pixels per picture pixel so it stays sharp, and the splash is scaled with it and sits on the logo's bottom-right corner, tilted like vanilla's, without covering any letter. Minecraft's "hide splash texts" option hides it too. The picture is made by `python -I tools/make_title_art.py` (Anton pinned by commit and hash; only the picture ships).
- Panorama: CC's own panorama shader (vertex and fragment) moves it with its page and cuts it where the pages meet, and does the blur (16-tap disk on the cube map, ~4 px at 1080p) and the grayscale in one pass, both following the spring. With crystal mode fully off the vanilla panorama shader is used untouched.
- Toggling is instant with no resource reload, because all visual changes happen at render level.

**Off = no trace of CC.** CC only hides; turning it back on restores everything. Crystal mode never touches vanilla files. With crystal mode off, CC does not register the `crystal:bridge` channel, so servers can't see it either. The one exception is the crystal button on the title screen (D-08): without it, new players have no visible way in.

| Area | On | Off |
| --- | --- | --- |
| Title screen | CC's logo, the version as the splash, Practice / Multiplayer / Mods, crystal button, Options, Quit; nothing else (D-70) | vanilla, crystal button instead of the language button |
| Worlds | .crystal/worlds | vanilla saves/ |
| Server list | .crystal/servers.json | vanilla servers.dat |
| Esc menu | Kits / Drill / Open to LAN; Mods (CC's Mods screen) with an Options gear left of it; no Mod Menu button (D-73) | vanilla |
| Loading screens | CC's dark background, logo and purple bar (D-73) | vanilla |
| Essential | hidden on every screen (D-73) | shown |
| Options | + Crystal Options | vanilla |
| Aesthetic, dark GUIs | on | off |
| Crystal keybinds | active | removed from the Controls list |
| `crystal:bridge` channel | registered, hello sent to CrystalCore servers | not registered |

The toggle hotkey is not a vanilla keybind: it lives in CC's own config and is rebound in Crystal Options, so it never appears in Controls.

**Startup:** CC remembers the last state in `.crystal/mode.json`. New installs start with crystal mode off.

## Practice

Every practice world is a normal singleplayer world; the drills run inside the client on Minecraft's integrated server. Only Custom worlds run as a local Paper server, so they can take any Paper plugin.

### Architecture

1. **Dodo's Crystal Client (Fabric):** UI, world manager and the drills. Drill logic runs server-side on the integrated server: drill lifecycle (setup, countdown, running, results, reset), kits, arena reset, dummies, stats.
2. **Drills:** one class per preset inside the client, each with a settings schema that the Create world screen is generated from.

### Drill framework (M1)

- **Lifecycle** (DrillManager, integrated server thread): waiting → 3-2-1 countdown (60 ticks) → running → results. Restart (Esc → Drill) resets the arena and counts down again. During the countdown the player can't place, use, hit or break anything (refused on the client before anything is sent, and again on the server), and the arena is reset once more at "go" (D-33). A drill starts on the first server tick that has a player: Fabric's join event fires before the player is in the player list.
- **Only the drill ends a run:** a run's `tick` returns true when it is over, then reports a 0–100 score. Drills with no clear "good run" (Freeplay) have no score, no end and no countdown: they start at once and run until the player restarts or leaves (D-48).
- **Arenas are built from code** (D-11), at origin (0, 100, 0), well above the void preset's stone platform at y 64. Reset clears the arena's box plus headroom (blocks and every non-player entity) and places every block again in one tick, without neighbour updates or drops.
- **Settings** are a schema per drill: whole numbers with min/max/step, on/off, choices. Values read from crystal.json are always clamped to the schema, so a hand-edited file can't break a drill.
- **Threads:** the client and the integrated server only talk through PracticeSession: an immutable snapshot of the world's drill and settings one way, a queue of events (a finished run's score) the other. Commands from screens (restart) are posted with `server.execute`.
- **HUD and results:** the server publishes the HUD fields 10 times a second and posts the finished run (score and stats) as an event; the client draws the HUD and opens the results screen. Drills can ask for the player to be protected: no damage and no knockback, from any source, for the whole drill.
- **Clicks:** fresh attack and use presses are counted on the client while a drill runs (held-down repeats and hotbar keys don't count) and read by the drill on the integrated server.
- **Dev test drill** "Stand Still" (stand on the centre block; score = share of time there) exists only in development builds, for self tests; it is not in the preset list (D-57). **CCC** is in every build since D-76 (see AI Combat).
3. **CrystalCore (Paper plugin):** only for Custom worlds and remote servers: kit loading (with server-side validation) and the Bridge. No drill logic.

### World on disk

```
.crystal/
  mode.json                      crystal mode on/off, toggle key
  worlds/<worldId>/
    crystal.json                 name, ruleset, preset, settings, created, lastPlayed, playtimeMs,
                                 bestScore, recentScores (last 10), pinned, order
    level.dat, region/, ...      normal singleplayer save
  worlds/<worldId>/              a Custom world is a world folder like any other (export, import,
    crystal.json                 duplicate and delete just work), holding a Paper server:
    server.properties, eula.txt, ops.json
    plugins/                     CrystalCore (always) + SimpleWarps (optional) + plugins picked from the library
    world/
    server.pid                   while its server runs: cleans up a server left by a crash
  plugins/                       the shared plugin library (D-59)
  runtime/paper-1.21.11.jar      shared, only used by Custom worlds
  tmp/                           fast-restart argfiles, deleted within a second
```

A world is just a folder, so it can be exported as a .zip and shared.

### Loading

- **Normal worlds:** load like vanilla singleplayer: vanilla's The Void flat preset, survival, normal difficulty, commands on, no mob spawning, no day or weather cycle, respawn radius 0. Spawn chunks no longer exist in 1.21.11. No ports, no extra process.
- **Leaving** a practice world returns to the Practice list, not the title screen.
- **Pause:** opening the Esc menu pauses the game and freezes the drill timer.
- **Simulated ping:** client-side slider (0 to 150 ms) so practice feels like a real server.
- **Saving:** practice worlds turn Minecraft's sync chunk writes off (on by default on Windows: every chunk is flushed to disk one by one, which takes tens of seconds on a hard drive). Risk: a power cut or OS crash right after a save can lose the last seconds of that world; a game crash can't. Vanilla worlds keep the user's setting (D-09).

### Custom worlds (Paper)

**Minecraft CPVP only** (D-59). Under Delve CPVP the Custom tile reads "Play on delvepvp.mc.ranastudios.dev" and clicking it joins that server; there is no Delve rules plugin for Paper.

- **Online mode** whenever the player is logged in with a real account (offline only in dev runs): nobody on the network can join under the host's name. The host is an operator.
- **Plugins screen** (like the resource pack screen): "Your library" is the shared library in `.crystal/plugins/` (drop jars onto the screen or into the folder), "In this world" is what the world loads; CrystalCore is always on and locked, SimpleWarps is switched in Edit, Advanced. Each plugin is a card: a letter icon, name, version and description from its `plugin.yml`. Hovering a card shows an arrow that moves it to the other side (double-click works too); in the library also a bin that moves the jar to the Recycle Bin after a confirm (worlds that already have it keep their copy). Changes apply on the world's next start.
- **Delete, Duplicate and Export** on a Custom world whose server is running (pre-warmed) first save and stop it ("Stopping the server...", about 1-3 s): Windows can't move or copy a running server's open files. The world can't start again until they're done.
- **SimpleWarps** (Edo1811/SimpleWarps, MIT): a release jar fetched by CC's build at a fixed version, hash-checked, shipped inside CC; on by default, toggled in Create world, Advanced.
- Settings: SimpleWarps on/off (the Custom preset's one setting). The server's RAM is Crystal Options' "Custom world RAM" (General, default 1.5 GB) for every Custom world, and "Pre-warm Custom worlds" is live there too (both were greyed until M8).
- **As built (M8 stage 1):** `practice/custom/` (`PaperRuntime` downloads the newest stable Paper build for the game's own Minecraft version (1.21.11 or 26.3; D-69) from the PaperMC API and checks its sha256; `CustomServer` runs it with the game's own Java, `-Xmx` from Crystal Options, `--nogui`, the world folder as working directory, ready when Paper prints "Done" and the port answers; `CustomWorlds` prepares the folder: server.properties (127.0.0.1, a free port, online mode, flat world; anything else the player changed is kept), eula.txt, ops.json with the host, CrystalCore and SimpleWarps copied from CC's jar). Every world shares one unpacked Paper in `.crystal/runtime/paper-cache`, so only the very first Custom world takes about a minute ("First start: Paper sets itself up"); after that a start is about 15 s. `server.pid` holds the process number and its start time; on the next launch a process with both is killed (a different program that reused the number is left alone). Leaving the server returns to the Practice list. Plugins: Edit, Advanced, "Plugins..." (cards with hover arrow and bin, double-click works, drop jars onto the screen, Open library folder, scrolls). `CustomWorlds.withStopped` runs Delete, Duplicate and Export after the world's server and any start or stop thread for it have finished.
- **Self test** `./gradlew :client:runCustomTest` (23 checks, a real Paper server): Custom is Minecraft CPVP only and Delve CPVP shows the delvepvp tile; pre-warm and RAM are live; the EULA dialog comes first; Paper downloads and the game joins by itself; CrystalCore answers the Bridge; CrystalCore and SimpleWarps are enabled; offline in a dev run and bound to this computer only; the host is an operator; leaving stops the server within 3 s, removes its pid file, saves the world and returns to the Practice list; selecting a Custom world pre-warms it; a server left behind by a crash is killed on the next launch; a later start takes about 15 s; Duplicate on a running world stops its server first, then copies; plugin cards read `plugin.yml`; the Plugins screen shows both lists (screenshot `crystal_custom_plugins.png`).

- **Pre-warm:** start booting when a Custom world is selected in the list, not when Play is clicked (Paper takes 5 to 15 s to boot).
- **Fast boot:** void world, spawn chunks off, low view distance, about 1.5 GB -Xmx.
- **Ready:** the client polls the server list ping until it answers, then joins automatically.
- **Ports:** pick a free port, bound to 127.0.0.1 only: nobody else can join a Custom world (D-60).
- **Shutdown:** on disconnect, save and stop via stdin; kill after a 10 s timeout. PID lock file per world cleans up orphaned servers on next launch; JVM shutdown hook as backup.

### Friends

No Invite Friends (dropped, D-60). Vanilla's **Open to LAN** stays in the Esc menu, so a friend on the same network can join a normal practice world the vanilla way. Custom worlds are for the host only.

### Rulesets

The ruleset (Vanilla / Delve) is a property of the world, applied by the client's rules module; Custom worlds get the matching rules plugin (CrystalRules-Vanilla / CrystalRules-Delve). The Minecraft CPVP and Delve CPVP tabs filter the world list and set the default ruleset when creating a world. Drills do not care which ruleset is loaded.

M1 stores the ruleset; M2 builds the Delve rules (D-14).

**Vanilla** changes nothing.

**Delve** is Delve: Aetherium's combat (GDD §12) on Minecraft's 20 health: every Delve number divided by 5. Its source of truth is what runs on the live delvepvp server (D-10): the `crystal-combat` and `crystal-optimizer` plugins in `Edo1811/delve-pvp-mc`, with the live config files in that repo's `server/plugins/`, and the plugins' built-in defaults for every setting a live file leaves out.

| Area | Delve rule (live, checked against the plugin code in M2) |
| --- | --- |
| Crystal damage | Dealt by the rules, not the explosion: 13 at ≤ 0.5 blocks from the player's feet, linear to 0 at 6 blocks, × cover (share of 45 points on the body with a clear line to the crystal). Then one push of 0.45 blocks/tick × falloff × cover, away from the blast. The explosion (power 6, no fire) only breaks blocks and hits non-player entities, so crystals still chain. |
| Anchor damage | One blow per charge: 16.8 each at ≤ 1 block, linear to 0 at 8, × cover; one push. With no invulnerability, every lethal blow pops a totem. |
| Anchor charges | Up to 16, one glowstone per right-click. A right-click with anything else, or with glowstone on a full anchor, detonates it. Sneaking with an item in hand does the vanilla thing (places the item). Detonates in the Nether too. The block itself always shows charge 0; the charge is drawn with the live server's texture for its count (anchor_00 to anchor_16), on all six faces. |
| Anchor blocks | Up to 6 of the explosions break blocks (power 5). The crater keeps only blocks within 0.7 × the furthest block the explosion reached; obsidian and crying obsidian also break in a 3×3×3 cube one layer below the anchor. Nothing drops. |
| Armour | Each piece gives its set's share times its slot: netherite 68%, diamond 56%, iron 40%, copper 24%, leather 12%; chestplate 40%, leggings 30%, helmet 15%, boots 15%; capped at 95%. Applies to all damage, fall and lava included. **Enchantments, Resistance, Absorption and shield blocking do nothing**: Protection IV, Blast Protection IV and an enchanted gapple's Resistance give no protection in Delve. |
| Melee | Swords: damage × the charge the swing started at; nothing at all below 20% charge. Wood 0.8 / 0.70 s, stone 1.0 / 0.68 s, copper 1.3 / 0.62 s, iron 1.6 / 0.58 s, diamond 1.8 / 0.55 s, netherite 2.2 / 0.50 s (damage / cooldown). Every other item (axe, mace) hits for 0.4 × charge. Sharpness and crits add nothing. Sweep hits keep vanilla's sweep damage, then armour. |
| Invulnerability | None, for every living entity: melee, sweep, projectile and explosion hits always land. Environmental damage (lava, fire, fall…) has its own 10-tick window between hits. |
| Totems | Totems and anchors stack to 16. A pop gives no Absorption; a tick later Regeneration and Fire Resistance are removed and the player is left at 6 health with 3 s of Fire Resistance (Delve's Ward Stone). A pop therefore also wipes a gapple's effects. |
| Crystals | 3-tick (0.15 s) placement cooldown. |
| Gapples | Replace vanilla's eating: Absorption removed, food and saturation to at least 20, exhaustion 0. Golden: Regeneration II 5 s. Enchanted: Regeneration II 20 s, Fire Resistance 5 min, Resistance I 5 min (the Resistance does nothing, see Armour). |
| Air knockback | A melee or sweep hit on a player in the air: next tick the player rises at least 0.4 (max 0.8) and is pushed away at least 0.3 (max 0.6). Not on explosions. |

**Dead live settings.** Three things in the live config do nothing, confirmed in the code: `totem-grace-ticks` (read, then ignored with a warning), the anchor `damage-multiplier` (only touches Minecraft's own anchor damage, which Delve never lets through) and the whole `anchor.display` block (the floating number was replaced by the textures). A separate PR in delve-pvp-mc removes them.

**How CC applies it.** Only in Delve practice worlds, on the integrated server; Minecraft CPVP worlds, vanilla worlds and remote servers are untouched (the self test checks a Minecraft CPVP world too). Bukkit's damage causes map to Minecraft's: melee = player and mob attacks, stings and mace smashes; projectile = the projectile damage tag; explosion = the explosion tag; everything else is environmental. Anchor charges are saved with the level (a Fabric attachment), since the block only stores 4. One deliberate difference from live: live only handles main-hand clicks on anchors, so off-hand glowstone falls through to vanilla's 4-charge anchor; CC treats both hands the same.

**Delve rules apply to players only** (armour, melee, blasts), exactly as live. Drill dummies must therefore be fake players, not mobs, or they would take vanilla damage in Delve worlds (D-16).

**One set of numbers.** Every Delve number lives in `client/src/main/resources/crystal/delve-rules.json`. `tools/sync_delve_rules.py` downloads the live configs, the plugins' default configs, `DelveCombat.java` and `CrystalCombatPlugin.java` (some numbers only exist in code) and the 17 anchor textures from delve-pvp-mc. `DelveRulesMatchTest` fails if any CC number differs. It catches a change only after the script has run: run it at the start of every milestone (D-15). A build that downloads from GitHub every time would break whenever there is no network.

**Kits under Delve** follow the live server's kit rules, not shrunk vanilla kits: see Kits § Delve kits (D-25).

### Presets

| Drill | What you do | Metrics |
| --- | --- | --- |
| Obi Cycle | obsidian, crystal, break, on a loop (built in M3, see below) | cycles/s, misses, consistency |
| Freeplay | a still dummy in the Tier Test kit (built in M7 stage 1, see below) | live: damage per second, pops, kill time, dummy health; no score |
| Anchor Drill | place, charge, set off (built in M7 stage 2, see below) | anchors/s, misses, consistency |
| Safe Anchor | anchor, charge, cover, set off; any blocks, several anchors at once (built in M7 stage 2, D-78) | anchors/s, safe %, worst hit |
| Crosshair Placement | frozen on a platform with an empty inventory, click inside the rings that appear on a wall; they shrink as you get faster (built in M7, D-77, see below) | accuracy, efficiency, target size |
| D-Tap | hit the dummy up, two crystals on one obsidian before it lands (built in M7 stage 3) | D-Taps/s, misses |
| Hit-Crystal | hit the dummy up, crystal it as often as you can before it lands (built in M7 stage 3) | crystals in the air/s, damage/s, pops/s, combos |
| AI Combat | a fight against a bot with your kit (v1 built in M7 stage 4, see below) | win/loss, pops dealt and taken, damage dealt and taken, fight time |
| Custom | Paper server world, no drill; Minecraft CPVP only (Delve CPVP: "Play on delvepvp.mc.ranastudios.dev", D-59) | none |
| CCC | Computer Crystal Championship: two bots fight each other, the player watches (D-57, D-58, see AI Combat; in release builds since D-76) | the winner, wins each side, average fight time, pops and damage each way |

Scores (0–100 with a rank) only for drills with a clear good run: Obi Cycle, Anchor Drill, Safe Anchor, Crosshair Placement, D-Tap and Hit-Crystal. Freeplay shows live numbers only; AI Combat reports win or loss (D-48).

### The dummy (M7 stage 1)

Freeplay, D-Tap, Hit-Crystal and AI Combat share one dummy (D-49):

- A fake player on the integrated server (D-16), so both rulesets hurt it exactly like a player. Shown to the client like another player, out of the player list (no tab entry) and never saved.
- **Still:** it never walks. Hits and blasts knock it back like a player, and it stays wherever it lands, however far; only Restart puts it back on its spot (or falling 20 blocks below the ground). Its head follows the player; the body only turns when the head would twist past 75°.
- **Knockback:** Minecraft doesn't move a hit player on the server: it sends the push to the player's own game and resets the server's motion. The dummy has no game, so its stand-in connection catches those pushes (hits, Delve's blast push, vanilla explosions) and applies them on its next tick, as a game would.
- **Look:** CC's skin (dark obsidian with purple crystal veins, a crystal on the chest, glowing purple eyes). No name tag.
- **Kit:** the predefined Tier Test kit's armour and sword, enchanted as the kit is except always "single blast": Blast Protection IV on the leggings only, Protection IV on the boots (enchantments do nothing in Delve worlds anyway). A totem in its off-hand, replaced the instant it pops (from its own totem count), so blows landing in the same tick (Delve has no hit protection) can't kill an infinite-totem dummy.
- **Death:** no chat line and no drops; the death animation, then it is back on its spot 2 seconds after dying, with its totems.
- It regenerates from food like any player, and is hittable from its first tick (no spawn protection).

### Freeplay (M7 stage 1)

- **World:** Freeplay worlds are endless flat mushroom fields (D-50): mycelium on 3 dirt on stone, surface at y 100, no decoration, no structures, no animals. The dummy stands 3 blocks in front of the player and faces them. Restart repairs a 41×41 patch around the spot (down to 10 blocks deep) and never touches the ground further out. Freeplay worlds made before v0.14's world change keep their empty world and get the 41×41 patch floating.
- **No countdown, no score, no end** (D-48). Esc → Drill restarts (a fresh dummy) or changes settings.
- **Take damage** (setting, off by default): off, the player takes no damage and no knockback, like Obi Cycle. On, they do; a lethal hit pops a totem in either hand as normal, and only a death with no totem in hand restarts the drill instead (no death screen, no drops), with a fresh dummy and the kit. "Infinite totems" is the dummy's only: the player plays with the kit's own totems.
- **Items:** the selected kit, as in every drill.
- **Settings:** infinite totems (on by default); dummy totems 0–64 (default 14, Tier Test's count), used when infinite is off; take damage (off by default).
- **HUD:** damage per second (this life, from its first hit; a pop counts what the dummy had left), pops (the whole run), kill time (first hit to death, the last kill), dummy health.
- **Self test** `./gradlew :client:runFreeplayTest` (56 checks), both rulesets: mycelium, mushroom fields, ground 60 blocks out; the dummy appears in CC's skin, without a name tag, out of the player list, in the Tier Test kit on its spot; its head follows the player; a sword hit hurts it and knocks it back about 2 blocks, and it stays there; knocked 20 blocks away it stays there; a restart puts it back; a crystal blast pushes it; a lethal hit pops a totem and it re-totems; with one totem it pops, then dies, stays down and is back 2 s later; Restart repairs a hole near the dummy and leaves one 30 blocks out; no countdown; single blast armour; in Delve a three-blow blast at 1 health pops three totems and never kills an infinite dummy; Take damage off protects the player, on hurts them, a lethal hit with a totem only pops it, and a death restarts the drill with no death screen; in Delve a pop leaves it at 6 health, then food heals it like any player.

### Anchor Drill and Safe Anchor (M7 stage 2)

- **Anchor Drill arena:** stone, going down to the bottom of the world, with empty space beside it. A 9-wide, 1-high stone ledge right in front of the player, who stands below it and places on top of it, so the ledge covers their legs (in a real fight, a crucial habit). Anchors go only on top of the ledge, on any of its 9 blocks. **Every anchor takes the whole arena down exactly one layer, keeping its shape:** the floor one block lower, the ledge still one block above it, the player dropping with the floor; whatever the blast really broke, the arena is reshaped to that. Every 100 layers the arena and the player go back up 100 together, the same blocks around them, so the stone never runs out (the world's bottom is 164 below the start).
- **Safe Anchor arena:** a 32×32 obsidian platform with empty space around it, the player in the middle (D-78; 16×16 until v0.35). Any block can be placed anywhere, at any time, and nothing is removed; anchors go anywhere too, and several can be in play at once. No distance rule (D-51). No target in either drill.
- **One anchor (Anchor Drill):** place it, charge it, set it off (right-click with anything but glowstone). Charging follows the world's rules (vanilla up to 4, Delve up to 16); one charge is enough, more are allowed and only cost time. One anchor in play at a time: a second one is removed.
- **Safe Anchor's anchors** (D-78): place, charge, set off, as many at once as you like; each one set off counts. Cover is any block between you and the anchor (glowstone is the usual one): an anchor's safety is judged only by the damage its blast would have done.
- **Safe:** the player is protected, but CC works out what each blast would have done to them after their armour (vanilla's armour and enchantments, or Delve's armour), and an anchor is safe when that is under 1 heart. Measured in the self test with the Tier Test kit, the anchor two blocks away: covered by one glowstone block between player and anchor, 0.1 hearts (vanilla) and 0 (Delve); uncovered, 3.2 and 2.3 hearts. With no distance rule, an anchor set off far away is always safe: accepted, it's for practice.
- **After every blast** (Safe Anchor) everything within 7 blocks of it is rebuilt at once (glowstone, fire, dropped blocks, the obsidian a Delve crater takes); only that much. Anchor Drill reshapes its column one layer lower instead (above); dropped blocks are cleared in both. The player is protected, and also never left burning. In Anchor Drill, anchors anywhere else (off the ledge, or a second one) and glowstone blocks are removed at once. In Safe Anchor nothing placed is removed except by the rebuild after a blast, which puts everything within 7 blocks back to the plain platform, the player's own blocks included (D-78).
- **Misses** = clicks that did nothing useful. Useful: the steps, extra charges, extra cover blocks; in Safe Anchor every block placed (D-78). An anchor off the ledge is a miss.
- **Score** (D-51), on anchors per second so extra charges or blocks can't raise it: Anchor Drill = 100 × min(1, anchors/s ÷ 3.33)^0.75 × accuracy (3.33 anchors/s = 10 actions/s with no misses is 100; 2/s = 68 Good; Unreal from 3.1/s). Safe Anchor = 100 × min(1, anchors/s ÷ 2)^0.75 × safe share × accuracy (2 anchors/s = 8 actions/s, all safe, is 100; 1/s = 59; Unreal from 1.86/s).
- **Settings:** timer 10–120 s (default 30) or rounds 5–100 (default 15). The player is protected (no damage, no knockback).
- **Items:** the selected kit, its anchor and glowstone slots kept full; with no kit, anchors in slot 1 and glowstone in slot 2 (an anchor in hand sets a charged one off).
- **HUD:** time (or rounds), anchors, anchors/s (flashes on a new high; Anchor Drill) or safe % (Safe Anchor), misses.
- **Results:** anchors, anchors/s, accuracy, misses, consistency and best anchor (Anchor Drill) or safe % and worst hit (Safe Anchor), time.
- **Self test** `./gradlew :client:runAnchorTest` (58 checks): a bot plays through the real game paths in both rulesets, Anchor Drill along the ledge, Safe Anchor on each side of the player (written for the 16×16, single-anchor Safe Anchor; D-78's checks are Edo's to add). Perfect runs (an action a tick) are Unreal; an anchor off the ledge is removed and is one miss; after N anchors the arena is exactly N layers down (N mod 100) with its shape intact, including a 30-second run that goes down 199 layers and back up once, nothing dropped lies around, the stone reaches the bottom of the world, and the player went down with the floor; the platform is 16×16 and whole; the player isn't burning; a sloppy run (an action every 3 ticks, an extra charge and 2 extra clicks an anchor, 5 rounds) shows exactly 10 misses and 67% accuracy; covered Safe Anchors are all safe, uncovered ones none (score 0); the player is never hurt or pushed.

### Crosshair Placement (D-77)

Replaces Refill (removed in v0.36: its skill, getting totems back into your hands, an aim trainer covers just as well). Trains putting your crosshair on a spot fast and clicking, with Minecraft's own sensitivity and field of view. The same in both rulesets.

- **Arena:** a 3×3 quartz platform, the player frozen in the middle: they can look around but not walk, jump or sneak (the movement keys do nothing; the server also puts them back if they drift). 3 blocks in front, a 7-wide, 5-high wall of polished blackstone, from the player's feet up. The player is protected (no damage, no knockback).
- **Targets:** glowing rings with a dot in the middle, in the Highlight colour of Crystal Options (red by default, D-40's setting), on the wall's face. **Every fresh click of any mouse key** (attack, use, pick block) is a shot at the exact point the crosshair is on; inside a ring is a hit. Nothing is placed and nothing breaks: a left-click never starts breaking the wall. Holding a key down is one click. Targets keep their colour with desaturation on, fade in, and collapse when they time out.
- **Spawning:** one new target every 0.5 s (setting: 0.2 to 2 s). No limit on how many are up at once; each vanishes 1.5 s after it appears (fixed). A target goes on a wall block that has none, only where the whole ring is within placing reach (4.5 blocks), at a random spot on that block's face.
- **Size:** targets start 1 block across. Each hit shrinks the size of the next ones (more the faster the hit: × 0.90 for an instant hit, × 1.00 for one at the last moment), down to 0.25 block; each timed-out target or click outside every ring grows it by × 1.12, up to 1 block.
- **Hit and miss:** a hit plays the note block's highest note (harp, F♯) and a ring burst; a click outside every ring plays a low thud (bass drum) and leaves a small grey ring where it landed (none when it was at the sky).
- **Accuracy** = targets hit ÷ targets shown (hit or timed out; targets still up when the run ends don't count). **Efficiency** = hits ÷ clicks (every fresh click of any mouse key).
- **Score** = 85 × accuracy × efficiency + size bonus. Size bonus = 15 × (1 − average size hit) ÷ 0.75: 0 when every hit was at 1 block, 15 when every hit was at the smallest size (0.25 block); no hits, no bonus. Accuracy and efficiency decide most of the score; Unreal (95+) needs small targets. Targets only shrink on fast hits, so poor accuracy can't be made up by size.
- **Settings:** timer 10–120 s (default 30) or targets 10–200 (default 50; the run ends when that many have been hit or timed out); new target every 0.2–2 s (default 0.5).
- **Items:** none. The inventory is emptied at every restart and whenever a kit is loaded mid-run: the one drill the selected kit (D-31) doesn't load into.
- **HUD:** time (or targets), accuracy, efficiency, size. **Results:** hits, timed out, misses (clicks outside every ring), clicks, accuracy, efficiency, average size, smallest size, average time to hit, time.
- **Refill worlds** open as Freeplay (D-77): the world keeps its name and flat mushroom ground; its Refill scores are dropped, as Freeplay has none.

### D-Tap and Hit-Crystal (M7 stage 3)

- **World:** endless flat mushroom fields (D-50) with the dummy on infinite totems (D-49), three blocks ahead at the start. In D-Tap it wears double blast: Blast Protection IV on the leggings and the boots (the Tier Test kit as it is); in Hit-Crystal single blast, like Freeplay. It stays wherever it lands; the player follows it. The player is protected (no damage, no knockback) from their own crystals.
- **A try** (D-53) starts when the player's own hit sends the dummy up and ends when it lands. A hit that hasn't lifted it within 6 ticks isn't a try. Crystals that hit it count only during a try: crystals on a dummy nobody hit up count for nothing.
- **D-Tap:** a try is a D-Tap when two crystals on the same obsidian hit the dummy before it lands; otherwise it's a miss. Score = 100 × min(1, D-Taps/s ÷ 0.5)^0.75 × D-Taps ÷ tries: one every 2 s with no misses is 100.
- **Hit-Crystal:** every crystal that hits the dummy during a try counts as a crystal in the air; a try with at least one is a combo. Score = 100 × min(1, crystals in the air/s ÷ 1)^0.75: one a second is 100. Damage/s and pops/s are shown too.
- **Hit:** a crystal hits the dummy when its blast reaches it (crystal blasts in either ruleset), counted even when vanilla's hit protection stops the damage.
- **Ground:** obsidian, blast holes and dropped items stay until the player is 16 blocks away from them, then that ground goes back to plain mycelium on dirt on stone. Restarting or leaving cleans up the rest. Restart also repairs the 41×41 patch around the start, like Freeplay.
- **Settings:** timer 10–120 s (default 30) or rounds 5–100 (default 10; D-Taps or combos).
- **HUD:** time (or rounds), then D-Taps, D-Taps/s, misses (D-Tap) or crystals in the air, damage/s, pops/s (Hit-Crystal). **Results:** D-Taps, D-Taps/s, misses, accuracy (D-Tap) or crystals in the air, per second, combos, best combo (Hit-Crystal); damage/s, pops/s, time.
- **Self test** `./gradlew :client:runStage3Test` (61 checks before v0.36 removed the Refill ones): a bot plays D-Tap and Hit-Crystal through the real game paths: sword hits, obsidian and crystals placed and broken. D-Tap in both rulesets: every try a D-Tap, Unreal, the dummy in double blast (single blast in Hit-Crystal); one crystal every other try gives misses and half accuracy. Hit-Crystal in both rulesets: the crystals in the air match what the bot broke while the dummy was up, it pops, Unreal; crystals on a dummy never hit up count 0. In Hit-Crystal the bot follows the dummy with fresh obsidian when the blasts push it more than 3 blocks away; crystals that no longer reach it don't count. The dummy stays where it was knocked; ground 16+ blocks behind the player is mycelium again with nothing dropped; the obsidian near the player is still there; the player is never hurt.

### AI Combat

- Custom-built fake player on the integrated server, so totems, armor, crystal damage and knockback behave like vanilla. The bot gets a kit like the player.
- **v1 as built** (M7 stage 4, D-54; bot behaviour replaced by D-55, which v1.5 replaces in turn):
  - **World:** endless flat mushroom fields like Freeplay (D-50); the bot starts 8 blocks in front of the player; 3-2-1 countdown, then the fight. Both rulesets.
  - **The bot:** the dummy as a fighter, in CC's skin, carrying the player's selected kit (Tier Test with no kit) in a real inventory: armour, hotbar, inventory and off-hand, used up like a player's. It sees the player a reaction time late and turns its head like a person.
  - **What it does** (D-55, Edo's spec): **strafes** 3 to 4 blocks from the player, switching direction every 1 to 2 s at random (jumps over a block in its way, goes around when it can't reach). When its sword is charged it closes in and lands a **KB hit** (a sprint hit). If there's no obsidian near the player it places one first, on the ground beside them. After its hit, with no reaction wait, it **crystals while the player is in the air**: breaks a crystal by them, else places one on the obsidian nearest them, else new obsidian when there is none. It stops when it sees them land. **No crystals on a player on the ground** (Edo: they do next to nothing). A player who moved under 1 block in 1 s on the ground gets an **anchor**: beside them on their side, one glowstone, set off with the sword, no cover. It never uses a crystal, obsidian or anchor spot that would hurt it more than the player; otherwise its own blasts hurt it like any player's. No pearls or potions (v2).
  - **Totems:** after a pop it swaps its hotbar totem into the off-hand one reaction time later (a blow before then finds the off-hand empty). With none in its hotbar it opens its inventory: 0.5 s with no walking and no fighting. It refills its hotbar (totems and every kit item running low) from the inventory only when safe: the player over 6 blocks away, or no fighting for 2 s.
  - **Golden apples:** under 8 hearts, outside a combo, it eats one (1.6 s, no fighting).
  - **Crystal speed** (setting, 1 to 6 a second, default 3): the bot gets twice that many actions a second (place and break), each gap varied 25% either way; obsidian and anchor steps cost one each.
  - **Reaction time** (setting, 0.2 to 0.4 s, default 0.3): how late it sees the player move, land or stand still, and how long a totem swap takes; varied 15% either way.
  - **End:** whoever dies first loses, whatever totems are left in an inventory (D-54). The player's death is a loss with no death screen and no drops; the bot's death is a win.
  - **Results:** WIN (purple) or LOSS (red) in place of the score, no rank stamp, no best score and no last-runs line (D-48); then pops dealt and taken, damage dealt and taken (a pop counts what was left, like the dummy), fight time. A fight never sets a world's best score.
  - **HUD:** fight time, your pops, bot pops, bot health.
  - **Ground:** cleaned like D-Tap: changed ground goes back once the player is 16 blocks away, the rest at restart.
  - **Self test** `./gradlew :client:runAiTest` (50 checks, the v1.5 engine and fight script): a player who never fights back (10 totems, both rulesets) loses, to crystals and anchors, with no death screen; never more clicks in a second or faster turns than its limits; it turns before it clicks; never charges and sets off in one tick or sets off with a sword; no elytra, mace, spear or crossbow; it breaks crystals the player places, a reaction time later at the soonest; never idle for more than 2 s with the player in range; a slow bot eats at 5 hearts and swaps its hotbar totem in one reaction time after a pop, then dies: a win; CCC: four fast-forwarded fights all counted, HT4 beats LT5 at least 3 times in 4. Climb (D-75): the player on a 7-high obsidian tower 10 blocks away, out of reach from the ground: the bot climbs at least 3 blocks up beside it within 30 s and wins.
- **v1.5** (D-56, planned; replaces the scripted bot of D-55, whose real inventory, totem swaps and refill it keeps). Edo played D-55 at speed 6 and called it "a good LT5"; a script tops out at the moves written into it, so v1.5 is an engine instead. No learning AI and no v2 planned.
  - **The engine:** every tick the bot scores every move it could make by damage to the player minus damage to itself, with Minecraft's real damage maths in both rulesets (including vanilla's 0.5 s after a hit, when only bigger damage counts): break a crystal (its own or the player's), place a crystal, obsidian then a crystal, a sword hit, an anchor, a totem swap, refill, a golden apple, a pearl, a cover block between itself and the player's crystal. Hit-crystal, d-tap and crystals in the air come out of the scoring, not a script; the "only while the player is in the air" rule of D-55 is gone (Edo agreed).
  - **Human limits** (these are the difficulty): actions a second, reaction time, turn speed (it has to look at a block or crystal before using it), a player's reach, mistakes (second-best move, misclick, late swap), which techniques it has, and what it knows: only what a player could see (pops, armour, hits taken), never the player's exact health.
  - **Tiers:** LT5 to HT1 presets plus Custom (the sliders). HT3 is set from Edo's recorded fights (he is "a bad HT3"); the others are spaced from there.
  - **Pearls:** out when low with no totem in hand, after the player when they run.
  - **Rules from Edo's recorded fights** (D-57):
    - Weapons: crystals, anchors, obsidian, glowstone, its sword, totems, golden apples, pearls. Never elytra, mace, spear or crossbow, even when the kit has them.
    - Glowstone cover only when the player is more than 4 blocks away, and only at HT4 and above.
    - Totems: an off-hand pop is refilled straight away; a main-hand pop waits until the off-hand pops too, then one inventory refill puts both back (about 0.6 s, no fighting).
    - Anchors set off holding a totem or an empty hand, never the sword; at least one action between charging and setting off.
    - The ground digs: fights sink, and the AI Combat world lets them.
    - XP mending only after a disengage: pearl out or box in with obsidian, wait to see what the player does, then mend.
  - **HT4 reference** (Edo's 12 recorded 2v2 fights, 24 minutes, rated HT4 by him):

    | What | Reference |
    |---|---|
    | Crystals | place to break 1 tick; d-tap gap 150 ms; about 45 placed a minute in busy fights |
    | Anchors | place to set off 400 to 550 ms; charge to set off 250 to 300 ms; almost always 1 charge |
    | Cover | about 8 glowstone blocks a minute |
    | Totems | back in 50 ms by swap, 0.6 to 1.3 s through the inventory; about 6 inventory refills a minute, open about 0.6 s |
    | Gapples | about 3 a minute |
    | Sword | rare, mostly not sprinting |
    | Clicks | 4 to 5 in a typical busy second, bursts of 11 to 14 |
    | Turning | about 4 degrees a tick, 90% under about 17, flicks to 90 to 180 |
    | Position | about 3.5 blocks from the enemy, in the air about a quarter of the time |

  - **CCC, Computer Crystal Championship** (D-57, built in Stage B, D-58; dev only until D-76 put it in release builds): two bots fight on the flat mushroom fields, either ruleset, the ground digging. Settings: each bot's tier (LT5 to HT1) and kit (the predefined kits), number of fights 1 to 100, fast-forward (the server's tick rate, up to 400 a second). Bot B is its own player (Minecraft's skin and a "Bot B" name tag); Bot A wears CC's skin. The player is a spectator, can't be hurt and is ignored by the bots. A fight with no winner after 3 minutes is a draw; 2 s between fights, the ground reset. HUD: fight n of N, the score, each bot's health and pops. Results: **BOT A WINS / BOT B WINS / DRAW** as the headline, then each side's wins with tier and kit, draws, average fight time, pops and damage taken each way. Tested by Edo: HT1 beats LT5.
  - **As built in Stage B** (D-58): the engine (`drills/ai/`: `Damage` the damage maths, `Engine` the moves, aiming and limits, `Pops` the pops it can see) with **Edo's fight script** on top: refill, disengage (pearl only to the surface, else a wall box; mend after a second with no damage), lit anchors that hit hard first, then the opener, midgame and endgame. The full script is in `docs/ai-combat-fight-script.md`; `python tools/ai_situations.py` lists every situation (41,472) and what the bot does in it. Moves it can make: break a crystal (its own at once, the player's a reaction time after it appears), a crystal on obsidian, obsidian then a crystal, a d-tap, an anchor (1 charge vanilla, 2 Delve), a safe anchor (glowstone save between it and the anchor), setting off an anchor already there, the combo, hit-crystal off the player's obsidian, a save (obsidian on the player's side at its feet), a sword hit, pearls and XP. Out of crystals and anchors (hotbar, inventory and off-hand), it sets off an anchor already there and breaks a crystal already down, then walks in and uses the sword (D-71). **Finding its way (D-75):** with nothing to do from where it stands, the bot plans a path to the player (an A* search over the blocks within 24 of it, `drills/ai/PathFinder`) and follows it: walking, jumping up single blocks, dropping down up to 3, bridging a gap with obsidian placed under the next block, and towering (a jump with obsidian placed under its feet). Walking is cheapest; bridging and towering cost obsidian and time, so it only builds when walking can't get there, and it plans again every 2 s, when the player moves off the path's end, and after 1.5 s without getting closer. When no way gets it closer twice in a row (3 s), it throws a pearl to where the player stands, as the last resort. Like a player holding forward, it keeps steering in the air. It stops following the path as soon as a fight move is in reach. AI Combat's settings: **Bot tier**, LT5 to HT1 (default HT4) or Custom; only under Custom do the sliders show: clicks a second (2 to 20, default 12), reaction (100 to 500 ms, default 250), turn speed (10 to 180 degrees a tick, default 90). The bot plays its tier exactly like a CCC bot (opener, cover, combo, mistakes) and keeps the player's kit (D-54). A setting can be shown only for one value of a choice (the settings form lays itself out again when the choice changes). Provisional tiers (Stage E tunes them): LT5 4 clicks, 450 ms, 25 degrees; HT4 12, 250, 90; HT1 18, 150, 180; mistakes from 30% (LT5) to none (LT1, HT1); covers from HT4. Bugs Edo found in play and fixed: golden apple chain-eating in Delve, standing still with a pearl when mending (XP now moved to the hotbar), freezing on a spot it couldn't see, running out of anchors after one stack.
  - **Stages:** A, the Fight Recorder (built, then deleted, below); B, the engine core and the fight script, and CCC (built, D-58; the ground already goes 160 blocks of stone down, so fights can dig); C, defence (totems as above, refill, golden apples only once their absorption is gone, cover blocks, disengage by pearl or box-in, then mending); D, movement (strafe, about 3.5 blocks, dodging the player's crystals, chasing, sinking with the fight); E, tiers: HT4 tuned to the reference above and measured the same way, the others spaced from it, checked in CCC series and played by Edo.
- **Fight Recorder** (temporary, D-56): it collected Edo's fights for tuning the bot (D-57, D-58) and was deleted when M7 closed (D-60): the `recorder/` module, its self test and `tools/analyze_recording.py` are gone; the numbers it gave are in D-57.

### UI

Practice screens use CC's final style (D-12): dark panels (`#141419`), cards `#1C1C24`, purple accent `#9B5CFF` for selection, pins, best-score bars and the primary button, red `#E5484D` only for destructive actions, white text.

**Moving between screens (D-73):** in crystal mode, going deeper (title → Practice → Create, Kits, Servers, Mods...) swipes the new screen in from the right while the old one leaves to the left, 310 ms (260 until D-76), ease-out; going back swipes the other way. Only the screens' contents move; the background stays. Pop-ups (a confirm box, the kit name box) rise 12 pixels into place in 160 ms. The results card and Crystal Options keep their own slide-up; the Custom-world start and Reconnect screens don't move.

**Loading screens (D-73):** in crystal mode the start-up and resource-reload screen has CC's dark background (`#141419`) instead of Mojang's red, CC's logo instead of Mojang Studios', and a thin purple bar. "Connecting", "Saving world", "Loading terrain" and the Custom-world start show the same background with the logo above their text. Portal travel keeps its portal picture. The logo is read straight from CC's jar, since the start-up screen shows before resource packs are loaded.

- **World list:** one tab per ruleset (Minecraft CPVP, Delve CPVP). Cards in two columns (one on narrow windows): pinned worlds first in their own order, then by last played, never-played last. Each card: preset icon, name, preset, then best score · playtime · last played, a purple bar along the bottom as long as the best score, and a pin marker in its top-right corner. Pinned cards can be dragged into any order; unpinned ones follow last played.
- **Card actions:** Play (also double-click or Enter), Edit, Duplicate, Export, Folder, Kits (opens the Kits screen; no world has to be selected), Delete (also the Delete key). Plus Create and Import.
- **Delete** moves the world folder to the Recycle Bin / Trash after a confirm (D-13). Minecraft runs headless, so CC asks the OS shell (PowerShell, Finder, `gio trash`), passing the path through an environment variable, never in the command text.
- **Duplicate** copies the folder as "name (copy)", unpinned and with no scores.
- **Export / Import:** a .zip of the world folder through the system file dialog; Import also accepts a .zip dropped onto the list. An imported world keeps its name and settings but not someone else's scores or playtime. Every zip entry is checked before anything is written: no `..`, absolute, drive-letter or backslash paths, at most 20 000 files and 512 MB actually unpacked, exactly one crystal.json at the root or inside one top folder. A failed import leaves nothing behind.
- **Create world:** Name, Ruleset, Preset (card grid; presets not built yet are greyed), settings (generated from the drill's schema), Advanced: only on an existing Custom world, the Plugins button (SimpleWarps is the Custom preset's setting, the server's RAM is in Crystal Options). When the settings don't fit above the buttons, that column scrolls (mouse wheel, a thin scrollbar) and nothing draws under the buttons (D-58). Create opens the new world straight away, like vanilla.
- **Edit:** the same screen; an existing world keeps its preset.

## Kits

Kits are a native CC feature, stored on the client. Built in M4.

**Where they show up**

- Esc menu (crystal mode): Give Feedback becomes **Kits**, Report Bugs becomes **Drill**, Open to LAN stays vanilla's (D-60). Options becomes **Mods** (CC's Mods screen), with a small gear button just left of it that opens Options; Mod Menu's button is taken out, and Kits goes back into the slot Mod Menu took (D-73). Drill opens a panel with the drill's settings and Restart; changed settings are saved to the world and the run restarts with them. Outside practice worlds Drill is greyed.
- The practice world list: **Kits**, always enabled, opens on the tab of the list.
- Hotkey: load selected kit (unbound by default, under Dodo's Crystal Client in Controls).

**Kits screen**

- Two tabs like the world list: Minecraft CPVP kits and Delve CPVP kits. In a world it opens on the tab that loads there.
- Grid of cards. Each card: name, a "default" tag on default kits, the armour row and the offhand, the totem count, the hotbar. Hovering an item shows its tooltip.
- **The selected kit** of the tab has a purple **SELECTED** tag, a purple-tinted card and border, and a purple bar (D-31).
- Hovering a card shows **Edit** and **⋯** (the same menu as right click) in its top-right corner.
- Left click selects the kit; in a world where it can load, it also loads. The screen stays open; the status line says what happened ("Selected Tier Test: it loads on every drill reset", "Loaded Tier Test", "Kit refused: ..."). With nothing to report, that line explains how the screen works.
- Right click: Edit, Rename, Duplicate, Copy code, Reset (default kits only, with a confirm), Delete (to the Recycle Bin, with a confirm).
- A + card creates a new kit in the open tab.
- Bottom row: Replace / Refill, Paste code, Done. Restore default kits is in Crystal Options, General (D-37).
- Status line: "Loaded Tier Test", "Kit refused: ..." with the server's reason; hovering a kit that can't load here says why.

**Editing**

- Left: the kit as an inventory (armour and offhand, three rows, the hotbar). Right: a creative-style item picker with search. Below the inventory: the selected item's count, its enchantments (click to raise, right-click to lower, shift-click to go past vanilla's maximum) and its potion.
- Click an item, then a slot; shift-click puts it in the first free slot. Click a filled slot to select it, drag it to move it, right-click to clear it, scroll over it for the count (shift: 16 at a time). Ctrl+S saves.
- Capture: the current inventory becomes the kit (in a world).
- **Minecraft CPVP kits take anything** (D-26): any item, any enchantment at any level up to 255, counts up to 99 (Minecraft's own limit for a stack in a file).
- **Delve kits** must pass the live rules before they save; the picker only offers Delve items and the panel has no enchantments or potions.
- On the title screen (no world loaded) Minecraft has no item tags: the picker lists every item in registry order instead of creative order, and every enchantment counts as fitting. Items are written by hand there (id, count, enchantments, potion, damage); any other item data a kit already had is kept.

**Share codes**

`CK1.` + base64url(deflated kit JSON): one line; a full kit is about 1 to 2 KB. Copy code puts it on the clipboard; Paste code adds the kit to its own tab. Pasting checks size only (at most 48 000 characters, 256 KB unpacked, 8 KB per item), so a code can't hold a kit big enough to hurt the game; a pasted Delve kit must also pass the Delve rules. Whether the items are legal on a server is the server's call when the kit is loaded.

**Loading**

- **Replace** (default): inventory, armour and offhand fully replaced.
- **Refill**: a slot is only touched when it's empty (the kit item goes in) or holds the same item (topped up to the kit's count). Nothing you put there is overwritten.
- **Where** (D-29): any world on this computer (practice worlds and any singleplayer world, survival included), straight onto the integrated server. On a server only through CrystalCore. Minecraft CPVP kits load in Minecraft worlds, Delve kits in Delve worlds; on a server, Delve kits only where CrystalCore allows the delve rule set.
- **Selected kit** (D-31): each ruleset has one, Tier Test for Minecraft CPVP and the Delve kit for Delve until the player picks another. It loads (Replace) on every drill reset in every practice world of that ruleset, and with the hotkey. Loading a kit selects it. Obi Cycle refills obsidian and crystals in the kit's own slots (a kit without them still gets them, in the first free hotbar slot).
- **Mid-drill:** loading a kit doesn't restart the drill (Edo). The drill follows the new kit: Obi Cycle refills the new kit's obsidian and crystal slots, and the next reset loads it.
- In practice worlds advancement and recipe pop-ups are hidden and advancement chat messages are off: kits hand out netherite and elytras, and the pop-ups would cover the drill HUD (D-30).

**Under the hood**

- Kits live in .crystal/kits/\*.json (one file per kit, written through a temp file), shared by all worlds; .crystal/kits/state.json remembers the last kit and Replace/Refill. Default kits are written on first run.
- Each item is stored in Minecraft's own ItemStack JSON (`{"id", "count", "components"}`), so CC reads it with Minecraft's codec and the rule checks and CrystalCore read the same shape without Minecraft (D-27).

**Server-side validation (CrystalCore)**

The server never trusts the items a client sends: a modified client could otherwise send any item it likes. Every `kit.load` is checked before anything is given, and the whole kit is refused if one item fails:

1. **Vanilla-legal:** real items; stacks of 1 up to the item's max stack; enchantments that exist, at most vanilla's level, on items vanilla allows them on, no two that can't go together; only vanilla potion types, only on potion items; no item data beyond enchantments, a plain potion and damage (no custom names: text components can carry click events).
2. **Server rules:** `kit-rules` in CrystalCore's config.yml lists the rule sets it allows; the kit must pass at least one. any (vanilla-legal), tt (at most 14 totems, 24 rockets, 64 anchors), ht3 (8 totems), excrystal (8 totems, no anchors), meta (no extra limits), smp (only totems, pearls, crystals, obsidian, glowstone, XP bottles, diamond sword and armour; at most 32 golden apples and 32 anchors), delve (the live Delve rules, below; replaces vanilla-legal). Default: any.
3. **Permission and rate:** `crystal.kit.load` is required; one load per player per 3 s, refused attempts included.

CrystalCore never deserialises the client's item data: it reads id, count, enchantments, potion and damage from the JSON and builds new items from those fields alone. A kit that passed the delve rule set gets totems and anchors that stack to 16, as on live. The answer (`kit.result`) carries the reason in plain English.

**Delve kits** (D-25)

Delve kits follow the live server's kit rules (`crystal-arena` in delve-pvp-mc), not the vanilla kits with smaller stacks:

- Only Delve items: swords, pickaxes, axes and shovels in wood, stone, copper, iron, diamond and netherite; leather, copper, iron, diamond and netherite armour; elytra; crystals, obsidian, anchors, glowstone, totems, golden apples (not enchanted ones); and live's building blocks with the stairs, slabs and walls that exist (131 items in all), minus live's `kit.blacklist`.
- Totems and anchors stack to 16. No enchantments, no potions, no item data but damage.
- One default: live's starting kit (netherite sword, 64 crystals, 64 obsidian, 16 anchors, 64 glowstone, 16 totems, 64 golden apples, netherite pickaxe, 16 totems; netherite armour; 16 totems in the offhand), plus an empty Custom.
- `tools/sync_delve_rules.py` also copies live's DelveItems.java, KitManager.java and the arena config; `DelveKitMatchTest` fails if CC's item list, stack sizes or default kit differ from live.

**Default kits**

Minecraft CPVP defaults (D-06, layouts D-32). All kits wear netherite armor with a totem in the offhand, except EXCrystal and SMP, which wear diamond. Stacks are full (pearls 16, everything else 64) unless a number is given. Every kit fills exactly 36 slots + offhand (unit-tested slot by slot).

**Layout rule** (Edo's kits, D-32), for every default kit, now and later: pearls in the left columns, totems in one block in the middle, potions and XP on the right, refills in the bottom inventory row under their hotbar column where they fit.

Rows are the hotbar, then the inventory top to bottom. P pearls, O obsidian, C crystals, G golden apples, A anchors, L glowstone, T totem, X XP bottles, Str strength, Spd speed.

| Kit | Row | 1 | 2 | 3 | 4 | 5 | 6 | 7 | 8 | 9 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| Tier Test (14 totems) | hotbar | sword | P | O | C | G | A | L | axe | T |
| | 1 | cobblestone | 24 rockets | T | T | T | T | T | T | shield |
| | 2 | mace | elytra | T | T | T | T | T | T | pickaxe |
| | 3 | P | P | C | C | X | X | X | crossbow | arrows |
| HT3+ (8 totems) | hotbar | sword | P | O | C | G | A | L | crossbow | T |
| | 1 | P | P | Str | T | T | T | Spd | X | X |
| | 2 | P | P | Spd | T | T | T | Str | X | X |
| | 3 | P | P | C | C | G | L | L | arrows | X |
| EXCrystal (8 totems) | hotbar | diamond sword | P | O | C | G | elytra | rockets | crossbow | T |
| | 1 | wind charges | wind charges | cobweb | T | T | T | Str | Str | Str |
| | 2 | P | P | C | T | T | T | Str | Str | Str |
| | 3 | P | P | O | C | G | rockets | rockets | arrows | shield |
| Meta Tier (20 totems) | hotbar | sword | P | O | C | G | A | L | axe | T |
| | 1 | T | T | T | T | T | T | T | T | T |
| | 2 | T | T | T | T | T | T | T | T | T |
| | 3 | P | P | C | C | P | A | L | X | X |
| SMP (18 totems) | hotbar | diamond sword | P | O | C | 32 G | 32 A | L | T | T |
| | 1 | P | P | T | T | T | T | T | O | O |
| | 2 | P | P | T | T | T | T | T | O | O |
| | 3 | P | P | T | T | T | T | T | X | X |

Default kits written with the M4 layouts are replaced by these when CC starts, unless they were edited (recognised by a fingerprint of the old contents).

**Enchantments and potions** (all kits)

| Item | Enchantments |
| --- | --- |
| Helmet, chestplate | Protection IV, Unbreaking III, Mending |
| Leggings | Blast Protection IV, Unbreaking III, Mending |
| Boots | Blast Protection IV, Feather Falling IV, Unbreaking III, Mending |
| Sword | Sharpness V, Unbreaking III, Knockback I |
| Axe | Sharpness V, Unbreaking III, Efficiency V |
| Pickaxe | Efficiency V, Unbreaking III, Mending |
| Mace | Density V, Wind Burst I, Unbreaking III |
| Crossbow | Quick Charge III, Unbreaking III, Multishot |
| Shield | Unbreaking III |
| Elytra | Mending |

| Potion | Type |
| --- | --- |
| Strength | splash, Strength I, long (8:00) |
| Speed | splash, Speed I, long (8:00) |

| Kit | Rules |
| --- | --- |
| TT | max 14 totems, 24 rockets, 1 stack of anchors |
| HT3+ | max 8 totems |
| EXCrystal | max 8 totems, no anchors |
| Meta Tier | no restrictions |
| SMP | only totems, pearls, crystals, obsidian, glowstone, XP bottles, diamond sword, 32 gapples, 32 anchors and diamond armor |

### Obi Cycle (M3)

- **Arena:** an obsidian floor with a bedrock spot two blocks in front of the spawn; the player faces it.
- **One cycle** = three actions: obsidian onto the spot, a crystal onto that obsidian, break that crystal. The crystal's blast doesn't break obsidian, so the drill removes it the moment the crystal breaks, and the next cycle starts (D-19).
- **Miss** = any click that isn't one of those three steps: misses = clicks − steps. Obsidian or crystals placed anywhere else are removed at once (D-20).
- **Protection:** the player takes no damage and no knockback for the whole drill, in both rulesets. No setting (D-21).
- **Items:** the selected kit, with its own obsidian and crystal slots refilled every tick (D-31). With no kit at all: obsidian in slot 1, crystals in slot 2 (D-22).
- **Settings:** mode (timer or rounds), duration 10–120 s (default 30), rounds 5–100 (default 20).
- **Score** = 100 × min(1, actions per second ÷ 10)^0.6 × accuracy, rounded; accuracy = steps ÷ clicks (D-75, replaces D-24's 13 a second on a 0.75 curve). 10 actions per second with no misses is 100; the 0.6 curve is gentler, giving normal speeds more room. Reference points (no misses unless stated): 4/s = 58 Good, 6/s = 74 Great, 8/s = 87 Insane, 4.3/s at 89% = 54 Good. Unreal (95+) needs at least 9.2 actions per second without a miss. In timer mode the time is the whole timer; in rounds mode it ends at the last cycle.
- **HUD:** time left (or rounds done/total), cycles, cycles per second, misses. Cycles per second flashes purple when it reaches a new high for the run (from the second second on, when the rate means something).
- **Results stats:** cycles, cycles per second, actions per second, accuracy, misses, consistency (1 − spread ÷ average of the cycle times; shown, not scored), best cycle, time.
- **Self test** `./gradlew :client:runObiTest`: a perfect bot run (one action a tick, above the top speed) scores 100 in both rulesets with the player untouched and unmoved; a sloppy run (an action every 3 ticks, 2 extra clicks a cycle, 5 rounds) shows exactly 10 misses, 60% accuracy and about 36.

## Drill HUD and results

CC adds no general HUD; outside drills the user's own mods handle that. Inside drills there is one HUD pill and a results screen.

**Drill HUD (top centre)**

- Small pill, e.g. time / accuracy / cycles per second. Each drill defines up to 3 or 4 fields in its schema.
- Updated at about 10 Hz.
- 3-2-1 countdown in the centre, then the pill slides in from the top.
- A value briefly flashes purple when it improves. Which values can, and what improving means, is up to each drill (a rate reaching a new high, not a counter going up).
- The countdown number pops from 1.6× to 1× each second. The pill is drawn in the CC style and slides on the toggle's spring.

**Results screen**

Triggered only when the drill logic ends the drill; the HUD never decides a drill is over.

1. World blurs, result card slides up (same spring as the toggle).
2. Score counts up from 0 with ticks rising in pitch.
3. Rank stamp lands with a punch animation (scale 1.4 to 1.0) and a sound per tier.
4. Stats fade in.

Each range includes its lower bound: a score of exactly 50 is Good.

| Rank | Score | Look |
| --- | --- | --- |
| Bad | 0 ≤ s < 30 | grey |
| Okay | 30 ≤ s < 50 | light grey |
| Good | 50 ≤ s < 70 | white |
| Great | 70 ≤ s < 85 | purple |
| Insane | 85 ≤ s < 95 | glowing purple |
| Unreal | 95 ≤ s | orange-purple shimmer, light screen shake, particles |

Each drill normalises its result to 0 to 100; the rank thresholds are the same for every drill, so a drill's score formula is what makes Unreal genuinely rare.

**Sounds** are Minecraft's own (D-23): the count-up plays a note block pling every 5 points, rising in pitch; the stamp plays one sound per rank (Bad: bass, Okay: hat, Good: pling, Great: amethyst chime, Insane: level-up, Unreal: challenge complete).

**Card size (D-73):** the card grows with the drill's stats (at least 222 high), so nothing is drawn past its bottom; a stat label too long for its column ends in "...". A drill with a headline instead of a score (CCC) gets no rank stamp, score label, best or sparkline.

**Stats:** score, then the drill's own stats, personal best comparison ("PB 87 (−12)", or a NEW PB banner), sparkline of the last 10 runs with this run in purple.

**Buttons:** Try again (Space), Settings, Leave.

- Space only counts on a fresh key-down after the screen opens, so a held jump never triggers it.
- Input lock until the rank stamp lands (count-up about 1.1 s after the card arrives). A click skips the count-up.
- Esc closes the card back to the game; Esc → Drill still restarts.

## Multiplayer

Crystal mode: CC's server list opens wherever Minecraft would open vanilla's (title screen, back from a server, the Disconnected screen). It is stored in `.crystal/servers.json`, separate from vanilla. The first time it opens, vanilla's servers (name, address, icon, resource pack choice) are copied in, once; vanilla's servers.dat is only read, never written (D-42). Crystal mode off: vanilla's list and screens exactly as before.

**Server list**

- Folders: collapsible; servers drag onto them. Folders never go inside other folders (D-44). Right-click a folder to rename or delete it; deleting asks first and moves its servers to the top of the list, never deleting them.
- Tags: coloured chips next to the server name (lower case, at most 6 per server); clicking a tag at the top filters the list. In the edit screen a tag is typed and added with Enter (a comma works too) and removed with its ×.
- Pin: pinned servers sit at the top of their folder.
- Sort: last played by default; name, ping or player count. A server with no answer sorts last by ping.
- Each server: its colour as a stripe, its icon; on the first line its name, pin, the Crystal Ready badge ("CC", when CrystalCore answered at the last join), tags, then the player count and the ping in its colour; under it the MOTD on its own two lines, split at vanilla's width (270), so servers' centring and padding land where they meant (D-44).
- Join, Add, Direct join, Refresh, Back, each with a tooltip. Double click or Enter joins. A line under the list says how it works (right-click for more, drag onto folders, hover a ping), as much as fits; an empty list says what to do.

**Server card (right click)**

- Header in the server's colour: name, address, version, MOTD.
- Stats: your playtime, last joined, player count.
- Actions: Edit, Change colour, Tags, Pin, Move to folder, Copy address, Auto-reconnect on/off, Delete (asks first).
- Colour: 8 muted presets plus any `#rrggbb` in the edit screen; shown as an accent stripe on the list entry.

**Pinging (D-42)**

- Only servers the list shows, every 10 s, spread out so they don't all go at once; the hovered server every 2 s. A ping with no answer after 6 s counts as failed. Nothing is pinged while the list is closed.
- The ping graph keeps the last 2 minutes. Hovering the ping shows the current ping large in its colour, a smooth line with a soft fill under it, faint guide lines and a dashed line at the average, and underneath average, jitter, lowest and highest; lost pings show as faint red columns and as a share, only when there are any.
- The ping number is red at 150 ms or more or with no answer, orange when the jitter (the mean change between one ping and the next) is 25 ms or more, green otherwise.

**Auto-reconnect (D-41)**

- Only after a lost connection or a timeout, never when the server sent us away on purpose (a kick, a ban, a full server, "Server closed"), whatever the message says or which language it is in. The client tells them apart without reading the message: a kick arrives as a disconnect packet from the server; a lost connection has none.
- Never on a first connect that fails: only once you had joined.
- Countdown with Cancel and Reconnect now, the reason, and which try it is. The delay doubles from the setting (5 s by default: 5, 10, 20, 40, then 60 s) and it gives up after the set number of tries (5). A join starts the count over.
- Can be switched off per server from the server card or the edit screen; Direct join servers reconnect too.

## Crystal Options

Crystal Options opens from a purple button in the vanilla options, with the same slide-up animation.

**Layout:** tab sidebar on the left (Export, Import and Done at its foot), content in the middle, live preview on the right where useful (Aesthetic: one thing for every setting, drawn with the world's own shaders so it reacts exactly as the world does; Models: the item being edited; HUD: a mock screen). Search bar across all tabs. Each setting has a reset arrow; each tab has Reset tab. Changes apply live, no Save button; in a world the background isn't blurred, so the world behind shows the change too. Every setting has a Neutral option that leaves vanilla unchanged; sliders show a tick where vanilla is. Changed settings get a small purple dot. Tooltips after 400 ms. Narrow columns put each label above its control, so no label is ever cut. Settings whose feature arrives in a later milestone are greyed with "Arrives in M8" (D-37).

**Storage and codes:** `.crystal/config.json`, versioned; only settings that differ from CC's default are written, so a better default in a new version reaches everyone who never touched it. Values read back are clamped to the setting. Export copies a `CO1.` code (deflated JSON, base64url) to the clipboard; Import replaces every setting with the code's, except keys, which belong to the keyboard (D-37).

**General**

| Setting | Default |
| --- | --- |
| Toggle hotkey | RShift |
| Start in crystal mode | remember last state (or always on / always off) |
| Load selected kit hotkey | unbound (moved here from vanilla Controls, D-37) |
| Custom world server RAM | 1.5 GB |
| Pre-warm Custom worlds on select | on |
| Simulated ping | 0 ms (0 to 150; practice worlds only, half each way, D-38) |
| Auto-reconnect delay / attempts | 5 s / 5 (the delay doubles each try, at most a minute; D-41) |
| Restore default kits | a button: brings back deleted default kits; kits you changed stay as they are (moved here from the Kits screen, D-37) |

**Aesthetic** (preview: one thing for every setting: colourful ground and wool; obsidian with a crystal, an anchor and glowstone for the accents; a zombie that greys; a player with your skin for the rim light; every always-colour item dropped next to dirt, which greys; an inventory strip for Dark GUIs and Refill highlight)

| Setting | Default |
| --- | --- |
| Accent: crystals + obsidian | purple |
| Accent: anchors + glowstone | orange |
| Player rim light | on, subtle |
| Dark GUIs | on |
| Refill highlight | on: in any inventory screen, watched items get a soft coloured background, wherever they are (D-40) |
| Highlight colour | red (red / orange / purple / white); greyed while Refill highlight is off |
| Items to watch | totem (also offered: pearl, crystal, obsidian, anchor, glowstone, golden apple, XP bottle) |

Always in full colour when dropped in the world, not a setting (D-40): totem, crystal, obsidian, anchor, glowstone, pearl, golden apple, sword, mace, elytra, potion, XP bottle, every armour piece, shield, axe, pickaxe, firework rocket.

**Models:** see Visuals and models.

**Render**

Two groups (D-73): **World** at the top, moved here from Aesthetic, then **Effects**. The tab has the Aesthetic preview too (sky, ground and wool; no inventory strip).

| Setting | Options | Default |
| --- | --- | --- |
| Desaturation (World) | on / off (D-36) | on |
| World saturation (World) | 0 to 100% (100% = vanilla) | 25% |
| Tint (World) | cool / neutral / warm | neutral |
| Explosion particles | neutral / reduced / off | neutral |
| Own explosion flash | neutral / off | off (the big puff within 5 blocks of you, D-37) |
| Totem pop particles | neutral / reduced / off | neutral |
| Hurt camera shake | neutral / reduced / off | neutral |
| Fire overlay height | neutral / low / off | neutral |

**Combat**

On everywhere, remote servers included. Each optimizer only shows on your screen what the server is about to do anyway; the server stays in control and corrects mistakes. Only fast crystal is treated as a cheat risk (D-03, D-35).

| Setting | Default | Does | Like |
| --- | --- | --- | --- |
| Crystal optimizer | on | a hit crystal disappears at once, when the hit can break it; back after 1.5 s if the server never confirms | Marlow's Crystal Optimizer |
| Anchor optimizer | on | a blown anchor shows spent at once and a block placed on it replaces it; inside vanilla's own block prediction. Off in Delve practice worlds | Hero's Anchor Optimizer |
| Totem optimizer | on | a popped totem leaves your hand at once; swap hands with a totem shows at once | Totem Optimizer |
| Pearl optimizer | on | a thrown pearl shows at once, replaced by the server's | Pearl Optimizer |
| Food optimizer | on | eating stops on the exact tick it finishes | Optimal Eat / Consumable Optimizer |
| Fast crystal | off, with a red line always shown under it: "Many servers ban this. Using it can get you banned." | no wait between crystal uses | FastCrystal |

Servers can switch any of them off: CrystalCore's `disabled-optimizers` (sent in the welcome whatever the protocol version), and FastCrystal's own opt-out channel for fast crystal.

**HUD:** drill HUD position and size only, dragged in a live preview with snapping to the centre line and the top and bottom edges. The pill always stays fully on screen and slides in from the nearer edge.

## Visuals and models

The world is low-saturation; players and the crystal PvP items (the always-colour list under Aesthetic) stay in full colour, accent blocks get their accent colour. Mobs, boats and everything else are desaturated with the world. All models are procedural, with no uploads.

**Desaturation**

A Crystal Options switch (D-36). Each pixel is greyed exactly once, where it is drawn, with no full-screen pass (D-34):

- **Terrain:** Sodium's terrain shaders are patched with the grade and a short list of accent sprites. The vertex shader finds which accent block a face belongs to by its place in the block atlas, once per vertex; accent blocks (obsidian, anchors, glowstone) get their accent colour and face style; all other terrain is greyed there. Terrain never goes through anything else.
- **Everything else in the world** (mobs, boats, particles, sky, clouds, block entities): vanilla's own world shaders, through one extra field in the fog uniform block that carries the grade.
- **Players, crystals, pearls, the always-colour dropped items, the hand:** drawn in a second step with fog buffers that carry no grade. GUI items never grey.
- The fog colour is greyed at its source, so sky, fog and the clear colour agree.
- With an Iris shaderpack active, CC's grading switches off.
- Cost: not measurable (whole-frame GPU time on vs off within run-to-run noise, D-34).
- Players: full saturation plus a subtle rim light, only when actually visible (no outlines through walls). Subtle and Strong are soft white edges where a surface turns away from you.
- Defaults: 25% world saturation, crystals + obsidian purple, anchors + glowstone orange, totems and pearls in their own colours.
- Crystals use CC's models in every world, Delve worlds included; the live server's spinning cube stays a server-side look (D-17).

**Sodium dependency.** The terrain patch depends on Sodium's internal shader source, so Sodium is a hard dependency with a pinned range (`>=0.8.14 <0.9`). The patch matches Sodium's shader by text; if Sodium changes it, the patch is skipped, terrain stays vanilla and a one-line notice says accent colours are off. It never crashes.

**M0 spike result.** The saturation patch works on Sodium 0.8.14 (terrain and water desaturate; sky, clouds and fog colour are untouched and belong to the post pass). Cost, timed on the GPU around Sodium's terrain draws (AMD Radeon integrated graphics, 1080p, render distance 12, same camera, all chunks built): patched 2.10 ± 0.02 ms per frame, unpatched 2.13 ± 0.03 ms. No measurable cost. Whole-frame FPS was unusable for this comparison: it swung 20–170 fps from chunk loading alone.

**Procedural models**

Every model is a mesh generator in code; a preset is just a set of parameters, so switching crystal models is instant.

End Crystal, default Pebble: a rounded cube with a smaller rounded cube inside, counter-rotating slowly, glowing core.

- Shape: corner radius (sharp cube to near-sphere), size
- Layers: 1 to 3 nested shells
- Shell style: solid, frosted glass, edges only
- Colour: single colour or a two-colour gradient
- Glow: core intensity, pulse speed
- Motion: spin speed, spin axis, bob height
- Height: how high it floats above its block (−0.5 to +1 block, default 0); Custom only, like every other slider (D-40). The hitbox never moves
- Shell opacity: 10 to 100%, how see-through the frosted and edges shells are (presets: 40%, Shard 15%); a solid shell is always solid (D-74)
- Core (D-74): shape (sphere, cube, octahedron, none), size (50 to 200%), colour (the crystal's own, or a named colour), brightness (from 30% up it whitens and grows a little, below 30% it dims), pulse amount (0% steady), core spin (default 160%, against the shell). Pulse speed moved to the core page
- Ring (D-74): a solid 3D tube now, not a flat glow; 1 to 3 rings, each at its own angle, with size, thickness, tilt (0 to 90°), spin and colour. The ring itself stays part of the crystal model (Halo has one); its look is set apart from the presets

| Preset | Look |
| --- | --- |
| Pebble (default) | rounded cube, core inside |
| Orb | maximum radius, one shell, strong glow |
| Prism | sharp corners, frosted glass, slow rotation |
| Shard | octahedron, edges only |
| Halo | Pebble with a flat ring |
| Vanilla | the original |

Every core and opacity setting is part of the crystal model, like the ones above: changing one while a preset is picked starts a Custom crystal from that preset.

**Extras (D-74)**, on any CC crystal, preset or Custom, all off by default and capped per crystal:

| Extra | Look |
| --- | --- |
| Sparkles | 2 to 12 small lights twinkling around the crystal (at most 12) |
| Halo | a glowing circle around the crystal that always faces you |
| Base glow | a glowing ring on the block under the crystal |
| Orbs | 0 to 3 small glowing balls circling it |
| Light beam | a thin beam straight up, 2 to 16 blocks |
| Shatter | an exploding crystal breaks into 14 glowing shards in the crystal accent colour (0.9 s), in place of the big explosion puff. Block particles, sound and damage stay vanilla's; with explosion particles off there's nothing. CC matches the explosion's centre against where crystals were drawn in the last second, so a crystal that was never on screen still makes the puff |

**Other items**

- Respawn Anchor: charge shown as 4 orange pips on the top face. In Delve worlds the Delve charge texture is drawn instead (D-17). Options (D-74), with the pips model: pip style (squares, the default; dots; bars along the four edges; a ring of four arcs; the number 0 to 4, turned in quarter turns to read the right way up from where you stand), pip colour (the anchor accent or a named colour), pips on the four sides (a row of four small squares near the top, lit from the left), the top glowing brighter with each charge, a pulse when full, and the sides and bottom taking the block face style like obsidian (dimmer than plain accent).
- Obsidian / Glowstone: full cubes with a face style (flat, soft bevel, subtle grid; default bevel). Bevel is shading only, never geometry, drawn in the terrain shader.
- Totem: pop animation styles (vanilla, short flash, ring wave; default flash) plus length, which applies to flash and ring.
- Pearl: small glowing sphere with optional trail (default on).

Rules enforced in code: hitboxes never change, blocks stay opaque and full-size.

**Models screen** (the Models tab): item list on the left, rotatable live 3D preview in the middle, parameters on the right, preset bar at the top. The crystal has four pages under the presets (D-74): Crystal (shape, size, layers, shell, opacity, colours, glow), Core, Movement (spin, axis, bob, height) and Extras (ring and its look, then the extras); each button is as wide as its name needs. Moving a crystal slider while a preset is chosen starts a Custom crystal from that preset; the lit preset button is always the one in use, so a Custom crystal lights none, and a clicked button never keeps a border that looks like "selected". While a preset is picked the sliders show that preset's values. The Vanilla crystal and pearl previews are Minecraft's own models. Every change is instant, block faces included (no chunk rebuild, no resource reload). The preview draws blocks with the terrain shader's own maths and the crystal with the world's own renderer, so it shows what the world will.

**Dark GUIs:** vanilla's container textures and widget sprites are drawn through a shader that maps vanilla's light greys onto CC's dark palette and leaves coloured pixels alone; container titles turn light; a hovered widget's edge turns accent purple. No texture is replaced, so resource packs keep working (D-39).

## Bundled mods

CC bundles only invisible optimization mods; everything visible comes from the user's own mods folder. Optimization mods stay loaded in both modes, so the crystal mode toggle never needs a restart.

**Client (the optimization pack, D-61):** Sodium, Lithium (practice worlds run on the integrated server), FerriteCore, ImmediatelyFast, EntityCulling, MoreCulling with Cloth Config (the settings library it needs), BadOptimizations, Krypton, and Mod Menu (only so CC's Mods screen can open other mods' settings). About 7.7 MB. ModernFix has no 1.21.11 build and is left out. Pinned per Minecraft version in `client/src/main/resources/crystal/modpack-<version>.json` by `python -I tools/pin_modpack.py --mc <version>`; each jar carries only its own, as `crystal/modpack.json` (D-69). The 26.3 pack has the same ten mods, 7.2 MB (Modrinth version, file, size, sha512, and the mod id read from the jar; it fails if a mod needs anything outside the pack, which is how Cloth Config was found).

**Server (Custom worlds):** SimpleWarps, copied from CC's plugin cache into each new Custom world, toggleable in Create world, Advanced.

**Install and fast restart**

CC is one jar in `mods/`. Fabric picks the mod set before any mod runs, so CC can't add or drop a mod in the launch that's already running. Instead:

1. CC's `preLaunch` hook runs after Fabric picked the mods but before Minecraft starts. No window exists yet.
2. It compares `mods/` with what it should be: missing optimization mods are downloaded from Modrinth (pinned versions, hash-checked, avoids redistribution license issues); a pack mod Fabric would refuse next to the player's mods (it refuses one of them, one of them refuses it, or it needs something that isn't there in a version it accepts) isn't downloaded, and the Mods screen says why, "Replaced by X" when X does its job (as built in stage 3, D-63; the capability map planned here became the mods' own rules).
3. If anything changed, CC starts a new game process with the same launch command and the first process waits for it. If nothing changed (every launch after the first), there is no restart.

**As built (M9 stage 1, D-61):**

- **Sodium is optional for Fabric**: CC "recommends" it instead of depending on it, because Fabric checks dependencies before any mod runs, so a hard dependency would stop the very launch that's meant to download it. CC's Sodium mixins apply only with the Sodium version they are written for: 0.8.14 to below 0.9 on 1.21.11, 0.9.3 to below 0.10 on 26.3 (`CrystalMixinPlugin`, `SodiumCompat`); without it the game starts and terrain stays vanilla. The Sodium mixins are only listed when that Sodium is there, because Mixin applies a listed mixin without asking first, and one whose target class is missing stops the game (D-72).
- **What gets downloaded** (`boot/ModSync`): every pack mod the game didn't load. A pack mod the player already has, in any file or version, is theirs and left alone (two copies would stop Fabric); OptiFine (OptiFabric) means no Sodium (stage 3 replaced this one special case with Fabric's own rules, D-63). Each file is checked against its pinned sha512 before it goes into `mods/`. Offline or a failed download: the game starts without it and the next launch tries again; the whole setup gives up after 2 minutes.
- **The setup window** (`boot/SetupWindow`, Edo's call): "Setting up Dodo's Crystal Client", "Downloading Sodium (1 of 9)", a purple progress bar, CC's colours, on top for the few seconds it's up. It lives in the first process, which never opens Minecraft's window, and closes before the restart. Not on macOS (AWT can't run beside the game's first thread there) or headless: the download goes on without it.
- **CC remembers its files** in `.crystal/modpack-state.json`. A file the player deleted or renamed counts as turned off and is never downloaded again (the Mods screen, stage 2, turns it back on).
- **Updates**: when a pin moves, the new file replaces CC's old one. Windows won't delete a mod jar the game has open, so the new file waits as `<file>.crystal-next` (Fabric ignores it) and a tiny helper started as the game exits (`FileSwapHelper`, JDK classes only, from CC's jar) deletes the old one and renames the new one; the next launch records it.
- **Mod Menu, when CC adds it**, gets a `config/modmenu.json` with its title and pause menu buttons and its update checker off (Off = no trace: no new buttons, nothing sent to Modrinth). A player's own Mod Menu and its config are left alone.
- **Dev runs** get their mods from Gradle and skip all of this (`-Dcrystal.modSync=true` turns it on).
- **Self test** `python -I tools/setup_test.py` (14 checks, Loom's launcher-like production run with CC and Fabric API only, six launches of one fresh folder, `client/run-setup/`): the first launch with the player's own FerriteCore downloads the other 9, draws the setup window and restarts once, and the title screen has every pack mod loaded and no Mod Menu button; the second launch downloads nothing and doesn't restart; Sodium deleted by the player stays gone and the game starts without its patches; an old record with the pinned file is fixed without a download; an update while the old jar is open keeps one copy, the helper swaps it in once the game closes, and the next launch records it. Measured: about 25 s of downloads on Edo's connection, then the 4 s restart.

**Measured (M0, dev launcher, Edo's PC):** a restart adds 3.8–3.9 s. That is the same time the first launch needs to reach the same point (3.7–4.4 s): the cost is one more Fabric startup; CC's own part is ~130 ms. The restart can only get faster as fast as Fabric's own startup does.

The first process stays alive as a thin wrapper: launchers watch it, so it shares its console with the new process and exits with its exit code. If the launcher kills the wrapper, the game exits with it. The new process is always started through Fabric's own entry point, so launcher wrappers that read their launch script from stdin (Prism) aren't re-entered. Launch arguments, which include the session token, go through an argfile in `.crystal/tmp/` that only the user can read and that the new process deletes as soon as it starts.

Known incompatibilities (e.g. OptiFine + Sodium) are blocked with a clear message.

**Mods screen (replaces Mod Menu)**

- Categories: Performance (bundled) and Yours (everything in mods/).
- Each mod: toggle, short description, badge (Bundled, Replaced by X, Incompatible), click opens its config (Mod Menu API compatible).
- Toggling here uses the same fast restart, shown as a Restart now banner. Turning off a performance mod asks once.

**As built (M9 stage 2, D-62):**

- **Where:** the Mods button in the crystal title screen's set (it said "Not built yet"). With crystal mode off it doesn't exist (Off = no trace).
- **Three sections:** Performance (the pack's mods, badged **Bundled** when CC downloaded it or **Your own copy** when the player added it), Your mods (CC itself, locked, then everything else in `mods/`), and **Libraries** (Fabric API, Mod Menu, mods with Mod Menu's "library" badge such as Cloth Config, language adapters such as Fabric Language Kotlin, and a fixed list of well-known libraries: Architectury, YACL, owo, GeckoLib, MidnightLib and others; D-73), folded shut until clicked or searched. A search box filters by name, id and description. Pack mods are described in CC's own words (the pack's "job" line); the others use their own description.
- **Each row:** the mod's icon from its jar (a letter tile if it has none), name, version, badge, description, a **gear** (a 13 x 13 pixel-art icon since D-73) and a **switch**. The gear opens the mod's settings through Mod Menu, Sodium's own settings screen (it doesn't go through Mod Menu), or Crystal Options for CC; greyed when there are none or the mod is off. CC and Fabric API have a lock instead of a switch ("Every Fabric mod needs it"); a mod the launcher added from outside `mods/` is locked too.
- **Off means `.jar.disabled`** (the usual convention, so other launchers agree). A mod the game is running can't be renamed while it runs on Windows, so turning it off is written to `.crystal/mods-pending.json` and the exit helper (`FileSwap`/`FileSwapHelper`, from stage 1) renames it once the game has closed. A file the game hasn't loaded is renamed at once. If the helper couldn't do it (the game was killed), the next launch does it before Minecraft starts and restarts once (`ModToggles.leftovers`).
- **Pack mods** go into CC's "off" list when switched off, so CC doesn't download them again, and out of it when switched on. One whose file is gone **downloads at once** when switched on ("Downloading Krypton..."), not at the next start: a mod that needs it would make Fabric refuse to start the game before CC could download it.
- **Dependencies:** switching off a mod others need asks first and switches those off too ("These need Cloth Config, so they turn off too: More Culling."). Switching on a mod that needs one that's off offers to switch both on. If what it needs isn't in `mods/` at all, it says so and stays off. The first performance mod switched off says once what it costs ("you may get fewer FPS").
- **The banner** counts the changes ("4 changes apply when the game restarts") with **Restart now** (Edo's call). Restart now closes the game and the exit helper, once the renames are done, starts it again with the same launch command, so the restarted game runs on its own: the launcher sees the game close (its log still goes to `logs/`). The relaunch argfile holds the session token: it is owner-only, the new game deletes it as it starts, the helper deletes it if the game dies before that, and any left over two minutes go at the next start. **Done** keeps the changes for the next time the game starts.
- **Not built in this stage:** the "Replaced by X" and "Incompatible" badges: stage 3 below.
- **A limit Fabric sets:** a player's own mod that needs a pack mod CC hasn't downloaded yet (a first launch) stops Fabric with its "missing dependency" error before CC runs. CC can't get around that; the player installs the dependency like with any mod.
- **Self test** `python -I tools/mods_test.py` (51 checks, 43 of them in the game; Loom's launcher-like run with CC and Fabric API, `client/run-mods/`, plus "Test Mod", a jar that needs Krypton, added after the first launch): sections, locks, badges, gears (More Culling through Mod Menu, Sodium, CC); Krypton off (the warning, Test Mod with it), Sodium off and on again, Cloth Config off (More Culling with it); Restart now, and the game the helper starts has them all off and renamed with no downloads; switched back on (each bringing what it needs), Restart now, all loaded; Krypton off with Done and quit, renamed at exit; its file deleted, switched on: downloaded at once; Restart now, loaded; no argfiles left.

**As built (M9 stage 3, D-63):**

- **The check is Fabric's own.** Fabric refuses to start the game, before any mod runs, if a mod "breaks" another that's there (in the versions its range covers) or "depends" on one that isn't there in a version it accepts. CC can't do anything once that happens, so it checks first (`boot/ModClash`), reading the version ranges with Fabric's own parser. The pin tool saves each pack mod's rules in `modpack.json` (its jar version, the ids it provides, the libraries inside its jar, what it needs, what it refuses, and which of those do its job: for Sodium, VulkanMod, Embeddium, Canvas and OptiFabric).
- **Before downloading** (ModSync, every start): a pack mod Fabric would refuse next to the mods in the game isn't downloaded, and the reason is kept in `modpack-state.json` ("blocked"). A refused mod drops out and the rest are checked again, so a mod that needs it (More Culling needs Cloth Config) is held back too. Once the other mod is gone, the next start downloads it as usual.
- **The badges** (Edo's wording), on a mod that is off: **Replaced by VulkanMod** (the other mod does its job), **Doesn't work with OptiFabric** (any other clash), **Needs a newer Iris** / **Needs a newer Fabric API** (the other mod is too old for it), **Needs Cloth Config** (a pack mod waiting for one that's off). Red outline; the tooltip says what to do.
- **Switching on a mod that clashes asks** (Edo's call): "VulkanMod can't run with Sodium. Turn Sodium off?", and both switch, with any mod that needs the one going off. When the one going off is running, the one going on waits as `.jar.disabled` and goes on after it in the exit helper's list (the renames run in order and stop at the first that fails, here and at the next start): if the game were killed in between, both would be on and Fabric would refuse to start. A pack mod with no file downloads at once as before, under its `.disabled` name in that case.
- **Locked** with the reason as the tooltip when nothing on the screen can fix it: the other mod is too old, what it needs isn't in `mods/`, or the other mod can't be switched off (the launcher added it).
- **Version-aware**: switching on checks versions too, not only that a needed mod is there.
- **What the stage 1 pack got wrong** (found by this check): Lithium refuses OptiFabric but was downloaded next to it; Sodium refuses Fabric API before 0.140.0, and an older Fabric API from the launcher or the player was left in place. Either stopped Fabric on every launch, with no way for CC to step in.
- **A limit Fabric sets**, as before: a clash the player adds after CC installed a pack mod (VulkanMod dropped into `mods/` next to CC's Sodium) stops Fabric before CC runs. Fabric's own error names both mods; the player removes one.
- **Self tests:** `ModClashTest` (12 unit tests on the real pinned pack: a fresh game takes all of it; VulkanMod replaces only Sodium; OptiFabric replaces Sodium and blocks Lithium; Iris 1.10.0 and Fabric API 0.139 need newer; a refused Cloth Config holds back More Culling; ranges read like Fabric). `python -I tools/setup_test.py` (20 checks, nine launches): with a VulkanMod stand-in Sodium isn't downloaded and the Mods screen shows "Replaced by VulkanMod" with a free switch; with Bobby 5.2.0 (Sodium refuses it before 5.2.4) "Needs a newer Bobby", locked; with both gone Sodium downloads. (An empty "Iris" stand-in crashed the game: ImmediatelyFast hooks into any mod called iris.) `python -I tools/mods_test.py` (60 checks, 52 in the game, seven games): a VulkanMod stand-in shows "Doesn't work with Sodium", switching it on asks to turn Sodium off and queues VulkanMod after Sodium's rename; after Restart now VulkanMod runs and Sodium shows "Replaced by VulkanMod"; switching Sodium back on asks the reverse; Restart now, Sodium back.

## Tech architecture

One Gradle monorepo, Java 21, MC 1.21.11, Mojang mappings. The riskiest piece is the Sodium terrain shader, so it gets prototyped first.

**Versions (M10, D-68):** the client is built with **Stonecutter** 0.10: `client/src/` is shared by every Minecraft version, and the differences are marked in the code with comments (`//? if >=26.1 {` ... `//?}`) that Stonecutter switches on or off per version. Each version is a Gradle project, `client/versions/<version>/`, with its own `gradle.properties` (Fabric API, Sodium, the Minecraft range in fabric.mod.json) and its own jar, `dodos-crystal-client-<cc version>+<mc version>.jar`. Every client task names its version: `./gradlew :client:1.21.11:runClient`. `client/stonecutter.gradle` says which version `client/src/` is written for right now. **loom-back-compat** 0.4.3 picks Loom per version (Loom 1.19.4: `fabric-loom-remap` with Mojang mappings below 26.1, `fabric-loom` on 26.1+, where the game ships unobfuscated). Gradle itself runs on Java 25 (Stonecutter 0.10 and Loom 1.18+ need it; `gradle/gradle-daemon-jvm.properties`, Gradle downloads Eclipse Adoptium 25 once); each version compiles with its own Java (21 for 1.21.x, 25 for 26.x). Game folders: `client/run`, `run-setup`, `run-mods`, `run-prod` for 1.21.11, the same names with `-<version>` for the others. The title screen's version splash leaves out the `+<mc version>` part. protocol and CrystalCore stay single projects.

**Repo**

```
crystal/
  protocol/          pure Java, no MC dependency: Bridge message types + codec
  client/            Fabric mod (Dodo's Crystal Client), includes drills and rules
  core/              CrystalCore (Paper plugin for Custom worlds and remote servers)
```

protocol is bundled into both client and core. SimpleWarps stays in its own repo and is pulled in as a jar.

**Client packages (dev.ranastudios.crystal)**

- boot: FastRestart
- mode: CrystalMode (state, toggle, persistence)
- ui: screens + ui/anim/Spring
- practice: WorldManager, WorldMeta, custom (ServerProcess, PaperRuntime, PortAllocator)
- drills: DrillManager, one class per preset, Dummy, ArenaReset, FakePlayer (AI Combat)
- rules: Vanilla, Delve
- bridge: BridgeClient
- kits: KitStore, Kit, ShareCode
- mp: ServerStore (the list, pure data), PingStats, Servers (pinging, icons, playtime), Reconnect
- render: PanoramaPass, grade (Grade, ShaderPatch, Keep on 26.x), model (CrystalModel, CrystalRenderer, PearlRenderer), preview (PreviewRenderer, PreviewTextures), AnchorPips, TotemPop, RenderTweaks, compat/sodium
- combat: Combat (the optimizers and server opt-outs)
- mods: ModrinthFetcher, CapabilityMap
- config: CrystalConfig (Gson, versioned, only non-defaults written), Settings (every setting), Opt
- dev: Autopilot (dev-only self test, off unless `-Dcrystal.autopilot=true`)
- mixin

**Key mixins:** TitleScreen (button sets + animation), CubeMap (panorama pass), GameMenuScreen (Kits / Drill), OptionsScreen (purple button), MinecraftClient.setScreen (redirect Multiplayer and Mods to CC screens in crystal mode), EndCrystalRenderer and ThrownItemRenderer (models), Sodium ShaderLoader + DefaultShaderInterface (terrain grade and accents), ShaderManager (vanilla shader grade), FogRenderer (the grade field), LevelRenderer (keep-colour step), GuiGraphics (dark GUIs), Connection (simulated ping), MultiPlayerGameMode and Minecraft (optimizers).

**Bridge**

Custom payload channel crystal:bridge over the existing game connection. Used on Custom worlds and on any remote server with CrystalCore, with no extra port or auth; normal practice worlds call the drill code directly. Server lifecycle does not use the Bridge: ready = polling the server list ping, stop = stop on stdin.

The client registers the channel per connection and only in crystal mode, and sends hello only when the server announced the channel.

Handshake: hello{protocol, clientVersion} answered by welcome{coreVersion, features\[\]}. Mismatched protocol versions get a welcome with no features: the client disables them instead of crashing. One welcome per join; repeated hellos are ignored. JSON payloads; malformed or unknown messages are ignored.

The client says hello as soon as it joins but registers the channel a moment later, and Paper drops plugin messages to a player who hasn't registered it yet: CrystalCore holds the welcome until the registration arrives. The welcome's features: `kit.load` (the player has crystal.kit.load and the server allows at least one rule set), `kit.delve` (the server allows Delve kits).

After the handshake the messages are kit.load{items, refill} and its answer kit.result{ok, reason}. Drill HUD and results talk to the drill code directly inside the client.

Kit items are Minecraft's ItemStack JSON, one string per slot (D-27); a full default kit is under 8 KB. Slots: 0–8 hotbar, 9–35 inventory, 36–39 boots to helmet, 40 offhand. Vanilla caps client-to-server custom payloads at 32 767 bytes, so a kit must fit in one message; the codec refuses anything larger. The Crystal Ready badge appears after the first join (from welcome) and is cached per server.

**Custom world runtime**

- Paper downloaded from the PaperMC API, hash-checked, cached in .crystal/runtime/.
- One-time Accept Minecraft EULA dialog before the first Custom world.
- ProcessBuilder with the client's own java.home, -Xmx from settings, --nogui, world folder as working directory.
- Process I/O on its own threads; Bridge messages dispatched with client.execute(). The render thread is never blocked.

**Rendering**

- Title panorama: own pipeline (vanilla vertex shader, CC fragment shader) swapped in only while crystal mode is not fully off.
- Entities, items, sky, particles: vanilla's world shaders with the fog block's grade field; keep-colour things drawn in a second step with ungraded fog buffers (D-34). On 26.x the field and the grading functions go into `minecraft:fog.glsl`, and keep-colour things are submitted with twin render types whose draws swap to the ungraded fog buffer (D-69).
- Terrain: Sodium terrain fragment shader patch with saturation uniform and per-quad accent flag. Depends on Sodium internals. On Sodium 0.9 (26.3) the values arrive in CC's own uniform block, `CrystalTerrain`, added to Sodium's terrain pipelines (D-69).
- Block faces: in the terrain shader from the position inside the sprite; switching is instant.
- Crystal models: entity render, instant switching.

**Milestones**

| Milestone | Contents |
| --- | --- |
| M0 | monorepo, protocol, toggle + title animation, Sodium terrain spike, fast restart prototype, CrystalCore hello/welcome |
| M1 | world manager, world list/create/edit, pins, import/export, Recycle Bin delete, drill framework on the integrated server, Esc menu, practice-world saving (sync writes off) |
| M2 | Delve rules on the integrated server, Delve anchor textures, the live-rules sync script and match test (D-14) |
| M3 | Obi Cycle, drill HUD, results screen, damage protection for drills, click counting |
| M4 | Kits (store, screen, editor, share codes, default kits, Delve kits from live, Replace/Refill, world kits, CrystalCore validation, local Paper end-to-end test) |
| M5 | Crystal Options, desaturation, every procedural model (crystal, anchor, blocks, totem pop, pearl), combat optimizers, Render settings, simulated ping, dark GUIs, refill highlight, HUD placement |
| M6 | multiplayer list (folders, tags, pins, card, ping graph, reconnect) |
| M7 | the drills and AI Combat, in four stages, each played by Edo before the next (D-47): 1. the dummy + Freeplay; 2. Anchor Drill + Safe Anchor; 3. Refill, D-Tap, Hit-Crystal; 4. AI Combat (v1.5 with tiers, D-56 to D-58). **Closed** (D-59): Stage D's dodging and chasing and Stage E's tier tuning dropped |
| M8 | in stages, each played by Edo: 1. Custom worlds, Minecraft CPVP only (Paper runtime, CrystalCore, online mode, plugins screen and library, SimpleWarps, D-59). **Closed** (D-60): stage 2, Invite Friends, dropped |
| M9 | in stages, each played by Edo: 1. the optimization pack on first launch, Sodium optional, the setup window (D-61); 2. the Mods screen (D-62); 3. clashes and the Replaced by / Doesn't work with / Needs a newer badges (D-63); then polish |
| M10 | the ports, one codebase (Stonecutter), every feature on every version, in stages, each played by Edo (D-68): 0. the multi-version build with 1.21.11 only; 1. Minecraft 26.3 (Java 25, Sodium 0.9, Paper 26.3), built (D-69), self tests run (D-72), Edo's play next; 2. Minecraft 1.21.5 (menus drawn the pre-1.21.6 way, Sodium 0.6, Paper's alpha builds) |

**Top risks:** Sodium terrain shader (pinned range, graceful fallback), the AI bot (v1.5 must give a bad HT3 a real fight), the fast-restart wrapper across launchers (tested in the dev launcher and Loom's launcher-like run; Edo's own launcher next), Delve rules drifting from the live server (guarded by the match test from M2), Minecraft 26.3 itself crashing at startup on some graphics drivers, with or without CC (D-72).

## Changelog

**v0.36 (Dec 14, 2026)**

- Released as **0.9.3** (0.9.2 skipped, Edo's pick): one jar for 1.21.11 and one for 26.3; CrystalCore unchanged, still 0.9.1.
- Refill removed; **Crosshair Placement** in its place (D-77): frozen on a platform with an empty inventory, click inside rings on a wall with any mouse key; the rings shrink as you get faster; score = 85 × accuracy × efficiency plus a size bonus up to 15; both rulesets. Refill worlds open as Freeplay.
- Safe Anchor (D-78): a 32×32 platform; any block anywhere, at any time; several anchors at once; every block placed is useful, never a miss. The rebuild after a blast still clears everything within 7 blocks.

**v0.35 (Dec 1, 2026)**

- The first public release is 0.9.1, not 0.1.0 or 1.0.0: everything is in for 1.21.11, but 26.3 hasn't been played and 1.21.5 isn't built, so 1.0.0 waits for the end of M10 (D-76).
- CCC is in release builds, not only dev ones (D-76).
- The screen swipe takes 310 ms instead of 260, and the title page push settles one tick later (stiffness 250, damping 32) (D-76).

**v0.34 (Dec 1, 2026)**

- The AI Combat bot finds its way to the player (D-75): it walks, jumps up blocks, drops down, bridges gaps and towers up with obsidian, and throws a pearl only when no way on foot gets it closer. It replaces the old rule that it towers only when 2+ blocks below.
- Obi Cycle score: top speed 10 actions per second instead of 13, on a gentler 0.6 curve (D-75).

**v0.33 (Dec 1, 2026)**

- Crystal and anchor options (D-74): the crystal's settings in four pages (Crystal, Core, Movement, Extras); shell opacity; core shape, size, colour, brightness, pulse amount and spin; a 3D ring, 1 to 3 of them, with size, thickness, tilt, spin and colour; sparkles, halo, base glow, orbs, a light beam and Shatter; anchor pip styles (squares, dots, bars, ring, number), pip colour, side pips, a top that glows with the charge, a pulse when full and the obsidian face style. The Models preview's billboards (the soft glow, halo, sparkles) now face the screen; before, the soft glow didn't show there.

**v0.32 (Dec 1, 2026)**

- Menu polish (D-73): the crystal title is pushed in from below like a new page, panorama included, with a logo that fills the space above the buttons and a splash scaled to match; CC's own loading screens; screens swipe sideways and pop-ups rise; the Esc menu's Options becomes Mods with an Options gear, and Mod Menu's button is gone; Essential hidden on every screen in crystal mode (no flash when leaving Options); the results card grows to fit its stats; a pixel-art gear in the Mods screen; language adapters and well-known libraries under Libraries; Desaturation, saturation and tint moved to Render; "Restore default kits" named properly.
- Leaving a practice world returns to the Practice list even when no disconnect event comes (it didn't with Edo's mods); `prodPracticeTest` runs the Practice self test with Edo's mods.

**v0.31 (Nov 30, 2026)**

- M10 stage 1's self tests run on 26.3 and 1.21.11 (D-72). Fixed on the way: a first 26.3 launch without Sodium crashed (CC's Sodium mixins are now listed only with Sodium there); players, items and the hand were greyed on 26.3 (the game re-sets the fog right before each draw, so CC now swaps the game's own fog around it). Every self test passes on both versions except AI Combat's "never idle" check now and then (the bot can't get round blocks, D-71) and, on 26.3, the launcher-like tests when Minecraft 26.3 itself crashes at startup: plain 26.3 with no mods and no Fabric crashes about 4 times in 10 on Edo's PC, most likely the graphics driver.
- Out of crystals and anchors, the AI Combat bot sets off what's already down, then walks in and uses the sword (D-71); `tools/ai_situations.py` counts it (41,472 situations, 17 outcomes).

**v0.30 (Nov 30, 2026)**

- Crystal mode's title screen shows only Practice, Multiplayer, Mods, the crystal button, Options and Quit (D-70): Accessibility slides out with the vanilla set, the version and copyright lines fade out in place.

**v0.29 (Nov 30, 2026)**

- M10 stage 1, Minecraft 26.3, built (D-69): keep colour through twin render types, the world grade in `minecraft:fog.glsl`, Sodium 0.9 terrain through CC's `CrystalTerrain` uniform block, 26.x copies of CC's GUI shaders, game rules set when a new practice world first starts, SDL3 file dialogs, the optimization pack pinned per version, Paper matching the game's version, and `-PmixinAudit` for porting. Checked: both versions compile, the mixin audit is clean, the title screen in both modes, the terrain grade in a world.

**v0.28 (Nov 23, 2026)**

- MIT licence, "Copyright (c) 2026 Rana Studios", in the repo and inside both jars; the mod's metadata, Mod Menu and CrystalCore credit Edo1811 and link the GitHub repo (D-67).
- M10, the ports to Minecraft 26.3 and 1.21.5 (D-68): one codebase with Stonecutter, one jar per version, every feature on every version; 26.3 first, then 1.21.5; Custom worlds on 1.21.5 use Paper's alpha builds. Stage 0 done: the build is multi-version (1.21.11 only so far), Gradle runs on Java 25, Loom 1.19.4 through loom-back-compat, client tasks and the Python self tests name their version (`:client:1.21.11:...`, `--mc`).

**v0.27 (Nov 23, 2026)**

- The title logo is pixel art (D-66): Anton drawn 256 pixels wide with no smoothing, so it matches Minecraft's blocky style instead of looking like a smooth picture pasted on top.

**v0.26 (Nov 23, 2026)**

- M9 polish, part 1 (D-65): crystal mode's title screen shows "Dodo's Crystal Client" (Anton, purple, high resolution) instead of Minecraft's logo and "v0.1.0" as the yellow splash, both fading with the crystal mode switch; the crystal button and the client's icon are pixel art of the Pebble, CC's first custom crystal (a rounded cube on its corner with a bright sphere inside), the icon centred on its tile (the old one sat off centre).
- CC will be published on Modrinth (D-65).

**v0.25 (Nov 23, 2026)**

- Renamed Dodo's Crystal Client (D-64): the name in the Mods screen and Mod Menu, the setup window, tooltips, Custom world files, CrystalCore's texts, the jar (`dodos-crystal-client-<version>.jar`), the name sent to Modrinth and Paper, and the GitHub repository (`Rana-Studios/dodos-crystal-client`). CC, crystal mode, Crystal Options, CrystalCore, the mod id `crystal` and the `.crystal/` folder stay.

**v0.24 (Nov 22, 2026)**

- M9 stage 3 (D-63): CC checks Fabric's own rules (versions, needs, refusals) before downloading a pack mod and before switching one on; badges Replaced by X, Doesn't work with X, Needs a newer X, Needs X; switching on a mod that clashes asks to turn the other off and switches both, in an order a killed game can't break; the OptiFabric special case is gone. Found on the way: the stage 1 pack could stop Fabric with OptiFabric (Lithium) or an old Fabric API (Sodium).

**v0.23 (Nov 22, 2026)**

- M9 stage 2 (D-62): the Mods screen: Performance, Your mods, Libraries (folded); icons, badges, a gear for each mod's settings (Mod Menu, Sodium, CC), switches that rename to `.jar.disabled`, dependencies handled both ways, a Restart now banner that starts the game again through the exit helper.
- M9 stage 1 (D-61): the optimization pack (9 mods plus Cloth Config, ModernFix dropped: no 1.21.11 build) downloads from Modrinth on first launch with a "Setting up Crystal Client: Downloading [mod]" window, then one fast restart; Sodium is optional for Fabric; Mod Menu is in the pack, its own buttons off.

- M8 closed after stage 1: Invite Friends dropped; the Esc menu keeps vanilla's Open to LAN; the "Friends can join" row and `friendsAllowed` are gone; Custom worlds stay bound to 127.0.0.1 (D-60).
- Custom worlds as built: Delete, Duplicate and Export stop a running server first; the Plugins screen has cards from `plugin.yml`, hover arrows and a bin (D-59).
- The temporary Fight Recorder deleted: module, self test, analysis script (D-60).
- Next: M9, bundled mods, the Mods screen, polish.

**v0.22 (Nov 22, 2026)**

- M7 closed; tiers ship as they are; Stage D dodging and chasing and Stage E tuning dropped (D-59).
- M8 stage 1 planned: Custom worlds Minecraft CPVP only (Delve CPVP links to delvepvp.mc.ranastudios.dev), online mode, a Plugins screen with a shared library, SimpleWarps from Edo's repo; Custom worlds live in `.crystal/worlds/` like any world (D-59).

**v0.21 (Nov 21, 2026)**

- AI Combat v1.5 Stage B built (D-58): the engine with Edo's fight script on top (refill, disengage, lit anchors, opener, midgame, endgame; rethinks every tick; never idle), written out in `docs/ai-combat-fight-script.md` with every situation listed by `tools/ai_situations.py`; CCC built (winner headline, Bot B its own player).
- Results screen: stats one per row when a label doesn't fit. Create screen: the settings column scrolls; Friends allowed greyed until M8 (D-58).

**v0.20 (Nov 21, 2026)**

- AI Combat v1.5 rules from Edo's recorded fights (D-57): no elytra, mace, spear or crossbow; glowstone cover only at HT4 and above with the player over 4 blocks away (replaces D-55's no cover); Edo's totem refill; anchors set off with a totem or an empty hand, never in the same tick as charging; the ground digs; mending only after a disengage; the HT4 reference numbers.
- CCC (Computer Crystal Championship), a dev-only preset where two bots fight, replaces Stand Still in the preset list; built in Stage B (D-57).

**v0.19 (Nov 21, 2026)**

- AI Combat v1.5 planned (D-56): an engine that scores every move by damage, held to human limits (actions a second, reaction, turn speed, reach, mistakes, techniques, what it can see); tiers LT5 to HT1 plus Custom; pearls; stages A to E. The "crystals only in the air" rule is dropped. No v2 planned.
- Fight Recorder built as a temporary separate mod (D-56): Minecraft CPVP fights only, no names, local files, analysis script.

**v0.18 (Nov 21, 2026)**

- AI Combat bot redesigned after Edo played it (D-55): the kit in a real inventory; strafe, KB hit, obsidian only when none is there, crystals only while the player is in the air, an anchor on a player standing still; never a spot that hurts it more than the player; totems swapped from the hotbar a reaction time after a pop and refilled from the inventory when safe; golden apple under 8 hearts; a reaction time setting (0.2 to 0.4 s).

**v0.17 (Nov 19, 2026)**

- M7 stage 4 as built: AI Combat v1 (the player's kit, crystals at a set speed 1 to 6 a second, re-totems in 0.25 s, its own crystals hurt it; whoever dies first loses; WIN or LOSS in place of a score; D-54). M7 is complete.

**v0.16 (Nov 18, 2026)**

- M7 stage 3 as built: Refill (a double pop 0.2 s apart at a random moment 0.5 to 1.5 s after the refill is done, one in three with a third pop 0.4 s later, refill off-hand and hotbar, ends when out of totems or dead, Minecraft CPVP only; D-52), D-Tap and Hit-Crystal (tries start with a hit that sends the dummy up and end when it lands; the D-Tap dummy wears double blast; the dummy stays where it lands; ground cleaned once 16 blocks behind; D-53). Refill, D-Tap and Hit-Crystal worlds are flat mushroom fields like Freeplay.

**v0.15 (Nov 18, 2026)**

- M7 stage 2 as built: Anchor Drill (a stone ledge you place on from below, stone down to the bottom of the world, the whole arena one layer lower after every anchor) and Safe Anchor (16×16 obsidian, place anywhere); scored on anchors per second; safe = under 1 heart after armour; no target, no distance rule; charges follow the world's rules (D-51).

**v0.14 (Nov 17, 2026)**

- M7 split into M7 (drills, AI Combat v1, four stages), M8 (Custom worlds, Invite Friends) and M9 (bundled mods, Mods screen, polish); "Arrives in M7" labels for those move to M8 (D-47).
- Scores only for drills with a clear good run; Freeplay has live numbers, no score, no end and no countdown (D-48).
- The dummy: never walks, stays where knockback leaves it, head follows the player, CC skin, no name tag, Tier Test kit, back 2 s after dying (D-49).
- Freeplay: endless flat mushroom fields; Take damage setting, a death restarts the drill (D-50).
- M7 stage 1 as built: the dummy and Freeplay.

**v0.13 (Nov 17, 2026)**

- Folders never go inside folders; right-click a folder to rename or delete it; deleting moves its servers to the top (D-44).
- The MOTD has its own two lines at vanilla's width; tags moved next to the name (D-44).
- Tags are chips in the edit screen; tooltips, a help line and a clearer empty list for new players (D-44).
- A new ping graph: current ping, smooth line with fill, average line (D-44).

**v0.12 (Nov 17, 2026)**

- M6 as built: CC's server list with folders, tags, pins, sorting, the server card, the ping graph and auto-reconnect (D-41 to D-43).
- Vanilla's list is copied in once and never written (D-42).
- Only visible servers are pinged, every 10 s, spread out; the hovered one every 2 s (D-42).
- Auto-reconnect only after a lost connection, told apart from a kick without reading the message (D-41).

**v0.11 (Nov 17, 2026)**

- The Aesthetic preview has one thing for every setting and draws with the world's own shaders (D-40).
- Highlighted items is no longer a setting: 17 crystal PvP items always keep their colour (D-40).
- Refill highlight colours the items you refill (soft background, watched items, colour) instead of outlining missing kit slots (D-40).
- Preset buttons always show the crystal in use; Vanilla crystal and pearl previews are true vanilla; the grid shows in the Blocks preview; Fast crystal warns that many servers ban it.

**v0.10 (Nov 17, 2026)**

- M5 as built: Crystal Options with search, live previews, codes and HUD placement; everything in Visuals and models (D-34 to D-39).
- Desaturation is a Crystal Options switch (D-36), drawn per draw instead of by a mask buffer and post shader; no measurable cost (D-34).
- Block face styles switch instantly (terrain shader) instead of rebuilding chunks.
- Combat optimizers defined from the Modrinth mods that do each job; Crystal optimizer is its own switch; servers can switch any of them off (D-35).
- Simulated ping built (D-38); dark GUIs recolour vanilla's greys while drawing (D-39).
- Small calls: later-milestone settings greyed, Load selected kit key moved into Crystal Options, codes never carry keys, Restore default kits moved to Crystal Options, General (D-37).

**v0.9 (Nov 16, 2026)**

- One selected kit per ruleset, used everywhere (drill resets, hotkey); per-world kits removed (D-31).
- Edo's layouts for every default kit and the layout rule behind them (D-32).
- Kits screen stays open on click; SELECTED tag; Edit and ⋯ on hovered cards; status line explains the screen; Kits button needs no world.
- No placing, using, hitting or breaking during the countdown; the arena resets at "go" (D-33).
- Arena resets only touch blocks that are wrong, so the floor never vanishes under the player.
- Fix: the M4 editor saved a marker into every item that removed its stack size (pearls stopped stacking; servers refused the kit). Saving no longer writes it, and kit files that have it are repaired on read.

**v0.8 (Nov 16, 2026)**

- M4 as built: Kits screen, editor, share codes, loading, world kits, CrystalCore validation (D-25 to D-30).
- Delve kits follow the live server's kit rules instead of "Delve layouts" of the vanilla kits (D-25).
- Kit items travel as Minecraft's item JSON instead of Paper's NBT bytes; custom names dropped from the allowlist (D-27).
- Bridge: CrystalCore holds the welcome until the client registers the channel (found by the first real Paper test).
- Restore defaults is on the Kits screen until Crystal Options exists (M5).

**v0.7 (Nov 16, 2026)**

- Obi Cycle score: top speed 13 actions per second instead of 20, on a 0.75 curve (D-24). A real 4.3 actions per second run scored 19 (Bad) under v0.6.

**v0.6 (Nov 16, 2026)**

- M3 as built: Obi Cycle rules (cycle, misses, protection, items, settings, score), drill HUD and results screen details, sounds (D-18 to D-23).
- Rank thresholds are shared by every drill; each drill's score formula sets the difficulty.

**v0.5 (Nov 16, 2026)**

- Delve table corrected against the plugin code: exact armour shares, and enchantments, Resistance, Absorption and shields doing nothing; melee scaled by charge with a 20% floor and 0.4 for non-swords; a pop wiping Regeneration and Fire Resistance; anchors stacking to 16; how anchors detonate.
- Dead live settings confirmed (three, not two) (D-10).
- How CC applies Delve: cause mapping, saved anchor charges, both hands on anchors.
- Live-rules sync script and match test (D-15); drill dummies must be fake players (D-16); Delve anchor textures, CC crystal models everywhere (D-17).

**v0.4 (Nov 16, 2026)**

- M1 as built: practice world list, create/edit, import/export, Recycle Bin delete, drill framework, Esc menu, back to the Practice list after leaving.
- Delve ruleset written down from the live server (D-10), with the two settings that don't do what they read.
- New M2 "Delve rules"; old M2–M6 are now M3–M7 (D-14).
- Arenas built from code (D-11); final style for practice screens (D-12); delete to the Recycle Bin (D-13).
- crystal.json: `settings`, `playtimeMs`, `bestScore` and `recentScores` (last 10, for the results sparkline) replace `playtime` and `bestScores`; `friendsAllowed` added.
- Splash text stays in full colour in crystal mode (D-08, resolved).

**v0.3 (Nov 16, 2026)**

- Crystal button replaces the language button in both modes; off mode keeps it as the one visible trace (D-08, resolved).
- Practice worlds save with sync chunk writes off (D-09).

**v0.2 (Nov 16, 2026)**

- Install: single jar plus fast restart before the window opens (D-01).
- Kits on remote servers: CrystalCore validates every item against vanilla limits and server rules (D-02).
- Combat optimizers on everywhere; only fast crystal flagged (D-03).
- Invite Friends: LAN only (D-04).
- Desaturation: only players and highlighted items keep colour; terrain desaturated once in the Sodium shader, not again in the post pass (D-05).
- EXCrystal: 4 pearl stacks in the inventory, not 6 (the kit didn't fit). Enchantments and potions for all kits added (D-06).
- Spring damping 30 → 35 (D-07).
- Title screen: Options and Quit stay still; crystal button only in crystal mode (D-08, open question). Accessibility and the version and copyright lines leave in crystal mode (D-70).
- Rank ranges include their lower bound.
- AI Combat difficulty presets moved to v2.
- Bridge: payload cap, channel only in crystal mode, one welcome per join.
- Sodium hard dependency with pinned range and fallback.
