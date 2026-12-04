// CrawlerRenderer.java (cl_init.lua) + Flesh.java (cl_flesh.lua) on Bedrock.
//
// Java works the legs out on each CLIENT, every frame: stepping, groping for surfaces, the strike, the
// coil round whoever it holds, the bites while it eats, the belly. A Bedrock add-on has no client code,
// so the same simulation runs here on the server, once per tick, and each tube it would draw (a leg, a
// belly strand, a mouth tip) is handed to tubes.js, which streams it to one parked `evilcrawler:limb`
// entity; the resource pack glides its joints between ticks (Java's partial-tick interpolation) and draws
// it as a tapered tube in a baked skin with an overlay tint per half (look.js: Java's per-ring colours).
//
// Everything below is the Java renderer's code with its client calls swapped for server ones: the
// camera position is the nearest player's eye, the clock is server time, sounds are played for everyone.

import { Vec3 } from "./lib/vec.js";
import {
  U, UP, clamp, lerp, lerpV, approach, smooth, norm, rotate, angleDiff, wobble, catmullRom, vectorRand, anyUp, anyRight,
  rand, nextInt,
} from "./lib/m.js";
import * as Trace from "./lib/trace.js";
import * as S from "./settings.js";
import * as Effects from "./effects.js";
import { S as SND } from "./effects.js";
import { Morph, Rng, solveChain } from "./morph.js";
import { Corpse } from "./corpse.js";
import { TubeSet } from "./tubes.js";
import { legLook, strandLook } from "./look.js";
import * as P from "./lib/prof.js";
import * as Clock from "./lib/clock.js";
import { CRAWLERS } from "./registry.js";
import { isPlayer, pos as posOf, bbHeight, bbWidth, eye, playersIn } from "./lib/ents.js";
import {
  ACT_NONE, ACT_STRIKE, ACT_DRAG, ACT_FEED, ACT_GRAPPLE, ACT_STUN, ACT_SEAR, ACT_OUT, ACT_DEAD, FEEDERS, PARTS,
  STRIKE_WINDUP, STRIKE_LUNGE, PULL_TIME, STUN_TIME, BITE_JAB, BITE_IN, BITE_RIP, LUMP_TIME, WRAP_TIME, STROKE_PUSH,
  GULP_RATE, BELLY_WIDE, BELLY_TALL, TAKEN_MAX, VANISH_TIME, BLACK, BLACK_BONE, stroke, biteCycle, biteBone,
} from "./crawler/consts.js";

const LEAD_TIME = 0.18, SNAP_GAP = 0.5, MAX_AIRBORNE = 0.4, SKITTER_LO = 400, SKITTER_HI = 1000, SKITTER_K = 0.6;
const MAX_LEAD = 0.9, FOOT_SOUND_GAP = 0.03, THREAT_ARC = 35;
const IK_ITERATIONS = 3;
const LOD_DISTANCE = 1500, MIN_SHRINK = 0.3, SWIM_STILL = 60, SWIM_FAST = 250, SWIM_OPEN = 0.65;
const STAB_DEPTH = 10, SWALLOW_GAP_LO = 1.2, SWALLOW_GAP_HI = 2.2, CURL = 0.25, SPRAWL = 0.85, DEATH_CURL = 1.5;
const COIL_POINTS = 26, REACH_POINTS = 8;
const SWELL_RATE = 0.1;
const MAX_MEALS = 40;
const MEAL_GAIN = 0.03, MEAL_FILL = 3;
const SWEEP = [20, 55, 90, 125, 160, -35].map((d) => d * Math.PI / 180);
const WRAP = [0, 0.3, 0.6];
const GROPE = 1.5, SEEK_GAP = 0.15;
const STRANDS = 11, STRAND_POINTS = 12, MOUTH_TIPS = 7;
const MOUTH_THETA = 0.8 * Math.PI, TAKEN_SWELL = 0.04, HEAVE = 0.22, HEAVE_TIME = 1.6, LUMP_HEAVE = 0.25, BULGE = 0.35;
const MOOD_AGITATION = [0, 0.45, 1];
const FOOT_SOUNDS = [SND.SPIDER_STEP, SND.BONE_BLOCK_STEP, SND.SPIDER_STEP, SND.SILVERFISH_STEP];
const PLAYER_CHEST = new Vec3(0, 46 * U, 0);
const HEAT_RISE = 4, HEAT_FADE = 1.5;

function roleCount(act) {
  switch (act) {
    case ACT_STRIKE: case ACT_DRAG: case ACT_GRAPPLE: return 1;
    case ACT_FEED: return 1 + FEEDERS;
    case ACT_SEAR: return 4;
    default: return 0;
  }
}

/** LimbState */
class Limb {
  constructor() {
    this.points = null;
    this.twitch = Vec3.ZERO;
    this.raise = 0;
    this.wrap = 0;
    this.blood = 0;
    this.t = 0;
    this.work = 0;
    this.soughtUntil = 0;
    this.lumps = [];
    this.target = null;
    this.foot = null;
    this.from = null;
    this.sought = null;
    this.soughtFrom = null;
    this.ring = null;
    this.grounded = false;
    this.stepping = false;
    this.soughtGrounded = false;
    this.bites = null;
    this.biteN = -Infinity;
    this.biteStage = -1;
    this.nextSwallow = NaN;
    this.holdSince = NaN;
    this.coil = null;
  }
}

/** Everything the renderer keeps per crawler. */
class State {
  constructor(crawler) {
    this.grownFrom = null;
    this.morph = null;
    this.limbs = null;   // Map<Leg, Limb>
    this.swelling = NaN;
    this.swelledAt = NaN;
    this.lastUpdate = -1;
    this.churn = 0;
    this.agitation = 0;
    this.nextFootSound = 0;
    this.meals = -1;
    this.smoothVel = Vec3.ZERO;
    this.lastPos = null;
    this.lastFeel = null;
    this.rolesAct = -1;
    this.rolesVictim = null;
    this.rolesStart = NaN;
    this.roles = new Map();
    this.striker = null;
    this.lastStroke = -Infinity;
    this.heaves = [];
    this.seenTaken = -1;
    this.bodyHeight = 64;
    this.pos = Vec3.ZERO;
    this.fwd = new Vec3(1, 0, 0);
    this.left = new Vec3(0, 0, 1);
    this.up = UP;
    this.near = false;
    this.renderer = new TubeSet(crawler.dimension);
    this.nextLoop = 0;
  }
}

