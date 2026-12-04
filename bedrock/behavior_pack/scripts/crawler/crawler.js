// EvilCrawler.java (evil_crawler): ENT:Initialize, ENT:Think, ENT:OnTakeDamage, ENT:Die and ENT:OnRemove.
//
// Differences from Garry's Mod, on purpose (as in the Java mod): it has a health pool (the "health"
// setting, 100), and runs out of it like any Minecraft mob as well as through the original's knockout and
// finishing hits; when it dies it curls up, rots away in a couple of seconds and is gone, dropping only
// experience.
//
// The Bedrock entity (evilcrawler:evil_crawler) is invisible: it is the hit box, the seat and the name
// tag. It is moved to the body point every tick; the legs are drawn by limbs.js. Damage to it is
// cancelled (main.js) and counted here, in the script's own health pool, the way the Java entity counts it.

import { Vec3 } from "../lib/vec.js";
import { U, UP, norm, nextInt, vectorRand, clamp } from "../lib/m.js";
import * as Clock from "../lib/clock.js";
import * as S from "../settings.js";
import * as Effects from "../effects.js";
import { S as SND } from "../effects.js";
import { Presence } from "../api.js";
import { Morph } from "../morph.js";
import { CRAWLERS, liveCount } from "../registry.js";
import { CrawlerEggs } from "./eggs.js";
import { PRESENCE_REACH, PAIN_SOUNDS, chasing } from "./brain.js";
import { ACT_NONE, ACT_OUT, ACT_DEAD, NORMAL, BLACK, VANISH_TIME } from "./consts.js";
import { eggsFull, CrawlerEgg } from "../egg.js";
import * as Burn from "../burn.js";
import * as P from "../lib/prof.js";
import {
  CRAWLER_TYPE, valid, isPlayer, isCreative, teleport, remove, riders, hurt as hurtEntity, nameOf, playerById, tell,
  actionBar,
} from "../lib/ents.js";

/** Server think steps per Minecraft tick: Garry's Mod's server thinks about 66 times a second. */
export const SUBSTEPS = 3;
const DT = 1.0 / (20 * SUBSTEPS);

/** The hit box sizes (custom_hit_test, in component groups ec:hit_0..ec:hit_N of the entity). */
export const HIT_SIZES = [0.6, 0.8, 1.0, 1.3, 1.6, 2.0, 2.5, 3.1, 3.9, 4.9, 6.1, 7.6, 9.5, 12, 15, 19, 24, 30];

export const HIGHLIGHT_NAME = "§eEvil Crawler";

export class EvilCrawler extends CrawlerEggs {
  constructor(entity) {
    super(entity);
    this.inited = false;
    this.natural = false;
    this.hp = 100;
    this.maxHp = 100;
    this.lastHurtTick = -1000;
    this.lastHurtAmount = 0;
    this.lastHurtBy = null;
    this.lastPlayerHitTick = -1000;
    this.deathTime = 0;
    this.hitGroup = -1;
    this.family = null;
    this.saddled = false;
    this.highlighted = false;
    this.customName = "";
    this.dirtySave = true;
    this.noActionTime = 0;
    this.limbs = null;   // the renderer's state (limbs.js)
    this.heat = 0;
  }

  // ---- spawning (ENT:SpawnFunction / ENT:Initialize) ----

  /** Puts the body point at pos, clinging to the surface whose normal is up, facing yaw. */
  placeAt(at, up, yaw) {
    this.pos = at;
    this.spawnUp = up;
    this.yaw0 = yaw;
  }

