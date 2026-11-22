"""Reads Fight Recorder files (D-56) and turns each fight into numbers and, on request, a timeline.

    python tools/analyze_recording.py <file.jsonl | folder> [more...] [--timeline]

Reads format 1 (the first recorder: clicks, look, crystals, pops) and format 2 (everything: blocks,
damage with its cause, inventory, keys, entities). Per fight:
  opponent           the one you really fought: most damage and pops between you (format 2), else
                     the one closest to you the longest; everyone else near is the crowd
  clicks             hits, crystal breaks and right-clicks on blocks; busiest second; median of busy seconds
  anchors            yours and theirs: how many, place -> set off, charge -> set off
  crystals           placed, broken, place -> break, d-tap gap
  hits               sword hits on players, hit -> crystal, crystals per hit-up
  damage by cause    to you and to them, per kind (crystal, anchor, sword...), format 2
  totems             pops each side, totem back in hand after your pop, inventory opened (refills)
  turn speed         degrees a tick, yours and theirs
--timeline adds the fight moment by moment: pops, anchors set off, crystals, hits, refills, gapples, pearls.
"""
import json
import math
import os
import statistics
import sys
from collections import Counter, defaultdict

TICK_MS = 50
FACE = {"north": (0, 0, -1), "south": (0, 0, 1), "east": (1, 0, 0), "west": (-1, 0, 0), "up": (0, 1, 0), "down": (0, -1, 0)}


def load(path):
    with open(path, encoding="utf-8") as f:
        return [json.loads(line) for line in f if line.strip()]


def item(s):
    """'end_crystalx64' -> 'end_crystal'."""
    if not s:
        return ""
    head, _, tail = s.rpartition("x")
    return head if head and tail.isdigit() else s


def ms(ticks):
    return f"{ticks * TICK_MS:.0f} ms"


def summary(values):
    if not values:
        return "none"
    return f"median {ms(statistics.median(values))}, fastest {ms(min(values))}, n={len(values)}"


def clock(t):
    s = t / 20
    return f"{int(s // 60)}:{s % 60:04.1f}"


def turn(prev, cur):
    dy = (cur["yaw"] - prev["yaw"] + 180) % 360 - 180
    return math.hypot(dy, cur["pitch"] - prev["pitch"])


def turns(v):
    moving = sorted(x for x in v if x > 0.5)
    if not moving:
        return "none"
    p = lambda q: moving[min(len(moving) - 1, int(q * (len(moving) - 1)))]
    return f"median {statistics.median(moving):.1f}, 90% {p(0.9):.1f}, 99% {p(0.99):.1f}, fastest {moving[-1]:.1f} degrees a tick"


def dist(a, b):
    return math.dist(a, b)


