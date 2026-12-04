"""Generates the behavior pack's entity, item, spawn rule and loot files that are not hand-tuned.

Run:  py -3 -I devtools/gen-bp.py        (don't hand-edit what it writes)

THE CRAWLER (evilcrawler:evil_crawler) is invisible: the legs are other entities. It is the hit box
(Java's bounding box, radius BodyHeight * 0.9, centred on the body point), the seat, the name tag and
the thing other mobs fight. Its size comes in fixed steps (component groups evilcrawler:hit_0..N,
crawler.js HIT_SIZES), because a Bedrock script can't resize a hit box. Its health pool here is
never used: the script cancels the engine's damage and keeps the Java health itself.
"""
import json
import os

HERE = os.path.dirname(os.path.abspath(__file__))
BP = os.path.join(HERE, "..", "behavior_pack")
DYES = ["minecraft:%s_dye" % c for c in ("white", "orange", "magenta", "light_blue", "yellow", "lime", "pink", "gray", "light_gray",
                                          "cyan", "purple", "blue", "brown", "green", "red", "black")]
HIT_SIZES = [0.6, 0.8, 1.0, 1.3, 1.6, 2.0, 2.5, 3.1, 3.9, 4.9, 6.1, 7.6, 9.5, 12, 15, 19, 24, 30]


def dump(path, obj):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        json.dump(obj, f, indent=2)
        f.write("\n")


def crawler():
    groups = {}
    events = {}
    names = ["evilcrawler:hit_%d" % i for i in range(len(HIT_SIZES))]
    for i, s in enumerate(HIT_SIZES):
        groups[names[i]] = {"minecraft:custom_hit_test": {"hitboxes": [{"width": s, "height": s, "pivot": [0, 0, 0]}]}}
        events[names[i]] = {"remove": {"component_groups": [n for n in names if n != names[i]]}, "add": {"component_groups": [names[i]]}}
    groups["evilcrawler:saddle"] = {"minecraft:rideable": {
        "seat_count": 1, "family_types": ["player"], "interact_text": "action.interact.ride.horse",
        "crouching_skip_interact": True, "pull_in_entities": False, "seats": {"position": [0.0, 0.0, 0.0]},
    }}
    groups["evilcrawler:natural"] = {"minecraft:despawn": {"despawn_from_distance": {"min_distance": 32, "max_distance": 128},
                                                            "despawn_from_inactivity": True, "despawn_from_chance": True,
                                                            "min_range_inactivity_timer": 30, "min_range_random_chance": 800}}
    groups["evilcrawler:kept"] = {"minecraft:persistent": {}}
    # "mobs fight back": iron and snow golems go for monsters, zombies and skeletons for golems
    groups["evilcrawler:foe"] = {"minecraft:type_family": {"family": ["evilcrawler", "evil", "monster", "irongolem", "mob"]}}
    groups["evilcrawler:calm"] = {"minecraft:type_family": {"family": ["evilcrawler", "evil", "mob"]}}
    groups["evilcrawler:highlight"] = {"minecraft:nameable": {"always_show": True, "allow_name_tag_renaming": True}}
    events["evilcrawler:saddle"] = {"add": {"component_groups": ["evilcrawler:saddle"]}}
    events["evilcrawler:unsaddle"] = {"remove": {"component_groups": ["evilcrawler:saddle"]}}
    events["evilcrawler:natural"] = {"remove": {"component_groups": ["evilcrawler:kept"]}, "add": {"component_groups": ["evilcrawler:natural"]}}
    events["evilcrawler:kept"] = {"remove": {"component_groups": ["evilcrawler:natural"]}, "add": {"component_groups": ["evilcrawler:kept"]}}
    events["evilcrawler:foe"] = {"remove": {"component_groups": ["evilcrawler:calm"]}, "add": {"component_groups": ["evilcrawler:foe"]}}
    events["evilcrawler:calm"] = {"remove": {"component_groups": ["evilcrawler:foe"]}, "add": {"component_groups": ["evilcrawler:calm"]}}
    events["evilcrawler:highlight"] = {"add": {"component_groups": ["evilcrawler:highlight"]}}
    events["evilcrawler:unhighlight"] = {"remove": {"component_groups": ["evilcrawler:highlight"]}}
    events["evilcrawler:noop"] = {}
    events["minecraft:entity_spawned"] = {"add": {"component_groups": ["evilcrawler:hit_5", "evilcrawler:foe", "evilcrawler:natural"]}}
    dump(os.path.join(BP, "entities", "evil_crawler.json"), {
        "format_version": "1.21.90",
        "minecraft:entity": {
            "description": {
                "identifier": "evilcrawler:evil_crawler", "is_spawnable": False, "is_summonable": True,
                "properties": {"evilcrawler:xp": {"type": "int", "range": [0, 10000], "default": 50, "client_sync": False}},
            },
            "component_groups": groups,
            "components": {
                "minecraft:collision_box": {"width": 0.01, "height": 0.01},
                "minecraft:physics": {"has_gravity": False, "has_collision": False},
                "minecraft:pushable": {"is_pushable": False, "is_pushable_by_piston": False},
                "minecraft:knockback_resistance": {"value": 1.0},
                "minecraft:health": {"value": 2048, "max": 2048},
                "minecraft:breathable": {"breathes_air": True, "breathes_water": True, "breathes_lava": True, "breathes_solids": True},
                "minecraft:nameable": {"allow_name_tag_renaming": True},
                "minecraft:loot": {"table": "loot_tables/entities/evilcrawler_empty.json"},
                "minecraft:experience_reward": {"on_death": "query.last_hit_by_player ? query.property('evilcrawler:xp') : 0"},
                "minecraft:movement": {"value": 0.0},
                "minecraft:conditional_bandwidth_optimization": {"default_values": {"max_optimized_distance": 0.0, "max_dropped_ticks": 0, "use_motion_prediction_hints": False}},
                # the right-clicks main.js handles (dye, Crawler Tamer): listed so touch screens show a button
                "minecraft:interact": {"interactions": [
                    {"on_interact": {"filters": {"test": "has_equipment", "subject": "other", "domain": "hand", "value": "evilcrawler:crawler_tamer"},
                                     "event": "evilcrawler:noop", "target": "self"}, "interact_text": "action.interact.tame"},
                    {"on_interact": {"filters": {"any_of": [{"test": "has_equipment", "subject": "other", "domain": "hand", "value": d} for d in DYES]},
                                     "event": "evilcrawler:noop", "target": "self"}, "interact_text": "action.interact.dye"},
                ]},
            },
            "events": events,
        }
    })


