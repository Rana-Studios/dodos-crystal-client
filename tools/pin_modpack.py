"""Pins CC's optimization pack (M9, D-01, D-61): for each mod, the Modrinth version for one Minecraft
version on Fabric, its file, size and sha512, and the mod id inside the jar. Writes
client/src/main/resources/crystal/modpack-<minecraft>.json; each version's jar carries its own as
crystal/modpack.json (client/build.gradle), which CC reads on first launch to download the pack (M10).

Run it to refresh the file from the pinned versions:  python -I tools/pin_modpack.py [--mc 26.3]
Move the pins to the newest versions:                python -I tools/pin_modpack.py --update [--mc 26.3]
A mod with no Fabric build for that Minecraft version is left out of that version's pack and named
in the output; Sodium never is (CC's terrain shader patch is written for an exact Sodium version).
Every jar is downloaded once into build/modpack-check/ (its own folder, read as data only) to read
its fabric.mod.json: the mod id CC looks for, and its required dependencies, which must all be in
the pack, in Minecraft or in Fabric (a mod needing something else would crash the game).

Each entry also carries what Fabric checks before any mod runs (D-63): the mod's own version, what it
provides, needs ("depends") and refuses ("breaks"), with their version ranges. CC checks those against
the player's mods before downloading, because Fabric refuses to start a game that breaks one of them.
"""
import hashlib
import json
import pathlib
import sys
import urllib.request
import zipfile

ROOT = pathlib.Path(__file__).resolve().parent.parent
GAME = sys.argv[sys.argv.index("--mc") + 1] if "--mc" in sys.argv else "1.21.11"
OUT = ROOT / "client" / "src" / "main" / "resources" / "crystal" / f"modpack-{GAME}.json"
CHECK = ROOT / "build" / "modpack-check"
# The Sodium version CC's terrain patch is written for, per Minecraft version (client/versions/*/gradle.properties)
SODIUM = {"1.21.11": "mc1.21.11-0.8.14-fabric", "26.3": "mc26.3-0.9.3-fabric"}
UA = {"User-Agent": "dodos-crystal-client-build (modpack pin)"}

# Modrinth project, and an exact version number when CC needs one (its Sodium mixins target 0.8.14)
PACK = [
    ("sodium", SODIUM.get(GAME), "Faster rendering"),
    ("lithium", None, "Faster game logic (practice worlds run on your computer)"),
    ("ferrite-core", None, "Less memory"),
    ("immediatelyfast", None, "Faster HUD, text and GUI drawing"),
    ("entityculling", None, "Skips entities you can't see"),
    ("moreculling", None, "Skips block faces you can't see"),
    ("cloth-config", None, "Settings library MoreCulling needs"),
    ("badoptimizations", None, "Small speed-ups all over"),
    ("krypton", None, "Faster networking"),
    ("modmenu", None, "Opens other mods' settings from CC's Mods screen"),
]
# Mods that do a pack mod's job, so CC shows "Replaced by X" rather than "Doesn't work with X" (D-63).
# Only mods the pack mod itself refuses to run with count (its "breaks")
SAME_JOB = {"sodium": ["vulkanmod", "embeddium", "canvas", "optifabric"]}
# Ids every Fabric game has: Minecraft, Java, the loader (which has carried MixinExtras since 0.15), Fabric API and
# its modules
PROVIDED = {"minecraft", "java", "fabricloader", "mixinextras", "fabric", "fabric-api"}


def get(url):
    with urllib.request.urlopen(urllib.request.Request(url, headers=UA), timeout=60) as r:
        return r.read()


def ranges(deps):
    """{"id": "range" or ["range", ...]} as {"id": ["range", ...]}."""
    return {k: ([v] if isinstance(v, str) else list(v)) for k, v in (deps or {}).items()}


def main():
    update = "--update" in sys.argv
    pinned = {}
    if OUT.exists() and not update:
        pinned = {m["project"]: m["versionId"] for m in json.loads(OUT.read_text(encoding="utf-8"))["mods"]}
    CHECK.mkdir(parents=True, exist_ok=True)
    out = []
    ids = set()
    needs = {}
    for slug, exact, job in PACK:
        project = json.loads(get(f"https://api.modrinth.com/v2/project/{slug}"))
        versions = json.loads(get(f"https://api.modrinth.com/v2/project/{slug}/version"
                                  f"?game_versions=%5B%22{GAME}%22%5D&loaders=%5B%22fabric%22%5D"))
        if slug in pinned:
            versions = [json.loads(get(f"https://api.modrinth.com/v2/version/{pinned[slug]}"))]
        elif exact:
            versions = [v for v in versions if v["version_number"] == exact]
        else:
            versions = [v for v in versions if v["version_type"] == "release"] or versions
        if not versions:
            if slug == "sodium":
                sys.exit(f"{slug}: no Fabric version {exact} for {GAME}")
            print(f"{slug:18} left out: no Fabric version for {GAME}")
            continue
        v = versions[0]  # newest first
        f = next(x for x in v["files"] if x["primary"])
        jar = CHECK / f["filename"]
        if not jar.exists() or hashlib.sha512(jar.read_bytes()).hexdigest() != f["hashes"]["sha512"]:
            jar.write_bytes(get(f["url"]))
        data = jar.read_bytes()
        assert hashlib.sha512(data).hexdigest() == f["hashes"]["sha512"], f"{slug}: hash mismatch"
        with zipfile.ZipFile(jar) as z:
            meta = json.loads(z.read("fabric.mod.json").decode("utf-8"), strict=False)
            nested = []
            for n in meta.get("jars", []):
                try:
                    with zipfile.ZipFile(z.open(n["file"])) as inner:
                        m2 = json.loads(inner.read("fabric.mod.json").decode("utf-8"), strict=False)
                        nested.append(m2["id"])
                        nested.extend(m2.get("provides", []))
                except (KeyError, zipfile.BadZipFile):
                    pass
        mod_id = meta["id"]
        ids.update([mod_id, *meta.get("provides", []), *nested])
        breaks = ranges(meta.get("breaks"))
        for other in SAME_JOB.get(mod_id, []):
            if other not in breaks:
                sys.exit(f"{mod_id}: no longer refuses {other}, so SAME_JOB is out of date")
        needs[mod_id] = sorted(k for k in meta.get("depends", {}) if not k.startswith("fabric-"))
        out.append({
            "id": mod_id,
            "name": meta.get("name", project["title"]),
            "job": job,
            "project": slug,
            "version": v["version_number"],
            "versionId": v["id"],
            "file": f["filename"],
            "url": f["url"],
            "size": f["size"],
            "sha512": f["hashes"]["sha512"],
            "license": project["license"]["id"],
            "modVersion": meta["version"],
            "provides": sorted(meta.get("provides", [])),
            "nested": sorted(set(nested)),
            "depends": ranges(meta.get("depends")),
            "breaks": breaks,
            "sameJob": SAME_JOB.get(mod_id, []),
        })
        print(f"{mod_id:18} {v['version_number']:32} {f['size'] / 1e6:5.2f} MB  {project['license']['id']}  needs {needs[mod_id]}")
    missing = {m: [d for d in deps if d not in ids | PROVIDED] for m, deps in needs.items()}
    missing = {m: d for m, d in missing.items() if d}
    if missing:
        sys.exit(f"required dependencies outside the pack: {missing}")
    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_text(json.dumps({"minecraft": GAME, "mods": out}, indent=2) + "\n", encoding="utf-8")
    print(f"wrote {OUT.relative_to(ROOT)}: {len(out)} mods, {sum(m['size'] for m in out) / 1e6:.1f} MB")


if __name__ == "__main__":
    main()
