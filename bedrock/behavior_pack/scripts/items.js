// CrawlerItems.java: the spawn menu entries - Evil Crawler, Evil Crawler (somewhere), Evil Crawler Egg -
// and the Crawler Tamer.

import { Vec3 } from "./lib/vec.js";
import { U, norm, vectorRand } from "./lib/m.js";
import * as Trace from "./lib/trace.js";
import { Mask } from "./lib/trace.js";
import * as S from "./settings.js";
import { blocksOf } from "./lib/blocks.js";
import { playersIn, alive, isSpectator, eye, look, isCreative, shrinkHand, actionBar, yaw as yawOf } from "./lib/ents.js";
import { EvilCrawler } from "./crawler/crawler.js";
import { CrawlerEgg, HALF_Z } from "./egg.js";
import { frameOf } from "./crawler/eggs.js";

const TRIES = 60, HOPS = 6;
const FAR = 1500, REACH = 600, HOP_LENGTH = 2560, LIFT = 24, BOUNDS = 12;

/** What the player is pointing at (within 64 blocks): [hit point, face normal], or null. */
export function aim(p) {
  const e = eye(p);
  const tr = Trace.line(p.dimension, e, e.add(look(p).scale(64)));
  return tr.hit && !tr.startSolid ? tr : null;
}

/** Evil Crawler: goes where you point (ENT:SpawnFunction). Works on walls and ceilings too. */
export function useSpawner(p) {
  const tr = aim(p);
  if (!tr) return false;
  if (EvilCrawler.atLimit()) {
    actionBar(p, EvilCrawler.limitMessage());
    return false;
  }
  const c = EvilCrawler.spawnAt(p.dimension, tr.pos, tr.normal, yawOf(p), p);
  if (c && !isCreative(p)) shrinkHand(p);
  return !!c;
}

function hop(dim, at) {
  const w = blocksOf(dim);
  for (let i = 0; i < HOPS; i++) {
    const dir = norm(vectorRand());
    const to = at.add(dir.scale(HOP_LENGTH * U));
    if (!w.isLoaded(to.x, to.y, to.z)) continue;
    const tr = Trace.line(dim, at, to);
    if (tr.hit && !tr.startSolid) at = tr.pos.add(tr.normal.scale(LIFT * U));
  }
  return at;
}

/** Cling(point, height): a surface near the point with room for it. */
function cling(dim, point, height) {
  const w = blocksOf(dim);
  for (const dir of [norm(vectorRand()), new Vec3(0, -1, 0)]) {
    const to = point.add(dir.scale(REACH * U));
    if (!w.isLoaded(to.x, to.y, to.z)) continue;
    const tr = Trace.line(dim, point, to);
    if (tr.hit && !tr.startSolid) {
      const at = tr.pos.add(tr.normal.scale(height * U));
      const b = BOUNDS * U;
      const from = tr.pos.add(tr.normal.scale((BOUNDS + 2) * U));
      const room = !Trace.line(dim, from, at).hit && Trace.noCollision(dim, at.x - b, at.y - b, at.z - b, at.x + b, at.y + b, at.z + b);
      if (room && at.y >= w.minY && at.y < w.maxY) return [at, tr.normal];
    }
  }
  return null;
}

/** Somewhere(from, height): not seen by anyone, and far from everyone if it can. */
export function letLoose(dim, by, from) {
  let best = null, bestUp = null;
  let bestScore = -Infinity;
  let at = from;
  for (let i = 0; i < TRIES; i++) {
    at = hop(dim, at);
    const c = cling(dim, at, 64);
    if (!c) continue;
    let seen = false;
    let nearest = Infinity;
    for (const p of playersIn(dim)) {
      if (!alive(p) || isSpectator(p)) continue;
      const e = eye(p);
      nearest = Math.min(nearest, e.distanceTo(c[0]) / U);
      if (!Trace.line(dim, e, c[0], Mask.OPAQUE).hit) seen = true;
    }
    if (!seen && nearest >= FAR) {
      best = c[0];
      bestUp = c[1];
      break;
    }
    const score = nearest - (seen ? 1e6 : 0);
    if (score > bestScore) {
      best = c[0];
      bestUp = c[1];
      bestScore = score;
    }
  }
  if (!best) return null;
  return EvilCrawler.spawn(dim, best, bestUp, Math.random() * 360, { master: by ? by.id : null });
}

/** Evil Crawler (somewhere): turns up somewhere nobody can see (evil_crawler_loose.lua). */
export function useLoose(p) {
  if (EvilCrawler.atLimit()) {
    actionBar(p, EvilCrawler.limitMessage());
    return false;
  }
  const c = letLoose(p.dimension, p, eye(p));
  if (!c) actionBar(p, "Nowhere out of sight to put it.");
  else if (!isCreative(p)) shrinkHand(p);
  return !!c;
}

/** The time an egg item still has (it keeps it when picked up), from its lore. */
export function hatchInOf(item) {
  try {
    for (const line of item.getLore()) {
      const m = /Hatches in (\d+(?:\.\d+)?) s/.exec(line);
      if (m) return parseFloat(m[1]);
    }
  } catch (e) {}
  return undefined;
}

/** Evil Crawler Egg: placed lying flat on what you aim at; glued on a wall or ceiling. */
export function useEgg(p, item) {
  const tr = aim(p);
  if (!tr) return false;
  const n = tr.normal;
  let fwd = look(p);
  fwd = fwd.subtract(n.scale(fwd.dot(n)));
  if (fwd.lengthSqr() < 1e-4) fwd = frameOf(n);
  const at = tr.pos.add(n.scale((HALF_Z + 1) * U));
  const egg = CrawlerEgg.create(p.dimension, at, n, fwd.cross(n), p.id, { hatchIn: hatchInOf(item) });
  if (egg && !isCreative(p)) shrinkHand(p);
  return !!egg;
}
