"""Generates behavior_pack/scripts/data/mobs.js from the INSTALLED game's own vanilla files.

Run:  py -3 -I devtools/gen-mob-table.py ["<game Content folder>"]

Bedrock's Script API has no bounding box, no "is this a Mob / Enemy / flyer" and no way to ask a mob
for its hurt/death/ambient sound. The Java mod reads all of those straight off the entity, so the
port carries the same facts as a table, taken from the game itself:

  - size:     minecraft:collision_box (width, height) of each vanilla entity (the Java bounding box)
  - family:   minecraft:type_family families (monster, mob, ...; used for Enemy / golem / creature)
  - flies:    minecraft:can_fly, navigation.fly/hover/swim, or a family that never walks (the Java
              walks() test: FlyingMob, FlyingAnimal, WaterAnimal, Bat, Blaze, Vex, Allay, no gravity)
  - voice:    entity_sounds in the vanilla resource pack's sounds.json (hurt, death, ambient)

The behavior pack's entities live in __brarchive/entities.brarchive (8-byte magic, u32 count,
u32 version, count x 256-byte entries [u8 name length][247-byte name][u32 offset][u32 size], then the
data). Later vanilla packs (vanilla_1.xx) override earlier ones, in version order.
"""
import json
import os
import re
import struct
import sys

GAME = sys.argv[1] if len(sys.argv) > 1 else r"C:\XboxGames\Minecraft for Windows\Content"
HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "..", "behavior_pack", "scripts", "data", "mobs.js")


def brarchive(path):
    with open(path, "rb") as f:
        data = f.read()
    count = struct.unpack_from("<I", data, 8)[0]
    table = 16
    base = table + count * 256
    out = {}
    for i in range(count):
        e = table + i * 256
        n = data[e]
        name = data[e + 1:e + 1 + n].decode("utf-8", "replace")
        off, size = struct.unpack_from("<II", data, e + 248)
        out[name] = data[base + off:base + off + size]
    return out


def loose_json(raw):
    text = raw.decode("utf-8", "replace")
    text = re.sub(r"//[^\n]*", "", text)
    try:
        return json.loads(text)
    except Exception:
        return None


def version_key(name):
    m = re.match(r"vanilla_(\d+)\.(\d+)(?:\.(\d+))?$", name)
    if name == "vanilla":
        return (0, 0, 0)
    if not m:
        return None
    return tuple(int(x or 0) for x in m.groups())


def walk_components(obj, found):
    if isinstance(obj, dict):
        for k, v in obj.items():
            found.setdefault(k, []).append(v)
            walk_components(v, found)
    elif isinstance(obj, list):
        for v in obj:
            walk_components(v, found)


