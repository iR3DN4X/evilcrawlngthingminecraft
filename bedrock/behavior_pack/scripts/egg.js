// CrawlerEgg.java (evil_crawler_egg): the Garry's Mod egg is a physics prop. Laid on a floor it settles
// like any other object; laid on a wall or ceiling it is glued in place until something knocks it loose -
// a hit, or anything bumping it. After that it is loose: it rolls, can be picked up (right click) and put
// down again, and breaks if it is slammed hard enough or runs out of health. When its time is up it
// hatches into a crawler; broken before then, it spills a few bones and a stillborn crawler that rots
// away. A bone touching it feeds it, 30 seconds closer.
//
// On Bedrock it is an `evilcrawler:evil_crawler_egg` entity moved by this script (point physics, as the
// Java entity's move()), drawn as the same ellipsoid by the resource pack from its properties.

import { ItemStack } from "@minecraft/server";
import { Vec3 } from "./lib/vec.js";
import { U, UP, norm, rand, randInt, vectorRand, clamp } from "./lib/m.js";
import * as Trace from "./lib/trace.js";
import * as Clock from "./lib/clock.js";
import * as S from "./settings.js";
import * as Effects from "./effects.js";
import { S as SND } from "./effects.js";
import { EGGS, crawlersIn, eggsIn } from "./registry.js";
import { Hooks } from "./hooks.js";
import { EGG_TYPE, valid, remove, near, pos, box, boxesIntersect, inflate, teleport, push, isPlayer } from "./lib/ents.js";
import { ACT_DEAD } from "./crawler/consts.js";

const EGG_HEALTH = 10;
export const HALF_X = 15.4, HALF_Y = 17.9, HALF_Z = 15.7;
const GLUE_DOT = 0.7, BREAK_SPEED = 450, HURT_SPEED = 220, HATCH_RETRY = 2, DROP_PUSH = 40;
const HATCH_FORCE = 5;
const STILLBORN_SIZE = 0.35, BONE_LIFE = 120, FEED = 30;
/** Minecraft blows are a fifth of Garry's Mod ones (a player has 20 health, not 100). */
const DAMAGE_SCALE = 5;
/** The egg entity's box (0.8 x 0.8). */
const BB = 0.8;
const EGG_THICK = 32;

function frame(normal) {
  let side = normal.cross(UP);
  if (side.lengthSqr() < 1e-4) side = normal.cross(new Vec3(1, 0, 0));
  return norm(side);
}

export class CrawlerEgg {
  constructor(entity) {
    this.entity = entity;
    this.id = entity.id;
    this.dimension = entity.dimension;
    this.normal = UP;
    this.long = new Vec3(1, 0, 0);
    this.glued_ = false;
    this.hatchInShown = 60;
    this.roll_ = 0;
    this.health = EGG_HEALTH;
    this.hatchAt = NaN;
    this.hatchTries = 0;
    this.broken = false;
    this.hatched = false;
    this.wild = false;
    this.master = null;
    this.p = Vec3.of(entity.location);   // the egg entity's position: the bottom of its box
    this.v = Vec3.ZERO;                  // blocks per tick
    this.ticks = 0;
    this.sent = {};
  }

  isRemoved() {
    return !valid(this.entity);
  }

  position() {
    return this.p;
  }

  laidNormal() { return this.normal; }
  longAxis() { return this.long; }
  glued() { return this.glued_; }
  roll() { return this.roll_; }
  hatchIn() { return this.hatchInShown; }

  /** Still whole and waiting to hatch. */
  intact() {
    return !this.broken && !this.hatched;
  }

  /** Planted by a crawler (LayAt) or placed by a player: resting on the face, glued if it's a wall or ceiling. */
  lay(at, normal, longAxis, master) {
    let n = norm(normal);
    if (n.lengthSqr() < 0.5) n = UP;
    const l = longAxis ? norm(longAxis) : frame(n);
    this.normal = n;
    this.long = l;
    this.p = new Vec3(at.x, at.y - BB / 2, at.z);
    this.master = master || null;
    this.glued_ = n.y < GLUE_DOT;
    const time = Math.max(1, S.get("egg_time"));
    this.hatchAt = Clock.now() + time;
    this.hatchInShown = time;
    teleport(this.entity, this.p);
    this.sync(true);
    this.save();
  }

  /** Off the wall and into the world as a loose egg. */
  unglue() {
    if (!this.glued_) return;
    this.glued_ = false;
    this.v = this.normal.scale(DROP_PUSH * U / 20);
  }

