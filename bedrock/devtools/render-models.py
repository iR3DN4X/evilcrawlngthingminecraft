"""Draws this pack's body models (resource_pack/models/entity/corpse*.geo.json) with the installed game's own
textures, standing, so they can be checked without the game.

Run:  py -3 -I devtools/render-models.py <out.png> [mob ...]      (mob = sheep, minecraft:chicken, ...)

A plain software renderer: bones (pivot, rest rotation carried to children, a legacy bind_pose_rotation on
the bone's own cubes only), cubes (inflate, box or per-face UV, mirror, a cube rotation about its pivot or,
without one, its centre), orthographic, z-buffered, flat shaded. Box UV faces follow the usual layout.
"""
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
GAME = r"C:\XboxGames\Minecraft for Windows\Content"
sys.path.insert(0, HERE)
import pngtool  # noqa: E402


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


def texture_bytes(path):
    if path.startswith("textures/entity/evilcrawler/"):
        p = os.path.join(RP, *path.split("/")) + ".png"
        return open(p, "rb").read() if os.path.exists(p) else None
    rp = os.path.join(GAME, "data", "resource_packs")
    parts = path.split("/")
    for pack in sorted([p for p in os.listdir(rp) if version_key(p) is not None], key=version_key, reverse=True):
        for ext in (".png", ".tga"):
            loose = os.path.join(rp, pack, *parts) + ext
            if os.path.exists(loose):
                return open(loose, "rb").read()
        arc = os.path.join(rp, pack, "__brarchive", *parts[:-2], parts[-2] + ".brarchive")
        if os.path.exists(arc):
            files = brarchive(arc)
            for ext in (".png", ".tga"):
                if parts[-1] + ext in files:
                    return files[parts[-1] + ext]
    return None


def read_tga(data):
    idlen, itype = data[0], data[2]
    w, h = struct.unpack_from("<HH", data, 12)
    bpp, desc = data[16], data[17]
    pos, n, bp, out = 18 + idlen, w * h, bpp // 8, []
    if itype in (10, 11):
        while len(out) < n:
            c = data[pos]
            pos += 1
            if c & 0x80:
                px = data[pos:pos + bp]
                pos += bp
                out.extend([px] * ((c & 0x7f) + 1))
            else:
                for _ in range((c & 0x7f) + 1):
                    out.append(data[pos:pos + bp])
                    pos += bp
    else:
        for _ in range(n):
            out.append(data[pos:pos + bp])
            pos += bp
    rows = [out[y * w:(y + 1) * w] for y in range(h)]
    if not desc & 0x20:
        rows.reverse()
    return w, h, [[(p[2], p[1], p[0], p[3] if bp == 4 else 255) for p in r] for r in rows]


def texture(path):
    data = texture_bytes(path)
    if data is None:
        return None
    return pngtool.read(data) if data[1:4] == b"PNG" else read_tga(data)


def euler(r):
    if not r:
        return [[1, 0, 0], [0, 1, 0], [0, 0, 1]]
    ax, ay, az = math.radians(-r[0]), math.radians(-r[1]), math.radians(r[2])
    cx, sx, cy, sy, cz, sz = math.cos(ax), math.sin(ax), math.cos(ay), math.sin(ay), math.cos(az), math.sin(az)
    rx = [[1, 0, 0], [0, cx, -sx], [0, sx, cx]]
    ry = [[cy, 0, sy], [0, 1, 0], [-sy, 0, cy]]
    rz = [[cz, -sz, 0], [sz, cz, 0], [0, 0, 1]]
    mul = lambda a, b: [[sum(a[i][k] * b[k][j] for k in range(3)) for j in range(3)] for i in range(3)]  # noqa: E731
    return mul(rz, mul(ry, rx))


def turn(m, pv, p):
    q = [p[i] - pv[i] for i in range(3)]
    return [sum(m[i][k] * q[k] for k in range(3)) + pv[i] for i in range(3)]


