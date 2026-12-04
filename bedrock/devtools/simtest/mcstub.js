// Stand-in for @minecraft/server (Script API 2.9.0) - enough of it for the Evil Crawling Thing add-on's
// real scripts to run in a browser page: a voxel world (stone below FLOOR, air above, plus whatever a test
// sets), players and vanilla mobs that stand where they're put, the damage pipeline (beforeEvents
// .entityHurt -> health -> entityDie), entity properties CHECKED against the pack's own entity files
// (type, range, integer), dynamic properties, component groups and events from the pack's files,
// commands and the custom command registry. Anything wrong is pushed to `errors`.

export const FLOOR = 64;
export const errors = [];
export const log = [];
export const counts = { blocks: 0, writes: 0, spawns: 0, particles: 0, sounds: 0, commands: 0 };
const PACK_PARTICLES = new Set();
for (const f of ["dust", "burn"]) {
  try {
    const j = await (await fetch(`/rp/particles/${f}.json`)).json();
    PACK_PARTICLES.add(j.particle_effect.description.identifier);
  } catch (e) { /* not served */ }
}
/** How many of each particle were spawned. */
export const particleIds = new Map();

const TYPES = {};
for (const f of ["evil_crawler", "limb", "body", "evil_crawler_egg", "grip"]) {
  const json = await (await fetch(`/bp/entities/${f}.json`)).json();
  const e = json["minecraft:entity"];
  TYPES[e.description.identifier] = { props: e.description.properties || {}, groups: e.component_groups || {}, events: e.events || {}, comps: e.components || {} };
}
const MOBS = (await import("/data/mobs.js")).MOBS;

function signal() {
  const subs = [];
  return { subs, subscribe(fn) { subs.push(fn); return fn; }, unsubscribe(fn) { const i = subs.indexOf(fn); if (i >= 0) subs.splice(i, 1); } };
}
const pendingAfter = [];
const emitLater = (sig, ev) => pendingAfter.push(() => { for (const fn of sig.subs) fn(ev); });

export const GameMode = { Survival: "Survival", Creative: "Creative", Adventure: "Adventure", Spectator: "Spectator" };
export const Difficulty = { Peaceful: "Peaceful", Easy: "Easy", Normal: "Normal", Hard: "Hard" };
export const EntityDamageCause = new Proxy({}, { get: (t, k) => String(k) });
export const InputButton = { Jump: "Jump", Sneak: "Sneak" };
export const ButtonState = { Pressed: "Pressed", Released: "Released" };
export const InputPermissionCategory = { Camera: 1, Movement: 2, LateralMovement: 4, Sneak: 5, Jump: 6, Mount: 7, Dismount: 8, MoveForward: 9 };
export const CommandPermissionLevel = { Any: 0, GameDirectors: 1, Admin: 2, Host: 3, Owner: 4 };
export const CustomCommandParamType = { Boolean: "Boolean", Integer: "Integer", Float: "Float", String: "String", Enum: "Enum", EntitySelector: "EntitySelector", PlayerSelector: "PlayerSelector", Location: "Location", BlockType: "BlockType", ItemType: "ItemType", EntityType: "EntityType" };
export const CustomCommandStatus = { Success: 0, Failure: 1 };

export class BlockVolume {
  constructor(from, to) { this.from = { ...from }; this.to = { ...to }; }
}

export class MolangVariableMap {
  constructor() { this.v = {}; }
  setColorRGB(k, c) { if (![c.red, c.green, c.blue].every(Number.isFinite)) errors.push(`bad colour ${k}`); this.v[k] = c; }
  setFloat(k, f) { if (!Number.isFinite(f)) errors.push(`bad float ${k}=${f}`); this.v[k] = f; }
  setVector3(k, v) { if (![v.x, v.y, v.z].every(Number.isFinite)) errors.push(`bad vector ${k}`); this.v[k] = v; }
}