  /** move(MoverType.SELF, v) with the collisions the Java egg reacts to. */
  move(v) {
    const half = BB / 2;
    const c = this.p.add(0, half, 0);
    let vertical = false, horizontal = false;
    let to = c.add(v);
    // vertical first, then horizontal (like Minecraft's axis-by-axis move)
    const vy = new Vec3(0, v.y, 0);
    if (Math.abs(v.y) > 1e-6) {
      const off = new Vec3(0, Math.sign(v.y) * half, 0);
      const tr = Trace.line(this.dimension, c.add(off.scale(0.99)), c.add(vy).add(off));
      if (tr.hit && !tr.startSolid) {
        to = new Vec3(to.x, tr.pos.y - off.y, to.z);
        vertical = true;
      } else if (tr.startSolid) {
        to = new Vec3(to.x, c.y, to.z);
        vertical = true;
      }
    }
    const h = new Vec3(v.x, 0, v.z);
    if (h.lengthSqr() > 1e-10) {
      const dir = norm(h);
      const mid = new Vec3(c.x, to.y, c.z);
      const tr = Trace.line(this.dimension, mid, mid.add(h).add(dir.scale(half)));
      if (tr.hit) {
        horizontal = true;
        const back = tr.startSolid ? mid : tr.pos.subtract(dir.scale(half + 0.01));
        to = new Vec3(back.x, to.y, back.z);
      }
    }
    this.p = to.subtract(0, half, 0);
    const down = Trace.line(this.dimension, this.p.add(0, 0.05, 0), this.p.subtract(0, 0.03, 0));
    return { vertical, horizontal, onGround: down.hit && !down.startSolid };
  }

  tick() {
    if (this.isRemoved()) return;
    this.ticks++;
    const now = Clock.now();
    if (Number.isNaN(this.hatchAt)) this.hatchAt = now + Math.max(1, S.get("egg_time"));
    if (this.broken || this.hatched) return;

    if (this.glued_) {
      this.v = Vec3.ZERO;
      const b = inflate(this.box(), 0.05);
      for (const e of near(this.dimension, this.center(), 2)) {
        if (e.typeId === "evilcrawler:evil_crawler" || e.typeId === "minecraft:item" || /^evilcrawler:/.test(e.typeId)) continue;
        if (!e.getComponent || !e.getComponent("minecraft:health")) continue;
        if (boxesIntersect(b, box(e))) {
          this.unglue();
          break;
        }
      }
    } else {
      const v = this.v.add(0, -0.04, 0);
      this.v = v;
      const hit = this.move(v);
      let after = this.v;
      let speed = 0;
      if (hit.vertical && v.y < 0) {
        speed = -v.y * 20 / U;
        after = new Vec3(after.x * 0.8, -v.y * 0.25, after.z * 0.8);
        if (Math.abs(after.y) < 0.03) after = new Vec3(after.x, 0, after.z);
      } else if (hit.vertical) {
        after = new Vec3(after.x, 0, after.z);
      }
      if (hit.horizontal) {
        speed = Math.max(speed, Math.hypot(v.x, v.z) * 20 / U);
        after = new Vec3(-v.x * 0.35, after.y, -v.z * 0.35);
      }
      if (hit.onGround) after = after.multiply(0.82, 1, 0.82);
      this.v = after.scale(0.98);
      const rolled = Math.hypot(after.x, after.z);
      if (rolled > 1e-3) this.roll_ += rolled / 0.4;
      if (speed >= BREAK_SPEED) {
        this.brk();
        return;
      } else if (speed >= HURT_SPEED) {
        this.health -= (speed - HURT_SPEED) / (BREAK_SPEED - HURT_SPEED) * EGG_HEALTH;
        if (this.health <= 0) {
          this.brk();
          return;
        }
        Effects.play(this.dimension, this.p, SND.TURTLE_EGG_CRACK, 0.6, randInt(110, 130) / 100);
      }
      teleport(this.entity, this.p);
    }
    this.feedOnBones();
    if (this.ticks % 5 === 0) this.hatchInShown = Math.max(0, this.hatchAt - now);
    if (now >= this.hatchAt) this.hatch(now);
    if (this.isRemoved()) return;
    this.sync(false);
    if (this.ticks % 40 === 0) this.save();
  }

  center() {
    return this.p.add(0, BB / 2, 0);
  }

  box() {
    const c = this.center(), r = BB / 2;
    return { minX: c.x - r, minY: c.y - r, minZ: c.z - r, maxX: c.x + r, maxY: c.y + r, maxZ: c.z + r };
  }