  init() {
    this.inited = true;
    if (this.getSeed() === 0) this.setSeed(1 + nextInt(1 << 30));
    if (this.getVariant() < 0) this.setVariant(Math.random() * 100 < S.get("black_chance") ? BLACK : NORMAL);
    if (this.getBorn() <= 0) this.setBorn(S.get("size"));
    this.morph = Morph.grow(this.getSeed(), this.legShare());
    this.baseHeight = this.morph.height;
    this.scale = -1;
    if (this.pos.equals(Vec3.ZERO)) {
      const l = this.entity.location;
      this.pos = new Vec3(l.x, l.y + this.baseHeight * this.birth() * 0.9 * U, l.z);
    }
    this.resize();
    const hp = S.get("health");
    if (this.maxHp !== hp) {
      this.maxHp = hp;
      this.hp = hp;
    }

    let up = this.spawnUp ? norm(this.spawnUp) : this.bodyUp;
    if (up.lengthSqr() < 0.5) up = UP;
    const yaw = (this.yaw0 || 0) * Math.PI / 180;
    let f = new Vec3(-Math.sin(yaw), 0, Math.cos(yaw));
    f = f.subtract(up.scale(f.dot(up)));
    if (f.lengthSqr() < 1e-4) f = new Vec3(1, 0, 0);
    if (!this.loadedFacing) {
      this.bodyUp = up;
      this.facing = norm(f);
    }
    this.vel = Vec3.ZERO;
    this.falling = false;
    this.room = this.bodyHeight_;
    if (!this.state) this.setState("roam");
    Presence.presence(this, PRESENCE_REACH);
    this.applyGroups(true);
    this.syncFrame();
  }

  /** The "health" setting changed: every living crawler gets it, full. */
  refreshHealth() {
    const hp = S.get("health");
    if (this.maxHp !== hp && this.getAct() !== ACT_DEAD) {
      this.maxHp = hp;
      this.hp = hp;
    }
  }

  // ---- ENT:Think ----
  tick() {
    if (this.isRemoved()) return;
    this.tickCount++;
    if (!this.inited) this.init();
    if (this.getAct() === ACT_DEAD) {
      this.tickDeath();
      return;
    }
    const base = Clock.now();
    for (let i = 0; i < SUBSTEPS && !this.isRemoved(); i++) {
      this.now = base + i * DT;
      this.frameTime = DT;
      this.off = this.switched();
      this.resize();
      let t0 = P.start();
      this.crawl(DT);
      P.stop("crawler.crawl", t0);
      t0 = P.start();
      this.updateAct(this.now);
      this.eggCheck(this.now);
      P.stop("crawler.act", t0);
      if (this.getAct() === ACT_DEAD) break;
    }
    if (this.isRemoved()) return;
    this.now = base;
    this.syncFrame();
    Burn.tick(this);
    if (this.tickCount % 20 === 0) this.refreshHealth();
    if (this.tickCount % 20 === 0) this.applyGroups(false);
    if (this.getAct() !== ACT_NONE || chasing(this.state)) this.noActionTime = 0;
    else this.noActionTime++;
    if (this.dirtySave || this.tickCount % 40 === 0) this.save();
  }

  /** Death (tickDeath): it curls up and rots for VANISH_TIME, then it is gone - the Minecraft way, so the
   *  experience it drops goes to whoever killed it. */
  tickDeath() {
    this.now = Clock.now();
    this.deathTime++;
    this.crawl(1 / 20);
    this.syncFrame();
    Burn.tick(this);
    if (this.deathTime >= VANISH_TIME * 20) {
      this.vanish();
    }
  }

  vanish() {
    if (this.vanished) return;
    this.vanished = true;
    const killer = this.tickCount - this.lastPlayerHitTick < 100 && this.lastHurtBy && valid(this.lastHurtBy) ? this.lastHurtBy : null;
    // the experience_reward of the entity drops evilcrawler:xp to a player who killed it (none for stillborn)
    try { this.entity.setProperty("evilcrawler:xp", this.stillborn ? 0 : Math.floor(S.get("xp"))); } catch (e) {}
    EvilCrawler.letThrough = true;
    try {
      if (killer) hurtEntity(this.entity, 1e9, killer);
      if (valid(this.entity)) {
        try { this.entity.kill(); } catch (e) {}
      }
    } finally {
      EvilCrawler.letThrough = false;
    }
    Presence.absent(this);
    CRAWLERS.delete(this.id);
    if (this.limbs && this.limbs.renderer) this.limbs.renderer.removeAll();
    if (valid(this.entity)) {
      const ent = this.entity;
      Clock.after(1.5, () => remove(ent));
    }
  }