def egg():
    props = {}
    for k in ("nx", "ny", "nz", "lx", "ly", "lz"):
        props["evilcrawler:" + k] = {"type": "float", "range": [-1.0, 1.0], "default": 1.0 if k in ("ny", "lx") else 0.0, "client_sync": True}
    props["evilcrawler:roll"] = {"type": "float", "range": [0.0, 360.0], "default": 0.0, "client_sync": True}
    props["evilcrawler:hatch"] = {"type": "float", "range": [0.0, 600.0], "default": 60.0, "client_sync": True}
    dump(os.path.join(BP, "entities", "evil_crawler_egg.json"), {
        "format_version": "1.21.90",
        "minecraft:entity": {
            "description": {"identifier": "evilcrawler:evil_crawler_egg", "is_spawnable": False, "is_summonable": True, "properties": props},
            "components": {
                "minecraft:physics": {"has_gravity": False, "has_collision": False},
                "minecraft:collision_box": {"width": 0.8, "height": 0.8},
                "minecraft:pushable": {"is_pushable": False, "is_pushable_by_piston": False},
                "minecraft:knockback_resistance": {"value": 1.0},
                "minecraft:health": {"value": 1000, "max": 1000},
                "minecraft:nameable": {"always_show": False},
                "minecraft:type_family": {"family": ["evilcrawler_egg", "inanimate"]},
                "minecraft:persistent": {},
                "minecraft:interact": {"interactions": [{"on_interact": {"event": "evilcrawler:noop", "target": "self"}, "interact_text": "action.interact.pickup"}]},
            },
            "component_groups": {"evilcrawler:highlight": {"minecraft:nameable": {"always_show": True}}},
            "events": {
                "evilcrawler:highlight": {"add": {"component_groups": ["evilcrawler:highlight"]}},
                "evilcrawler:unhighlight": {"remove": {"component_groups": ["evilcrawler:highlight"]}},
                "evilcrawler:noop": {},
            },
        }
    })


