"""Draws CC's title art (M9 polish, D-65, D-66) into client/src/main/resources/assets/crystal/textures/:

  gui/title/logo.png              "Dodo's Crystal Client" in Anton as pixel art, 256 px wide and drawn 256 GUI wide
                                  like Minecraft's logo: CC's purple in three bands, a dark outline, a 1 px shadow
  gui/sprites/icon/crystal_mode.png  the crystal mode button, 15x15 pixel art of the Pebble crystal model
                                  (a rounded cube on its corner, frosted, with a bright sphere inside)
  gui/sprites/icon/gear.png       the settings gear (Mods screen, the crystal Esc menu), 13x13 white pixel art
                                  with 8 teeth and a hole, tinted when drawn
  ../icon.png                     the client's icon, 128x128: the same Pebble as 32x32 pixel art, scaled 4x,
                                  centred on CC's dark rounded tile

Anton (Google Fonts, SIL Open Font License) is downloaded once into build/fonts/, pinned by commit and hash;
only the drawn picture ships, not the font.

Run:  python -I tools/make_title_art.py   (previews go to build/title-art/)
"""
import hashlib
import math
import pathlib
import sys
import urllib.request

from PIL import Image, ImageDraw, ImageFilter, ImageFont

ROOT = pathlib.Path(__file__).resolve().parent.parent
TEX = ROOT / "client/src/main/resources/assets/crystal/textures"
ICON = ROOT / "client/src/main/resources/assets/crystal/icon.png"
PREVIEW = ROOT / "build/title-art"
FONT = ROOT / "build/fonts/Anton-Regular.ttf"
FONT_URL = "https://raw.githubusercontent.com/google/fonts/e0a8124cf36bb7c32ca68e5d46d6acdbc3df866a/ofl/anton/Anton-Regular.ttf"
FONT_SHA256 = "a4ba3a92350ebb031da0cb47630ac49eb265082ca1bc0450442f4a83ab947cab"

ACCENT = (0x9B, 0x5C, 0xFF)      # Style.ACCENT
OUTLINE = (0x2A, 0x14, 0x5C)
TILE = (0x1A, 0x14, 0x2A)
TILE_EDGE = (0x3A, 0x2C, 0x5A)


def font():
    if not FONT.exists():
        FONT.parent.mkdir(parents=True, exist_ok=True)
        with urllib.request.urlopen(urllib.request.Request(FONT_URL, headers={"User-Agent": "dodos-crystal-client-build"})) as r:
            FONT.write_bytes(r.read())
    if hashlib.sha256(FONT.read_bytes()).hexdigest() != FONT_SHA256:
        FONT.unlink()
        sys.exit("Anton-Regular.ttf doesn't match its pinned hash")
    return FONT


# ------------------------------------------------------------------ the logo

def logo():
    """Pixel art (D-66): 256 px wide, drawn 256 GUI wide, so one logo pixel is one Minecraft pixel at every GUI
    scale, like Minecraft's own logo. Anton with no smoothing, a dark outline, a one-pixel shadow, and three
    bands of shading (light top, purple middle, darker bottom)."""
    text = "Dodo's Crystal Client"
    width = 256
    light, mid, dark = (0xC9, 0xA8, 0xFF), ACCENT, (0x6A, 0x36, 0xC8)
    shadow_col = (0x12, 0x08, 0x26)
    # The largest size that fits, leaving room for the outline and the shadow
    size = 10
    while ImageFont.truetype(str(font()), size + 1).getbbox(text)[2] - ImageFont.truetype(str(font()), size + 1).getbbox(text)[0] <= width - 4:
        size += 1
    f = ImageFont.truetype(str(font()), size)
    l, t, r, b = f.getbbox(text)
    w, h = width, (b - t) + 5
    x, y = (w - (r - l)) // 2 - l, 1 - t
    mask = Image.new("1", (w, h), 0)
    d = ImageDraw.Draw(mask)
    d.fontmode = "1"  # hard pixels, no smoothing
    d.text((x, y), text, font=f, fill=1)
    letters = mask.convert("L")
    ring = letters.filter(ImageFilter.MaxFilter(3))
    img = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    sh = Image.new("L", (w, h), 0)
    sh.paste(ring, (1, 1))
    img.paste(shadow_col + (255,), (0, 0), sh)
    img.paste(OUTLINE + (255,), (0, 0), ring)
    cap_top, cap_bot = y + f.getbbox("C")[1], y + f.getbbox("C")[3]
    px, lp = img.load(), letters.load()
    for j in range(h):
        k = (j - cap_top) / max(1, cap_bot - cap_top)
        col = light if k < 0.3 else mid if k < 0.75 else dark
        for i in range(w):
            if lp[i, j]:
                px[i, j] = col + (255,)
    out = TEX / "gui/title/logo.png"
    out.parent.mkdir(parents=True, exist_ok=True)
    img.save(out)
    meta = out.parent / "logo.png.mcmeta"
    if meta.exists():
        meta.unlink()  # pixel art: Minecraft's default sharp filtering
    return img


