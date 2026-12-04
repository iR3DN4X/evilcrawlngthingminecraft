// Trace.java: util.TraceLine for Minecraft, blocks only (the crawler's own trace skips players, NPCs,
// ragdolls and debris). MASK_SOLID is a block's collision shape, MASK_OPAQUE its visual shape.
//
// Java's level.clip is reproduced in script, on the block shapes of blocks.js: the ray walks the
// blocks it passes through in order (Amanatides-Woo), and the first block whose shape it meets is the
// hit. Like VoxelShape.clip, a ray whose start (nudged 0.001 of the way along) is already inside a
// block's shape is "inside" - startSolid, hit at the start, the normal facing back along the ray.

import { Vec3 } from "./vec.js";
import { UP } from "./m.js";
import { blocksOf } from "./blocks.js";

export const Mask = { SOLID: "solid", OPAQUE: "opaque" };

export class Hit {
  constructor(from, to) {
    this.hit = false;
    this.startSolid = false;
    this.noDraw = false;
    this.start = from;
    this.end = to;
    this.pos = to;
    this.normal = UP;
    this.fraction = 1;
    this.block = null;   // {x, y, z}
    this.info = null;    // BlockInfo
  }

  isDoor() {
    return !!this.info && this.info.door;
  }

  /** The doors that swing: a crawler can't grip them (SWINGS). */
  isSwinging() {
    return !!this.info && this.info.swinging;
  }
}

const MAX_CELLS = 512;

/** Trace.line(level, from, to[, mask]); level is a Bedrock Dimension. */
export function line(dimension, from, to, mask = Mask.SOLID) {
  const h = new Hit(from, to);
  const dx = to.x - from.x, dy = to.y - from.y, dz = to.z - from.z;
  const len2 = dx * dx + dy * dy + dz * dz;
  if (len2 < 1e-10) return h;
  const w = blocksOf(dimension);
  const opaque = mask === Mask.OPAQUE;

  let x = Math.floor(from.x), y = Math.floor(from.y), z = Math.floor(from.z);
  const ex = Math.floor(to.x), ey = Math.floor(to.y), ez = Math.floor(to.z);
  const sx = dx > 0 ? 1 : dx < 0 ? -1 : 0, sy = dy > 0 ? 1 : dy < 0 ? -1 : 0, sz = dz > 0 ? 1 : dz < 0 ? -1 : 0;
  const tdx = sx !== 0 ? Math.abs(1 / dx) : Infinity, tdy = sy !== 0 ? Math.abs(1 / dy) : Infinity, tdz = sz !== 0 ? Math.abs(1 / dz) : Infinity;
  let tmx = sx > 0 ? (x + 1 - from.x) * tdx : sx < 0 ? (from.x - x) * tdx : Infinity;
  let tmy = sy > 0 ? (y + 1 - from.y) * tdy : sy < 0 ? (from.y - y) * tdy : Infinity;
  let tmz = sz > 0 ? (z + 1 - from.z) * tdz : sz < 0 ? (from.z - z) * tdz : Infinity;

  // the nudged start (VoxelShape.clip's inside test)
  const nx = from.x + dx * 0.001, ny = from.y + dy * 0.001, nz = from.z + dz * 0.001;

  for (let i = 0; i < MAX_CELLS; i++) {
    const info = w.cell(x, y, z);
    const shapes = shapesFor(info, opaque);
    if (shapes.length) {
      if (i === 0) {
        for (const b of shapes) {
          if (nx >= x + b[0] && nx < x + b[3] && ny >= y + b[1] && ny < y + b[4] && nz >= z + b[2] && nz < z + b[5]) {
            fill(h, info, x, y, z);
            h.startSolid = true;
            h.pos = from;
            h.fraction = 0;
            h.normal = nearestOpposite(dx, dy, dz);
            return h;
          }
        }
      }
      let best = Infinity, bn = null;
      for (let k = 0; k < shapes.length; k++) {
        const b = shapes[k];
        if (clipBox(from, dx, dy, dz, x + b[0], y + b[1], z + b[2], x + b[3], y + b[4], z + b[5]) && clipT < best) {
          best = clipT;
          bn = clipN;
        }
      }
      if (bn) {
        fill(h, info, x, y, z);
        h.pos = new Vec3(from.x + dx * best, from.y + dy * best, from.z + dz * best);
        h.normal = bn;
        h.fraction = best;
        return h;
      }
    }
    if (x === ex && y === ey && z === ez) break;
    if (tmx < tmy) {
      if (tmx < tmz) {
        if (tmx > 1) break;
        x += sx;
        tmx += tdx;
      } else {
        if (tmz > 1) break;
        z += sz;
        tmz += tdz;
      }
    } else if (tmy < tmz) {
      if (tmy > 1) break;
      y += sy;
      tmy += tdy;
    } else {
      if (tmz > 1) break;
      z += sz;
      tmz += tdz;
    }
  }
  return h;
}

