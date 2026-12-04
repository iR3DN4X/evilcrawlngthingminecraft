// What a trace needs to know about one block, on the Bedrock Script API.
//
// Java's Trace.line asks Minecraft for each block's COLLISION shape (MASK_SOLID) or VISUAL shape
// (MASK_OPAQUE: glass, panes, iron bars and barriers let sight through), its fluid, and whether it is
// a door. The stable Script API has none of that (no collision shapes; Block.isSolid is pre-release),
// so this classifies by typeId and block states, the way ArachnoMod's Bedrock port does, and gives
// the common partial blocks (slabs, stairs, carpets, snow, beds, fences...) an approximate shape.
//
// Cached (BlockWorld below): the crawler's probes, its legs' traces and the egg checks read the same few
// hundred blocks over and over, and empty air is found a region at a time.

import { world, BlockVolume } from "@minecraft/server";

const FULL = [[0, 0, 0, 1, 1, 1]];
const NONE = [];

const NO_COLLISION = new Set([
  "air", "cave_air", "void_air", "light_block", "structure_void", "barrier_placeholder",
  "short_grass", "tall_grass", "grass", "tallgrass", "fern", "large_fern", "deadbush", "dead_bush",
  "seagrass", "tall_seagrass", "kelp", "kelp_plant", "vine", "glow_lichen", "sculk_vein",
  "torch", "soul_torch", "redstone_torch", "unlit_redstone_torch", "redstone_wire", "copper_torch",
  "rail", "golden_rail", "detector_rail", "activator_rail", "lever", "tripwire", "trip_wire",
  "tripwire_hook", "reeds", "sugar_cane", "wheat", "carrots", "potatoes", "beetroot",
  "melon_stem", "pumpkin_stem", "sweet_berry_bush", "web", "cobweb", "fire", "soul_fire",
  "powder_snow", "nether_sprouts", "hanging_roots", "spore_blossom",
  "red_flower", "yellow_flower", "double_plant", "sapling", "dandelion", "poppy", "blue_orchid",
  "allium", "azure_bluet", "oxeye_daisy", "cornflower", "lily_of_the_valley", "wither_rose",
  "torchflower", "sunflower", "lilac", "rose_bush", "peony", "pitcher_plant", "closed_eyeblossom",
  "open_eyeblossom", "wildflowers", "leaf_litter", "bush", "firefly_bush", "short_dry_grass",
  "tall_dry_grass", "frog_spawn", "bubble_column", "brown_mushroom", "red_mushroom",
  "crimson_roots", "warped_roots", "crimson_fungus", "warped_fungus", "ladder", "chain",
  "candle", "sea_pickle", "turtle_egg", "sniffer_egg", "cocoa", "small_dripleaf_block",
  "pointed_dripstone", "flower_pot", "lantern", "soul_lantern", "end_rod", "lightning_rod",
  "amethyst_cluster", "large_amethyst_bud", "medium_amethyst_bud", "small_amethyst_bud",
  "conduit", "bell", "moss_carpet_placeholder", "glow_berries", "cave_vines", "cave_vines_body_with_berries",
  "cave_vines_head_with_berries", "twisting_vines", "weeping_vines", "pitcher_crop", "torchflower_crop",
  "structure_block_placeholder", "end_gateway", "end_portal", "portal", "nether_portal",
]);
const NO_COLLISION_SUFFIX = /(_sapling|_button|_pressure_plate|_sign|_hanging_sign|_banner|_torch|_rail|_tulip|_coral|_coral_fan|_coral_wall_fan|_roots|_fungus|_vines|_vines_plant|_flower|_propagule|_petals|_candle|_lantern|_chain|_bars_placeholder)$/;
const GLASS = /glass/;                                 // glass, stained/tinted glass and their panes
const PANE = /(pane|iron_bars|_bars)$/;
const DOOR = /door$/;                                  // doors and trapdoors
const TRAPDOOR = /trapdoor$/;
const GATE = /fence_gate$/;
const FENCE = /(^fence$|_fence$)/;
const WALL = /(_wall$|^cobblestone_wall$)/;
const SLAB = /slab$/;
const DOUBLE_SLAB = /double_slab$|^double_/;
const STAIRS = /stairs$/;
const CARPET = /carpet$/;
const BED = /(^bed$|_bed$)/;
const LEAVES = /leaves/;
const WATER = /water/;
const LAVA = /lava/;
const SKULL = /(skull|_head$)/;

