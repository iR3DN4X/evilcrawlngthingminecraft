// WildEggs.java (a Minecraft addition): now and then an egg turns up on its own near a player - somewhere
// dark enough for a monster to spawn, out of everyone's sight, and as secluded as a crawler would want for
// its own (the nest check from sv_eggs.lua). Left alone, it hatches; found first, it can be broken. Works
// in every dimension; never in Peaceful; keeps to the population cap; a crawler hatched from a wild egg
// despawns like a naturally spawned one.

import { world, Difficulty } from "@minecraft/server";
import { Vec3 } from "./lib/vec.js";
import { U, norm, rand, vectorRand, randInt } from "./lib/m.js";
import * as Trace from "./lib/trace.js";
import { Mask } from "./lib/trace.js";
import * as S from "./settings.js";
import { blocksOf } from "./lib/blocks.js";
import { eggsIn } from "./registry.js";
import { CrawlerEgg, eggsFull } from "./egg.js";
import { NestCheck, verdict, EGG_REST } from "./crawler/eggs.js";
import { allPlayers, playersIn, isSpectator, alive, eye, pos } from "./lib/ents.js";

const MIN = 20, MAX = 56;
const SEEN_RANGE = 64;
const TRIES = 32;
const WILD_CAP = 2;
const NEXT = new Map();

export function tick(now, tickCount) {
  if (!S.on("wild_eggs") || tickCount % 20 !== 0) return;
  const avg = S.get("wild_egg_minutes") * 60;
  let peaceful = false;
  try { peaceful = world.getDifficulty() === Difficulty.Peaceful; } catch (e) {}
  for (const p of allPlayers()) {
    if (isSpectator(p)) continue;
    const at = NEXT.get(p.id);
    if (at === undefined || at > now + avg * 1.5) {
      NEXT.set(p.id, now + avg * rand(0.5, 1.5));
      continue;
    }
    if (now < at) continue;
    NEXT.set(p.id, now + avg * rand(0.5, 1.5));
    const dim = p.dimension;
    if (peaceful || eggsFull(dim) || wildCount(dim) >= WILD_CAP) continue;
    tryLay(dim, p);
  }
}

function wildCount(dim) {
  let n = 0;
  for (const e of eggsIn(dim)) if (e.wild && e.intact()) n++;
  return n;
}

function seen(dim, at) {
  for (const p of playersIn(dim)) {
    if (!alive(p) || isSpectator(p)) continue;
    const e = eye(p);
    if (e.distanceToSqr(at) < SEEN_RANGE * SEEN_RANGE && !Trace.line(dim, e, at, Mask.OPAQUE).hit) return true;
  }
  return false;
}

/** Monster.isDarkEnoughToSpawn: no block light, and the sky darker than a random 0-7. */
export function darkEnough(dim, at) {
  try {
    const l = { x: Math.floor(at.x), y: Math.floor(at.y), z: Math.floor(at.z) };
    const total = dim.getLightLevel(l);
    let sky = 0;
    try { sky = dim.getSkyLightLevel(l); } catch (e) {}
    const blockLight = Math.max(0, total - sky);
    if (blockLight > 0) return false;
    return total <= randInt(0, 7);
  } catch (e) {
    return false;
  }
}

/** Looks around the player for a spot an egg could be laid in, and lays one there. */
export function tryLay(dim, near) {
  const probe = new NestCheck(dim);
  const w = blocksOf(dim);
  for (let i = 0; i < TRIES; i++) {
    const ang = Math.random() * Math.PI * 2, dist = rand(MIN, MAX);
    const c = pos(near).add(Math.cos(ang) * dist, rand(-12, 12), Math.sin(ang) * dist);
    const bx = Math.floor(c.x), by = Math.floor(c.y), bz = Math.floor(c.z);
    if (by < w.minY || by >= w.maxY) continue;
    const cell = w.cell(bx, by, bz);
    if (!cell.loaded || !cell.air) continue;
    const tr = Trace.line(dim, c, c.add(norm(vectorRand()).scale(8)));
    if (!tr.hit || tr.startSolid || tr.noDraw) continue;
    const normal = tr.normal;
    const at = tr.pos.add(normal.scale(EGG_REST * U));
    if (!darkEnough(dim, at) || seen(dim, at)) continue;
    const m = probe.measure(at, normal);
    if (!verdict(m)) continue;
    return CrawlerEgg.create(dim, m.at, normal, m.fit, null, { wild: true });
  }
  return null;
}
