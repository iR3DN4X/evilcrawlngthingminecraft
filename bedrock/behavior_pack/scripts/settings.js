// Settings.java: every setting of the original (sh_settings.lua's EvilCrawler.SETTINGS, the
// evil_crawler_* convars), the Evil API's presence settings, the debug convars and the Minecraft
// additions. Same names, defaults, ranges and help text as the Java mod (61 settings), plus one Bedrock
// setting at the end (max_crawlers).
//
// Java saves them to config/evilcrawler.json on the server. A Bedrock add-on has no config folder, so
// they are saved WITH THE WORLD (a world dynamic property), like ArachnoMod's Bedrock settings. Every
// client sees the same values because everything that reads them runs on the server here.

import { world } from "@minecraft/server";
import { clamp } from "./lib/m.js";

export class Def {
  constructor(name, def, min, max, decimals, color, label, help) {
    this.name = name;
    this.def = def;
    this.min = min;
    this.max = max;
    this.decimals = decimals;
    this.color = color;
    this.label = label;
    this.help = help;
  }

  isToggle() {
    return !this.color && this.min === 0 && this.max === 1 && this.decimals === 0;
  }
}

export const DEFS = [];
const BY_NAME = new Map();
const VALUES = new Map();

function add(name, def, min, max, decimals, label, help) {
  const d = new Def(name, def, min, max, decimals, false, label, help);
  DEFS.push(d);
  BY_NAME.set(name, d);
  VALUES.set(name, def);
}

function toggle(name, def, label, help) {
  add(name, def, 0, 1, 0, label, help);
}