// evilcrawler:tearable (data/evilcrawler/tags/block/tearable.json) and the metal ones
const TEARABLE = /(glass|pane|iron_bars|leaves|wool|planks|_slab$|_stairs$|fence|_log$|_wood$|^bed$|_bed$|bookshelf|crafting_table|barrel|chest$|hay_block|melon_block|pumpkin|carved_pumpkin|lit_pumpkin|_door$|trapdoor|ladder|scaffolding|carpet|banner|sign|bamboo|mushroom_block|sponge|ice$|^ice|cobweb|^web$|composter|target|beehive|bee_nest|loom|cartography_table|fletching_table|smithing_table|lectern|note_block|noteblock|jukebox|daylight_detector)/;
const NOT_TEARABLE = /(stripped_.*_log_placeholder|packed_ice|blue_ice|iron_door|iron_trapdoor)/;
const METAL = /(iron_bars|^chain$|_chain$|iron_trapdoor|iron_door|anvil)/;

/** Everything one block can tell the port. Unloaded blocks come back loaded = false (they stop rays). */
export class BlockInfo {
  constructor(loaded, id, opts = {}) {
    this.loaded = loaded;
    this.id = id;                         // without "minecraft:"
    this.air = !!opts.air;
    this.liquid = !!opts.liquid;          // a water/lava block itself
    this.waterlogged = !!opts.waterlogged;
    this.fluidHeight = opts.fluidHeight ?? 0;   // 0..1 of the cell filled with water or lava
    this.lava = !!opts.lava;              // the fluid in it is lava (burn.js)
    this.water = !!opts.water || this.waterlogged;
    this.open = !!opts.open;              // doors, trapdoors, gates
    this.shapes = loaded ? shapesOf(id, this, opts) : FULL;
    this.solid = this.shapes.length > 0;
    // MASK_OPAQUE: glass, panes, bars and barriers let sight through (their visual shape is empty)
    this.seeThrough = !loaded ? false : (GLASS.test(id) || PANE.test(id) || id === "barrier" || id === "light_block");
    this.noDraw = id === "barrier" || id === "light_block";
    this.door = loaded && (DOOR.test(id) || GATE.test(id));
    this.swinging = loaded && ((DOOR.test(id) && !TRAPDOOR.test(id)) || GATE.test(id));
    this.tearable = loaded && TEARABLE.test(id) && !NOT_TEARABLE.test(id);
    this.metal = loaded && METAL.test(id);
    this.leaves = loaded && LEAVES.test(id);
    this.hardness = opts.hardness ?? 1;
  }
}

