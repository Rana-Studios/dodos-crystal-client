"""M9 stage 2 self test (D-62): the Mods screen, run the way a launcher runs the game (Loom's production run,
CC and Fabric API only) on one fresh game folder, client/run-mods/, with one extra mod of the player's own
("Test Mod", a jar with only a fabric.mod.json, which needs Krypton).

The game drives the screen itself (dev/ModsAutopilot, five phases); Restart now starts the next game
outside Gradle, so this script follows client/run-mods/mods-test.log:

  launch A (Gradle): the pack downloads, phase 1 turns mods off and presses Restart now,
                     phase 2 (started by the helper) turns them back on and presses Restart now,
                     phase 3 turns Krypton off, presses Done and quits.
  launch B (Gradle): phase 4 finds Krypton renamed at exit, deletes its file, turns it back on
                     (the screen downloads it at once) and presses Restart now; phase 5 finds both loaded,
                     then (stage 3, D-63) switches on a VulkanMod stand-in, which asks to turn Sodium off,
                     and presses Restart now; phase 6 switches Sodium back on (VulkanMod off), Restart now;
                     phase 7 finds Sodium back.

"Crystal mods check" lines. Run:  python -I tools/mods_test.py
"""
import json
import pathlib
import shutil
import subprocess
import sys
import time
import zipfile

ROOT = pathlib.Path(__file__).resolve().parent.parent
# Minecraft version to test (M10): --mc 26.3; 1.21.11 by default
MC = sys.argv[sys.argv.index("--mc") + 1] if "--mc" in sys.argv else "1.21.11"
RUN = ROOT / "client" / ("run-mods" if MC == "1.21.11" else f"run-mods-{MC}")
MODS = RUN / "mods"
LOG = RUN / "mods-test.log"
results = []


def check(what, ok):
    line = f"Crystal mods check: {'PASS' if ok else 'FAIL'} {what}"
    results.append(line)
    print(line, flush=True)


def gradle(n):
    exe = str(ROOT / ("gradlew.bat" if sys.platform == "win32" else "gradlew"))
    out = ROOT / "build" / f"mods-test-{n}.log"
    out.parent.mkdir(exist_ok=True)
    with open(out, "w", encoding="utf-8") as f:
        subprocess.run([exe, f":client:{MC}:prodModsTest", "--console=plain"], cwd=ROOT, stdout=f, stderr=subprocess.STDOUT)
    return out.read_text(encoding="utf-8", errors="replace")


def log():
    return LOG.read_text(encoding="utf-8", errors="replace") if LOG.exists() else ""


def wait_for(text, seconds):
    end = time.time() + seconds
    while time.time() < end:
        if text in log():
            return True
        time.sleep(1)
    return False


def main():
    shutil.rmtree(RUN, ignore_errors=True)
    MODS.mkdir(parents=True)
    # CC's test hook that skips Minecraft's first-launch accessibility screen runs when options.txt is read,
    # and a fresh folder has none
    (RUN / "options.txt").write_text("onboardAccessibility:false" + chr(10), encoding="utf-8")
    # Launch 0: only the pack download (phase 0 quits at the title screen). Test Mod comes after: Fabric
    # refuses to start a mod whose dependency isn't there yet, before CC could download it
    phase = RUN / ".crystal" / "mods-test-phase"
    phase.parent.mkdir(parents=True)
    phase.write_text("0")
    text = gradle("0")
    check("launch 0: the pack downloaded and the game restarted once", "Crystal fast restart: +" in text)
    phase.unlink()
    with zipfile.ZipFile(MODS / "testmod.jar", "w") as z:
        z.writestr("fabric.mod.json", json.dumps({
            "schemaVersion": 1, "id": "testmod", "version": "1.0.0", "name": "Test Mod",
            "description": "A player's own mod that needs Krypton", "depends": {"krypton": "*"}}))

    gradle("A")
    check("phase 1 ran and pressed Restart now", "phase 1 done" in log())
    check("phase 2 started on its own (the helper) and pressed Restart now", wait_for("phase 2 done", 240))
    check("phase 3 started on its own and quit", wait_for("phase 3 done", 240))
    time.sleep(8)  # the helper renames once the game is gone
    gradle("B")
    check("launch B: phase 4 ran and pressed Restart now", "phase 4 done" in log())
    check("phases 5 to 7 started on their own", wait_for("END", 600))
    time.sleep(3)
    tmp = RUN / ".crystal" / "tmp"
    left = sorted(p.name for p in tmp.glob("*")) if tmp.exists() else []
    check(f"no argfiles or helper files left in .crystal/tmp ({left})", not any(n.endswith((".args", ".ops")) for n in left))

    for line in log().splitlines():
        if line.startswith("Crystal mods check: ") and ("PASS" in line or "FAIL" in line):
            print("  in game: " + line.split("Crystal mods check: ", 1)[1], flush=True)
    game = [l for l in log().splitlines() if " PASS " in f" {l} " or " FAIL " in f" {l} "]
    game_fail = [l for l in game if "FAIL" in l]
    check(f"every in-game check passed ({len(game) - len(game_fail)} of {len(game)})", game and not game_fail)
    ok = sum(1 for r in results if "PASS" in r)
    print(f"Crystal mods check: {ok} of {len(results)} passed", flush=True)
    sys.exit(0 if ok == len(results) else 1)


if __name__ == "__main__":
    main()