export class ItemStack {
  constructor(typeId, amount = 1) { this.typeId = typeId.includes(":") ? typeId : "minecraft:" + typeId; this.amount = amount; this.lore = []; this.nameTag = undefined; }
  getLore() { return [...this.lore]; }
  setLore(l) { this.lore = [...l]; }
  clone() { const s = new ItemStack(this.typeId, this.amount); s.lore = [...this.lore]; return s; }
}

// ---- blocks ----
const BLOCKS = new Map();
const bkey = (x, y, z) => `${x},${y},${z}`;
export function setBlock(x, y, z, id) { BLOCKS.set(bkey(x, y, z), id); }
export function fill(x0, y0, z0, x1, y1, z1, id) {
  for (let x = Math.min(x0, x1); x <= Math.max(x0, x1); x++) for (let y = Math.min(y0, y1); y <= Math.max(y0, y1); y++) for (let z = Math.min(z0, z1); z <= Math.max(z0, z1); z++) setBlock(x, y, z, id);
}
function blockId(x, y, z) {
  const k = bkey(x, y, z);
  if (BLOCKS.has(k)) return BLOCKS.get(k);
  return y < FLOOR ? "minecraft:stone" : "minecraft:air";
}
class Perm {
  constructor(id, states) { this.id = id; this.states = states || {}; }
  getState(n) { return this.states[n]; }
  withState(n, v) { return new Perm(this.id, { ...this.states, [n]: v }); }
  getAllStates() { return { ...this.states }; }
}
const STATES = new Map();
class MockBlock {
  constructor(dim, x, y, z) { this.dimension = dim; this.location = { x, y, z }; this.x = x; this.y = y; this.z = z; }
  get typeId() { return blockId(this.x, this.y, this.z); }
  get isAir() { return /air$/.test(this.typeId); }
  get isLiquid() { return /water|lava/.test(this.typeId); }
  get isWaterlogged() { return false; }
  get permutation() { return new Perm(this.typeId, STATES.get(bkey(this.x, this.y, this.z))); }
  setPermutation(p) { STATES.set(bkey(this.x, this.y, this.z), p.states); }
  above() { return new MockBlock(this.dimension, this.x, this.y + 1, this.z); }
}

