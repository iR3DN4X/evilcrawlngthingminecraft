// shared.lua (CrawlerBody.java's statics): the acts, the timings, the six parts a body is eaten in.

import { floorMod } from "../lib/m.js";

export const ACT_NONE = 0, ACT_STRIKE = 1, ACT_DRAG = 2, ACT_FEED = 3, ACT_GRAPPLE = 4, ACT_STUN = 5,
  ACT_SEAR = 6, ACT_OUT = 7, ACT_DEAD = 8;
export const CORPSE_TIME = 60, ROT_TIME = 4, STUN_TIME = 3, STRIKE_WINDUP = 0.4, STRIKE_LUNGE = 0.08,
  WRAP_TIME = 0.15, PULL_TIME = 2, SEAR_TIME = 0.3, GRAVITY = 600;
export const FEEDERS = 4;
export const BITE_JAB = 0.5, BITE_IN = 0.56, BITE_RIP = 0.82, LUMP_TIME = 1.2, STROKE_PUSH = 0.3, GULP_RATE = 1.7;
export const BELLY_WIDE = 0.32, BELLY_TALL = 0.26;
export const SLURP_TIME = 0.9, TAKEN_GROW = 0.25, TAKEN_WITS = 0.06;
export const TAKEN_MAX = 10;
/** How long the body lingers after it dies: legs curl (1.5 s), it rots away, then it vanishes. */
export const VANISH_TIME = 2.6;

export const NORMAL = 0, BLACK = 1;
/** The black variant's flesh, and the darker bone its leg tips fade to. */
export const BLACK_FLESH = 0x1e1a1c, BLACK_BONE = 0x4a4542;

class Part {
  constructor(grip, bones, rips, size) {
    this.grip = grip;
    const b = [...grip];
    for (const x of bones) if (!b.includes(x)) b.push(x);
    this.bites = b;
    this.rips = rips;
    this.size = size;
  }
}

/** The six parts a body is eaten in (EvilCrawler.PARTS). */
export const PARTS = [
  new Part(["Head1"], ["Neck1"], 6, 3.4),
  new Part(["Spine2"], ["Spine4"], 8, 4.6),
  new Part(["Spine2"], ["Spine2", "Spine1"], 8, 4.6),
  new Part(["Pelvis"], ["Spine", "Pelvis"], 8, 3.8),
  new Part(["L_Thigh", "R_Thigh"], ["L_Thigh", "R_Thigh"], 6, 3),
  new Part(["L_Calf", "R_Calf"], [], 5, 2.5),
];
export const TORSO_BITES = ["Spine2", "Spine1", "Spine", "Pelvis"];

/** EvilCrawler.Stroke(seed, t) -> [n, u] */
export function stroke(seed, t) {
  const x = t / (0.7 + floorMod(seed, 7) * 0.05) + floorMod(seed, 11) / 11.0;
  const n = Math.floor(x);
  return [n, x - n];
}

/** EvilCrawler.BiteCycle(k, t) -> [n, u] */
export function biteCycle(k, t) {
  const x = t / (1.3 + k * 0.29) - k * 0.37;
  const n = Math.floor(x);
  return [n, x - n];
}

/** EvilCrawler.BiteBone(seed, k, n, part), part 1..6 or 0 for the torso. */
export function biteBone(seed, k, n, part) {
  const bones = part > 0 ? PARTS[part - 1].bites : TORSO_BITES;
  return bones[floorMod(seed + k * 7 + n * 5, bones.length)];
}