def faces_of(geo, hidden=()):
    """World-space quads [(corners TL, TR, BR, BL), uv rect (u0, v0, u1, v1), normal-ish] of a model."""
    bones = geo["bones"]
    by = {b["name"]: b for b in bones}
    memo = {}

    def place(name, depth=0):
        if name in memo:
            return memo[name]
        b = by[name]
        m, pv = euler(b.get("rotation")), b.get("pivot") or [0, 0, 0]
        par = b.get("parent")
        up = place(par, depth + 1) if par in by and depth < 40 else (lambda p: p)
        memo[name] = lambda p, m=m, pv=pv, up=up: up(turn(m, pv, p))
        return memo[name]

    out = []
    for b in bones:
        if b.get("neverRender") or not b.get("cubes") or b["name"] in hidden:
            continue
        pb = place(b["name"])
        bm, bpv = euler(b.get("bind_pose_rotation")), b.get("pivot") or [0, 0, 0]
        f = (lambda p, bm=bm, bpv=bpv, pb=pb: pb(turn(bm, bpv, p))) if b.get("bind_pose_rotation") else pb
        for c in b["cubes"]:
            o, s = c["origin"], c["size"]
            inf = c.get("inflate", b.get("inflate", 0)) or 0
            mirror = c.get("mirror", b.get("mirror", False))
            x0, y0, z0 = o[0] - inf, o[1] - inf, o[2] - inf
            x1, y1, z1 = o[0] + s[0] + inf, o[1] + s[1] + inf, o[2] + s[2] + inf
            cm = euler(c.get("rotation"))
            cp = c.get("pivot") or [o[0] + s[0] / 2, o[1] + s[1] / 2, o[2] + s[2] / 2]
            P = lambda x, y, z: f(turn(cm, cp, [x, y, z]) if c.get("rotation") else [x, y, z])  # noqa: E731
            w, h, d = s
            uv = c.get("uv", [0, 0])
            if isinstance(uv, dict):
                rect = {}
                for k, fv in uv.items():
                    u, v = fv["uv"]
                    du, dv = fv.get("uv_size", [0, 0])
                    rect[k] = (u, v, u + du, v + dv)
            else:
                u, v = uv
                rect = {"up": (u + d, v, u + d + w, v + d), "down": (u + d + w, v + d, u + d + 2 * w, v),
                        "east": (u, v + d, u + d, v + d + h), "north": (u + d, v + d, u + d + w, v + d + h),
                        "west": (u + d + w, v + d, u + 2 * d + w, v + d + h), "south": (u + 2 * d + w, v + d, u + 2 * d + 2 * w, v + d + h)}
                if mirror:
                    rect = {k: (r[2], r[1], r[0], r[3]) for k, r in rect.items()}
                    rect["east"], rect["west"] = rect["west"], rect["east"]
            quads = {
                "north": [P(x1, y1, z0), P(x0, y1, z0), P(x0, y0, z0), P(x1, y0, z0)],
                "south": [P(x0, y1, z1), P(x1, y1, z1), P(x1, y0, z1), P(x0, y0, z1)],
                "east": [P(x1, y1, z1), P(x1, y1, z0), P(x1, y0, z0), P(x1, y0, z1)],
                "west": [P(x0, y1, z0), P(x0, y1, z1), P(x0, y0, z1), P(x0, y0, z0)],
                "up": [P(x1, y1, z1), P(x0, y1, z1), P(x0, y1, z0), P(x1, y1, z0)],
                "down": [P(x1, y0, z0), P(x0, y0, z0), P(x0, y0, z1), P(x1, y0, z1)],
            }
            for k, q in quads.items():
                if k in rect:
                    out.append((q, rect[k]))
    return out