function shapesOf(id, info, opts) {
  if (info.air || info.liquid) return NONE;
  if (NO_COLLISION.has(id) || NO_COLLISION_SUFFIX.test(id)) return NONE;
  if (id === "snow_layer") {
    const h = (opts.height ?? 0) / 8;       // Java: layers - 1 eighths; a single layer has none
    return h > 0 ? [[0, 0, 0, 1, h, 1]] : NONE;
  }
  if (DOUBLE_SLAB.test(id)) return FULL;
  if (SLAB.test(id)) return opts.top ? [[0, 0.5, 0, 1, 1, 1]] : [[0, 0, 0, 1, 0.5, 1]];
  if (STAIRS.test(id)) {
    const low = opts.upsideDown ? [0, 0.5, 0, 1, 1, 1] : [0, 0, 0, 1, 0.5, 1];
    const y0 = opts.upsideDown ? 0 : 0.5, y1 = opts.upsideDown ? 0.5 : 1;
    const d = opts.direction ?? 0;          // weirdo_direction: 0 east, 1 west, 2 south, 3 north
    const high = d === 0 ? [0.5, y0, 0, 1, y1, 1] : d === 1 ? [0, y0, 0, 0.5, y1, 1] : d === 2 ? [0, y0, 0.5, 1, y1, 1] : [0, y0, 0, 1, y1, 0.5];
    return [low, high];
  }
  if (CARPET.test(id) || id === "waterlily" || id === "lily_pad") return [[0, 0, 0, 1, 0.0625, 1]];
  if (TRAPDOOR.test(id)) {
    if (info.open) return NONE;
    return opts.upsideDown ? [[0, 0.8125, 0, 1, 1, 1]] : [[0, 0, 0, 1, 0.1875, 1]];
  }
  if (DOOR.test(id)) return info.open ? NONE : FULL;
  if (GATE.test(id)) return info.open ? NONE : [[0, 0, 0, 1, 1.5, 1]];
  if (FENCE.test(id) || WALL.test(id)) return [[0, 0, 0, 1, 1.5, 1]];
  if (BED.test(id)) return [[0, 0, 0, 1, 0.5625, 1]];
  if (/chest$/.test(id) && !/^ender_chest_placeholder$/.test(id)) return [[0.0625, 0, 0.0625, 0.9375, 0.875, 0.9375]];
  if (SKULL.test(id)) return [[0.25, 0, 0.25, 0.75, 0.5, 0.75]];
  if (id === "enchanting_table") return [[0, 0, 0, 1, 0.75, 1]];
  if (id === "end_portal_frame") return [[0, 0, 0, 1, 0.8125, 1]];
  if (/daylight_detector/.test(id)) return [[0, 0, 0, 1, 0.375, 1]];
  if (id === "stonecutter_block" || id === "stonecutter") return [[0, 0, 0, 1, 0.5625, 1]];
  if (/cake$/.test(id)) return [[0.0625, 0, 0.0625, 0.9375, 0.5, 0.9375]];
  if (/campfire$/.test(id)) return [[0, 0, 0, 1, 0.4375, 1]];
  if (id === "farmland" || id === "grass_path" || id === "dirt_path") return [[0, 0, 0, 1, 0.9375, 1]];
  if (id === "soul_sand" || id === "mud") return [[0, 0, 0, 1, 0.875, 1]];
  if (id === "honey_block") return [[0.0625, 0, 0.0625, 0.9375, 0.9375, 0.9375]];
  if (id === "big_dripleaf") return [[0, 0.6875, 0, 1, 0.9375, 1]];
  if (/^repeater|^comparator|powered_repeater|unpowered_repeater|powered_comparator|unpowered_comparator/.test(id)) return [[0, 0, 0, 1, 0.125, 1]];
  if (/^cactus$/.test(id)) return [[0.0625, 0, 0.0625, 0.9375, 1, 0.9375]];
  return FULL;
}

// ---- the shared BlockInfo table: every distinct block description once, numbered for the sections ----
const INFOS = [null];
const INFO_KEYS = new Map();
const MAX_INFOS = 65535;

function intern(key, make) {
  let i = INFO_KEYS.get(key);
  if (i !== undefined) return INFOS[i];
  const info = make();
  if (INFOS.length < MAX_INFOS) {
    info.idx = INFOS.length;
    INFOS.push(info);
    INFO_KEYS.set(key, info.idx);
  } else {
    info.idx = 0;   // (never happens: a world has a few thousand kinds of block at most) not cached
  }
  return info;
}

const UNLOADED = intern("|unloaded", () => new BlockInfo(false, ""));
const AIR = intern("air", () => new BlockInfo(true, "air", { air: true }));

