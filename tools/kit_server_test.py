"""End-to-end kit test: a real Paper server with CrystalCore, joined by the
kit self test.

    python tools/kit_server_test.py

Builds CrystalCore, downloads Paper (hash-checked, cached in
build/paper-test/), starts a local offline-mode server on port 25599 that
allows the tt and delve kit rule sets, runs `gradlew :client:runKitTest`
against it, stops the server and prints the "Crystal kit check" lines and
CrystalCore's own log lines.

The test server's eula.txt is written with eula=true: Edo accepted the
Minecraft EULA for this local test server on Nov 16, 2026 (DECISIONS D-29).
Nothing here is reachable from outside: offline mode, bound to localhost.
"""

import hashlib
import json
import os
import pathlib
import re
import shutil
import subprocess
import sys
import threading
import time
import urllib.request
import uuid

ROOT = pathlib.Path(__file__).resolve().parent.parent
# Minecraft version to test (M10): --mc 26.3; 1.21.11 by default
MC = sys.argv[sys.argv.index("--mc") + 1] if "--mc" in sys.argv else "1.21.11"
# One folder per version: a world a newer server has opened won't load on an older one
DIR = ROOT / "build/paper-test" / MC
# Paper for the game's own version: a 26.3 game can't join a 1.21.11 server
VERSION = MC


def java():
    """Java for Paper: 26.x needs 25, 1.21.x 21 or newer. The Java 25 Gradle downloaded runs both; the
    first java on PATH may be any version (Oracle's java8path puts Java 8 first)."""
    exe = "java.exe" if os.name == "nt" else "java"
    for home in sorted((pathlib.Path.home() / ".gradle" / "jdks").glob("*adoptium-25*")):
        if (home / "bin" / exe).is_file():
            return str(home / "bin" / exe)
    return "java"


JAVA = java()
PORT = 25599
PLAYER = "CrystalTest"
AGENT = "dodos-crystal-client-kit-test"


def gradle(*args, log=None):
    cmd = [str(ROOT / "gradlew.bat")] if os.name == "nt" else [str(ROOT / "gradlew")]
    return subprocess.run(cmd + list(args) + ["--console=plain"], cwd=ROOT, stdout=log, stderr=subprocess.STDOUT)


def fetch_json(url):
    req = urllib.request.Request(url, headers={"User-Agent": AGENT})
    with urllib.request.urlopen(req, timeout=60) as r:
        return json.load(r)


def paper_jar():
    builds = fetch_json(f"https://fill.papermc.io/v3/projects/paper/versions/{VERSION}/builds")
    stable = [b for b in builds if b.get("channel") == "STABLE"] or builds
    build = max(stable, key=lambda b: b["id"])
    dl = build["downloads"]["server:default"]
    jar = DIR / dl["name"]
    sha = dl["checksums"]["sha256"]
    if not jar.exists() or hashlib.sha256(jar.read_bytes()).hexdigest() != sha:
        print(f"downloading Paper {VERSION} build {build['id']}")
        req = urllib.request.Request(dl["url"], headers={"User-Agent": AGENT})
        with urllib.request.urlopen(req, timeout=300) as r:
            data = r.read()
        if hashlib.sha256(data).hexdigest() != sha:
            sys.exit("Paper download failed its sha256 check")
        jar.write_bytes(data)
    return jar


def offline_uuid(name):
    # Java's UUID.nameUUIDFromBytes("OfflinePlayer:" + name): MD5, version 3
    h = bytearray(hashlib.md5(("OfflinePlayer:" + name).encode()).digest())
    h[6] = (h[6] & 0x0F) | 0x30
    h[8] = (h[8] & 0x3F) | 0x80
    return str(uuid.UUID(bytes=bytes(h)))


def setup():
    DIR.mkdir(parents=True, exist_ok=True)
    if gradle(":core:jar").returncode != 0:
        sys.exit("CrystalCore didn't build")
    core = max((ROOT / "core/build/libs").glob("crystal-core*.jar"), key=lambda p: p.stat().st_mtime)
    plugins = DIR / "plugins"
    plugins.mkdir(exist_ok=True)
    for old in plugins.glob("crystal-core*.jar"):
        old.unlink()
    shutil.copy(core, plugins / core.name)
    (plugins / "CrystalCore").mkdir(exist_ok=True)
    (plugins / "CrystalCore/config.yml").write_text("kit-rules:\n  - tt\n  - delve\n", encoding="utf-8")
    (DIR / "eula.txt").write_text("# Accepted by Edo for this local test server, Nov 16 2026 (D-29)\neula=true\n", encoding="utf-8")
    (DIR / "server.properties").write_text("\n".join([
        f"server-port={PORT}", "server-ip=127.0.0.1", "online-mode=false", "enforce-secure-profile=false",
        "level-type=minecraft\\:flat", "generate-structures=false", "spawn-protection=0", "max-players=2",
        "view-distance=4", "simulation-distance=4", "motd=Crystal kit test", "gamemode=survival",
    ]) + "\n", encoding="utf-8")
    (DIR / "ops.json").write_text(json.dumps([{"uuid": offline_uuid(PLAYER), "name": PLAYER, "level": 4,
                                               "bypassesPlayerLimit": False}], indent=2), encoding="utf-8")


def main():
    setup()
    jar = paper_jar()
    server = subprocess.Popen([JAVA, "-Xmx1G", "-jar", jar.name, "--nogui"], cwd=DIR, stdin=subprocess.PIPE,
                              stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, encoding="utf-8", errors="replace")
    lines = []
    ready = threading.Event()

    def pump():
        for line in server.stdout:
            lines.append(line.rstrip())
            if re.search(r"Done \([\d.,]+s\)!", line):
                ready.set()

    threading.Thread(target=pump, daemon=True).start()
    try:
        if not ready.wait(600):
            print("\n".join(lines[-30:]))
            sys.exit("Paper didn't start within 10 minutes")
        print(f"Paper is up on localhost:{PORT}; running the kit test")
        log_path = DIR / "client.log"
        with open(log_path, "w", encoding="utf-8") as log:
            gradle(f":client:{MC}:runKitTest", f"-PkitServer=localhost:{PORT}", log=log)
        client = log_path.read_text(encoding="utf-8", errors="replace").splitlines()
        seen = set()
        for line in client:
            m = re.search(r"Crystal kit check: (.*)", line)
            if m and m.group(1) not in seen:
                seen.add(m.group(1))
                print(m.group(1))
        print("--- CrystalCore")
        for line in lines:
            if "CrystalCore" in line and ("Gave" in line or "Refused" in line or "joined" in line or "allowed" in line):
                print(line)
    finally:
        if server.poll() is None:
            server.stdin.write("stop\n")
            server.stdin.flush()
            try:
                server.wait(60)
            except subprocess.TimeoutExpired:
                server.kill()


if __name__ == "__main__":
    main()