function state(c) {
  if (!c.limbs) c.limbs = new State(c);
  return c.limbs;
}

/** ENT:Creature(): the morph, swelling toward its size. */
function creature(c, st, now) {
  const seed = c.getSeed();
  if (seed === 0) return null;
  const grown = seed + (c.getRunt() ? "r" : "");
  if (grown !== st.grownFrom) {
    st.grownFrom = grown;
    st.morph = Morph.grow(seed, c.legShare());
    st.limbs = null;
    st.meals = -1;
    st.swelling = NaN;
  }
  const morph = st.morph;
  const size = c.size();
  if (Number.isNaN(st.swelling)) st.swelling = size;
  st.swelling = approach(st.swelling, size, (now - (Number.isNaN(st.swelledAt) ? now : st.swelledAt)) * SWELL_RATE);
  st.swelledAt = now;
  if (morph.size !== st.swelling) morph.swell(st.swelling);
  st.bodyHeight = morph.height;
  gorge(st, morph, (S.get("grow") > 0 || S.on("integrate")) ? Math.min(c.getGorged(), MAX_MEALS) : 0, now);
  return morph;
}

/** ENT:Gorge(morph, meals, now) */
function gorge(st, morph, meals, now) {
  let had = Math.max(st.meals, 0);
  if (meals === st.meals) return;
  const first = st.meals < 0;
  if (meals < had || !morph.meals) {
    morph.meals = [];
    had = 0;
  }
  const born = first ? -1e9 : now;
  const m = morph.meals.slice(0, meals);
  for (let k = had; k < meals; k++) m[k] = born;
  morph.meals = m;
  st.meals = meals;
}

function rot(v, axis, deg) {
  return rotate(v, axis, deg * Math.PI / 180);
}

function isCorpse(e) {
  return e instanceof Corpse;
}

function isCrawlerObj(e) {
  return !!e && typeof e.bodyPos === "function";
}

function entityCenter(e) {
  if (isCrawlerObj(e)) return e.bodyPos();
  if (isCorpse(e)) return e.position().add(0, 0.175, 0);
  return posOf(e).add(0, bbHeight(e) / 2, 0);
}

function corpseMiddle(c) {
  return c.position().add(0, 0.15, 0);
}

/** Bone(ent, name): where a ValveBiped bone would be, or null if it has none. */
function bone(e, name) {
  if (isCorpse(e)) {
    if (!e.isHumanoid()) return null;
    return e.bone(name, corpseMiddle(e), e.axis());
  }
  return null;
}

function chest(e) {
  if (isPlayer(e)) return posOf(e).add(PLAYER_CHEST);
  if (isCorpse(e)) {
    const b = bone(e, "Spine2");
    return b ? b : corpseMiddle(e);
  }
  return entityCenter(e);
}

function currentPart(e) {
  return isCorpse(e) ? e.currentPart() : 0;
}

function grip(e) {
  const part = isPlayer(e) ? 0 : currentPart(e);
  if (part > 1) {
    const b = bone(e, PARTS[part - 1].grip[0]);
    if (b) return b;
  }
  return chest(e);
}

/** ENT:AssignRoles(...): which legs strike, hold and feed. */
function assignRoles(st, morph, act, victim, p, fwd, left, jab) {
  const roles = new Map();
  if (act === ACT_NONE || (!victim && !jab)) return roles;
  const d = (jab ? jab : entityCenter(victim)).subtract(p);
  const yaw = Math.atan2(d.dot(left), d.dot(fwd)) * 180 / Math.PI;
  const order = morph.legs.slice();
  order.sort((a, b) => Math.abs(angleDiff(a.angle, yaw)) - Math.abs(angleDiff(b.angle, yaw)));
  if (act === ACT_STRIKE) {
    st.striker = order[0];
  } else if (st.striker) {
    const i = order.indexOf(st.striker);
    if (i >= 0) {
      order.splice(i, 1);
      order.unshift(st.striker);
    }
  }
  const count = Math.min(roleCount(act), order.length - 3);
  for (let k = 1; k <= count; k++) roles.set(order[k - 1], { index: k, count });
  return roles;
}

/** BitePose(...) -> [point, n, u] */
function bitePose(victim, seed, k, t, up, now, limb, bites) {
  const [n, u] = biteCycle(k, t);
  const ctr = isCorpse(victim) ? corpseMiddle(victim) : entityCenter(victim);
  const part = currentPart(victim);
  const spotOf = (m) => {
    let name = bites.get(m);
    if (name === undefined) {
      name = biteBone(seed, k, m, part);
      bites.set(m, name);
    }
    let p = bone(victim, name);
    if (!p) p = ctr;
    let side = p.subtract(ctr);
    side = side.subtract(up.scale(side.dot(up)));
    side = side.lengthSqr() > U * U ? norm(side) : anyRight(up);
    const a = k * Math.PI * 0.5 + m * 0.6;
    side = side.scale(Math.cos(a)).add(up.cross(side).scale(Math.sin(a)));
    return [p.add(side.scale(3 * U)), p.add(up.scale(45 * U)).add(side.scale(12 * U)), side];
  };
  const [biteAt, out, side] = spotOf(n);
  const from = spotOf(n - 1)[1];
  bites.delete(n - 3);
  if (S.on("integrate")) {
    const laid = biteAt.add(up.scale(16 * U)).add(side.scale(20 * U));
    if (u < BITE_IN) {
      return [lerpV(smooth(u / BITE_IN), from, laid).add(wobble(now * 4, limb.phase, limb.freq).scale(2 * U)), n, u];
    } else if (u < BITE_RIP) {
      const f = (u - BITE_IN) / (BITE_RIP - BITE_IN);
      return [lerpV(smooth(f), laid, biteAt.add(side.scale(4 * U))).add(wobble(now * 7, limb.phase, limb.freq).scale(2 * U)), n, u];
    }
    const f = (u - BITE_RIP) / (1 - BITE_RIP);
    return [lerpV(smooth(f), biteAt.add(side.scale(4 * U)), biteAt.add(up.scale(30 * U)).add(side.scale(10 * U))), n, u];
  }
  const cocked = biteAt.add(up.scale(38 * U)).add(side.scale(14 * U));
  const deep = biteAt.add(norm(biteAt.subtract(cocked)).scale(STAB_DEPTH * U));
  if (u < BITE_JAB) {
    const f = u / BITE_JAB;
    return [lerpV(smooth(f), from, cocked).add(wobble(now * 11, limb.phase, limb.freq).scale(2.5 * f * U)), n, u];
  } else if (u < BITE_IN) {
    const f = (u - BITE_JAB) / (BITE_IN - BITE_JAB);
    return [lerpV(f * f, cocked, deep), n, u];
  } else if (u < BITE_RIP) {
    return [deep.add(wobble(now * 30, limb.phase, limb.freq).scale(1.5 * U)), n, u];
  }
  const f = (u - BITE_RIP) / (1 - BITE_RIP);
  return [lerpV(1 - Math.pow(1 - f, 3), deep, out), n, u];
}

