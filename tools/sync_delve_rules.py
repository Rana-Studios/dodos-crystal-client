"""Copies the live Delve rules from Edo1811/delve-pvp-mc into this repo.

Run at the start of every milestone (and whenever the live server changes):

    python tools/sync_delve_rules.py

Needs the GitHub CLI (gh), logged in with access to delve-pvp-mc. Writes:

  client/src/test/resources/delve-live/   the live configs, the plugins' default
                                          configs and DelveCombat.java, which
                                          DelveRulesMatchTest compares against
                                          CC's delve-rules.json; the arena
                                          plugin's DelveItems.java, KitManager.java
                                          and config, which DelveKitMatchTest
                                          compares against CC's Delve kit rules
  client/src/main/resources/assets/crystal/textures/delve/anchor_NN.png
                                          the live anchor charge textures

Then run ./gradlew :client:test. A failing DelveRulesMatchTest means the live
server changed: update delve-rules.json (and the code if a rule changed shape).
A failing DelveKitMatchTest means live's kit items or default kit changed:
update protocol/.../kit/DelveKitItems.java or DefaultKits.delve().
"""

import base64
import json
import pathlib
import subprocess
import sys

REPO = "Edo1811/delve-pvp-mc"
ROOT = pathlib.Path(__file__).resolve().parent.parent
LIVE = ROOT / "client/src/test/resources/delve-live"
TEXTURES = ROOT / "client/src/main/resources/assets/crystal/textures/delve"

FILES = {
    "server/plugins/CrystalCombat/config.yml": "crystal-combat.live.yml",
    "plugins/crystal-combat/src/main/resources/config.yml": "crystal-combat.defaults.yml",
    "server/plugins/CrystalOptimizer/config.yml": "crystal-optimizer.live.yml",
    "plugins/crystal-optimizer/src/main/resources/config.yml": "crystal-optimizer.defaults.yml",
    "plugins/crystal-combat/src/main/java/de/example/crystalcombat/DelveCombat.java": "DelveCombat.java.txt",
    "plugins/crystal-combat/src/main/java/de/example/crystalcombat/CrystalCombatPlugin.java": "CrystalCombatPlugin.java.txt",
    "plugins/crystal-arena/src/main/java/de/example/crystalarena/kit/DelveItems.java": "DelveItems.java.txt",
    "plugins/crystal-arena/src/main/java/de/example/crystalarena/kit/KitManager.java": "KitManager.java.txt",
    "server/plugins/CrystalArena/config.yml": "crystal-arena.live.yml",
}
ANCHOR_CHARGES = 16


def gh(*args):
    out = subprocess.run(["gh", *args], capture_output=True, check=True)
    return out.stdout


def fetch(path, ref):
    data = json.loads(gh("api", f"repos/{REPO}/contents/{path}?ref={ref}"))
    return base64.b64decode(data["content"])


def main():
    ref = json.loads(gh("api", f"repos/{REPO}/commits/main"))["sha"]
    LIVE.mkdir(parents=True, exist_ok=True)
    TEXTURES.mkdir(parents=True, exist_ok=True)
    for src, dst in FILES.items():
        (LIVE / dst).write_bytes(fetch(src, ref))
    for c in range(ANCHOR_CHARGES + 1):
        name = f"anchor_{c:02d}.png"
        (TEXTURES / name).write_bytes(fetch(f"pack/assets/delve/textures/block/{name}", ref))
    (LIVE / "SOURCE.txt").write_text(f"{REPO} @ {ref}\n", encoding="utf-8")
    print(f"synced {len(FILES)} files and {ANCHOR_CHARGES + 1} textures from {REPO} @ {ref[:10]}")


if __name__ == "__main__":
    try:
        main()
    except subprocess.CalledProcessError as e:
        sys.exit(f"gh failed: {e.stderr.decode(errors='replace').strip()}")