function fill(h, info, x, y, z) {
  h.hit = true;
  h.info = info;
  h.block = { x, y, z };
  h.noDraw = info.noDraw;
}

/** Unloaded blocks stop everything (a crawler never walks off into a chunk that isn't there). */
function shapesFor(info, opaque) {
  if (!info.loaded) return UNLOADED_SHAPE;
  if (opaque && info.seeThrough) return EMPTY;
  return info.shapes;
}
const UNLOADED_SHAPE = [[0, 0, 0, 1, 1, 1]];
const EMPTY = [];

const NORMALS = {
  px: new Vec3(1, 0, 0), nx: new Vec3(-1, 0, 0),
  py: new Vec3(0, 1, 0), ny: new Vec3(0, -1, 0),
  pz: new Vec3(0, 0, 1), nz: new Vec3(0, 0, -1),
};

function nearestOpposite(dx, dy, dz) {
  const ax = Math.abs(dx), ay = Math.abs(dy), az = Math.abs(dz);
  if (ax >= ay && ax >= az) return dx > 0 ? NORMALS.nx : NORMALS.px;
  if (ay >= az) return dy > 0 ? NORMALS.ny : NORMALS.py;
  return dz > 0 ? NORMALS.nz : NORMALS.pz;
}

// AABB.clip, without allocating: the result is left in clipT / clipN (module state; QuickJS is far
// slower than a JIT, and this runs for every block shape a trace meets).
let clipT = Infinity, clipN = null;
let cfx = 0, cfy = 0, cfz = 0, cdx = 0, cdy = 0, cdz = 0, bx0 = 0, by0 = 0, bz0 = 0, bx1 = 0, by1 = 0, bz1 = 0;

function face(t, normal, axis) {
  if (!(t >= 0 && t <= 1 && t < clipT)) return;
  const e = 1e-7;
  if (axis !== 0) {
    const px = cfx + cdx * t;
    if (px < bx0 - e || px > bx1 + e) return;
  }
  if (axis !== 1) {
    const py = cfy + cdy * t;
    if (py < by0 - e || py > by1 + e) return;
  }
  if (axis !== 2) {
    const pz = cfz + cdz * t;
    if (pz < bz0 - e || pz > bz1 + e) return;
  }
  clipT = t;
  clipN = normal;
}

/** The entering face the segment from + t*d (t in 0..1) meets first: true, with clipT / clipN. */
function clipBox(from, dx, dy, dz, x0, y0, z0, x1, y1, z1) {
  cfx = from.x; cfy = from.y; cfz = from.z;
  cdx = dx; cdy = dy; cdz = dz;
  bx0 = x0; by0 = y0; bz0 = z0; bx1 = x1; by1 = y1; bz1 = z1;
  clipT = Infinity;
  clipN = null;
  if (dx > 1e-7) face((x0 - cfx) / dx, NORMALS.nx, 0);
  else if (dx < -1e-7) face((x1 - cfx) / dx, NORMALS.px, 0);
  if (dy > 1e-7) face((y0 - cfy) / dy, NORMALS.ny, 1);
  else if (dy < -1e-7) face((y1 - cfy) / dy, NORMALS.py, 1);
  if (dz > 1e-7) face((z0 - cfz) / dz, NORMALS.nz, 2);
  else if (dz < -1e-7) face((z1 - cfz) / dz, NORMALS.pz, 2);
  return clipN !== null;
}

/** util.PointContents(at) has water (or lava) in it: inside a water block, under its surface. */
export function wet(dimension, at) {
  const w = blocksOf(dimension);
  const x = Math.floor(at.x), y = Math.floor(at.y), z = Math.floor(at.z);
  const info = w.cell(x, y, z);
  if (!info.loaded || !(info.liquid || info.waterlogged)) return false;
  return at.y <= y + info.fluidHeight + 1e-3;
}

/** No block shape in the box (level.noCollision), box in world coords. */
export function noCollision(dimension, x0, y0, z0, x1, y1, z1) {
  const w = blocksOf(dimension);
  for (let x = Math.floor(x0); x <= Math.floor(x1 - 1e-9); x++) {
    for (let y = Math.floor(y0); y <= Math.floor(y1 - 1e-9); y++) {
      for (let z = Math.floor(z0); z <= Math.floor(z1 - 1e-9); z++) {
        const info = w.cell(x, y, z);
        if (!info.loaded) return false;
        for (const b of info.shapes) {
          if (x + b[3] > x0 && x + b[0] < x1 && y + b[4] > y0 && y + b[1] < y1 && z + b[5] > z0 && z + b[2] < z1) return false;
        }
      }
    }
  }
  return true;
}
