// Fire on the crawler, as Java's Entity.baseTick gives it to any mob (Bedrock-only file: Java gets this
// from the game). Java's crawler is a noPhysics mob, so fire BLOCKS never touch it (they act from
// Entity.move), but its box is checked against fluids every tick:
//   - touching water puts it out (clearFire),
//   - touching lava sets it alight for 15 seconds (igniteForSeconds) and hurts it 4, with the burn sound,
//   - alight, it takes 1 every second (not while in lava, which already hurts),
// and the game draws the vanilla flames over its box. On Bedrock the crawler entity's collision box is a
// 0.01-block speck (the hit box is a custom_hit_test), so the game would burn and draw flames on the
// speck: here the script does it on the Java box (centred on the body point, half size BodyHeight * 0.9),
// and draws the flames with the game's own flame atlas (particle evilcrawler:burn, sized to the box).
// Fire Aspect, flame arrows and lightning set the Bedrock entity alight: that is picked up as burning too.

import { MolangVariableMap } from "@minecraft/server";
import { U } from "./lib/m.js";
import { blocksOf } from "./lib/blocks.js";
import * as Effects from "./effects.js";
import { ACT_DEAD } from "./crawler/consts.js";

const IGNITE_TICKS = 300;     // igniteForSeconds(15)
const LAVA_DAMAGE = 4;
const FIRE_DAMAGE = 1;
const MAX_SAMPLES = 5;        // per axis, for a big crawler's box
const FLAME = "evilcrawler:burn";

/** The Java box's half size (getDefaultDimensions). */
export function boxRadius(c) {
  return Math.max(0.3, c.bodyHeight() * 0.9 * U);
}

/** Which fluids the box touches: Java's updateFluidHeightAndDoFluidPushing for water and for lava. */
function fluids(c, p, r) {
  const w = blocksOf(c.dimension);
  const x0 = p.x - r, y0 = p.y - r, z0 = p.z - r, x1 = p.x + r, y1 = p.y + r, z1 = p.z + r;
  const cx0 = Math.floor(x0), cy0 = Math.floor(y0), cz0 = Math.floor(z0);
  const cx1 = Math.floor(x1 - 1e-6), cy1 = Math.floor(y1 - 1e-6), cz1 = Math.floor(z1 - 1e-6);
  // a big box is sampled (lava is never thinner than a block, so a step of a block or two misses little)
  const sx = Math.max(1, Math.ceil((cx1 - cx0 + 1) / MAX_SAMPLES));
  const sy = Math.max(1, Math.ceil((cy1 - cy0 + 1) / MAX_SAMPLES));
  const sz = Math.max(1, Math.ceil((cz1 - cz0 + 1) / MAX_SAMPLES));
  let water = false, lava = false;
  for (let y = cy0; y <= cy1; y += sy) {
    for (let x = cx0; x <= cx1; x += sx) {
      for (let z = cz0; z <= cz1; z += sz) {
        const b = w.cell(x, y, z);
        if (!b.loaded || b.fluidHeight <= 0) continue;
        if (y + b.fluidHeight < y0) continue;   // the surface is below the box
        if (b.lava) lava = true;
        else if (b.water) water = true;
        if (lava && water) return [water, lava];
      }
    }
  }
  return [water, lava];
}

/** Once per server tick, after the crawler moved. */
export function tick(c) {
  if (c.fireTicks === undefined) c.fireTicks = 0;
  const p = c.bodyPos();
  const r = boxRadius(c);
  const dead = c.getAct() === ACT_DEAD;
  // the fluids every other tick (the box is a few blocks; lava stays lava for a tick)
  if (c.inWater === undefined || c.tickCount % 2 === 0 || c.inLava) {
    const [water, lava] = fluids(c, p, r);
    c.inWater = water;
    c.inLava = lava;
  }
  // the engine's own fire on the entity (Fire Aspect, a flame arrow, lightning)
  let engineFire = 0;
  try {
    const f = c.entity.getComponent("minecraft:onfire");
    if (f) engineFire = f.onFireTicksRemaining;
  } catch (e) { /* unloaded */ }
  if (c.inWater) {
    c.fireTicks = 0;
    if (engineFire > 0) try { c.entity.extinguishFire(false); } catch (e) {}
  } else if (engineFire > c.fireTicks) {
    c.fireTicks = engineFire;
  }
  if (c.inLava && !dead) {
    c.fireTicks = Math.max(c.fireTicks, IGNITE_TICKS);
    if (c.hurt(LAVA_DAMAGE, null, null)) Effects.play(c.dimension, p, "random.fizz", 0.4, 2.0 + Math.random() * 0.4);
  }
  if (c.fireTicks > 0) {
    if (c.fireTicks % 20 === 0 && !c.inLava && !dead) c.hurt(FIRE_DAMAGE, null, null);
    c.fireTicks--;
    flames(c, p, r);
  }
}

/** The vanilla fire overlay: flames over the box, from its bottom up, about its own width. */
function flames(c, p, r) {
  const n = r > 4 ? 3 : 2;
  const size = Math.min(8, Math.max(0.25, r * 0.55));
  for (let i = 0; i < n; i++) {
    const a = Math.random() * Math.PI * 2, d = Math.sqrt(Math.random()) * r * 0.6;
    const at = { x: p.x + Math.cos(a) * d, y: p.y - r + Math.random() * r * 1.5, z: p.z + Math.sin(a) * d };
    try {
      const m = new MolangVariableMap();
      m.setFloat("variable.size", size * (0.75 + Math.random() * 0.5));
      c.dimension.spawnParticle(FLAME, at, m);
    } catch (e) { /* unloaded */ }
  }
}

/** Burning (for /crawler info and the tests). */
export function burning(c) {
  return (c.fireTicks || 0) > 0;
}
