# Dodo's Crystal Client

Fabric client for crystal PvP (MC 1.21.11; 26.3 and 1.21.5 coming in M10, D-68; Mojang mappings) plus
CrystalCore, a Paper plugin. Looks like vanilla until crystal mode is on.
Edo owns everything.

## Canonical documents

Source of truth. Read the relevant one before answering — do not work from
memory of a previous session.

| File | Covers |
|---|---|
| `docs/DESIGN-v0_32.md` | everything: toggle, practice, kits, HUD, multiplayer, options, visuals, bundled mods, architecture, milestones |
| `docs/DECISIONS.md` | resolved decisions with reasoning — check before re-opening anything |
| `docs/ai-combat-fight-script.md` | how the AI Combat bot decides what to do (Edo's fight script, D-58); `python tools/ai_situations.py` lists every situation |

Version suffixes are intentional. New versions are new files next to the old
ones; never overwrite or rename an existing version.

When a decision contradicts a document, say so and name the file and section
that needs updating. Never let the docs and the conversation diverge silently.

## Layout

| Module | What |
|---|---|
| `protocol/` | pure Java, no Minecraft: Bridge messages + JSON codec. Bundled into client and core |
| `client/` | the Fabric mod. Packages per DESIGN §Tech architecture |
| `core/` | CrystalCore, Paper plugin |

Build: `./gradlew build` (Gradle wrapper, run on Java 25, which Gradle downloads itself;
Loom 1.19.4 through loom-back-compat). The client is multi-version with Stonecutter (D-68):
shared code in `client/src/`, one project per Minecraft version in `client/versions/<version>/`,
so every client task names its version (`:client:1.21.11:...` below; jars in
`client/versions/<version>/build/libs/`). The Python self tests take `--mc <version>` (1.21.11 by default). Run: `./gradlew :client:1.21.11:runClient`. Self test with screenshots and the
terrain shader bench: `./gradlew :client:1.21.11:runAutopilot` (`-PtitleOnly`,
`-Pnopatch`). Every mixin failure in one launch instead of the first (porting): `-PmixinAudit` on `runAutopilot`. Fast restart prototype: `./gradlew :client:1.21.11:runRelaunch`. Practice worlds self test
(create, play, restart, leave, reopen, duplicate, export, import, Recycle Bin):
`./gradlew :client:1.21.11:runPracticeTest`; it logs "Crystal practice check" lines.
Delve rules self test: `./gradlew :client:1.21.11:runDelveTest` ("Crystal delve check"
lines). Obi Cycle self test: `./gradlew :client:1.21.11:runObiTest` ("Crystal obi
check" lines). Kit self test: `./gradlew :client:1.21.11:runKitTest` ("Crystal kit check"
lines); with a real Paper server and CrystalCore: `python tools/kit_server_test.py`
(downloads Paper into build/paper-test/; EULA accepted by Edo, D-29). M5 self test
(Crystal Options, desaturation checked by reading real pixels, models, optimizers
under simulated ping, dark GUIs, GPU cost): `./gradlew :client:1.21.11:runVisualTest`
("Crystal visual check" lines; it restores config.json at the end). M6 self test with
a real Paper server (server list, pings, join, reconnect after the server is killed,
no reconnect after a kick): `python tools/mp_server_test.py` ("Crystal mp check"
lines). M7 stage 1 self test (Freeplay and its dummy, both rulesets):
`./gradlew :client:1.21.11:runFreeplayTest` ("Crystal freeplay check" lines). M7 stage 2
(Anchor Drill and Safe Anchor, a bot in both rulesets): `./gradlew :client:1.21.11:runAnchorTest`
("Crystal anchor check" lines). M7 stage 3 (Refill, D-Tap, Hit-Crystal, a bot in both
rulesets): `./gradlew :client:1.21.11:runStage3Test` ("Crystal stage3 check" lines). M7 stage 4 (AI Combat v1, both rulesets):
`./gradlew :client:1.21.11:runAiTest` ("Crystal ai check" lines). M8 stage 1 (Custom worlds against a real Paper server: EULA, boot, join, CrystalCore,
SimpleWarps, stop, crash clean-up): `./gradlew :client:1.21.11:runCustomTest` ("Crystal custom check" lines). M9 stage 1 (the optimization pack on a first launch, run like a launcher, nine launches of
`client/run-setup/`): `python -I tools/setup_test.py` ("Crystal setup check" lines); refresh the pack's saved rules with
`python -I tools/pin_modpack.py --mc <version>` (one file per Minecraft version; `--update` moves the pins to the newest versions). M9 stage 2 (the Mods screen in the same launcher-like run,
seven games of `client/run-mods/`, five of them started by Restart now): `python -I tools/mods_test.py`
("Crystal mods check" lines). On 26.3 the launcher-like tests can fail from Minecraft's own startup crash
(exit code 0xC0000005 at font loading, even with no mods; D-72): check the exit code before blaming CC. The title logo and the Pebble icons: `python -I tools/make_title_art.py` (previews in
`build/title-art/`). The title
screen with real mod jars (Essential, Barium, Mod Menu), run like a launcher:
`./gradlew :client:1.21.11:prodTitleTest`, with the jars in `client/run-prod/extra-mods`; the Practice self test with
the same jars (the crystal Esc menu with Mod Menu and Essential, D-73): `./gradlew :client:1.21.11:prodPracticeTest`.
At the start of every milestone run `python tools/sync_delve_rules.py`
and then the unit tests: a failing DelveRulesMatchTest means the live delvepvp
server changed (D-15).

## How to work on this

**Audit before agreeing.** Check proposals against the existing design: internal
contradictions, mechanics that don't do what they claim, exploits (a modified
client is the threat model for anything CrystalCore accepts), numbers that don't
add up. If a proposal has a hole, say so and propose a fix.

**Off = no trace.** Anything new must be invisible with crystal mode off: no
screens, keybinds, channels, files outside `.crystal/`, or vanilla behaviour
changes. The only exception is the crystal button on the title screen (D-08).

**Verify rather than eyeball.** Numbers get run, data structures get a script,
code gets compiled and tested, UI gets launched and screenshotted. When a check
finds a problem in your own earlier work, lead with that.

**Be decisive, disagree once.** Give a recommendation and defend it. If a
decision is a mistake, argue against it once, then implement what Edo chooses.

**Realistic estimates.** Don't inflate what's achievable.

**Record decisions with reasoning** in `docs/DECISIONS.md` or the design doc,
not in chat.

**Confirm before editing.** Don't create or change files until Edo says so.
Show the change list, then wait; any yes ("yes", "go", "ok do it") starts it,
docs included. A yes covers what was listed plus whatever follows directly from
it or closes an exploit it opened — list that in the report. A decision made
afterwards is a new list, not a go. `/go` skips all of this.

**Keep it dense.** No filler, no restating the question.