# ------------------------------------------------------------------ the Pebble, as pixel art

def rot(v, ax, ay):
    x, y, z = v
    x, z = x * math.cos(ay) + z * math.sin(ay), -x * math.sin(ay) + z * math.cos(ay)
    y, z = y * math.cos(ax) - z * math.sin(ax), y * math.sin(ax) + z * math.cos(ax)
    return x, y, z


def rounded_cube(p, r):
    # Signed distance to a cube of half-size 1 with rounding r (CrystalModel.roundedCube's shape)
    q = [abs(c) - (1 - r) for c in p]
    out = math.sqrt(sum(max(c, 0) ** 2 for c in q))
    return out + min(max(q), 0) - r


def pebble(n):
    """n x n pixels: frosted shell (rounded cube on its corner) with a bright core, quantized to a palette."""
    ax, ay = math.atan(1 / math.sqrt(2)), math.radians(45)   # a corner straight up
    light = (-0.45, 0.75, -0.55)   # towards the light: up, left, towards the viewer (the viewer looks along +z)
    ln = math.sqrt(sum(c * c for c in light))
    light = tuple(c / ln for c in light)
    size = 1.0 / 1.72
    shades = []
    for j in range(n):
        row = []
        for i in range(n):
            u = ((i + 0.5) / n * 2 - 1) / size
            v = -((j + 0.5) / n * 2 - 1) / size
            # March along z through the rotated rounded cube
            hit = None
            t = -3.0
            while t < 3.0:
                p = rot((u, v, t), -ax, 0)
                p = rot(p, 0, -ay)
                d = rounded_cube(p, 0.35)
                if d < 0.002:
                    hit = t
                    break
                t += max(d, 0.01)
            if hit is None:
                row.append(None)
                continue
            # Normal by central differences
            def sd(a, b, c):
                pp = rot((a, b, c), -ax, 0)
                return rounded_cube(rot(pp, 0, -ay), 0.35)
            e = 0.01
            nx = sd(u + e, v, hit) - sd(u - e, v, hit)
            ny = sd(u, v + e, hit) - sd(u, v - e, hit)
            nz = sd(u, v, hit + e) - sd(u, v, hit - e)
            nl = math.sqrt(nx * nx + ny * ny + nz * nz)
            nx, ny, nz = nx / nl, ny / nl, nz / nl
            diff = max(0.0, nx * light[0] + ny * light[1] + nz * light[2])
            # The core: a sphere in the middle, seen through the frosted shell, shaded as a sphere
            rc = 0.6
            rr = math.sqrt(u * u + v * v)
            core = rr < rc
            if core:
                cz = -math.sqrt(max(0.0, 1 - (rr / rc) ** 2))
                diff = max(0.0, (u / rc) * light[0] + (v / rc) * light[1] + cz * light[2])
            row.append((diff, core, rr))
        shades.append(row)
    return shades


PAL = {
    "outline": (0x24, 0x10, 0x4E, 255),
    "shell_dark": (0x5B, 0x2E, 0xB8, 255),
    "shell": (0x7E, 0x48, 0xE8, 255),
    "shell_light": (0xA8, 0x80, 0xFF, 255),
    "core_dark": (0xB5, 0x8C, 0xFF, 255),
    "core": (0xD6, 0xBE, 0xFF, 255),
    "core_light": (0xF4, 0xEC, 0xFF, 255),
}


