// How a tube is coloured on Bedrock (Bedrock-only: Java tints every ring of a leg as it draws it).
//
// A custom entity's render-controller tint is ignored by the game (round 1 drew every crawler in the
// texture's own white-ish grey), so the colours are BAKED into skins (data/skins.js, made by gen-rp.py):
// the flesh texture coloured exactly like a Java leg, lerp(f^3, flesh, bone) * shade from root to tip, for
// the default flesh, the black variant and the 16 dyes, in three shades. On top of the skin, each half of
// a tube (the upper leg, segments 0-8, and the lower leg, 9-13, where Java's blood stain goes) gets an
// OVERLAY tint (render controller overlay_color, which the game does apply: creepers flash with it):
//   result = (1 - a) * skin + a * colour
// for the rage's heat, the blood stain, the belly strands' own shading, and flesh colours no skin has.
// A tint is packed 5 bits each of r, g, b and a into one int property (0 = none).

import { PALETTES, SHADES, SHADE_EDGES, TEX_AVG } from "./data/skins.js";
import { clamp, lerp } from "./lib/m.js";

const HOT = [255, 60, 15], WHITE_HOT = [255, 210, 140], BLOOD = [80, 6, 8];
// Java's heat colour is lerp(f^2, HOT, WHITE_HOT); the average of f^2 over each half of a tube
const HEAT_T = [0.138, 0.685];
/** How much of a flesh colour the lower half of a leg shows (the rest is bone): 1 - mean of f^3 there. */
const LOWER_FLESH = 0.42;
/** The average Java blood stain over the lower half: clamp((f - 0.55) / 0.3, 0, 1). */
const LOWER_STAIN = 0.8;
const MAX_HEAT = 0.9;

export function shadeLevel(s) {
  return s < SHADE_EDGES[0] ? 0 : s < SHADE_EDGES[1] ? 1 : 2;
}

/** "Redmean" colour distance (0..~765): close to how different two colours look. */
function distance(a, b) {
  const r1 = (a >> 16) & 255, g1 = (a >> 8) & 255, b1 = a & 255;
  const r2 = (b >> 16) & 255, g2 = (b >> 8) & 255, b2 = b & 255;
  const rm = (r1 + r2) / 2, dr = r1 - r2, dg = g1 - g2, db = b1 - b2;
  return Math.sqrt((2 + rm / 256) * dr * dr + 4 * dg * dg + (2 + (255 - rm) / 256) * db * db);
}

const palettes = new Map();

/** The skin palette for a flesh and bone colour: exact for the default, the black variant and the dyes;
 *  otherwise the nearest one, with how strongly to tint it toward the real colour. */
export function paletteOf(flesh, bone) {
  const key = flesh * 16777216 + bone;
  let p = palettes.get(key);
  if (p) return p;
  let best = 0, bd = Infinity;
  for (let i = 0; i < PALETTES.length; i++) {
    const P = PALETTES[i];
    const d = distance(P.flesh, flesh) + 0.25 * distance(P.bone, bone);
    if (d < bd) {
      bd = d;
      best = i;
    }
  }
  p = {
    index: best,
    // a near colour gets a light tint, a far one a strong one (kept below 1 so the fibres still show)
    alpha: bd < 1 ? 0 : clamp(bd / 160, 0.12, 0.8),
    r: ((flesh >> 16) & 255) / 255 * TEX_AVG[0],
    g: ((flesh >> 8) & 255) / 255 * TEX_AVG[1],
    b: (flesh & 255) / 255 * TEX_AVG[2],
  };
  if (palettes.size > 256) palettes.clear();
  palettes.set(key, p);
  return p;
}

/** An overlay being built up: the result is (1 - a) * base + a * (r, g, b), all 0..1. */
class Overlay {
  constructor() {
    this.r = 0;
    this.g = 0;
    this.b = 0;
    this.a = 0;
  }

  reset() {
    this.r = this.g = this.b = this.a = 0;
    return this;
  }

  /** Then mix toward (r, g, b) by beta. */
  mix(r, g, b, beta) {
    if (!(beta > 0)) return this;
    if (beta > 1) beta = 1;
    const na = 1 - (1 - this.a) * (1 - beta);
    const k = (1 - beta) * this.a;
    this.r = (k * this.r + beta * r) / na;
    this.g = (k * this.g + beta * g) / na;
    this.b = (k * this.b + beta * b) / na;
    this.a = na;
    return this;
  }

  /** Toward a 0..255 colour as the flesh texture shows it (that colour times the texture's average). */
  mixTex(c, scale, beta) {
    return this.mix(c[0] / 255 * TEX_AVG[0] * scale, c[1] / 255 * TEX_AVG[1] * scale, c[2] / 255 * TEX_AVG[2] * scale, beta);
  }

  heat(heat, part) {
    if (!(heat > 0)) return this;
    const t = HEAT_T[part];
    const c = [lerp(t, HOT[0], WHITE_HOT[0]), lerp(t, HOT[1], WHITE_HOT[1]), lerp(t, HOT[2], WHITE_HOT[2])];
    return this.mixTex(c, 1, Math.min(heat, MAX_HEAT));
  }

  int() {
    const a = Math.round(this.a * 31);
    if (a <= 0) return 0;
    const q = (v) => clamp(Math.round(v * 31), 0, 31);
    return ((q(this.r) * 32 + q(this.g)) * 32 + q(this.b)) * 32 + a;
  }
}

const OV = new Overlay();

/** A leg or a mouth tip: Java's lerp(f^3, flesh, bone) * shade, the blood stain on the lower leg, the heat. */
export function legLook(out, flesh, bone, shade, blood, heat) {
  const pal = paletteOf(flesh, bone);
  out.skin = pal.index * SHADES.length + shadeLevel(shade);
  OV.reset();
  if (pal.alpha > 0) OV.mix(pal.r * shade, pal.g * shade, pal.b * shade, pal.alpha);
  out.o1 = OV.heat(heat, 0).int();
  OV.reset();
  if (pal.alpha > 0) OV.mix(pal.r * shade, pal.g * shade, pal.b * shade, pal.alpha * LOWER_FLESH);
  if (blood > 0) OV.mixTex(BLOOD, shade, blood * LOWER_STAIN);
  out.o2 = OV.heat(heat, 1).int();
  return out;
}

/** A belly strand: the flesh colour times k all along it (no bone end), and the heat. */
export function strandLook(out, flesh, bone, k, heat) {
  const pal = paletteOf(flesh, bone);
  const lvl = shadeLevel(k);
  const L = SHADES[lvl];
  out.skin = pal.index * SHADES.length + lvl;
  // a black overlay darkens a texture exactly: (1 - a) * skin
  const dark = k < L ? 1 - k / L : 0;
  OV.reset().mix(0, 0, 0, dark);
  if (pal.alpha > 0) OV.mix(pal.r * k, pal.g * k, pal.b * k, pal.alpha);
  out.o1 = OV.heat(heat, 0).int();
  // the skin turns to bone toward its end, which a strand doesn't: mostly the flesh colour there
  OV.reset().mix(0, 0, 0, dark).mix(pal.r * k, pal.g * k, pal.b * k, 0.85);
  out.o2 = OV.heat(heat, 0).int();
  return out;
}

/** For tests: an overlay int back to [r, g, b, a] (0..1). */
export function unpackOverlay(v) {
  return [Math.floor(v / 32768) / 31, (Math.floor(v / 1024) % 32) / 31, (Math.floor(v / 32) % 32) / 31, (v % 32) / 31];
}