def render(geo, tex, tw, th, view, size=170, scale=4.0, hidden=()):
    W = H = size
    img = [[(28, 28, 32, 255)] * W for _ in range(H)]
    zb = [[-1e9] * W for _ in range(H)]
    V = euler(view)
    tw_, th_, px = tex
    light = [0.35, 0.8, -0.5]
    ln = math.sqrt(sum(x * x for x in light))
    light = [x / ln for x in light]
    for q, (u0, v0, u1, v1) in faces_of(geo, hidden):
        # Bedrock draws models mirrored in x
        pts = [[-p[0], p[1], p[2]] for p in q]
        pts = [[sum(V[i][k] * p[k] for k in range(3)) for i in range(3)] for p in pts]
        e1 = [pts[1][i] - pts[0][i] for i in range(3)]
        e2 = [pts[3][i] - pts[0][i] for i in range(3)]
        nrm = [e1[1] * e2[2] - e1[2] * e2[1], e1[2] * e2[0] - e1[0] * e2[2], e1[0] * e2[1] - e1[1] * e2[0]]
        nl = math.sqrt(sum(x * x for x in nrm)) or 1
        shade = 0.45 + 0.55 * abs(sum(nrm[i] / nl * light[i] for i in range(3)))
        scr = [(W / 2 + p[0] * scale, H / 2 - p[1] * scale, p[2]) for p in pts]
        st = [(0, 0), (1, 0), (1, 1), (0, 1)]
        for tri in ((0, 1, 2), (0, 2, 3)):
            a, b, c = (scr[i] for i in tri)
            ta, tb, tc = (st[i] for i in tri)
            den = (b[1] - c[1]) * (a[0] - c[0]) + (c[0] - b[0]) * (a[1] - c[1])
            if abs(den) < 1e-9:
                continue
            xs0, xs1 = int(max(0, min(a[0], b[0], c[0]))), int(min(W - 1, max(a[0], b[0], c[0]) + 1))
            ys0, ys1 = int(max(0, min(a[1], b[1], c[1]))), int(min(H - 1, max(a[1], b[1], c[1]) + 1))
            for y in range(ys0, ys1 + 1):
                for x in range(xs0, xs1 + 1):
                    px_, py_ = x + 0.5, y + 0.5
                    l1 = ((b[1] - c[1]) * (px_ - c[0]) + (c[0] - b[0]) * (py_ - c[1])) / den
                    l2 = ((c[1] - a[1]) * (px_ - c[0]) + (a[0] - c[0]) * (py_ - c[1])) / den
                    l3 = 1 - l1 - l2
                    if l1 < -1e-6 or l2 < -1e-6 or l3 < -1e-6:
                        continue
                    z = l1 * a[2] + l2 * b[2] + l3 * c[2]
                    if z <= zb[y][x]:
                        continue
                    s_ = l1 * ta[0] + l2 * tb[0] + l3 * tc[0]
                    t_ = l1 * ta[1] + l2 * tb[1] + l3 * tc[1]
                    u = (u0 + s_ * (u1 - u0)) * tw_ / tw
                    v = (v0 + t_ * (v1 - v0)) * th_ / th
                    iu, iv = min(tw_ - 1, max(0, int(u))), min(th_ - 1, max(0, int(v)))
                    col = px[iv][iu]
                    if col[3] == 0:
                        continue
                    zb[y][x] = z
                    img[y][x] = (int(col[0] * shade), int(col[1] * shade), int(col[2] * shade), 255)
    return img


def main():
    out = sys.argv[1]
    want = [m if ":" in m else "minecraft:" + m for m in sys.argv[2:]]
    kinds = {}
    for m in re.finditer(r'"([a-z_:0-9]+)": \[(\d+), ', open(os.path.join(BP, "scripts", "data", "kinds.js"), encoding="utf-8").read()):
        kinds[m.group(1)] = int(m.group(2))
    ent = json.load(open(os.path.join(RP, "entity", "body.entity.json"), encoding="utf-8"))["minecraft:client_entity"]["description"]
    geos = {}
    for g in json.load(open(os.path.join(RP, "models", "entity", "corpse.geo.json"), encoding="utf-8"))["minecraft:geometry"]:
        d = g["description"]
        geos[d["identifier"]] = (g, d.get("texture_width"), d.get("texture_height"))
    for k, v in json.load(open(os.path.join(RP, "models", "entity", "corpse_legacy.geo.json"), encoding="utf-8")).items():
        if k.startswith("geometry."):
            geos[k] = (v, v.get("texturewidth"), v.get("textureheight"))
    rc = json.load(open(os.path.join(RP, "render_controllers", "body.render_controllers.json"), encoding="utf-8"))
    rules = next(iter(rc["render_controllers"].values())).get("part_visibility", [])
    tiles = []
    for ident in (want or sorted(kinds)):
        i = kinds[ident]
        # the body controller's part_visibility: "kind != N && ..." hides the bone for kind N
        hidden = {n for r in rules for n, e in r.items() if re.search(r"!= %d(?!\d)" % i, str(e))}
        g, tw, th = geos[ent["geometry"]["k%d" % i]]
        tex = texture(ent["textures"]["k%d" % i])
        if tex is None:
            print("no texture for", ident)
            continue
        tw, th = tw or tex[0], th or tex[1]
        row = [render(g, tex, tw, th, v, hidden=hidden) for v in ([12, 30, 0], [8, 150, 0], [0, 90, 0])]
        tiles.append(row)
        print("row %d: %s (%s, texture %dx%d, uv space %sx%s)" % (len(tiles), ident, ent["geometry"]["k%d" % i], tex[0], tex[1], tw, th))
    if not tiles:
        return
    S = len(tiles[0][0])
    W, H = S * 3, S * len(tiles)
    canvas = [[(0, 0, 0, 255)] * W for _ in range(H)]
    for r, row in enumerate(tiles):
        for c, img in enumerate(row):
            for y in range(S):
                canvas[r * S + y][c * S:(c + 1) * S] = img[y]
    pngtool.write(out, W, H, canvas)
    print("wrote", out)


if __name__ == "__main__":
    main()
