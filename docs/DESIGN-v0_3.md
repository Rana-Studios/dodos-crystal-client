# Crystal Client — Design Doc v0.3

Nov 16, 2026 · Edoardo Buccilli

v0.3 = v0.2 plus the crystal button in both modes and faster practice-world
saves (Nov 16). Every change is listed in the changelog at the end and
reasoned in `DECISIONS.md`.

## Overview

Crystal Client (CC) is a Fabric client for crystal PvP that looks like plain vanilla until crystal mode is switched on. With crystal mode on it becomes a full practice platform: drill worlds that run as normal singleplayer worlds, native kits, an upgraded server list and a low-saturation look where everything crystal-related stands out.

- **Target:** Minecraft 1.21.11, Fabric, Java 21, Mojang mappings
- **Two modes:** crystal mode off = no trace of CC; crystal mode on = the full CC experience
- **Main pieces:** Practice, Kits, drill HUD + results, Multiplayer, Crystal Options, visuals/models, bundled optimization mods
- **Server side:** drills run inside the client on the singleplayer server. Only Custom worlds run as a local Paper server with CrystalCore, which also handles kit loading on remote servers
- **Install:** one jar in `mods/`. Mod set changes use a fast restart before the window opens (see Bundled mods)

## Crystal mode toggle

Crystal mode is switched with the crystal button or the RShift hotkey (rebindable). The crystal button replaces the language button on the title screen in both modes; language settings stay reachable in Options → Language. Both only work on the title screen.

**Animation**

- Off to on: the vanilla buttons slide up and fade out, the Crystal menu (Practice / Multiplayer / Mods) slides in from below; the panorama blurs slightly and fades to grayscale.
- The bottom row (Options, Quit, Accessibility) and the copyright line are in both modes and stay still.
- On to off: the exact reverse.
- Spring: stiffness 300, damping 35 (just past critical): no bounce, settles in ~490 ms. Damping 30 overshot by 0.4%.
- Driven by frame delta time, not ticks; a frame hitch longer than 100 ms counts as 100 ms. Interruptible: the hotkey mid-animation reverses from the current position. Buttons ignore clicks while moving.
- Both button sets render in the vanilla title screen with a y offset, so there is no screen switch and no flicker. Any button another mod adds to the title screen belongs to the vanilla set.
- Panorama: CC's own panorama shader does the blur (16-tap disk on the cube map, ~4 px at 1080p) and the grayscale in one pass, both following the spring. With crystal mode fully off the vanilla panorama shader is used untouched.
- Toggling is instant with no resource reload, because all visual changes happen at render level.

**Off = no trace of CC.** CC only hides; turning it back on restores everything. Crystal mode never touches vanilla files. With crystal mode off, CC does not register the `crystal:bridge` channel, so servers can't see it either. The one exception is the crystal button on the title screen (D-08): without it, new players have no visible way in.

| Area | On | Off |
| --- | --- | --- |
| Title screen | Practice / Multiplayer / Mods + shared bottom row, crystal button | vanilla, crystal button instead of the language button |
| Worlds | .crystal/worlds | vanilla saves/ |
| Server list | .crystal/servers.json | vanilla servers.dat |
| Esc menu | Kits / Drill / Invite Friends | Feedback / Bugs / LAN |
| Options | + Crystal Options | vanilla |
| Aesthetic, dark GUIs | on | off |
| Crystal keybinds | active | removed from the Controls list |
| `crystal:bridge` channel | registered, hello sent to CrystalCore servers | not registered |

The toggle hotkey is not a vanilla keybind: it lives in CC's own config and is rebound in Crystal Options, so it never appears in Controls.

**Startup:** CC remembers the last state in `.crystal/mode.json`. New installs start with crystal mode off.

## Practice

Every practice world is a normal singleplayer world; the drills run inside the client on Minecraft's integrated server. Only Custom worlds run as a local Paper server, so they can take any Paper plugin.

### Architecture

1. **Crystal Client (Fabric):** UI, world manager and the drills. Drill logic runs server-side on the integrated server: drill lifecycle (setup, countdown, running, results, reset), kits, arena reset, dummies, stats.
2. **Drills:** one class per preset inside the client, each with a settings schema that the Create world screen is generated from.
3. **CrystalCore (Paper plugin):** only for Custom worlds and remote servers: kit loading (with server-side validation) and the Bridge. No drill logic.

