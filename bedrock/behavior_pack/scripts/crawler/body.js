// CrawlerBody.java (shared.lua + init.lua): the crawler's networked state and how its body gets about -
// sensing the surface it clings to (floors, walls, ceilings), ducking under low ceilings and squeezing
// through gaps, swimming, falling, and moving without passing through anything.
//
// The Lua's ENT is one table spread over init.lua, sv_brain.lua, sv_attack.lua and sv_eggs.lua; here,
// as in the Java mod, it is this class and the ones built on it (brain.js, attack.js, eggs.js,
// crawler.js). Positions are blocks, velocities blocks per second, times seconds of server time.
// The Java "synced data" are plain fields: on Bedrock the limbs are worked out on the server too.

import * as P from "../lib/prof.js";
import { Vec3 } from "../lib/vec.js";
import { U, UP, clamp, lerp, lerpV, norm, ease, turn, anyUp, round } from "../lib/m.js";
import * as Trace from "../lib/trace.js";
import * as S from "../settings.js";
import { Morph, RUNT_LEGS } from "../morph.js";
import { Stomach } from "../api.js";
import * as Debug from "../debug.js";
import { riders, isPlayer } from "../lib/ents.js";
import {
  ACT_NONE, PARTS, TAKEN_GROW, TAKEN_WITS, TAKEN_MAX, GRAVITY, STROKE_PUSH, stroke, BLACK, BLACK_FLESH,
} from "./consts.js";

const STICK_RATE = 8, HOLD_RATE = 10, GRIP = 0.05, REGRIP = 0.2, PROBE_REACH = 2.2, RUSH_SPEED = 250;
const CROUCH_LO = 300, CROUCH_HI = 1000, CROUCH_K = 0.35;
const LEVELS = [1, 0.5, 0.25];
const AHEAD = 1.5, ROOM_PAD = 40, ROOM_MIN = 10, SQUEEZED = 0.35, DUCK_RATE = 12, RISE_RATE = 4;
const FACING_DOT = -0.5, GAP_GRIP = 0.1, GAP_HOLD = 2;
/** Ridden, it only grips surfaces facing up at least this much (floors and walls, not ceilings). */
const RIDDEN_GRIP = -0.3;
/** How fast a ridden crawler turns to face where its rider is facing. */
const RIDE_TURN = 8;
const SWIM_PACE = 0.6, SWIM_PUSH = 9, SWIM_DRAG = 1.6, SWIM_TURN = 5, SURFACE = 8, SINK = -20, SINK_GRAVITY = 0.15;
const WRAP_DEPTHS = [1.15, 1.6];
const DOWN = [], RING = [];
DOWN.push(new Vec3(0, 0, -1));
for (let i = 0; i <= 7; i++) {
  const a = i / 8.0 * Math.PI * 2;
  const h = new Vec3(Math.cos(a), Math.sin(a), 0);
  DOWN.push(norm(h.scale(0.7).subtract(0, 0, 1)));
  DOWN.push(norm(h.scale(1.6).subtract(0, 0, 1)));
  RING.push(h);
}

/** (units per second)^2 in blocks per second, for the Lua's LengthSqr() thresholds. */
export function sq(units) {
  return units * units * U * U;
}

export function world(v, fwd, left, up) {
  return fwd.scale(v.x).add(left.scale(v.y)).add(up.scale(v.z));
}

