// What the brain asks of whatever it is dealing with - a player, a mob, a body or another crawler.
// Java's code takes any Entity; here those are Bedrock entities (players, mobs) or this add-on's own
// script objects (Corpse, EvilCrawler), so the few questions it asks go through these helpers.

import { Vec3 } from "../lib/vec.js";
import { U } from "../lib/m.js";
import * as Marks from "../marks.js";
import {
  valid, pos, isPlayer, isMob, alive, boxCenter, deltaMovement, vehicle, eye as eyeOf, isSpectator, isCreative, box, health,
  hasEffect, mainHand, offHand,
} from "../lib/ents.js";

export function isObj(e) {
  return !!e && typeof e.isRemoved === "function";
}

export function gone(e) {
  if (!e) return true;
  if (isObj(e)) return e.isRemoved();
  return !valid(e);
}

export function same(a, b) {
  return !!a && !!b && a.id === b.id;
}

/** e.position() */
export function positionOf(e) {
  if (isObj(e)) return e.kind !== undefined ? e.position() : e.entityPos();
  return pos(e);
}

/** center(e): the body point of a crawler, the middle of anything else's box. */
export function center(e) {
  if (isObj(e)) {
    if (typeof e.bodyPos === "function") return e.bodyPos();
    return e.position().add(0, 0.175, 0);   // a body's box is 0.35 tall
  }
  return boxCenter(e);
}

export function eye(e) {
  if (isObj(e)) return center(e);
  return eyeOf(e);
}

/** e.getBoundingBox() */
export function boxOf(e) {
  if (isObj(e)) {
    const c = center(e);
    const r = typeof e.hitRadius === "function" ? e.hitRadius() : 0.25;
    const ry = typeof e.hitRadius === "function" ? r : 0.175;
    return { minX: c.x - r, minY: c.y - ry, minZ: c.z - r, maxX: c.x + r, maxY: c.y + ry, maxZ: c.z + r };
  }
  return box(e);
}

export function nearestPoint(e, p) {
  const b = boxOf(e);
  const cl = (v, lo, hi) => (v < lo ? lo : v > hi ? hi : v);
  return new Vec3(cl(p.x, b.minX, b.maxX), cl(p.y, b.minY, b.maxY), cl(p.z, b.minZ, b.maxZ));
}

/** Presence.creature(e): a living mob (an NPC) */
export function creature(e) {
  return !isObj(e) && isMob(e) && alive(e);
}

export function living(e) {
  return !isObj(e) && valid(e) && !isPlayer(e) && alive(e) && health(e) > 0;
}

/** Mover(ent): what's carrying them about. */
export function mover(e) {
  if (!isPlayer(e)) return e;
  const v = vehicle(e);
  return v || e;
}

/** A player's velocity measured on the server each tick; anything else's own (blocks/s). */
export function velocityOf(e) {
  if (isObj(e)) return e.vel || Vec3.ZERO;
  const m = Marks.peek(e);
  if (m && m.velocity) return m.velocity;
  return deltaMovement(e).scale(20);
}

export { isPlayer, isSpectator, isCreative, alive };

/** Java's godMode(p): creative or invulnerable. */
export function godMode(p) {
  return isPlayer(p) && isCreative(p);
}

const LIGHT_ITEMS = /^minecraft:(torch|soul_torch|redstone_torch|copper_torch|lantern|soul_lantern|copper_lantern|glowstone|sea_lantern|jack_o_lantern|lit_pumpkin|shroomlight|beacon|end_rod|campfire|soul_campfire|froglight|ochre_froglight|verdant_froglight|pearlescent_froglight|glow_berries|lava_bucket|magma|crying_obsidian|respawn_anchor|redstone_lamp|lit_redstone_lamp|light_block.*|conduit|sea_pickle|candle|.*_candle|glow_lichen|amethyst_cluster|brewing_stand|enchanting_table|ender_chest|end_portal_frame|furnace|lit_furnace|blast_furnace|smoker|sculk_catalyst|nether_star|blaze_rod|glowstone_dust|glow_ink_sac|copper_bulb|.*_copper_bulb|creaking_heart)$/;

/** lit(p): holding something that gives light (or glowing). */
export function lit(p) {
  for (const s of [mainHand(p), offHand(p)]) {
    if (s && LIGHT_ITEMS.test(s.typeId)) return true;
  }
  return false;
}

/** getVisibilityPercent: invisible players are hard to make out. */
export function visibilityPercent(p) {
  return hasEffect(p, "invisibility") ? 0.07 : 1;
}

export function unitsBetween(a, b) {
  return a.distanceTo(b) / U;
}