### World on disk

```
.crystal/
  mode.json                      crystal mode on/off, toggle key
  worlds/<worldId>/
    crystal.json                 name, ruleset, preset, created, lastPlayed, playtime, bestScores, pinned, order
    level.dat, region/, ...      normal singleplayer save
  custom/<worldId>/              Custom worlds only
    crystal.json
    server.properties
    plugins/                     CrystalCore + SimpleWarps + user plugins
    world/
  runtime/paper-1.21.11.jar      shared, only used by Custom worlds
  tmp/                           fast-restart argfiles, deleted within a second
```

A world is just a folder, so it can be exported as a .zip and shared.

### Loading

- **Normal worlds:** load like vanilla singleplayer: void world, small premade arenas, no spawn chunks. No ports, no extra process.
- **Pause:** opening the Esc menu pauses the game and freezes the drill timer.
- **Simulated ping:** client-side slider (0 to 150 ms) so practice feels like a real server.
- **Saving:** practice worlds turn Minecraft's sync chunk writes off (on by default on Windows: every chunk is flushed to disk one by one, which takes tens of seconds on a hard drive). Risk: a power cut or OS crash right after a save can lose the last seconds of that world; a game crash can't. Vanilla worlds keep the user's setting (D-09).

### Custom worlds (Paper)

- **Pre-warm:** start booting when a Custom world is selected in the list, not when Play is clicked (Paper takes 5 to 15 s to boot).
- **Fast boot:** void world, spawn chunks off, low view distance, about 1.5 GB -Xmx.
- **Ready:** the client polls the server list ping until it answers, then joins automatically.
- **Ports:** pick a free port, bind to 127.0.0.1 by default. Invite Friends rebinds to the LAN (see Invite Friends).
- **Shutdown:** on disconnect, save and stop via stdin; kill after a 10 s timeout. PID lock file per world cleans up orphaned servers on next launch; JVM shutdown hook as backup.

### Invite Friends

LAN only (same network). No tunnel or relay in v1.

- Normal worlds: vanilla Open to LAN.
- Custom worlds: the Paper server restarts bound to the LAN address instead of 127.0.0.1.
- Windows asks once to allow Java through the firewall the first time. The Invite Friends dialog says so before it happens, so the prompt isn't a surprise.

### Rulesets

The ruleset (Vanilla / Delve) is a property of the world, applied by the client's rules module; Custom worlds get the matching rules plugin (CrystalRules-Vanilla / CrystalRules-Delve). The Minecraft CPVP and Delve CPVP tabs filter the world list and set the default ruleset when creating a world. Drills do not care which ruleset is loaded.

### Presets

| Drill | What you do | Metrics |
| --- | --- | --- |
| Obi Cycle | obsidian, crystal, break, on a loop | cycles/s, misses, consistency |
| Freeplay | dummy with configurable armor, totems, movement | DPS, pops, time to kill |
| Anchor Drill | place, charge, detonate | time per anchor, misfires |
| Safe Anchor | anchor with glowstone cover | success %, self-damage |
| Refill | get popped twice, put a totem back in offhand and hotbar | refill time, wrong slots |
| D-Tap | hit a dummy up, place obsidian below it, double crystal | taps/s, misses |
| Hit-Crystal | like D-Tap with a free crystal count; combos over several obsidians while the dummy is airborne (T-Tap) | combo time, crystals per combo, success % |
| AI Combat | full fight against a bot | win/loss, pops, duration |
| Custom | Paper server world, no drill | none |

### AI Combat

- Custom-built fake player on the integrated server, so totems, armor, crystal damage and knockback behave like vanilla. The bot gets a kit like the player.
- **v1: Dummy+ only.** Moves, re-totems, places crystals at a fixed rate.
- **v2:** difficulty presets LT5 to HT1, each defining reaction time, CPS, crystal speed, aim smoothing, re-totem delay and pearl/anchor use; Custom opens the sliders. Behavior tree: approach, crystal/anchor in range, retreat and re-totem when low, pearl when in danger.

### UI

