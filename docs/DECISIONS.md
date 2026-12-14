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

**Later:** what keeps its colour still holds; how it is drawn changed in M5 (D-34): no mask buffer or post shader.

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

**Checked in M2:** three live settings are dead. `totem-grace-ticks: 20` is read and then ignored with a warning. Anchor `damage-multiplier` only scales Minecraft's own anchor damage, which Delve never lets through. The whole `anchor.display` block belongs to a floating number that the charge textures replaced. Edo agreed to remove them from the live config in a separate delve-pvp-mc PR (merging it redeploys the server).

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

## D-15 — Live Delve rules are synced by a script, checked by a test (Nov 16, 2026)

**Decision:** every Delve number CC uses lives in `crystal/delve-rules.json`. `tools/sync_delve_rules.py` copies the live configs, the plugins' default configs, `DelveCombat.java`, `CrystalCombatPlugin.java` and the anchor textures from delve-pvp-mc into this repo; `DelveRulesMatchTest` fails when a CC number differs from them. Run the script at the start of every milestone.

**Why:** about half of Delve's numbers (damage, falloff, armour shares, swords, the pop) only exist in the plugin's code, not its config, so the test reads both. Downloading from GitHub during every build would make the build fail offline.

**Accepted weakness:** a live change is only noticed after the script runs, not the moment it happens. Checked by mutation: changing any of four numbers in delve-rules.json made the test fail.

## D-16 — Drill dummies are fake players (Nov 16, 2026)

**Decision:** any dummy a drill hits or blows up is a fake player, never a mob or armour stand.

**Why:** live Delve applies armour, melee and blast damage only when the victim is a player. A mob dummy in a Delve world would take vanilla damage, and the drill would train the wrong numbers.

## D-17 — Anchors use the live Delve texture; crystals use CC's models (Nov 16, 2026)

**Decision:** in Delve worlds every respawn anchor is drawn with the live server's charge texture (anchor_00 to anchor_16) on all six faces, copied from delve-pvp-mc's resource pack. Crystals use CC's own models in every world; the live server's spinning purple cube is not copied.

**Why:** the live server shows the charge by texture (GDD §12.4); a floating number would read differently from what players see on delvepvp. Edo chose CC's crystal models over Delve's cube.

## D-18 — Obi Cycle score: speed times accuracy (Nov 16, 2026)

**Decision:** score = 100 × min(1, actions per second ÷ 20) × accuracy, rounded; accuracy = steps ÷ clicks.

**Why:** Edo set "one action per tick is Unreal" (20 actions per second, about 6.7 cycles per second). A straight line from there keeps the score easy to read: 10 actions per second with no misses is 50. Unreal (95+) needs at least 19 actions per second without a single miss, so it stays rare. Edo approved the formula.

## D-19 — An Obi Cycle cycle places the obsidian every time (Nov 16, 2026)

**Decision:** one cycle is obsidian → crystal → break; the drill removes the obsidian when the crystal breaks.

**Why:** Edo's choice. A crystal's blast never breaks obsidian, so without the drill clearing it, "obsidian" would only be placed once.

## D-20 — A miss is any click that isn't a drill step (Nov 16, 2026)

**Decision:** CC counts real mouse presses (attack and use) while the drill runs; misses = presses − completed steps. Held-down repeats and hotbar keys aren't presses.

**Why:** Edo: "any click that isn't in the drill". Counting presses on the client is exact and catches clicks the server never hears about (swinging at air).

## D-21 — Obi Cycle: no damage, no knockback, no setting (Nov 16, 2026)

**Decision:** the drill's player is protected from all damage and knockback for the whole drill, in both rulesets. There is no setting to turn it off.

**Why:** your own crystals hurt; in Delve, with no invulnerability, they kill within seconds. Obi Cycle trains hands, not survival (Edo).

## D-22 — Drills hand out their own items until kits exist (Nov 16, 2026)

**Decision:** Obi Cycle puts obsidian in slot 1 and crystals in slot 2 and refills them every tick. When kits arrive (M4), a world kit can replace this.

**Why:** kits come after the first drill. Edo agreed.

## D-23 — Results sounds are Minecraft's own (Nov 16, 2026)

**Decision:** count-up and rank stamp use vanilla sounds (note block pling rising in pitch; one sound per rank).

**Why:** no sound work needed now; custom sounds can come with polish in M7. Edo agreed.

## D-24 — Obi Cycle score tops out at human speed (Nov 16, 2026)

**Decision:** score = 100 × min(1, actions per second ÷ 13)^0.75 × accuracy, rounded. Replaces D-18's formula (top speed 20, straight line); accuracy is unchanged.

**Why:** Edo's first real run, 4.3 actions per second at 89% accuracy, scored 19 (Bad) under D-18, and Edo felt it should be average. One action per tick (20 a second) is out of reach by hand; Edo: "10 aps is already insanely fast". With 20 as the top, every human run was squeezed into the bottom of the scale. 13 is just above the fastest hands (Edo's choice over 12, so Unreal stays hard: it needs 12.2 a second with no misses). The 0.75 curve (Edo's choice over a straight line) spreads the speeds people actually play at: the same run now scores 39 (Okay), 6 a second is Good, 10 a second is Great (82).

**Risk:** very fast clicking techniques (jitter, butterfly) may reach 12+ actions per second. Every extra click lowers accuracy, so spamming doesn't pay, but this is the number to raise if Unreal turns out too easy. Old scores aren't comparable: Edo's Obi Cycle history was wiped when this landed.

## D-25 — Delve kits follow the live server's kit rules (Nov 16, 2026)

**Decision:** Delve kits only hold Delve items, with totems and anchors to 16, no enchantments and no potions, exactly as the live server's `crystal-arena` plugin allows. One default Delve kit: live's starting kit. This replaces DESIGN v0.7's plan of "Delve layouts" of the five vanilla kits.

**Why:** the live server refuses pearls, rockets, XP bottles, crossbows, potions and enchantments in kits, so a shrunk Tier Test would be mostly illegal there, and D-10 says CC's Delve is whatever live runs. Edo chose this, and one default. Enchantments matter even though Delve ignores Protection: Efficiency still speeds up mining, so they are refused like live does. `DelveKitMatchTest` keeps CC's item list, stack sizes and default kit matched to live's code.

## D-26 — Your own Minecraft CPVP kits take anything (Nov 16, 2026)

**Decision:** in the Minecraft CPVP tab the editor lets any item, any enchantment (up to level 255) and any count up to 99 into a kit. Pasted share codes are only checked for size. Delve kits always follow D-25.

**Why:** Edo: "if it's your own custom kit everything can go in". It's the player's own practice. Servers still check every kit (CrystalCore), so this never reaches a server unchecked. Edo chose that Delve kits stay live-legal (option a), or the Delve tab would just be the Minecraft tab with other numbers.

## D-27 — Kit items travel as Minecraft's item JSON (Nov 16, 2026)

**Decision:** kits, share codes and kit.load all carry items as Minecraft's own ItemStack JSON. CrystalCore reads id, count, enchantments, potion and damage from it, checks them, and builds new items from those fields only. Custom names are not allowed in server kits.

**Why:** DESIGN v0.7 planned Paper's NBT bytes. Paper would then deserialise whatever bytes a client sent before checking them; reading a few known fields from JSON means unchecked data never becomes an item. One format everywhere lets the same rule code (in the protocol module, no Minecraft needed) run in CC, CrystalCore and the unit tests. Custom names were in the old allowlist, but they are text components that can carry click and hover events, and no kit needs them.

## D-28 — World kits load on drill reset; drills follow the kit (Nov 16, 2026)

**Decision:** a practice world's kit loads (Replace) on every drill reset. Obi Cycle refills obsidian and crystals in the kit's own slots. Loading a kit mid-drill doesn't restart the drill; the drill switches to the new kit's slots.

**Why:** Edo: train with your real hotbar (obsidian in slot 3, crystals in slot 4), and no restart on loading. The self test found that without "follow the new kit", Obi Cycle kept refilling the old kit's crystal slots and overwrote a totem of the new one.

## D-29 — Kits load in any world on this computer (Nov 16, 2026)

**Decision:** kits load in practice worlds and in any singleplayer world, survival without cheats included. On servers only through CrystalCore. Edo accepted Minecraft's EULA for CC's local Paper test server (`tools/kit_server_test.py`).

**Why:** Edo: "all worlds, anywhere". I recommended limiting it to worlds with cheats on (in survival the Kits button is free items); Edo's call. On someone else's server the client can't give itself items, so CrystalCore is the only way there.

## D-30 — Small M4 calls (Nov 16, 2026)

**Decision:** Restore defaults sits on the Kits screen (Crystal Options only arrives in M5). Practice worlds hide advancement and recipe pop-ups and advancement chat messages.

**Why:** the button needs a home now. Kits hand out netherite and elytras, so every fresh practice world would cover the drill HUD with "Cover Me in Debris".

## D-31 — One selected kit per ruleset, used everywhere (Nov 16, 2026)

**Decision:** each ruleset has one selected kit: Tier Test for Minecraft CPVP, the Delve kit for Delve, until the player picks another. It loads on every drill reset in every practice world of that ruleset and with the hotkey. Clicking a kit selects it (and loads it, in a world where it can load); loading a kit selects it. Per-world kits (D-28) are removed; Obi Cycle still refills the kit's own obsidian and crystal slots.

**Why:** Edo, after playing M4: per-world kits weren't accessible, the Kits button needed a world selected, and it wasn't clear which kit was in use. "Make TT always the default everywhere", "a kit is selected and used everywhere". Tier Test can't be the Delve default: it isn't a legal Delve kit (D-25).

## D-32 — Default kit layouts are Edo's (Nov 16, 2026)

**Decision:** the five Minecraft CPVP defaults use the layouts from Edo's screenshots, and every default follows their rule: pearls left, totems in a middle block, potions and XP right, refills in the bottom row under their hotbar column. Unedited default kits from M4 are replaced automatically.

**Why:** Edo: the M4 layouts (items in list order, totems filling the gaps) were ugly; "always choose this type of layout". Contents and totem counts are unchanged, so the rule sets (D-06) still pass.

## D-33 — Hands still during the countdown (Nov 16, 2026)

**Decision:** during the 3-2-1 the drill's player can't place, use, hit or break anything; the arena is reset again at "go".

**Why:** Edo found that placing blocks during the countdown broke the drill: obsidian placed on the spot before "go" stayed there, so the first step could never happen. Refusing on the client too means nothing flickers in and out; the reset at "go" is the safety net.

## D-34 — Desaturation is drawn per draw, not by a post shader (Nov 17, 2026)

**Decision:** the world is greyed where each thing is drawn, so every pixel is greyed exactly once (D-05 still holds; only how changes):

- **Terrain:** in Sodium's terrain shader, as before. Accent blocks are found by where their textures sit in the block atlas: the vertex shader checks each vertex against a short list of sprite rectangles once, so the fragment shader does no searching and Sodium's chunk data is untouched.
- **Everything else in the world** (mobs, particles, sky, clouds, block entities): in vanilla's own shaders. Every vanilla world shader includes `fog.glsl`, so the fog uniform block gets one more field (`CrystalGrade`) and those shaders run their result through it.
- **Players, crystals, pearls, highlighted dropped items, the hand:** drawn in a second step with CC's own "keep" fog buffers, which carry no grade. GUI items use vanilla's empty fog buffer, whose grade is 0.
- The fog colour is greyed at its source, so the sky, every shader's fog and the clear colour agree.

Block face styles (flat, bevel, grid) are drawn in the terrain shader from the position inside the sprite: switching is instant, with no chunk rebuild (the doc said about 1 s).

**Why:** the mask buffer and post shader of D-05 need full-screen copies and passes every frame. Measured on Edo's AMD integrated graphics at 1280×720 in a scene with terrain, mobs, crystals and a player, the whole frame's GPU time with desaturation on vs off differed by -0.10 to +0.22 ms across five runs, which is the run-to-run noise: no measurable cost (Pillar 2). It is also exact: the self test reads real pixels and finds the red wall at 0.25 of its colour with saturation 25%.

**Known limits, written down rather than hidden:** blocks not drawn by Sodium (falling blocks, moving pistons, block displays) are greyed but don't get accent colours. Another mod's entities with their own shaders (not including `fog.glsl`) are not greyed. With an Iris shaderpack active CC's grading is off, as the doc already said.

## D-35 — What each combat optimizer does (Nov 17, 2026)

**Decision:** each optimizer copies the most-used Modrinth mod for that job, and each only shows on your screen what the server is about to do anyway; the server stays in control and corrects mistakes.

| Optimizer | Default | Does | Like |
| --- | --- | --- | --- |
| Crystal | on | a hit crystal disappears at once (only when the hit can break it: not with Weakness and no damage); if the server never confirms, it comes back after 1.5 s | Marlow's Crystal Optimizer |
| Anchor | on | blowing up a charged anchor shows it spent at once, and a block placed on it goes straight into its place (like grass); runs inside vanilla's own block prediction, so a wrong guess is undone by the server | Hero's Anchor Optimizer |
| Totem | on | a popped totem leaves your hand at once; swap hands (F) with a totem shows at once | Totem Optimizer |
| Pearl | on | a thrown pearl flies on your screen at once, replaced by the server's pearl when it arrives | Pearl Optimizer |
| Food | on | eating stops on the exact tick it finishes instead of chewing until the server answers | Optimal Eat / Consumable Optimizer |
| Fast crystal | off, with a warning | no wait between crystal uses | FastCrystal |

Crystal optimizer is new as its own switch: before, "fast crystal" was the only crystal setting. Servers can switch any of them off: CrystalCore's `disabled-optimizers` list goes to the client in the welcome (sent whatever the protocol version, so a server's "no" never depends on versions), and CC honours FastCrystal's own opt-out channel (`fastcrystal:disable_fast_crystal`) for fast crystal.