  /** The entity sits on the body point (ridden: where the rider's seat should be, as Java's riding position). */
  syncFrame() {
    let at = this.pos;
    const rider = this.rider();
    if (rider) {
      const up = this.bodyUp.lengthSqr() < 0.5 ? UP : norm(this.bodyUp);
      const lift = 0.15 + 0.15 * this.size();
      at = this.pos.add(up.scale(lift)).subtract(0, 1.2 * (1 - up.y) * 0.5, 0);
    }
    const yaw = Math.atan2(-this.facing.x, this.facing.z) * 180 / Math.PI;
    try { this.entity.teleport(at.plain(), { rotation: { x: 0, y: yaw } }); } catch (e) {}
    if (rider && !riders(this.entity).some((r) => r.id === rider.id)) {
      try { this.entity.getComponent("minecraft:rideable").addRider(rider); } catch (e) {}
    }
  }

  /** Entity position as Java has it: the bottom of a box centred on the body point. */
  entityPos() {
    return this.pos.subtract(0, this.hitRadius(), 0);
  }

  /** getDefaultDimensions: the hit box follows the size (a set of fixed sizes on Bedrock). */
  refreshDimensions() {
    this.applyGroups(false);
  }

  /** The component groups the Bedrock entity wears: its hit box, the saddle, natural despawning, the
   *  families mobs fight it by, the always-visible name tag for /crawler highlight. */
  applyGroups(force) {
    if (this.isRemoved()) return;
    const r = Math.max(0.3, this.baseHeight * this.size() * 0.9 * U);
    let idx = 0;
    for (let i = 0; i < HIT_SIZES.length; i++) if (Math.abs(HIT_SIZES[i] - 2 * r) < Math.abs(HIT_SIZES[idx] - 2 * r)) idx = i;
    if (force || idx !== this.hitGroup) {
      this.hitGroup = idx;
      this.event(`evilcrawler:hit_${idx}`);
    }
    const saddle = this.isTamed() && this.getAct() !== ACT_DEAD;
    if (force || saddle !== this.saddled) {
      this.saddled = saddle;
      this.event(saddle ? "evilcrawler:saddle" : "evilcrawler:unsaddle");
    }
    const fam = S.on("npcs_fight") && !this.isTamed() && this.awake() ? "foe" : "calm";
    if (force || fam !== this.family) {
      this.family = fam;
      this.event(`evilcrawler:${fam}`);
    }
    if (force) this.event(this.natural ? "evilcrawler:natural" : "evilcrawler:kept");
    const hl = S.on("highlight");
    if (force || hl !== this.highlighted) {
      this.highlighted = hl;
      try {
        if (hl) {
          if (this.entity.nameTag && this.entity.nameTag !== HIGHLIGHT_NAME) this.customName = this.entity.nameTag;
          this.entity.nameTag = this.customName ? `§e${this.customName}` : HIGHLIGHT_NAME;
        } else if (this.entity.nameTag === HIGHLIGHT_NAME || this.entity.nameTag === `§e${this.customName}`) {
          this.entity.nameTag = this.customName || "";
        }
      } catch (e) {}
      this.event(hl ? "evilcrawler:highlight" : "evilcrawler:unhighlight");
    }
  }

  event(name) {
    try { this.entity.triggerEvent(name); } catch (e) {}
  }

