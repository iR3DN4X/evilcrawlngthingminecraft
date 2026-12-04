"""Generates the add-on's model, animation, render controller and entity files, and its textures.

Run:  py -3 -I devtools/gen-rp.py ["<game Content folder>"]     (don't hand-edit what it writes)

THE TUBE (evilcrawler:limb) - Flesh.tube for Bedrock. tubes.js sends K = 15 points, a radius at each, a
skin and two overlay tints as 32 int properties (see tubes.js). The client:
  - on each new pose, unpacks it (two 12-bit numbers per property: exact in Molang's float) and starts a
    glide from where the tube is drawn now, lasting as long as the server took to send it (Java's
    partial-tick interpolation; one tick when the crawler is near you, longer for far ones),
  - while gliding, moves the joints and aims each of the 14 segments along them; settled, it does nothing,
  - draws each segment as a regular octagonal prism (four plates), in a SKIN: the flesh texture already
    coloured exactly like a Java leg (the render controller's own tint is ignored for a custom entity),
  - adds an overlay tint per part (upper / lower leg) for the rage's heat, the blood stain and colours
    no skin has.
Rules learned on ArachnoMod's Bedrock port: EVERY Molang variable is declared in `initialize` (reading
an unset variable stops the expression), every read in an animation is guarded with `?? 0`, a model
is X-mirrored (positions are drawn with -x) and the root bone cancels the entity's body rotation.

THE BODY (evilcrawler:body) - the victim drawn with its OWN vanilla model, material and texture, read from
the installed game (see body()), lying on its back along the body's axis, thrashing, shrinking as it is
eaten, tinted as it is drained. data/kinds.js maps each vanilla mob to its kind and model height.

THE EGG (evilcrawler:evil_crawler_egg) - the Java ellipsoid, as stacked boxes, long axis along the
egg's own axis, throbbing as it is about to hatch.
"""
import copy
import fnmatch
import json
import math
import os
import re
import struct
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.join(HERE, "..")
RP = os.path.join(ROOT, "resource_pack")
BP = os.path.join(ROOT, "behavior_pack")
GAME = sys.argv[1] if len(sys.argv) > 1 else r"C:\XboxGames\Minecraft for Windows\Content"
JAVA_TEX = os.path.join(ROOT, "..", "evilcrawler-neoforge-1.21.1", "src", "main", "resources", "assets", "evilcrawler", "textures")
sys.path.insert(0, HERE)
import pngtool  # noqa: E402

K = 15
SEGS = K - 1
BANDS = [list(range(0, 6)), list(range(6, 9)), list(range(9, 12)), list(range(12, 14))]
AX = "xyz"


def dump(path, obj):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        json.dump(obj, f, indent=2)
        f.write("\n")


def prop(name):
    return "q.property('evilcrawler:%s')" % name


# =============================================================== the tube
# The two tint parts of a tube (render controllers): the upper legs, and the lower legs (f > 0.6, where the
# Java blood stain goes). Each draws its own segments with the tube's skin and its own overlay tint.
PARTS = [list(range(0, 9)), list(range(9, 14))]
STRIP_W, STRIP_H = 32, 256          # a skin: the flesh once around the tube, four times along it
R_STEP = 0.05                       # the range R of a tube's points, in steps of 5 cm (tubes.js)
PLATE_T = 8 * 0.41421356            # half thickness of a plate: four plates at 45 degrees = a regular octagon
# the tube's last segment: three tiers, (size, z from, z to) in px of the 16-px segment, so it ends in a point
TIP_TIERS = [(1.0, -2.4, 6.4), (0.62, 6.0, 11.6), (0.3, 11.2, 16.4)]