**Why:** Edo: "look up on modrinth how the existing mods do". The doc listed the switches but never said what they do (found in the M5 audit). Marlow's removal-on-hit is allowed on the big tier-test servers, unlike FastCrystal's removed cooldowns, so it is safe to have on.

## D-36 — Desaturation is a Crystal Option (Nov 17, 2026)

**Decision:** Aesthetic tab: a Desaturation switch (on) and a World saturation slider (25%, 0 to 100, 100 = vanilla). The default stays 25% until Edo picks a value by eye.

**Why:** Edo, asked whether to tune the 25% default in a test build first: "add desaturation to a crystal option".

## D-37 — Small M5 calls (Nov 17, 2026)

**Decision:**

- Settings for features from later milestones (Custom world RAM, pre-warm, auto-reconnect) are shown greyed with "Arrives in M6/M7" and can't be changed yet, like the presets that aren't built.
- The Load selected kit key moves from vanilla Controls into Crystal Options, like the crystal mode key: CC adds nothing to the Controls list.
- Settings codes (`CO1.`) never carry keys: keys belong to the keyboard they were set on.
- Own explosion flash = the big white explosion puff when it goes off within 5 blocks of you (the client can't know who caused an explosion).
- Refill highlight = in any inventory screen, slots of your selected kit that are empty, hold something else, or hold fewer than the kit are outlined.
- Totem pop length applies to CC's flash and ring styles; vanilla's big totem keeps its own timing.
- Defaults the doc didn't give: totem pop Flash, block faces Bevel, pearl Sphere with trail, rim light Subtle.
- Restore default kits moves from the Kits screen to Crystal Options, General, as D-30 planned.
- The anchor optimizer is off in Delve practice worlds: Delve anchors follow Delve's rules, not vanilla's.

**Why:** each was unspecified or needed a home; all are small, and none changes a decision Edo made.

## D-38 — Simulated ping is built in M5 (Nov 17, 2026)

**Decision:** Crystal Options, General: in practice worlds, every packet between the client and its own integrated server waits half the set ping each way (0 to 150 ms). The delay is the same for every packet, so their order never changes, also when the setting is lowered mid-game. Servers are never affected.

**Why:** the setting was in the General table but no milestone built it (found in the M5 audit); it is small. Measured by the self test: at 150 ms a server move reaches the client after 89 ms (75 ms plus at most a tick), at 0 after 4 ms.

## D-39 — Dark GUIs recolour vanilla's greys while drawing (Nov 17, 2026)

**Decision:** in crystal mode with Dark GUIs on, vanilla's container textures and widget sprites (buttons, sliders, text fields, slots) are drawn through a shader that maps vanilla's light greys onto CC's dark palette and leaves every coloured pixel alone; container titles turn light. A hovered widget's white edge turns accent purple.

**Why:** "crystal mode never touches vanilla files" and toggling must be instant with no resource reload. Remapping only greys keeps furnace flames, arrows and every resource pack's colours intact.

## D-40 — After playing M5: every setting in the preview, fixed colour list, refill highlight by item (Nov 17, 2026)

**Decision:**

- The Aesthetic preview shows one thing for every setting and is drawn with the world's own shaders (through preview fog buffers that carry the grade), so it reacts exactly as the world does.
- Highlighted items is no longer a setting. When dropped in the world these always keep their colour: totem, crystal, obsidian, anchor, glowstone, pearl, golden apple, sword, mace, elytra, potion, XP bottle, every armour piece, shield, axe, pickaxe, firework rocket.
- Refill highlight now means: in any inventory screen, watched items get a soft coloured background wherever they are. Three settings: on/off, colour, and items to watch (totem by default; few is better, since with every item on nothing stands out).
- Crystal preset buttons always show the crystal in use; a changed crystal is Custom and lights none; a clicked button no longer keeps a focus border that looked like "selected". While a preset is picked, the sliders show its values. The Vanilla crystal and pearl previews are Minecraft's own models.
- Fast crystal shows "Many servers ban this. Using it can get you banned." under it, always.
- The crystal gets a Height setting (−0.5 to +1 block above where it floats now), Custom only like the other sliders; presets keep the default height.

**Why:** Edo, after playing M5: the preview "isn't really representing", there should be "one thing for every setting"; "everything on that list should be fully saturated without exception"; the refill highlight should be "a background on the item so that it's easier on the eye and you can move your mouse to it quicker, not where it's missing"; the preset buttons were "a bit weird" and Vanilla "isn't true vanilla".

## D-41 — Auto-reconnect only after a lost connection, told apart without reading the message (Nov 17, 2026)

**Decision:** auto-reconnect counts down only when the connection was lost or timed out after you had joined. Any disconnect the server sends on purpose (a kick, a ban, a whitelist or full-server refusal at login, "Server closed") never reconnects. The client tells them apart by whether a disconnect packet came from the server, not by reading the message. A first connect that fails never counts down. The delay doubles from the setting (5, 10, 20, 40, then 60 s at the defaults) and it stops after the set number of tries; a join starts the count over. Per server it can be switched off.

**Why:** the doc's rule ("not when the kick reason contains banned or whitelist") read the message, which changes with the game's language and with how each server words it, so a server saying "You are banned" in its own words would have been reconnected five times. Edo chose to never reconnect after a kick, including "Server closed" on a restart. Known consequence, written down: a server that restarts cleanly (sending "Server closed") is not reconnected to; a crash or a dropped connection is.

## D-42 — Vanilla's list copied once; only visible servers are pinged (Nov 17, 2026)

**Decision:** the first time CC's list opens, vanilla's servers are copied in once; vanilla's servers.dat is never written. Only servers the list shows are pinged, every 10 s and spread out, the hovered one every 2 s; nothing is pinged while the list is closed. The ping is red at 150 ms or with no answer, orange at 25 ms of jitter, green otherwise. delvepvp is not added to anyone's list by default.

**Why:** without the copy every new player would start with an empty list. Pinging every server every 5 s (the doc's first plan) is six pings a second with 30 servers, which some servers treat as a bot attack and which costs performance (Pillar 2). Edo agreed to both and chose not to pre-add delvepvp.

## D-43 — Small M6 calls (Nov 17, 2026)

**Decision:** tags are lower case, at most 16 characters and 6 per server, with a stable default colour per tag; deleting a folder moves what it held up a level and deleting a server asks first; the Crystal Ready badge shows when CrystalCore answered at the last join; colours are 8 muted presets plus any `#rrggbb`; resource pack choices made while playing are kept for that server; servers joined with Direct join reconnect too (there is no card to switch it off on); playtime and last joined are counted per server.

**Why:** each was unspecified; none changes a decision Edo made.

## D-44 — After playing M6: flat folders, MOTD at vanilla's width, a list that explains itself (Nov 17, 2026)

**Decision:**

- Folders never go inside folders. Folders made inside others by M6 move to the top when the list loads.
- Right-click a folder to rename or delete it. Deleting asks first; its servers move to the top of the list and are never deleted with it.
- The MOTD gets its own two lines, split at vanilla's width (270), so servers that centre or pad their MOTD for vanilla's list look right; tags, the player count and the ping move to the name's line.
- Tags are chips in the edit screen: type one and press Enter (a comma also works), click its × to remove it.
- Every list button has a tooltip; a line under the list says how it works; an empty list says what to do.
- The ping graph shows the current ping large, a smooth line with a soft fill, guide lines and a dashed average, with the numbers underneath.

**Why:** Edo, after playing M6: "i dont like folders. Do single nest only. And add a way to edit/delete them"; "the MOTD breaks because the width of the thing is different"; "the entire GUI is a little difficult for new people, like i didnt know if tags are separated by a comma or by what"; "the graph is visually a little ugly". He chose to move a deleted folder's servers to the top of the list.

## D-45 — Other mods' title buttons stay out of crystal mode; CC screens draw their own widgets (Nov 17, 2026)

**Decision:**

- Buttons other mods add to the title screen (Mod Menu's "Mods") belong to the vanilla set, as the design already said: shown in vanilla mode where that mod puts them, hidden in crystal mode. CC's "Mods (soon)" placeholder stays in crystal mode. CC sorts the buttons only after every mod has added its own (a later phase of Fabric's after-init event), so those mods never see CC's crystal buttons.
- CC's screens draw their widgets themselves instead of calling Minecraft's `Screen.render`.

**Why:** with Mod Menu installed, its button landed on top of Realms and stayed visible in crystal mode, because CC arranged the title before Mod Menu added it. Edo chose: "mod menu shall be opressed always in crystal mode but not in normal mode". Menu reskin mods (Barium Core) paint a full-screen background at the start of `Screen.render`; CC's server list drew its rows before that call, so they were covered and only the buttons showed. Drawing the widgets directly keeps any such mod from painting between CC's layers, on every CC screen.

## D-46 — Crystal mode hides all of Essential on the title; other mods' backgrounds turn grey (Nov 17, 2026)

**Decision:**

- In crystal mode, nothing of Essential shows on the title screen: its side buttons, the player model and its badges ("NEW", the unread-message count). Vanilla mode shows Essential as usual. This is D-45 applied to Essential, which draws its UI itself on an overlay layer, with helper buttons on the screen. Hiding the helpers (CC does, including any added after the screen opens) hid the buttons but not the badges, so CC also switches off Essential's layers below its pop-ups (BelowScreen up to AboveScreen) while the title is in crystal mode, and back on only what it switched off. Essential's pop-up boxes (Modal) and toasts (Notifications) keep working. Tested with Essential 1.3.10.8 and 1.5.0.1 (1.5 changed how layer priorities are named; CC reads both). When CC switches the layers off it logs them and how many badges each holds, to find a badge that still shows. It is done by name, without depending on Essential; if Essential renames these, CC leaves Essential alone.
- The crystal set (Practice, Multiplayer, Mods) starts where Singleplayer is, not at the highest button on the screen (Essential keeps a helper near the top).
- In crystal mode, any picture another mod draws over at least 90% of the screen while a menu is open (Barium Core's background) fades to grey with the crystal-mode switch, like the title panorama.

**Why:** with Essential installed, its badges floated on the crystal title, and Barium's background stayed in colour while the panorama behind it turned grey. Edo chose to hide Essential completely in crystal mode ("A"): crystal mode stays clean and normal mode is one switch away. Known limit: Essential's UI doesn't fade with the switch; it disappears when the switch is almost done, together with the vanilla buttons.

**Testing:** Essential can't run in the dev setup (it breaks when its code is converted to the dev setup's names), so `./gradlew :client:prodTitleTest` runs the game the way a launcher does, with the mod jars in `client/run-prod/extra-mods`, and logs every title widget's position and visibility in both modes.

## D-47 — M7 splits into M7, M8 and M9; M7 is built in four stages (Nov 17, 2026)

**Decision:** M7 = the drills and AI Combat v1. M8 = Custom worlds and Invite Friends. M9 = bundled mods, the Mods screen and polish. M7 is built in four stages, each played by Edo before the next: 1. the dummy and Freeplay; 2. Anchor Drill and Safe Anchor; 3. Refill, D-Tap and Hit-Crystal; 4. AI Combat v1.

**Why:** the old M7 held three unrelated risky areas (drills, a background server, downloading mods and restarting the game). Practice is what CC is for and builds on the drill framework, so it comes first. Custom worlds and Invite Friends both run a server in the background, so they go together. Freeplay comes first inside M7 because its dummy is what Refill, D-Tap, Hit-Crystal and the AI need. The trade-off: friends and Custom worlds wait two milestones longer. Edo agreed.

## D-48 — Scores only for drills with a clear good run (Nov 17, 2026)

**Decision:** Obi Cycle, Anchor Drill, Safe Anchor, Refill, D-Tap and Hit-Crystal end with the results screen (0–100 score, rank, personal best). Freeplay has no score, no end and no countdown: it shows live numbers and runs until the player restarts or leaves.

**Why:** a score for free play measures nothing, and a countdown only makes the player wait when there is nothing to time. Edo chose this ("second", "skip").

## D-49 — The dummy: still, head follows, CC skin, Tier Test kit (Nov 17, 2026)

**Decision:** the dummy never walks. Hits and blasts knock it back like a player, and it stays wherever it lands, however far; only Restart puts it back. Its head follows the player. It wears CC's own skin, shows no name tag, and wears the predefined Tier Test kit (netherite, enchanted as the kit is, but always single blast: Blast Protection IV on the leggings only, Protection IV on the boots). Dummy totems: infinite by default, or 0–64. It comes back 2 seconds after dying.

**Why:** Edo: "the dummy should stay still", "head follows", "cc skin", "use the predefined tt kit", yes to infinite-or-a-number totems, and after playing: hide the name tag, and where it ends up "depends on the knockback". The first build put it back on its spot as soon as it landed and, worse, took no knockback at all: Minecraft sends a hit player's push to that player's game and resets the server's motion, and the dummy has no game. Its stand-in connection now applies those pushes itself. Edo also asked for single blast "always". And it died "randomly" with infinite totems: the next totem went in a tick after a pop, so a second blow in the same tick (Delve has no hit protection) found the off-hand empty; it now goes in at once. The first version also put it back when knocked more than 16 blocks away, a safety net from the small floating platform; with endless ground it only looked like random teleporting, so it's gone.

## D-50 — Freeplay is endless flat mushroom fields; Take damage restarts on death (Nov 18, 2026)

**Decision:** Freeplay worlds are generated as endless flat mushroom fields (mycelium on dirt on stone, surface at y 100, no decoration, structures or animals). Restart repairs a 41×41 patch around the dummy's spot and never touches the ground further out. A Take damage setting (off by default) lets the player be hurt; a death with no totem in hand restarts the drill instead of showing the death screen. Infinite totems stays the dummy's only.

**Why:** Edo, after playing stage 1: "the arena is far too small", "make the arena a plain mushroom biome", endless rather than a bigger floating platform, and yes to an option to take damage. Endless ground has no edge to fall off and costs nothing more to generate (flat worlds are uniform). Repairing only a patch keeps a restart instant; craters far away are rare and harmless. Restarting on death avoids the death screen, dropped items and a respawn somewhere else. The first build restarted on every pop: Fabric's death event fires before Minecraft looks for a totem, so CC now lets a held totem do its job first. Edo chose to keep his own totems finite ("no").

## D-51 — Anchor Drill and Safe Anchor (Nov 18, 2026)

**Decision:** Anchor Drill: stone going down to the bottom of the world, a 9-wide, 1-high stone ledge; the player stands below it and places only on top of it; every anchor takes the whole arena down exactly one layer, keeping its shape (every 100 layers it and the player go back up 100, unnoticed). Safe Anchor: a 16×16 obsidian platform, the anchor and cover anywhere on it, no distance rule. No target in either. After each blast, everything within 7 blocks of it is rebuilt. Charging follows the world's rules (vanilla up to 4, Delve up to 16; one is enough). Safe Anchor adds a glowstone cover block, and an anchor is safe when the blast would have done the protected player less than 1 heart after armour. Scores are on anchors per second: Anchor Drill tops out at 3.33/s (10 actions/s), Safe Anchor at 2/s (8 actions/s), with the Obi Cycle curve; Safe Anchor multiplies by the safe share. Misses are clicks that did nothing useful; extra charges and extra cover aren't misses.

**Why:** Edo chose vanilla charging, the top speeds, "under 1 heart" and no target. Two holes found while writing it down: scoring on actions per second would let spammed charges raise the score, so the score counts anchors; and with no target an anchor set off far away is always "safe". The first build closed that with a fixed spot two blocks ahead; Edo found both drills too restrictive after playing them: Anchor Drill should train placing on a ledge from below, because "it creates this habit of blocking your legs which in a real fight is a crucial competitive advantage", in stone that "goes down infinitely"; Safe Anchor should be "16x16 ... so its a base2 and consistent with the rest of minecraft", obsidian, with placing anywhere and no distance rule ("its for practice anyways"), accepting the far-away loophole. The second build rebuilt the ledge arena to its starting height after every blast; Edo: "everything gets destroyed by exactly one layer mantaining the ledge structure". A real stone ledge does break under an anchor (power 5 leaves a ray at least 3.5 − 0.45 − 1.89 = 1.16 at the ledge block), so the drill reshapes the arena one layer lower each time rather than leaving it to the blast. Measured in the self test: one glowstone block of cover brings the would-be hit from 3.2 to 0.1 hearts (vanilla) and from 2.3 to 0 (Delve), so the line at 1 heart separates covered from uncovered anchors cleanly in both rulesets.

## D-52 — Refill: a double pop 0.2 s apart, ends when out of totems or dead, Minecraft CPVP only (Nov 18, 2026)

**Decision:** Refill pops the player itself: at a random moment (the first 1 to 2 s after the start, then 0.5 to 1.5 s after each refill is done, or 3 s after the last pop if it never is), two lethal blows 0.2 s apart (fixed, no setting), each popping the totem in hand; one double pop in three gets a third blow 0.4 s after the second, whether the refill is done or not. No totem in hand at a blow ends the run as a death (results, no death screen, no drops). After the second pop the player refills the off-hand and the kit's hotbar totem slots; refill time runs from the last pop until both hold a totem. A totem put in a slot the kit never kept one in is a wrong slot. The run ends when nothing is left to refill with, or at a death. Score = 100 × min(1, 1 s ÷ average refill)^0.75 × refills ÷ (refills + wrong slots). Refill worlds are flat mushroom fields like Freeplay. Refill is Minecraft CPVP only: it can't be picked for a Delve world, a Refill world can't be switched to Delve, and a Delve world set to Refill by hand starts no drill.

**Why:** Edo chose the drill popping the player (not the dummy attacking), off-hand and hotbar, the second pop right after the first ("0.2s hard"), the end at an empty inventory or a death, and the top at under a second. A random moment means the pop can't be anticipated, and needs no AI (stage 4). The blows come from nowhere and ignore armour, so only a totem decides; hit protection is cleared before each so the second blow always lands. Minecraft takes the main hand's totem before the off-hand's, so a player holding a sword loses the off-hand totem first and must get the hotbar one into a hand within 0.2 s, as in a real double pop. After playing it, Edo found the first build (the next double pop 2 to 4 s later, never a third) "far too easy" and chose both fixes offered: the pops come 0.5 to 1.5 s apart, so a refill is often still going when the next one hits, and a third pop one time in three. The third pop was offered at 0.5 to 1 s, since at 0.2 s (the double pop's gap) both hands are empty and pressing F in time is about human reaction time; Edo set it at 0.4 s. The second build timed the next double pop from the last pop: it landed before a human could refill, so every run ended right after the first double pop ("its literally instant"); it is now timed from the refill being done, so being slow costs score, not the run, and every pop is logged. A run ending in a death still scores on its refills: offered a death cap, Edo chose to leave it. The first builds also set the held slot to the sword at every restart on the server only, so the screen still showed the totem the player held while the server used the sword, and the second pop killed them; Refill no longer touches the held slot, and every drill that does (Obi Cycle, Anchor Drill, Safe Anchor) now tells the player's screen too. Delve totems stack to 16, so a pop never empties a slot and a refill would be done at once. Of three ways out (top the stacks back up to full, single totems in Delve's Refill, or Minecraft CPVP only), Edo chose Minecraft CPVP only ("c"); the recommendation was single totems, which would train the same hand movement in Delve.

## D-53 — D-Tap and Hit-Crystal: a try is one hit-up, the dummy stays where it lands (Nov 18, 2026)

**Decision:** A try starts when the player's own hit sends the dummy up and ends when it lands; crystals count only when their blast reaches the dummy during a try. D-Tap: two crystals on the same obsidian hitting it before it lands is a D-Tap, a try without is a miss; 100 = one D-Tap every 2 s with no misses. Hit-Crystal: every such crystal is a crystal in the air, a try with at least one is a combo; 100 = one crystal in the air a second; damage/s and pops/s are shown. The dummy has infinite totems and stays wherever it lands (the player follows it). In D-Tap it wears double blast (Blast Protection IV on leggings and boots); in Hit-Crystal single blast, like Freeplay. The player is protected. Obsidian, blast holes and drops stay until the player is 16 blocks away, then the ground goes back to plain mycelium. Timer or rounds (D-Taps or combos).

**Why:** Edo: the D-Tap definition ("exactly"), the dummy stays where it lands ("b"), the player places the obsidian, blocks cleared "only after the player is 16 blocks distant", a plain mushroom biome, Hit-Crystal is "anything that is hitting the dummy up and exploding crystals near it" with DPS, PPS and crystals while airborne, the tops at one D-Tap per 2 s and one airborne crystal a second, and infinite totems. "Near it" is read as the blast reaching it, which works the same in both rulesets and can't be met by crystals nowhere near the dummy. A hit counts even when vanilla's hit protection blocks its damage, because in a real D-Tap the second crystal often lands inside that window. Cleaning only far behind keeps the player's own obsidian where they placed it. Double blast in D-Tap was Edo's call after playing it ("double bp means leggings and boots. Only dtap").

## D-54 — AI Combat v1: a crystal bot with your kit, whoever dies first loses (Nov 19, 2026)

**Decision:** AI Combat v1 plays on the flat mushroom fields. The bot wears the player's selected kit and has its totems, back in its off-hand 0.25 s after each pop; it walks to 3.5–4.5 blocks, hits with its sword when the player is within 3 blocks, and otherwise crystals at a set speed (1 to 6 a second, default 3): obsidian next to the player on the far side from itself, a crystal on it, broken. Its own crystals hurt it. No anchors, pearls or potions until v2. Whoever dies first loses, whatever totems are left in an inventory; the player's death has no death screen. The results show WIN or LOSS, no score and no best score.

**Why:** Edo: the mushroom world, the bot's actions, a speed setting, 0.25 s re-totem, its own crystals hurting it, "whoever dies PERIOD", the results and both rulesets. Placing on the player's far side keeps the bot from popping itself on every crystal: worked out from vanilla's blast formula for the Tier Test kit, a crystal does the bot 5.5 blocks away about 3.5 damage and the player 1.5 blocks away about 10, so the bot still hurts itself like a player but much less than its target. A fight is not a run with a clear good score (D-48), so it never sets a world's best. Measured in the self test: a player who never fights back loses in about 13 to 18 s to a speed-6 bot; the bot breaks 5.2 to 5.7 crystals a second including walking up. A passive player only pops what is in their hands before dying; that is the rule ("whoever dies"), not a bot advantage.


## D-55 — AI Combat: the bot fights like a player (Nov 21, 2026)

**Decision:** replaces D-54's bot behaviour; D-54's world, ending (whoever dies first loses), results and both rulesets stay. The bot carries the player's selected kit in a real inventory and uses it up. It strafes 3 to 4 blocks from the player, switching direction every 1 to 2 s at random. When its sword is charged it closes in and lands a sprint hit (a KB hit). If there is no obsidian near the player it places one first, on the ground right beside them. After its hit, with no reaction wait (it knows its own hit sends them up), it crystals while the player is in the air: break a crystal by them, else a crystal on the obsidian nearest them, else new obsidian when there is none; one action per gap at the crystal speed (1 to 6 crystals a second, two actions each). It stops when it sees the player land, a reaction time late. It never crystals a player on the ground. A player who moved under 1 block in 1 s on the ground gets an anchor: placed beside them on their side, one glowstone, set off with the sword, no cover. It never uses a crystal, obsidian or anchor spot that would hurt it more than the player. After a pop it swaps its hotbar totem into the off-hand one reaction time later; with none in its hotbar it opens its inventory (0.5 s, no walking, no fighting). It refills its hotbar from the inventory only when it's safe (the player over 6 blocks away, or no fighting for 2 s). Under 8 hearts, outside a combo, it eats a golden apple. Settings: crystal speed and reaction time (0.2 to 0.4 s, default 0.3).

**Why:** Edo played v1: "hella dumb, doesnt follow basic common gameplay, needs complete redesign". His spec: "KB hit, place obsidian if none are present and crystal on the nearest obsidian while the opponent is in the air. Refill, strafe, and if theres no much movement, anchor"; crystals on a grounded player "deal negligent damage"; refill like a player (the 0.25 s magic re-totem goes); no glowstone cover; gapples yes; the reaction time setting stays. The rule against spots that hurt the bot more than the player was agreed; it replaces the 40% damage filter of the unfinished first rework, which left the bot with no usable spot in Delve craters, so it stopped crystalling (the Delve self test never ended). The obsidian goes down before the hit, not after: a KB hit keeps a player in the air for only about half a second, and one action spent on obsidian there is one crystal fewer. The first crystal action comes straight after the hit, with no reaction wait, for the same reason.

## D-56 — AI Combat v1.5: an engine held to human limits; a temporary Fight Recorder (Nov 21, 2026)

**Decision:** AI Combat v1.5 replaces the scripted bot of D-55 (its real inventory, totem swaps and refill stay). Every tick the bot scores every move it could make (break a crystal, its own or the player's; place a crystal; obsidian then a crystal; a sword hit; an anchor; a totem swap; refill; a golden apple; a pearl; a cover block) by damage to the player minus damage to itself, with Minecraft's real damage maths in both rulesets. It is held to human limits, which are the difficulty: actions a second, reaction time, turn speed (it must look at what it uses), a player's reach, mistakes, which techniques it has, and only what a player could see (never the player's exact health). Difficulty is tiers LT5 to HT1 plus Custom; HT3 is set from Edo's recorded fights. It uses pearls. D-55's rule that it crystals only while the player is in the air is dropped. No learning AI and no v2 planned. Built in stages: A the recorder, B the engine core, C defence, D movement, E tiers tuned on recordings and played by Edo. The Fight Recorder is a temporary separate mod jar (`recorder/` module), never part of CC: it records Minecraft CPVP fights (not Delve), in practice and against people, from what the game sees, one file per fight, opponents numbered with no names and no server address, local files only.

**Why:** Edo played D-55 at speed 6: "a good LT5"; he is "a bad HT3", and "you cant fix a lt5 into being my level". A script tops out at the moves written into it; strong crystal bots (Meteor's CrystalAura, read for this) instead score every placement and break by damage each tick, which is why they are deadly; slowed to human limits that same engine gives a fair opponent at any tier. The air-only rule was Edo's for the script ("crystals while the opponent is not airborne deal negligent damage"); with damage scoring the engine only crystals a player on the ground when it does real damage, and HT players hit-crystal and d-tap, so Edo agreed to drop it ("sure"). Tiers, seeing only what a player sees, pearls and the recorder: Edo agreed. The recorder records fights against people because those are the real data ("the recorder should be something else while i play against humans"); Minecraft CPVP only and no names were Edo's ("cpvp only for now and peoples ign doesnt matter"); a separate temporary jar because it's "relatively useless" as a CC feature. It never sends anything, so servers can't see it.

**Later the same day (D-56, recorder format 2):** after the first 11 fights Edo expected the recording to "show you the entire fight", and it couldn't: it had no blocks, so the opponent's anchors, glowstone and obsidian were invisible, which in an anchor-first fight is half of it. Edo: "make it record everything and read from that". Format 2 records everything the game sees and does within 24 blocks: the blocks around at the start and every block change, every player each tick, damage with its cause, every entity, the player's inventory, screen, keys, food and effects, explosions with their push (DESIGN v0.19, Fight Recorder). Still no chat, names or server address. Files grow to about 2 to 3 MB a minute, accepted. The first fights also showed Edo plays anchor-first (about 26 anchors a minute, place to set off 350 ms) and rarely sword-hits (18 hits in 14 minutes): v1.5 scores anchors as a main attack, and isn't built around KB hits.

## D-57 — AI Combat v1.5 rules from Edo's recorded fights; CCC, bots fighting bots (Nov 21, 2026)

**Decision:** adds to D-56 and replaces D-55's "no cover".
- **Weapons:** the bot fights with crystals, anchors, obsidian, glowstone, its sword, totems, golden apples and pearls. Never elytra, mace, spear or crossbow, even when the kit has them.
- **Glowstone cover:** only when the player is more than 4 blocks away, and only at HT4 and above.
- **Totems:** when its off-hand totem pops it puts the next one there straight away. When its main-hand totem pops (it sets anchors off holding a totem) it waits until the off-hand pops too, then opens its inventory once and refills both (about 0.6 s, no fighting).
- **Anchors:** set off holding a totem or an empty hand, never the sword; at least one action between charging and setting off (never both in one tick).
- **The ground digs:** every crystal fight sinks, so the AI Combat world must let it.
- **Mending:** XP only after a disengage: it chooses to pearl out or box itself in with obsidian, does it, waits to see what the player does, and only then throws XP (Stage C).
- **HT4 reference** (Edo's 12 recorded 2v2 fights, 24 minutes, which he rates HT4: "if the bot was this good it would be perfect"): crystal place to break 1 tick, d-tap gap 150 ms, about 45 crystals placed a minute in busy fights; anchors place to set off 400 to 550 ms, charge to set off 250 to 300 ms, almost always 1 charge; about 8 glowstone cover blocks a minute; about 6 inventory refills a minute, open about 0.6 s; totem back 50 ms by swap, 0.6 to 1.3 s through the inventory; about 3 gapples a minute; sword hits rare, mostly not sprinting; 4 to 5 clicks in a typical busy second, bursts of 11 to 14; turning about 4 degrees a tick, 90% under about 17, flicks to 90 to 180; about 3.5 blocks from the enemy; in the air about a quarter of the time. Stage E tunes the HT4 tier to these numbers and measures the bot with the same analysis.
- **CCC, Computer Crystal Championship:** a dev-only preset where two bots fight each other. It takes Stand Still's place in the preset list; Stand Still stays (hidden) for the four self tests that use it. Settings: each bot's tier and kit, a number of fights (1 to 100), and fast-forward (Minecraft's tick sprint). The player watches as a spectator and the bots ignore them. Results: wins for each side, average fight time, pops and damage each way. Built in Stage B, so the engine fights any target, not only the player.

**Why:** Edo, answering what his recordings raised. Elytra and maces "are considered gay in the casual and are illegal in the competitive scene". Cover: "yes, only if the opponent is more than 4 blocks away and at ht4 or higher only" (his recordings show about 8 cover blocks a minute, so D-55's "no cover" was wrong for a good bot). Totems: "if the offhand is popped, i mostly instantly refill it, if its the hotbar one i wait till both totems are gone so i can open the inventory and refill in one singular motion". Same-tick charge and set off seen in the recordings is "probably a mix of lag and anchor optimizer", so the bot doesn't do it. The blasts that pushed him 0 were his double blast protection, not a server rule, so nothing changes. "basically every crystal fight digs". Mending: "it needs to learn how to disengage. It needs to choose if it pearls out or boxes in, then execute the disengagement and then wait for the opponents reaction and only then mend". Teams in the recordings: "lwk doesnt matter", so the recorder stays as it is. CCC was Edo's idea ("Its computer chess championship but it works for computer crystal championship too"); a series with fast-forward ("beautiful addition") lets tiers be checked against each other in minutes, and building it in Stage B keeps the engine from being tied to the player.

## D-58 — AI Combat v1.5: Edo's fight script on top of the engine; CCC as built (Nov 21, 2026)

**Decision:** the engine (D-56) no longer just picks the highest-scoring move. A fight script picks the *mode* first, the way a player does on autopilot, and the engine works out the move inside it: refill first (D-57), then disengage when its armour is breaking (pearl only to the surface, else box in against a wall: obsidian on every open side at feet and head height, a roof only when the player is higher; re-boxed when blown; two failed box attempts and it fights defensively; it waits a second with no damage, then mends with XP), then a lit anchor in reach that pops the player or does 3+ hearts. Then three phases. Opener by tier (LT5–LT4 aggressive, HT4 50/50, LT3–LT2 defensive, HT2 and up aggressive), aggressive: anchor trade, ledge dash (pearl to the deepest point), obsidian and crystal spam or an anchor on the nearest ledge; defensive: safe anchor from 4–5 blocks, a bait pearl anywhere but the deepest point, two ledge saves (an anchor at its feet level set off behind a glowstone save); it sticks to its script, but a ledge (a block or more of height between them) ends the opener at once. Midgame: below the player (near a ledge: run up and crystal; else anchor at their feet), above (save itself, else anchor at their feet level), their saves (hit-crystal off their obsidian, blow their anchors), 2+ ahead anchor trades, 2+ behind safe anchor if good and far else d-tap, far safe anchor if good else walk in, standing still d-tap, otherwise the combo (d-tap then an anchor before they land) at LT3 and up, else an anchor trade. Endgame (the bot on 1–2 totems): d-taps, anchors only when necessary. Last resort: anchor; never idle. It rethinks every tick: a ledge or height change drops what it was doing at once (a reaction time late). Written out in `docs/ai-combat-fight-script.md`; `tools/ai_situations.py` lists every situation (20,736 combinations of 11 facts, 16 outcomes) in the code's order. CCC as built: two bots (Bot B its own player, Minecraft's skin and a name tag), each a tier and a kit, 1–100 fights, fast-forward; the results headline says BOT A WINS, BOT B WINS or DRAW. Two screen fixes it showed up: results stats go one per row when a label doesn't fit half the card; the Create screen's settings column scrolls (mouse wheel, scrollbar) instead of running under the buttons, and "Friends allowed" is greyed ("Invite Friends arrives in M8").

**Why:** Edo played the scoring engine alone: "it just looks like it stops for a sec, anchors, stops, anchors, eats" and "doesnt really match real gamesense": "in crystals theres usually always a fixed set of rules you follow". He gave the rules in a mental walkthrough of a fight (opener, midgame, endgame, each answer in his words above), and "crystal is fully solved, its not chess" for the choice of what to do; the engine stays for how (blocks, timing, terrain). After playing it: "react harder to ledges, even breaking the opener script"; the box "should go to a wall, block up any contact to the opponent ... so you can easily get out"; pearl "only if it can quickly reach the surface. If not box. Keep boxing if necessary, if you cant box after 2 attempts, keep fighting defensive"; lit anchors "should pop them instead of placing a new one if it deals good damage". Bugs found in play and fixed: it chain-ate golden apples in Delve (no absorption there; it now also waits out regeneration), it stood with a pearl looking down at about 30% armour (the kit keeps XP in the inventory; it now moves a stack to the hotbar), it froze on a spot it couldn't see (it now checks line of sight before choosing and avoids a failed spot for 2 s), and it ran out of anchors after one stack (it refills them). Edo then: "omg its literally perfect".

**Later the same night (D-58, from the self test):** the rewritten AI test (39 checks) found the bot standing still for minutes in a few spots, against Edo's "never idle", and each was fixed: (1) after half a second without acting it takes the best move of any kind, and with nothing worth doing it walks in, then circles sideways for an angle when you're behind cover; (2) two blocks below you it builds Edo's "two obsidians, crystals 2 above" (a 2-high obsidian pillar against the wall, the crystal clicked on its side); deeper than that with nothing in reach it towers up (obsidian under its own feet at the top of a jump); (3) your crystals that would pop you or do 3+ hearts get broken first, like lit anchors (D-56's crystal stealing, which the modes had filtered out), and a crystal already on your obsidian gets broken in hit-crystal mode; (4) boxed in, it comes out and fights as soon as you push in (within 3 blocks), as Edo said ("when youre being pushed again ... you keep playing midgame"), instead of re-boxing forever. The test player now has 10 totems in both rulesets (Delve stacks totems to 16, which gave a passive player 48 and outlasted the bot's one stack of obsidian).

**AI Combat gets the tiers (D-58, Nov 22):** AI Combat's settings are the bot's tier, LT5 to HT1 (default HT4), or Custom with the three sliders (shown only under Custom); the bot plays its tier like a CCC bot and keeps the player's kit. Edo: "HT4, your kit, ship them" (the tiers other than HT4 are still provisional until Stage E). Worlds made before keep working with HT4.

## D-59 — M7 closed; M8 stage 1 plan: Custom worlds, Minecraft CPVP only (Nov 22, 2026)

**Decision:** M7 is finished. The AI Combat tiers ship as they are (HT4 calibrated by Edo, the others provisional); Stage D's dodging and chasing and Stage E's tuning are dropped. M8 stage 1 builds Custom worlds:
- **Minecraft CPVP only.** Under Delve CPVP the Custom tile reads "Play on delvepvp.mc.ranastudios.dev" and clicking it joins that server. No Delve rules plugin for Paper.
- **Online mode** whenever the player is logged in with a real account (offline only in dev runs), so nobody on the network can join under the host's name and get its operator rights.
- **Plugins:** a shared library in `.crystal/plugins/` and a Plugins screen like the resource pack screen: "Available" (the library; drop jars onto the screen or into the folder) and "In this world"; CrystalCore always on and locked; changes apply on the world's next start.
- **SimpleWarps** from Edo's repo (Edo1811/SimpleWarps, MIT): a GitHub release jar, downloaded by CC's build at a fixed version, checked by its hash, and shipped inside CC.
- Each Custom world: its own Paper server (downloaded from PaperMC, hash-checked, cached in `.crystal/runtime/`), a one-time EULA dialog, boot on select (pre-warm), auto-join when ready, save and stop on leaving (killed after 10 s), crashed servers cleaned up on the next launch; Advanced: RAM, SimpleWarps on/off.
- The fight recorder jar is removed from Edo's mods folder (moved to the Recycle Bin).

**Why:** Edo: "id say m7 is finished, i cant see anything else to add to the bot. Lets do M8". The doc assumed a Delve rules plugin for Paper ("CrystalRules-Delve") that was never built; porting the Delve rules is roughly M2-sized, and Delve already has its own live server, so Edo chose "Only cpvp, dpvp says Play on delvepvp.mc.ranastudios.dev". The test server runs offline, where anyone could log in under the host's name; online mode closes that ("ok"). Plugins: "both. Plugins screen similar to the resource pack one", with a "shared library". SimpleWarps: option (a), a release jar. Clicking the delvepvp tile joins directly: the recommendation, Edo didn't pick otherwise.

## D-60 — M8 closed: Invite Friends dropped, Open to LAN back; Fight Recorder deleted (Nov 22, 2026)

**Decision:** M8 ends after stage 1. Invite Friends (D-04) is not built: in crystal mode the Esc menu keeps vanilla's **Open to LAN** in that slot, and the greyed "Friends can join" row in Create world, Advanced and the `friendsAllowed` field in crystal.json are removed (old files with it still load). Custom worlds stay bound to 127.0.0.1, host only. The temporary Fight Recorder (D-56) is deleted: the `recorder/` module, `runRecorderTest`, `--recorder` in `tools/mp_server_test.py`, and `tools/analyze_recording.py`. Next is M9.

**Why:** Edo, shown the Invite Friends audit (drills are single-player, a Custom world restart kicks the host, friends' CC can't tell a Delve world): "lets not make it its not that important". For the empty slot he chose Open to LAN back over removing it: friends on the same network can still join a normal world the vanilla way. The recorder was only there to tune the bot; M7 is closed and its numbers are in D-57.

## D-61 — M9 stage 1: the optimization pack on first launch, a setup window, Mod Menu in the pack (Nov 22, 2026)

**Decision:** M9 is built in stages, each played by Edo: 1. the optimization pack downloads on first launch; 2. the Mods screen; 3. polish. Stage 1:
- **The pack:** Sodium, Lithium, FerriteCore, ImmediatelyFast, EntityCulling, MoreCulling, BadOptimizations, Krypton, Mod Menu, plus Cloth Config (MoreCulling needs it). ModernFix is left out: it has no 1.21.11 build. Pinned by `tools/pin_modpack.py`, downloaded from Modrinth, each file checked by its sha512 (D-01 stays: downloading avoids redistributing mods whose licences forbid it, like EntityCulling's).
- **A setup window** while it downloads: "Setting up Crystal Client", "Downloading [mod] (n of 9)", a progress bar.
- **Sodium becomes optional for Fabric** ("recommends"), and CC's Sodium patches apply only with a Sodium they fit.
- **Mod Menu is in the pack**, so the Mods screen (stage 2) can open other mods' settings; when CC adds it, its own buttons and update checker are switched off in its config.
- **The player's own copies win**; a CC file the player deletes stays deleted; updates swap in when the game closes.

**Why:** Edo, on the first-launch wait: "id put a 'setting up CC: Downloading [mod]'" rather than nothing on screen. On opening mods' settings: option (a), the Config button needs Mod Menu, and "include MM in the optimization pack", so it is always there.

The audit before building found that the plan couldn't work as the code stood: `fabric.mod.json` *depended* on Sodium, and Fabric checks dependencies before any mod's code runs, so a player without Sodium would get Fabric's "missing dependency" error and CC would never get to download it. Hence "recommends". Building it found three more holes, each fixed and covered by the self test: MoreCulling needs Cloth Config (the pin tool now fails on any dependency outside the pack); Mod Menu would add its own buttons with crystal mode off (Off = no trace), so CC writes its config off when it adds it; and on Windows an update could never replace CC's old jar while the game has it open, so the new file waits and a helper swaps it in after the game closes. The setup window first opened behind the focused window, so it is on top while it's up (a few seconds).

## D-62 — M9 stage 2: the Mods screen (Nov 22, 2026)

**Decision:** The crystal title screen's Mods button opens CC's Mods screen:
- **Sections:** Performance (the pack, badged Bundled or Your own copy), Your mods, and Libraries, a separate section folded shut.
- **Rows:** icon, name, version, description, a gear for the mod's settings (through Mod Menu, Sodium's own screen, Crystal Options) and a switch. CC and Fabric API are locked on.
- **Switching** renames to `.jar.disabled`; a running mod's rename waits for the game to close (the stage 1 exit helper). Pack mods switched off aren't downloaded again; one switched on whose file is gone downloads at once.
- **Confirm:** switching off a mod others need lists them and switches them off too; switching on a mod that needs one that's off offers both; the first performance mod switched off warns once.
- **Restart now** in a banner that counts the changes: the game closes and the exit helper starts it again with the same launch command, leaving the launcher.

**Why:** Edo, asked how Restart now should work: "restart button. It starts a second instance and leave the launcher, i think the logs are still written even tho the launcher doesnt see it. Apart from that opening two instances with the vanilla launcher works anyways". His other two answers: "confirm", and "yes" to libraries in a separate, folded section.

The self test found a hole in the first version: a pack mod whose file was gone was only marked to download at the next start. If a mod switched on with it needs it, Fabric refuses to start the game before CC can download anything, so Restart now ended in a game that never opened, and the relaunch argfile (it holds the session token) stayed behind. Fixed: the screen downloads it at once, and argfiles are deleted by the helper when the game dies early and by the next start when they're over two minutes old. The test also showed that Cloth Config's settings screens ask "quit without saving?" on Escape even when nothing changed; that is More Culling's screen, not CC's. And CC's test hook that skips Minecraft's first-launch accessibility screen never ran in a fresh game folder (it ran after `options.txt` was read, and a fresh folder has none), so a self test on a new folder could hang on that screen; it now runs either way.

Not built: the "Replaced by X" and "Incompatible" badges from the design, which need the capability map that stage 1 didn't build either.

## D-63 — M9 stage 3: Fabric's own clash check, and badges that say why (Nov 22, 2026)

**First, a stage 1 hole:** the pack was downloaded with one special case (no Sodium next to OptiFabric) and nothing else checked. Reading the pack mods' own rules showed two ways it could leave a game that never starts: Lithium refuses OptiFabric but was still downloaded next to it; Sodium refuses Fabric API before 0.140.0 but was downloaded next to an older one. Fabric checks these before any mod runs, so once CC had put such a file in `mods/`, every launch stopped at Fabric's error window and CC never got the chance to fix it.

**Decision:**
- CC checks what Fabric checks, with Fabric's own version parser (`boot/ModClash`): a mod's "breaks" against what's there, what's there "breaks" against it, and its "depends" in the versions they accept. The pin tool saves each pack mod's rules in `modpack.json`, plus "same job" mods (for Sodium: VulkanMod, Embeddium, Canvas, OptiFabric; the tool fails if Sodium stops refusing one of them).
- A pack mod that would be refused isn't downloaded; the reason is kept and checked again every start. One that needs a refused mod is held back too.
- The Mods screen badges an off mod with the reason: **Replaced by X** (X does its job), **Doesn't work with X** (other clashes), **Needs a newer X** (X too old), **Needs X**. Switching on a mod that clashes **asks**: "VulkanMod can't run with Sodium. Turn Sodium off?" and switches both. Locked, with the reason, when the screen can't fix it.
- When the mod going off is still running, the one going on waits as `.jar.disabled` behind it in the exit helper's renames, which run in order and stop at the first failure (here and at the next start's leftovers): a game killed between the two renames would otherwise have both on.

**Why:** Edo, asked for the badge wording ("Replaced by VulkanMod", "Doesn't work with OptiFabric", "Needs a newer Iris"): "ok"; asked whether switching on a clashing mod should ask, refuse or just switch: "ask". The planned "capability map" (render-engine, entity-culling) isn't needed: the mods' own "breaks" lists already say which mods can't run together, and are kept up to date by their authors; CC only adds which of those do the same job, for the wording.

**Limit:** a clashing mod the player drops into `mods/` after CC installed a pack mod still stops Fabric before CC runs. Fabric's error names both mods.

## D-64 — Renamed Dodo's Crystal Client (Nov 23, 2026)

**Decision:** The client is called **Dodo's Crystal Client** everywhere a player or server owner reads its name: its entry in the Mods screen and Mod Menu, the first-launch setup window, the Mods screen's tooltips, the comments in Custom world files, CrystalCore's description, config comments and log lines, and the name sent with downloads from Modrinth and Paper. The jar is `dodos-crystal-client-<version>.jar`; the GitHub repository is `Rana-Studios/dodos-crystal-client`.

What stays: the short form **CC** (option tooltips, the servers list tag), **crystal mode**, **Crystal Options** and **CrystalCore** (they name features, not the brand), and, behind the scenes, the mod id `crystal`, the `.crystal/` folder and the code's package names, so nobody's saved settings move.

**Why:** Edo: "id like to rename it Dodo's Crystal Client because crystal clients already exist" (a "Crystal Client" modpack is on Modrinth). Asked about the details: "keep cc", "yes" to the jar name, "agree" to keeping the feature names, and he renamed the repository himself.

**Note:** a game folder holding both the old `crystal-client-*.jar` and the new jar has two copies of mod `crystal`, which Fabric refuses. Nobody outside development has the old jar yet; a release that replaces it must remove the old file.

## D-65 — Published on Modrinth; M9 polish part 1: logo, version splash, Pebble icons (Nov 23, 2026)

**Decision:**
- **Modrinth** is where players get CC. Its content rules don't forbid a mod that downloads other mods on first launch, but the project description must say clearly that it does (rule 2.1, content disclosures) and the pack mods go in the version's Dependencies section (rule 5.6). The Modrinth page is written when the first version is published.
- **Crystal mode's title screen:** "Dodo's Crystal Client" in place of MINECRAFT / JAVA EDITION, in **Anton** (the free, Open Font License look-alike of Impact), CC's purple with a darker outline and a soft shadow, drawn from a 2048 px picture so it stays smooth; the splash shows the version, **"v0.1.0"**. Both fade with the crystal mode switch; with crystal mode off the title screen is Minecraft's.
- **Icons, pixel art:** the crystal button and the client's icon (Mods screen, Mod Menu, Modrinth) show the **Pebble**, CC's first custom crystal model: a frosted rounded cube on its corner with a bright sphere inside. The icon is centred on its tile.
- All three are drawn by `tools/make_title_art.py`, so they can be redrawn.

**Why:** Edo: "id say modrinth"; for polish, "change the logo for the CC button, the settings icon and in crystal mode, replace MINECRAFT with Dodo's Crystal Client and the version as the yellow mots". He asked for Impact; Impact belongs to Monotype and comes with Windows for use on one's own PC, so a public logo drawn with it isn't clearly allowed, and Anton was proposed instead: "sure". One line, written as is ("Dodo's Crystal Client"), "v" before the version, the same Pebble for both icons, "keep pixel art". The old icon "is offset".

## D-66 — The title logo is pixel art (Nov 23, 2026)

**Decision:** the "Dodo's Crystal Client" logo (D-65) stays in Anton but is drawn as pixel art: a 256 x 37 picture with no smoothing, drawn 256 GUI wide, so one picture pixel is one Minecraft pixel at every GUI scale, exactly like Minecraft's own logo. Shading in three bands (light top, CC's purple middle, darker bottom), a dark outline and a one-pixel shadow. `tools/make_title_art.py` draws it; it replaces the smooth 2048 px picture.

**Why:** Edo, after seeing the smooth logo: "im not convinced about the font. What if that exact font was pixel art". Previews at 128, 192 and 256 pixels wide were compared; 256 is the widest, so its letters stay closest to Anton. Edo: "yes, go with 256".

## D-67 — MIT licence, credited to Edo1811 (Nov 23, 2026)

**Decision:** CC and CrystalCore are MIT licensed: anyone may use, copy, change and share the code, as long as the licence text stays with it. The copyright holder is **Rana Studios** (the GitHub organisation the repo lives in, github.com/Rana-Studios/dodos-crystal-client); the credit points to Edo: `authors: ["Edo1811"]` in fabric.mod.json (Mod Menu and Modrinth show it) and in CrystalCore's plugin.yml, with links to the repo. `LICENSE` is in the repo root and inside both jars (`LICENSE-dodos-crystal-client`). SimpleWarps is MIT too, and the Anton font only ships as a drawn picture, so nothing bundled conflicts.

**Why:** Modrinth needs a licence for every project, and the repo had none (fabric.mod.json said All-Rights-Reserved). Edo: "only thing left is adding mit license"; "make it rana studios with all credits pointing towards me". His GitHub name is used for the credit.

## D-68 — M10: ports to Minecraft 26.3 and 1.21.5, one codebase (Nov 23, 2026)

**Decision:**
- CC gets a jar for **Minecraft 26.3** (the newest release, Sept 2026) and for **1.21.5**, next to 1.21.11. ".5" is 1.21.5: there is no 26.5.
- **One codebase with Stonecutter** (a Gradle plugin): the shared code has comment markers where versions differ, and Stonecutter builds each version's jar from it. A fix or a feature is written once.
- **Every feature on every version**: drills, AI Combat, kits, the Mods screen and the optimization pack (pinned per version), Custom worlds, Crystal Options, models, the terrain shader, the title art. Crystal mode off stays vanilla on all three.
- **Order:** stage 0, the multi-version build with 1.21.11 only, every self test passing as before; stage 1, **26.3** (closest to the code as written: Java 25, the unobfuscated game, Sodium 0.9); stage 2, **1.21.5** (the hardest: menus are drawn the pre-1.21.6 way, texture paths are `ResourceLocation`, Sodium 0.6). Each stage ends with every self test on every version and its own PR.
- **Custom worlds on 1.21.5** use Paper's newest **alpha** build (Paper never marked a 1.21.5 build stable; 111 alpha builds exist). Every other version keeps "newest stable".
- **Build:** Gradle runs on Java 25 (Stonecutter 0.10 refuses Java 21, Loom 1.18+ needs 25), downloaded by Gradle itself (Eclipse Adoptium); Loom 1.19.4 through loom-back-compat 0.4.3; Groovy build scripts kept. Client tasks name their version (`:client:1.21.11:runClient`), the Python self tests take `--mc <version>`.

**Why:** Edo: "porting to .5 and 26.3"; "everything shall have everything"; "use alpha" for Paper on 1.21.5; the build approach and the order were left to Claude ("your call", "idc"). Separate branches per version were the alternative: simpler at first, but every later fix would be copied by hand three times. 26.3 goes first because most new players are on it and its changes are closer to what CC is written for, so the multi-version setup is proven before the biggest port. Checked Nov 23, 2026: Fabric, Fabric API and all ten pack mods exist for both versions; Paper 1.21.5 only has alpha builds.

## D-69 — M10 stage 1: how CC works on Minecraft 26.3 (Nov 30, 2026)

**Decision:**
- **Keep colour (D-34) on 26.x uses twin render types.** 26.1 binds the fog buffer once per render pass, so the 1.21.x way (draw kept things in a second step with CC's ungraded fog) doesn't fit. Kept entities, items and anchors are submitted with a twin of each render type: the same setup under another name (`#crystal_keep`, `#crystal_rim`, `#crystal_grey`), so they batch and draw on their own, and each twin's draw swaps the fog buffer to the keep or rim one around itself (`render.grade.Keep`, `PreparedRenderTypeMixin`). Same shaders, same result. 1.21.x keeps the second step.
- **The hand and the screen effects** (fire) are drawn in render passes of their own on 26.1; each gets the keep fog right after the game binds its default uniforms.
- **The world grade on 26.x lives in `minecraft:fog.glsl`.** 26.1 loads shader includes as separate files, so the CrystalGrade field and the grading functions go into the fog include itself, and every fragment shader that includes it gets its `main` wrapped. The wrap is skipped where the fog isn't included (GUI text includes it only in the world) and in the alpha-only pass of order-independent transparency, which has no colour output. The rim light uses varying slots 14 and 15, above the 0 to 7 vanilla's entity shaders use.
- **Terrain on Sodium 0.9 gets a uniform block of CC's own**, `CrystalTerrain` (544 bytes: grade, accent count, 16 accent rectangles, 16 accent colours), because 26.1's renderer has no loose uniforms. Its layout is added to Sodium's terrain pipelines and it is bound right after Sodium's own globals, only when CC's patch matched Sodium's shader; otherwise Sodium is left untouched and terrain stays vanilla, as on 1.21.x. CC's Sodium range on 26.3 is 0.9.3 to below 0.10.
- **CC's own GUI shaders have a 26.x copy** (`gui_dark_v26`, `gui_grey_v26`, `panorama_v26`): 26.1's shader compiler needs explicit varying slots, and the DynamicTransforms block changed order.
- **New practice worlds get CC's game rules when their server starts**, not in the world's creation settings: 26.1's world settings no longer carry game rules. Only the first start of a fresh world; a world the player changed keeps its rules.
- **File dialogs on 26.x use SDL3's**, which the game ships since 26.1 moved its window code to SDL3; 1.21.x keeps tinyfd.
- **The optimization pack is pinned per Minecraft version**: `client/src/main/resources/crystal/modpack-<version>.json`, written by `python -I tools/pin_modpack.py --mc <version>`; each jar carries only its own, as `crystal/modpack.json`. A mod with no build for a version is left out of that version's pack and named by the script; Sodium never is. The 26.3 pack has all ten mods (7.2 MB). MixinExtras counts as already there: the Fabric loader has carried it since 0.15.
- **Custom worlds run the Paper version that matches the game**: 26.3 has stable Paper builds (checked Nov 30, 2026), so the "newest stable, else newest" rule needs no change there.
- **`-PmixinAudit`** (developers only): one launch loads every class CC's mixins change and logs every failure instead of crashing at the first, then quits. Used to port each version.

**Why:** these are what 26.1's new renderer (renderpearl), its include-based shaders and its SDL3 window code leave as options; each keeps CC's behaviour identical to 1.21.11 rather than redesigning a feature. Checked so far on 26.3: both versions compile, the mixin audit is clean, the title screen in both modes, and the world with the terrain grade (the terrain bench reports the patch on, screenshots at 100% and 25% saturation). The remaining self tests are Edo's to run.

## D-70 — Crystal mode's title screen shows only six buttons (Nov 30, 2026)

**Decision (Edo):** with crystal mode on, the title screen shows Practice, Multiplayer, Mods, the crystal button, Options and Quit, and nothing else. Accessibility now slides out with the vanilla set, like 26.3's new Friends button, Singleplayer, Realms and other mods' buttons already did. The version line ("Minecraft 1.21.11/Fabric (Modded)") and the copyright line fade out in place with the same spring; both come back with crystal mode off. Replaces the part of D-08 that kept Accessibility and the copyright line in both modes. The crystal button keeps the language button's place (D-08): centred on 26.3, at the left of the bottom row on 1.21.x.

**Why:** a crystal-PvP menu with nothing a player doesn't use. Options and Quit stay (argued once, accepted): without Quit the menu is a dead end in fullscreen (D-08), and without Options video, controls, sound and language are only reachable with crystal mode off. **Checked by** the title self test (`runAutopilot -PtitleOnly`): "crystal title shows only" lists every shown button.

## D-71 — Out of crystals and anchors, the AI walks in and uses the sword (Nov 30, 2026)

**Decision (Edo):** once the AI Combat bot has no crystals and no anchors left (hotbar, inventory and off-hand), it first sets off any anchor already there and breaks any crystal already down, then walks in and fights with the sword. Disengage (pearls, boxing in, XP) still comes first, as before. Chosen over backing off and waiting (a fight against a player who also waits never ends) and over calling a draw.

**Why:** the bot keeps the player's kit (D-54), and against a player who only stands there it can run out before the last totem: in the M10 self tests the passive Delve fight needed all 64 crystals and about 12 anchors for 26 pops, ran out one to five pops short in two runs out of five, and the bot then stood still for good. A real player who's out walks in and swings. **Not covered:** a bot with crystals left that can't reach or see a useful spot (the player in a pocket of its own blocks, the bot a block higher) still walks into the blocks without getting round them; the same weakness fails the "never idle for more than 2 s" check now and then, before M10 too. A movement fix of its own.

## D-72 — M10 stage 1: the 26.3 self tests, what they found (Nov 30, 2026)

**Decision:** every self test was run on 26.3 and 1.21.11; these fixes came out of it:
- **CC's Sodium mixins are listed only when a Sodium they fit is installed** (`CrystalMixinPlugin.getMixins`). Mixin applies the mixins `getMixins` lists without asking `shouldApplyMixin`, so a first 26.3 launch without Sodium (before the pack downloads it) crashed on the missing target class.
- **Keep colour on 26.x swaps the game's own fog** (`RenderSystem.setShaderFog`) around a kept draw and the hand's pass. 26.3 sets the fog uniform from the game's fog right before each draw, so the uniform CC set earlier was overwritten: players, items and the hand came out greyed. Replaces D-69's "swaps the fog buffer around itself" for 26.x.
- Self test fixes, nothing a player sees: test clicks use the game's left-button number (SDL3 numbers buttons from 1, GLFW from 0); the Mods test counts the downloads it started (a small download could finish before the check looked); the unit tests' fake game carries MixinExtras (0.5.5 on 26.x, 0.5.0 on 1.21.11) and Sodium is on the 26.x unit-test classpath; `tools/mp_server_test.py` finds its helper script under `python -I`.

**Results:** unit tests, title, Practice, Delve, Obi Cycle, Kit, Kit with Paper, Visual (30 of 30), Freeplay, Anchor, Stage 3, Custom (23 of 23), multiplayer with Paper (17 of 17) and setup (20 of 20) pass on both versions; Mods passes 8 of 8 on 1.21.11. On 26.3 every Mods check has passed, but no run has got through all eight launches without the crash below. AI Combat fails one or two checks in some runs on both versions: the "not covered" movement weakness in D-71, there before M10. The hand's colour on 26.3 has no self test.

**Minecraft 26.3 crashes at startup on Edo's PC, without CC.** Started the way a launcher does, 26.3 sometimes dies about 15 s in, while it loads its fonts, with an access violation (exit code 0xC0000005) and no Java crash file or Windows crash report. Bisected: the full pack 2 of 6, CC and Fabric API 3 of 10, Fabric API alone 2 of 6, Fabric Loader alone 5 of 14, **plain Minecraft 26.3 with no Fabric 5 of 12**. Not the game folder, the options, or LWJGL's memory allocator. Most likely the graphics driver (NVIDIA RTX 5080, driver 621.24): Mojang's reports MC-307412 and MC-307368 show the same crash on Intel cards (after font loading starts, no crash file), closed as a driver problem and fixed by a driver update. CC can't fix it in code. Open: whether the launcher-like self tests (setup, Mods) retry a launch that dies this way before the title screen.

**Why:** the port is only done when every feature passes the same self tests on every version (D-68); recording what failed and why keeps a failing 26.3 test from being read as a CC bug, or a CC bug from hiding behind the driver crash.

## D-73 — Menu polish: title page push, loading screens, swipes, Esc menu, Essential everywhere (Dec 1, 2026)

**Decision (Edo, from his 22-point list; points 1, 8 and 14 to 19 come in later PRs):**
- **The title toggle pushes a page** ("everything slides without any depth, like shoving in a new page from below"): the whole vanilla screen, panorama included, leaves through the top while the crystal page rises from below. No fading. Each page has its own Options, Quit and crystal button, so nothing stands still. The panorama is drawn twice, cut where the pages meet (vanilla's in colour above, CC's blurred grey below). Replaces D-70's "fade in place" for the version and copyright lines and the toggle animation's "slide up and fade out".
- **The logo fills the space between the window's top and the buttons** (at most 90% of the width), in whole screen pixels per logo pixel. The splash is scaled with it and sits on the logo's bottom-right corner, no longer covering the "nt".
- **Crystal mode's loading screens are CC's** ("full restyle"): dark `#141419` background, CC's logo in place of Mojang Studios', a thin purple bar; "Connecting", "Saving world", "Loading terrain" and the Custom-world start show the same background with the logo. Portal travel keeps vanilla's portal picture.
- **CC's screens swipe** ("your pick"): deeper screens come in from the right, back reverses; pop-ups rise into place. Screens with an entrance of their own (results, Crystal Options) keep it.
- **Esc menu:** Options becomes **Mods** (CC's Mods screen) with a 20-wide gear just left of it that opens Options (Edo's revision of point 12). Mod Menu's button is removed. Mod Menu puts its button into the menu's grid before CC's code runs, in Give Feedback's slot, so CC takes it out at that point and puts Kits (and Drill, if Mod Menu took both slots) in the slots it took.
- **Essential is hidden on every screen in crystal mode** (point 22: it flashed for a frame when leaving Options). D-46 did it on the title only; now CC switches Essential's layers off at the start of every frame while crystal mode is on, and back on when it turns off.
- **Smaller fixes:** the results card grows to fit its stats and cuts long labels with "..."; CCC's headline gets no rank stamp; a pixel-art gear icon in the Mods screen; Fabric Language Kotlin and other language adapters, plus a fixed list of well-known libraries, go under Libraries; Desaturation, World saturation and Tint move from Aesthetic to a **World** group at the top of Render (Render gets the preview too); `crystal.options.restore_kits` and the Kits group heading showed their raw keys and now have names, and a unit test (`LangKeysTest`) fails on any key missing from `en_us.json`.
- **Leaving a practice world no longer depends on Fabric's disconnect event.** With Edo's mods (Essential, Mod Menu, Simple Voice Chat, Xaero's maps and others) that event never came: the session kept running and leaving landed on the title screen instead of the Practice list. It failed the same way on `main`, so this was there before. CC now also ends the session when the world is gone.
- **`./gradlew :client:1.21.11:prodPracticeTest`** runs the Practice self test the way a launcher does, with the mod jars in `client/run-prod/extra-mods` (Edo's set). It checks the crystal Esc menu (Mods, the gear, Kits and Drill, no Mod Menu button, no overlapping buttons, Essential's layers hidden). The test-only Stand Still drill is registered there too, through the test's own system property.

**Why:** Edo's list after playing M10. The page push and the swipe give every screen change one clear direction; the loading screens were the last vanilla screens left in crystal mode. Mod Menu's and Essential's UI clashed with CC's (a button over Drill, a flash of Essential), and only a launcher-like run with the real mods showed it. **Checked by:** unit tests on both versions, the title self test on both versions (screenshots of the page push, the logo, a loading screen and a swipe), the Practice self test (36 of 36 on both versions, and 36 of 36 with Edo's mods), the Visual self test (60 of 60; one run's GPU-time check came out 0.28 ms against a 0.25 ms limit, the rerun 0.23 ms).

## D-74 — Crystal core, opacity, ring and extras; anchor charge styles (Dec 1, 2026)

**Decision (Edo, points 14 to 19 of his list: "tabs", "all of them", "good"):**
- **The crystal's settings get four pages** in the Models tab: Crystal, Core, Movement, Extras.
- **Shell opacity** (10 to 100%) for the frosted and edges shells. It is part of the crystal model like every other slider, so the presets keep their look (40%, Shard 15%) and moving it starts a Custom crystal. A solid shell stays solid.
- **Core settings:** shape (sphere, cube, octahedron, none), size, colour (the crystal's own or a named one), brightness, pulse amount and core spin; part of the model too. With the presets' values the core looks exactly as before.
- **The ring is a solid 3D tube**, 1 to 3 of them at different angles, with size, thickness, tilt, spin and colour. Whether there is a ring stays part of the model (Halo has one); its look and every other extra are not, so turning on sparkles keeps your preset.
- **Extras:** sparkles, halo, base glow on the obsidian, orbs, a light beam and Shatter, all off by default, each capped per crystal (12 sparkles, 3 orbs, 3 rings, 16 shatters on screen at once).
- **Shatter replaces only the big explosion puff** of a crystal's explosion, and only with explosion particles on. The client isn't told what caused an explosion, so CC matches its centre against crystals drawn in the last second; a crystal never on screen still makes the puff.
- **Anchor options** (pips model only): pip style (squares, dots, bars, ring, number), pip colour, pips on the four sides, a top that glows with the charge, a pulse when full, and the anchor's sides and bottom taking the block face style like obsidian. The number turns to read the right way up from where you stand.

**Why:** Edo wants to shape the crystal and the anchor to his taste. The settings that change what the crystal is stay part of the model, so the preset bar keeps meaning something; the extras sit on top, so a preset plus sparkles stays that preset. Everything is drawn by the client for its own screen only: nothing is sent, and nothing changes what a crystal or anchor does. **Checked by:** a unit test that the crystal meshes, the torus included, face outward; the Visual self test (64 of 64 on both versions), which now shoots the Extras page with every extra on, the Core page, the anchor styles and the number, a crystal with every extra in a world, and checks that a hit crystal shatters.

## D-75 — The AI bot finds its way to you; Obi Cycle tops out at 10 a second (Dec 1, 2026)

**Decision (Edo, points 1 and 8 of his list; "10/s, gentler curve"):**
- **The AI Combat bot plans a way to the player** when nothing is in reach from where it stands: walking, jumping up single blocks, dropping down (up to 3), bridging gaps with obsidian placed under the next block, and towering (obsidian under its feet at the top of a jump). Walking is cheapest; building costs obsidian and time, so it builds only when walking can't get there. It replaces the old rule that towered only when 2+ blocks below.
- **A pearl is the last resort:** only when twice in a row (3 s) no way on foot got it any closer, it throws one to where the player stands.
- **Obi Cycle's score** tops out at 10 actions a second instead of 13, on a gentler 0.6 curve instead of 0.75: 4/s = 58, 6/s = 74, 8/s = 87, Unreal from 9.2/s without a miss.

**Why:** a player could beat the bot by standing somewhere it couldn't walk to (on a pillar, across a gap); now it gets there like a player would, with the blocks a player has. The search only looks at blocks within 24 and at most 3,000 places, so it stays cheap; it is re-planned every 2 s and when the player moves, so it follows a moving player. Pearls are rare in a real fight, so the bot keeps them for when nothing else works. 13 a second was out of reach for most players and the 0.75 curve made a normal 4 a second look bad (39); 10 a second is a strong player's top speed, and the gentler curve gives normal speeds a fair score. **Found while testing:** the bot stopped steering as soon as it left the ground, so a jump up a block put it back where it started; it now keeps steering in the air, like a player holding forward. A tower jump hit its head on a block next to it when it stood off-centre; it now centres over the spot first, and towering needs 3 blocks of air above. **Checked by:** unit tests for the path finder (flat walk, a step up, round a wall, out of a pit, across a gap, down a ledge, walled in with and without obsidian, the nearest place when there's no way) and the Obi Cycle score; the AI self test's new Climb fight (the player on a 7-high tower 10 blocks away; the bot climbs within reach within 30 s and wins), 50 of 50 checks on both versions; the Obi Cycle self test on both versions.

## D-76 — The first public release is 0.9.1, with CCC; swipe and title push one tick slower (Dec 1, 2026)

**Decision (Edo, "0.9.0 now", then "add CCC back to release clients and call it 0.9.1", then "make the sideswipe and the drop down one tick slower", the drop down being the title page push):**
- CC goes public on Modrinth and GitHub as **0.9.1**, one jar for 1.21.11 and one for 26.3. 0.9.0 was built but never published. **1.0.0** comes when M10 is done: 26.3 played by Edo and 1.21.5 built. CC and CrystalCore keep sharing one version number (`gradle.properties`).
- **CCC is in release builds**, offered in the Create screen like every other preset. Stand Still stays dev-only (self tests).
- **The screen swipe** takes 310 ms instead of 260. **The title page push** uses its own spring, stiffness 250 and damping 32 (just past critical, 31.62): 99% there in 440 ms instead of 400, fully at rest in 642 ms instead of 592, no overshoot (simulated with the spring's own step). The results card, Crystal Options and the drill HUD keep 300 / 35.

**Why:** Edo first asked for 1.0.0 ("it's all done now"). For 1.21.11 everything planned is in, but 1.0.0 tells players the whole thing is finished, and two parts of the plan were still open: the 26.3 jar had passed its self tests but not Edo's play, and the 1.21.5 port isn't built. 0.1.0, the number the morning's pre-releases used, undersold a client with every milestone up to M9 done. CCC was dev-only because it was a tuning tool (D-57); it's also fun to watch, and it is safe to ship: it runs only on the singleplayer server, and fast-forward (up to 400 ticks a second) only speeds that up, so its only cost is CPU on a weak PC. **Checked by:** the launcher-like practice test (`prodPracticeTest`, a release-style run) checks that the Create screen offers CCC.

## D-77 — Crosshair Placement replaces Refill (Dec 14, 2026)

**Decision:** Refill is removed. In its place, Crosshair Placement, the same in both rulesets: the player stands frozen (looking only) on a 3×3 quartz platform, 3 blocks from a 7-wide, 5-high polished blackstone wall. Glowing rings with a dot in the middle, in the Highlight colour, appear on the wall, one every 0.5 s (setting 0.2 to 2 s), with no limit on how many are up; each vanishes after 1.5 s. A target is hit by placing obsidian against the wall with the clicked point inside the ring; the obsidian is removed at once. Targets start 1 block across and shrink to 0.25 as the player hits faster (× 0.90 for an instant hit up to × 1.00 at the last moment), growing back × 1.12 on each timeout or obsidian outside the rings. Score = 100 × accuracy (hits ÷ targets shown) × efficiency (hits ÷ clicks, clicks = fresh right-clicks or placements, whichever is more) × size factor (0.4 + 0.6 × (1 − average size hit) ÷ 0.75). Timer 10–120 s or 10–200 targets. A hit plays the note block's highest note, a miss a bass-drum thud. Refill worlds open as Freeplay, their scores dropped.

**Why:** Edo: Refill "is genuinely ass because it can just be trained with mouseaccuracy.com". Pushback given once: a wall of dots is itself what an aim trainer trains. The answer that keeps the drill worth having in CC is Minecraft's own sensitivity, field of view and placing, so the click is a real obsidian placement (Edo picked placing obsidian over clicking dots or crystals). Edo picked several targets at once that vanish over one at a time, no cap on targets ("just the 1.5s vanish time"), shrinking from 1 block, timer or targets, accuracy and efficiency, the ring with a dot, polished blackstone and quartz, and the sounds. A hole found while writing it: with targets that shrink as you get faster, a fast player hits smaller targets and would score below a slow one, so the score carries a size factor. Fresh clicks alone would let holding right-click and sweeping give more hits than clicks, so every placement counts as a click too. Obsidian left on the wall would cover the targets behind it, so it is removed at once. Every ring is placed so it lies wholly within placing reach (4.5 blocks).

**After playing it** (same day): Edo liked it and asked for it to "place nothing with an empty inventory", then "make any click count with any key". So the inventory is emptied (the selected kit doesn't load here), nothing is placed, and every fresh click of attack, use or pick block is a shot where the crosshair is; efficiency = hits ÷ those clicks. The point clicked comes from the player's own game, since a left-click tells the server only the block, not the point; practice worlds are singleplayer, so this trusts nothing it shouldn't. A left-click never starts breaking the wall. Holding a key is one click, so sweeping with a key held gains nothing. This drops the placing half of the first build's reasoning above: the drill now trains Minecraft's own aim (sensitivity and field of view) only.

**Size as a bonus, not a penalty** (same day): Edo's second run (91% accuracy, 88% efficiency, smallest 0.32 block) scored 52, Good, because the size factor (0.4 at 1 block) took almost 30 points: the hits averaged about 0.70 block, mostly from the 1-block start. Edo: "remove the size as a penalty and add it as a bonus". Score = 85 × accuracy × efficiency + 15 × the size bonus (0 at 1 block, 1 at 0.25); that run would be 74, Great. Offered with it: a faster shrink (up to 15% a hit) and the bonus from the second half of the hits only, so the start doesn't weigh on it; Edo first took them, then kept the warm-up as it is. So the bonus counts every hit and short runs earn little of it. The results now show the average size.

## D-78 — Safe Anchor: a 32×32 platform, any blocks, several anchors (Dec 14, 2026)

**Decision:** Safe Anchor's platform is 32×32 obsidian (was 16×16). Any block can be placed anywhere, at any time, and nothing placed is removed. Anchors go anywhere, several at once; each one set off counts. Any block counts as cover: safety is still judged only by the damage the blast would have done. Every block placed counts as useful, never a miss. The rebuild after a blast is unchanged: everything within 7 blocks goes back to the plain platform, the player's own blocks included.

**Why:** Edo found Safe Anchor "too restrictive": glowstone outside the anchor's window and second anchors were removed, and anchors only went on the platform's top. Edo chose 32×32 (the next power of two after D-51's 16×16), not keeping the player's blocks through the rebuild, any cover counting as safe, and several anchors ("its not pvp anyways"). Two holes named and accepted: one obsidian wall away from the blasts makes every anchor safe without glowstone, and one cover can serve several anchors, so a run reaches 100 a little sooner; the score is capped at 100.
