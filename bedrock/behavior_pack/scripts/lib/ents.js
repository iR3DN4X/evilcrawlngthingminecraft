// What the Java code asks of other entities (Entity, LivingEntity, Mob, Player), on the Script API.
//
// Bedrock scripts can't read a bounding box, a mob's class, its sounds or its target, so the facts the
// Java gets from the entity come from data/mobs.js (generated from the game's own vanilla files):
// collision box size, type families, whether it flies, its voice. Everything is keyed by the entity's
// id string, which stays the same for as long as the entity exists (and for players, across sessions).

import { world, GameMode, EntityDamageCause } from "@minecraft/server";
import { Vec3 } from "./vec.js";
import { MOBS, VOICES } from "../data/mobs.js";

export const OURS = /^evilcrawler:/;
export const CRAWLER_TYPE = "evilcrawler:evil_crawler";
export const BODY_TYPE = "evilcrawler:body";
export const EGG_TYPE = "evilcrawler:evil_crawler_egg";
export const LIMB_TYPE = "evilcrawler:limb";
export const GRIP_TYPE = "evilcrawler:grip";

export function valid(e) {
  if (!e) return false;
  try { return typeof e.isValid === "function" ? e.isValid() : !!e.isValid; } catch (err) { return false; }
}

export function removed(e) {
  return !valid(e);
}

export function pos(e) {
  try { return Vec3.of(e.location); } catch (err) { return Vec3.ZERO; }
}

export function isPlayer(e) {
  return !!e && e.typeId === "minecraft:player";
}

function families(e) {
  try {
    const f = e.getComponent("minecraft:type_family");
    if (f && typeof f.getTypeFamilies === "function") return f.getTypeFamilies();
  } catch (err) {}
  const m = MOBS[e.typeId];
  return m ? m[2] : [];
}

export function hasFamily(e, fam) {
  try {
    const f = e.getComponent("minecraft:type_family");
    if (f) return f.hasTypeFamily(fam);
  } catch (err) {}
  const m = MOBS[e.typeId];
  return !!m && m[2].includes(fam);
}

function healthOf(e) {
  try { return e.getComponent("minecraft:health"); } catch (err) { return undefined; }
}

export function health(e) {
  const h = healthOf(e);
  return h ? h.currentValue : 0;
}

export function maxHealth(e) {
  const h = healthOf(e);
  return h ? h.effectiveMax : 0;
}

export function setHealth(e, v) {
  const h = healthOf(e);
  try { if (h) h.setCurrentValue(v); } catch (err) {}
}

/** LivingEntity.isAlive() */
export function alive(e) {
  if (!valid(e)) return false;
  if (isPlayer(e)) return health(e) > 0;
  const h = healthOf(e);
  return !h || h.currentValue > 0;
}

export function gameMode(p) {
  try { return p.getGameMode(); } catch (err) { return GameMode.Survival; }
}

export function isSpectator(p) {
  return isPlayer(p) && gameMode(p) === GameMode.Spectator;
}

/** creative or invulnerable (Java's godMode) */
export function isCreative(p) {
  return isPlayer(p) && gameMode(p) === GameMode.Creative;
}

/** Java's "Mob": a living mob, not a player, not one of ours, not an armour stand or other inanimate thing. */
export function isMob(e) {
  if (!valid(e) || isPlayer(e) || OURS.test(e.typeId)) return false;
  if (!healthOf(e)) return false;
  const fam = families(e);
  if (fam.includes("inanimate") || fam.includes("armor_stand")) return false;
  return fam.includes("mob") || !!MOBS[e.typeId];
}

/** Enemy (hostile) or AbstractGolem: the mobs that fight crawlers back. */
export function isEnemyOrGolem(e) {
  return hasFamily(e, "monster") || hasFamily(e, "irongolem") || hasFamily(e, "snowgolem");
}

const NEVER_WALK = /^minecraft:(bat|bee|parrot|phantom|ghast|happy_ghast|blaze|vex|allay|wither|ender_dragon|squid|glow_squid|cod|salmon|pufferfish|tropicalfish|dolphin|axolotl|guardian|elder_guardian|tadpole|breeze|shulker)$/;