/** GripAxis(body) -> [a, b, r (units)] */
function gripAxis(body) {
  if (isPlayer(body)) {
    const feet = posOf(body);
    return [feet.add(0, 12 * U, 0), feet.add(0, 58 * U, 0), 11.0];
  }
  const part = currentPart(body);
  if (part > 1) {
    const top = bone(body, PARTS[part - 1].grip[0]);
    const lf = bone(body, "L_Foot"), rf = bone(body, "R_Foot");
    if (top && lf && rf) return [top, lf.add(rf).scale(0.5), 7.0];
  }
  const pelvis = bone(body, "Pelvis"), neck = bone(body, "Neck1");
  if (pelvis && neck) return [pelvis, neck, 9.0];
  const c = isCorpse(body) ? corpseMiddle(body) : entityCenter(body);
  return [c.subtract(0, 14 * U, 0), c.add(0, 14 * U, 0), 9.0];
}

/** Girth(body) */
function girth(body) {
  if (isPlayer(body)) return gripAxis(body);
  const c = isCorpse(body) ? corpseMiddle(body) : entityCenter(body);
  const h = isCorpse(body) ? body.victimDims().y : isCrawlerObj(body) ? body.hitRadius() * 2 : bbHeight(body);
  const w = isCorpse(body) ? body.victimDims().x : isCrawlerObj(body) ? body.hitRadius() * 2 : bbWidth(body);
  return [c.subtract(0, h * 0.3, 0), c.add(0, h * 0.3, 0), w / U * 0.5];
}

/** Coil(st, leg, role, root, a, b, r, bulge, t): the leg wound round what it's holding. */
function coil(st, leg, role, root, a, b, r, bulge, t) {
  if (root.distanceToSqr(b) < root.distanceToSqr(a)) {
    const x = a;
    a = b;
    b = x;
  }
  let axis = b.subtract(a);
  const span = axis.length();
  axis = axis.scale(1 / Math.max(span, U));
  let u = axis.cross(bulge);
  if (u.lengthSqr() < 1e-4) u = anyRight(axis);
  u = norm(u);
  const v = axis.cross(u);
  r = (r + leg.width * 0.6) * U;
  const climb = clamp(t / WRAP_TIME, 0, 1);
  const turns = 2 + (leg.phase % 1) * 0.8;
  const spin = role.index % 2 === 0 ? 1 : -1;
  const theta0 = leg.phase;
  const entry = a.add(u.scale(Math.cos(theta0)).add(v.scale(Math.sin(theta0))).scale(r));
  const mid = root.add(entry).scale(0.5).add(bulge.scale(root.distanceTo(entry) * 0.3));
  if (!st.coil) st.coil = new Array(COIL_POINTS);
  const pts = st.coil;
  for (let i = 0; i < REACH_POINTS; i++) {
    const f = i / REACH_POINTS;
    pts[i] = root.scale((1 - f) * (1 - f)).add(mid.scale(2 * (1 - f) * f)).add(entry.scale(f * f));
  }
  const helix = COIL_POINTS - REACH_POINTS;
  for (let i = 0; i < helix; i++) {
    const f = i / (helix - 1) * climb;
    const theta = theta0 + spin * f * turns * Math.PI * 2;
    pts[REACH_POINTS + i] = a.add(axis.scale(span * f)).add(u.scale(Math.cos(theta)).add(v.scale(Math.sin(theta))).scale(r));
  }
}

/** ENT:Seek(root, rest, up, reach): wraps round an edge, or gropes for a surface. reach in units. */
function seek(dim, h, root, rest, up, reach) {
  for (const k of WRAP) {
    const depth = up.scale((h + 12 + reach * k) * U);
    const tr = Trace.line(dim, rest.subtract(depth), root.subtract(depth));
    if (tr.hit && !tr.startSolid && tr.pos.distanceToSqr(root) < reach * reach * U * U) return [tr.pos, true];
  }
  let out = rest.subtract(root);
  out = norm(out.subtract(up.scale(out.dot(up))));
  let gropeDir = null;
  let best = Infinity;
  for (const a of SWEEP) {
    const dir = out.scale(Math.cos(a)).subtract(up.scale(Math.sin(a)));
    const tr = Trace.line(dim, root, root.add(dir.scale(reach * GROPE * U)));
    if (tr.hit && !tr.startSolid) {
      const d = tr.fraction * GROPE;
      if (d < 1) return [tr.pos, true];
      if (d < best) {
        gropeDir = dir;
        best = d;
      }
    }
  }
  if (gropeDir) return [root.add(gropeDir.scale(reach * U)), false];
  return [root.add(norm(out.scale(0.4).subtract(UP)).scale(reach * 0.8 * U)), false];
}

/** ENT:FootTarget(st, limb, root, rest, up, shrink, now) */
function footTarget(dim, h, st, limb, root, rest, up, shrink, now) {
  let tr = Trace.line(dim, root, rest);
  if (tr.hit) return [tr.pos, true];
  tr = Trace.line(dim, rest, rest.subtract(up.scale(h * 1.6 * U)));
  if (tr.hit) return [tr.pos, true];
  const slack = limb.stepDistance * shrink * 0.3 * U;
  if (st.sought && now < st.soughtUntil && st.soughtFrom.distanceToSqr(rest) < slack * slack) return [st.sought, st.soughtGrounded];
  const s = seek(dim, h, root, rest, up, limb.length * shrink * 0.95);
  st.sought = s[0];
  st.soughtGrounded = s[1];
  st.soughtFrom = rest;
  st.soughtUntil = now + SEEK_GAP;
  return s;
}

function lift(p, tr, gap) {
  return p.add(tr.normal.scale(gap * U - p.subtract(tr.pos).dot(tr.normal)));
}