def tube(nskins):
    """The client script. On a new pose (once per server update) it unpacks the 45 coordinates and 15 radii
    and starts a glide from where the tube is drawn now; while gliding it moves the joints and aims the
    segments. Settled, it does almost nothing - the old script did all of it every frame."""
    # c3 is the tube's version: tubes.js bumps it whenever it sends anything, so one read a frame tells a
    # new pose (all of an entity's properties arrive together)
    S = ["v.dt = (q.delta_time > 0) ? q.delta_time : 0.05;",
         "v.since = v.since + v.dt;",
         "v.sig = %s;" % prop("c3"),
         "v.chg = (v.sig != v.lsig) ? 1 : 0;",
         "v.lsig = v.sig;"]
    B = ["v.code = math.mod(%s, 4096);" % prop("p22"), "v.rr = v.code * %s;" % R_STEP]
    for k in range(23):
        B.append("v.q = %s;" % prop("p%d" % k))
        B.append("v.hi = math.floor(v.q / 4096);")
        for half, expr in ((0, "v.hi"), (1, "v.q - v.hi * 4096")):
            slot = 2 * k + half
            if slot >= K * 3:
                continue
            i, a = divmod(slot, 3)
            B.append("v.n%s%d = ((%s) / 2047.5 - 1) * v.rr;" % (AX[a], i, expr))
    for j in range(5):
        B.append("v.q = %s;" % prop("w%d" % j))
        B.append("v.r%d = math.floor(v.q / 65536) / 255 * v.rr * 0.25;" % (3 * j))
        B.append("v.r%d = math.mod(math.floor(v.q / 256), 256) / 255 * v.rr * 0.25;" % (3 * j + 1))
        B.append("v.r%d = math.mod(v.q, 256) / 255 * v.rr * 0.25;" % (3 * j + 2))
    for s in range(SEGS):
        B.append("v.st%d = v.r%d + v.r%d;" % (s, s, s + 1))
    # the look (look.js): the skin, and each part's overlay tint, 5 bits each of r, g, b and strength
    B.append("v.skin = math.mod(%s, 64);" % prop("c0"))
    for p in range(1, len(PARTS) + 1):
        B.append("v.q = %s;" % prop("c%d" % p))
        B.append("v.o%dr = math.floor(v.q / 32768) / 31;" % p)
        B.append("v.o%dg = math.mod(math.floor(v.q / 1024), 32) / 31;" % p)
        B.append("v.o%db = math.mod(math.floor(v.q / 32), 32) / 31;" % p)
        B.append("v.o%da = math.mod(v.q, 32) / 31;" % p)
    # the glide lasts as long as the server took to send this pose (1 tick near you, more further off)
    B.append("v.ui = v.ready ? (v.ui * 0.5 + math.clamp(v.since, 0.05, 0.3) * 0.5) : 0.05;")
    B.append("v.since = 0;")
    B.append("v.t = 0;")
    S.append("v.chg ? { %s };" % " ".join(B))
    F, N = [], []
    for i in range(K):
        for a in AX:
            F.append("v.f%s%d = v.g%s%d;" % (a, i, a, i))
            N.append("v.f%s%d = v.n%s%d;" % (a, i, a, i))
    S.append("(v.chg && v.ready) ? { %s };" % " ".join(F))
    S.append("(v.chg && !v.ready) ? { %s };" % " ".join(N))
    S.append("v.t = v.t + v.dt;")
    # far away, no glide: the pose is simply drawn as it comes
    S.append("v.al = (q.distance_from_camera > 48) ? 1 : math.clamp(v.t / v.ui, 0, 1);")
    G = []
    for i in range(K):
        for a in AX:
            G.append("v.g%s%d = v.f%s%d + (v.n%s%d - v.f%s%d) * v.al;" % (a, i, a, i, a, i, a, i))
    for s in range(SEGS):
        e = s + 1
        G.append("v.ex = v.gx%d - v.gx%d;" % (e, s))
        G.append("v.ey = v.gy%d - v.gy%d;" % (e, s))
        G.append("v.ez = v.gz%d - v.gz%d;" % (e, s))
        G.append("v.eh = math.sqrt(v.ex * v.ex + v.ez * v.ez);")
        G.append("v.sl%d = math.sqrt(v.eh * v.eh + v.ey * v.ey);" % s)
        G.append("v.sa%d = (v.sl%d > 0.0001) ? math.atan2(v.ex, v.ez) : v.sa%d;" % (s, s, s))
        G.append("v.sp%d = (v.sl%d > 0.0001) ? math.atan2(-v.ey, v.eh) : v.sp%d;" % (s, s, s))
    S.append("(v.chg || v.pal < 1) ? { %s };" % " ".join(G))
    S.append("v.pal = v.al;")
    S.append("v.ready = (v.code > 0) ? 1 : 0;")
    names = sorted(set(re.findall(r"(v\.[a-z_0-9]+) =", " ".join(S))))
    init = ["%s = %s;" % (n, "0.05" if n == "v.ui" else "0") for n in names]

    skins = {"default": "textures/entity/evilcrawler/skin_0"}
    for i in range(nskins):
        skins["s%d" % i] = "textures/entity/evilcrawler/skin_%d" % i
    dump(os.path.join(RP, "entity", "limb.entity.json"), {
        "format_version": "1.10.0",
        "minecraft:client_entity": {
            "description": {
                "identifier": "evilcrawler:limb",
                "materials": {"default": "entity_alphatest"},
                "textures": skins,
                "geometry": {"default": "geometry.evilcrawler.limb"},
                "animations": {"pose": "animation.evilcrawler.limb.pose"},
                "scripts": {"initialize": init, "pre_animation": S, "animate": ["pose"]},
                "render_controllers": ["controller.render.evilcrawler.limb_part%d" % p for p in range(len(PARTS))],
            }
        }
    })

    g = lambda v: "(%s ?? 0)" % v  # noqa: E731
    bones = {"root": {"rotation": [0, "180 - q.body_y_rotation", 0]}}
    for s in range(SEGS):
        bones["o%d" % s] = {"position": ["-16 * %s" % g("v.gx%d" % s), "16 * %s" % g("v.gy%d" % s), "16 * %s" % g("v.gz%d" % s)]}
        bones["y%d" % s] = {"rotation": [0, "-%s" % g("v.sa%d" % s), 0]}
        bones["p%d" % s] = {"rotation": ["-%s" % g("v.sp%d" % s), 0, 0]}
        bones["s%d" % s] = {"scale": [g("v.st%d" % s), g("v.st%d" % s), g("v.sl%d" % s)]}
    dump(os.path.join(RP, "animations", "limb.animation.json"), {
        "format_version": "1.8.0",
        "animations": {"animation.evilcrawler.limb.pose": {"loop": True, "bones": bones}}
    })

    # The model: 14 segments, each a regular octagonal prism (four plates turned 45 degrees from each other;
    # each plate's two broad faces are two opposite sides of the octagon), one block wide and one long, along
    # +Z, overlapping its neighbours by 15% each end. The skin goes once around (each side 1/8 of it) and
    # four times along the tube, the fibres running along it as in Java.
    seg_v = STRIP_H / SEGS
    gbones = [{"name": "root", "pivot": [0, 0, 0]}]
    for s in range(SEGS):
        v0 = round(s * seg_v, 4)
        gbones += [
            {"name": "o%d" % s, "parent": "root", "pivot": [0, 0, 0]},
            {"name": "y%d" % s, "parent": "o%d" % s, "pivot": [0, 0, 0]},
            {"name": "p%d" % s, "parent": "y%d" % s, "pivot": [0, 0, 0]},
            {"name": "s%d" % s, "parent": "p%d" % s, "pivot": [0, 0, 0]},
        ]
        # the last segment steps down to a point in TIP_TIERS (a box can't taper: Java's tube narrows ring by ring)
        tiers = TIP_TIERS if s == SEGS - 1 else [(1.0, -2.4, 18.4)]
        for j in range(4):
            up, down = (2 + j) % 8, (6 + j) % 8
            cubes = []
            for k, z0, z1 in tiers:
                tv0 = round(v0 + seg_v * max(0.0, z0) / 16, 4)
                tvs = round(seg_v * (min(16.0, z1) - max(0.0, z0)) / 16, 4)
                side = lambda slot: {"uv": [slot * STRIP_W / 8, tv0], "uv_size": [STRIP_W / 8, max(tvs, 0.01)]}  # noqa: E731,B023
                end = {"uv": [up * STRIP_W / 8, tv0], "uv_size": [STRIP_W / 8, STRIP_W / 8]}
                cubes.append({"origin": [round(-PLATE_T * k, 4), round(-8 * k, 4), z0], "size": [round(2 * PLATE_T * k, 4), round(16 * k, 4), round(z1 - z0, 4)],
                              "uv": {"up": side(up), "down": side(down), "east": side(up), "west": side(down), "north": end, "south": end}})
            gbones.append({"name": "k%d_%d" % (s, j), "parent": "s%d" % s, "pivot": [0, 0, 0], "rotation": [0, 0, 45 * j], "cubes": cubes})
    dump(os.path.join(RP, "models", "entity", "limb.geo.json"), {
        "format_version": "1.12.0",
        "minecraft:geometry": [{
            "description": {"identifier": "geometry.evilcrawler.limb", "texture_width": STRIP_W, "texture_height": STRIP_H,
                            "visible_bounds_width": 192, "visible_bounds_height": 192, "visible_bounds_offset": [0, 0, 0]},
            "bones": gbones,
        }]
    })

    rcs = {}
    for p, segs in enumerate(PARTS):
        vis = [{"k%d_%d" % (s, j): s in segs} for s in range(SEGS) for j in range(4)]
        o = "v.o%d" % (p + 1)
        rcs["controller.render.evilcrawler.limb_part%d" % p] = {
            "arrays": {"textures": {"Array.skins": ["Texture.s%d" % i for i in range(nskins)]}},
            "geometry": "Geometry.default",
            "materials": [{"*": "Material.default"}],
            "textures": ["Array.skins[v.skin]"],
            "part_visibility": vis,
            # the overlay tint (heat, blood, a colour no skin has), unpacked by the script when it changes
            "overlay_color": {"r": o + "r", "g": o + "g", "b": o + "b", "a": o + "a"},
        }
    dump(os.path.join(RP, "render_controllers", "limb.render_controllers.json"), {"format_version": "1.10.0", "render_controllers": rcs})

    props = {}
    for k in range(23):
        props["evilcrawler:p%d" % k] = {"type": "int", "range": [0, 16777215], "default": 0, "client_sync": True}
    for j in range(5):
        props["evilcrawler:w%d" % j] = {"type": "int", "range": [0, 16777215], "default": 0, "client_sync": True}
    props["evilcrawler:c0"] = {"type": "int", "range": [0, 16777215], "default": 0, "client_sync": True}
    props["evilcrawler:c1"] = {"type": "int", "range": [0, 16777215], "default": 0, "client_sync": True}
    props["evilcrawler:c2"] = {"type": "int", "range": [0, 16777215], "default": 0, "client_sync": True}
    props["evilcrawler:c3"] = {"type": "int", "range": [0, 16777215], "default": 0, "client_sync": True}
    assert len(props) == 32
    dump(os.path.join(BP, "entities", "limb.json"), {
        "format_version": "1.21.90",
        "minecraft:entity": {
            "description": {"identifier": "evilcrawler:limb", "is_spawnable": False, "is_summonable": True, "properties": props},
            "components": inanimate(["evilcrawler_limb", "inanimate"]),
        }
    })
    return len(S), len(init), sum(len(x) for x in S)


# =============================================================== the skins
# Java colours every ring of a leg: lerp(f^3, flesh, bone) * the leg's shade, times the flesh texture. A
# Bedrock pack can't tint a model per vertex, and its render-controller tint is ignored for a custom
# entity, so the colours are BAKED: a skin is the flesh texture coloured exactly like a Java leg from root
# (top) to tip (bottom). One skin per flesh colour the game can give a crawler without a command - the
# default, the black variant, and the 16 dyes - in three shades. Any other colour (the flesh_color
# setting, /crawlerpaint) uses the nearest skin plus an overlay tint toward the exact colour.
DYES = [("white", 0xF9FFFE), ("orange", 0xF9801D), ("magenta", 0xC74EBD), ("light_blue", 0x3AB3DA), ("yellow", 0xFED83D),
        ("lime", 0x80C71F), ("pink", 0xF38BAA), ("gray", 0x474F52), ("light_gray", 0x9D9D97), ("cyan", 0x169C9C),
        ("purple", 0x8932B8), ("blue", 0x3C44AA), ("brown", 0x835432), ("green", 0x5E7C16), ("red", 0xB02E26), ("black", 0x1D1D21)]
BONE, BLACK_FLESH, BLACK_BONE, DEFAULT_FLESH = 0xAAA091, 0x1E1A1C, 0x4A4542, 0x5A282C
SHADES = [0.825, 0.975, 1.125]      # the middle of each third of the Java shade range 0.75..1.2


def palettes():
    pal = [("default", DEFAULT_FLESH, BONE), ("black", BLACK_FLESH, BLACK_BONE)]
    pal += [(name, rgb, BONE) for name, rgb in DYES]
    return pal


def rgb3(c):
    return ((c >> 16) & 255, (c >> 8) & 255, c & 255)