  // ---- ENT:OnTakeDamage -> ENT:Hurt (main.js cancels the engine's damage and calls this) ----
  hurt(amount, attacker, from) {
    if (this.getAct() === ACT_DEAD || amount <= 0 || this.isRemoved()) return false;
    // its rider's own blows (a sword's sweep right beside it) don't land on their mount
    if (attacker && riders(this.entity).some((r) => r.id === attacker.id)) return false;
    // Minecraft's invulnerability after a hit: half a second, only a harder blow counts
    const since = this.tickCount - this.lastHurtTick;
    if (since < 10) {
      if (amount <= this.lastHurtAmount) return false;
      const extra = amount - this.lastHurtAmount;
      this.lastHurtAmount = amount;
      amount = extra;
    } else {
      this.lastHurtAmount = amount;
      this.lastHurtTick = this.tickCount;
    }
    if (!S.on("killable") && amount >= this.hp) amount = Math.max(0, this.hp - 1);
    this.hp -= amount;
    if (attacker) {
      this.lastHurtBy = attacker;
      if (isPlayer(attacker)) this.lastPlayerHitTick = this.tickCount;
    }
    const fromPos = from || this.pos;
    Clock.later(() => {
      if (!this.isRemoved() && this.getAct() !== ACT_DEAD) this.hurtBy(attacker, fromPos);
    });
    Effects.blood(this.dimension, this.pos, true, 3);
    if (this.hp <= 0) this.dieNow();
    return true;
  }

  // ---- ENT:Die ----

  /** Killed by its finishing hits, or a stillborn. */
  die() {
    if (this.getAct() === ACT_DEAD || this.isRemoved()) return;
    this.hp = 0;
    this.dieNow();
  }

  /** ENT:Die(): it curls up and rots; here it then vanishes. */
  dieNow() {
    if (this.getAct() === ACT_DEAD) return;
    const now = Clock.now();
    this.now = now;
    if (this.getAct() !== ACT_NONE && this.getAct() !== ACT_OUT) this.release();
    this.setAct(ACT_DEAD);
    this.setActStart(now);
    this.setState("dead");
    this.letGoUntil = Infinity;
    this.regroup();
    Presence.absent(this);
    try { this.entity.getComponent("minecraft:rideable")?.ejectRiders(); } catch (e) {}
    this.applyGroups(false);
    for (let i = 0; i < 4; i++) Effects.blood(this.dimension, this.pos.add(vectorRand().scale(12 * U)), true, 6);
    Effects.sound(this, SND.SLIME_DEATH, 80, 80 + nextInt(16));
    Effects.sound(this, PAIN_SOUNDS[nextInt(PAIN_SOUNDS.length)], 90, 55 + nextInt(11));
    this.deathTime = 0;
  }

  // ---- ENT:OnRemove ----
  onRemoved() {
    if (this.getAct() !== ACT_NONE && this.getAct() !== ACT_DEAD && this.getAct() !== ACT_OUT) this.release();
    Presence.absent(this);
    CRAWLERS.delete(this.id);
    if (this.limbs && this.limbs.renderer) this.limbs.renderer.removeAll();
  }

  /** /crawler kill, a despawn: gone without dying. */
  discard() {
    this.onRemoved();
    remove(this.entity);
  }

  // ---- right-clicking it: a dye paints it, the Crawler Tamer tames it, and tamed, an empty hand climbs on ----
  interact(player, item) {
    const id = item ? item.typeId : "";
    const dye = DYES[id.replace(/^minecraft:/, "")];
    if (dye !== undefined) {
      this.setColorOverride(dye);
      return "dye";
    }
    if (id === "evilcrawler:crawler_tamer") {
      if (!this.isTamed()) this.tame(player);
      return "tame";
    }
    if (this.isTamed() && !item && riders(this.entity).length === 0 && this.getAct() !== ACT_DEAD) {
      this.applyGroups(false);
      try { this.entity.getComponent("minecraft:rideable").addRider(player); } catch (e) {}
      return "ride";
    }
    return null;
  }