- **World list:** sorted by last played. Each card shows preset icon, last played, best score and playtime, with a pin button in its top-right corner. Pinned worlds sit at the top and can be dragged into any order.
- **Card actions:** Play, Edit, Kits (sets the world kit that loads on reset), Duplicate, Export, Open folder, Delete.
- **Create world:** Name, Ruleset, Preset (card grid), settings (generated from the drill's schema), Advanced (friends allowed; RAM, port and SimpleWarps toggle on Custom worlds only).

## Kits

Kits are a native CC feature, stored on the client.

**Where they show up**

- Esc menu: Give Feedback becomes **Kits**, Report Bugs becomes **Drill** (restart, settings), Open to LAN becomes **Invite Friends**.
- Hotkey: load last kit (unbound by default).

**Kits screen**

- Grid of cards, each with a mini inventory preview (hotbar, armor, offhand).
- Defaults: Tier Test, HT3+, EXCrystal, Meta Tier, SMP, Custom (empty). All can be edited and renamed.
- Left click loads the kit. Right click: Edit, Rename, Duplicate, Delete, Export, Reset (default kits only).
- A + card creates a new kit. Deleted default kits come back via Restore defaults in Crystal Options.

**Editing**

- Capture inventory: save the current inventory as the kit (fastest way to build the default kits in-game).
- Editor: inventory view plus a creative-style item picker for enchants and potions, drag-and-drop slots.
- Export as a share code.

**Loading**

- Replace (default): inventory, armor and offhand fully replaced.
- Refill (toggle): keeps the layout and only tops up.
- Drills can set a world kit that loads automatically on reset.

**Under the hood**

- Kits live in .crystal/kits/\*.json, shared across all worlds.
- In normal worlds the client gives the items directly. On Custom worlds and remote servers loading goes through the Bridge and CrystalCore; without CrystalCore or the crystal.kit.load permission the button is greyed out with a tooltip.

**Server-side validation (CrystalCore)**

The server never trusts the items a client sends: a modified client could otherwise send any item it likes. Every `kit.load` is checked before anything is given, and the whole kit is refused if one item fails:

1. **Vanilla-legal:** enchant levels at most the vanilla maximum; no two enchants that can't go together; stack sizes at most the item's max stack; potions only vanilla potion types; no item data beyond the allowlist (enchantments, potion contents, damage, custom name).
2. **Server rules:** the server config lists which kit rule sets it allows (TT, HT3+, EXCrystal, Meta Tier, SMP, or "any legal kit"). The kit must pass at least one allowed rule set.
3. **Permission and rate:** `crystal.kit.load` is required; one load per player per 3 s.

**Default kits**

All kits wear netherite armor with a totem in the offhand, except EXCrystal and SMP, which wear diamond. Stacks are full (pearls 16, everything else 64) unless a number is given. Totem counts include the offhand. Every kit fills exactly 36 slots + offhand (checked by script).

| Kit | Armor | Hotbar (slots 1 to 9) | Inventory | Totems |
| --- | --- | --- | --- | --- |
| TT | netherite | netherite sword, pearls, obsidian, crystals, gapples, anchors, glowstone, netherite axe, totem | mace, elytra, shield, cobblestone, 24 rockets, netherite pickaxe, 2× pearls, 2× crystals, 3× XP bottles, arrows, crossbow | 14 |
| HT3+ | netherite | netherite sword, pearls, obsidian, crystals, gapples, anchors, glowstone, crossbow, totem | 6× pearls, 2× strength, 2× speed, 5× XP bottles, 2× crystals, gapples, 2× glowstone, arrows | 8 |
| EXCrystal | diamond | diamond sword, pearls, obsidian, crystals, gapples, elytra, rockets, crossbow, totem | 2× wind charges, cobweb, 6× strength, 4× pearls, 2× crystals, obsidian, gapples, 2× rockets, arrows, shield | 8 |
| Meta Tier | netherite | netherite sword, pearls, obsidian, crystals, gapples, anchors, glowstone, netherite axe, totem | 3× pearls, 2× crystals, anchors, glowstone, 2× XP bottles | 20 |
| SMP | diamond | diamond sword, pearls, obsidian, crystals, 32 gapples, 32 anchors, glowstone, 2× totem | 6× pearls, 4× obsidian, 2× XP bottles | 18 |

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

## Drill HUD and results

CC adds no general HUD; outside drills the user's own mods handle that. Inside drills there is one HUD pill and a results screen.

**Drill HUD (top centre)**

- Small pill, e.g. time / accuracy / cycles per second. Each drill defines up to 3 or 4 fields in its schema.
- Updated at about 10 Hz.
- 3-2-1 countdown in the centre, then the pill slides in from the top.
- A value briefly flashes purple when it improves.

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

Each drill normalises its result to 0 to 100 and defines its own thresholds. Unreal should be genuinely rare.

**Stats:** score, accuracy, time, best combo, personal best comparison (or a NEW PB banner), sparkline of the last 10 runs.

**Buttons:** Try again (Space), Settings, Leave.

- Space only counts on a fresh key-down after the screen opens, so a held jump never triggers it.
- Input lock until the rank stamp lands (about 600 ms). A click skips the count-up.

## Multiplayer

Multiplayer v1 adds folders, tags, pins, a server card, a ping graph and auto-reconnect. The list is stored in .crystal/servers.json, separate from vanilla.

**Server list**

- Folders: collapsible, drag and drop, one level of nesting (e.g. CPvP, then EU / NA).
- Tags: chips under the server name with their own colours; clicking a tag filters the list.
- Pin: pinned servers sit at the top of their folder.
- Sort: last played by default; optional name, ping, player count.

**Server card (right click)**

- Header in the card's colour: name, IP, version, MOTD.
- Stats: your playtime, last joined, player count.
- Actions: Edit, Change colour, Tags, Pin, Move to folder, Copy IP, Delete.
- Colour: about 8 muted presets plus a custom picker; shown as an accent stripe on the list entry.

**Ping graph (hover)**

- Background ping every \~5 s while the list is open, keeping the last \~2 minutes.
- Hover shows a sparkline with avg / min / max / jitter.
- The ping number is coloured green (stable), orange (jittery) or red (bad).

**Auto-reconnect**

- Countdown on disconnect (5 s default) with Cancel and Reconnect now.
- Gives up after 5 attempts by default, with growing delays.
- Does not trigger when the kick reason contains banned or whitelist.
- Can be switched on or off per server from the server card.

## Crystal Options

Crystal Options opens from a purple button in the vanilla options, with the same slide-up animation.

**Layout:** tab sidebar on the left, content in the middle, live preview on the right where useful. Search bar across all tabs. Each setting has a reset arrow; each tab has Reset tab. Changes apply live, no Save button. Every setting has a Neutral option that leaves vanilla unchanged. Changed settings get a small purple dot. Tooltips after 400 ms. The whole config can be exported and imported as a share code.

**General**

| Setting | Default |
| --- | --- |
| Toggle hotkey | RShift |
| Start in crystal mode | remember last state |
| Load last kit hotkey | unbound |
| Custom world server RAM | 1.5 GB |
| Pre-warm Custom worlds on select | on |
| Simulated ping | 0 ms |
| Auto-reconnect delay / attempts | 5 s / 5 |

**Aesthetic** (preview: small rotating scene with arena, crystal, anchor, player)

| Setting | Default |
| --- | --- |
| World saturation | 25% |
| Tint | neutral (cool / neutral / warm) |
| Accent: crystals + obsidian | purple |
| Accent: anchors + glowstone | orange |
| Player rim light | on, subtle |
| Dark GUIs | on |
| Refill highlight | on, red |
| Highlighted items | totem, crystal, obsidian, anchor, glowstone, pearl, gapple |

**Models:** see Visuals and models.

**Render**

| Setting | Options | Default |
| --- | --- | --- |
| Explosion particles | neutral / reduced / off | neutral |
| Own explosion flash | neutral / off | off |
| Totem pop particles | neutral / reduced / off | neutral |
| Hurt camera shake | neutral / reduced / off | neutral |
| Fire overlay height | neutral / low / off | neutral |

**Combat**

On everywhere, remote servers included. Only fast crystal is treated as a cheat risk.

| Setting | Default |
| --- | --- |
| Anchor optimizer | on |
| Totem optimizer | on |
| Pearl optimizer | on |
| Food optimizer | on |
| Fast crystal | off, with a one-line warning that it may be flagged on some servers |

**HUD:** drill HUD position and size only, dragged in a live preview with snapping.

## Visuals and models

The world is low-saturation; players and highlighted items stay in full colour, accent blocks get their accent colour. Mobs, boats and everything else are desaturated with the world. All models are procedural, with no uploads.

**Desaturation**

Each pixel is desaturated exactly once:

- **Terrain:** Sodium's terrain fragment shader is patched with a saturation uniform plus a per-quad accent flag. Accent blocks (obsidian, anchors, glowstone) get their accent colour; all other terrain is desaturated there. Terrain never goes through the post shader.
- **Entities and items:** players, highlighted items and the hand are drawn into a mask buffer. A post shader desaturates every non-terrain pixel outside the mask (other entities, particles, sky).
- With an Iris shaderpack active, CC's pass switches off.
- Players: full saturation plus a subtle rim light, only when actually visible (no outlines through walls).
- Defaults: 25% world saturation, crystals + obsidian purple, anchors + glowstone orange, totems and pearls in their own colours.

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

| Preset | Look |
| --- | --- |
| Pebble (default) | rounded cube, core inside |
| Orb | maximum radius, one shell, strong glow |
| Prism | sharp corners, frosted glass, slow rotation |
| Shard | octahedron, edges only |
| Halo | Pebble with a flat ring |
| Vanilla | the original |

**Other items**

- Respawn Anchor: charge shown as 4 orange pips on the top face.
- Obsidian / Glowstone: full cubes with a face style (flat, soft bevel, subtle grid). Bevel is shading only, never geometry.
- Totem: pop animation styles (vanilla, short flash, ring wave) plus length.
- Pearl: small glowing sphere with optional trail.

Rules enforced in code: hitboxes never change, blocks stay opaque and full-size.

**Models screen:** item list on the left, rotatable live 3D preview in the middle, parameters on the right, preset bar at the top. Block model changes trigger a chunk rebuild (about 1 s), not a resource reload.

## Bundled mods

CC bundles only invisible optimization mods; everything visible comes from the user's own mods folder. Optimization mods stay loaded in both modes, so the crystal mode toggle never needs a restart.

**Client:** Sodium, EntityCulling, FerriteCore, ImmediatelyFast, ModernFix, MoreCulling, Krypton, BadOptimizations, Lithium (practice worlds run on the integrated server).

**Server (Custom worlds):** SimpleWarps, copied from CC's plugin cache into each new Custom world, toggleable in Create world, Advanced.

**Install and fast restart**

CC is one jar in `mods/`. Fabric picks the mod set before any mod runs, so CC can't add or drop a mod in the launch that's already running. Instead:

1. CC's `preLaunch` hook runs after Fabric picked the mods but before Minecraft starts. No window exists yet.
2. It compares `mods/` with what it should be: missing optimization mods are downloaded from Modrinth (pinned versions, hash-checked, avoids redistribution license issues); CC's copy of a mod is renamed to `.jar.disabled` when the user has another mod for the same job (capability map, e.g. render-engine, entity-culling: shown as Replaced by X).
3. If anything changed, CC starts a new game process with the same launch command and the first process waits for it. If nothing changed (every launch after the first), there is no restart.

**Measured (M0, dev launcher, Edo's PC):** a restart adds 3.8–3.9 s. That is the same time the first launch needs to reach the same point (3.7–4.4 s): the cost is one more Fabric startup; CC's own part is ~130 ms. The restart can only get faster as fast as Fabric's own startup does.

The first process stays alive as a thin wrapper: launchers watch it, so it shares its console with the new process and exits with its exit code. If the launcher kills the wrapper, the game exits with it. The new process is always started through Fabric's own entry point, so launcher wrappers that read their launch script from stdin (Prism) aren't re-entered. Launch arguments, which include the session token, go through an argfile in `.crystal/tmp/` that only the user can read and that the new process deletes as soon as it starts.

Known incompatibilities (e.g. OptiFine + Sodium) are blocked with a clear message.

**Mods screen (replaces Mod Menu)**

- Categories: Performance (bundled) and Yours (everything in mods/).
- Each mod: toggle, short description, badge (Bundled, Replaced by X, Incompatible), click opens its config (Mod Menu API compatible).
- Toggling here uses the same fast restart, shown as a Restart now banner. Turning off a performance mod asks once.

## Tech architecture

One Gradle monorepo, Java 21, MC 1.21.11, Mojang mappings. The riskiest piece is the Sodium terrain shader, so it gets prototyped first.

**Repo**

```
crystal/
  protocol/          pure Java, no MC dependency: Bridge message types + codec
  client/            Fabric mod (Crystal Client), includes drills and rules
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
- mp: ServerListStore, PingSampler, AutoReconnect
- render: PanoramaPass, DesatPass, MaskBuffer, models (RoundedCubeMesh), compat/sodium
- combat: optimizers
- mods: ModrinthFetcher, CapabilityMap
- config: CrystalConfig (Gson, versioned with migrations)
- dev: Autopilot (dev-only self test, off unless `-Dcrystal.autopilot=true`)
- mixin

**Key mixins:** TitleScreen (button sets + animation), CubeMap (panorama pass), GameMenuScreen (Kits / Drill / Invite), OptionsScreen (purple button), MinecraftClient.setScreen (redirect Multiplayer and Mods to CC screens in crystal mode), EndCrystalEntityRenderer (models), Sodium ShaderLoader + DefaultShaderInterface (terrain saturation).

**Bridge**

Custom payload channel crystal:bridge over the existing game connection. Used on Custom worlds and on any remote server with CrystalCore, with no extra port or auth; normal practice worlds call the drill code directly. Server lifecycle does not use the Bridge: ready = polling the server list ping, stop = stop on stdin.

The client registers the channel per connection and only in crystal mode, and sends hello only when the server announced the channel.

Handshake: hello{protocol, clientVersion} answered by welcome{coreVersion, features\[\]}. Mismatched protocol versions get a welcome with no features: the client disables them instead of crashing. One welcome per join; repeated hellos are ignored. JSON payloads; malformed or unknown messages are ignored.

After the handshake the only message is kit.load{items}. Drill HUD and results talk to the drill code directly inside the client.

Kit items use Paper's ItemStack#serializeAsBytes format (NBT + DataVersion), base64 in the JSON; the client writes the same via ItemStack.CODEC. Slots: 0–8 hotbar, 9–35 inventory, 36–39 boots to helmet, 40 offhand. Vanilla caps client-to-server custom payloads at 32 767 bytes, so a kit must fit in one message; the codec refuses anything larger. The Crystal Ready badge appears after the first join (from welcome) and is cached per server.

**Custom world runtime**

- Paper downloaded from the PaperMC API, hash-checked, cached in .crystal/runtime/.
- One-time Accept Minecraft EULA dialog before the first Custom world.
- ProcessBuilder with the client's own java.home, -Xmx from settings, --nogui, world folder as working directory.
- Process I/O on its own threads; Bridge messages dispatched with client.execute(). The render thread is never blocked.

**Rendering**

- Title panorama: own pipeline (vanilla vertex shader, CC fragment shader) swapped in only while crystal mode is not fully off.
- Entities, items, hand: mask buffer + post shader.
- Terrain: Sodium terrain fragment shader patch with saturation uniform and per-quad accent flag. Depends on Sodium internals.
- Block models: Fabric Rendering API; switching triggers a chunk rebuild.
- Crystal models: entity render, instant switching.

**Milestones**

| Milestone | Contents |
| --- | --- |
| M0 | monorepo, protocol, toggle + title animation, Sodium terrain spike, fast restart prototype, CrystalCore hello/welcome |
| M1 | world manager, world list/create, pins, drill framework on the integrated server, practice-world saving (sync writes off) |
| M2 | Obi Cycle, drill HUD, results screen |
| M3 | Kits (store, screen, editor, default kits, loading, CrystalCore validation) |
| M4 | desaturation, crystal models, Crystal Options |
| M5 | multiplayer list (folders, tags, pins, card, ping graph, reconnect) |
| M6 | remaining drills, AI Combat v1, Custom worlds (Paper runtime + CrystalCore), Invite Friends, mods bundling, polish |

**Top risks:** Sodium terrain shader (pinned range, graceful fallback), the AI bot, the fast-restart wrapper across launchers (only tested in the dev launcher so far).

## Changelog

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
- Title screen: shared bottom row stays still; crystal button only in crystal mode (D-08, open question).
- Rank ranges include their lower bound.
- AI Combat difficulty presets moved to v2.
- Bridge: payload cap, channel only in crystal mode, one welcome per join.
- Sodium hard dependency with pinned range and fallback.