/** walks(): not a flyer or swimmer (MOVETYPE_STEP). */
export function walks(e) {
  if (NEVER_WALK.test(e.typeId)) return false;
  const m = MOBS[e.typeId];
  if (m && m[3]) return false;
  return true;
}

function babyScale(e) {
  try { if (e.getComponent("minecraft:is_baby")) return 0.5; } catch (err) {}
  return 1;
}

function scaleOf(e) {
  try {
    const s = e.getComponent("minecraft:scale");
    if (s && typeof s.value === "number" && s.value > 0) return s.value;
  } catch (err) {}
  return 1;
}

/** [width, height] of the entity's box in blocks (getBbWidth / getBbHeight). */
export function dims(e) {
  if (isPlayer(e)) {
    let h = 1.8;
    try { if (e.isSneaking) h = 1.5; } catch (err) {}
    return [0.6, h];
  }
  const m = MOBS[e.typeId];
  const k = scaleOf(e);
  if (m) return [m[0] * k, m[1] * k];
  return [0.6 * babyScale(e), 1.8 * babyScale(e)];
}

export function bbWidth(e) {
  return dims(e)[0];
}

export function bbHeight(e) {
  return dims(e)[1];
}

/** getBoundingBox(): {minX, minY, minZ, maxX, maxY, maxZ} */
export function box(e) {
  const p = pos(e);
  const [w, h] = dims(e);
  return { minX: p.x - w / 2, minY: p.y, minZ: p.z - w / 2, maxX: p.x + w / 2, maxY: p.y + h, maxZ: p.z + w / 2 };
}

export function boxCenter(e) {
  const p = pos(e);
  return p.add(0, bbHeight(e) / 2, 0);
}

export function boxesIntersect(a, b) {
  return a.minX < b.maxX && a.maxX > b.minX && a.minY < b.maxY && a.maxY > b.minY && a.minZ < b.maxZ && a.maxZ > b.minZ;
}

export function inflate(b, r) {
  return { minX: b.minX - r, minY: b.minY - r, minZ: b.minZ - r, maxX: b.maxX + r, maxY: b.maxY + r, maxZ: b.maxZ + r };
}

/** getEyePosition() */
export function eye(e) {
  try { return Vec3.of(e.getHeadLocation()); } catch (err) { return pos(e).add(0, bbHeight(e) * 0.85, 0); }
}

/** getLookAngle() */
export function look(e) {
  try { return Vec3.of(e.getViewDirection()); } catch (err) { return new Vec3(0, 0, 1); }
}

/** getYRot() */
export function yaw(e) {
  try { return e.getRotation().y; } catch (err) { return 0; }
}

export function onGround(e) {
  try { return !!e.isOnGround; } catch (err) { return false; }
}

export function crouching(e) {
  try { return !!e.isSneaking; } catch (err) { return false; }
}

export function sprinting(e) {
  try { return !!e.isSprinting; } catch (err) { return false; }
}

/** getDeltaMovement(), blocks per tick. */
export function deltaMovement(e) {
  try { return Vec3.of(e.getVelocity()); } catch (err) { return Vec3.ZERO; }
}

/** getVehicle() */
export function vehicle(e) {
  try {
    const r = e.getComponent("minecraft:riding");
    return r ? r.entityRidingOn : undefined;
  } catch (err) { return undefined; }
}

/** stopRiding(): off whatever it's on. */
export function dismount(e) {
  const v = vehicle(e);
  if (!v) return;
  try { v.getComponent("minecraft:rideable").ejectRider(e); } catch (err) {}
}

/** ejectPassengers() */
export function ejectRiders(e) {
  try {
    const r = e.getComponent("minecraft:rideable");
    if (r) r.ejectRiders();
  } catch (err) {}
}

export function riders(e) {
  try {
    const r = e.getComponent("minecraft:rideable");
    return r ? r.getRiders() : [];
  } catch (err) { return []; }
}

export function onFire(e) {
  try { return !!e.getComponent("minecraft:onfire"); } catch (err) { return false; }
}

export function hasEffect(e, id) {
  try { return !!e.getEffect(id); } catch (err) { return false; }
}

