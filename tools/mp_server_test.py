"""End-to-end multiplayer test: CC's server list, pinging, auto-reconnect and
kicks against a real Paper server with CrystalCore.

    python tools/mp_server_test.py

Starts the local test server from kit_server_test.py (offline mode, bound to
localhost, port 25599; EULA accepted by Edo for this server, D-29) and runs
`gradlew :client:runMpTest` against it. The client asks for things through
its log, and this script does them:

    CRYSTAL-MP: KILL   the server process is killed (a crash: the connection is lost)
    CRYSTAL-MP: START  the server is started again
    CRYSTAL-MP: KICK   the server kicks the test player (on purpose: never reconnected)

Prints the "Crystal mp check" lines at the end.
"""

import re
import subprocess
import sys
import threading
import time

import kit_server_test as kst


class Server:
    def __init__(self, jar):
        self.jar = jar
        self.proc = None
        self.ready = threading.Event()
        self.lines = []

    def start(self):
        self.ready.clear()
        self.proc = subprocess.Popen(["java", "-Xmx1G", "-jar", self.jar.name, "--nogui"], cwd=kst.DIR, stdin=subprocess.PIPE,
                                     stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, encoding="utf-8", errors="replace")
        proc = self.proc

        def pump():
            for line in proc.stdout:
                self.lines.append(line.rstrip())
                if re.search(r"Done \([\d.,]+s\)!", line):
                    self.ready.set()

        threading.Thread(target=pump, daemon=True).start()

    def command(self, cmd):
        if self.proc and self.proc.poll() is None:
            self.proc.stdin.write(cmd + "\n")
            self.proc.stdin.flush()

    def kill(self):
        if self.proc and self.proc.poll() is None:
            self.proc.kill()
            self.proc.wait(30)

    def stop(self):
        if self.proc and self.proc.poll() is None:
            self.command("stop")
            try:
                self.proc.wait(60)
            except subprocess.TimeoutExpired:
                self.proc.kill()


def check_recordings(files):
    """The Fight Recorder on a real server: every session saved, as multiplayer, with tick frames, no names."""
    import json
    def check(what, ok):
        print(f"Crystal recorder check: {'PASS' if ok else 'FAIL'} real server: {what}")
    check(f"sessions saved ({len(files)} files)", len(files) >= 1)
    for f in files:
        lines = [json.loads(l) for l in f.read_text(encoding="utf-8").splitlines() if l.strip()]
        start = next((e for e in lines if e["e"] == "start"), {})
        ticks = sum(1 for e in lines if e["e"] == "tick")
        end = next((e for e in lines if e["e"] == "end"), {})
        text = f.read_text(encoding="utf-8")
        check(f"{f.name}: multiplayer, Minecraft CPVP ({start.get('where')}, {start.get('ruleset')}), "
              f"{ticks} tick frames, ended by {end.get('why')}, no names",
              start.get("where") == "multiplayer" and start.get("ruleset") == "cpvp" and ticks > 20
              and end.get("why") is not None and kst.PLAYER not in text)


def main():
    kst.setup()
    server = Server(kst.paper_jar())
    server.start()
    try:
        if not server.ready.wait(600):
            print("\n".join(server.lines[-30:]))
            sys.exit("Paper didn't start within 10 minutes")
        print(f"Paper is up on localhost:{kst.PORT}; running the multiplayer test")
        log_path = kst.DIR / "client-mp.log"
        cmd = [str(kst.ROOT / ("gradlew.bat" if sys.platform == "win32" else "gradlew")), ":client:runMpTest",
               f"-PmpServer=localhost:{kst.PORT}", "--console=plain"]
        # --recorder: the temporary Fight Recorder (D-56) rides along and records every session on the server
        recorder = "--recorder" in sys.argv
        rec_dir = kst.ROOT / "client" / "run" / "crystal-recordings"
        rec_before = set(rec_dir.glob("*.jsonl")) if rec_dir.is_dir() else set()
        if recorder:
            cmd.append("-PwithRecorder")
        with open(log_path, "w", encoding="utf-8") as log:
            client = subprocess.Popen(cmd, cwd=kst.ROOT, stdout=log, stderr=subprocess.STDOUT)
            done = set()
            while client.poll() is None:
                time.sleep(0.3)
                text = log_path.read_text(encoding="utf-8", errors="replace")
                for marker in re.findall(r"CRYSTAL-MP: (\w+) (\d+)", text):
                    if marker in done:
                        continue
                    done.add(marker)
                    what = marker[0]
                    print("client asks:", what)
                    if what == "KILL":
                        server.kill()
                    elif what == "START":
                        server.start()
                    elif what == "KICK":
                        server.command(f"kick {kst.PLAYER} Kicked by the test")
        seen = set()
        for line in log_path.read_text(encoding="utf-8", errors="replace").splitlines():
            m = re.search(r"Crystal mp check: (.*)", line)
            if m and m.group(1) not in seen:
                seen.add(m.group(1))
                print(m.group(1))
        if recorder:
            check_recordings(sorted(set(rec_dir.glob("*.jsonl")) - rec_before))
    finally:
        server.stop()


if __name__ == "__main__":
    main()