/** ENT:Unclip(pts, gap): pushes the leg's joints back out of walls. */
function unclip(dim, pts, gap) {
  for (let i = 1; i < pts.length - 1; i++) {
    let tr = Trace.line(dim, pts[i - 1], pts[i]);
    if (tr.hit && !tr.startSolid) pts[i] = lift(pts[i], tr, gap);
    tr = Trace.line(dim, pts[i + 1], pts[i]);
    if (tr.hit && !tr.startSolid) pts[i] = lift(pts[i], tr, gap);
  }
}

function neighboursPlanted(s, leg) {
  for (const other of leg.neighbours) {
    const st = s.limbs.get(other);
    if (st && st.stepping) return false;
  }
  return true;
}

/** Pose(st, limb, root, target, bow, t, shake, shrink) */
function pose(st, limb, root, target, bow, t, shake, shrink) {
  const n = limb.segments + 1;
  if (!st.points || st.points.length !== n) st.points = new Array(n);
  const pts = st.points;
  const wob = limb.length * shake * shrink;
  const lengths = limb.lengths.map((l) => l * (shrink < 1 ? shrink : 1) * U);
  for (let i = 0; i < n; i++) {
    const f = i / (n - 1);
    const arch = Math.sin(f * Math.PI);
    const noise = wobble(t, limb.phase + (i + 1) * 1.9, limb.freq).scale(wob * U).add(st.twitch.scale(U));
    pts[i] = lerpV(f, root, target).add(bow.add(noise).scale(arch));
  }
  solveChain(pts, lengths, root, target, IK_ITERATIONS);
}

/** Resample(pts, m): a Catmull-Rom curve through pts, at m evenly spaced points. */
export function resample(pts, m, out) {
  const n = pts.length;
  if (!out || out.length !== m) out = new Array(m);
  for (let i = 0; i < m; i++) {
    const u = i / (m - 1) * (n - 1);
    const seg = Math.min(Math.floor(u), n - 2);
    out[i] = catmullRom(pts[Math.max(seg - 1, 0)], pts[seg], pts[seg + 1], pts[Math.min(seg + 2, n - 1)], u - seg);
  }
  return out;
}

function play(dim, at, snd, dbLevel, pitch, vol) {
  const v = Math.pow(2, (dbLevel - 75) / 10.0) * vol;
  Effects.play(dim, at, snd, v, clamp(pitch / 100, 0.5, 2));
}

/** The nearest player's eye: Java's camera position, for the level of detail. */
function nearestEye(dim, p) {
  let best = null, bd = Infinity;
  for (const pl of playersIn(dim)) {
    const e = eye(pl);
    const d = e.distanceToSqr(p);
    if (d < bd) {
      bd = d;
      best = e;
    }
  }
  return best || p.add(1e4, 0, 0);
}