/** LivingEntity.hurt(mobAttack(by), amount): Minecraft health points. */
export function hurt(e, amount, by, cause) {
  if (!valid(e) || amount <= 0) return false;
  try {
    const opts = { cause: cause || EntityDamageCause.entityAttack };
    if (by && valid(by)) opts.damagingEntity = by;
    return e.applyDamage(amount, opts);
  } catch (err) {
    try { return e.applyDamage(amount); } catch (err2) { return false; }
  }
}

/** setDeltaMovement(v) for a thrown or knocked entity, v in blocks per tick. */
export function push(e, v) {
  if (!valid(e)) return;
  try {
    if (isPlayer(e)) {
      e.applyKnockback({ x: v.x, z: v.z }, v.y);
    } else {
      try { e.clearVelocity(); } catch (err) {}
      e.applyImpulse({ x: v.x, y: v.y, z: v.z });
    }
  } catch (err) {}
}

export function teleport(e, p, opts) {
  try { e.teleport({ x: p.x, y: p.y, z: p.z }, opts); return true; } catch (err) { return false; }
}

export function remove(e) {
  try { if (valid(e)) e.remove(); } catch (err) {}
}

export function nameOf(e) {
  try {
    if (isPlayer(e)) return e.name;
    if (e.nameTag) return e.nameTag;
  } catch (err) {}
  const id = (e && e.typeId || "thing").replace(/^minecraft:/, "").replace(/_v2$/, "").replace(/_/g, " ");
  return id.charAt(0).toUpperCase() + id.slice(1);
}

/** The voice of a kind: { hurt, death, ambient, pitch } (Corpse.Voice), from the game's sounds.json. */
export function voiceOf(typeId) {
  const v = VOICES[typeId];
  if (!v) return null;
  const ok = (s) => (s && s !== "missing.legacyref" ? s : null);
  return { hurt: ok(v[0]), death: ok(v[1]), ambient: ok(v[2]), pitch: v[3] || 1 };
}

export function mobFamilies(typeId) {
  const m = MOBS[typeId];
  return m ? m[2] : [];
}

export function mobSize(typeId) {
  const m = MOBS[typeId];
  return m ? [m[0], m[1]] : [0.6, 1.8];
}

export function playersIn(dimension) {
  try { return dimension.getPlayers(); } catch (err) { return []; }
}

export function allPlayers() {
  try { return world.getAllPlayers(); } catch (err) { return []; }
}

export function playerById(id) {
  if (!id) return undefined;
  for (const p of allPlayers()) if (p.id === id) return p;
  return undefined;
}

/** level.getEntities(null, box around p of radius r, pred): entities whose position is in range. */
export function near(dimension, p, r, filter = {}) {
  try {
    return dimension.getEntities({ location: { x: p.x, y: p.y, z: p.z }, maxDistance: r, ...filter });
  } catch (err) { return []; }
}

export function entityById(id) {
  if (!id) return undefined;
  try { return world.getEntity(id); } catch (err) { return undefined; }
}

export function mainHand(p) {
  try {
    const inv = p.getComponent("minecraft:inventory");
    return inv && inv.container ? inv.container.getItem(p.selectedSlotIndex) : undefined;
  } catch (err) { return undefined; }
}

export function offHand(p) {
  try {
    const eq = p.getComponent("minecraft:equippable");
    return eq ? eq.getEquipment("Offhand") : undefined;
  } catch (err) { return undefined; }
}

/** Takes one of what's in the main hand (ItemStack.shrink(1)). */
export function shrinkHand(p) {
  try {
    const inv = p.getComponent("minecraft:inventory");
    const c = inv && inv.container;
    if (!c) return;
    const s = c.getItem(p.selectedSlotIndex);
    if (!s) return;
    if (s.amount <= 1) c.setItem(p.selectedSlotIndex, undefined);
    else {
      s.amount -= 1;
      c.setItem(p.selectedSlotIndex, s);
    }
  } catch (err) {}
}

export function actionBar(p, text) {
  try { p.onScreenDisplay.setActionBar(text); } catch (err) {}
}

export function tell(p, text) {
  try { p.sendMessage(text); } catch (err) {}
}
