# AI Combat v1.5 — the fight script

Nov 21, 2026 · decided by Edo, built in Stage B (D-58).

How the bot decides what to do. Edo's gamesense, written as rules the bot checks top to
bottom; the first that fits wins. The engine (damage maths, aiming, clicks, D-56) then works out
*how*: which block, from where, in what order. The code is `client/.../drills/ai/Engine.java`
(`defend`, `script`, `decide`, `opener`, `disengage`).

"Good" = HT4 and up. "Bad" = below HT4.

## Always first

1. **Refill** (Edo's priority rule, D-57): its off-hand totem pops → the next one straight away
   from the hotbar; its main-hand totem pops → it waits until the off-hand pops too, then one trip
   to the inventory refills both (about 0.6 s, no fighting). A hotbar item it needs runs out →
   one inventory trip.
2. **Disengage** when its armour is breaking (worst piece at 30% or less):
   - **Pearl** only if the throw lands on the **surface** (the level the fight started on).
   - Otherwise **box in**: walk to a **wall** within about 4 blocks (solid behind it, away from you),
     then obsidian on every open side at feet and head height, your side first; a block on top only
     when you're higher. Easy to get out of. Any blown box block is put back.
   - **Two failed box attempts** (nothing could be placed) → it stops disengaging and fights
     defensively for 30 s: 4 to 5 blocks away, safe anchors if good, d-taps if bad.
   - It waits a second with no damage (your reaction), then **mends with XP** (moving a stack into
     its hotbar first if the kit keeps XP in the inventory). It ends when the armour is mended or
     you push in again (within 3 blocks, even while it's boxed).
3. **A lit anchor in reach that hits hard** (pops you, or 3+ hearts after armour) goes off before
   anything new is placed, whoever placed it, unless it hurts the bot more than you (fine when it's
   2+ totems ahead).
4. **Out of crystals and anchors** (hotbar, inventory and off-hand; D-71): an anchor already there
   goes off and a crystal already down is broken, else it walks in and uses the sword.

## Phase 1: opener (usually costs 2 to 3 totems)

Which opener: LT5 to LT4 aggressive · HT4 50/50 · LT3 to LT2 defensive · HT2 and up aggressive.
It sticks to its script whatever you do, **except a ledge**: as soon as either of you stands a
block or more above the other, the opener ends and the ledge rules take over.

- **Aggressive:** close in and trade an anchor → **ledge dash**: pearl to the deepest point →
  room for obsidian at its feet height? Yes: obsidian, crystal spam until you save yourself or
  you're level, then an anchor. No: an anchor on top of the nearest ledge (its legs behind the
  ledge).
- **Defensive:** stay 4 to 5 blocks away, a safe anchor → a pearl anywhere but the deepest point
  (baits your ledge dash, leaves it room for anchors) → **save its ledge** twice: an anchor at its
  own feet level, set off behind a glowstone save.

## Phase 2: midgame

Always ends in a d-tap, an anchor or a disengage. Checked top to bottom:

1. **It's below you:** you within 2 blocks of a ledge → run up (sprinting) and crystal; otherwise
   an anchor next to your feet.
2. **It's above you:** save itself (obsidian on your side at its feet); if it can't, an anchor at
   your feet level.
3. **Your saves:** obsidian → it hit-crystals off your obsidian; anchors → it blows them.
4. **2+ totems ahead:** anchor trades (it accepts self-damage).
5. **2+ totems behind:** good and far → safe anchor; otherwise d-tap.
6. **Over 4 blocks away:** good → safe anchor; bad → walk in.
7. **You standing still** (under a block in a second) → d-tap.
8. **Otherwise:** LT3 and up → the **combo** (a d-tap, then an anchor before you land), always
   when possible; below LT3 → an anchor trade.

**Last resort:** if it can't settle on anything, it anchors. It never stands idle: after half a
second without acting it takes the best move of any kind; with nothing worth doing it walks in, and
when it's close and you're behind cover it circles sideways for an angle. Two blocks below you it
builds two obsidian against the wall and crystals off the top one (clicked on its side). When it can't
reach you from where it stands, it finds its way (D-75): it walks, jumps up blocks, drops down, bridges
gaps and towers up with obsidian, and only when no way on foot gets it closer does it pearl to you.

**Your crystals** that would pop you or do 3+ hearts get broken first, like lit anchors.

## Phase 3: endgame (the bot has 1 or 2 totems left)

The height rules still come first. Then d-taps almost only; an anchor only when necessary: you
near a ledge within 4 blocks.

## It never stops to finish

It rethinks every tick. A ledge or height change drops whatever it was doing at once (it sees it a
reaction time late, 250 ms at HT4, like a person).

## Every situation

`python tools/ai_situations.py` lists every combination of the 12 facts below and what the bot
does in it, in the same order as the code (`--csv FILE` writes all of them as rows). Facts:
refill needed · armour breaking · lit anchor hits hard · out of crystals and anchors (D-71) · phase · height (bot below / level / bot
above) · you near a ledge · your save (none / obsidian / anchors) · totems (2+ behind / even /
2+ ahead) · distance (close / over 4) · you standing still · tier group (LT5–LT4 / HT4 /
LT3–LT2 / HT2 and up).

41,472 situations, 17 outcomes:

| The bot does | Situations | What usually comes next |
|---|---|---|
| Refill | 20736 | the same situation about 0.6 s later, totems back in hand |
| Disengage (pearl to the surface, else a wall box), then mend | 10368 | armour mended or you push in again, then the midgame |
| Set off the lit anchor | 5184 | you pop or take 3+ hearts; then it rethinks |
| Out of ammo: what's down goes off, then the sword | 2592 | it walks in and swings until one of you dies |
| Save itself (else anchor at your feet level) | 864 | it's covered; then the next rule |
| Anchor next to your feet | 504 | you pop, or the height evens out |
| Run up and crystal | 432 | you pop, or you leave the ledge |
| D-tap | 244 | you pop without it trading |
| Opener, aggressive | 144 | anchor trade, ledge dash, crystal spam or a ledge anchor; about 2-3 totems later the midgame |
| Hit-crystal off your obsidian | 96 | you pop through your own save |
| Blow your anchors | 96 | your save is gone and you take the blast |
| Opener, HT4 coin flip | 72 | one of the two openers |
| Opener, defensive | 72 | safe anchor, bait pearl, two ledge saves; about 2-3 totems later the midgame |
| Anchor trade | 36 | both pop; its totem lead holds |
| Safe anchor | 24 | you pop, it doesn't |
| Combo (d-tap, then an anchor before you land) | 4 | you pop, usually twice |
| Walk in | 4 | distance 4 or less, then the next rule |

Most situations end in Refill or Disengage because those come first: half of all combinations
have "refill needed" true. The counts say how often a rule *can* fire, not how often it does in a
fight.