/** ENT:UpdateLimbs() */
function updateLimbs(c, s, now, p, fwd, up) {
  const morph = creature(c, s, now);
  if (!morph) return;
  const dt = now - s.lastUpdate;
  if (dt <= 0) return;
  s.lastUpdate = now;
  const dim = c.dimension;
  const h = s.bodyHeight;

  if (!s.limbs || dt > SNAP_GAP) {
    s.limbs = new Map();
    s.smoothVel = Vec3.ZERO;
    s.lastPos = p;
    s.churn = 0;
    s.agitation = 0;
  }
  s.smoothVel = lerpV(Math.min(1, dt * 20), s.smoothVel, p.subtract(s.lastPos).scale(1 / dt));
  s.lastPos = p;
  const speed = s.smoothVel.length() / U;

  const prey = c.getPrey();
  const feel = prey ? (isCrawlerObj(prey) || isCorpse(prey) ? entityCenter(prey) : eye(prey)) : null;
  if (feel) s.lastFeel = feel;
  s.agitation = approach(s.agitation, MOOD_AGITATION[Math.max(0, Math.min(2, c.getMood()))], dt * 0.8);
  const agit = s.agitation;

  const act = c.getAct();
  const victim = c.getVictim();
  const actStart = c.getActStart();
  const jab = act === ACT_STRIKE && !victim ? c.getStabAt() : null;
  const limp = act === ACT_OUT || act === ACT_DEAD;

  if (act === ACT_NONE) s.churn += dt * morph.churn * (1 + Math.sin(now * 0.3 + morph.phase)) * (1 + 2 * agit);
  fwd = rot(fwd, up, s.churn);
  const left = up.cross(fwd);

  const victimId = victim ? victim.id : null;
  if (s.rolesAct !== act || s.rolesStart !== actStart || s.rolesVictim !== victimId) {
    s.rolesAct = act;
    s.rolesStart = actStart;
    s.rolesVictim = victimId;
    s.roles = assignRoles(s, morph, act, victim, p, fwd, left, jab);
  }
  s.pos = p;
  s.fwd = fwd;
  s.left = left;
  s.up = up;

  let lead = s.smoothVel.scale(LEAD_TIME);
  const maxLead = h * MAX_LEAD * U;
  if (lead.lengthSqr() > maxLead * maxLead) lead = norm(lead).scale(maxLead);
  const skitter = clamp((speed - SKITTER_LO) / (SKITTER_HI - SKITTER_LO), 0, 1);
  const hurry = clamp(1 - speed * 0.0015, 0.45, 1) * Math.min(1, SKITTER_LO / Math.max(speed, 1));
  const low = 1 - 0.65 * skitter;
  const loud = clamp(speed / SKITTER_HI, 0, 1);
  const shake = 0.04 + 0.04 * agit;
  const squeezed = Math.max(MIN_SHRINK / morph.size, 1 - c.getSqueeze());
  const camEye = nearestEye(dim, p);
  const near = camEye.distanceToSqr(p) < Math.pow(LOD_DISTANCE * morph.size * U, 2);
  s.near = near;

  const swimming = c.isSwimmingNow() && !limp;
  let axis = null, liftV = null, side = null;
  let strokeK = 0;
  if (swimming) {
    axis = speed > SWIM_STILL ? s.smoothVel.scale(1 / s.smoothVel.length()) : fwd;
    liftV = up.subtract(axis.scale(up.dot(axis)));
    if (liftV.lengthSqr() < 1e-4) liftV = anyUp(axis);
    liftV = norm(liftV);
    side = axis.cross(liftV);
    const [n, u] = stroke(c.getSeed(), now);
    const open = u < STROKE_PUSH ? 1 - smooth(u / STROKE_PUSH) : u < SWIM_OPEN ? 0 : smooth((u - SWIM_OPEN) / (1 - SWIM_OPEN));
    const hover = 0.55 + 0.1 * Math.sin(now * 1.5 + morph.phase);
    strokeK = lerp(clamp(speed / SWIM_FAST, 0, 1), hover, open);
    if (n !== s.lastStroke && speed > SWIM_STILL) play(dim, p, SND.GENERIC_SWIM, 60, 70 + nextInt(21), 0.4);
    s.lastStroke = n;
  }
  const twitchRate = 0.2 + 1.2 * agit;

  let threatYaw = null;
  if (feel && agit > 0.5 && speed < 60) {
    const d = feel.subtract(p);
    threatYaw = Math.atan2(d.dot(left), d.dot(fwd)) * 180 / Math.PI;
  }

  let airborne = 0;
  const maxAirborne = Math.ceil(morph.legs.length * lerp(skitter, MAX_AIRBORNE, SKITTER_K));
  for (const leg of morph.legs) {
    const st = s.limbs.get(leg);
    if (st && st.stepping) airborne++;
  }

  for (const limb of morph.legs) {
    let st = s.limbs.get(limb);
    if (!st) {
      st = new Limb();
      s.limbs.set(limb, st);
    }
    st.twitch = st.twitch.scale(Math.exp(-dt * 7));
    if (Math.random() < dt * twitchRate) st.twitch = vectorRand().scale(limb.length * 0.2);

    const root = p.add(fwd.scale(limb.root.x * U)).add(left.scale(limb.root.y * U)).add(up.scale(limb.root.z * U));
    let role = s.roles.get(limb) || null;
    const shrink = role ? 1 : squeezed;
    const yaw = limb.angle * Math.PI / 180;
    const out = fwd.scale(Math.cos(yaw)).add(left.scale(Math.sin(yaw)));
    const rest = p.add(out.scale(limb.length * limb.spread * shrink * U)).add(lead);
    const ft = footTarget(dim, h, st, limb, root, rest, up, shrink, now);
    let target = ft[0];
    const grounded = ft[1];
    if (!grounded) target = target.add(wobble(now * 2, limb.phase, limb.freq).scale(limb.length * 0.2 * U));
    st.target = target;
    st.grounded = grounded;
    if (!st.foot) st.foot = target;

    if (role && ((!victim && !jab) || (act === ACT_FEED && role.index > 1 && now - actStart < PULL_TIME))) {
      role = null;
    }
    if (role && st.stepping) {
      st.stepping = false;
      airborne--;
    }

    const threatened = threatYaw !== null && !role && !st.stepping && Math.abs(angleDiff(limb.angle, threatYaw)) < THREAT_ARC;
    st.raise = approach(st.raise, threatened ? 1 : 0, dt * 2.5);

    if (limp) {
      const flatP = p.add(out.scale(limb.length * SPRAWL * U));
      const tr = Trace.line(dim, flatP.add(up.scale(limb.length * 0.3 * U)), flatP.subtract(up.scale(limb.length * U)));
      st.foot = lerpV(Math.min(1, dt * 5), st.foot, tr.hit ? tr.pos : flatP);
      st.stepping = false;
    } else if (swimming) {
      if (st.stepping) {
        st.stepping = false;
        airborne--;
      }
      const ring = side.scale(Math.cos(yaw)).add(liftV.scale(Math.sin(yaw)));
      const open = clamp(strokeK + (limb.phase % 1 - 0.5) * 0.1, 0, 1);
      const trail = p.subtract(axis.scale(limb.length * 0.85 * U)).add(ring.scale(limb.length * 0.2 * U));
      const flare = p.add(axis.scale(limb.length * 0.1 * U)).add(ring.scale(limb.length * 0.65 * U));
      st.foot = lerpV(open, trail, flare).add(wobble(now * 3, limb.phase, limb.freq).scale(limb.length * 0.05 * U));
      st.ring = ring;
    } else if (st.stepping) {
      st.t += dt / (limb.stepTime * hurry);
      if (st.t >= 1) {
        st.stepping = false;
        st.foot = target;
        airborne--;
        if (grounded && now >= s.nextFootSound) {
          s.nextFootSound = now + FOOT_SOUND_GAP;
          const snd = FOOT_SOUNDS[nextInt(FOOT_SOUNDS.length)];
          play(dim, target, snd, 65 + 12 * loud, limb.pitch / Math.sqrt(morph.size) + nextInt(21) - 10 + 15 * loud, 0.35 + 0.4 * loud);
        }
      }
    } else if (!role && st.raise === 0) {
      if (!grounded) {
        st.foot = lerpV(Math.min(1, dt * 6), st.foot, target);
      } else {
        const drift = st.foot.distanceTo(target) / U;
        const overreach = st.foot.distanceTo(root) / U > limb.length * shrink * 0.97;
        if (overreach || (drift > limb.stepDistance * shrink && airborne < maxAirborne && neighboursPlanted(s, limb))) {
          st.stepping = true;
          st.t = 0;
          st.from = st.foot;
          airborne++;
        }
      }
    }

    let foot = st.foot;
    if (st.stepping) {
      const t = st.t;
      foot = lerpV(smooth(t), st.from, target).add(up.scale(Math.sin(t * Math.PI) * limb.stepHeight * low * shrink * U));
    }
    if (st.raise > 0 && s.lastFeel) {
      const aim = root.add(norm(s.lastFeel.subtract(root)).scale(limb.length * 0.75 * U)).add(up.scale(limb.length * 0.25 * U))
        .add(wobble(now * 3, limb.phase, limb.freq).scale(limb.length * 0.04 * U));
      foot = lerpV(smooth(st.raise), foot, aim);
    }

    if (act === ACT_STUN) {
      const t = now - actStart;
      const k = smooth(clamp(t / 0.12, 0, 1)) * smooth(clamp((STUN_TIME - t) / 0.8, 0, 1));
      const curled = root.add(foot.subtract(root).scale(CURL)).subtract(up.scale(limb.length * 0.1 * U))
        .add(wobble(now * 26, limb.phase, limb.freq).scale(limb.length * 0.04 * k * U));
      foot = lerpV(k, foot, curled);
    }
    if (act === ACT_DEAD) {
      const k = smooth(clamp((now - actStart) / DEATH_CURL, 0, 1));
      const curled = root.add(foot.subtract(root).scale(0.2)).add(up.scale(limb.length * 0.3 * U))
        .add(wobble(now * 30, limb.phase, limb.freq).scale(limb.length * 0.03 * (1 - k) * U));
      foot = lerpV(k, foot, curled);
    }

    const holding = !!role && (((act === ACT_DRAG || act === ACT_FEED || act === ACT_GRAPPLE) && role.index === 1) || act === ACT_SEAR);
    if (role) {
      if (act === ACT_STRIKE) {
        const t = now - actStart;
        const ch = jab ? jab : chest(victim);
        let away = root.subtract(ch);
        away = norm(away.subtract(up.scale(away.dot(up))));
        const cocked = root.add(up.scale(limb.length * 0.55 * U)).add(away.scale(limb.length * 0.2 * U))
          .add(wobble(now * 9, limb.phase, limb.freq).scale(limb.length * 0.015 * U));
        if (t < STRIKE_WINDUP) {
          foot = lerpV(smooth(t / STRIKE_WINDUP), foot, cocked);
        } else {
          const f = Math.min(1, (t - STRIKE_WINDUP) / STRIKE_LUNGE);
          foot = lerpV(f * f, cocked, ch.add(norm(ch.subtract(root)).scale(8 * U)));
        }
      } else if (holding) {
        foot = grip(victim);
      } else if (act === ACT_FEED) {
        if (!st.bites) st.bites = new Map();
        const bp = bitePose(victim, c.getSeed(), role.index - 1, now - actStart - PULL_TIME, up, now, limb, st.bites);
        const biteAt = bp[0];
        const n = bp[1];
        const u = bp[2];
        st.work = approach(st.work, 1, dt * 3);
        foot = lerpV(smooth(st.work), foot, biteAt);
        const stage = u < BITE_IN ? 0 : u < BITE_RIP ? 1 : 2;
        if (st.biteN === n && st.biteStage !== stage) {
          if (stage === 1 && !S.on("integrate")) st.blood = 1;
          if (stage === 2) st.lumps.push(now);
        }
        st.biteN = n;
        st.biteStage = stage;
      }
    }
    if (!(role && act === ACT_FEED)) {
      st.work = 0;
      st.bites = null;
    }

    if (act === ACT_FEED && role && role.index === 1 && now - actStart > PULL_TIME) {
      if (Number.isNaN(st.nextSwallow) || now >= st.nextSwallow) {
        if (!Number.isNaN(st.nextSwallow)) st.lumps.push(now);
        st.nextSwallow = now + rand(SWALLOW_GAP_LO, SWALLOW_GAP_HI);
      }
    } else {
      st.nextSwallow = NaN;
    }
    while (st.lumps.length && now - st.lumps[0] > LUMP_TIME) {
      st.lumps.shift();
      if (S.on("integrate")) heave(s, now, LUMP_HEAVE);
    }
    st.blood = Math.max(0, st.blood - dt * 0.02);

    const bow = swimming ? st.ring.scale(limb.length * 0.1 * U) : up.scale(limb.length * shrink * (act === ACT_OUT ? 0.08 : 0.35) * U);
    pose(st, limb, root, foot, bow, now, shake, shrink);
    if (near) unclip(dim, st.points, limb.width);

    if (holding && Number.isNaN(st.holdSince)) st.holdSince = now;
    if (!holding) st.holdSince = NaN;
    if (holding) {
      const g = act === ACT_SEAR ? girth(victim) : gripAxis(victim);
      coil(st, limb, role, root, g[0], g[1], g[2], up, now - st.holdSince);
    }
    st.wrap = approach(st.wrap, holding ? 1 : 0, dt * (holding ? 12 : 2.5));
  }
}