/** A section's reads are trusted for one to two of these: blocks rarely change, and every block event
 *  that can change one (main.js: broken, placed, used, exploded) forgets it at once. */
const SECTION_TTL = 30;
const MAX_SECTIONS = 1500;
const NOT_AIR = { excludeTypes: ["minecraft:air"] };
const LIQUIDS = new Set(["water", "flowing_water", "lava", "flowing_lava"]);

/** 16 x 16 x 16 blocks: what was read there (BlockInfo numbers, 0 = not yet), and which of its 8 x 8 x 8
 *  and 4 x 4 x 4 regions are all air (0 = not asked yet, 1 = all air, 2 = not). Two generations of
 *  each: a read lives one to two SECTION_TTLs. */
class Section {
  constructor(tick) {
    this.cur = new Uint16Array(4096);
    this.prev = null;
    this.r8 = new Uint8Array(8);
    this.r4 = new Uint8Array(64);
    this.prev8 = null;
    this.prev4 = null;
    this.gen = tick;
    this.used = tick;
  }

  roll(tick) {
    const old = this.prev, o8 = this.prev8, o4 = this.prev4;
    this.prev = this.cur;
    this.prev8 = this.r8;
    this.prev4 = this.r4;
    this.cur = old ? old.fill(0) : new Uint16Array(4096);
    this.r8 = o8 ? o8.fill(0) : new Uint8Array(8);
    this.r4 = o4 ? o4.fill(0) : new Uint8Array(64);
    this.gen = tick;
  }
}

/** One BlockWorld per dimension: the block cache and the native reads.
 *
 *  Round 2 (Bedrock): every getBlock is a slow native call, and a size-10 crawler's legs trace through
 *  tens of thousands of blocks (609 reads a tick for one in round 1). Most of what a big crawler reaches
 *  through is air, so before reading single blocks the world is asked once whether the 8 x 8 x 8, then the
 *  4 x 4 x 4, region holds anything but air (Dimension.containsBlock): an empty region answers for all its
 *  blocks. Reads are kept in typed arrays by 16-block section (a trace's next block is nearly always in
 *  the section it was just in), and blocks with the same description share one BlockInfo. */
export class BlockWorld {
  constructor(dimension) {
    this.dimension = dimension;
    this.sections = new Map();
    this.lastKey = NaN;
    this.lastSec = null;
    this.reads = 0;
    this.regionReads = 0;
    let range = { min: -64, max: 320 };
    try { if (dimension.heightRange) range = dimension.heightRange; } catch (e) {}
    this.minY = range.min;
    this.maxY = range.max;
    this.tick = -1;
    this.volumes = typeof BlockVolume === "function" && typeof dimension.containsBlock === "function";
  }

  newTick(tick) {
    if (tick === this.tick) return;
    this.tick = tick;
    this.lastKey = NaN;
    this.lastSec = null;
    if (tick % 100 === 0 || this.sections.size > MAX_SECTIONS) this.sweep();
  }

  /** Sections nobody has looked at for two generations go. */
  sweep() {
    const t = this.tick;
    for (const [k, s] of this.sections) if (t - s.used > 2 * SECTION_TTL) this.sections.delete(k);
    if (this.sections.size > MAX_SECTIONS) this.clear();
  }

  /** How many blocks are cached (for the perf page). */
  get size() {
    let n = 0;
    for (const s of this.sections.values()) for (let i = 0; i < 4096; i++) if (s.cur[i] !== 0 || (s.prev !== null && s.prev[i] !== 0)) n++;
    return n;
  }

  section(x, y, z, make) {
    const k = skey(x >> 4, y >> 4, z >> 4);
    if (k === this.lastKey) return this.lastSec;
    let s = this.sections.get(k);
    if (s === undefined) {
      if (!make) return null;
      s = new Section(this.tick);
      this.sections.set(k, s);
    } else if (this.tick - s.gen >= SECTION_TTL) {
      s.roll(this.tick);
    }
    s.used = this.tick;
    this.lastKey = k;
    this.lastSec = s;
    return s;
  }

