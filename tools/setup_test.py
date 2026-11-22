"""M9 stage 1 self test (D-61): CC's first launch, run the way a launcher runs it (Loom's production run,
CC and Fabric API only), several times on one fresh game folder, client/run-setup/.

  1. First launch, with the player's own FerriteCore already in mods/: the setup window shows, the other
     pack mods download (FerriteCore isn't, two copies would stop Fabric), the game restarts once,
     and every pack mod is loaded at the title screen; Mod Menu adds no button.
  2. Second launch: nothing to download, no restart.
  3. The player deletes CC's Sodium: it is not downloaded again, the game starts without it and
     CC's Sodium patches stay off.
  4. An old record for Krypton whose file is already the pinned one: fixed without a download.
  5. An update: CC's Krypton under an old name and version. Windows won't delete the open old jar, so the
     new one waits as .crystal-next (Fabric ignores it) and a helper swaps it in once the game closes.
  6. The launch after: the update is recorded, nothing pending, exactly one Krypton.

"Crystal setup check" lines. Run:  python -I tools/setup_test.py
"""
import json
import pathlib
import re
import shutil
import subprocess
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
RUN = ROOT / "client" / "run-setup"
MODS = RUN / "mods"
STATE = RUN / ".crystal" / "modpack-state.json"
SHOT = ROOT / "client" / "run-setup" / "setup-window.png"
PACK = json.loads((ROOT / "client/src/main/resources/crystal/modpack.json").read_text(encoding="utf-8"))["mods"]
results = []


def check(what, ok):
    line = f"Crystal setup check: {'PASS' if ok else 'FAIL'} {what}"
    results.append(line)
    print(line, flush=True)


def launch(n, shot=False):
    gradle = str(ROOT / ("gradlew.bat" if sys.platform == "win32" else "gradlew"))
    cmd = [gradle, ":client:prodSetupTest", "--console=plain"]
    if shot:
        cmd.append(f"-PsetupShot={SHOT}")
    log = ROOT / "build" / f"setup-test-{n}.log"
    log.parent.mkdir(exist_ok=True)
    with open(log, "w", encoding="utf-8") as f:
        subprocess.run(cmd, cwd=ROOT, stdout=f, stderr=subprocess.STDOUT)
    text = log.read_text(encoding="utf-8", errors="replace")
    game = [l.split("Crystal setup check: ", 1)[1] for l in text.splitlines() if "Crystal setup check: " in l]
    for g in dict.fromkeys(game):
        print(f"  launch {n} in game: {g}", flush=True)
    return text, game


def state():
    return json.loads(STATE.read_text(encoding="utf-8"))


def game_ok(game):
    return any(re.match(r"\d+ of \d+ passed", g) for g in game) and not any(g.startswith("FAIL") for g in game)


def main():
    shutil.rmtree(RUN, ignore_errors=True)
    MODS.mkdir(parents=True)
    ferrite = next(m for m in PACK if m["id"] == "ferritecore")
    mine = ROOT / "build" / "modpack-check" / ferrite["file"]
    if not mine.exists():
        sys.exit("run python -I tools/pin_modpack.py first (it fills build/modpack-check)")
    shutil.copy(mine, MODS / "ferrite-mine.jar")

    text, game = launch(1, shot=True)
    downloads = re.findall(r"Crystal setup: Downloading (.+?) \(", text)
    added = re.findall(r"Crystal: added (.+?) \S+ to the mods folder", text)
    check(f"1. first launch downloads the pack except the player's FerriteCore ({len(set(added))} added: {sorted(set(added))})",
          len(set(added)) == len(PACK) - 1 and "FerriteCore" not in downloads)
    check("1. ...and restarts once before the window opens", text.count("Crystal fast restart: +") == 1)
    check(f"1. the setup window was drawn ({SHOT.name})", SHOT.exists())
    check("1. at the title screen every pack mod is loaded, no Mod Menu button", game_ok(game))
    check("1. FerriteCore stays the player's (not in CC's record)", "ferritecore" not in state()["installed"])

    text, game = launch(2)
    check("2. second launch: no download, no restart", "Crystal setup: Downloading" not in text and "Crystal fast restart: +" not in text)
    check("2. title screen checks", game_ok(game))

    sodium = state()["installed"]["sodium"]["file"]
    (MODS / sodium).unlink()
    text, game = launch(3)
    check("3. Sodium deleted by the player: not downloaded again", "Crystal setup: Downloading" not in text and "sodium" in state()["off"])
    check("3. the game starts without Sodium, its patches off", game_ok(game) and any("Sodium false, patches false" in g for g in game))

    s = state()
    s["installed"]["krypton"]["version"] = "0"
    STATE.write_text(json.dumps(s), encoding="utf-8")
    text, game = launch(4)
    pinned = next(m for m in PACK if m["id"] == "krypton")
    check("4. an old record whose file is already pinned: fixed, no download",
          "Crystal setup: Downloading" not in text and state()["installed"]["krypton"]["version"] == pinned["version"])

    s = state()
    old = MODS / "krypton-old.jar"
    (MODS / s["installed"]["krypton"]["file"]).rename(old)
    s["installed"]["krypton"] = {"file": old.name, "version": "0"}
    STATE.write_text(json.dumps(s), encoding="utf-8")
    text, game = launch(5)
    check("5. an update while the old Krypton is open: this launch keeps one copy and still starts",
          game_ok(game) and "the update of Krypton goes in when the game closes" in text)
    import time
    for _ in range(75):
        if not old.exists() and (MODS / pinned["file"]).exists():
            break
        time.sleep(0.2)
    krypton = sorted(p.name for p in MODS.iterdir() if "krypton" in p.name)
    check(f"5. ...and once the game closed, the helper swapped it in ({krypton})", krypton == [pinned["file"]])

    text, game = launch(6)
    s = state()
    check("6. next launch: the update is recorded, nothing pending, no download",
          s["installed"]["krypton"] == {"file": pinned["file"], "version": pinned["version"]} and not s.get("pending")
          and "Crystal setup: Downloading" not in text)
    check("6. title screen checks", game_ok(game))

    passed = sum(1 for r in results if " PASS " in r)
    print(f"Crystal setup check: {passed} of {len(results)} passed")


if __name__ == "__main__":
    main()
