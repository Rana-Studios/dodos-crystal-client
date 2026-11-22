# Crystal Client

Fabric client for crystal PvP (MC 1.21.11, Java 21, Mojang mappings) plus
CrystalCore, a Paper plugin. Looks like vanilla until crystal mode is on.
Edo owns everything.

## Canonical documents

Source of truth. Read the relevant one before answering — do not work from
memory of a previous session.

| File | Covers |
|---|---|
| `docs/DESIGN-v0_22.md` | everything: toggle, practice, kits, HUD, multiplayer, options, visuals, bundled mods, architecture, milestones |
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
| `recorder/` | temporary Fight Recorder (D-56): a separate client mod jar, never part of CC |

Build: `./gradlew build` (Gradle wrapper; Loom 1.17 is the newest that runs on
Java 21). Run: `./gradlew :client:runClient`. Self test with screenshots and the
terrain shader bench: `./gradlew :client:runAutopilot` (`-PtitleOnly`,
`-Pnopatch`). Fast restart prototype: `./gradlew :client:runRelaunch`. Practice worlds self test
(create, play, restart, leave, reopen, duplicate, export, import, Recycle Bin):
`./gradlew :client:runPracticeTest`; it logs "Crystal practice check" lines.
Delve rules self test: `./gradlew :client:runDelveTest` ("Crystal delve check"
lines). Obi Cycle self test: `./gradlew :client:runObiTest` ("Crystal obi
check" lines). Kit self test: `./gradlew :client:runKitTest` ("Crystal kit check"
lines); with a real Paper server and CrystalCore: `python tools/kit_server_test.py`
(downloads Paper into build/paper-test/; EULA accepted by Edo, D-29). M5 self test
(Crystal Options, desaturation checked by reading real pixels, models, optimizers
under simulated ping, dark GUIs, GPU cost): `./gradlew :client:runVisualTest`
("Crystal visual check" lines; it restores config.json at the end). M6 self test with
a real Paper server (server list, pings, join, reconnect after the server is killed,
no reconnect after a kick): `python tools/mp_server_test.py` ("Crystal mp check"
lines). M7 stage 1 self test (Freeplay and its dummy, both rulesets):
`./gradlew :client:runFreeplayTest` ("Crystal freeplay check" lines). M7 stage 2
(Anchor Drill and Safe Anchor, a bot in both rulesets): `./gradlew :client:runAnchorTest`
("Crystal anchor check" lines). M7 stage 3 (Refill, D-Tap, Hit-Crystal, a bot in both
rulesets): `./gradlew :client:runStage3Test` ("Crystal stage3 check" lines). M7 stage 4 (AI Combat v1, both rulesets):
`./gradlew :client:runAiTest` ("Crystal ai check" lines). M8 stage 1 (Custom worlds against a real Paper server: EULA, boot, join, CrystalCore,
SimpleWarps, stop, crash clean-up): `./gradlew :client:runCustomTest` ("Crystal custom check" lines). Fight Recorder (temporary, D-56): build with `./gradlew :recorder:build`
(jar in `recorder/build/libs`, Edo copies it to `%APPDATA%\.minecraft\mods`); self test
`./gradlew :client:runRecorderTest` ("Crystal recorder check" lines), on a real Paper server
`python tools/mp_server_test.py --recorder`; numbers from fights: `python tools/analyze_recording.py <files or folder>`. The title
screen with real mod jars (Essential, Barium, Mod Menu), run like a launcher:
`./gradlew :client:prodTitleTest`, with the jars in `client/run-prod/extra-mods`.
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