  forget(x, y, z) {
    const s = this.sections.get(skey(x >> 4, y >> 4, z >> 4));
    if (s === undefined) return;
    const i = ((y & 15) << 8) | ((z & 15) << 4) | (x & 15);
    const i8 = (((y & 15) >> 3) << 2) | (((z & 15) >> 3) << 1) | ((x & 15) >> 3);
    const i4 = (((y & 15) >> 2) << 4) | (((z & 15) >> 2) << 2) | ((x & 15) >> 2);
    s.cur[i] = 0;
    s.r8[i8] = 0;
    s.r4[i4] = 0;
    if (s.prev !== null) {
      s.prev[i] = 0;
      s.prev8[i8] = 0;
      s.prev4[i4] = 0;
    }
  }

  forgetAround(x, y, z, r) {
    for (let dx = -r; dx <= r; dx++) for (let dy = -r; dy <= r; dy++) for (let dz = -r; dz <= r; dz++) this.forget(x + dx, y + dy, z + dz);
  }

  clear() {
    this.sections = new Map();
    this.lastKey = NaN;
    this.lastSec = null;
  }

  cell(x, y, z) {
    if (y < this.minY) return UNLOADED;   // below the world: stops rays
    if (y >= this.maxY) return AIR;       // above the build limit
    const s = this.section(x, y, z, true);
    const i = ((y & 15) << 8) | ((z & 15) << 4) | (x & 15);
    let v = s.cur[i];
    if (v === 0 && s.prev !== null) v = s.prev[i];
    if (v !== 0) return INFOS[v];
    const info = this.read(x, y, z, s);
    s.cur[i] = info.idx;
    return info;
  }

  read(x, y, z, s) {
    if (this.volumes && this.empty(x, y, z, s)) return AIR;
    try {
      this.reads++;
      const b = this.dimension.getBlock({ x, y, z });
      if (b) return describe(b);
    } catch (e) { /* unloaded chunk or outside the world */ }
    return UNLOADED;
  }

  /** The 8- or 4-block region of a block holds nothing but air. */
  empty(x, y, z, s) {
    const i8 = (((y & 15) >> 3) << 2) | (((z & 15) >> 3) << 1) | ((x & 15) >> 3);
    let v = s.r8[i8];
    if (v === 0 && s.prev8 !== null) v = s.prev8[i8];
    if (v === 0) {
      v = this.allAir(x & ~7, y & ~7, z & ~7, 8) ? 1 : 2;
      s.r8[i8] = v;
    }
    if (v === 1) return true;
    const i4 = (((y & 15) >> 2) << 4) | (((z & 15) >> 2) << 2) | ((x & 15) >> 2);
    v = s.r4[i4];
    if (v === 0 && s.prev4 !== null) v = s.prev4[i4];
    if (v === 0) {
      v = this.allAir(x & ~3, y & ~3, z & ~3, 4) ? 1 : 2;
      s.r4[i4] = v;
    }
    return v === 1;
  }

  allAir(x0, y0, z0, n) {
    if (y0 < this.minY || y0 + n > this.maxY) return false;
    try {
      this.regionReads++;
      return !this.dimension.containsBlock(new BlockVolume({ x: x0, y: y0, z: z0 }, { x: x0 + n - 1, y: y0 + n - 1, z: z0 + n - 1 }), NOT_AIR, false);
    } catch (e) {
      return false;   // partly unloaded: read block by block
    }
  }

  /** The Block itself (doors are opened through it). */
  block(x, y, z) {
    try { return this.dimension.getBlock({ x, y, z }); } catch (e) { return undefined; }
  }

  isLoaded(x, y, z) {
    return this.cell(Math.floor(x), Math.max(this.minY, Math.min(this.maxY - 1, Math.floor(y))), Math.floor(z)).loaded;
  }
}

