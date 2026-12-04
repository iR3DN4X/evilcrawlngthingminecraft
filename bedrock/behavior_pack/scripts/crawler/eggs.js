// CrawlerEggs.java (sv_eggs.lua): a crawler that has finished eating a body plants one egg somewhere
// secluded - a spot nobody is looking at, closed in around it, ideally a corner under a roof, hidden
// from the open map. Laying uses the meal up, so it has to finish another body before it can lay again.

import { Vec3 } from "../lib/vec.js";
import { U, UP, norm, rotate, rand, vectorRand } from "../lib/m.js";
import * as Trace from "../lib/trace.js";
import * as S from "../settings.js";
import * as Effects from "../effects.js";
import { S as SND } from "../effects.js";
import * as Debug from "../debug.js";
import { CrawlerAttack } from "./attack.js";
import { ACT_NONE } from "./consts.js";
import { godMode } from "./who.js";
import { playersIn, alive, isSpectator, eye } from "../lib/ents.js";
import { sq } from "./body.js";

export const EGG_THICK = 32, EGG_LONG = 18, EGG_WIDE = 18, EGG_REST = 15.9, EGG_SINK = 1.5, WALL_GAP = 0.5;
const SUPPORT_REACH = 10;
const FIT_TRIES = 12;
const EGG_REACH = 56, EGG_SCAN = 1.5, EGG_LAY_RANGE = 80;
const NEST_MIN = 160, NEST_RANGE = 1600;
const NEST_TRIES = 16;
const NEST_GAP = 1.5, NEST_HOLD = 25, NEST_PACE = 0.8;
const EGG_OPEN = EGG_THICK, OPEN_REACH = EGG_OPEN + 24, EGG_ROOF = 160, ROOF_REACH = EGG_ROOF + 40;
const SHELL_RAYS = 20;
const SHELL_NEAR = 192, SHELL_FAR = 1024, CORNER_REACH = 112, VIEW_RANGE = 1200, SECLUDED = 0.25, EDGE_SCORE = 0.8;
const W_SHELL = 0.35, W_CLOSE = 0.15, W_CORNER = 0.3, W_ROOF = 0.2, EXPOSED = 0.3;
const SHELL = [];
{
  const golden = Math.PI * (3 - Math.sqrt(5));
  for (let i = 0; i < SHELL_RAYS; i++) {
    const z = 0.08 + 0.92 * (i + 0.5) / SHELL_RAYS;
    const r = Math.sqrt(1 - z * z);
    const a = golden * i;
    SHELL.push([Math.cos(a) * r, Math.sin(a) * r, z]);
  }
}
const DIRS = [new Vec3(0, -1, 0), new Vec3(0, 1, 0), new Vec3(1, 0, 0), new Vec3(-1, 0, 0), new Vec3(0, 0, 1), new Vec3(0, 0, -1)];

function walking(s) {
  return s === "roam" || s === "search" || s === "track" || s === "listen" || s === "scavenge";
}

function debug() {
  return S.on("debug");
}

/** Frame(normal): two directions lying in the face. */
export function frame(normal) {
  let side = normal.cross(UP);
  if (side.lengthSqr() < 1e-4) side = normal.cross(new Vec3(1, 0, 0));
  side = norm(side);
  return [side, normal.cross(side)];
}

export function frameOf(normal) {
  return frame(normal)[0];
}

function num(v) {
  return Number.isNaN(v) ? "-" : v.toFixed(2);
}

/** Every number a verdict is made of (Measure(at, normal)). */
class Measure {
  constructor() {
    this.normal = null;
    this.at = null;
    this.fit = null;
    this.rays = [];
    this.open = 0;
    this.shell = 0;
    this.close = 0;
    this.corner = 0;
    this.openview = 0;
    this.roof = -2;
    this.shelter = 0;
    this.exposure = 0;
    this.seclusion = NaN;
    this.walls = 0;
    this.clear = null;
    this.edge = null;
    this.fits = null;
    this.unseen = null;
    this.covered = null;
    this.secluded = null;
    this.ok = false;
    this.score = 0;
  }
}

export function verdict(r) {
  r.ok = r.clear === true && r.edge === true && r.fits === true && r.unseen === true && r.secluded === true;
  r.score = !Number.isNaN(r.seclusion) ? r.seclusion : r.unseen === false ? -0.5 : -1;
  return r.ok;
}

function why(r) {
  const out = [];
  if (r.clear !== true) out.push("open");
  if (r.edge === false) out.push("edge");
  if (r.fits === false) out.push("fit");
  if (r.unseen === false) out.push("watched");
  if (!Number.isNaN(r.seclusion) && r.secluded !== true) out.push("exposed");
  return out.length ? out.join(",") : "none";
}