export class CrawlerBody {
  constructor(entity) {
    this.entity = entity;
    this.id = entity.id;
    this.dimension = entity.dimension;
    this.tickCount = 0;

    // ---- networked state (ENT:SetupDataTables) ----
    this.seed = 0;
    this.mood = 0;
    this.preyId = null;
    this.prey_ = null;
    this.act = ACT_NONE;
    this.actStart = 0;
    this.rageUntil = -1e6;
    this.squeeze = 0;
    this.victim_ = null;
    this.swimming = false;
    this.gorged = 0;
    this.taken = 0;
    this.tamed = false;
    this.stabAt = Vec3.ZERO;
    this.born = 0;
    this.runt = false;
    this.colorOverride = -1;
    this.variant = -1;

    // ---- time ----
    /** CurTime() on the server: seconds of game time, advanced through the sub-steps of a tick. */
    this.now = 0;

    // ---- server body state ----
    /** GetPos(): the point where the legs meet. */
    this.pos = Vec3.ZERO;
    this.bodyUp = UP;
    this.facing = new Vec3(1, 0, 0);
    this.vel = Vec3.ZERO;
    this.falling = false;
    /** Room, BodyHeight, BaseHeight, Gap in Hammer units, like the Lua. */
    this.room = 64;
    this.bodyHeight_ = 64;
    this.baseHeight = 64;
    this.gap = null;
    this.gapAt = 0;
    this.scale = -1;
    this.off = false;
    this.letGoUntil = 0;
    this.spawnUp = null;
    this.master = null;
    this.owner = null;
    this.rideFacing = null;
    this.stillborn = false;
    this.morph = null;
    this.stomach = new Stomach();
    this.puppeting = false;
  }

  isRemoved() {
    try { return !this.entity.isValid; } catch (e) { return true; }
  }

  // ---- accessors (GetX / SetX) ----
  getSeed() { return this.seed; }
  setSeed(v) { this.seed = v; }
  getMood() { return this.mood; }
  setMood(v) { this.mood = v; }
  getAct() { return this.act; }
  setAct(v) { this.act = v; }
  getActStart() { return this.actStart; }
  setActStart(t) { this.actStart = t; }
  getRageUntil() { return this.rageUntil; }
  setRageUntil(t) { this.rageUntil = t; }
  getSqueeze() { return this.squeeze; }
  setSqueeze(v) { this.squeeze = v; }
  isSwimmingNow() { return this.swimming; }
  setSwimmingNow(v) { this.swimming = v; }
  getGorged() { return this.gorged; }
  setGorged(v) { this.gorged = v; this.dirtySave = true; }
  getTaken() { return this.taken; }
  setTaken(v) { this.taken = v; this.dirtySave = true; }
  getBorn() { return this.born; }
  setBorn(v) { this.born = v; this.dirtySave = true; }
  getRunt() { return this.runt; }
  setRunt(v) { this.runt = v; }
  getColorOverride() { return this.colorOverride; }
  setColorOverride(rgb) { this.colorOverride = rgb; this.dirtySave = true; }
  getVariant() { return this.variant; }
  setVariant(v) { this.variant = v; this.dirtySave = true; }

  /** The flesh colour it's drawn in: a dye or /crawler paint first, then the black variant, then the setting. */
  fleshColor() {
    const c = this.getColorOverride();
    if (c >= 0) return c;
    if (this.getVariant() === BLACK) return BLACK_FLESH;
    return S.color("flesh_color");
  }

  getPrey() {
    const p = this.prey_;
    if (!p) return null;
    if (typeof p.isRemoved === "function" ? p.isRemoved() : !p.isValid) {
      this.prey_ = null;
      return null;
    }
    return p;
  }

  setPrey(e) {
    this.prey_ = e || null;
  }

  getVictim() {
    const v = this.victim_;
    if (!v) return null;
    if (typeof v.isRemoved === "function" ? v.isRemoved() : !v.isValid) return null;
    return v;
  }

  setVictim(e) {
    this.victim_ = e || null;
  }

  isTamed() {
    return this.tamed;
  }

  setTamed(v) {
    this.tamed = v;
    this.dirtySave = true;
  }

  /** The player riding it (only a tamed crawler can be ridden), or null. */
  rider() {
    if (!this.tamed) return null;
    const r = riders(this.entity);
    for (const e of r) if (isPlayer(e)) return e;
    return null;
  }

  getStabAt() {
    return this.stabAt;
  }

  setStabAt(at) {
    this.stabAt = at;
  }

  /** ENT:LegShare() */
  legShare() {
    return this.getRunt() ? RUNT_LEGS : 1;
  }