function heave(s, now, power) {
  s.heaves.push([now, power]);
}

function jiggle(s, now) {
  let j = 0;
  for (let i = s.heaves.length - 1; i >= 0; i--) {
    const a = now - s.heaves[i][0];
    if (a > HEAVE_TIME) s.heaves.splice(i, 1);
    else j += s.heaves[i][1] * HEAVE * Math.exp(-a * 4) * Math.cos(a * 14);
  }
  return j;
}

/** What a draw needs to know (the Lua's drawing, drawNow, drawHeat, drawRot, ... upvalues). */
const D = {
  drawing: null, now: 0, heat: 0, rot: 1, full: 0, jiggle: 0, whole: false,
  flesh: 0x5a282c, bone: 0xaaa091,
};
/** The look being handed to a draw (tubes.js copies it). */
const LOOK = { skin: 0, o1: 0, o2: 0 };

/** LimbRadius(f, limb) */
function limbRadius(f, limb) {
  let r = limb.width * (1 - 0.9 * Math.pow(f, 1.3));
  for (let k = 1; k <= limb.segments - 1; k++) {
    const d = (f - k / limb.segments) / 0.035;
    r += limb.width * 0.12 * Math.exp(-d * d);
  }
  for (const born of D.drawing.lumps) {
    const d = (f - (1 - (D.now - born) / LUMP_TIME)) / (D.whole ? 0.1 : 0.07);
    r += limb.width * (D.whole ? 1.6 : 0.9) * Math.exp(-d * d);
  }
  if (D.full > 0) r *= 1 + D.full * (1 + 0.08 * Math.sin(D.now * 1.3 + limb.phase));
  if (D.jiggle !== 0) r *= 1 + D.jiggle * (1 - f) * (1 - f);
  return r * D.rot;
}

// LimbColor(f, limb) and the heat's shading are look.js: lerp(f^3, flesh, bone) * shade is baked into the
// skins, the blood stain (lower leg) and the heat are overlay tints.