// ---- entities ----
let nextId = 1;
export const ENTITIES = [];
class Component {
  constructor(e, name) { this.entity = e; this.typeId = name; }
}
class MockEntity {
  constructor(typeId, loc, dim) {
    this.typeId = typeId;
    this.id = String(-(nextId++));
    this.location = { x: loc.x, y: loc.y, z: loc.z };
    this.dimension = dim;
    this.isValid = true;
    this.nameTag = "";
    this.rot = { x: 0, y: 0 };
    this.props = {};
    this.dyn = {};
    this.groups = new Set();
    this.riders = [];
    this.ridingOn = null;
    this.effects = new Map();
    this.tags = new Set();
    this.vel = { x: 0, y: 0, z: 0 };
    this.isOnGround = true;
    this.isSneaking = false;
    this.isSprinting = false;
    this.fire = 0;
    const t = TYPES[typeId];
    if (t) for (const [k, d] of Object.entries(t.props)) this.props[k] = d.default;
    let hp = 20;
    if (t && t.comps["minecraft:health"]) hp = t.comps["minecraft:health"].max || t.comps["minecraft:health"].value;
    else if (MOBS[typeId] && typeof MOBS[typeId][4] === "number") hp = MOBS[typeId][4];
    this.hp = hp;
    this.maxHp = hp;
    ENTITIES.push(this);
    counts.spawns++;
  }
  getComponent(name) {
    name = name.replace(/^minecraft:/, "");
    const e = this;
    switch (name) {
      case "health": return { currentValue: e.hp, effectiveMax: e.maxHp, setCurrentValue(v) { e.hp = Math.min(e.maxHp, v); return true; } };
      case "type_family": {
        const fam = familiesOf(e);
        return { hasTypeFamily: (f) => fam.includes(f), getTypeFamilies: () => [...fam] };
      }
      case "rideable":
        if (!hasComp(e, "minecraft:rideable")) return undefined;
        return {
          addRider(r) { if (e.riders.includes(r)) return true; if (r.ridingOn) r.ridingOn.riders = r.ridingOn.riders.filter((x) => x !== r); e.riders.push(r); r.ridingOn = e; return true; },
          ejectRider(r) { e.riders = e.riders.filter((x) => x !== r); if (r.ridingOn === e) r.ridingOn = null; },
          ejectRiders() { for (const r of e.riders) r.ridingOn = null; e.riders = []; },
          getRiders: () => e.riders.filter((r) => r.isValid),
        };
      case "riding": return e.ridingOn ? { entityRidingOn: e.ridingOn } : undefined;
      case "projectile": return e.owner ? { owner: e.owner } : undefined;
      case "item": return e.stack ? { itemStack: e.stack } : undefined;
      case "onfire": return e.fire > 0 ? {} : undefined;
      case "inventory": return e.inv ? { container: e.inv } : undefined;
      case "equippable": return { getEquipment: () => undefined };
      default: return undefined;
    }
  }
  teleport(l, opts) {
    if (![l.x, l.y, l.z].every(Number.isFinite)) { errors.push(`bad teleport of ${this.typeId}: ${JSON.stringify(l)}`); throw new Error("bad teleport"); }
    this.location = { x: l.x, y: l.y, z: l.z };
    if (opts && opts.rotation) this.rot = { ...opts.rotation };
    for (const r of this.riders) r.location = { x: l.x, y: l.y, z: l.z };
  }
  setProperty(k, v) {
    counts.writes++;
    const t = TYPES[this.typeId];
    const d = t && t.props[k];
    if (!d) { errors.push(`unknown property ${k} on ${this.typeId}`); throw new Error("unknown property " + k); }
    if (d.type === "bool") { if (typeof v !== "boolean") { errors.push(`${k}=${v} not a bool`); throw new Error("type"); } }
    else {
      if (!Number.isFinite(v) || v < d.range[0] || v > d.range[1]) { errors.push(`${this.typeId} ${k}=${v} out of range ${d.range}`); throw new Error("range"); }
      if (d.type === "int" && !Number.isInteger(v)) { errors.push(`${k}=${v} not an int`); throw new Error("int"); }
    }
    this.props[k] = v;
  }
  getProperty(k) { return this.props[k]; }
  setDynamicProperty(k, v) { if (typeof v === "string" && v.length > 32767) errors.push(`dynamic property ${k} too long (${v.length})`); this.dyn[k] = v; }
  getDynamicProperty(k) { return this.dyn[k]; }
  triggerEvent(name) {
    const t = TYPES[this.typeId];
    const ev = t && t.events[name];
    if (!ev) { errors.push(`no event ${name} on ${this.typeId}`); return; }
    for (const g of (ev.remove && ev.remove.component_groups) || []) this.groups.delete(g);
    for (const g of (ev.add && ev.add.component_groups) || []) { if (!t.groups[g]) errors.push(`no group ${g}`); this.groups.add(g); }
  }
  remove() {
    if (!this.isValid) return;
    for (const fn of world.beforeEvents.entityRemove.subs) fn({ removedEntity: this });
    this.isValid = false;
    if (this.ridingOn) this.ridingOn.riders = this.ridingOn.riders.filter((x) => x !== this);
    for (const r of this.riders) r.ridingOn = null;
  }
  kill() { this.applyDamage(1e9, { cause: "override" }); return true; }
  applyDamage(amount, opts = {}) {
    if (!this.isValid) return false;
    const ev = { hurtEntity: this, damage: amount, damageSource: { cause: opts.cause || "none", damagingEntity: opts.damagingEntity }, cancel: false };
    for (const fn of world.beforeEvents.entityHurt.subs) fn(ev);
    if (ev.cancel) return false;
    if (this.typeId === "minecraft:player" && this.mode === GameMode.Creative && opts.cause !== "override") return false;
    this.hp -= ev.damage;
    emitLater(world.afterEvents.entityHurt, { hurtEntity: this, damage: ev.damage, damageSource: ev.damageSource });
    if (this.hp <= 0) {
      emitLater(world.afterEvents.entityDie, { deadEntity: this, damageSource: ev.damageSource });
      if (this.typeId === "minecraft:player") { this.hp = 0; this.dead = true; this.deaths = (this.deaths || 0) + 1; log.push(`player died (${ev.damageSource.damagingEntity ? ev.damageSource.damagingEntity.typeId : opts.cause})`); }
      else this.remove();
    }
    return true;
  }
  applyImpulse(v) { if (this.typeId === "minecraft:player") errors.push("applyImpulse on a player"); this.vel = { x: this.vel.x + v.x, y: this.vel.y + v.y, z: this.vel.z + v.z }; }
  clearVelocity() { this.vel = { x: 0, y: 0, z: 0 }; }
  applyKnockback(h, v) { this.vel = { x: h.x, y: v, z: h.z }; }
  getVelocity() { return { ...this.vel }; }
  getHeadLocation() { const h = MOBS[this.typeId] ? MOBS[this.typeId][1] : 1.8; return { x: this.location.x, y: this.location.y + h * 0.9, z: this.location.z }; }
  getViewDirection() { const y = this.rot.y * Math.PI / 180, p = this.rot.x * Math.PI / 180; return { x: -Math.sin(y) * Math.cos(p), y: -Math.sin(p), z: Math.cos(y) * Math.cos(p) }; }
  getRotation() { return { ...this.rot }; }
  setRotation(r) { this.rot = { ...r }; }
  addEffect(id, d) { this.effects.set(id, d); return {}; }
  removeEffect(id) { return this.effects.delete(id); }
  getEffect(id) { return this.effects.has(id) ? { typeId: id } : undefined; }
  setOnFire(s) { this.fire = s * 20; return true; }
  extinguishFire() { this.fire = 0; return true; }
  hasTag(t) { return this.tags.has(t); }
  addTag(t) { this.tags.add(t); return true; }
  runCommand(cmd) { counts.commands++; return { successCount: 1 }; }
}
function hasComp(e, name) {
  const t = TYPES[e.typeId];
  if (!t) return false;
  if (t.comps[name]) return true;
  for (const g of e.groups) if (t.groups[g] && t.groups[g][name]) return true;
  return false;
}
function familiesOf(e) {
  const t = TYPES[e.typeId];
  if (t) {
    let fam = (t.comps["minecraft:type_family"] || {}).family || [];
    for (const g of e.groups) if (t.groups[g] && t.groups[g]["minecraft:type_family"]) fam = t.groups[g]["minecraft:type_family"].family;
    return fam;
  }
  if (e.typeId === "minecraft:player") return ["player"];
  return MOBS[e.typeId] ? MOBS[e.typeId][2] : [];
}