  /** ENT:Inside() */
  inside() {
    return this.getTaken() / PARTS.length;
  }

  /** ENT:Size() */
  size() {
    const grow = 1 + S.get("grow") * this.getGorged() / PARTS.length + TAKEN_GROW * this.inside();
    return this.birth() * Math.min(grow, S.get("grow_max"));
  }

  /** ENT:Birth() */
  birth() {
    const born = this.getBorn();
    return born > 0 ? born : 1;
  }

  /** ENT:Wits() */
  wits() {
    return 1 + TAKEN_WITS * Math.min(this.inside(), TAKEN_MAX);
  }

  bodyPos() {
    return this.pos;
  }

  bodyHeight() {
    return this.bodyHeight_;
  }

  /** The radius shots and blows land within (ShotHits: BodyHeight * 0.9), in blocks. */
  hitRadius() {
    return this.bodyHeight_ * 0.9 * U;
  }

  /** ENT:Trace(from, to, mask): blocks only. */
  trace(from, to, mask) {
    return Trace.line(this.dimension, from, to, mask);
  }

  /** ENT:Resize() */
  resize() {
    const size = this.size();
    if (size === this.scale) return;
    this.scale = size;
    this.bodyHeight_ = this.baseHeight * size;
    this.refreshDimensions();
  }

  /** Overridden by EvilCrawler: the hit box follows the size. */
  refreshDimensions() {}

  /** ENT:SenseSurface(pos, fwd, left, up, move) -> [normal, point, grip] or null when nothing grips. */
  senseSurface(p, fwd, left, up, move) {
    const h = this.bodyHeight_;
    const reach = h * PROBE_REACH;
    const acc = [0, 0, 0, 0, 0, 0, 0];
    const debug = S.on("debug_probes") || S.on("debug");
    const ridden = this.rider() !== null;
    const probe = (from, dir, len, weight) => {
      const tr = this.trace(from, from.add(dir.scale(len * U)));
      if (!tr.hit || tr.startSolid || tr.noDraw) return false;
      if (tr.isSwinging()) return false;
      if (ridden && tr.normal.y < RIDDEN_GRIP) return false;
      if (debug) Debug.probe(this, from, tr.pos);
      const near = 1 - Math.min(1, tr.pos.distanceTo(p) / (reach * U));
      let w = weight * near * near;
      if (this.gap && tr.normal.dot(this.gap) < FACING_DOT) w *= GAP_GRIP;
      acc[0] += tr.normal.x * w;
      acc[1] += tr.normal.y * w;
      acc[2] += tr.normal.z * w;
      acc[3] += tr.pos.x * w;
      acc[4] += tr.pos.y * w;
      acc[5] += tr.pos.z * w;
      acc[6] += w;
      return true;
    };
    let downHits = 0;
    for (const d of DOWN) {
      if (probe(p, world(d, fwd, left, up), reach, 1)) downHits++;
    }
    for (const d of RING) {
      const dir = world(d, fwd, left, up);
      probe(p, dir, h * 1.5, Math.max(0.25, dir.dot(move)));
    }
    if (downHits < DOWN.length * 0.6) {
      for (const depth of WRAP_DEPTHS) {
        const below = p.subtract(up.scale(h * depth * U));
        for (const d of RING) {
          const dir = world(d, fwd, left, up);
          probe(below.add(dir.scale(h * 1.3 * U)), dir.scale(-1), h * 1.3, Math.max(0.3, dir.dot(move)));
        }
      }
    }
    if (acc[6] <= 0) return null;
    return [norm(new Vec3(acc[0], acc[1], acc[2])), new Vec3(acc[3], acc[4], acc[5]).scale(1 / acc[6]), acc[6]];
  }