// ---- the belly (ENT:Bundle, ENT:DrawBelly) ----
function bundleOf(morph, seed) {
  if (morph.bundle) return morph.bundle;
  const rand2 = new Rng(seed * 5 + 2);
  const b = { strands: [], tips: [] };
  for (let i = 0; i < STRANDS; i++) {
    const s = {};
    s.phi = rand2.next(0, Math.PI * 2);
    s.span = rand2.next(1.4, 2.4) * Math.PI * (rand2.next() < 0.5 ? -1 : 1);
    s.lat = rand2.next(0.3, 0.68) * Math.PI;
    s.amp = rand2.next(0.1, 0.25) * Math.PI;
    s.waves = rand2.next(1, 2.5);
    s.wave = rand2.next(0, Math.PI * 2);
    s.depth = rand2.next(0.6, 1);
    s.width = rand2.next(0.17, 0.25);
    s.shade = rand2.next(0.8, 1.15);
    s.phase = rand2.next(0, 100);
    s.freq = rand2.next(0.4, 1.2);
    s.taken = 0;
    s.fill = 1;
    s.points = new Array(STRAND_POINTS);
    b.strands.push(s);
  }
  for (let i = 0; i < MOUTH_TIPS; i++) {
    const m = {};
    m.phi = i / MOUTH_TIPS * Math.PI * 2 + rand2.next(-0.2, 0.2);
    m.reach = rand2.next(0.7, 0.9);
    m.width = rand2.next(0.09, 0.13);
    m.shade = rand2.next(0.8, 1.15);
    m.phase = rand2.next(0, 100);
    m.freq = rand2.next(0.6, 1.6);
    m.points = new Array(4);
    b.tips.push(m);
  }
  for (let i = 1; i <= TAKEN_MAX; i++) {
    const s = {};
    s.phi = rand2.next(0, Math.PI * 2);
    s.span = rand2.next(1.2, 2.2) * Math.PI * (rand2.next() < 0.5 ? -1 : 1);
    s.lat = rand2.next(0.25, 0.7) * Math.PI;
    s.amp = rand2.next(0.1, 0.3) * Math.PI;
    s.waves = rand2.next(1, 3);
    s.wave = rand2.next(0, Math.PI * 2);
    s.depth = rand2.next(0.8, 1.05);
    s.width = rand2.next(0.14, 0.22);
    s.shade = rand2.next(1.15, 1.45);
    s.phase = rand2.next(0, 100);
    s.freq = rand2.next(0.6, 1.6);
    s.taken = i;
    s.fill = 1;
    s.points = new Array(STRAND_POINTS);
    b.strands.push(s);
  }
  morph.bundle = b;
  return b;
}

function drawBelly(c, s, morph, tubes) {
  const bundle = bundleOf(morph, c.getSeed());
  const h = s.bodyHeight * D.rot;
  const squeezed = Math.max(MIN_SHRINK / morph.size, 1 - c.getSqueeze());
  const inside = Math.min(c.inside(), TAKEN_MAX);
  const knot = 1 + TAKEN_SWELL * inside;
  const bW = h * BELLY_WIDE * Math.sqrt(squeezed) * knot * (1 + D.jiggle);
  const bT = h * BELLY_TALL * squeezed * knot * (1 - 0.6 * D.jiggle);
  const bFwd = s.fwd, bLeft = s.left, bUp = s.up, bCenter = s.pos;
  const shell = (phi, theta, k) => {
    const rho = Math.sin(theta) * bW * k;
    return bCenter.add(bFwd.scale(Math.cos(phi) * rho * U)).add(bLeft.scale(Math.sin(phi) * rho * U)).add(bUp.scale(Math.cos(theta) * bT * k * U));
  };

  let gape = s.agitation * 0.15;
  const since = D.now - c.getActStart() - PULL_TIME;
  if (c.getAct() === ACT_FEED && since > 0) gape = 0.45 + 0.55 * Math.pow(Math.max(0, Math.sin(since * GULP_RATE * Math.PI * 2)), 2);
  let wave = NaN, pump = 0;
  if (D.whole && c.getAct() === ACT_FEED && since > 0) {
    const cc = (since * GULP_RATE) % 1;
    if (cc > 0.25) {
      const f = (cc - 0.25) / 0.75;
      wave = 1 - f;
      pump = Math.sin(Math.PI * f);
    }
  }
  let idx = 0;
  for (const st of bundle.strands) {
    st.fill = st.taken > 0 ? clamp(inside - (st.taken - 1), 0, 1) : 1;
    if (st.fill <= 0) break;
    for (let i = 0; i < STRAND_POINTS; i++) {
      const u = i / (STRAND_POINTS - 1);
      const phi = st.phi + st.span * u + 0.15 * Math.sin(D.now * st.freq + st.phase + u * 3);
      const theta = clamp(st.lat + st.amp * Math.sin(st.waves * u * Math.PI * 2 + st.wave), 0.12 * Math.PI, MOUTH_THETA);
      const tuck = 1 - 0.45 * Math.max(0, 1 - Math.min(u, 1 - u) / 0.15);
      let k = st.depth * tuck * (1 + 0.04 * Math.sin(D.now * 1.4 + st.phase + u * 6));
      if (!Number.isNaN(wave)) {
        const d = (theta / MOUTH_THETA - wave) / 0.2;
        k *= 1 + BULGE * pump * Math.exp(-d * d);
      }
      st.points[i] = shell(phi, theta, k);
    }
    const kk = st.shade * lerp((st.depth - 0.6) / 0.4, 0.4, 1);
    tubes.draw("belly" + idx++, st.points,
      (f) => st.width * st.fill * bW * (0.4 + 0.6 * Math.pow(Math.sin(Math.PI * f), 0.5)),
      strandLook(LOOK, D.flesh, D.bone, kk, D.heat));
  }
  for (const m of bundle.tips) {
    const o = bFwd.scale(Math.cos(m.phi)).add(bLeft.scale(Math.sin(m.phi)));
    const base = shell(m.phi, MOUTH_THETA - 0.06 * Math.PI, 0.95);
    const len = bW * m.reach;
    const dir = norm(lerpV(gape, o.scale(-0.85).subtract(bUp.scale(0.35)), o.scale(0.45).subtract(bUp)));
    const wob = wobble(D.now, m.phase, m.freq).scale(len * (0.05 + 0.1 * gape) * U);
    m.points[0] = base;
    m.points[1] = base.add(dir.scale(len * 0.35 * U)).subtract(bUp.scale(len * 0.12 * U));
    m.points[2] = base.add(dir.scale(len * 0.7 * U)).add(wob.scale(0.5));
    m.points[3] = base.add(dir.scale(len * U)).add(wob);
    tubes.draw("belly" + idx++, m.points, (f) => m.width * bW * (1 - 0.85 * Math.pow(f, 1.3)),
      legLook(LOOK, D.flesh, D.bone, m.shade, 0, D.heat));
  }
}

