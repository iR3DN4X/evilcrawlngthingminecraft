// Flesh.Tube for Bedrock: one parked `evilcrawler:limb` entity per tube (a leg, a belly strand, a mouth
// tip), drawn by the resource pack from its 32 properties.
//
// A tube is sent as K = 15 points along it (a Catmull-Rom curve through the Java tube's points, as
// Flesh.tube itself subdivides), a radius at each point, and how it looks (look.js: a baked skin and an
// overlay tint for each half). Points are relative to the entity's own position, packed two 12-bit
// numbers to an int property (exact in Molang's float), in a range R (5 cm steps, up to 204 blocks) sent
// along with them; radii are packed three 8-bit numbers to a property, in R / 4.
//
//   evilcrawler:p0..p22  45 coordinates + R          evilcrawler:w0..w4  15 radii
//   evilcrawler:c0       skin                        evilcrawler:c1, c2  overlay tints (upper, lower half)
//   evilcrawler:c3       version: bumped with every send, so the client reads one property a frame
//
// The entity is NEVER moved: ArachnoMod's Bedrock port found that an entity's new position and its new
// properties reach the client a frame apart, so a moving leg entity blinks. As there, a re-park spawns
// replacement entities at the body and keeps the old ones a few ticks, still drawing the live pose.

import { LIMB_TYPE, valid } from "./lib/ents.js";
import { clamp, catmullRom } from "./lib/m.js";
import * as P from "./lib/prof.js";

export const K = 15;
const SLOTS = K * 3 + 1;
const R_STEP = 0.05;
const R_MAX = 4095 * R_STEP;
const FORCE_REPARK = 24;
const QUIET_REPARK = 12;
const QUIET_SPEED = 0.05;
const RETIRE_TICKS = 4;
// Bedrock: a tube that moved less than this since it was last sent is left as it is (an idle crawler's
// legs stir by a hair; each property sent is a native call and network traffic)
const DEAD_FRAC = 0.002, DEAD_MIN = 0.008;

function resampleK(pts) {
  const n = pts.length;
  if (n === K) return pts;
  const out = new Array(K);
  for (let i = 0; i < K; i++) {
    const u = i / (K - 1) * (n - 1);
    const seg = Math.min(Math.floor(u), n - 2);
    out[i] = catmullRom(pts[Math.max(seg - 1, 0)], pts[seg], pts[seg + 1], pts[Math.min(seg + 2, n - 1)], u - seg);
  }
  return out;
}

export class TubeSet {
  constructor(dimension) {
    this.dimension = dimension;
    this.anchor = null;
    this.live = new Map();      // key -> entity
    this.retiring = [];         // { entity, key, anchor, ticksLeft }
    this.written = new Map();   // entity id -> { prop: value }
    this.sent = new Map();      // entity id -> the pose last sent
    this.frame = new Map();     // key -> encoded props this tick
    this.drawn = new Set();
    this.spawnError = null;
  }

  begin(body, vel) {
    this.body = body;
    this.drawn.clear();
    this.frame.clear();
    if (!this.anchor) {
      this.anchor = body;
      return;
    }
    const d = this.anchor.distanceTo(body);
    const quiet = vel && vel.length() < QUIET_SPEED;
    if (d > FORCE_REPARK || (quiet && d > QUIET_REPARK)) this.repark(body);
  }

  repark(body) {
    for (const [key, entity] of this.live) {
      if (valid(entity)) this.retiring.push({ entity, key, anchor: this.anchor, ticksLeft: RETIRE_TICKS });
    }
    this.live = new Map();
    this.anchor = body;
  }

  entity(key) {
    const e = this.live.get(key);
    if (valid(e)) return e;
    try {
      const a = this.anchor;
      const n = this.dimension.spawnEntity(LIMB_TYPE, { x: a.x, y: a.y, z: a.z });
      try { n.setRotation({ x: 0, y: 0 }); } catch (err) {}
      this.live.set(key, n);
      return n;
    } catch (err) {
      this.spawnError = String(err);
      return null;
    }
  }

  /** Flesh.tube(pts, radiusAt(f) in Hammer units, look { skin, o1, o2 } from look.js) */
  draw(key, pts, radiusAt, look, again = false) {
    if (!pts || pts.length < 2 || pts.some((p) => !p)) return;
    const q = resampleK(pts);
    const radii = new Array(K);
    let rmax = 0;
    for (let i = 0; i < K; i++) {
      radii[i] = Math.max(0, radiusAt(i / (K - 1))) / 40;
      if (radii[i] > rmax) rmax = radii[i];
    }
    // the range the points (and the radii, sent in R / 4) need, around this anchor
    const a = this.anchor;
    let m = rmax * 4;
    for (const p of q) m = Math.max(m, Math.abs(p.x - a.x), Math.abs(p.y - a.y), Math.abs(p.z - a.z));
    if (m * 1.001 + 0.01 > R_MAX) {
      if (again) return;
      this.repark(this.body);
      return this.draw(key, pts, radiusAt, look, true);
    }
    this.drawn.add(key);
    const lk = { skin: look.skin | 0, o1: look.o1 | 0, o2: look.o2 | 0 };
    this.frame.set(key, { q, radii, look: lk });
    const t0 = P.start();
    const e = this.entity(key);
    if (e) this.write(e, a, q, radii, lk);
    P.stop("tubes.write", t0);
  }