bp_root = os.path.join(GAME, "data", "behavior_packs")
packs = sorted([p for p in os.listdir(bp_root) if version_key(p) is not None], key=version_key)
mobs = {}
for pack in packs:
    arc = os.path.join(bp_root, pack, "__brarchive", "entities.brarchive")
    files = {}
    if os.path.exists(arc):
        files = brarchive(arc)
    else:
        folder = os.path.join(bp_root, pack, "entities")
        if os.path.isdir(folder):
            for fn in os.listdir(folder):
                with open(os.path.join(folder, fn), "rb") as f:
                    files[fn] = f.read()
    for name, raw in files.items():
        doc = loose_json(raw)
        if not doc or "minecraft:entity" not in doc:
            continue
        ent = doc["minecraft:entity"]
        ident = ent.get("description", {}).get("identifier")
        if not ident:
            continue
        comps = ent.get("components", {})
        found = {}
        walk_components(ent.get("components", {}), found)
        # component groups can resize (babies) - the base components are the adult
        box = comps.get("minecraft:collision_box")
        if isinstance(box, list):
            box = box[0] if box else None
        groups = ent.get("component_groups", {})
        if not box:
            for g in groups.values():
                b = g.get("minecraft:collision_box")
                if isinstance(b, dict):
                    box = b
                    break
        fam = comps.get("minecraft:type_family", {}).get("family")
        if not fam:
            for g in groups.values():
                f = g.get("minecraft:type_family", {}).get("family")
                if f:
                    fam = f
                    break
        nav = [k for k in list(comps.keys()) + [k for g in groups.values() for k in g.keys()] if k.startswith("minecraft:navigation.")]
        flies = ("minecraft:can_fly" in comps or any(n in ("minecraft:navigation.fly", "minecraft:navigation.hover", "minecraft:navigation.swim", "minecraft:navigation.float") for n in nav)
                 or comps.get("minecraft:physics", {}).get("has_gravity") is False)
        health = comps.get("minecraft:health", {})
        if not health:
            for g in groups.values():
                if "minecraft:health" in g:
                    health = g["minecraft:health"]
                    break
        hp = health.get("max", health.get("value")) if isinstance(health, dict) else None
        if isinstance(hp, dict):
            hp = hp.get("range_max", hp.get("range_min"))
        mobs[ident] = {
            "w": round(float(box.get("width", 0.6)), 3) if box else None,
            "h": round(float(box.get("height", 1.8)), 3) if box else None,
            "family": fam or [],
            "flies": bool(flies),
            "hp": hp,
        }

# voices from the vanilla resource pack's sounds.json (later packs override)
rp_root = os.path.join(GAME, "data", "resource_packs")
voices = {}
for pack in sorted([p for p in os.listdir(rp_root) if version_key(p) is not None], key=version_key):
    path = os.path.join(rp_root, pack, "sounds.json")
    if not os.path.exists(path):
        continue
    with open(path, "rb") as f:
        doc = loose_json(f.read())
    if not doc:
        continue
    ents = doc.get("entity_sounds", {}).get("entities", {})
    for name, info in ents.items():
        ev = info.get("events", {})
        v = voices.setdefault("minecraft:" + name, {})
        for key in ("hurt", "death", "ambient"):
            s = ev.get(key)
            if isinstance(s, dict):
                s = s.get("sound")
            if isinstance(s, str) and s:
                v[key] = s
        if "pitch" in info and isinstance(info["pitch"], (int, float)):
            v["pitch"] = info["pitch"]
        elif "pitch" in info and isinstance(info["pitch"], list) and info["pitch"]:
            v["pitch"] = sum(info["pitch"]) / len(info["pitch"])

lines = []
lines.append("// GENERATED by devtools/gen-mob-table.py from the installed game's vanilla packs - do not edit.")
lines.append("// typeId -> [width, height, families, flies, maxHealth]; VOICES: typeId -> [hurt, death, ambient, pitch]")
lines.append("export const MOBS = {")
for ident in sorted(mobs):
    m = mobs[ident]
    if m["w"] is None:
        continue
    lines.append("  %s: [%s, %s, %s, %s, %s]," % (json.dumps(ident), m["w"], m["h"], json.dumps(m["family"]), "true" if m["flies"] else "false",
                                               json.dumps(m["hp"]) if isinstance(m["hp"], (int, float)) else "null"))
lines.append("};")
lines.append("export const VOICES = {")
for ident in sorted(voices):
    v = voices[ident]
    if not any(k in v for k in ("hurt", "death", "ambient")):
        continue
    lines.append("  %s: [%s, %s, %s, %s]," % (json.dumps(ident), json.dumps(v.get("hurt")), json.dumps(v.get("death")), json.dumps(v.get("ambient")),
                                            json.dumps(v.get("pitch", 1.0))))
lines.append("};")
os.makedirs(os.path.dirname(OUT), exist_ok=True)
with open(OUT, "w", encoding="utf-8", newline="\n") as f:
    f.write("\n".join(lines) + "\n")
print("mobs: %d sized, voices: %d -> %s" % (sum(1 for m in mobs.values() if m["w"] is not None), len(voices), OUT))