class MockPlayer extends MockEntity {
  constructor(name, loc, dim) {
    super("minecraft:player", loc, dim);
    this.name = name;
    this.mode = GameMode.Survival;
    this.move = { x: 0, y: 0 };
    this.selectedSlotIndex = 0;
    this.messages = [];
    this.actionbar = "";
    this.cameraSet = 0;
    this.perms = {};
    this.inv = { slots: [], getItem(i) { return this.slots[i]; }, setItem(i, s) { this.slots[i] = s; }, addItem(s) { this.slots.push(s); return undefined; } };
    const p = this;
    this.inputInfo = { getMovementVector: () => ({ ...p.move }), getButtonState: () => ButtonState.Released };
    this.inputPermissions = { setPermissionCategory(c, on) { p.perms[c] = on; } };
    this.camera = { setCamera(preset, o) { p.cameraSet++; if (o && o.location && ![o.location.x, o.location.y, o.location.z].every(Number.isFinite)) errors.push("bad camera location"); }, clear() { p.cameraSet = 0; }, fade() {} };
    this.onScreenDisplay = { setActionBar(t) { p.actionbar = t; }, setTitle() {} };
  }
  getGameMode() { return this.mode; }
  sendMessage(t) { this.messages.push(typeof t === "string" ? t : JSON.stringify(t)); }
  playSound() {}
}

