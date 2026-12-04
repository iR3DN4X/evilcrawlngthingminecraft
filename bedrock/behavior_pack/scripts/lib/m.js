// M.java: Garry's Mod's maths in Minecraft space, unchanged.
//
// Units: the Lua works in Hammer units, the player 72 tall; Minecraft's player is 1.8, so one unit is
// 1/40 block (U). Constants stay written in Hammer units and are multiplied by U where used.
// Axes: Garry's Mod is Z-up, Minecraft Y-up; a vertical Lua component is v.y here. Directions in a
// body's own frame (fwd, left, up) are unchanged.

import { Vec3 } from "./vec.js";

export const U = 1.0 / 40.0;
export const UP = new Vec3(0, 1, 0);
export const ZERO = Vec3.ZERO;

export function clamp(v, lo, hi) {
  return v < lo ? lo : v > hi ? hi : v;
}

/** Lerp(t, a, b) for numbers. */
export function lerp(t, a, b) {
  return a + (b - a) * t;
}

/** LerpVector(t, a, b) */
export function lerpV(t, a, b) {
  return new Vec3(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t, a.z + (b.z - a.z) * t);
}

/** math.Approach(cur, target, inc) */
export function approach(cur, target, inc) {
  inc = Math.abs(inc);
  if (cur < target) return Math.min(cur + inc, target);
  if (cur > target) return Math.max(cur - inc, target);
  return target;
}

/** The Lua Smooth(t) */
export function smooth(t) {
  return t * t * (3 - 2 * t);
}

/** math.Rand(a, b) */
export function rand(a, b) {
  return a + Math.random() * (b - a);
}

/** math.random(a, b), inclusive (Java M.randInt(r, a, b)). */
export function randInt(a, b) {
  if (b < a) return a;
  return a + Math.floor(Math.random() * (b - a + 1));
}

/** random.nextInt(n): 0..n-1 */
export function nextInt(n) {
  return Math.floor(Math.random() * n);
}

/** VectorRand(): every component in -1..1 (not normalised). */
export function vectorRand() {
  return new Vec3(Math.random() * 2 - 1, Math.random() * 2 - 1, Math.random() * 2 - 1);
}

/** math.NormalizeAngle */
export function normalizeAngle(a) {
  return (((a + 180) % 360) + 360) % 360 - 180;
}

/** math.AngleDifference(a, b) */
export function angleDiff(a, b) {
  const diff = normalizeAngle(a - b);
  if (diff < 180) return diff;
  return diff - 360;
}

/** math.Round(x, places) */
export function round(x, places) {
  const m = Math.pow(10, places);
  return Math.floor(x * m + 0.5) / m;
}

export function v(x, y, z) {
  return new Vec3(x, y, z);
}

/** v - up * v:Dot(up) */
export function flat(vv, up) {
  return vv.subtract(up.scale(vv.dot(up)));
}

/** GetNormalized(): the zero vector stays zero. */
export function norm(vv) {
  const l = vv.length();
  return l < 1e-9 ? Vec3.ZERO : new Vec3(vv.x / l, vv.y / l, vv.z / l);
}

/** The Lua Rotate(v, axis, angle): Rodrigues around a unit axis. */
export function rotate(vv, axis, angle) {
  const c = Math.cos(angle), s = Math.sin(angle);
  return vv.scale(c).add(axis.cross(vv).scale(s)).add(axis.scale(axis.dot(vv) * (1 - c)));
}

/** The Lua Turn(up, facing, n, t): swings up toward n by fraction t, carrying facing. [up, facing] */
export function turn(up, facing, n, t) {
  let axis = up.cross(n);
  const s = axis.length(), c = up.dot(n);
  if (s < 1e-4) {
    if (c > 0) return [up, facing];
    axis = facing;
  } else {
    axis = axis.scale(1 / s);
  }
  const angle = Math.atan2(s, c) * t;
  return [norm(rotate(up, axis, angle)), norm(rotate(facing, axis, angle))];
}

/** A unit vector square to d, the way d:Angle():Up() picks one. */
export function anyUp(d) {
  const n = norm(d);
  const ref = Math.abs(n.y) < 0.999 ? UP : new Vec3(-1, 0, 0);
  const u = norm(ref.subtract(n.scale(n.dot(ref))));
  return u.lengthSqr() < 1e-8 ? new Vec3(1, 0, 0) : u;
}

/** A unit vector square to d, the way d:Angle():Right() picks one. */
export function anyRight(d) {
  const n = norm(d);
  const r = n.cross(anyUp(n));
  return r.lengthSqr() < 1e-8 ? new Vec3(0, 0, 1) : norm(r);
}

/** Flesh.CatmullRom */
export function catmullRom(p0, p1, p2, p3, t) {
  const t2 = t * t, t3 = t2 * t;
  const x = (p1.x * 2 + (p2.x - p0.x) * t + (p0.x * 2 - p1.x * 5 + p2.x * 4 - p3.x) * t2 + (p1.x * 3 - p0.x - p2.x * 3 + p3.x) * t3) * 0.5;
  const y = (p1.y * 2 + (p2.y - p0.y) * t + (p0.y * 2 - p1.y * 5 + p2.y * 4 - p3.y) * t2 + (p1.y * 3 - p0.y - p2.y * 3 + p3.y) * t3) * 0.5;
  const z = (p1.z * 2 + (p2.z - p0.z) * t + (p0.z * 2 - p1.z * 5 + p2.z * 4 - p3.z) * t2 + (p1.z * 3 - p0.z - p2.z * 3 + p3.z) * t3) * 0.5;
  return new Vec3(x, y, z);
}

/** The client's Wobble(t, phase, freq), a noise vector. */
export function wobble(t, phase, freq) {
  return new Vec3(
    Math.sin(t * freq + phase) + 0.5 * Math.sin(t * freq * 2.3 + phase * 1.7),
    Math.sin(t * freq * 0.9 + phase * 3.3) + 0.5 * Math.sin(t * freq * 3.1 + phase * 0.6),
    Math.sin(t * freq * 1.3 + phase * 2.1) + 0.5 * Math.sin(t * freq * 2.9 + phase));
}

/** util.DistanceToLine(from, to, p) */
export function distToSegment(from, to, p) {
  const d = to.subtract(from);
  const len2 = d.lengthSqr();
  if (len2 < 1e-12) return p.distanceTo(from);
  const t = clamp(p.subtract(from).dot(d) / len2, 0, 1);
  return p.distanceTo(from.add(d.scale(t)));
}

/** Exponential smoothing factor 1 - exp(-dt * rate). */
export function ease(dt, rate) {
  return 1 - Math.exp(-dt * rate);
}

export const toRadians = (d) => d * Math.PI / 180;
export const toDegrees = (r) => r * 180 / Math.PI;

/** Java's Math.floorMod for integers. */
export function floorMod(a, b) {
  return ((a % b) + b) % b;
}