function skey(sx, sy, sz) {
  return (sx & 0xfffff) + (sz & 0xfffff) * 1048576 + ((sy + 512) & 0x3ff) * 1099511627776;
}

function state(b, name) {
  try { return b.permutation.getState(name); } catch (e) { return undefined; }
}

function isLiquidBlock(b) {
  try {
    const t = b.typeId || "";
    return LIQUIDS.has(t.startsWith("minecraft:") ? t.slice(10) : t);
  } catch (e) {
    return false;
  }
}

/** A block's BlockInfo, with as few native calls as it needs: its id, and only the states and water
 *  that can matter for that id (a full block holds no water worth swimming in). */
function describe(b) {
  const tid = b.typeId || "";
  const id = tid.startsWith("minecraft:") ? tid.slice(10) : tid;
  if (id === "air") return AIR;
  const liquid = LIQUIDS.has(id);
  const special = liquid || SLAB.test(id) || STAIRS.test(id) || DOOR.test(id) || GATE.test(id) || id === "snow_layer";
  if (!special) {
    const info = intern(id, () => new BlockInfo(true, id, {}));
    if (info.shapes === FULL) return info;
    let wl = false;
    try { wl = !!b.isWaterlogged; } catch (e) {}
    if (!wl) return info;
  }
  const opts = {};
  if (liquid) {
    opts.liquid = true;
    const depth = state(b, "liquid_depth") ?? 0;
    opts.fluidHeight = (depth & 8) ? 1 : (8 - (depth & 7)) / 9;
    // water or lava straight above: this one is full to the top (Java's FluidState.getHeight)
    try {
      const above = b.above();
      if (above && isLiquidBlock(above)) opts.fluidHeight = 1;
    } catch (e) {}
    opts.water = WATER.test(id);
    opts.lava = LAVA.test(id);
  } else {
    try { opts.waterlogged = !!b.isWaterlogged; } catch (e) {}
    if (opts.waterlogged) {
      opts.fluidHeight = 0.889;
      try {
        const above = b.above();
        if (above && (isLiquidBlock(above) || above.isWaterlogged)) opts.fluidHeight = 1;
      } catch (e) {}
    }
  }
  if (SLAB.test(id)) opts.top = state(b, "minecraft:vertical_half") === "top" || state(b, "top_slot_bit") === true;
  if (STAIRS.test(id)) {
    opts.upsideDown = state(b, "upside_down_bit") === true;
    opts.direction = state(b, "weirdo_direction") ?? 0;
  }
  if (DOOR.test(id) || GATE.test(id)) opts.open = state(b, "open_bit") === true;
  if (TRAPDOOR.test(id)) opts.upsideDown = state(b, "upside_down_bit") === true;
  if (id === "snow_layer") opts.height = state(b, "height") ?? 0;
  const key = id + "|" + [opts.liquid ? 1 : 0, opts.fluidHeight ?? 0, opts.waterlogged ? 1 : 0, opts.water ? 1 : 0, opts.lava ? 1 : 0,
    opts.top ? 1 : 0, opts.upsideDown ? 1 : 0, opts.direction ?? 0, opts.open ? 1 : 0, opts.height ?? 0].join(",");
  return intern(key, () => new BlockInfo(true, id, opts));
}

const WORLDS = new Map();

/** The BlockWorld of a dimension (one per dimension id). */
export function blocksOf(dimension) {
  let w = WORLDS.get(dimension.id);
  if (!w) {
    w = new BlockWorld(dimension);
    WORLDS.set(dimension.id, w);
  }
  return w;
}

/** Called once per server tick. */
export function newBlockTick(tick) {
  for (const w of WORLDS.values()) w.newTick(tick);
}

export function resetBlockWorlds() {
  WORLDS.clear();
}

export function dimensionById(id) {
  try { return world.getDimension(id); } catch (e) { return undefined; }
}