  /** Called after the tick's draws: tubes not drawn this tick go, retirees keep the live pose. */
  end() {
    for (const [key, e] of [...this.live]) {
      if (!this.drawn.has(key)) {
        this.discard(e);
        this.live.delete(key);
      }
    }
    this.retiring = this.retiring.filter((r) => {
      if (r.ticksLeft-- <= 0 || !valid(r.entity)) {
        this.discard(r.entity);
        return false;
      }
      const f = this.frame.get(r.key);
      if (f) this.write(r.entity, r.anchor, f.q, f.radii, f.look);
      return true;
    });
  }

  write(e, a, q, radii, look) {
    this.changed = false;
    let m = 0;
    for (let i = 0; i < K; i++) m = Math.max(m, radii[i] * 4);
    for (const p of q) m = Math.max(m, Math.abs(p.x - a.x), Math.abs(p.y - a.y), Math.abs(p.z - a.z));
    const code = clamp(Math.ceil((m * 1.001 + 0.01) / R_STEP), 1, 4095);
    const R = code * R_STEP;
    const last = this.sent.get(e.id);
    if (last && last.a === a && last.skin === look.skin && last.o1 === look.o1 && last.o2 === look.o2) {
      const dead = Math.max(DEAD_MIN, R * DEAD_FRAC);
      let moved = false;
      for (let i = 0; i < K && !moved; i++) {
        const p = q[i], o = last.q[i];
        moved = Math.abs(p.x - o.x) > dead || Math.abs(p.y - o.y) > dead || Math.abs(p.z - o.z) > dead || Math.abs(radii[i] - last.radii[i]) > dead * 0.5;
      }
      if (!moved) return;
    }
    // (a copy: a caller's own array of K points comes through as it is, and gets refilled)
    this.sent.set(e.id, { a, q: q.slice(), radii, skin: look.skin, o1: look.o1, o2: look.o2 });
    const slots = new Array(SLOTS);
    for (let i = 0; i < K; i++) {
      const p = q[i];
      slots[i * 3] = clamp(Math.round(((p.x - a.x) / R + 1) * 2047.5), 0, 4095);
      slots[i * 3 + 1] = clamp(Math.round(((p.y - a.y) / R + 1) * 2047.5), 0, 4095);
      slots[i * 3 + 2] = clamp(Math.round(((p.z - a.z) / R + 1) * 2047.5), 0, 4095);
    }
    slots[SLOTS - 1] = code;
    try {
      for (let k = 0; k < SLOTS / 2; k++) this.set(e, `evilcrawler:p${k}`, slots[2 * k] * 4096 + slots[2 * k + 1]);
      const rs = R / 4;
      for (let j = 0; j < 5; j++) {
        const c0 = clamp(Math.round(radii[3 * j] / rs * 255), 0, 255);
        const c1 = clamp(Math.round(radii[3 * j + 1] / rs * 255), 0, 255);
        const c2 = clamp(Math.round(radii[3 * j + 2] / rs * 255), 0, 255);
        this.set(e, `evilcrawler:w${j}`, c0 * 65536 + c1 * 256 + c2);
      }
      this.set(e, "evilcrawler:c0", look.skin);
      this.set(e, "evilcrawler:c1", look.o1);
      this.set(e, "evilcrawler:c2", look.o2);
      if (this.changed) {
        const last = this.written.get(e.id);
        this.set(e, "evilcrawler:c3", ((last["evilcrawler:c3"] || 0) % 16777214) + 1);
      }
    } catch (err) { /* unloaded this tick */ }
  }

  set(e, key, value) {
    let last = this.written.get(e.id);
    if (!last) {
      last = {};
      this.written.set(e.id, last);
    }
    if (last[key] === value) return;
    e.setProperty(key, value);
    last[key] = value;
    this.changed = true;
  }

  discard(e) {
    if (!e) return;
    try { if (valid(e)) e.remove(); } catch (err) {}
    this.written.delete(e.id);
    this.sent.delete(e.id);
  }

  ownedIds(into) {
    for (const e of this.live.values()) if (valid(e)) into.add(e.id);
    for (const r of this.retiring) if (valid(r.entity)) into.add(r.entity.id);
    return into;
  }

  removeAll() {
    for (const e of this.live.values()) this.discard(e);
    for (const r of this.retiring) this.discard(r.entity);
    this.live = new Map();
    this.retiring = [];
    this.anchor = null;
    this.written.clear();
    this.sent.clear();
  }
}