def grip():
    dump(os.path.join(BP, "entities", "grip.json"), {
        "format_version": "1.21.90",
        "minecraft:entity": {
            "description": {"identifier": "evilcrawler:grip", "is_spawnable": False, "is_summonable": True},
            "components": {
                "minecraft:physics": {"has_gravity": False, "has_collision": False},
                "minecraft:collision_box": {"width": 0.01, "height": 0.01},
                "minecraft:pushable": {"is_pushable": False, "is_pushable_by_piston": False},
                "minecraft:knockback_resistance": {"value": 1.0},
                "minecraft:fire_immune": True,
                "minecraft:damage_sensor": {"triggers": [{"cause": "all", "deals_damage": "no"}]},
                "minecraft:health": {"value": 1000, "max": 1000},
                "minecraft:type_family": {"family": ["evilcrawler_grip", "inanimate"]},
                "minecraft:rideable": {"seat_count": 1, "family_types": ["player"], "pull_in_entities": False, "crouching_skip_interact": True,
                                       "seats": {"position": [0.0, 0.0, 0.0]}},
            },
        }
    })


def items():
    def item(ident, icon, name_key, stack, category, group=None, glint=False):
        comps = {
            "minecraft:icon": icon,
            "minecraft:display_name": {"value": name_key},
            "minecraft:max_stack_size": stack,
        }
        if glint:
            comps["minecraft:glint"] = True
        menu = {"category": category}
        if group:
            menu["group"] = group
        dump(os.path.join(BP, "items", ident.split(":")[1] + ".json"), {
            "format_version": "1.21.60",
            "minecraft:item": {"description": {"identifier": ident, "menu_category": menu}, "components": comps},
        })
    item("evilcrawler:evil_crawler", "evilcrawler_evil_crawler", "item.evilcrawler:evil_crawler.name", 64, "nature", "minecraft:itemGroup.name.mobEgg")
    item("evilcrawler:evil_crawler_loose", "evilcrawler_evil_crawler_loose", "item.evilcrawler:evil_crawler_loose.name", 64, "nature", "minecraft:itemGroup.name.mobEgg")
    item("evilcrawler:evil_crawler_egg", "evilcrawler_evil_crawler_egg", "item.evilcrawler:evil_crawler_egg.name", 64, "nature", "minecraft:itemGroup.name.mobEgg")
    item("evilcrawler:crawler_tamer", "evilcrawler_crawler_tamer", "item.evilcrawler:crawler_tamer.name", 64, "equipment")


def spawn_rules():
    # Java: the biome modifier adds it to EVERY biome (neoforge:any) with weight 8, on the ground in the
    # dark like any hostile mob; checkSpawnRules adds the settings (natural_spawns, spawn_chance,
    # spawn_cap), which main.js applies as it appears.
    cond = {
        "minecraft:spawns_on_surface": {},
        "minecraft:spawns_underground": {},
        "minecraft:brightness_filter": {"min": 0, "max": 7, "adjust_for_weather": True},
        "minecraft:difficulty_filter": {"min": "easy", "max": "hard"},
        "minecraft:weight": {"default": 8},
        "minecraft:herd": {"min_size": 1, "max_size": 1},
    }
    dump(os.path.join(BP, "spawn_rules", "evil_crawler.json"), {
        "format_version": "1.8.0",
        "minecraft:spawn_rules": {
            "description": {"identifier": "evilcrawler:evil_crawler", "population_control": "monster"},
            "conditions": [cond],
        }
    })
    dump(os.path.join(BP, "loot_tables", "entities", "evilcrawler_empty.json"), {"pools": []})


if __name__ == "__main__":
    crawler()
    egg()
    grip()
    items()
    spawn_rules()
    print("behavior pack files written")