  /**
   * Tamed for good (it is saved that way): it drops whatever it had hold of, calms down, never goes for
   * anyone again, follows whoever tamed it, can be ridden, and stays put when nobody is near.
   */
  tame(by) {
    if (this.isTamed() || this.getAct() === ACT_DEAD) return;
    this.now = Clock.now();
    this.setTamed(true);
    this.owner = by.id;
    this.natural = false;
    this.event("evilcrawler:kept");
    if (this.getAct() !== ACT_NONE && this.getAct() !== ACT_OUT) this.release();
    this.setPrey(null);
    this.grudge = null;
    this.hunted = null;
    this.anger = 0;
    if (this.getRageUntil() > this.now) this.setRageUntil(this.now);
    this.trail = null;
    this.goal = null;
    this.way = null;
    this.detourUntil = NaN;
    this.breachUntil = 0;
    if (this.getAct() === ACT_NONE) this.setState("roam");
    this.applyGroups(false);
    for (let i = 0; i < 9; i++) Effects.particle(this.dimension, "minecraft:heart_particle", this.pos.add((Math.random() - 0.5) * 2.4, 0.5 + (Math.random() - 0.5) * 2.4, (Math.random() - 0.5) * 2.4));
    Effects.play(this.dimension, this.pos, SND.PLAYER_LEVELUP, 1.0, 1.2);
    actionBar(by, "Tamed! It follows you now. Right-click it with an empty hand to ride it.");
    this.save();
  }

  // ---- saving: dynamic properties on the entity ----
  save() {
    if (this.isRemoved()) return;
    this.dirtySave = false;
    const o = {
      seed: this.getSeed(), born: this.getBorn(), runt: this.getRunt(), gorged: this.getGorged(), taken: this.getTaken(),
      color: this.getColorOverride(), stillborn: this.stillborn, bx: this.pos.x, by: this.pos.y, bz: this.pos.z,
      ux: this.bodyUp.x, uy: this.bodyUp.y, uz: this.bodyUp.z, fx: this.facing.x, fy: this.facing.y, fz: this.facing.z,
      eggReady: this.eggReady, master: this.master, variant: this.getVariant(), natural: this.natural, tamed: this.isTamed(),
      owner: this.owner, hp: this.hp, maxHp: this.maxHp, name: this.customName,
    };
    try { this.entity.setDynamicProperty("evilcrawler:crawler", JSON.stringify(o)); } catch (e) {}
  }

  load() {
    let o = null;
    try {
      const raw = this.entity.getDynamicProperty("evilcrawler:crawler");
      if (typeof raw === "string") o = JSON.parse(raw);
    } catch (e) {}
    if (!o) return false;
    if (o.seed) this.setSeed(o.seed);
    if (o.born) this.setBorn(o.born);
    this.setRunt(!!o.runt);
    this.gorged = o.gorged | 0;
    this.taken = o.taken | 0;
    if (typeof o.color === "number") this.colorOverride = o.color;
    this.stillborn = !!o.stillborn;
    if (typeof o.bx === "number") this.pos = new Vec3(o.bx, o.by, o.bz);
    if (typeof o.ux === "number") {
      const u = new Vec3(o.ux, o.uy, o.uz);
      if (u.lengthSqr() > 0.5) {
        this.bodyUp = norm(u);
        this.spawnUp = this.bodyUp;
      }
    }
    if (typeof o.fx === "number") {
      const f = new Vec3(o.fx, o.fy, o.fz);
      if (f.lengthSqr() > 0.5) {
        this.facing = norm(f);
        this.loadedFacing = true;
      }
    }
    this.eggReady = !!o.eggReady;
    this.master = o.master || null;
    if (typeof o.variant === "number") this.variant = o.variant;
    this.natural = !!o.natural;
    this.tamed = !!o.tamed;
    this.owner = o.owner || null;
    if (typeof o.hp === "number") this.hp = o.hp;
    if (typeof o.maxHp === "number") this.maxHp = o.maxHp;
    this.customName = o.name || "";
    if (this.stillborn) {
      // a stillborn is never kept: it was already rotting away
      Clock.later(() => this.discard());
    }
    return true;
  }