class MockDimension {
  constructor(id) { this.id = id; this.heightRange = { min: -64, max: 320 }; }
  getBlock(l) { counts.blocks++; return new MockBlock(this, Math.floor(l.x), Math.floor(l.y), Math.floor(l.z)); }
  containsBlock(vol, filter, allowUnloaded) {
    counts.regions = (counts.regions || 0) + 1;
    const ex = new Set(filter.excludeTypes || []), inc = filter.includeTypes ? new Set(filter.includeTypes) : null;
    const f = vol.from, t = vol.to;
    for (let x = Math.min(f.x, t.x); x <= Math.max(f.x, t.x); x++) for (let y = Math.min(f.y, t.y); y <= Math.max(f.y, t.y); y++) for (let z = Math.min(f.z, t.z); z <= Math.max(f.z, t.z); z++) {
      const id = blockId(x, y, z);
      if (!ex.has(id) && (!inc || inc.has(id))) return true;
    }
    return false;
  }
  getEntities(o = {}) {
    return ENTITIES.filter((e) => {
      if (!e.isValid || e.dimension !== this) return false;
      if (o.type && e.typeId !== o.type) return false;
      if (o.families && !o.families.every((f) => familiesOf(e).includes(f))) return false;
      if (o.location && o.maxDistance !== undefined) {
        const d = Math.hypot(e.location.x - o.location.x, e.location.y - o.location.y, e.location.z - o.location.z);
        if (d > o.maxDistance) return false;
      }
      return true;
    });
  }
  getPlayers() { return ENTITIES.filter((e) => e.isValid && e.dimension === this && e instanceof MockPlayer); }
  spawnEntity(type, l) {
    if (![l.x, l.y, l.z].every(Number.isFinite)) { errors.push(`bad spawn ${type} ${JSON.stringify(l)}`); throw new Error("bad spawn"); }
    const e = new MockEntity(type, l, this);
    if (TYPES[type] && TYPES[type].events["minecraft:entity_spawned"]) e.triggerEvent("minecraft:entity_spawned");
    emitLater(world.afterEvents.entitySpawn, { entity: e, cause: "Event" });
    return e;
  }
  spawnItem(stack, l) { const e = new MockEntity("minecraft:item", l, this); e.stack = stack; return e; }
  spawnParticle(id, l, m) {
    counts.particles++;
    particleIds.set(id, (particleIds.get(id) || 0) + 1);
    if (![l.x, l.y, l.z].every(Number.isFinite)) errors.push(`bad particle ${id}`);
    if (/^evilcrawler:/.test(id) && !PACK_PARTICLES.has(id)) errors.push(`particle ${id} is not in the pack`);
  }
  playSound(id, l, o) { counts.sounds++; if (!id || ![l.x, l.y, l.z].every(Number.isFinite) || (o && !Number.isFinite(o.volume))) errors.push(`bad sound ${id}`); }
  runCommand(cmd) {
    counts.commands++;
    const m = /^setblock (-?\d+) (-?\d+) (-?\d+) air destroy$/.exec(cmd);
    if (m) setBlock(+m[1], +m[2], +m[3], "minecraft:air");
    return { successCount: 1 };
  }
  getLightLevel(l) { return l.y < FLOOR + 3 ? 0 : 15; }
  getSkyLightLevel(l) { return l.y < FLOOR + 3 ? 0 : 15; }
}

const DIMS = { "minecraft:overworld": new MockDimension("minecraft:overworld"), "minecraft:nether": new MockDimension("minecraft:nether"), "minecraft:the_end": new MockDimension("minecraft:the_end") };
const worldDyn = {};
export const world = {
  getDimension: (id) => DIMS[id],
  getAllPlayers: () => ENTITIES.filter((e) => e.isValid && e instanceof MockPlayer),
  getEntity: (id) => ENTITIES.find((e) => e.id === id && e.isValid),
  getDynamicProperty: (k) => worldDyn[k],
  setDynamicProperty: (k, v) => { worldDyn[k] = v; },
  getDifficulty: () => Difficulty.Normal,
  getAbsoluteTime: () => system.currentTick,
  gameRules: { mobGriefing: true },
  afterEvents: Object.fromEntries(["worldLoad", "entitySpawn", "entityLoad", "entityDie", "entityHurt", "playerBreakBlock", "playerPlaceBlock",
    "explosion", "playerButtonInput", "playerSpawn", "playerLeave", "itemUse", "entityHitEntity"].map((n) => [n, signal()])),
  beforeEvents: Object.fromEntries(["entityRemove", "entityHurt", "itemUse", "playerInteractWithBlock", "playerBreakBlock", "playerInteractWithEntity"].map((n) => [n, signal()])),
};