/**
 * The nest check on its own (Java runs it on an unadded probe crawler for wild eggs): measure(at, normal)
 * against a dimension, without a crawler.
 */
export class NestCheck {
  constructor(dimension) {
    this.dimension = dimension;
  }

  brush(from, to) {
    return Trace.line(this.dimension, from, to);
  }

  /** FitAngle(at, normal): a turn of the egg lying flat on the face that stays out of the walls. */
  fitAngle(at, normal) {
    const along = frame(normal)[0];
    const turn = rand(0, 360);
    for (let i = 1; i <= FIT_TRIES; i++) {
      const a = (turn + (i - 1) * (180.0 / FIT_TRIES)) * Math.PI / 180;
      const fwd = norm(rotate(along, normal, a));
      const right = norm(fwd.cross(normal));
      let clr = true;
      for (const d of [fwd.scale(EGG_LONG * U), fwd.scale(-EGG_LONG * U), right.scale(EGG_WIDE * U), right.scale(-EGG_WIDE * U)]) {
        const tr = this.brush(at, at.add(d));
        if (tr.hit || tr.startSolid) {
          clr = false;
          break;
        }
        const rim = at.add(d.scale(0.6));
        const under = this.brush(rim, rim.subtract(normal.scale((EGG_REST + SUPPORT_REACH) * U)));
        if (!under.hit || under.startSolid) {
          clr = false;
          break;
        }
      }
      if (clr) return fwd;
    }
    return null;
  }

  /** Watched(spot): a living player near enough to notice it can see it (creative ones don't count). */
  watched(spot) {
    for (const ply of playersIn(this.dimension)) {
      if (alive(ply) && !isSpectator(ply) && !godMode(ply)) {
        const e = eye(ply);
        if (e.distanceToSqr(spot) < sq(VIEW_RANGE) && !this.brush(e, spot).hit) return true;
      }
    }
    return false;
  }

  measure(at, normal) {
    const r = new Measure();
    r.normal = normal;
    let from = at.add(normal.scale(2 * U));
    const front = this.brush(from, from.add(normal.scale(OPEN_REACH * U)));
    r.open = front.startSolid ? 0 : front.fraction * OPEN_REACH;
    r.clear = r.open >= EGG_OPEN;
    r.at = at;
    if (!r.clear) return r;

    const [side, other] = frame(normal);
    const dirs = [side, other, side.scale(-1), other.scale(-1)];
    const dist = [null, null, null, null];
    for (let i = 0; i < 4; i++) {
      const tr = this.brush(from, from.add(dirs[i].scale(CORNER_REACH * U)));
      dist[i] = tr.hit && !tr.startSolid ? tr.fraction * CORNER_REACH : null;
    }
    let snug = at;
    for (let axis = 0; axis < 2; axis++) {
      const a = dist[axis], b = dist[axis + 2];
      const i = a !== null && (b === null || a <= b) ? axis : b !== null ? axis + 2 : -1;
      if (i >= 0) {
        const shift = dist[i] - EGG_LONG - WALL_GAP;
        if (shift > 0) snug = snug.add(dirs[i].scale(shift * U));
      }
    }
    if (normal.y < 0.7) snug = snug.subtract(normal.scale(EGG_SINK * U));
    r.at = snug;
    from = snug.add(normal.scale(2 * U));

    let walls = 0;
    for (const d of dist) if (d !== null) walls++;
    const corner = (dist[0] !== null || dist[2] !== null) && (dist[1] !== null || dist[3] !== null);
    r.walls = walls;
    r.edge = walls > 0;
    r.corner = corner ? 1 : r.edge ? EDGE_SCORE : 0;
    if (!r.edge) return r;

    r.fit = this.fitAngle(snug, normal);
    r.fits = r.fit !== null;
    if (!r.fits) return r;

    r.unseen = !this.watched(from);
    if (!r.unseen) return r;

    let nearN = 0, far = 0, sum = 0;
    for (const d of SHELL) {
      const dir = side.scale(d[0]).add(other.scale(d[1])).add(normal.scale(d[2]));
      const tr = this.brush(from, from.add(dir.scale(SHELL_FAR * U)));
      let dd = tr.startSolid ? 0 : tr.fraction * SHELL_FAR;
      if (!tr.hit) {
        far++;
        dd = SHELL_FAR;
      } else if (dd <= SHELL_NEAR) {
        nearN++;
        r.rays.push(tr.pos);
      }
      sum += dd;
    }
    r.shell = nearN / SHELL.length;
    r.close = 1 - sum / SHELL.length / SHELL_FAR;
    r.openview = far / SHELL.length;

    const roof = this.brush(from, from.add(0, ROOF_REACH * U, 0));
    r.roof = roof.hit && !roof.startSolid ? roof.fraction * ROOF_REACH : -1;
    r.covered = r.roof >= 0 && r.roof <= EGG_ROOF;
    r.shelter = W_SHELL * r.shell + W_CLOSE * r.close + W_CORNER * r.corner + W_ROOF * (r.covered ? 1 : 0);
    // There is no navmesh to count walkways on: the open view out of the shell stands in for it.
    r.exposure = r.openview;
    r.seclusion = r.shelter * (1 - EXPOSED * r.exposure);
    r.secluded = r.seclusion >= SECLUDED;
    return r;
  }
}