def flesh_tile():
    """The Java flesh texture (256 x 512, fibres along v), box-filtered to one 32 x 64 tile."""
    w, h, px = pngtool.read(os.path.join(JAVA_TEX, "entity", "flesh.png"))
    return pngtool.scale(w, h, px, STRIP_W, STRIP_H // 4)


def skins():
    tile = flesh_tile()
    out = os.path.join(RP, "textures", "entity", "evilcrawler")
    os.makedirs(out, exist_ok=True)
    for f in os.listdir(out):
        if f.startswith("skin_"):
            os.remove(os.path.join(out, f))
    n = 0
    pal = palettes()
    for (name, flesh, bone) in pal:
        fr, br = rgb3(flesh), rgb3(bone)
        for shade in SHADES:
            rows = []
            for y in range(STRIP_H):
                f = (y + 0.5) / STRIP_H
                k = f * f * f
                col = [min(255, (fr[c] + (br[c] - fr[c]) * k) * shade) for c in range(3)]
                trow = tile[y % (STRIP_H // 4)]
                rows.append([(int(col[0] * t[0] / 255), int(col[1] * t[1] / 255), int(col[2] * t[2] / 255), 255) for t in trow])
            pngtool.write(os.path.join(out, "skin_%d.png" % n), STRIP_W, STRIP_H, rows)
            n += 1
    # the tile's average colour (0..1): an overlay toward a colour is that colour times this
    avg = [sum(p[c] for row in tile for p in row) / (len(tile) * len(tile[0])) / 255 for c in range(3)]
    lines = ["// GENERATED by devtools/gen-rp.py - do not edit. The leg skins in resource_pack/textures/entity/evilcrawler.",
             "// Skin index = palette * %d + shade level." % len(SHADES),
             "export const PALETTES = ["]
    for (name, flesh, bone) in pal:
        lines.append("  { name: %s, flesh: 0x%06X, bone: 0x%06X }," % (json.dumps(name), flesh, bone))
    lines += ["];",
              "export const SHADES = %s;" % json.dumps(SHADES),
              "export const SHADE_EDGES = [0.9, 1.05];",
              "export const TEX_AVG = [%s];" % ", ".join("%.4f" % a for a in avg),
              "export const SKIN_COUNT = %d;" % n, ""]
    with open(os.path.join(BP, "scripts", "data", "skins.js"), "w", encoding="utf-8", newline="\n") as f:
        f.write("\n".join(lines))
    return n


def inanimate(families):
    return {
        "minecraft:physics": {"has_gravity": False, "has_collision": False},
        "minecraft:collision_box": {"width": 0.01, "height": 0.01},
        "minecraft:pushable": {"is_pushable": False, "is_pushable_by_piston": False},
        "minecraft:knockback_resistance": {"value": 1.0},
        "minecraft:fire_immune": True,
        "minecraft:damage_sensor": {"triggers": [{"cause": "all", "deals_damage": "no"}]},
        "minecraft:health": {"value": 1000, "max": 1000},
        "minecraft:body_rotation_always_follows_head": {},
        "minecraft:type_family": {"family": families},
    }


# =============================================================== the body
def brarchive(path):
    with open(path, "rb") as f:
        data = f.read()
    count = struct.unpack_from("<I", data, 8)[0]
    base = 16 + count * 256
    out = {}
    for i in range(count):
        e = 16 + i * 256
        n = data[e]
        name = data[e + 1:e + 1 + n].decode("utf-8", "replace")
        off, size = struct.unpack_from("<II", data, e + 248)
        out[name] = data[base + off:base + off + size]
    return out


def version_key(name):
    m = re.match(r"vanilla_(\d+)\.(\d+)(?:\.(\d+))?$", name)
    if name == "vanilla":
        return (0, 0, 0)
    return tuple(int(x or 0) for x in m.groups()) if m else None


def texture_size(path):
    """textures/entity/a/b -> (w, h) from the installed game, or None."""
    rp = os.path.join(GAME, "data", "resource_packs")
    parts = path.split("/")
    for pack in sorted([p for p in os.listdir(rp) if version_key(p) is not None], key=version_key, reverse=True):
        for ext in (".png", ".tga"):
            loose = os.path.join(rp, pack, *parts) + ext
            if os.path.exists(loose):
                with open(loose, "rb") as f:
                    return image_size(f.read(32))
        arcdir = os.path.join(rp, pack, "__brarchive", *parts[:-2])
        arc = os.path.join(arcdir, parts[-2] + ".brarchive")
        if os.path.exists(arc):
            files = brarchive(arc)
            for ext in (".png", ".tga"):
                data = files.get(parts[-1] + ext)
                if data:
                    return image_size(data)
    return None


def image_size(data):
    if data[1:4] == b"PNG":
        return pngtool.size(data)
    return struct.unpack_from("<HH", data, 12)   # TGA


# THE BODIES (round 3). Java's CorpseRenderer draws the victim's own model. A vanilla texture only fits the
# model it was painted for, and round 2 put every victim's texture on three shapes of this pack's own (a
# person, a villager, a cow-like animal): a sheep, a chicken or a pig came out scrambled. Now each kind of
# victim is drawn with ITS OWN vanilla model, material and texture, read from the installed game:
#   - the model is copied as the game has it: a legacy (1.8) model stays legacy, so neverRender and the
#     rest behave exactly as in vanilla; legacy inheritance ("geometry.a:geometry.b") is merged the way the
#     game merges it: a bone named again takes the child's fields and keeps BOTH sets of cubes (the woolly
#     sheep keeps the sheared sheep's face: its wool texture has none);
#   - the vanilla material (the sheep's texture keeps a dye mask in its alpha: an alpha-test material cut
#     holes in it);
#   - centred on its standing bounding box and hung under this pack's pose bones (ec_root, ec_aimy, ec_aimp,
#     ec_thrash, ec_lie), which lay it along the body's axis, thrash it and shrink it as it is eaten.
POSE_BONES = ["ec_root", "ec_aimy", "ec_aimp", "ec_thrash", "ec_lie"]
# The game gives every model with bones named both "head" and "body" a root locator,
# "armor_offset.default_neck" (where armour sits), and all of one entity's models must agree on it: the
# 45 vanilla models with both bones made the body entity log 44 "model already has a locator
# armor_offset.default_neck that doesn't exactly match" errors (round 3, the user's content log of
# 2026-12-03). Round 2's shapes had a "head" but a "torso" and logged nothing. A body wears no armour and
# no locator is used, so the copied "body" bone is renamed (matched without case, as the game matches).
RENAME_BONES = {"body": "ec_body"}


def bone_name(name):
    return RENAME_BONES.get((name or "").lower(), name)


KEEP_BONE =("name", "parent", "pivot", "rotation", "bind_pose_rotation", "mirror", "inflate", "neverRender", "reset", "cubes")
KEEP_CUBE = ("origin", "size", "uv", "inflate", "mirror", "rotation", "pivot")
# limbs that kick while the body thrashes (animation bones missing from a model are ignored by the game):
# bone -> (rotation axis, rate, amplitude in degrees, sign)
KICKS = {
    "leg0": (0, 18, 40, 1), "leg1": (0, 18, 40, -1), "leg2": (0, 18, 40, -1), "leg3": (0, 18, 40, 1),
    "leg4": (0, 18, 40, 1), "leg5": (0, 18, 40, -1),
    "rightLeg": (0, 14, 40, -1), "leftLeg": (0, 14, 40, 1), "RightLeg": (0, 14, 40, -1), "LeftLeg": (0, 14, 40, 1),
    "rightArm": (0, 16, 50, 1), "leftArm": (0, 16, 50, -1), "RightArm": (0, 16, 50, 1), "LeftArm": (0, 16, 50, -1),
    "arms": (0, 12, 25, 1),
    "wing0": (2, 20, 35, 1), "wing1": (2, 20, 35, -1), "rightWing": (2, 20, 35, 1), "leftWing": (2, 20, 35, -1),
}


def strip_comments(txt):
    """JSON with // and /* */ comments (some vanilla files have them), outside strings."""
    out, i, n, s = [], 0, len(txt), False
    while i < n:
        c = txt[i]
        if s:
            out.append(c)
            if c == "\\" and i + 1 < n:
                out.append(txt[i + 1])
                i += 1
            elif c == '"':
                s = False
        elif c == '"':
            s = True
            out.append(c)
        elif txt.startswith("//", i):
            while i < n and txt[i] != "\n":
                i += 1
            continue
        elif txt.startswith("/*", i):
            j = txt.find("*/", i + 2)
            i = n if j < 0 else j + 2
            continue
        else:
            out.append(c)
        i += 1
    return "".join(out)


def load_json(raw):
    return json.loads(strip_comments(raw.decode("utf-8", "replace").lstrip("﻿")))


def pack_files(pack, kind):
    """All files of one kind (entity, models...) in one vanilla pack, from its brarchives and loose."""
    base = os.path.join(GAME, "data", "resource_packs", pack)
    root = os.path.join(base, "__brarchive")
    out = {}
    arc = os.path.join(root, kind + ".brarchive")
    if os.path.exists(arc):
        for k, v in brarchive(arc).items():
            out[kind + "/" + k] = v
    sub = os.path.join(root, kind)
    if os.path.isdir(sub):
        for dp, _, fs in os.walk(sub):
            for fn in fs:
                if fn.endswith(".brarchive"):
                    rel = os.path.relpath(os.path.join(dp, fn[:-len(".brarchive")]), root).replace("\\", "/")
                    for k, v in brarchive(os.path.join(dp, fn)).items():
                        out[rel + "/" + k] = v
    loose = os.path.join(base, kind)
    if os.path.isdir(loose):
        for dp, _, fs in os.walk(loose):
            for fn in fs:
                p = os.path.join(dp, fn)
                with open(p, "rb") as f:
                    out[os.path.relpath(p, base).replace("\\", "/")] = f.read()
    return out


def vanilla_assets():
    """The game's client entities (identifier -> description), geometries (identifier -> (format, body,
    legacy parent)), animations, animation controllers and render controllers: the latest vanilla version
    of each."""
    rp = os.path.join(GAME, "data", "resource_packs")
    ents, geos, anims, ctrls, rcs = {}, {}, {}, {}, {}
    for pack in sorted([p for p in os.listdir(rp) if version_key(p) is not None], key=version_key):
        for kind, into, key in (("animations", anims, "animations"), ("animation_controllers", ctrls, "animation_controllers"),
                                ("render_controllers", rcs, "render_controllers")):
            for raw in pack_files(pack, kind).values():
                try:
                    into.update(load_json(raw).get(key) or {})
                except Exception:
                    pass
        for raw in pack_files(pack, "entity").values():
            try:
                d = load_json(raw)["minecraft:client_entity"]["description"]
                ents[d["identifier"]] = d
            except Exception:
                pass
        for name, raw in pack_files(pack, "models").items():
            if not name.endswith(".json"):
                continue
            try:
                doc = load_json(raw)
            except Exception:
                continue
            for k, v in doc.items():
                if k == "minecraft:geometry":
                    for g in v:
                        geos[g["description"]["identifier"]] = ("1.12", g, None)
                elif k.startswith("geometry."):
                    ident, _, parent = k.partition(":")
                    geos[ident] = ("1.8", v, parent or None)
    return ents, geos, anims, ctrls, rcs


def resolve_geometry(geos, ident, depth=0):
    """(format, bones, declared texture width, height) of a geometry, legacy inheritance merged."""
    fmt, g, parent = geos[ident]
    if fmt == "1.12":
        d = g.get("description", {})
        return fmt, copy.deepcopy(g.get("bones", [])), d.get("texture_width"), d.get("texture_height")
    bones, tw, th = [], g.get("texturewidth"), g.get("textureheight")
    if parent and parent in geos and depth < 8:
        _, bones, ptw, pth = resolve_geometry(geos, parent, depth + 1)
        tw, th = tw or ptw, th or pth
    for b in g.get("bones", []):
        old = next((x for x in bones if x.get("name") == b.get("name")), None)
        if old is None:
            bones.append(copy.deepcopy(b))
            continue
        cubes = old.get("cubes", []) + copy.deepcopy(b.get("cubes", []))
        old.update(copy.deepcopy(b))
        if cubes:
            old["cubes"] = cubes
    return fmt, bones, tw, th


def euler(r):
    """A bone's rest rotation as a 3x3 matrix, Bedrock's way (the X and Y senses mirrored: a sheep's body
    turned [90, 0, 0] lies along the ground ON its legs)."""
    ax, ay, az = (math.radians(-(r[0] or 0)), math.radians(-(r[1] or 0)), math.radians(r[2] or 0)) if r else (0, 0, 0)
    cx, sx, cy, sy, cz, sz = math.cos(ax), math.sin(ax), math.cos(ay), math.sin(ay), math.cos(az), math.sin(az)
    rx = [[1, 0, 0], [0, cx, -sx], [0, sx, cx]]
    ry = [[cy, 0, sy], [0, 1, 0], [-sy, 0, cy]]
    rz = [[cz, -sz, 0], [sz, cz, 0], [0, 0, 1]]
    mul = lambda a, b: [[sum(a[i][k] * b[k][j] for k in range(3)) for j in range(3)] for i in range(3)]  # noqa: E731
    return mul(rz, mul(ry, rx))


def rest_bounds(bones, hidden=()):
    """The model's bounding box (px) standing as the game draws it, rest rotations turned about pivots."""
    by = {b.get("name"): b for b in bones}
    memo = {}

    def turn(m, pv, p):
        q = [p[i] - pv[i] for i in range(3)]
        return [sum(m[i][k] * q[k] for k in range(3)) + pv[i] for i in range(3)]

    def place(name, depth=0):
        """A bone's rest transform: its own rotation, then its parents' (a bone's rotation carries its children)."""
        if name in memo:
            return memo[name]
        b = by[name]
        m = euler(b.get("rotation"))
        pv = b.get("pivot") or [0, 0, 0]
        par = b.get("parent")
        up = place(par, depth + 1) if par in by and depth < 32 else (lambda p: p)
        memo[name] = lambda p, m=m, pv=pv, up=up: up(turn(m, pv, p))
        return memo[name]

    lo, hi = [1e9] * 3, [-1e9] * 3
    for b in bones:
        if b.get("neverRender") or not b.get("cubes") or b.get("name") in hidden:
            continue
        # a legacy bind_pose_rotation turns the bone's own cubes only (the sheep's body lies down; its legs,
        # children of the body, stay standing)
        place_b = place(b.get("name"))
        bm, bpv = euler(b.get("bind_pose_rotation")), b.get("pivot") or [0, 0, 0]
        f = (lambda p, bm=bm, bpv=bpv, pb=place_b: pb(turn(bm, bpv, p))) if b.get("bind_pose_rotation") else place_b
        for c in b["cubes"]:
            o, s, inf = c.get("origin", [0, 0, 0]), c.get("size", [0, 0, 0]), c.get("inflate", b.get("inflate", 0)) or 0
            # a cube turned without a pivot turns about its own centre (the pig's and chicken's bodies)
            cm, cp = euler(c.get("rotation")), c.get("pivot") or [o[0] + s[0] / 2, o[1] + s[1] / 2, o[2] + s[2] / 2]
            for dx in (0, 1):
                for dy in (0, 1):
                    for dz in (0, 1):
                        p = [o[0] - inf + dx * (s[0] + 2 * inf), o[1] - inf + dy * (s[1] + 2 * inf), o[2] - inf + dz * (s[2] + 2 * inf)]
                        if c.get("rotation"):
                            q = [p[i] - cp[i] for i in range(3)]
                            p = [sum(cm[i][k] * q[k] for k in range(3)) + cp[i] for i in range(3)]
                        w = f(p)
                        for i in range(3):
                            lo[i], hi[i] = min(lo[i], w[i]), max(hi[i], w[i])
    if lo[0] > hi[0]:
        return [0, 0, 0], [0, 16, 0]
    return lo, hi


def corpse_geometry(ident, fmt, bones, tw, th, hidden=()):
    """The victim's model centred and hung under the pose bones, in the model's own format. Returns
    (format, identifier, geometry, height in blocks)."""
    lo, hi = rest_bounds(bones, hidden)
    c = [(lo[i] + hi[i]) / 2 for i in range(3)]
    sub = lambda p: [round(p[i] - c[i], 4) for i in range(3)]  # noqa: E731
    out = [{"name": POSE_BONES[0], "pivot": [0, 0, 0]}]
    for i in range(1, len(POSE_BONES)):
        out.append({"name": POSE_BONES[i], "parent": POSE_BONES[i - 1], "pivot": [0, 0, 0]})
    names = {b.get("name") for b in bones}
    for b in bones:
        nb = {k: copy.deepcopy(b[k]) for k in KEEP_BONE if k in b}
        if nb.get("parent") not in names:
            nb["parent"] = POSE_BONES[-1]
        else:
            nb["parent"] = bone_name(nb["parent"])
        if "name" in nb:
            nb["name"] = bone_name(nb["name"])
        nb["pivot"] = sub(b.get("pivot") or [0, 0, 0])
        if "cubes" in nb:
            cubes = []
            for cb in nb["cubes"]:
                q = {k: cb[k] for k in KEEP_CUBE if k in cb}
                q["origin"] = sub(cb.get("origin", [0, 0, 0]))
                if "pivot" in q:
                    q["pivot"] = sub(q["pivot"])
                cubes.append(q)
            nb["cubes"] = cubes
        out.append(nb)
    bounds = {"visible_bounds_width": 4, "visible_bounds_height": 4, "visible_bounds_offset": [0, 0, 0]}
    if fmt == "1.12":
        desc = {"identifier": ident}
        if tw:
            desc["texture_width"] = tw
        if th:
            desc["texture_height"] = th
        desc.update(bounds)
        return fmt, ident, {"description": desc, "bones": out}, (hi[1] - lo[1]) / 16
    body = dict(bounds)
    if tw:
        body["texturewidth"] = tw
    if th:
        body["textureheight"] = th
    body["bones"] = out
    return fmt, ident, body, (hi[1] - lo[1]) / 16


# ---- a mob at rest: the vanilla animations its controllers play standing still, and the parts it hides ----
# Several vanilla models only take their shape from an animation (the wolf's and the polar bear's bodies
# stand upright in the model; "animation.wolf.setup" lays the wolf's down), so what the game draws at rest
# is evaluated here and baked into the body's model: every query and variable 0 (an adult standing still),
# "this" the bone's running value (so "90 - this" is an absolute 90, as in the game). Positions in these
# setup animations only restate the bones' own pivots (Java's coordinates), so they are left out. Bone
# names match without case, as the game matches them (the wolf's animation says "upperbody").
MOLANG_OVERRIDES = {"variable.goat_has_right_horn": 1, "variable.goat_has_left_horn": 1}


class MolangEval:
    """A small Molang evaluator for the rest pose: numbers, strings, + - * / unary - !, comparisons, && ||,
    ?: and the binary ?, ??, math functions (degrees), queries and variables (0 unless overridden), this."""
    TOK = re.compile(r"\s*(?:(\d+\.?\d*(?:[eE][-+]?\d+)?f?|\.\d+)|('[^']*')|([A-Za-z_][A-Za-z_0-9.]*)|(&&|\|\||==|!=|<=|>=|\?\?|[-+*/%()?:!<>,;=\[\]{}]))")

    def __init__(self, src, this=0.0):
        self.toks, pos = [], 0
        src = str(src)
        while pos < len(src):
            m = self.TOK.match(src, pos)
            if not m or m.end() == pos:
                if src[pos:].strip() == "":
                    break
                raise ValueError("bad token at %r" % src[pos:pos + 12])
            pos = m.end()
            num, s, ident, op = m.groups()
            if num is not None:
                self.toks.append(("n", float(num.rstrip("f"))))
            elif s is not None:
                self.toks.append(("s", s[1:-1]))
            elif ident is not None:
                self.toks.append(("i", ident.lower()))
            elif op is not None:
                self.toks.append(("o", op))
        self.p = 0
        self.this = this

    def peek(self):
        return self.toks[self.p] if self.p < len(self.toks) else (None, None)

    def take(self, op=None):
        t = self.peek()
        if op is not None and t != ("o", op):
            raise ValueError("expected " + op)
        self.p += 1
        return t

    def run(self):
        v = self.ternary()
        while self.peek() == ("o", ";"):
            self.take()
            if self.peek()[0] is None:
                break
            v = self.ternary()
        return v

    def ternary(self):
        c = self.coalesce()
        if self.peek() == ("o", "?"):
            self.take()
            a = self.ternary()
            if self.peek() == ("o", ":"):
                self.take()
                b = self.ternary()
                return a if truthy(c) else b
            return a if truthy(c) else 0.0
        return c

    def coalesce(self):
        a = self.orr()
        while self.peek() == ("o", "??"):
            self.take()
            b = self.orr()
            a = a if a is not None else b
        return a

    def orr(self):
        a = self.andd()
        while self.peek() == ("o", "||"):
            self.take()
            b = self.andd()
            a = 1.0 if truthy(a) or truthy(b) else 0.0
        return a

    def andd(self):
        a = self.eq()
        while self.peek() == ("o", "&&"):
            self.take()
            b = self.eq()
            a = 1.0 if truthy(a) and truthy(b) else 0.0
        return a

    def eq(self):
        a = self.rel()
        while self.peek() in (("o", "=="), ("o", "!=")):
            op = self.take()[1]
            b = self.rel()
            same = (a == b) if isinstance(a, str) == isinstance(b, str) else (a in (0, 0.0, "") and b in (0, 0.0, ""))
            a = 1.0 if same == (op == "==") else 0.0
        return a

    def rel(self):
        a = self.add()
        while self.peek() in (("o", "<"), ("o", ">"), ("o", "<="), ("o", ">=")):
            op = self.take()[1]
            b = self.add()
            a, b = num(a), num(b)
            a = 1.0 if {"<": a < b, ">": a > b, "<=": a <= b, ">=": a >= b}[op] else 0.0
        return a

    def add(self):
        a = self.mul()
        while self.peek() in (("o", "+"), ("o", "-")):
            op = self.take()[1]
            b = self.mul()
            a = num(a) + num(b) if op == "+" else num(a) - num(b)
        return a

    def mul(self):
        a = self.unary()
        while self.peek() in (("o", "*"), ("o", "/"), ("o", "%")):
            op = self.take()[1]
            b = self.unary()
            a, b = num(a), num(b)
            a = a * b if op == "*" else (a / b if b else 0.0) if op == "/" else (math.fmod(a, b) if b else 0.0)
        return a

    def unary(self):
        t = self.peek()
        if t == ("o", "-"):
            self.take()
            return -num(self.unary())
        if t == ("o", "+"):
            self.take()
            return num(self.unary())
        if t == ("o", "!"):
            self.take()
            return 0.0 if truthy(self.unary()) else 1.0
        return self.primary()

    def primary(self):
        kind, v = self.take()
        if kind == "n" or kind == "s":
            return v
        if kind == "o" and v == "(":
            r = self.ternary()
            self.take(")")
            return r
        if kind == "o" and v == "{":
            r = 0.0
            while self.peek() != ("o", "}"):
                r = self.ternary()
                if self.peek() == ("o", ";"):
                    self.take()
            self.take("}")
            return r
        if kind != "i":
            raise ValueError("unexpected %r" % (v,))
        name = v
        for a, b in (("q.", "query."), ("v.", "variable."), ("c.", "context."), ("t.", "temp.")):
            if name.startswith(a):
                name = b + name[len(a):]
        args = []
        if self.peek() == ("o", "("):
            self.take()
            while self.peek() != ("o", ")"):
                args.append(self.ternary())
                if self.peek() == ("o", ","):
                    self.take()
            self.take(")")
        if self.peek() == ("o", "="):           # an assignment: evaluate it, it changes nothing here
            self.take()
            return self.ternary()
        if name == "this":
            return self.this
        if name in ("true",):
            return 1.0
        if name in ("false",):
            return 0.0
        if name == "math.pi":
            return math.pi
        if name.startswith("math."):
            f = name[5:]
            x = [num(a) for a in args]
            try:
                return {
                    "sin": lambda: math.sin(math.radians(x[0])), "cos": lambda: math.cos(math.radians(x[0])),
                    "abs": lambda: abs(x[0]), "sqrt": lambda: math.sqrt(max(0.0, x[0])), "floor": lambda: float(math.floor(x[0])),
                    "ceil": lambda: float(math.ceil(x[0])), "round": lambda: float(round(x[0])), "trunc": lambda: float(int(x[0])),
                    "clamp": lambda: max(x[1], min(x[2], x[0])), "min": lambda: min(x[0], x[1]), "max": lambda: max(x[0], x[1]),
                    "lerp": lambda: x[0] + (x[1] - x[0]) * x[2], "pow": lambda: x[0] ** x[1], "mod": lambda: math.fmod(x[0], x[1]) if x[1] else 0.0,
                    "exp": lambda: math.exp(x[0]), "ln": lambda: math.log(x[0]) if x[0] > 0 else 0.0,
                    "atan2": lambda: math.degrees(math.atan2(x[0], x[1])), "atan": lambda: math.degrees(math.atan(x[0])),
                    "asin": lambda: math.degrees(math.asin(max(-1, min(1, x[0])))), "acos": lambda: math.degrees(math.acos(max(-1, min(1, x[0])))),
                }[f]()
            except (KeyError, IndexError, ValueError, OverflowError):
                return 0.0
        return float(MOLANG_OVERRIDES.get(name, 0.0))


def num(v):
    if isinstance(v, str) or v is None:
        return 0.0
    return float(v)


def truthy(v):
    if isinstance(v, str):
        return v != ""
    return bool(v)


def molang(expr, this=0.0, default=0.0):
    """A value or a Molang expression at rest; default when it can't be read."""
    if isinstance(expr, bool):
        return 1.0 if expr else 0.0
    if isinstance(expr, (int, float)):
        return float(expr)
    try:
        v = MolangEval(expr, this).run()
        return num(v) if not isinstance(v, str) else v
    except Exception:
        return default


def played_at_rest(d, anims, ctrls):
    """The vanilla animations an entity plays standing still (an adult), in play order."""
    short = d.get("animations") or {}
    out = []

    def play(full, depth):
        if full in ctrls and depth < 4:
            # a controller: from its initial state, follow the transitions that hold at rest
            c = ctrls[full]
            states = c.get("states") or {}
            name = c.get("initial_state", "default")
            for _ in range(8):
                moved = False
                for t in (states.get(name) or {}).get("transitions") or []:
                    target, cond = next(iter(t.items()))
                    if target in states and truthy(molang(cond, default=0.0)):
                        name, moved = target, True
                        break
                if not moved:
                    break
            visit((states.get(name) or {}).get("animations"), depth + 1)
        elif full in anims:
            out.append((full, anims[full]))

    def visit(entries, depth):
        """scripts.animate and controller states: names, or {name: condition}."""
        for e in entries or []:
            name, cond = (next(iter(e.items())) if isinstance(e, dict) else (e, None))
            if cond is not None and not truthy(molang(cond, default=0.0)):
                continue
            play(short.get(name, name), depth)
    visit(((d.get("scripts") or {}).get("animate")), 0)
    # the legacy "animation_controllers" list: {name: controller}, always running
    for e in d.get("animation_controllers") or []:
        for _, full in (e.items() if isinstance(e, dict) else [(e, e)]):
            play(full, 0)
    return out


def channel_at_rest(v):
    """A bone channel's value at time 0: [x, y, z] of numbers or expressions (keyframes: the first one)."""
    if isinstance(v, dict):
        if not v:
            return None
        k = sorted(v.keys(), key=lambda t: float(t) if re.match(r"^-?[0-9.]+$", str(t)) else 0)[0]
        v = v[k]
        if isinstance(v, dict):
            v = v.get("pre", v.get("post"))
    if isinstance(v, (int, float, str)):
        return [v, v, v]
    return v if isinstance(v, list) and len(v) == 3 else None


# Positions in the rest animations are baked only where the render check (devtools/render-models.py) proved
# how that model's animation writes them: as the bone's pivot shifted down 24 (the wolf - its mane sits 5 px
# forward of the model's place - the blaze's rods, the guardian's tail), or as the pivot itself (the
# guardian's spikes and eye, written "24 + ..."). Elsewhere they are restatements, or written some other way (the
# parrot's legs), and left out: every other model looked right without them. bone pattern -> shift.
POSITION_BASE = {"minecraft:wolf": {"*": 24}, "minecraft:blaze": {"*": 24},
                 "minecraft:guardian": {"spikepart*": 0, "eye": 0, "*": 24}}


def apply_rest_pose(bones, played, pos_base=None):
    """Bake the rest pose of the played animations into the bones (names matched without case): rotations
    added to the bone's own; with pos_base, position offsets moving the bone with everything under it. A
    rotation's "this" is the bone's running rotation; a position's is the bone's pivot, y lowered by
    pos_base. Returns {bone: what changed} for the log."""
    by = {b.get("name", "").lower(): b for b in bones}
    changed = {}
    moves = {}
    for _, a in played:
        for bname, ch in (a.get("bones") or {}).items():
            b = by.get(str(bname).lower())
            if b is None or not isinstance(ch, dict):
                continue
            if "rotation" in ch:
                rot = channel_at_rest(ch["rotation"])
                if rot is not None:
                    cur = list(b.get("rotation") or [0, 0, 0])
                    new = [cur[i] + molang(rot[i], this=cur[i]) for i in range(3)]
                    if any(abs(new[i] - cur[i]) > 1e-6 for i in range(3)):
                        b["rotation"] = [round(x, 4) for x in new]
                        changed[b["name"]] = {"rotation": b["rotation"]}
            shift_y = next((v for pat, v in (pos_base or {}).items() if fnmatch.fnmatchcase(b["name"].lower(), pat)), None)
            if "position" in ch and shift_y is not None:
                pos = channel_at_rest(ch["position"])
                if pos is not None:
                    pv = b.get("pivot") or [0, 0, 0]
                    base = [pv[0], pv[1] - shift_y, pv[2]]
                    acc = moves.setdefault(b["name"], [0.0, 0.0, 0.0])
                    for i in range(3):
                        here = base[i] + acc[i]
                        acc[i] += molang(pos[i], this=here)
    # move each bone (and everything under it) by its offset
    kids = {}
    for b in bones:
        kids.setdefault(b.get("parent"), []).append(b)

    def shift(b, d):
        b["pivot"] = [round((b.get("pivot") or [0, 0, 0])[i] + d[i], 4) for i in range(3)]
        for c in b.get("cubes", []):
            c["origin"] = [round(c["origin"][i] + d[i], 4) for i in range(3)]
            if "pivot" in c:
                c["pivot"] = [round(c["pivot"][i] + d[i], 4) for i in range(3)]
        for k in kids.get(b.get("name"), []):
            shift(k, d)
    for name, d in moves.items():
        if any(abs(x) > 1e-4 for x in d):
            b = next(x for x in bones if x.get("name") == name)
            shift(b, d)
            changed.setdefault(name, {})["moved"] = [round(x, 3) for x in d]
    return changed


# Models whose body still stands upright after their rest animations although the mob walks on four legs
# (the newest polar bear model dropped the old one's bind_pose_rotation); laid down like Java's
# QuadrupedModel, by turning the body's own cubes about its pivot so its children (head, legs) stay put.
LAY_BODY = {"minecraft:polar_bear"}


def lay_body(fmt, bones):
    body = next((b for b in bones if b.get("name", "").lower() == "body"), None)
    if body is None or body.get("bind_pose_rotation"):
        return False
    if fmt == "1.8":
        body["bind_pose_rotation"] = [90, 0, 0]
        return True
    pv = body.get("pivot") or [0, 0, 0]
    for c in body.get("cubes", []):
        if not c.get("rotation"):
            c["rotation"] = [90, 0, 0]
            c["pivot"] = list(pv)
    return True


def hidden_at_rest(d, rcs, bones):
    """Bones the vanilla render controllers hide on an adult standing still (hidden by every controller
    that draws the mob's own model)."""
    names = [b.get("name") for b in bones if b.get("name")]
    hidden = None
    for e in d.get("render_controllers") or []:
        name, cond = (next(iter(e.items())) if isinstance(e, dict) else (e, None))
        if cond is not None and not truthy(molang(cond, default=0.0)):
            continue
        rc = rcs.get(name)
        if not rc:
            continue
        geo = str(rc.get("geometry", ""))
        if "Geometry.default" not in geo and "Array." not in geo:
            continue
        vis = {n: True for n in names}
        for rule in rc.get("part_visibility") or []:
            for pat, expr in rule.items():
                on = truthy(molang(expr, default=1.0))
                for n in names:
                    if fnmatch.fnmatchcase(n.lower(), str(pat).lower()):
                        vis[n] = on
        off = {n for n, v in vis.items() if not v}
        hidden = off if hidden is None else hidden & off
    return hidden or set()



def material_parents():
    """Each vanilla entity material's parent (materials/entity.material, which ships loose)."""
    parents = {}
    for pack in ("vanilla", "vanilla_base"):
        path = os.path.join(GAME, "data", "resource_packs", pack, "materials", "entity.material")
        if not os.path.exists(path):
            continue
        try:
            with open(path, "rb") as f:
                doc = load_json(f.read())
        except Exception:
            continue
        for k in (doc.get("materials") or {}):
            name, _, parent = k.partition(":")
            parents[name] = parent or None
    return parents


def single_texture(mat, parents, fallback="entity_alphatest"):
    """A body has one texture: a vanilla material that blends several (the horse's markings and armour, the
    llama's decor: entity_multitexture) is swapped for a one-texture one."""
    seen, cur = 0, mat
    while cur and seen < 16:
        if cur.startswith("entity_multitexture"):
            return fallback
        cur, seen = parents.get(cur), seen + 1
    return mat


def has_health(mobs_js, ident):
    m = re.search(r'"%s": \[[0-9.]+, [0-9.]+, \[[^\]]*\], (?:true|false), ([^\]]+)\]' % re.escape(ident), mobs_js)
    return bool(m) and m.group(1).strip() != "null"


def mob_families(mobs_js, ident):
    m = re.search(r'"%s": \[[0-9.]+, [0-9.]+, (\[[^\]]*\])' % re.escape(ident), mobs_js)
    return json.loads(m.group(1)) if m else []


def first(d, *keys):
    for k in keys:
        if d.get(k):
            return d[k]
    return next(iter(d.values())) if d else None


def body():
    mobs_js = open(os.path.join(BP, "scripts", "data", "mobs.js"), encoding="utf-8").read()
    sizes = {m.group(1): (float(m.group(2)), float(m.group(3))) for m in re.finditer(r'"(minecraft:[a-z_0-9]+)": \[([0-9.]+), ([0-9.]+),', mobs_js)}
    ents, geos, anims, ctrls, rcs = vanilla_assets()
    parents = material_parents()
    hides = {}            # bone name -> kind indices whose vanilla controllers hide it at rest
    # kind 0: anything unknown - this pack's own four-legged shape in plain flesh
    generic = {"description": {"identifier": "geometry.evilcrawler.corpse.k0", "texture_width": 64, "texture_height": 64}
               | {"visible_bounds_width": 4, "visible_bounds_height": 4, "visible_bounds_offset": [0, 0, 0]},
               "bones": generic_bones()}
    kinds = [("evilcrawler:generic", "textures/entity/evilcrawler/flesh", "entity_alphatest", 1.5)]
    models_112, models_18 = [generic], {}
    skipped = []
    for ident in sorted(ents):
        d = ents[ident]
        path = first(d.get("textures") or {}, "default", "base")
        if not path or not path.startswith("textures/entity/"):
            continue
        fams = mob_families(mobs_js, ident)
        if ident not in sizes or (ident != "minecraft:player" and (not has_health(mobs_js, ident) or "inanimate" in fams
                                                                    or ident in ("minecraft:armor_stand", "minecraft:npc", "minecraft:agent", "minecraft:tripod_camera"))):
            continue
        w, h = sizes[ident]
        if ident != "minecraft:player" and not (0.75 <= h <= 2.5 and w <= 1.5):
            continue   # never edible (isEdible: 30..100 units tall, at most 60 wide)
        if not texture_size(path):
            skipped.append(ident + " (no texture)")
            continue
        gid = first(d.get("geometry") or {}, "default")
        if gid not in geos:
            skipped.append("%s (no model %s)" % (ident, gid))
            continue
        fmt, bones, tw, th = resolve_geometry(geos, gid)
        posed = apply_rest_pose(bones, played_at_rest(d, anims, ctrls), POSITION_BASE.get(ident))
        if ident in LAY_BODY and lay_body(fmt, bones):
            posed["body"] = {"laid down": [90, 0, 0]}
        hidden = hidden_at_rest(d, rcs, bones)
        for n in hidden:
            hides.setdefault(n, []).append(len(kinds))
        if posed or hidden:
            print("  body: %-28s rest pose %s%s" % (ident, json.dumps(posed) if posed else "-", ("  hides " + ", ".join(sorted(hidden))) if hidden else ""))
        out_id = "geometry.evilcrawler.corpse.k%d" % len(kinds)
        fmt, out_id, geo, height = corpse_geometry(out_id, fmt, bones, tw, th, hidden)
        if fmt == "1.12":
            models_112.append(geo)
        else:
            models_18[out_id] = geo
        mat = single_texture(first(d.get("materials") or {}, "default") or "entity_alphatest", parents,
                             "horse" if "horse" in parents and ident == "minecraft:horse" else "entity_alphatest")
        # the scale reference is the mob type's own height (its hit box), not the model's: an adult is drawn
        # at exactly the game's size, a baby or a resized one in proportion (a spider's model is 0.5 tall)
        kinds.append((ident, path, mat, round(h, 3)))
    for s in skipped:
        print("  body: skipped", s)

    lines = ["// GENERATED by devtools/gen-rp.py from the installed game - do not edit.",
             "// The body's look: vanilla typeId -> [kind index, the mob type's height in blocks]. Each kind is drawn",
             "// with that mob's own vanilla model, material and texture (resource pack entity/body.entity.json).",
             "export const KINDS = {"]
    for i, (ident, path, mat, height) in enumerate(kinds):
        lines.append("  %s: [%d, %s]," % (json.dumps(ident), i, height))
    lines += ["};", "",
              "function kindOf(typeId) {",
              "  return KINDS[typeId] || KINDS[typeId + \"_v2\"];",
              "}", "",
              "export function kindIndex(typeId) {",
              "  const k = kindOf(typeId);",
              "  return k ? k[0] : 0;",
              "}", "",
              "/** The mob type's standard height (blocks): the victim's own height over this is the body's scale. */",
              "export function modelHeight(typeId) {",
              "  const k = kindOf(typeId);",
              "  return k ? k[1] : %s;" % kinds[0][3],
              "}", ""]
    with open(os.path.join(BP, "scripts", "data", "kinds.js"), "w", encoding="utf-8", newline="\n") as f:
        f.write("\n".join(lines))

    S = [
        "v.ax = %s; v.ay = %s; v.az = %s;" % (prop("ax"), prop("ay"), prop("az")),
        "v.ah = math.sqrt(v.ax * v.ax + v.az * v.az);",
        "v.yaw = math.atan2(v.ax, v.az);",
        "v.pitch = math.atan2(-v.ay, v.ah);",
        "v.th = %s;" % prop("th"),
        "v.tt = q.life_time * 57.2958;",
        # h: the victim's height over its model's (corpse.js), sc: what is left of it
        "v.k = %s * math.clamp(%s, 0.2, 3);" % (prop("sc"), prop("h")),
    ]
    names = sorted(set(m.group(1) for st in S for m in re.finditer(r"(v\.[a-z]+) =", st)))
    mats = []
    for k in kinds:
        if k[2] not in mats:
            mats.append(k[2])
    dump(os.path.join(RP, "entity", "body.entity.json"), {
        "format_version": "1.10.0",
        "minecraft:client_entity": {
            "description": {
                "identifier": "evilcrawler:body",
                "materials": {"m%d" % i: m for i, m in enumerate(mats)},
                "textures": {"k%d" % i: k[1] for i, k in enumerate(kinds)},
                "geometry": {"k%d" % i: "geometry.evilcrawler.corpse.k%d" % i for i in range(len(kinds))},
                "animations": {"pose": "animation.evilcrawler.body.pose"},
                "scripts": {"initialize": ["%s = 0;" % n for n in names], "pre_animation": S, "animate": ["pose"]},
                "render_controllers": ["controller.render.evilcrawler.body"],
            }
        }
    })
    t = "(v.th ?? 0)"
    tt = "(v.tt ?? 0)"
    bones = {
        "ec_root": {"position": [0, 2.4, 0], "rotation": [0, "180 - q.body_y_rotation", 0]},
        "ec_aimy": {"rotation": [0, "-(v.yaw ?? 0)", 0]},
        "ec_aimp": {"rotation": ["-(v.pitch ?? 0)", 0, 0]},
        "ec_thrash": {"rotation": ["math.sin(%s * 31) * 14.3 * %s" % (tt, t), "180 + math.sin(%s * 23) * 17.2 * %s" % (tt, t),
                                   "math.sin(%s * 27) * 14.3 * %s" % (tt, t)],
                      "scale": ["(v.k ?? 1)", "(v.k ?? 1)", "(v.k ?? 1)"]},
        "ec_lie": {"rotation": [-90, 0, 0]},
        "head": {"rotation": [0, "math.sin(%s * 9) * 25 * %s" % (tt, t), 0]},
    }
    for name, (axis, rate, amp, sign) in KICKS.items():
        rot = [0, 0, 0]
        rot[axis] = "%smath.sin(%s * %d) * %d * %s" % ("" if sign > 0 else "-", tt, rate, amp, t)
        bones[name] = {"rotation": rot}
    dump(os.path.join(RP, "animations", "body.animation.json"), {
        "format_version": "1.8.0",
        "animations": {"animation.evilcrawler.body.pose": {"loop": True, "bones": bones}}
    })
    kind = prop("kind")
    tint = prop("tint")
    dump(os.path.join(RP, "render_controllers", "body.render_controllers.json"), {"format_version": "1.10.0", "render_controllers": {
        "controller.render.evilcrawler.body": {
            "arrays": {
                "textures": {"Array.skins": ["Texture.k%d" % i for i in range(len(kinds))]},
                "geometries": {"Array.geos": ["Geometry.k%d" % i for i in range(len(kinds))]},
                "materials": {"Array.mats": ["Material.m%d" % mats.index(k[2]) for k in kinds]},
            },
            "geometry": "Array.geos[%s]" % kind,
            "materials": [{"*": "Array.mats[%s]" % kind}],
            "textures": ["Array.skins[%s]" % kind],
            # what each mob's own vanilla controllers hide at rest (saddles, chest bags, uncrossed arms)
            "part_visibility": [{bone_name(n): " && ".join("%s != %d" % (kind, k) for k in ks)} for n, ks in sorted(hides.items())],
            # Java multiplies the body by its tint (paler and redder as it is drained, dark when charred);
            # here: an overlay toward the tint times a typical skin's brightness, as strong as the tint is dark
            "overlay_color": {"r": "math.floor(%s / 65536) / 255 * 0.55" % tint, "g": "math.mod(math.floor(%s / 256), 256) / 255 * 0.55" % tint,
                              "b": "math.mod(%s, 256) / 255 * 0.55" % tint,
                              "a": "1 - math.min(math.floor(%s / 65536), math.min(math.mod(math.floor(%s / 256), 256), math.mod(%s, 256))) / 255" % (tint, tint, tint)},
        }}})

    stale = os.path.join(RP, "models", "entity", "body.geo.json")
    if os.path.exists(stale):
        os.remove(stale)
    dump(os.path.join(RP, "models", "entity", "corpse.geo.json"), {"format_version": "1.12.0", "minecraft:geometry": models_112})
    legacy = {"format_version": "1.8.0"}
    legacy.update(models_18)
    dump(os.path.join(RP, "models", "entity", "corpse_legacy.geo.json"), legacy)

    dump(os.path.join(BP, "entities", "body.json"), {
        "format_version": "1.21.90",
        "minecraft:entity": {
            "description": {"identifier": "evilcrawler:body", "is_spawnable": False, "is_summonable": True, "properties": {
                "evilcrawler:kind": {"type": "int", "range": [0, 255], "default": 0, "client_sync": True},
                # (round 2's body shape; unused since every kind has its own model - kept so saved bodies load as they were)
                "evilcrawler:geo": {"type": "int", "range": [0, 15], "default": 0, "client_sync": True},
                "evilcrawler:ax": {"type": "float", "range": [-1.0, 1.0], "default": 1.0, "client_sync": True},
                "evilcrawler:ay": {"type": "float", "range": [-1.0, 1.0], "default": 0.0, "client_sync": True},
                "evilcrawler:az": {"type": "float", "range": [-1.0, 1.0], "default": 0.0, "client_sync": True},
                "evilcrawler:th": {"type": "float", "range": [0.0, 1.0], "default": 0.0, "client_sync": True},
                "evilcrawler:sc": {"type": "float", "range": [0.0, 1.0], "default": 1.0, "client_sync": True},
                "evilcrawler:h": {"type": "float", "range": [0.0, 4.0], "default": 1.0, "client_sync": True},
                "evilcrawler:tint": {"type": "int", "range": [0, 16777215], "default": 16777215, "client_sync": True},
            }},
            "components": {
                "minecraft:physics": {"has_gravity": False, "has_collision": False},
                "minecraft:collision_box": {"width": 0.5, "height": 0.35},
                "minecraft:pushable": {"is_pushable": False, "is_pushable_by_piston": False},
                "minecraft:knockback_resistance": {"value": 1.0},
                "minecraft:health": {"value": 1000, "max": 1000},
                "minecraft:type_family": {"family": ["evilcrawler_body", "inanimate"]},
                "minecraft:persistent": {},
            },
        }
    })
    return len(kinds)


def cube(origin, size, uv, mirror=False):
    c = {"origin": origin, "size": size, "uv": uv}
    if mirror:
        c["mirror"] = True
    return c


def generic_bones():
    """Kind 0 (a victim the game has no model for): this pack's own four-legged shape, standing, centred on
    the origin, under the pose bones."""
    top = [{"name": POSE_BONES[0], "pivot": [0, 0, 0]}]
    for i in range(1, len(POSE_BONES)):
        top.append({"name": POSE_BONES[i], "parent": POSE_BONES[i - 1], "pivot": [0, 0, 0]})
    lie = POSE_BONES[-1]
    y = -12
    return top + [
        {"name": "torso", "parent": lie, "pivot": [0, 17 + y, 2], "rotation": [90, 0, 0], "cubes": [cube([-6, 7 + y, -3], [12, 18, 10], [18, 4])]},
        {"name": "head", "parent": lie, "pivot": [0, 18 + y, -8], "cubes": [cube([-4, 14 + y, -14], [8, 8, 6], [0, 0])]},
        {"name": "leg0", "parent": lie, "pivot": [-3, 12 + y, 7], "cubes": [cube([-5, 0 + y, 5], [4, 12, 4], [0, 16])]},
        {"name": "leg1", "parent": lie, "pivot": [3, 12 + y, 7], "cubes": [cube([1, 0 + y, 5], [4, 12, 4], [0, 16], True)]},
        {"name": "leg2", "parent": lie, "pivot": [-3, 12 + y, -5], "cubes": [cube([-5, 0 + y, -7], [4, 12, 4], [0, 16])]},
        {"name": "leg3", "parent": lie, "pivot": [3, 12 + y, -5], "cubes": [cube([1, 0 + y, -7], [4, 12, 4], [0, 16], True)]},
    ]


# =============================================================== the invisible ones
def invisible(ident, geo, extra_bounds=2):
    dump(os.path.join(RP, "entity", ident.split(":")[1] + ".entity.json"), {
        "format_version": "1.10.0",
        "minecraft:client_entity": {"description": {
            "identifier": ident,
            "materials": {"default": "entity_alphatest"},
            "textures": {"default": "textures/entity/evilcrawler/flesh"},
            "geometry": {"default": geo},
            "render_controllers": ["controller.render.evilcrawler.invisible"],
        }}})


def invisibles():
    dump(os.path.join(RP, "models", "entity", "invisible.geo.json"), {
        "format_version": "1.12.0",
        "minecraft:geometry": [{"description": {"identifier": "geometry.evilcrawler.invisible", "texture_width": 16, "texture_height": 16,
                                                "visible_bounds_width": 2, "visible_bounds_height": 2, "visible_bounds_offset": [0, 0, 0]},
                                "bones": [{"name": "root", "pivot": [0, 0, 0]}]}]})
    dump(os.path.join(RP, "render_controllers", "invisible.render_controllers.json"), {"format_version": "1.10.0", "render_controllers": {
        "controller.render.evilcrawler.invisible": {"geometry": "Geometry.default", "materials": [{"*": "Material.default"}], "textures": ["Texture.default"]}}})
    invisible("evilcrawler:evil_crawler", "geometry.evilcrawler.invisible")
    invisible("evilcrawler:grip", "geometry.evilcrawler.invisible")


# =============================================================== the egg
EGG_SLICES = 15


def egg():
    """The Java egg: an ellipsoid of the melon's size (half extents 15.4 x 15.7 x 17.9 Hammer units), the
    flesh in EGG_COLOR (180, 35, 30) brightened as its vertex colours are (x1.35, x1.6, x1.6). Built as
    fifteen octagonal slices along its long axis, each as wide as the ellipsoid is there, so it reads round."""
    dump(os.path.join(RP, "entity", "evil_crawler_egg.entity.json"), {
        "format_version": "1.10.0",
        "minecraft:client_entity": {
            "description": {
                "identifier": "evilcrawler:evil_crawler_egg",
                "materials": {"default": "entity_alphatest"},
                "textures": {"default": "textures/entity/evilcrawler/egg"},
                "geometry": {"default": "geometry.evilcrawler.egg"},
                "animations": {"pose": "animation.evilcrawler.egg.pose"},
                "scripts": {
                    "initialize": ["v.lx = 0;", "v.ly = 0;", "v.lz = 0;", "v.lh = 0;", "v.hatch = 0;", "v.throb = 1;"],
                    "pre_animation": [
                        "v.lx = %s; v.ly = %s; v.lz = %s;" % (prop("lx"), prop("ly"), prop("lz")),
                        "v.lh = math.sqrt(v.lx * v.lx + v.lz * v.lz);",
                        "v.hatch = %s;" % prop("hatch"),
                        "v.throb = (v.hatch < 10) ? 1 + 0.04 * math.sin(q.life_time * 20 * (0.4 + (10 - v.hatch) * 0.08) * 57.2958) : 1;",
                    ],
                    "animate": ["pose"],
                },
                "render_controllers": ["controller.render.evilcrawler.egg"],
            }
        }
    })
    dump(os.path.join(RP, "animations", "evil_crawler_egg.animation.json"), {
        "format_version": "1.8.0",
        "animations": {"animation.evilcrawler.egg.pose": {"loop": True, "bones": {
            "root": {"position": [0, 6.4, 0], "rotation": [0, "180 - q.body_y_rotation", 0]},
            "ey": {"rotation": [0, "-math.atan2((v.lx ?? 0), (v.lz ?? 1))", 0]},
            "ep": {"rotation": ["-math.atan2(-(v.ly ?? 0), (v.lh ?? 1))", 0, 0]},
            "er": {"rotation": [0, 0, "%s" % prop("roll")], "scale": ["(v.throb ?? 1)", "(v.throb ?? 1)", "(v.throb ?? 1)"]},
        }}}
    })
    ax, az = 6.2, 7.16                      # radius across (15.4-15.7 units) and half length (17.9 units), in px
    bones = [{"name": "root", "pivot": [0, 0, 0]},
             {"name": "ey", "parent": "root", "pivot": [0, 0, 0]},
             {"name": "ep", "parent": "ey", "pivot": [0, 0, 0]},
             {"name": "er", "parent": "ep", "pivot": [0, 0, 0]}]
    dz = 2 * az / EGG_SLICES
    for i in range(EGG_SLICES):
        z0 = -az + i * dz
        zc = z0 + dz / 2
        r = ax * math.sqrt(max(0.0, 1 - (zc / az) ** 2))
        t = r * 0.41421356
        v0 = i * (64 / EGG_SLICES)
        for j in range(4):
            face = lambda slot: {"uv": [slot * 4, round(v0, 3)], "uv_size": [4, round(64 / EGG_SLICES, 3)]}  # noqa: E731
            cube = {"origin": [-t, -r, z0], "size": [2 * t, 2 * r, dz],
                    "uv": {"up": face((2 + j) % 8), "down": face((6 + j) % 8), "east": face(j), "west": face(j + 4),
                           "north": face(j), "south": face(j + 4)}}
            bones.append({"name": "e%d_%d" % (i, j), "parent": "er", "pivot": [0, 0, 0], "rotation": [0, 0, 45 * j], "cubes": [cube]})
    dump(os.path.join(RP, "models", "entity", "evil_crawler_egg.geo.json"), {
        "format_version": "1.12.0",
        "minecraft:geometry": [{"description": {"identifier": "geometry.evilcrawler.egg", "texture_width": 32, "texture_height": 64,
                                                "visible_bounds_width": 2, "visible_bounds_height": 2, "visible_bounds_offset": [0, 0.5, 0]},
                                "bones": bones}]
    })
    dump(os.path.join(RP, "render_controllers", "evil_crawler_egg.render_controllers.json"), {"format_version": "1.10.0", "render_controllers": {
        "controller.render.evilcrawler.egg": {"geometry": "Geometry.default", "materials": [{"*": "Material.default"}], "textures": ["Texture.default"]}}})


# =============================================================== textures
def textures():
    out = os.path.join(RP, "textures", "entity", "evilcrawler")
    os.makedirs(out, exist_ok=True)
    w, h, px = pngtool.read(os.path.join(JAVA_TEX, "entity", "flesh.png"))
    px = [[(p[0], p[1], p[2], 255) for p in row] for row in px]
    pngtool.write(os.path.join(out, "flesh.png"), 64, 128, pngtool.scale(w, h, px, 64, 128))
    stale = os.path.join(out, "flesh_tube.png")
    if os.path.exists(stale):
        os.remove(stale)
    # the egg: EGG_COLOR (180, 35, 30) x (1.35, 1.6, 1.6), times the flesh (Java's egg vertex colour)
    tile = flesh_tile()
    ec = (min(255, 180 * 1.35), min(255, 35 * 1.6), min(255, 30 * 1.6))
    egg_px = [[(int(ec[0] * t[0] / 255), int(ec[1] * t[1] / 255), int(ec[2] * t[2] / 255), 255) for t in row] for row in tile]
    pngtool.write(os.path.join(out, "egg.png"), STRIP_W, STRIP_H // 4, egg_px)
    items = os.path.join(RP, "textures", "items", "evilcrawler")
    os.makedirs(items, exist_ok=True)
    for name in ("evil_crawler", "evil_crawler_loose", "evil_crawler_egg", "crawler_tamer"):
        w2, h2, p2 = pngtool.read(os.path.join(JAVA_TEX, "item", name + ".png"))
        pngtool.write(os.path.join(items, name + ".png"), w2, h2, p2)
    disc = []
    for y in range(8):
        row = []
        for x in range(8):
            d = ((x - 3.5) ** 2 + (y - 3.5) ** 2) ** 0.5
            a = 255 if d < 2.6 else (150 if d < 3.4 else 0)
            row.append((255, 255, 255, a))
        disc.append(row)
    part = os.path.join(RP, "textures", "particle")
    os.makedirs(part, exist_ok=True)
    pngtool.write(os.path.join(part, "evilcrawler_dust.png"), 8, 8, disc)


if __name__ == "__main__":
    n_skins = skins()
    n, i, chars = tube(n_skins)
    kinds = body()
    egg()
    invisibles()
    textures()
    print("tube: %d pre_animation statements (%d chars), %d variables; %d skins; body: %d kinds" % (n, chars, i, n_skins, kinds))