  /** ENT:Headroom(pos, up, height, dir) -> [room (units), gap dir or null] */
  headroom(p, up, height, dir) {
    const h = this.bodyHeight_;
    const floor = p.subtract(up.scale(height * U));
    const squeeze = S.on("squeeze");
    let room = Infinity, ceiling = h + ROOM_PAD;
    if (squeeze) {
      const tr = this.trace(floor.add(up.scale(U)), floor.add(up.scale(ceiling * U)));
      if (tr.hit && !tr.startSolid) {
        ceiling = tr.pos.subtract(floor).dot(up) / U;
        room = Math.max(ceiling * 0.5, ceiling - ROOM_PAD);
      }
    }
    if (!dir) return [room, null];
    for (let i = 0; i < LEVELS.length; i++) {
      const k = LEVELS[i];
      if (i > 0 && !squeeze) break;
      const from = floor.add(up.scale(h * k * U));
      if (h * k < ceiling) {
        const tr = this.trace(from, from.add(dir.scale(h * AHEAD * U)));
        if (i === 0 && tr.hit && !tr.startSolid) this.bash(tr, tr.pos);
        if (!tr.hit) return [i > 0 ? Math.min(room, h * k) : room, dir];
      }
    }
    return [room, null];
  }

  /** ENT:Wet(at) */
  wet(at) {
    return Trace.wet(this.dimension, at);
  }

  /** ENT:SafeMove(from, to) */
  safeMove(from, to) {
    const tr = this.trace(from, to);
    if (!tr.hit) return to;
    this.bash(tr, tr.pos);
    if (tr.startSolid) return from;
    this.vel = this.vel.subtract(tr.normal.scale(Math.min(0, this.vel.dot(tr.normal))));
    return tr.pos.add(tr.normal.scale(U));
  }