export class CrawlerEggs extends CrawlerAttack {
  constructor(entity) {
    super(entity);
    this.eggGoalPos = null;
    this.eggGoalNormal = null;
    this.eggGoalExpires = 0;
    this.nextNest = 0;
    this.nextEgg = 0;
    this.nestMisses = 0;
    this.eggNote = null;
    this.nest = new NestCheck(this.dimension);
  }

  brush(from, to) {
    return Trace.line(this.dimension, from, to);
  }

  measure(at, normal) {
    return this.nest.measure(at, normal);
  }

  report(r, dist) {
    const ok = verdict(r);
    Debug.say(this, `probe d=${Math.floor(dist)} open=${Math.floor(r.open)} (need >=${EGG_OPEN}) walls=${r.walls}/4 fit=${r.fits === null ? "-" : r.fits ? "yes" : "no"} watched=${r.unseen === null ? "-" : r.unseen ? "no" : "YES"} | shell=${num(r.shell)} close=${num(r.close)} corner=${num(r.corner)} roof=${r.roof === -2 ? "-" : r.roof >= 0 ? Math.floor(r.roof) : "none"} shelter=${num(r.shelter)} | openview=${num(r.openview)} -> seclusion=${num(r.seclusion)} (need >=${SECLUDED.toFixed(2)}) -> ${ok ? "PASS" : "FAIL"}${ok ? "" : " on " + why(r)}`);
  }

  drawProbe(r) {
    verdict(r);
    const c = r.ok ? [0, 1, 0.55] : [1, 0.35, 0.35];
    for (let i = 0; i < 4; i++) Effects.dust(this.dimension, r.at.add((Math.random() - 0.5) * 0.1, (Math.random() - 0.5) * 0.1, (Math.random() - 0.5) * 0.1), c[0], c[1], c[2], 1);
  }

  /** ENT:EggPlantable(at, normal): measured again on arrival. */
  eggPlantable(at, normal) {
    const r = this.measure(at, normal);
    if (debug()) this.report(r, this.pos.distanceTo(at) / U);
    return [verdict(r), r];
  }

  /** ENT:EggSpot(): a secluded face right by the body. */
  eggSpot() {
    const p = this.pos;
    const h = this.bodyHeight_;
    const reach = EGG_REACH + h;
    const probes = [];
    const lens = [];
    for (const d of DIRS) {
      probes.push([p, d]);
      lens.push(reach);
    }
    const up = this.bodyUp;
    const feet = this.brush(p, p.subtract(up.scale(reach * U)));
    if (feet.hit && !feet.startSolid) {
      const low = feet.pos.add(feet.normal.scale(EGG_REST * U));
      const [side, other] = frame(feet.normal);
      for (const d of [side, other, side.scale(-1), other.scale(-1), norm(side.add(other)), norm(side.subtract(other)),
        norm(other.subtract(side)), norm(side.scale(-1).subtract(other))]) {
        probes.push([low, d]);
        lens.push(EGG_REACH + EGG_LONG);
      }
    }
    for (let i = 0; i < probes.length; i++) {
      const [from, dir] = probes[i];
      const tr = this.brush(from, from.add(dir.scale(lens[i] * U)));
      if (tr.hit && !tr.startSolid) {
        const normal = tr.normal;
        const at = tr.pos.add(normal.scale(EGG_REST * U));
        const r = this.measure(at, normal);
        if (verdict(r)) {
          if (debug()) {
            this.report(r, p.distanceTo(at) / U);
            this.drawProbe(r);
          }
          return [r.at, normal];
        }
        if (debug()) {
          this.report(r, p.distanceTo(at) / U);
          this.drawProbe(r);
        }
      }
    }
    return null;
  }