toggle("attack_players", 1, "Goes for players", "Crawlers go for players too. At 0 they leave players alone entirely");
toggle("attack_npcs", 1, "Goes for mobs", "Crawlers hunt and eat mobs too. At 0 they only go for ones that hurt them");
toggle("npcs_fight", 1, "Mobs fight back", "Hostile mobs and golems treat crawlers as enemies and attack them");
toggle("open_doors", 1, "Opens doors", "Crawlers force doors open, locked or not");
toggle("squeeze", 1, "Squeezes through gaps", "Crawlers shrink down to follow through vents, crawlspaces and low holes");
toggle("tear", 1, "Tears through things", "Crawlers chasing someone rip through glass, panes, leaves, wool and wooden blocks in their way (when mobGriefing is on)");
toggle("throw", 1, "Throws props", "Raging crawlers, and ones being run off, fling loose things (items, boats, minecarts, armour stands, TNT) at whoever's after them");
toggle("eat_corpses", 1, "Eats corpses", "Hungry crawlers drag off and eat bodies they find, and come back for ones they dropped");
toggle("drag_prey", 1, "Drags its prey off", "A crawler carries what it catches somewhere quiet (for up to 15 seconds) before it eats it, as in the original, and carries it off again if a player in survival comes close while it eats. At 0 it eats right where it caught it, whoever is watching");
toggle("victim_voices", 1, "Victims cry out", "Grabbed mobs and players cry out while it has them");
add("struggle_time", 3.5, 0.5, 15, 1, "Struggle time", "Seconds a grabbed player has to fight free before going under");
add("sedate_time", 10, 0.1, 60, 1, "Sedate time", "Seconds a held mob takes to go under");
add("digest_time", 10, 0, 120, 0, "Digest time", "Seconds a crawler leaves players alone after a meal, unless they've hurt it");
add("reroute_time", 0.6, 0.1, 5, 1, "Reroute time", "Seconds a crawler stays over someone it can't reach before going round another way");
add("sated_time", 90, 0, 600, 0, "Sated time", "Seconds a meal keeps a crawler from going after mobs. Anger shortens it");
add("hide_time", 40, 0, 180, 0, "Hide time", "Seconds, give or take a third, a crawler has to stay unseen after it's hurt before coming back");
toggle("flee", 1, "Runs when hurt", "Crawlers run off to hide when they're hurt. At 0 they stand their ground");
add("flee_hits", 1, 1, 50, 0, "Flee hits", "Hits inside 30 seconds before a crawler runs off to hide");
add("nerve", 0, 0, 10, 1, "Nerve", "Extra hits it takes to scare a crawler off for each time it's already run");
add("rage_hits", 6, 1, 50, 0, "Rage hits", "Hits inside 30 seconds that send a crawler into a rage");
add("rage_time", 10, 0, 60, 0, "Rage time", "Seconds a rage lasts. At 0 it never rages");
add("npc_hits", 0.1, 0, 1, 2, "Mob hit weight", "How much a mob's hit counts toward fleeing, rage and knockouts, next to a player's");
add("knockout_hits", 6, 0, 50, 0, "Knockout hits", "Hits while it's raging that knock it out cold. At 0 it never goes down");
toggle("knockout_anytime", 0, "Knock out anytime", "Knockout hits count when it isn't raging too, inside 30 seconds");
add("knockout_time", 25, 1, 120, 0, "Knockout time", "Seconds, give or take a fifth, it stays down");
add("tired_time", 20, 0, 120, 0, "Tired time", "Seconds of chasing it takes to get its full speed back after a knockout. At 0 it wakes up fresh");
toggle("killable", 1, "Killable", "Enough hits from players while it's knocked out kills it");
add("kill_hits", 6, 1, 50, 0, "Finishing hits", "Hits from players it takes to kill a knocked out crawler");
add("escape_tighten", 0.5, 0, 3, 2, "Coil tightening", "How much harder the coil is to fight out of for each time that player got away lately");
add("size", 1, 0.25, 10, 2, "Spawn size", "Size of crawlers spawned from now on. Small ones go down in fewer hits, big ones take more. /crawlersize also resizes the living ones");
add("grow", 0, 0, 3, 2, "Growth", "How much bigger a crawler gets for each body it eats, legs swelling with what it's swallowed. It keeps it until it dies. At 0 it never grows");
add("grow_max", 5, 1, 10, 1, "Biggest size", "Most a crawler can grow, times its starting size");
toggle("eggs", 0, "Lays eggs", "Off unless turned on: a server would otherwise get a second crawler sixty seconds after everyone eats. A crawler that has finished eating a body plants one egg somewhere secluded: closed in, out of sight of the open map and of anyone nearby. It then has to eat another body before it can lay again. At 0 they never lay");
add("egg_chance", 100, 0, 100, 0, "Egg chance (%)", "Chance a crawler gets the urge to lay an egg when it finishes eating a body");
add("crawler_cap", 10, 0, 100, 0, "Population cap", "Most living crawlers there can be before eggs stop hatching. Eggs that are due wait, unhatched, until the count drops below this. At 0 there is no cap");
add("egg_time", 60, 1, 600, 0, "Egg gestation", "Seconds an egg takes to hatch into a crawler. Eggs have 10 health: they can be knocked loose, picked up (right click) and put down again, and break when hit or slammed. A broken egg spills bones and a dead hatchling");
toggle("abdomen", 0, "Stomach", "Gives crawlers a stomach where the legs meet, with a mouth underneath that it feeds through");
toggle("integrate", 0, "Integration mode", "Crawlers take bodies in whole instead of tearing them apart, and keep them. Everyone it's eaten makes it a bit bigger, sharper and quicker to take the next one");
{
  const d = new Def("flesh_color", 5908524, 0, 16777215, 0, true, "Flesh colour", "Colour of its flesh (hex RRGGBB). Dyes paint single crawlers over this");
  DEFS.push(d);
  BY_NAME.set(d.name, d);
  VALUES.set(d.name, 5908524);
}
add("burst", 1100, 100, 3000, 0, "Dart speed", "Top speed of a dart (Hammer units per second; 40 = one block)");
add("hunter", 0, 0, 5, 1, "Hunter", "How often a hungry crawler gets a hunch where a player is and goes to look. Higher is more often and closer. At 0 it only finds you on its own");
add("sight_range", 4000, 0, 10000, 0, "Sight range", "How far crawlers can see (Hammer units; 40 = one block)");
add("hearing", 1, 0, 5, 1, "Hearing", "How far crawlers hear explosions, arrows, running and other loud sounds. At 0 they're deaf");
toggle("show_scent", 0, "Show scent trails", "Marks scent trails on the ground for everyone: players amber, mobs green, fear magenta, a trail a crawler is following cyan, and the spot it's heading for ringed");

// Minecraft additions
add("health", 100, 1, 2048, 0, "Health", "Hit points of every crawler (Minecraft scale). Changing it refills the living ones");
add("damage", 8, 0, 100, 1, "Bite damage (hearts)", "Hearts each bite takes off a player before armour: when it wins the struggle, every bite while it eats you, and the burning grab of a rage. Armour, enchantments and difficulty reduce it as usual");
add("xp", 50, 0, 10000, 0, "XP on death", "Experience points a crawler drops when it is killed. It drops nothing else");
add("black_chance", 25, 0, 100, 0, "Black variant (%)", "Chance a new crawler is the black variant, the same thing in black. Rolled for natural spawns, eggs and spawn items alike");
toggle("natural_spawns", 1, "Spawns naturally", "Crawlers spawn on their own in the dark like any hostile mob, in every dimension: the Overworld, the Nether, the End and modded ones");
add("spawn_chance", 100, 0, 100, 0, "Spawn chance (%)", "How often a natural spawn that picked a crawler goes ahead. Lower it to make them rarer");
add("spawn_cap", 3, 0, 50, 0, "Natural spawn cap", "Most wild crawlers there can be in one dimension before natural spawning stops (tamed ones don't count). Eggs keep to the population cap instead. At 0 there is no cap");
toggle("wild_eggs", 1, "Wild eggs", "Eggs turn up on their own in dark, hidden corners near players, and hatch unless someone finds them first");
add("wild_egg_minutes", 15, 1, 240, 0, "Wild egg time", "Average minutes between wild eggs turning up near each player");
add("ride_speed", 12, 1, 40, 1, "Ride speed", "Blocks per second a tamed crawler goes while you ride it (a sprinting player runs about 5.6). Tame one with the Crawler Tamer, then right-click it with an empty hand");

