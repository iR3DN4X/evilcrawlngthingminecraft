// Morph.java (sh_morph.lua, sh_ik.lua): the creature grown from a seed. Same generator, same call
// order, so a seed gives the same legs as in Garry's Mod and in the Java mod. Lengths are in Hammer
// units (times U for blocks). Leg roots are in the body's own frame: x forward, y left, z up.

import { Vec3 } from "./lib/vec.js";
import { angleDiff, norm } from "./lib/m.js";

/** Share of the usual legs a runt (the stillborn crawler from a broken egg) grows. */
export const RUNT_LEGS = 0.25;

/** EvilCrawler.Rng: Park-Miller minimal standard, as the Lua writes it. (All products stay < 2^53.) */
export class Rng {
  constructor(seed) {
    const m = ((seed % 2147483646) + 2147483646) % 2147483646;
    this.s = m + 1;
  }

  next(a, b) {
    this.s = (this.s * 16807) % 2147483647;
    const r = (this.s - 1) / 2147483646.0;
    if (a === undefined) return r;
    return a + r * (b - a);
  }

  nextInt(a, b) {
    return Math.floor(this.next(a, b + 1));
  }
}

export class Leg {
  constructor(index, root, angle, spread, segments, lengths, length, width, stepDistance, stepTime, stepHeight, pitch, phase, freq, shade) {
    this.index = index;
    this.root = root;
    this.angle = angle;
    this.spread = spread;
    this.segments = segments;
    this.lengths = lengths;
    this.length = length;
    this.width = width;
    this.stepDistance = stepDistance;
    this.stepTime = stepTime;
    this.stepHeight = stepHeight;
    this.pitch = pitch;
    this.phase = phase;
    this.freq = freq;
    this.shade = shade;
    this.neighbours = [];
    this.baseLength = length;
    this.baseLengths = lengths.slice();
    this.baseRoot = root;
    this.baseWidth = width;
    this.baseStepDistance = stepDistance;
    this.baseStepHeight = stepHeight;
  }
}

function onSphere(rand, r, minZ, maxZ) {
  const yaw = rand.next(0, 360) * Math.PI / 180;
  const z = rand.next(minZ, maxZ);
  const flat = Math.sqrt(1 - z * z);
  return new Vec3(Math.cos(yaw) * flat * r, Math.sin(yaw) * flat * r, z * r);
}

function segments(rand, count, total) {
  const lengths = [];
  let sum = 0;
  for (let i = 0; i < count; i++) {
    lengths[i] = rand.next(0.6, 1.4);
    sum += lengths[i];
  }
  for (let i = 0; i < count; i++) lengths[i] = lengths[i] / sum * total;
  return lengths;
}

export class Morph {
  constructor(churn, phase) {
    this.legs = [];
    this.churn = churn;
    this.phase = phase;
    this.height = 0;
    this.baseHeight = 0;
    this.size = 1;
    /** the meal swell of each eaten part (born times), see the limb renderer */
    this.meals = [];
    /** the belly's strands and mouth tips, built on first draw */
    this.bundle = null;
  }

  /** EvilCrawler.Grow(seed, legShare). legShare below 1 (a runt) grows fewer legs, never below two. */
  static grow(seed, legShare) {
    const rand = new Rng(seed);
    const churn = rand.next(-30, 30);
    const phase = rand.next(0, 100);
    const creature = new Morph(churn, phase);

    let count = rand.nextInt(8, 12);
    if (legShare < 1) count = Math.max(2, Math.floor(count * legShare + 0.5));
    let reach = 0;
    for (let i = 1; i <= count; i++) {
      const segs = rand.nextInt(3, 5);
      const length = rand.next(150, 230);
      reach += length;
      const r = rand.next(3, 7);
      const root = onSphere(rand, r, -0.5, 1);
      const angle = (i - 1) / count * 360 + rand.next(-14, 14);
      const spread = rand.next(0.45, 0.65);
      const lengths = segments(rand, segs, length);
      const width = rand.next(2.5, 4.5);
      const stepDistance = rand.next(35, 65);
      const stepTime = rand.next(0.2, 0.34);
      const stepHeight = rand.next(20, 45);
      const pitch = rand.nextInt(55, 120);
      const legPhase = rand.next(0, 100);
      const freq = rand.next(0.6, 2.4);
      const shade = rand.next(0.75, 1.2);
      creature.legs.push(new Leg(i - 1, root, angle, spread, segs, lengths, length, width, stepDistance, stepTime,
        stepHeight, pitch, legPhase, freq, shade));
    }
    creature.height = reach / count * 0.36;
    creature.baseHeight = creature.height;

    const gap = 360.0 / count * 1.6;
    for (const leg of creature.legs) {
      for (const other of creature.legs) {
        if (other !== leg && Math.abs(angleDiff(leg.angle, other.angle)) < gap) leg.neighbours.push(other);
      }
    }
    return creature;
  }

  /** EvilCrawler.Swell(creature, size) */
  swell(size) {
    this.size = size;
    const girth = Math.pow(size, 1.5);
    for (const leg of this.legs) {
      leg.length = leg.baseLength * size;
      for (let i = 0; i < leg.baseLengths.length; i++) leg.lengths[i] = leg.baseLengths[i] * size;
      leg.root = leg.baseRoot.scale(size);
      leg.width = leg.baseWidth * girth;
      leg.stepDistance = leg.baseStepDistance * size;
      leg.stepHeight = leg.baseStepHeight * size;
    }
    this.height = this.baseHeight * size;
  }
}

/** EvilCrawler.SolveChain (sh_ik.lua): FABRIK, root pinned, tip on the target. */
export function solveChain(points, lengths, root, target, iterations) {
  const n = points.length;
  for (let it = 0; it < iterations; it++) {
    points[n - 1] = target;
    for (let i = n - 2; i >= 0; i--) {
      points[i] = points[i + 1].add(norm(points[i].subtract(points[i + 1])).scale(lengths[i]));
    }
    points[0] = root;
    for (let i = 1; i < n; i++) {
      points[i] = points[i - 1].add(norm(points[i].subtract(points[i - 1])).scale(lengths[i - 1]));
    }
  }
}