  /** ENT:EggNest(): a secluded face out in the map that it can see, to walk to. */
  eggNest() {
    const from = this.pos.add(this.bodyUp.scale(8 * U));
    let bestR = null;
    let faces = 0;
    for (let i = 0; i < NEST_TRIES; i++) {
      let dir = norm(vectorRand());
      dir = new Vec3(dir.x, dir.y * 0.7, dir.z);
      const dist = rand(NEST_MIN, NEST_RANGE);
      const tr = this.brush(from, from.add(norm(dir).scale(dist * U)));
      if (tr.hit && !tr.startSolid) {
        faces++;
        const normal = tr.normal;
        const at = tr.pos.add(normal.scale(EGG_REST * U));
        const lookTr = this.brush(from, at.add(normal.scale(3 * U)));
        if (!lookTr.hit) {
          const r = this.measure(at, normal);
          if (verdict(r)) {
            if (debug()) {
              this.report(r, from.distanceTo(at) / U);
              this.drawProbe(r);
            }
            return [r.at, normal];
          }
          if (debug()) {
            this.report(r, from.distanceTo(at) / U);
            this.drawProbe(r);
          }
          if (bestR === null || r.score > bestR.score) bestR = r;
        }
      }
    }
    if (debug()) Debug.say(this, `search: ${NEST_TRIES} probes, ${faces} world faces, best ${(bestR ? bestR.score : 0).toFixed(2)}`);
    return null;
  }

  /** ENT:EggSeek(now): walks to a nest it chose, or picks a new one now and then. */
  eggSeek(now) {
    if (S.get("eggs") <= 0 || !this.eggReady) {
      this.eggGoalPos = null;
      return false;
    }
    let hold = null;
    if (this.getAct() !== ACT_NONE) hold = "mid-action";
    else if (this.isTamed()) hold = "tamed";
    else if (!walking(this.state)) hold = "in " + this.state;
    if (hold) {
      if (debug() && hold !== this.eggNote) {
        this.eggNote = hold;
        Debug.say(this, "ready, but holding off: " + hold);
      }
      return false;
    }
    this.eggNote = null;

    if (this.eggGoalPos) {
      const d = this.pos.distanceTo(this.eggGoalPos) / U;
      if (d < EGG_LAY_RANGE + this.bodyHeight_) {
        if (debug()) Debug.say(this, `arrived at nest d=${Math.floor(d)}, planting`);
        this.layAt(this.eggGoalPos, this.eggGoalNormal);
        this.eggGoalPos = null;
        return false;
      } else if (now > this.eggGoalExpires) {
        if (debug()) Debug.say(this, `giving up on nest after ${NEST_HOLD}s at d=${Math.floor(d)}`);
        this.eggGoalPos = null;
      }
    }
    if (!this.eggGoalPos) {
      if (now < this.nextNest) return false;
      const nest = this.eggNest();
      if (!nest) {
        const misses = Math.min(this.nestMisses + 1, 6);
        this.nestMisses = misses;
        this.nextNest = now + NEST_GAP * Math.pow(2, misses);
        if (debug()) Debug.say(this, `no nest anywhere, backing off ${Math.floor(NEST_GAP * Math.pow(2, misses))}s (${misses} misses)`);
        return false;
      }
      this.nestMisses = 0;
      this.nextNest = now + NEST_GAP;
      this.eggGoalPos = nest[0];
      this.eggGoalNormal = nest[1];
      this.eggGoalExpires = now + NEST_HOLD;
      if (debug()) Debug.say(this, `nest chosen d=${Math.floor(this.pos.distanceTo(this.eggGoalPos) / U)}, walking to it`);
    }
    this.still = false;
    this.pace = NEST_PACE;
    this.goal = this.eggGoalPos;
    return true;
  }

  /** ENT:LayAt(at, normal) */
  layAt(at, normal) {
    if (this.eggsFull(this.dimension)) {
      if (debug()) Debug.say(this, "at the cap, not laying");
      return false;
    }
    const pl = this.eggPlantable(at, normal);
    if (!pl[0]) {
      if (debug()) Debug.say(this, "refused at the last check");
      return false;
    }
    const r = pl[1];
    const egg = this.newEgg(r.at, normal, r.fit, this.master);
    if (!egg) return false;
    this.eggReady = false;
    this.dirtySave = true;
    Effects.sound(this, SND.SLIME_SQUISH, 65, rand(90, 105));
    if (debug()) Debug.say(this, "egg planted");
    return true;
  }

  /** ENT:LayEgg() */
  layEgg() {
    const spot = this.eggSpot();
    if (!spot) return false;
    return this.layAt(spot[0], spot[1]);
  }

  /** ENT:EggCheck(now): only while it's walking about. */
  eggCheck(now) {
    if (S.get("eggs") <= 0 || !this.eggReady) return;
    if (now < this.nextEgg) return;
    this.nextEgg = now + EGG_SCAN;
    if (this.getAct() !== ACT_NONE) return;
    if (this.isTamed()) return;
    if (!walking(this.state)) return;
    this.layEgg();
  }
}