class Fight:
    def __init__(self, events):
        self.ev = events
        self.start = events[0]
        self.format = self.start.get("format", 1)
        self.length = max(e["t"] for e in events) or 1
        self.ticks = [e for e in events if e["e"] == "tick"]
        self.frame = {e["t"]: e for e in self.ticks}
        self.by = defaultdict(list)
        for e in events:
            self.by[e["e"]].append(e)
        self.opponent = self.find_opponent()

    # ---------------------------------------------------------------- who you fought
    def find_opponent(self):
        score = Counter()
        for d in self.by["damage"]:
            if d["who"] == "me" and d.get("by", "").startswith("opponent"):
                score[d["by"]] += 3
            if d["who"].startswith("opponent") and d.get("by") == "me":
                score[d["who"]] += 3
        for p in self.by["pop"]:
            if p["who"].startswith("opponent"):
                score[p["who"]] += 2
        # Time spent close (within 6 blocks)
        for f in self.ticks:
            for o in f["op"]:
                if dist(o["p"], f["me"]["p"]) < 6:
                    score[o["who"]] += 0.02
        return score.most_common(1)[0][0] if score else None

    def op_at(self, t, who=None):
        f = self.frame.get(t)
        if not f:
            return None
        for o in f["op"]:
            if o["who"] == (who or self.opponent):
                return o
        return None

    def nearest_player(self, t, at):
        """'me' or the opponent label nearest to a point at tick t."""
        f = self.frame.get(t) or self.frame.get(t - 1)
        if not f:
            return None
        best, who = dist(f["me"]["p"], at), "me"
        for o in f["op"]:
            d = dist(o["p"], at)
            if d < best:
                best, who = d, o["who"]
        return who

    # ---------------------------------------------------------------- clicks
    def clicks(self):
        ts = [e["t"] for e in self.ev if e["e"] in ("hit", "break", "attack", "use_block")]
        per_second = Counter(t // 20 for t in ts)
        busy = [n for n in per_second.values() if n >= 2]
        burst = max((sum(1 for u in ts if t <= u < t + 20) for t in ts), default=0)
        return {"clicks": len(ts), "busiest second": burst,
                "busy seconds (median clicks)": statistics.median(busy) if busy else 0}

    # ---------------------------------------------------------------- anchors
    def anchors(self):
        mine_place = {}
        for u in self.by["use_block"]:
            if item(u["item"]) == "respawn_anchor":
                o = FACE.get(u["face"].lower(), (0, 0, 0))
                mine_place[tuple(p + d for p, d in zip(u["pos"], o))] = u["t"]
        cycles = {"me": [], "them": []}
        charge_to_blow = {"me": [], "them": []}
        count = Counter()
        if self.format >= 2:
            live = {}
            for b in self.by["block"]:
                pos, st = tuple(b["pos"]), b["state"]
                if st.startswith("respawn_anchor"):
                    if pos not in live:
                        placed_by = "me" if 0 <= b["t"] - mine_place.get(pos, -99) <= 3 else self.nearest_player(b["t"], [c + 0.5 for c in pos])
                        side = "me" if placed_by == "me" else "them"
                        live[pos] = {"t": b["t"], "side": side, "charged": None}
                        count[side] += 1
                    elif "charges=0" not in st and live[pos]["charged"] is None:
                        live[pos]["charged"] = b["t"]
                elif pos in live and st == "air":
                    a = live.pop(pos)
                    if a["charged"] is not None:
                        cycles[a["side"]].append(b["t"] - a["t"])
                        charge_to_blow[a["side"]].append(b["t"] - a["charged"])
        else:
            # Format 1: only your own clicks are known
            placed = {}
            for u in self.by["use_block"]:
                it = item(u["item"])
                o = FACE.get(u["face"].lower(), (0, 0, 0))
                p = tuple(u["pos"])
                if it == "respawn_anchor":
                    placed[tuple(a + d for a, d in zip(p, o))] = [u["t"], None]
                    count["me"] += 1
                elif it == "glowstone" and p in placed and placed[p][1] is None:
                    placed[p][1] = u["t"]
                elif it not in ("glowstone", "respawn_anchor", "obsidian", "end_crystal") and p in placed and placed[p][1] is not None:
                    t0, tc = placed.pop(p)
                    cycles["me"].append(u["t"] - t0)
                    charge_to_blow["me"].append(u["t"] - tc)
        out = {}
        for side, name in (("me", "yours"), ("them", "theirs")):
            if side == "them" and self.format < 2:
                continue
            out[f"anchors {name}"] = (f"{count[side]} ({count[side] / (self.length / 1200):.1f} a minute); place -> set off "
                                      f"{summary(cycles[side])}; charge -> set off {summary(charge_to_blow[side])}")
        return out

    # ---------------------------------------------------------------- crystals and hits
    def crystals(self):
        adds = [e for e in self.ev if e["e"] in ("crystal_add",) or (e["e"] == "entity_add" and e.get("type") == "end_crystal")]
        places = [u for u in self.by["use_block"] if item(u["item"]) == "end_crystal"]
        mine = {}
        for p in places:
            top = [p["pos"][0] + 0.5, p["pos"][1] + 1, p["pos"][2] + 0.5]
            for a in adds:
                if 0 <= a["t"] - p["t"] <= 3 and dist(a["pos"], top) < 0.8 and a["id"] not in mine:
                    mine[a["id"]] = (p["t"], tuple(p["pos"]))
                    break
        breaks = self.by["break"]
        place_break = [b["t"] - mine[b["id"]][0] for b in breaks if b.get("id") in mine]
        bases = [(b["t"], mine[b["id"]][1]) for b in breaks if b.get("id") in mine]
        dtap = [b2[0] - b1[0] for b1, b2 in zip(bases, bases[1:]) if b1[1] == b2[1] and 0 < b2[0] - b1[0] <= 10]
        hits = [h for h in self.by["hit"]]
        hit_crystal = []
        per_hit = []
        for h in hits:
            nxt = [b["t"] - h["t"] for b in breaks if 0 <= b["t"] - h["t"] <= 20]
            if nxt:
                hit_crystal.append(min(nxt))
            who = h.get("who") or self.opponent
            t, lifted = h["t"] + 1, False
            while t <= h["t"] + 40:
                o = self.op_at(t, who)
                if o is not None and not o["g"]:
                    lifted = True
                if lifted and o is not None and o["g"]:
                    break
                t += 1
            if lifted:
                per_hit.append(sum(1 for b in breaks if h["t"] <= b["t"] <= t))
        return {"crystals": f"{len(places)} placed, {len(breaks)} broken; place -> break {summary(place_break)}; d-tap gap {summary(dtap)}",
                "sword hits": f"{len(hits)}; hit -> crystal {summary(hit_crystal)}; crystals per hit-up "
                              + (f"{statistics.mean(per_hit):.2f} over {len(per_hit)}" if per_hit else "none")}

    # ---------------------------------------------------------------- damage and totems
    def damage(self):
        if self.format < 2:
            return {}
        to_me, to_them = Counter(), Counter()
        for d in self.by["damage"]:
            if d["who"] == "me":
                to_me[d["type"]] += 1
            elif d["who"] == self.opponent:
                to_them[d["type"]] += 1
        lost = 0.0
        for a, b in zip(self.ticks, self.ticks[1:]):
            lost += max(0.0, (a["hp"] + a["abs"]) - (b["hp"] + b["abs"]))
        return {"hits taken by cause": dict(to_me.most_common()), "hits dealt by cause": dict(to_them.most_common()),
                "health lost a second": round(lost / (self.length / 20), 2)}

    def totems(self):
        pops = self.by["pop"]
        back = []
        for p in pops:
            if p["who"] != "me":
                continue
            for f in self.ticks:
                if f["t"] > p["t"] and item(f["off"]) == "totem_of_undying":
                    back.append(f["t"] - p["t"])
                    break
        refills = sum(1 for s in self.by["screen"] if s["screen"] in ("inventory", "container"))
        gapples = sum(1 for e in self.by["use_stop"] if item(e["item"]) == "golden_apple")
        pearls = sum(1 for e in self.by["use_item"] if item(e["item"]) == "ender_pearl")
        return {"pops": f"you {sum(1 for p in pops if p['who'] == 'me')}, opponent {sum(1 for p in pops if p['who'] == self.opponent)}, "
                        f"crowd {sum(1 for p in pops if p['who'] not in ('me', self.opponent))}",
                "totem back in hand": summary(back), "inventory opened": refills, "gapples": gapples, "pearls": pearls}

    def turning(self):
        mine, theirs = [], []
        for a, b in zip(self.ticks, self.ticks[1:]):
            if b["t"] - a["t"] != 1:
                continue
            mine.append(turn(a["me"], b["me"]))
            pa, pb = self.op_at(a["t"]), self.op_at(b["t"])
            if pa and pb:
                theirs.append(turn(pa, pb))
        return {"your turn speed": turns(mine), "their turn speed": turns(theirs)}

    def report(self):
        out = {"length": f"{self.length / 20:.1f} s", "format": self.format,
               "opponent": self.opponent,
               "crowd": len({o["who"] for f in self.ticks for o in f["op"]} - {self.opponent})}
        for part in (self.clicks(), self.anchors(), self.crystals(), self.damage(), self.totems(), self.turning()):
            out.update(part)
        return out

    # ---------------------------------------------------------------- timeline
    def timeline(self):
        rows = []
        anchors = set()
        mine_place = {}
        for u in self.by["use_block"]:
            if item(u["item"]) == "respawn_anchor":
                o = FACE.get(u["face"].lower(), (0, 0, 0))
                mine_place[tuple(p + d for p, d in zip(u["pos"], o))] = u["t"]
        for e in self.ev:
            if e["e"] == "block":
                pos = tuple(e["pos"])
                if e["state"].startswith("respawn_anchor") and pos not in anchors:
                    anchors.add(pos)
                    if 0 <= e["t"] - mine_place.get(pos, -99) <= 3:
                        who = "you"
                    else:
                        who = f"probably {self.nearest_player(e['t'], [c + 0.5 for c in pos])}"
                    rows.append((e["t"], f"anchor placed at {list(pos)} by {who}"))
                elif e["state"] == "air" and pos in anchors:
                    anchors.discard(pos)
                    rows.append((e["t"], f"anchor at {list(pos)} set off"))
                continue
            t, k = e["t"], e["e"]
            if k == "pop":
                rows.append((t, f"POP {e['who']}"))
            elif k == "hit":
                rows.append((t, f"you hit {e.get('who', '?')}" + (" (sprint)" if e.get("sprint") else "") + (" (crit)" if e.get("fall", 0) > 0 and not e.get("g", True) else "")))
            elif k == "break":
                rows.append((t, "you break a crystal"))
            elif k == "explode":
                rows.append((t, "blast" + (f", pushed you {math.hypot(*e['push']):.2f}" if e.get("push") else "")))
            elif k == "damage" and (e["who"] == "me" or e["who"] == self.opponent):
                rows.append((t, f"{e['who']} hurt: {e['type']}" + (f" by {e['by']}" if e.get("by") else "") + (f", hp {e['hp']}" if "hp" in e else "")))
            elif k == "screen" and e["screen"]:
                rows.append((t, f"screen: {e['screen']}"))
            elif k == "use_start" and item(e["item"]) == "golden_apple":
                rows.append((t, "you start a gapple"))
            elif k == "use_item" and item(e["item"]) == "ender_pearl":
                rows.append((t, "you throw a pearl"))
            elif k == "offhand":
                rows.append((t, f"off-hand: {item(e['from']) or 'empty'} -> {item(e['to']) or 'empty'}"))
        return "\n".join(f"    {clock(t)}  {text}" for t, text in rows)


def files(args):
    for a in args:
        if os.path.isdir(a):
            for n in sorted(os.listdir(a)):
                if n.endswith(".jsonl"):
                    yield os.path.join(a, n)
        elif a.endswith(".jsonl"):
            yield a


def main():
    args = [a for a in sys.argv[1:] if not a.startswith("--")]
    paths = list(files(args))
    if not paths:
        print(__doc__)
        sys.exit(1)
    for p in paths:
        f = Fight(load(p))
        print(f"== {os.path.basename(p)}")
        for k, v in f.report().items():
            print(f"  {k}: {v}")
        if "--timeline" in sys.argv:
            print("  timeline:")
            print(f.timeline())


if __name__ == "__main__":
    main()