  /** For /crawler info and the debug line. */
  describe() {
    const now = Clock.now();
    const acts = ["none", "strike", "drag", "feed", "grapple", "stun", "sear", "out", "dead"];
    const r = this.rider();
    const f = (v, d = 2) => (typeof v === "number" ? v.toFixed(d) : String(v));
    return (this.getVariant() === BLACK ? "[black] " : "") + (this.natural ? "[natural] " : "") + (this.isTamed() ? "[tamed] " : "")
      + (r ? `[ridden by ${nameOf(r)}] ` : "")
      + `state=${this.state} act=${acts[clamp(this.getAct(), 0, 8)]} pace=${f(this.pace)} hp=${f(this.hp, 0)}/${f(this.maxHp, 0)} size=${f(this.size())} hungry=${this.isHungry()} anger=${f(this.anger, 0)} tired=${f(this.tired)} hits=${this.hits ? this.hits.length : 0} blows=${f(this.blows, 1)} stings=${f(this.stings, 1)} fled=${f(this.fled, 0)}`
      + (this.raging(now) ? ` RAGING ${f(this.getRageUntil() - now, 0)}s` : "")
      + (this.goal ? ` goal ${f(this.goal.distanceTo(this.pos), 1)} blocks away` : "");
  }

  knowledge() {
    return this.know;
  }

  // ---- what the eggs need (CrawlerEggs) ----
  eggsFull(dimension) {
    return eggsFull(dimension);
  }

  newEgg(at, normal, longAxis, master) {
    return CrawlerEgg.create(this.dimension, at, normal, longAxis, master);
  }

  // ---- spawning helpers ----

  /** Bedrock: the max_crawlers limit is reached (a stillborn one, which dies at once, is let through). */
  static atLimit() {
    const cap = S.get("max_crawlers");
    return cap > 0 && liveCount() >= cap;
  }

  static limitMessage() {
    const cap = S.get("max_crawlers");
    return `§cThere are already ${liveCount()} crawlers: the limit is ${cap}. §7/crawlerset max_crawlers <number> changes it (0 = no limit).`;
  }

  /** A new crawler entity at the body point `at`, clinging to `up`, facing yaw (degrees). Null when it
   *  can't be spawned, or when the Bedrock crawler limit is reached. */
  static spawn(dimension, at, up, yaw, opts = {}) {
    if (!opts.stillborn && EvilCrawler.atLimit()) return null;
    let e;
    try { e = dimension.spawnEntity(CRAWLER_TYPE, { x: at.x, y: at.y, z: at.z }); } catch (err) { return null; }
    const c = new EvilCrawler(e);
    CRAWLERS.set(c.id, c);
    c.placeAt(at, up, yaw);
    if (opts.master) c.master = opts.master;
    if (opts.natural) c.natural = true;
    if (typeof opts.born === "number") c.setBorn(opts.born);
    if (opts.runt) c.setRunt(true);
    if (opts.stillborn) c.stillborn = true;
    if (typeof opts.variant === "number") c.setVariant(opts.variant);
    c.init();
    c.save();
    return c;
  }

  /** SpawnFunction: on the surface the player is pointing at, a body height off it, facing them. */
  static spawnAt(dimension, hit, normal, playerYaw, by) {
    const at = hit.add(normal.scale(64 * S.get("size") * U));
    return EvilCrawler.spawn(dimension, at, normal, playerYaw + 180, { master: by ? by.id : null });
  }

  /** Bedrock: a crawler entity that came with the world, or that the game spawned (spawn rules). */
  static adopt(entity) {
    const c = new EvilCrawler(entity);
    CRAWLERS.set(c.id, c);
    const had = c.load();
    if (!had) {
      const l = entity.location;
      c.pos = Vec3.ZERO;
      c.yaw0 = Math.random() * 360;
    }
    return c;
  }
}

EvilCrawler.letThrough = false;

/** The dye colours (DyeColor.getTextureDiffuseColor), by Bedrock item id. */
const DYES = {
  white_dye: 0xf9fffe, orange_dye: 0xf9801d, magenta_dye: 0xc74ebd, light_blue_dye: 0x3ab3da, yellow_dye: 0xfed83d,
  lime_dye: 0x80c71f, pink_dye: 0xf38baa, gray_dye: 0x474f52, light_gray_dye: 0x9d9d97, cyan_dye: 0x169c9c,
  purple_dye: 0x8932b8, blue_dye: 0x3c44aa, brown_dye: 0x835432, green_dye: 0x5e7c16, red_dye: 0xb02e26,
  black_dye: 0x1d1d21,
};

export { DYES };