// iR3DN4X's Evil API - presence (ported from the Garry's Mod Evil API's sh_presence.lua)
add("presence_fear", 1, 0, 5, 2, "Mob fear", "How easily mobs get scared of anything evil, and how long it stays with them. At 0 nothing scares them");
toggle("presence_flee", 1, "Scared mobs run", "Scared mobs run from anything evil that gets close. At 0 they stay put but still remember being scared");

// Bedrock only: crawlers are heavy for Bedrock (every leg is an entity the script draws each tick)
add("max_crawlers", 10, 0, 100, 0, "Crawler limit", "Bedrock only: most crawlers there can be at once in the whole world, however they come (spawn items, /crawler spawn, eggs, natural spawns, /summon). Many crawlers at once are heavy for the game, so this keeps it smooth; raise it on a strong device. Eggs that are due wait. At 0 there is no limit");

// Debug convars
toggle("debug", 0, "Debug", "Master debug: reports every egg-laying check with its numbers and thresholds, and shows the crawler's state and goal");
toggle("debug_probes", 0, "Debug probes", "Draw the surface probes as particles");
toggle("debug_scent", 0, "Debug scent", "Draw scent trails and the crawler's goal line");
toggle("highlight", 0, "Highlight", "Debug: every crawler and egg shows a yellow name tag through walls, for everyone, so you can find them. /crawler highlight turns it on and lists exactly where they all are; /crawler highlight off turns it off");
toggle("puppet", 0, "Puppet", "Debug: every crawler walks to wherever the player who spawned it is aiming and attacks mobs near there, instead of hunting on its own");

export function def(name) {
  return BY_NAME.get(name);
}

export function get(name) {
  const v = VALUES.get(name);
  return v === undefined ? 0 : v;
}

export function on(name) {
  return get(name) > 0;
}

/** Settings:Color(name) as 0xRRGGBB. */
export function color(name) {
  return Math.floor(get(name)) & 0xffffff;
}

/** Sets (clamped; switches snap to 0/1, colours to whole numbers) and returns the stored value. */
export function set(name, value) {
  const d = BY_NAME.get(name);
  if (!d) return 0;
  let v = clamp(value, d.min, d.max);
  if (d.color) v = Math.floor(v);
  if (d.isToggle()) v = v >= 0.5 ? 1 : 0;
  VALUES.set(name, v);
  for (const l of LISTENERS) {
    try { l(name, v); } catch (e) {}
  }
  return v;
}

export function resetAll() {
  for (const d of DEFS) VALUES.set(d.name, d.def);
  for (const l of LISTENERS) {
    try { l("*", 0); } catch (e) {}
  }
}

const LISTENERS = [];

export function onChange(fn) {
  LISTENERS.push(fn);
}

// ---- persistence: with the world ----
const KEY = "evilcrawler:settings";

export function load() {
  let raw;
  try { raw = world.getDynamicProperty(KEY); } catch (e) { return; }
  if (typeof raw !== "string") {
    save();
    return;
  }
  try {
    const o = JSON.parse(raw);
    for (const d of DEFS) {
      if (typeof o[d.name] === "number") VALUES.set(d.name, clampStored(d, o[d.name]));
    }
  } catch (e) {
    console.warn(`[evilcrawler] could not read the saved settings: ${e}`);
  }
}

function clampStored(d, v) {
  let x = clamp(v, d.min, d.max);
  if (d.color) x = Math.floor(x);
  if (d.isToggle()) x = x >= 0.5 ? 1 : 0;
  return x;
}

export function save() {
  const o = {};
  for (const d of DEFS) o[d.name] = get(d.name);
  try { world.setDynamicProperty(KEY, JSON.stringify(o)); } catch (e) { /* read-only context: the caller defers */ }
}

/** Text for a value, the way the menu would show it. */
export function show(d, v) {
  if (d.color) return "#" + (Math.floor(v) & 0xffffff).toString(16).toUpperCase().padStart(6, "0");
  if (d.isToggle()) return v > 0 ? "1 (on)" : "0 (off)";
  if (d.decimals <= 0) return String(Math.floor(v + 0.5));
  return v.toFixed(d.decimals);
}
