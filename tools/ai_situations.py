"""Every situation the AI Combat bot can be in, and what it does (the fight script, D-58).

    python tools/ai_situations.py              summary: each outcome, how many situations lead to it, what comes next
    python tools/ai_situations.py --csv FILE   every situation as one row (about 41,500), for searching

The rules below are checked in the same order as Engine.java (decide, script, defend); the first
that fits wins. Change a rule in the engine, change it here, run it again.
"""
import csv
import itertools
import sys
from collections import Counter

FACTS = {
    "refill": ["no", "yes"],                # a totem popped or a hotbar item ran out
    "armour": ["ok", "breaking"],           # its worst armour piece at 30% or less
    "lit_anchor": ["no", "hits hard"],      # a charged anchor in reach that pops you or does 3+ hearts
    "ammo": ["left", "out"],                # out = no crystal and no anchor in its hotbar, inventory or off-hand (D-71)
    "phase": ["opener", "midgame", "endgame"],  # endgame = the bot has 1 or 2 totems left
    "height": ["bot below", "level", "bot above"],
    "your_ledge": ["no", "within 2"],       # you're within 2 blocks of a drop
    "your_save": ["none", "obsidian", "anchors"],  # you just saved yourself with...
    "totems": ["2+ behind", "even", "2+ ahead"],
    "distance": ["close", "over 4"],
    "you_still": ["no", "yes"],             # you moved under a block in a second
    "tier": ["LT5-LT4", "HT4", "LT3-LT2", "HT2 and up"],
}

NEXT = {
    "Refill": "the same situation about 0.6 s later, totems back in hand",
    "Disengage (pearl to the surface, else a wall box), then mend": "armour mended or you push in again, then the midgame",
    "Set off the lit anchor": "you pop or take 3+ hearts; then it rethinks",
    "Out of ammo: what's down goes off, then the sword": "it walks in and swings until one of you dies",
    "Opener, aggressive": "anchor trade, ledge dash, crystal spam or a ledge anchor; about 2-3 totems later the midgame",
    "Opener, defensive": "safe anchor, bait pearl, two ledge saves; about 2-3 totems later the midgame",
    "Opener, HT4 coin flip": "one of the two openers",
    "Run up and crystal": "you pop, or you leave the ledge",
    "Anchor next to your feet": "you pop, or the height evens out",
    "Save itself (else anchor at your feet level)": "it's covered; then the next rule",
    "Hit-crystal off your obsidian": "you pop through your own save",
    "Blow your anchors": "your save is gone and you take the blast",
    "Anchor trade": "both pop; its totem lead holds",
    "D-tap": "you pop without it trading",
    "Safe anchor": "you pop, it doesn't",
    "Walk in": "distance 4 or less, then the next rule",
    "Combo (d-tap, then an anchor before you land)": "you pop, usually twice",
}


def decide(f):
    if f["refill"] == "yes":
        return "Refill"
    if f["armour"] == "breaking":
        return "Disengage (pearl to the surface, else a wall box), then mend"
    if f["lit_anchor"] == "hits hard":
        return "Set off the lit anchor"
    if f["ammo"] == "out":
        return "Out of ammo: what's down goes off, then the sword"
    good = f["tier"] != "LT5-LT4"
    if f["phase"] == "opener" and f["height"] == "level":
        if f["tier"] == "HT4":
            return "Opener, HT4 coin flip"
        return "Opener, defensive" if f["tier"] == "LT3-LT2" else "Opener, aggressive"
    # A ledge (height) ends the opener at once
    if f["height"] == "bot below":
        return "Run up and crystal" if f["your_ledge"] == "within 2" else "Anchor next to your feet"
    if f["height"] == "bot above":
        return "Save itself (else anchor at your feet level)"
    if f["phase"] == "endgame":
        return "Anchor next to your feet" if f["your_ledge"] == "within 2" and f["distance"] == "close" else "D-tap"
    if f["your_save"] == "obsidian":
        return "Hit-crystal off your obsidian"
    if f["your_save"] == "anchors":
        return "Blow your anchors"
    if f["totems"] == "2+ ahead":
        return "Anchor trade"
    far = f["distance"] == "over 4"
    if f["totems"] == "2+ behind":
        return "Safe anchor" if good and far else "D-tap"
    if far:
        return "Safe anchor" if good else "Walk in"
    if f["you_still"] == "yes":
        return "D-tap"
    return "Combo (d-tap, then an anchor before you land)" if f["tier"] in ("LT3-LT2", "HT2 and up") else "Anchor trade"


def situations():
    names = list(FACTS)
    for combo in itertools.product(*FACTS.values()):
        f = dict(zip(names, combo))
        yield f, decide(f)


def main():
    if "--csv" in sys.argv:
        path = sys.argv[sys.argv.index("--csv") + 1]
        with open(path, "w", newline="", encoding="utf-8") as out:
            w = csv.writer(out)
            w.writerow(list(FACTS) + ["the bot does", "what usually comes next"])
            for f, outcome in situations():
                w.writerow(list(f.values()) + [outcome, NEXT[outcome]])
        print(f"wrote {path}")
        return
    counts = Counter(outcome for _, outcome in situations())
    total = sum(counts.values())
    print(f"{total} situations ({len(FACTS)} facts), {len(counts)} outcomes\n")
    print("| The bot does | Situations | What usually comes next |")
    print("|---|---|---|")
    for outcome, n in counts.most_common():
        print(f"| {outcome} | {n} | {NEXT[outcome]} |")


if __name__ == "__main__":
    main()