  /** ENT:Crawl(dt) */
  crawl(dt) {
    const h = this.bodyHeight_;
    let p = this.pos;
    let up = this.bodyUp, fwd = this.facing;
    const move = this.vel.lengthSqr() > sq(10) ? norm(this.vel) : fwd;
    let t0 = P.start();
    const sensed = this.senseSurface(p, fwd, up.cross(fwd), up, move);
    P.stop("body.sense", t0);
    const normal = sensed === null ? Vec3.ZERO : sensed[0];
    const anchor = sensed === null ? Vec3.ZERO : sensed[1];
    const grip = sensed === null ? 0 : sensed[2];

    const loose = grip < (this.falling ? REGRIP : GRIP);
    let held = this.now < this.letGoUntil;
    this.falling = loose || held;
    const wet = this.wet(p);

    let target = null, topSpeed = 0, accel = 0;
    if (!this.falling || (wet && !held)) {
      t0 = P.start();
      const s = this.steer();
      P.stop("brain.steer", t0);
      target = s[0];
      topSpeed = s[1];
      accel = s[2];
    }
    if (!held && this.now < this.letGoUntil) {
      held = true;
      this.falling = true;
    }
    const swimming = this.isSwimmingNow();
    const swim = wet && !held && (loose || (target === null && swimming)
      || (target !== null && this.wet(target) && (swimming || target.subtract(p).dot(up) > h * 0.5 * U)));
    this.setSwimmingNow(swim);

    const speed = this.vel.length() / U;
    const rush = Math.max(1, speed / RUSH_SPEED);
    const crouch = clamp((speed - CROUCH_LO) / (CROUCH_HI - CROUCH_LO), 0, 1) * CROUCH_K;

    if (swim) {
      this.falling = false;
      this.gap = null;
      const u = stroke(this.getSeed(), this.now)[1];
      const push = target !== null && u < STROKE_PUSH;
      let want = new Vec3(0, SINK * U, 0);
      if (target !== null) {
        const to = target.subtract(p);
        want = push ? norm(to).scale(topSpeed * SWIM_PACE * clamp((to.length() / U - 24) / (h * 1.5), 0, 1)) : Vec3.ZERO;
      }
      this.vel = lerpV(ease(dt, push ? SWIM_PUSH : SWIM_DRAG), this.vel, want);
      let step = p.add(this.vel.scale(dt));
      if (this.vel.y > 0 && !this.wet(step.add(0, SURFACE * U, 0))) {
        this.vel = new Vec3(this.vel.x, 0, this.vel.z);
        step = p.add(this.vel.scale(dt));
      }
      p = this.safeMove(p, step);
      if (this.vel.lengthSqr() > sq(20)) fwd = norm(lerpV(ease(dt, SWIM_TURN), fwd, norm(this.vel)));
      up = up.subtract(fwd.scale(up.dot(fwd)));
      if (up.lengthSqr() < 1e-4) up = anyUp(fwd);
      up = norm(up);
    } else if (!this.falling) {
      const t = turn(up, fwd, normal, ease(dt, STICK_RATE * rush));
      up = t[0];
      fwd = t[1];

      let wish = Vec3.ZERO;
      if (target !== null) {
        const to = target.subtract(p);
        let flat = to.subtract(up.scale(to.dot(up)));
        let along = flat.length() / U;
        if (this.puppeting && along < to.length() / U * 0.3) {
          flat = fwd;
          along = h * 3;
        }
        wish = norm(flat).scale(topSpeed * clamp((along - 24) / (h * 1.5), 0, 1));
      }

      const height = p.subtract(anchor).dot(normal) / U;
      const dir = wish.lengthSqr() > sq(1) ? norm(wish) : null;
      t0 = P.start();
      const hr = this.headroom(p, normal, height, dir);
      P.stop("body.headroom", t0);
      let rm = hr[0];
      if (dir !== null) {
        this.gap = hr[1];
        this.gapAt = this.now;
      } else if (this.now - this.gapAt > GAP_HOLD) {
        this.gap = null;
      }
      rm = clamp(rm, ROOM_MIN, h);
      this.room = lerp(ease(dt, rm < this.room ? DUCK_RATE : RISE_RATE), this.room, rm);
      const squeeze = round(1 - this.room / h, 2);
      if (squeeze !== this.getSqueeze()) this.setSqueeze(squeeze);
      wish = wish.scale(Math.max(SQUEEZED, Math.min(1, this.room / this.baseHeight)));

      this.vel = lerpV(ease(dt, accel), this.vel, wish);
      this.vel = this.vel.subtract(up.scale(this.vel.dot(up)));

      const err = Math.min(h * (1 - crouch), this.room) - height;
      p = this.safeMove(p, p.add(this.vel.scale(dt)).add(normal.scale(err * U * ease(dt, HOLD_RATE * rush))));
    } else {
      this.gap = null;
      const t = turn(up, fwd, UP, ease(dt, 3));
      up = t[0];
      fwd = t[1];
      this.vel = this.vel.subtract(0, GRAVITY * U * (wet ? SINK_GRAVITY : 1) * dt, 0);
      if (wet) this.vel = this.vel.scale(Math.exp(-dt * SWIM_DRAG));
      const want = p.add(this.vel.scale(dt));
      p = this.safeMove(p, want);
      if (!p.equals(want)) this.vel = this.vel.scale(Math.exp(-dt * 6));
    }

    if (!this.falling && !swim && this.rideFacing !== null) {
      // ridden: it faces the way its rider is facing, whichever way it's going (it can strafe)
      fwd = lerpV(ease(dt, RIDE_TURN), fwd, this.rideFacing);
    } else if (!this.falling && !swim && this.vel.lengthSqr() > sq(10)) {
      fwd = lerpV(ease(dt, 6 * rush), fwd, norm(this.vel));
    }
    fwd = fwd.subtract(up.scale(fwd.dot(up)));
    if (fwd.lengthSqr() < 1e-4) fwd = anyUp(up);
    fwd = norm(fwd);

    this.bodyUp = up;
    this.facing = fwd;
    this.pos = p;
  }

  /** ent.Master: the player who spawned it (puppet mode follows their aim; its eggs are theirs). */
  setMaster(p) {
    this.master = p ? p.id : null;
  }

  isServer() {
    return true;
  }
}

export { Morph };