def pixel_pebble(n):
    s = pebble(n)
    img = Image.new("RGBA", (n, n), (0, 0, 0, 0))
    px = img.load()
    for j in range(n):
        for i in range(n):
            c = s[j][i]
            if c is None:
                continue
            diff, core, rr = c
            if core:
                k = "core_light" if diff > 0.85 else "core" if diff > 0.45 else "core_dark"
            else:
                k = "shell_light" if diff > 0.75 else "shell" if diff > 0.4 else "shell_dark"
            px[i, j] = PAL[k]
    # A one-pixel dark outline around the shape
    out = img.copy()
    op = out.load()
    for j in range(n):
        for i in range(n):
            if px[i, j][3] == 0 and any(0 <= i + di < n and 0 <= j + dj < n and px[i + di, j + dj][3]
                                        for di, dj in ((1, 0), (-1, 0), (0, 1), (0, -1))):
                op[i, j] = PAL["outline"]
    return out


GEAR = [
    ".....###.....",
    ".##..###..##.",
    ".###########.",
    "..#########..",
    "..#########..",
    "#####...#####",
    "#####...#####",
    "#####...#####",
    "..#########..",
    "..#########..",
    ".###########.",
    ".##..###..##.",
    ".....###.....",
]


def gear():
    img = Image.new("RGBA", (13, 13), (0, 0, 0, 0))
    for y, row in enumerate(GEAR):
        for x, c in enumerate(row):
            if c == "#":
                img.putpixel((x, y), (255, 255, 255, 255))
    img.save(TEX / "gui/sprites/icon/gear.png")
    return img


def icons():
    button = pixel_pebble(15)
    p = TEX / "gui/sprites/icon/crystal_mode.png"
    button.save(p)
    art = pixel_pebble(29)
    tile = Image.new("RGBA", (32, 32), (0, 0, 0, 0))
    d = ImageDraw.Draw(tile)
    d.rounded_rectangle((0, 0, 31, 31), radius=6, fill=TILE + (255,), outline=TILE_EDGE + (255,))
    # Centred on the tile, measured from the drawn pixels
    box = art.getbbox()
    ox = (32 - (box[2] - box[0])) // 2 - box[0]
    oy = (32 - (box[3] - box[1])) // 2 - box[1]
    tile.alpha_composite(art, (ox, oy))
    big = tile.resize((128, 128), Image.NEAREST)
    big.save(ICON)
    return button, big


def main():
    PREVIEW.mkdir(parents=True, exist_ok=True)
    img = logo()
    button, big = icons()
    cog = gear()
    # Previews: the logo on a dark and a light background, the icons scaled up with no smoothing
    for name, bg in (("logo_dark", (24, 24, 30)), ("logo_light", (150, 170, 200))):
        p = Image.new("RGBA", (img.width + 16, img.height + 16), bg + (255,))
        p.alpha_composite(img, (8, 8))
        p.convert("RGB").resize((p.width * 4, p.height * 4), Image.NEAREST).save(PREVIEW / f"{name}.png")
    sheet = Image.new("RGBA", (15 * 16 + 64 + 128 * 2 + 32, 128 * 2 + 32), (24, 24, 30, 255))
    sheet.alpha_composite(button.resize((15 * 16, 15 * 16), Image.NEAREST), (16, 16))
    sheet.alpha_composite(big.resize((256, 256), Image.NEAREST), (15 * 16 + 48, 16))
    sheet.convert("RGB").save(PREVIEW / "icons.png")
    cogs = Image.new("RGBA", (13 * 8 + 32, 13 * 8 + 32), (24, 24, 30, 255))
    cogs.alpha_composite(cog.resize((13 * 8, 13 * 8), Image.NEAREST), (16, 16))
    cogs.convert("RGB").save(PREVIEW / "gear.png")
    print("logo", img.size, "button", button.size, "icon", big.size)


if __name__ == "__main__":
    main()