  /** ENT:Feed(bone): a bone that touches it is drawn in. */
  feedOnBones() {
    const b = inflate(this.box(), 0.15);
    for (const item of near(this.dimension, this.center(), 1.5, { type: "minecraft:item" })) {
      let stack;
      try { stack = item.getComponent("minecraft:item").itemStack; } catch (e) { continue; }
      if (!stack || stack.typeId !== "minecraft:bone") continue;
      const ip = pos(item);
      if (ip.x < b.minX || ip.x > b.maxX || ip.y < b.minY - 0.25 || ip.y > b.maxY || ip.z < b.minZ || ip.z > b.maxZ) continue;
      if (stack.amount <= 1) remove(item);
      else {
        try {
          const left = stack.clone();
          left.amount = stack.amount - 1;
          this.dimension.spawnItem(left, ip.plain());
          remove(item);
        } catch (e) { remove(item); }
      }
      this.hatchAt -= FEED;
      Effects.play(this.dimension, this.p, SND.SLIME_SQUISH, 0.7, randInt(90, 110) / 100);
      for (let i = 0; i < 6; i++) Effects.dust(this.dimension, this.center().add((Math.random() - 0.5) * 0.4, (Math.random() - 0.5) * 0.4, (Math.random() - 0.5) * 0.4), 0.55, 0.02, 0.03, 1.3);
      break;
    }
  }

  /** A blow (main.js routes entityHurt here). */
  hurt(amount, by) {
    if (this.broken || this.hatched) return;
    this.unglue();
    if (by && valid(by)) {
      const d = this.p.subtract(pos(by));
      this.v = this.v.add(norm(new Vec3(d.x, 0.4, d.z)).scale(0.25));
    }
    this.health -= amount * DAMAGE_SCALE;
    if (this.health <= 0) this.brk();
    else Effects.play(this.dimension, this.p, SND.TURTLE_EGG_CRACK, 0.6, 1.2);
  }

  /** Right click: take the egg (it keeps its time). */
  interact(player) {
    if (this.broken || this.hatched) return false;
    const left = Math.max(0, this.hatchAt - Clock.now());
    const stack = new ItemStack("evilcrawler:evil_crawler_egg", 1);
    try { stack.setDynamicProperty?.("evilcrawler:hatch_in", left); } catch (e) {}
    try { stack.setLore([`Hatches in ${Math.floor(left)} s`]); } catch (e) {}
    let given = false;
    try {
      const inv = player.getComponent("minecraft:inventory").container;
      const rest = inv.addItem(stack);
      given = !rest;
      if (rest) this.dimension.spawnItem(rest, pos(player).plain());
    } catch (e) {}
    if (!given) {
      try { this.dimension.spawnItem(stack, pos(player).plain()); } catch (e) {}
    }
    this.broken = true;
    this.discard();
    return true;
  }

  /** ENT:Break(): it splits, spilling bones and what was growing inside. */
  brk() {
    if (this.broken || this.hatched) return;
    this.broken = true;
    const c = this.center();
    const up = this.glued_ ? this.normal : UP;
    Effects.blood(this.dimension, c, true, 14);
    Effects.play(this.dimension, c, SND.TURTLE_EGG_BREAK, 1, randInt(90, 110) / 100);
    Effects.play(this.dimension, c, SND.SLIME_DEATH, 0.8, 0.8);
    const count = 3 + randInt(1, 2);
    for (let i = 0; i < count; i++) {
      const out = norm(vectorRand().add(up));
      const at = c.add(out.scale(EGG_THICK * 0.3 * U));
      try {
        const bone = this.dimension.spawnItem(new ItemStack("minecraft:bone", 1), at.plain());
        push(bone, out.scale(rand(80, 180) * U / 20));
      } catch (e) {}
    }
    this.stillborn(c, up);
    this.discard();
  }

  /** ENT:Stillborn(pos, up): a small crawler with a quarter of its legs, already dead. */
  stillborn(c, up) {
    if (!Hooks.spawnCrawler) return;
    const dead = Hooks.spawnCrawler(this.dimension, c.add(up.scale(4 * U)), up, Math.random() * 360, {
      master: this.master, born: Math.max(0.05, S.get("size") * STILLBORN_SIZE), runt: true, stillborn: true,
    });
    if (!dead) return;
    Clock.later(() => {
      if (!dead.isRemoved() && dead.getAct() !== ACT_DEAD) dead.die();
    });
  }

  /** ENT:Hatch() */
  hatch(now) {
    if (this.broken || this.hatched) return;
    if (atCap(this.dimension)) {
      this.hatchAt = now + HATCH_RETRY;
      return;
    }
    const normal = this.glued_ ? this.normal : UP;
    let at = this.center().add(normal.scale((EGG_THICK * 0.5 + 12) * U));
    const r = 12 * U;
    if (!Trace.noCollision(this.dimension, at.x - r, at.y - r, at.z - r, at.x + r, at.y + r, at.z + r)) {
      this.hatchTries++;
      if (this.hatchTries < HATCH_FORCE) {
        this.hatchAt = now + HATCH_RETRY;
        return;
      }
      at = this.center();
    }
    if (!Hooks.spawnCrawler) return;
    const crawler = Hooks.spawnCrawler(this.dimension, at, normal, Math.random() * 360, { master: this.master, natural: this.wild });
    if (!crawler) {
      this.hatchAt = now + HATCH_RETRY;
      return;
    }
    this.hatched = true;
    Effects.play(this.dimension, at, SND.TURTLE_EGG_HATCH, 1, 0.85);
    Effects.play(this.dimension, at, SND.SPIDER_AMBIENT, 1, 0.85);
    this.discard();
  }