const intervals = [];
const queue = [];
export const commands = {};
export const system = {
  currentTick: 0,
  runInterval(fn) { intervals.push(fn); return intervals.length; },
  run(fn) { queue.push(fn); return 0; },
  runTimeout(fn, t = 1) { queue.push(fn); return 0; },
  clearRun() {},
  afterEvents: { scriptEventReceive: signal() },
  beforeEvents: {
    startup: {
      subscribe(fn) {
        fn({ customCommandRegistry: {
          registerEnum(name, values) { if (values.some((v) => v !== v.toLowerCase())) errors.push(`enum ${name} has upper case`); commands["enum:" + name] = values; },
          registerCommand(def, cb) { commands[def.name] = { def, cb }; },
        } });
      },
    },
  },
};

// ---- the harness ----
export const test = {
  player(name = "Steve", at = { x: 0.5, y: FLOOR, z: 0.5 }) { const p = new MockPlayer(name, at, DIMS["minecraft:overworld"]); emitLater(world.afterEvents.playerSpawn, { player: p, initialSpawn: true }); return p; },
  mob(type, at) { const e = new MockEntity(type, at, DIMS["minecraft:overworld"]); emitLater(world.afterEvents.entitySpawn, { entity: e, cause: "Spawned" }); return e; },
  dim: (id = "minecraft:overworld") => DIMS[id],
  loaded() { for (const fn of world.afterEvents.worldLoad.subs) fn({}); },
  /** One server tick: the deferred after-events, then the script's intervals, then system.run callbacks. */
  tick() {
    system.currentTick++;
    const after = pendingAfter.splice(0);
    for (const f of after) f();
    for (const fn of intervals) fn();
    let guard = 0;
    while (queue.length && guard++ < 1000) queue.shift()();
    // dead players respawn next tick, at full health, where they are (playerSpawn, as the game does)
    for (const e of ENTITIES) {
      if (e.dead && e.isValid) {
        e.dead = false;
        e.hp = e.maxHp;
        if (e.ridingOn) { e.ridingOn.riders = e.ridingOn.riders.filter((x) => x !== e); e.ridingOn = null; }
        for (const fn of world.afterEvents.playerSpawn.subs) fn({ player: e, initialSpawn: false });
      }
    }
    // mobs drift with their velocity and fall to the floor
    for (const e of ENTITIES) {
      if (!e.isValid || e.ridingOn || /^evilcrawler:/.test(e.typeId)) continue;
      e.location = { x: e.location.x + e.vel.x, y: Math.max(FLOOR, e.location.y + e.vel.y), z: e.location.z + e.vel.z };
      e.vel = { x: e.vel.x * 0.6, y: e.location.y <= FLOOR ? 0 : e.vel.y - 0.08, z: e.vel.z * 0.6 };
    }
  },
  command(name, ...args) {
    const c = commands[name];
    if (!c) { errors.push(`no command ${name}`); return null; }
    return c.cb({ sourceEntity: args[0] }, ...args.slice(1));
  },
  press(p) { for (const fn of world.afterEvents.playerButtonInput.subs) fn({ player: p, button: InputButton.Jump, newButtonState: ButtonState.Pressed }); },
  interact(p, target, item) { const ev = { player: p, target, itemStack: item, cancel: false }; for (const fn of world.beforeEvents.playerInteractWithEntity.subs) fn(ev); return ev; },
  hit(p, target, dmg = 6) { return target.applyDamage(dmg, { cause: "entityAttack", damagingEntity: p }); },
  setBlock, fill, BLOCKS,
};