// ---- Bedrock: how often the legs are worked out and sent ----
// Java works the legs out every frame on each client, for free on the server. Here the server does it
// and sends every tube as an entity's properties, so a crawler far from everyone (for its size) updates
// its legs every 2nd, 3rd or 4th tick, and a crowd of them shares the work out; the pack glides the
// joints over however long the server took, so they still move smoothly.
const CROWD = 6;
let crowdTick = -1, crowdSize = 0;

/** How many crawlers are drawing legs (counted once a tick, from last tick's). */
function crowd() {
  const t = Clock.tickCount();
  if (crowdTick !== t) {
    crowdTick = t;
    crowdSize = 0;
    for (const o of CRAWLERS.values()) if (o.limbs && o.limbs.drawing) crowdSize++;
  }
  return crowdSize;
}

function lodEvery(dist, size, n) {
  const r = dist / Math.max(1, size);
  const far = r < 16 ? 1 : r < 32 ? 2 : r < 64 ? 3 : 4;
  return far + Math.floor(Math.max(0, n - 1) / CROWD);
}

/** ENT:Draw - once per server tick here. */
export function render(c) {
  const s = state(c);
  const now = c.now;
  const p = c.bodyPos();
  let up = norm(c.bodyUp);
  if (up.lengthSqr() < 0.5) up = UP;
  let facing = c.facing;
  facing = facing.subtract(up.scale(facing.dot(up)));
  if (facing.lengthSqr() < 1e-4) facing = anyUp(up);
  facing = norm(facing);

  heatTick(c, s, now);
  // Nobody near enough to see it: the legs stay as they are (no traces, no writes) until someone is.
  const dist = nearestEye(c.dimension, p).distanceTo(p);
  s.drawing = dist <= 160 + 6 * c.size();
  if (!s.drawing) return;
  if (s.lodPhase === undefined) s.lodPhase = Math.floor(Math.random() * 12);
  const every = lodEvery(dist, c.size(), crowd());
  s.every = every;
  if (every > 1 && (c.tickCount + s.lodPhase) % every !== 0 && s.limbs) return;
  const t0 = P.start();
  updateLimbs(c, s, now, p, facing, up);
  P.stop("limbs.update", t0);
  const morph = s.morph;
  const tubes = s.renderer;
  tubes.begin(p, c.velocityForRender ? c.velocityForRender() : c.vel);
  if (!morph || !s.limbs) {
    tubes.end();
    return;
  }

  D.now = now;
  D.heat = c.heat * (0.85 + 0.15 * Math.sin(now * 23 + Math.sin(now * 7) * 2));
  D.rot = 1;
  D.flesh = c.fleshColor();
  D.bone = c.getVariant() === BLACK && c.getColorOverride() < 0 ? BLACK_BONE : 0xaaa091;
  if (c.getAct() === ACT_DEAD) {
    const rotStart = DEATH_CURL, rotTime = VANISH_TIME - DEATH_CURL;
    D.rot = 1 - smooth(clamp((now - c.getActStart() - rotStart) / rotTime, 0, 1));
    if (D.rot <= 0) {
      tubes.end();
      return;
    }
  }
  D.whole = S.on("integrate");
  const taken = c.getTaken();
  if (s.seenTaken >= 0 && taken > s.seenTaken) heave(s, now, 1);
  s.seenTaken = taken;
  D.jiggle = D.whole ? jiggle(s, now) : 0;
  D.full = 0;
  if (morph.meals) for (const born of morph.meals) D.full += MEAL_GAIN * smooth(Math.min(1, (now - born) / MEAL_FILL));

  for (const limb of morph.legs) {
    const st = s.limbs.get(limb);
    if (!st || !st.points) continue;
    D.drawing = st;
    let pts = st.points;
    if (st.wrap > 0 && st.coil && st.coil[COIL_POINTS - 1]) {
      pts = resample(st.points, COIL_POINTS, st.display);
      st.display = pts;
      const b = smooth(st.wrap);
      for (let i = 0; i < COIL_POINTS; i++) pts[i] = lerpV(b, pts[i], st.coil[i]);
    }
    tubes.draw("leg" + limb.index, pts, (f) => limbRadius(f, limb), legLook(LOOK, D.flesh, D.bone, limb.shade, st.blood, D.heat));
  }
  if (S.on("abdomen")) drawBelly(c, s, morph, tubes);
  tubes.end();
  embers(c, s, now);
}

/** ClientSetup.crawlerTick: the rage's heat, embers and sounds. */
function heatTick(c, s, now) {
  const left = c.getRageUntil() - now;
  const want = left > 0 ? Math.min(1, left / HEAT_FADE) : 0;
  c.heat = approach(c.heat, want, 0.05 * HEAT_RISE);
  // RAGE_LOOP (fire) and BREATH_LOOP (knocked out): Bedrock has no looping sound for a script, so the
  // sound is played again as each one ends
  const raging = left > 0 && c.getAct() !== ACT_DEAD;
  const out = c.getAct() === ACT_OUT;
  if ((raging || out) && now >= s.nextLoop) {
    s.nextLoop = now + (raging ? 1.0 : 1.6);
    if (raging) Effects.play(c.dimension, c.bodyPos(), SND.BLAZE_BURN, 1, 1.2);
    if (out) Effects.play(c.dimension, c.bodyPos(), SND.FOX_SLEEP, 0.6, 1.5);
  }
}

function embers(c, s, now) {
  const heat = c.heat;
  if (heat <= 0 || !s.limbs) return;
  const n = Math.min(4, Math.floor(heat * 2 + Math.random()));
  const all = [...s.limbs.values()].filter((l) => l.points && l.points.length);
  for (let i = 0; i < n && all.length; i++) {
    const st = all[nextInt(all.length)];
    const p = st.points[nextInt(st.points.length)];
    Effects.particle(c.dimension, Math.random() < 0.5 ? "minecraft:basic_flame_particle" : "minecraft:candle_flame_particle", p);
  }
}

/** A random point on one of its legs (the embers of a rage). */
export function randomLegPoint(c) {
  const s = c.limbs;
  if (!s || !s.limbs || !s.limbs.size) return null;
  const all = [...s.limbs.values()];
  const st = all[nextInt(all.length)];
  if (!st.points || !st.points.length) return null;
  return st.points[nextInt(st.points.length)];
}

export function removeAll(c) {
  if (c.limbs && c.limbs.renderer) c.limbs.renderer.removeAll();
}