  discard() {
    EGGS.delete(this.id);
    remove(this.entity);
  }

  /** Placed from the egg item: keeps the time it had left. */
  setHatchIn(seconds) {
    this.hatchAt = Clock.now() + seconds;
    this.hatchInShown = seconds;
  }

  // ---- what the client draws ----
  sync(force) {
    const n = this.glued_ ? this.normal : UP;
    this.prop("evilcrawler:nx", n.x);
    this.prop("evilcrawler:ny", n.y);
    this.prop("evilcrawler:nz", n.z);
    this.prop("evilcrawler:lx", this.long.x);
    this.prop("evilcrawler:ly", this.long.y);
    this.prop("evilcrawler:lz", this.long.z);
    this.prop("evilcrawler:roll", this.glued_ ? 0 : ((this.roll_ * 180 / Math.PI) % 360 + 360) % 360);
    this.prop("evilcrawler:hatch", clamp(this.hatchInShown, 0, 600));
  }

  prop(k, v) {
    const last = this.sent[k];
    if (last !== undefined && Math.abs(last - v) < 1e-3) return;
    try {
      this.entity.setProperty(k, v);
      this.sent[k] = v;
    } catch (e) {}
  }

  save() {
    if (this.isRemoved()) return;
    const o = {
      nx: this.normal.x, ny: this.normal.y, nz: this.normal.z, lx: this.long.x, ly: this.long.y, lz: this.long.z,
      glued: this.glued_, health: this.health, hatchIn: Number.isNaN(this.hatchAt) ? S.get("egg_time") : Math.max(0, this.hatchAt - Clock.now()),
      tries: this.hatchTries, master: this.master, wild: this.wild, roll: this.roll_,
    };
    try { this.entity.setDynamicProperty("evilcrawler:egg", JSON.stringify(o)); } catch (e) {}
  }

  static load(entity) {
    const egg = new CrawlerEgg(entity);
    try {
      const raw = entity.getDynamicProperty("evilcrawler:egg");
      if (typeof raw === "string") {
        const o = JSON.parse(raw);
        egg.normal = new Vec3(o.nx, o.ny, o.nz);
        egg.long = new Vec3(o.lx, o.ly, o.lz);
        egg.glued_ = !!o.glued;
        egg.health = typeof o.health === "number" ? o.health : EGG_HEALTH;
        egg.hatchAt = Clock.now() + (o.hatchIn || 0);
        egg.hatchInShown = o.hatchIn || 0;
        egg.hatchTries = o.tries | 0;
        egg.master = o.master || null;
        egg.wild = !!o.wild;
        egg.roll_ = o.roll || 0;
      }
    } catch (e) {}
    EGGS.set(egg.id, egg);
    egg.sync(true);
    return egg;
  }

  static create(dimension, at, normal, longAxis, master, opts = {}) {
    let e;
    try { e = dimension.spawnEntity(EGG_TYPE, { x: at.x, y: at.y - BB / 2, z: at.z }); } catch (err) { return null; }
    const egg = new CrawlerEgg(e);
    EGGS.set(egg.id, egg);
    egg.wild = !!opts.wild;
    egg.lay(at, normal, longAxis, master);
    if (typeof opts.hatchIn === "number") egg.setHatchIn(opts.hatchIn);
    egg.save();
    return egg;
  }
}

// ---- the population cap (sh_settings.lua) ----

/** EvilCrawler.Population(): living crawlers, not counting corpses. */
export function population(dimension) {
  let n = 0;
  for (const c of crawlersIn(dimension)) if (c.getAct() !== ACT_DEAD && !c.stillborn) n++;
  return n;
}

export function atCap(dimension) {
  const cap = S.get("crawler_cap");
  return cap > 0 && population(dimension) >= cap;
}

export function eggCount(dimension) {
  let n = 0;
  for (const e of eggsIn(dimension)) if (e.intact()) n++;
  return n;
}

/** EvilCrawler.EggsFull(): the eggs still waiting count against the cap too. */
export function eggsFull(dimension) {
  const cap = S.get("crawler_cap");
  return cap > 0 && population(dimension) + eggCount(dimension) >= cap;
}
