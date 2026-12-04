// CrawlerAttack.java (sv_attack.lua): striking, grabbing, holding, dragging off and eating.

import { ItemStack } from "@minecraft/server";
import { Vec3 } from "../lib/vec.js";
import { U, clamp, lerp, lerpV, norm, rand, randInt, nextInt, vectorRand, smooth, ease } from "../lib/m.js";
import * as Trace from "../lib/trace.js";
import { Mask } from "../lib/trace.js";
import * as Clock from "../lib/clock.js";
import * as S from "../settings.js";
import * as Marks from "../marks.js";
import * as Effects from "../effects.js";
import { S as SND } from "../effects.js";
import * as Grip from "../grip.js";
import { Presence, SOULS } from "../api.js";
import { Scent } from "../scent.js";
import { Victims } from "../victims.js";
import { Corpse } from "../corpse.js";
import { CORPSES, corpsesIn } from "../registry.js";
import * as Hud from "../hud.js";
import { CrawlerBrain, ignoresPlayers, PAIN_SOUNDS } from "./brain.js";
import {
  ACT_NONE, ACT_STRIKE, ACT_DRAG, ACT_FEED, ACT_GRAPPLE, ACT_STUN, ACT_SEAR, ACT_OUT, ACT_DEAD,
  STRIKE_WINDUP, STRIKE_LUNGE, PULL_TIME, SEAR_TIME, STUN_TIME, FEEDERS, BITE_IN, BITE_RIP, LUMP_TIME, GULP_RATE,
  BELLY_TALL, PARTS, biteCycle, biteBone,
} from "./consts.js";
import { isObj, gone, same, positionOf, center, creature, living, godMode, eye } from "./who.js";
import {
  isPlayer, isSpectator, alive, health, bbHeight, bbWidth, playersIn, remove, push, hurt as hurtEntity, walks, valid,
  teleport, isMob, deltaMovement, dismount, ejectRiders,
} from "../lib/ents.js";

const IMPACT_TIME = STRIKE_WINDUP + STRIKE_LUNGE;
const ATTACK_REACH = 140, MISS_REACH = ATTACK_REACH * 1.5, TRAIL_RATE = 1.5, TRAIL_SPEED = 250;
const TORSO_TIME = 6, FINISH_TIME = 2, GULP_DEPTH = 5, HEAVE_DEPTH = 22, FEED_CAP = 60;
const STAB_FORCE = 120, RIP_FORCE = 350, DRAINED = 40, SNAG_LAG = 300, SNAG_TIME = 1.5, DRAG_TIME = 15;
const ANGER_HUNGER = 0.5;
const LAIR_TRIES = 12;
const LAIR_RANGE_LO = 700, LAIR_RANGE_HI = 2500, OUT_OF_SIGHT = 1500, DISTURB_RANGE = 330;
const PRESS_GAIN = 0.1, PRESS_RATE = 16, PRESS_BURST = 4, SLIP = 0.3, ESCAPE_MEMORY = 90;
const KNOW_MAX = 3, KNOW_GRIP = 0.5, KNOW_REACH = 0.25, REEL = 0.45, LIFT_UP = 18;
const NIP_TIME_LO = 0.45, NIP_TIME_HI = 0.9, NIP_DAMAGE = 2;
const THROWN_OUT = 420, THROWN_UP = 220, STUN_KNOCK = 300, SPOOKED = 60;
const FLUNG_OUT = 900, FLUNG_UP = 420, FLUNG_RAND = 120, BURN_TIME = 6;
const CARRION_RANGE = 1500, LEFTOVER_RANGE = 4000, AIRBORNE = 10, SMELL_NEAR = 600;
const RING_TRIES = 12;
const RING_GAP = 1, CRAVE_GAP = 2, CRAVE_CLOSER = 48, GIVE_UP = 10, SHUN_TIME = 60;
const SPIT_DELAY_LO = 1, SPIT_DELAY_HI = 2, SPIT_SPEED_LO = 120, SPIT_SPEED_HI = 280;
const MAX_BONES = 60, MAX_VOICES = 12;
const MURMUR_GAP_LO = 25, MURMUR_GAP_HI = 60;
/** NIP_DAMAGE was out of a Garry's Mod player's 100 health; here it is the same share of a player's 20. */
const HEALTH_SCALE = 0.2;
/** BONES: how many bones each eaten part spits out (skull, scapulas and rib, ribs and spine, spine). */
const BONES = [1, 3, 3, 1, 0, 0];
/** Java moves a held player's FEET to the coil; a Bedrock seat holds the rider by the hips. */
const SEAT_HIPS = 0.6;

const GRAB_SOUNDS = [SND.SLIME_ATTACK, SND.PLAYER_ATTACK_KNOCKBACK];
const STAB_SOUNDS = [SND.PLAYER_ATTACK_STRONG, SND.TRIDENT_HIT];
const CRUNCH_SOUNDS = [SND.GENERIC_EAT, SND.SKELETON_HURT];
const RIP_SOUNDS = [SND.SLIME_SQUISH, SND.SLIME_DEATH, SND.HONEY_BLOCK_BREAK];
const CONSUME_SOUNDS = [SND.BONE_BLOCK_BREAK, SND.SKELETON_DEATH];
const GULP_SOUNDS = [SND.GENERIC_DRINK, SND.PLAYER_BURP];

function pick(s) {
  return s[nextInt(s.length)];
}

function rgb(r, g, b) {
  return (Math.floor(clamp(r, 0, 255)) << 16) | (Math.floor(clamp(g, 0, 255)) << 8) | Math.floor(clamp(b, 0, 255));
}

const SPAT = [];
const SIDES = [new Vec3(1, 0, 0), new Vec3(-1, 0, 0), new Vec3(0, 0, 1), new Vec3(0, 0, -1)];
const BOSSES = /^minecraft:(wither|ender_dragon|warden|elder_guardian)$/;

export class CrawlerAttack extends CrawlerBrain {
  constructor(entity) {
    super(entity);
    this.lunged = false;
    this.leftover = null;
    this.lair = null;
    this.carryDir = null;
    this.seizedAt = null;
    this.biteStage = null;
    this.bitePart = null;
    this.devoured = false;
    this.snaggedSince = NaN;
    this.eaten = 0;
    this.nextNip = 0;
    this.fedAt = -Infinity;
    this.satedUntil = 0;
    this.know = null;
    this.shunned = new Map();   // corpse id -> until
    this.craving = null;
    this.craveLeft = 0;
    this.craveSince = 0;
    this.cravedAt = 0;
    this.rings = new Map();     // corpse id -> Ring
    this.actDeadline = 0;
    this.feedUntil = 0;
    this.stunUntil = 0;
    this.voices = [];
    this.voicePitch = [];
    this.nextMurmur = NaN;
    this.eggReady = false;
    this.lastReel = -1;
  }

  // ---- who it goes for ----

  /** ENT:IsEdible(ent) */
  isEdible(ent) {
    if (!ent || isObj(ent) || !isMob(ent) || !creature(ent) || !living(ent) || Victims.isVictim(ent) || Victims.held(ent)
      || Victims.shrugged(ent, this.now)) return false;
    if (S.get("attack_npcs") === 0 && !same(ent, this.grudge)) return false;
    if (BOSSES.test(ent.typeId)) return false;
    if (!walks(ent)) return false;
    const h = bbHeight(ent) / U, w = bbWidth(ent) / U;
    return h >= 30 && h <= 100 && w <= 60;
  }

  /** ENT:IsHungry() */
  isHungry() {
    return this.now >= this.satedUntil;
  }

  /** ENT:Wants(ply) */
  wants(ply) {
    if (ignoresPlayers() || godMode(ply) || this.isTamed()) return false;
    const digesting = this.now - this.fedAt < S.get("digest_time");
    return !digesting || same(ply, this.grudge);
  }

  /** ENT:WouldTake(ply) */
  wouldTake(ply) {
    return this.wants(ply) && alive(ply) && !Victims.isVictim(ply) && !Victims.held(ply);
  }

  /** ENT:CanAttack(ent) */
  canAttack(ent) {
    if (center(ent).distanceTo(this.pos) / U >= ATTACK_REACH * this.scale) return false;
    if (!this.reachable(ent)) return false;
    if (isPlayer(ent)) return this.wouldTake(ent);
    return this.isHungry() && this.isEdible(ent);
  }

  /** ENT:Reachable(ent): no fences, grates or windows in the way. */
  reachable(ent) {
    return this.clear(this.pos, ent) || this.clear(this.pos, ent, eye(ent), Mask.SOLID);
  }

  /** ENT:StartStrike(npc) */
  startStrike(npc) {
    Victims.setVictimOf(npc, this);
    Effects.at(this.dimension, this.pos, SND.SPIDER_AMBIENT, 60, randInt(70, 85), 0.7);
    this.setPrey(null);
    this.setVictim(npc);
    this.setAct(ACT_STRIKE);
    this.setActStart(this.now);
    this.setState("strike");
    this.lunged = false;
    this.detourUntil = NaN;
  }

  /** ENT:Sear(victim) */
  sear(victim) {
    Victims.setVictimOf(victim, this);
    Effects.at(this.dimension, center(victim), SND.FLINTANDSTEEL_USE, 80, randInt(90, 110), 1);
    this.setPrey(null);
    this.setVictim(victim);
    this.setAct(ACT_SEAR);
    this.setActStart(this.now);
    this.goal = null;
  }

  /** ENT:Incinerate(victim): the rage's burning grab - a bite, and it flings them away on fire. */
  incinerate(victim) {
    this.release();
    Victims.setVictimOf(victim, null);
    if (isPlayer(victim) && (!alive(victim) || isSpectator(victim))) return;
    if (!isPlayer(victim) && Victims.shrugs(victim, this, this.now)) return;
    dismount(victim);
    const c = center(victim);
    Effects.flash(this.dimension, c);
    Effects.at(this.dimension, c, SND.BLAZE_SHOOT, 85, randInt(90, 110), 1);
    Effects.at(this.dimension, c, pick(RIP_SOUNDS), 85, randInt(70, 85), 1);

    let away = c.subtract(this.pos);
    away = new Vec3(away.x, 0, away.z);
    away = away.lengthSqr() > U * U ? norm(away) : this.facing;
    const v = away.scale(FLUNG_OUT * U).add(0, FLUNG_UP * U, 0);

    if (isPlayer(victim)) {
      hurtEntity(victim, S.get("damage") * 2, this.entity);
      try { victim.setOnFire(BURN_TIME, true); } catch (e) {}
      if (alive(victim)) {
        push(victim, v.add(vectorRand().scale(FLUNG_RAND * U)).scale(1 / 20.0));
      } else {
        CrawlerAttack.fling(Corpse.of(victim, false), v);
      }
      return;
    }
    const body = Corpse.of(victim, false);
    if (!body) {
      hurtEntity(victim, 100000, this.entity);
      return;
    }
    CrawlerAttack.fling(body, v);
    remove(victim);
  }

  /** Fling(body, vel): charred and burning. */
  static fling(body, v) {
    if (!body) return;
    body.charred = true;
    body.setTint(0x46322d);
    try { body.entity.setOnFire(BURN_TIME, true); } catch (e) {}
    body.v = v.add(vectorRand().scale(FLUNG_RAND * U)).scale(1 / 20.0);
  }

  /** ENT:Release() */
  release() {
    const victim = this.getVictim();
    if (victim && Victims.victimOf(victim) === this) Victims.setVictimOf(victim, null);
    if (victim instanceof Corpse && victim.rotting() && !this.devoured) this.leftover = victim;
    if (isPlayer(victim)) this.letGo(victim);
    this.setVictim(null);
    this.setAct(ACT_NONE);
    this.lair = null;
    this.carryDir = null;
    this.biteStage = null;
    this.bitePart = null;
    this.devoured = false;
    this.snaggedSince = NaN;
  }

  releaseNow() {
    this.release();
  }

  /** ENT:Mercy(): god-mode victims go free. */
  mercy() {
    const victim = this.getVictim();
    if (!victim) return false;
    if (isPlayer(victim)) {
      if (!godMode(victim)) return false;
      this.release();
      return true;
    }
    if (!(victim instanceof Corpse) || !Victims.spared(victim)) return false;
    this.release();
    Victims.spare(victim, this.now);
    return true;
  }

  // ---- bodies ----

  /** ENT:IsCarrion(rag) */
  isCarrion(rag) {
    return rag instanceof Corpse && rag.rotting();
  }

  /** ENT:Heart(rag) */
  heart(rag) {
    return rag instanceof Corpse ? rag.chest() : center(rag);
  }

  /** ENT:Shun(corpse, now): gives up on a body it can't get to. */
  shun(corpse, now) {
    this.shunned.set(corpse.id, now + SHUN_TIME);
    this.craving = null;
    if (this.leftover === corpse) this.leftover = null;
  }

  shuns(corpse, now) {
    return (this.shunned.get(corpse.id) || 0) > now;
  }

  /** ENT:Ring(corpse, now): a way in to a body it can't see, along the reek. */
  ring(corpse, now) {
    let seen = this.rings.get(corpse.id);
    if (seen && now - seen.at < RING_GAP && !(seen.node && seen.node.dead)) return seen;
    const p = this.pos, h = this.heart(corpse);
    seen = { at: now, open: !this.trace(p, h).hit, node: null, searched: false };
    this.rings.set(corpse.id, seen);
    if (seen.open) return seen;
    const cloud = Scent.of(this.dimension).reeks.get(corpse.id);
    const nodes = [];
    if (cloud) {
      for (const t of cloud) {
        let n = t.first;
        while (n) {
          if (!n.dead) nodes.push([n, n.pos.distanceTo(p) + n.pos.distanceTo(h)]);
          n = n.next;
        }
      }
    }
    nodes.sort((a, b) => a[1] - b[1]);
    for (let i = 0; i < Math.min(nodes.length, RING_TRIES); i++) {
      const n = nodes[i][0];
      if (this.smells(n)) {
        seen.node = n;
        break;
      }
    }
    seen.searched = true;
    return seen;
  }

  /** ENT:Approach(corpse, now) */
  approach(corpse, now) {
    const p = this.pos, h = this.heart(corpse);
    let g = h;
    const r = this.ring(corpse, now);
    if (!r.open && r.node) {
      r.node = this.followTrail(r.node);
      g = r.node.pos;
    }
    const left = (p.distanceTo(g) + g.distanceTo(h)) / U;
    if (this.craving !== corpse || now - this.cravedAt > CRAVE_GAP) {
      this.craving = corpse;
      this.craveLeft = left;
      this.craveSince = now;
    } else if (left < this.craveLeft - CRAVE_CLOSER) {
      this.craveLeft = left;
      this.craveSince = now;
    } else if (now - this.craveSince > GIVE_UP) {
      this.shun(corpse, now);
    }
    this.cravedAt = now;
    return g;
  }

  /** ENT:Carrion(): the nearest body it knows of, can smell, or can see. */
  carrion() {
    if (S.get("eat_corpses") === 0 || !this.isHungry()) return null;
    const now = this.now;
    const p = this.pos;
    let best = null, bestDist = 0;
    for (const rag of corpsesIn(this.dimension)) {
      if (this.isCarrion(rag) && !this.shuns(rag, now)) {
        const h = this.heart(rag);
        const d = h.distanceTo(p) / U;
        if (best === null || d < bestDist) {
          const known = rag === this.leftover && d < LEFTOVER_RANGE;
          const diedAt = Number.isNaN(rag.diedAt) ? now : rag.diedAt;
          let smelt = d < CARRION_RANGE && now - diedAt > AIRBORNE;
          const way = smelt && d >= SMELL_NEAR ? this.ring(rag, now) : null;
          if (way) smelt = way.open || !!way.node;
          if (known || smelt || (d < CARRION_RANGE && this.clear(p, rag, h, Mask.OPAQUE))) {
            best = rag;
            bestDist = d;
          }
        }
      }
    }
    return best;
  }

  /** ENT:Scavenge(corpse): takes hold of a body it has reached. */
  scavenge(corpse) {
    const c = this.heart(corpse);
    if (c.distanceTo(this.pos) / U >= ATTACK_REACH * this.scale || !this.clear(this.pos, corpse, c, Mask.SOLID)) return false;
    Effects.at(this.dimension, c, pick(GRAB_SOUNDS), 75, randInt(80, 95), 1);
    this.setPrey(null);
    this.setVictim(corpse);
    this.carryDir = norm(c.subtract(this.pos));
    this.eaten = 0;
    if (corpse instanceof Corpse && corpse.shared()) this.feedHere(this.now);
    else this.carryOff(this.now);
    return true;
  }

  /** ENT:Sate(now) */
  sate(now) {
    this.fedAt = now;
    this.satedUntil = now + S.get("sated_time") / (1 + ANGER_HUNGER * this.anger) / this.wits();
  }

  /** ENT:Strike(npc): the strike lands on a mob. */
  strike(target) {
    const now = this.now;
    if (isPlayer(target) || !living(target) || Victims.shrugs(target, this, now)) {
      this.release();
      return;
    }
    const c = center(target);
    const dir = norm(c.subtract(this.pos));
    dismount(target);
    ejectRiders(target);
    const corpse = Victims.grab(target, this, now);
    if (!corpse) {
      this.release();
      this.skewer(target, now);
      return;
    }
    Effects.at(this.dimension, c, pick(GRAB_SOUNDS), 75, randInt(80, 95), 1);
    this.setVictim(corpse);
    this.carryDir = dir;
    this.eaten = 0;
    this.carryOff(now);
  }

  /** ENT:Skewer(npc, now): no body could be made - it eats it on the spot. */
  skewer(npc, now) {
    const c = center(npc);
    if (S.on("integrate")) {
      this.setTaken(this.getTaken() + PARTS.length);
      Effects.at(this.dimension, c, pick(GULP_SOUNDS), 75, randInt(45, 55), 1);
      remove(npc);
      this.sate(now);
      return;
    }
    Effects.spray(this.dimension, c, this.bodyUp, 14);
    Effects.blood(this.dimension, c, false, 10);
    Effects.at(this.dimension, c, pick(RIP_SOUNDS), 80, randInt(85, 100), 1);
    Effects.at(this.dimension, c, pick(CRUNCH_SOUNDS), 75, randInt(80, 95), 1);
    hurtEntity(npc, Math.max(health(npc), 1) * 10 + 1000, this.entity);
    if (valid(npc) && alive(npc)) {
      Victims.shrug(npc, now);
      return;
    }
    this.spit(BONES[0]);
    this.sate(now);
  }

  /** ENT:Seize(ply, now): the strike lands on a player. */
  seize(ply, now) {
    if (!alive(ply) || godMode(ply) || isSpectator(ply)) {
      this.release();
      return;
    }
    dismount(ply);
    Effects.at(this.dimension, center(ply), pick(GRAB_SOUNDS), 75, randInt(80, 95), 1);
    this.seizedAt = positionOf(ply);
    this.nextNip = now + rand(NIP_TIME_LO, NIP_TIME_HI);
    this.carryDir = norm(center(ply).subtract(this.pos));
    const m = Marks.of(ply);
    m.free = 0;
    m.holder = this;
    Hud.struggle(ply, this, 0);
    Effects.punch(ply, -12, rand(-8, 8), rand(-10, 10));
    Presence.frighten(this.dimension, this.seizedAt, 600, 20, false, now);
    this.setAct(ACT_GRAPPLE);
    this.setActStart(now);
    this.setState("grapple");
  }

  /** ENT:LetGo(ply) */
  letGo(ply) {
    if (Victims.holder(ply) !== this) return;
    Marks.of(ply).holder = null;
    Grip.free(ply);
    Hud.struggle(ply, null, 0);
  }

  /** ENT:Knows(trick) */
  knows(trick) {
    return this.know ? this.know.get(trick) || 0 : 0;
  }

  /** ENT:Learn(ply): what it gets from eating someone who's slipped it before. */
  learn(plyId) {
    const skills = plyId ? SOULS.digest(plyId) : null;
    if (!skills) return null;
    if (!this.know) this.know = new Map();
    for (const [k, v] of skills) this.know.set(k, Math.min(KNOW_MAX, (this.know.get(k) || 0) + v));
    return skills;
  }

  /** ENT:Meal(corpse): its stomach's record of this body. */
  meal(corpse) {
    let v = corpse.meals.get(this.id);
    if (v) return v;
    if (corpse.who) v = this.stomach.add(corpse.who.copy(), this.now);
    else v = this.stomach.add({ name: "body", kind: "corpse", type: corpse.kind, n: 0, at: 0, digested: -1, parts: 0, copy() { return this; } }, this.now);
    v.parts = 0;
    corpse.meals.set(this.id, v);
    return v;
  }

  /** ENT:Finish(corpse, v): a body is done. */
  finish(corpse, v) {
    if (v.digested >= 0) return;
    if (Math.random() * 100 < S.get("egg_chance")) this.eggReady = true;
    v.tricks = this.learn(corpse.playerId);
    this.stomach.settle(v, this.now);
    this.dirtySave = true;
  }

  /** ENT:GripOn(ply): how fast the coil tightens. */
  gripOn(ply) {
    const m = Marks.of(ply);
    const recent = this.now - m.escapedAt < ESCAPE_MEMORY;
    const tighten = 1 + S.get("escape_tighten") * (recent ? m.escapes : 0);
    return SLIP * this.wits() * tighten * (1 + KNOW_GRIP * this.knows("slip"));
  }

  /** ENT:Grapple(ply, now): reels them in while they struggle. */
  grapple(ply, now) {
    if (!alive(ply) || godMode(ply) || isSpectator(ply)) {
      this.release();
      return;
    }
    const span = Math.max(0.5, S.get("struggle_time"));
    const t = now - this.getActStart();
    if (t >= span) {
      this.overpower(ply, now);
      return;
    }
    const from = this.seizedAt;
    const want = from.add(this.pos.subtract(from).scale(REEL * smooth(t / span))).add(0, LIFT_UP * U * Math.min(1, t * 4), 0);
    if (this.tickCount !== this.lastReel) {
      this.lastReel = this.tickCount;
      if (Trace.noCollision(this.dimension, want.x - 0.3, want.y, want.z - 0.3, want.x + 0.3, want.y + 1.8, want.z + 0.3)) {
        Grip.hold(ply, want.add(0, SEAT_HIPS, 0));
      } else {
        Grip.hold(ply, positionOf(ply).add(0, SEAT_HIPS, 0));
      }
    }
    const m = Marks.of(ply);
    m.free = Math.max(0, m.free - this.frameTime * this.gripOn(ply));
    if (this.tickCount % 2 === 0) Hud.struggle(ply, this, m.free);

    if (now >= this.nextNip) {
      this.nextNip = now + rand(NIP_TIME_LO, NIP_TIME_HI);
      hurtEntity(ply, NIP_DAMAGE * HEALTH_SCALE, this.entity);
      Effects.punch(ply, rand(2, 5), rand(-3, 3), rand(-4, 4));
      Effects.at(this.dimension, center(ply), SND.PLAYER_ATTACK_WEAK, 60, randInt(130, 160), 0.5);
    }
  }

  /** ENT:Struggled(ply): a jump press while it has them. */
  struggled(ply) {
    if (this.getAct() !== ACT_GRAPPLE || !same(this.getVictim(), ply)) return;
    const now = Clock.now();
    const m = Marks.of(ply);
    const credit = Math.min(PRESS_BURST, (Number.isNaN(m.credit) ? PRESS_BURST : m.credit) + (now - (Number.isNaN(m.pressAt) ? now : m.pressAt)) * PRESS_RATE);
    m.pressAt = now;
    m.credit = Math.max(0, credit - 1);
    if (credit < 1) return;
    m.free += PRESS_GAIN;
    Effects.punch(ply, rand(-3, 3), rand(-3, 3), rand(-5, 5));
    if (m.free >= 1) {
      this.brokeFree(ply, now);
      return;
    }
    Hud.struggle(ply, this, m.free);
    if (Math.random() < 0.35) Effects.at(this.dimension, center(ply), pick(GRAB_SOUNDS), 60, randInt(100, 120), 0.5);
  }

  /** ENT:BrokeFree(ply, now) */
  brokeFree(ply, now) {
    this.release();
    const m = Marks.of(ply);
    m.free = 0;
    const recent = now - m.escapedAt < ESCAPE_MEMORY;
    m.escapes = (recent ? m.escapes : 0) + 1;
    m.escapedAt = now;
    SOULS.watch(ply, "slip", now);
    Presence.scare(ply, SPOOKED, now);
    let away = center(ply).subtract(this.pos);
    away = new Vec3(away.x, 0, away.z);
    away = away.lengthSqr() > U * U ? norm(away) : this.facing;
    const pushV = away.scale(THROWN_OUT * U).add(0, THROWN_UP * U, 0);
    push(ply, pushV.scale(1 / 20.0));
    Effects.punch(ply, -15, 0, rand(-10, 10));
    this.stun(ply, now);
  }

  /** ENT:Stun(by, now): knocked back reeling when someone fights free. */
  stun(by, now) {
    this.setAct(ACT_STUN);
    this.setActStart(now);
    this.setState("stunned");
    this.stunUntil = now + STUN_TIME;
    this.letGoUntil = now + 0.3;
    this.vel = norm(this.pos.subtract(center(by))).scale(STUN_KNOCK * U);
    this.goal = null;
    Effects.sound(this, PAIN_SOUNDS[nextInt(PAIN_SOUNDS.length)], 90, randInt(160, 185));
    Effects.at(this.dimension, this.pos, SND.SLIME_SQUISH, 75, randInt(70, 85), 1);
    this.enrage(by, now);
  }

  /** ENT:Overpower(ply, now): they didn't get free in time. It bites, and drags them off. */
  overpower(ply, now) {
    this.letGo(ply);
    Victims.setVictimOf(ply, null);
    if (!isPlayer(ply)) {
      this.release();
      return;
    }
    hurtEntity(ply, S.get("damage") * 2, this.entity);
    const rag = alive(ply) ? Victims.take(ply, this, now) : Corpse.of(ply, false);
    if (!rag) {
      this.release();
      hurtEntity(ply, 100000, this.entity);
      return;
    }
    Effects.at(this.dimension, rag.position(), pick(GRAB_SOUNDS), 75, randInt(70, 85), 1);
    this.setVictim(rag);
    this.eaten = 0;
    this.carryOff(now);
  }

  /** A fresh catch: off somewhere quiet to eat it, as in the original - or, with drag_prey off, here. */
  carryOff(now) {
    if (S.on("drag_prey")) this.startDrag(now);
    else this.feedHere(now);
  }

  /** ENT:FeedHere(now) */
  feedHere(now) {
    const v = this.getVictim();
    Victims.setVictimOf(v, this);
    this.lair = this.pos;
    this.setAct(ACT_FEED);
    this.setActStart(now);
    this.setState("feed");
    this.biteStage = null;
    this.bitePart = null;
    this.feedUntil = now + PULL_TIME + (v instanceof Corpse && v.partless() ? TORSO_TIME : FEED_CAP);
  }

  /** ENT:StartDrag(now) */
  startDrag(now) {
    const v = this.getVictim();
    Victims.setVictimOf(v, this);
    if (v instanceof Corpse) v.holder = this;
    this.setAct(ACT_DRAG);
    this.setActStart(now);
    this.setState("drag");
    this.lair = this.findLair(null);
    this.actDeadline = now + DRAG_TIME;
    this.biteStage = null;
    this.bitePart = null;
  }

  /** How far the nearest player who counts is: it pays no mind to creative or spectating ones. */
  nearestPlayer(spot) {
    let nearest = Infinity;
    if (ignoresPlayers()) return nearest;
    for (const ply of playersIn(this.dimension)) {
      if (alive(ply) && !isSpectator(ply) && !godMode(ply)) nearest = Math.min(nearest, positionOf(ply).distanceTo(spot) / U);
    }
    return nearest;
  }

  /** ENT:FindLair(threat): somewhere tucked away, far from people and out of the threat's sight. */
  findLair(threat) {
    const p = this.pos;
    let best = p;
    let bestScore = -Infinity;
    for (let i = 0; i < LAIR_TRIES; i++) {
      let dir = vectorRand();
      dir = norm(new Vec3(dir.x, dir.y * 0.3, dir.z));
      const tr = this.trace(p, p.add(dir.scale(rand(LAIR_RANGE_LO, LAIR_RANGE_HI) * U)));
      const spot = tr.pos.subtract(dir.scale(32 * U));
      let score = Math.min(this.nearestPlayer(spot), 3000);
      if (threat) {
        score += Math.min(threat.distanceTo(spot) / U, 3000);
        if (this.trace(threat, spot).hit) score += OUT_OF_SIGHT;
      }
      if (this.trace(spot, spot.add(0, 400 * U, 0)).hit) score += 600;
      for (const side of SIDES) {
        if (this.trace(spot, spot.add(side.scale(200 * U))).hit) score += 150;
      }
      if (score > bestScore) {
        best = spot;
        bestScore = score;
      }
    }
    return best;
  }

  /** ENT:Disturbed(): someone's come too close while it eats (creative players don't count). */
  disturbed() {
    if (ignoresPlayers()) return false;
    for (const ply of playersIn(this.dimension)) {
      if (alive(ply) && !isSpectator(ply) && !godMode(ply) && !Victims.isVictim(ply) && center(ply).distanceTo(this.pos) / U < DISTURB_RANGE) return true;
    }
    return false;
  }

  /** ENT:Pull(now): how far the body has been drawn in to the mouth. */
  pull(now) {
    if (this.getAct() !== ACT_FEED) return 0;
    const t = now - this.getActStart();
    return clamp((t + 0.06 * Math.sin(t * 12)) / PULL_TIME, 0, 1);
  }

  /** ENT:HoldPoint(now, dt): where the body is held - trailing behind, or up at the mouth to be eaten. */
  holdPoint(now, dt) {
    const p = this.pos, up = this.bodyUp;
    const h = this.bodyHeight_;
    let dir = this.carryDir ? this.carryDir : this.facing.scale(-1);
    const speed = this.vel.length() / U;
    if (speed > 20) {
      const r = TRAIL_RATE * Math.max(1, speed / TRAIL_SPEED);
      dir = lerpV(ease(dt, r), dir, this.facing.scale(-1));
    }
    dir = dir.subtract(up.scale(dir.dot(up)));
    if (dir.lengthSqr() < 1e-4) dir = this.facing.scale(-1);
    dir = norm(dir);
    this.carryDir = dir;

    const carry = p.subtract(up.scale(h * 0.6 * U)).add(dir.scale(h * 1.1 * U));
    const t = now - this.getActStart() - PULL_TIME;
    let mouth = p;
    if (S.on("abdomen")) mouth = p.subtract(up.scale(Math.min(h, this.room) * BELLY_TALL * U));
    if (this.getAct() === ACT_FEED && t > 0) {
      const s = Math.max(0, Math.sin(t * GULP_RATE * Math.PI * 2));
      mouth = mouth.add(up.scale((S.on("integrate") ? HEAVE_DEPTH : GULP_DEPTH) * s * s * U));
    }
    return lerpV(smooth(this.pull(now)), carry, mouth);
  }

  /** ENT:Held(corpse): the bones it holds the body by. */
  heldBones(corpse) {
    const part = corpse.currentPart();
    if (part === 0 || (part === 1 && this.getAct() !== ACT_FEED)) return ["Spine2"];
    return PARTS[part - 1].grip;
  }

  /** ENT:HoldCorpse(corpse, hold, stiffness, grip) */
  holdCorpse(corpse, hold, stiffness, grip) {
    const held = this.heldBones(corpse);
    let gripAt = Vec3.ZERO;
    let frac = 0;
    for (const b of held) {
      gripAt = gripAt.add(corpse.isHumanoid() ? corpse.bone(b) : corpse.middle());
      frac += Corpse.boneFrac(b);
    }
    gripAt = gripAt.scale(1.0 / held.length);
    frac /= held.length;
    this.holdLag = gripAt.distanceTo(hold) / U;
    if (this.holdLag > 600) {
      this.release();
      return;
    }
    corpse.pullTo(gripAt, hold, stiffness, grip, this.vel, corpse.isHumanoid() ? frac : 0.5);

    const now = this.now;
    if (this.holdLag > SNAG_LAG || this.trace(this.pos, gripAt).hit) {
      if (Number.isNaN(this.snaggedSince)) this.snaggedSince = now;
      if (now - this.snaggedSince > SNAG_TIME) this.release();
    } else {
      this.snaggedSince = NaN;
    }
  }

  /** ENT:Stab(phys): the bite goes in. */
  stab(corpse, p) {
    corpse.thrash(0.25, 1);
    Effects.blood(this.dimension, p, false, 4);
    Effects.at(this.dimension, p, pick(STAB_SOUNDS), 70, randInt(80, 100), 0.8);
    if (Math.random() < 0.5) Effects.at(this.dimension, p, pick(CRUNCH_SOUNDS), 65, randInt(85, 110), 0.6);
  }

  /** ENT:Rip(phys, corpse): it tears a mouthful out. */
  rip(corpse, p) {
    const dir = norm(this.bodyUp.add(vectorRand().scale(0.5)));
    corpse.thrash(0.5, 1);
    Effects.spray(this.dimension, p, dir, 8);
    Effects.blood(this.dimension, p, false, 6);
    Effects.at(this.dimension, p, pick(RIP_SOUNDS), 72, randInt(85, 110), 0.8);
    Victims.wound(corpse, this, p, this.now);
    this.eaten++;
    const k = Math.min(1, this.eaten / DRAINED);
    corpse.setTint(rgb(255 - 150 * k, 255 - 205 * k, 255 - 205 * k));
    Clock.after(LUMP_TIME, () => {
      if (!this.isRemoved()) Effects.at(this.dimension, this.pos, pick(GULP_SOUNDS), 60, randInt(70, 90), 0.6);
    });
  }

  /** ENT:Knead(phys): integration mode's stab, pressing the body in. */
  knead(corpse) {
    corpse.thrash(0.1, 1);
  }

  /** ENT:Suck(phys, corpse): integration mode's rip, drawing it in whole. */
  suck(corpse, p) {
    corpse.push(norm(this.pos.subtract(p)).scale(RIP_FORCE * 0.5 * U * 0.1));
    Victims.wound(corpse, this, p, this.now);
    this.eaten++;
    const k = Math.min(1, this.eaten / DRAINED);
    corpse.setTint(rgb(255 - 165 * k, 255 - 190 * k, 255 - 175 * k));
  }

  /** ENT:Consume(corpse, part, now): a whole part is gone. */
  consume(corpse, part, now) {
    const p = this.pos;
    this.setGorged(this.getGorged() + 1);
    if (S.on("integrate")) {
      this.takeIn(corpse, part, now);
      return;
    }
    corpse.setEatenMask(corpse.eatenMask() | (1 << (part - 1)));
    Effects.spray(this.dimension, p, this.bodyUp, 16);
    Effects.at(this.dimension, p, pick(CONSUME_SOUNDS), 80, randInt(85, 100), 1);
    Clock.after(0.6, () => {
      if (!this.isRemoved()) Effects.at(this.dimension, this.pos, pick(GULP_SOUNDS), 70, randInt(55, 70), 1);
    });
    this.swallowed(corpse, part, now);
    this.spit(BONES[part - 1]);
  }

  /** ENT:Swallowed(corpse, part, now) */
  swallowed(corpse, part, now) {
    const v = this.meal(corpse);
    v.parts = Math.min(v.parts + 1, PARTS.length);
    if (corpse.currentPart() === 0) {
      v.parts = PARTS.length;
      this.finish(corpse, v);
      this.devoured = true;
      this.feedUntil = Math.min(this.feedUntil, now + FINISH_TIME);
    }
    Victims.maimed(corpse, PARTS[part - 1].grip[0], this, now);
  }

  /** ENT:Gulp(corpse): a body with no parts goes down whole. */
  gulp(corpse) {
    const p = this.pos;
    const v = this.meal(corpse);
    v.parts = PARTS.length;
    this.finish(corpse, v);
    this.devoured = true;
    this.setGorged(this.getGorged() + PARTS.length);
    if (S.on("integrate")) {
      this.setTaken(this.getTaken() + PARTS.length);
      Effects.at(this.dimension, p, pick(GULP_SOUNDS), 75, randInt(40, 50), 1);
      return;
    }
    Effects.spray(this.dimension, corpse.middle(), this.bodyUp, 16);
    Effects.at(this.dimension, p, pick(CONSUME_SOUNDS), 80, randInt(75, 90), 1);
    Clock.after(0.6, () => {
      if (!this.isRemoved()) Effects.at(this.dimension, this.pos, pick(GULP_SOUNDS), 75, randInt(45, 60), 1);
    });
  }

  /** ENT:TakeIn(corpse, part, now): integration mode keeps what it eats. */
  takeIn(corpse, part, now) {
    this.setTaken(this.getTaken() + 1);
    corpse.setWhole(true);
    corpse.setEatenMask(corpse.eatenMask() | (1 << (part - 1)));
    Effects.at(this.dimension, this.pos, pick(GULP_SOUNDS), 75, randInt(45, 55), 1);
    if (corpse.voice && !corpse.insideVoiced) {
      corpse.insideVoiced = true;
      this.voices.push({ voice: corpse.voice, kind: corpse.kind });
      this.voicePitch.push(corpse.pitch);
      if (this.voices.length > MAX_VOICES) {
        this.voices.shift();
        this.voicePitch.shift();
      }
    }
    this.swallowed(corpse, part, now);
  }

  /** ENT:Murmur(now): those it has taken in cry out from inside it. */
  murmur(now) {
    if (!this.voices.length || S.get("victim_voices") === 0) return;
    if (Number.isNaN(this.nextMurmur)) this.nextMurmur = now + rand(MURMUR_GAP_LO, MURMUR_GAP_HI);
    if (now < this.nextMurmur || this.getAct() !== ACT_NONE) return;
    this.nextMurmur = now + rand(MURMUR_GAP_LO, MURMUR_GAP_HI);
    const i = nextInt(this.voices.length);
    const v = this.voices[i];
    const help = /villager|wandering_trader/.test(v.kind) ? "mob.villager.no" : v.voice.ambient || v.voice.hurt;
    const s = this.getPrey() ? help : v.voice.death || v.voice.hurt;
    if (s) Effects.play(this.dimension, this.pos, s, 0.35, this.voicePitch[i] * 0.92 * v.voice.pitch);
  }

  /** ENT:Spit(models): coughs up the bones a moment later. */
  spit(count) {
    if (count <= 0) return;
    Clock.after(rand(SPIT_DELAY_LO, SPIT_DELAY_HI), () => {
      if (this.isRemoved()) return;
      const p = this.pos, up = this.bodyUp;
      Effects.at(this.dimension, p, SND.LLAMA_SPIT, 70, randInt(80, 100), 0.8);
      for (let i = 0; i < count; i++) {
        const at = p.add(vectorRand().scale(4 * U));
        let bone;
        try { bone = this.dimension.spawnItem(new ItemStack("minecraft:bone", 1), at.plain()); } catch (e) {}
        if (!bone) continue;
        const v = norm(up.add(vectorRand().scale(0.6))).scale(rand(SPIT_SPEED_LO, SPIT_SPEED_HI) * U);
        push(bone, v.scale(1 / 20.0));
        SPAT.push(bone);
        for (let k = SPAT.length - 1; k >= 0; k--) if (!valid(SPAT[k])) SPAT.splice(k, 1);
        if (SPAT.length > MAX_BONES) remove(SPAT.shift());
      }
    });
  }

  /** ENT:Feed(corpse, now): the feeders bite, stab, rip and swallow. */
  feed(corpse, now) {
    const t = now - this.getActStart() - PULL_TIME;
    if (t < 0) return;
    const seed = this.getSeed();
    const whole = S.on("integrate");
    if (!this.biteStage || !this.bitePart) {
      this.biteStage = new Array(FEEDERS + 1).fill(-Infinity);
      this.bitePart = new Array(FEEDERS + 1).fill(0);
    }
    for (let k = 1; k <= FEEDERS; k++) {
      const [n, u] = biteCycle(k, t);
      const stage = n * 3 + (u < BITE_IN ? 0 : u < BITE_RIP ? 1 : 2);
      const last = this.biteStage[k];
      this.biteStage[k] = stage;
      const s3 = ((stage % 3) + 3) % 3;
      if (last !== -Infinity && stage !== last && s3 !== 0) {
        if (s3 === 1) this.bitePart[k] = corpse.currentPart();
        const part = this.bitePart[k];
        const bone = biteBone(seed, k, n, part);
        const at = corpse.isHumanoid() ? corpse.bone(bone) : corpse.middle();
        if (s3 === 1) {
          if (whole) this.knead(corpse);
          else this.stab(corpse, at);
          Victims.pierced(corpse, now);
        } else {
          if (whole) this.suck(corpse, at);
          else this.rip(corpse, at);
          if (part !== 0 && part === corpse.currentPart()) {
            corpse.rips++;
            if (corpse.rips >= Math.max(2, Math.ceil(PARTS[part - 1].rips / this.wits()))) {
              corpse.rips = 0;
              this.consume(corpse, part, now);
            }
          }
        }
        if (corpse.isRemoved()) return;
      }
    }
  }

  /** ENT:PonderAct(now): thinking while it's busy with someone. */
  ponderAct(now) {
    const act = this.getAct();
    if (!this.awake()) {
      this.goal = null;
      return;
    }
    if (this.mercy()) {
      this.goal = null;
      return;
    }
    const victim = this.getVictim();
    if (act !== ACT_STUN && (!victim || gone(victim))) {
      this.release();
      return;
    }
    if (act === ACT_STRIKE) {
      this.goal = positionOf(victim);
      this.pace = 1;
    } else if (act === ACT_GRAPPLE || act === ACT_SEAR) {
      this.goal = null;
    } else if (act === ACT_STUN) {
      this.goal = null;
      if (now >= this.stunUntil) this.release();
    } else if (act === ACT_DRAG) {
      this.goal = this.lair;
      const there = this.reached(this.lair) || now > this.actDeadline;
      if (there && Victims.fighting(victim)) {
        this.goal = null;
        if (this.disturbed()) this.startDrag(now);
      } else if (there) {
        this.setAct(ACT_FEED);
        this.setActStart(now);
        this.setState("feed");
        this.feedUntil = now + PULL_TIME + FEED_CAP;
        if (victim instanceof Corpse && victim.currentPart() === 0) this.feedUntil = now + PULL_TIME + TORSO_TIME;
      }
    } else if (act === ACT_FEED) {
      this.goal = null;
      const corpse = victim instanceof Corpse ? victim : null;
      const shared = !!corpse && corpse.shared();
      if (!this.devoured && !shared && S.on("drag_prey") && this.disturbed()) {
        this.startDrag(now);
      } else if (now > this.feedUntil) {
        if (corpse && Victims.alive(corpse)) Victims.kill(corpse, this, now);
        if (corpse && !this.devoured && corpse.partless()) this.gulp(corpse);
        if (this.devoured && !shared && corpse) corpse.discard();
        this.sate(now);
        this.release();
      }
    }
  }

  /** ENT:UpdateAct(now): every step of an attack. */
  updateAct(now) {
    const act = this.getAct();
    if (act === ACT_OUT && now >= this.outUntil) this.wake(now);
    if (act === ACT_NONE || act === ACT_STUN || !this.awake()) return;
    const victim = this.getVictim();
    if (!victim || gone(victim)) {
      this.release();
      return;
    }
    if (this.mercy()) return;

    if (act === ACT_STRIKE) {
      if (isObj(victim) || !alive(victim)) {
        this.release();
        return;
      }
      const t = now - this.getActStart();
      if (!this.lunged && t >= STRIKE_WINDUP) {
        this.lunged = true;
        Effects.at(this.dimension, this.pos, SND.PLAYER_ATTACK_SWEEP, 75, randInt(60, 75), 1);
      }
      if (t >= IMPACT_TIME) {
        const c = center(victim);
        const reach = MISS_REACH * this.scale * (1 + KNOW_REACH * this.knows("dodge"));
        if (c.distanceTo(this.pos) / U >= reach || !this.reachable(victim)) {
          if (isPlayer(victim)) SOULS.watch(victim, "dodge", now);
          this.release();
        } else if (isPlayer(victim)) {
          this.seize(victim, now);
        } else {
          this.strike(victim);
        }
      }
    } else if (act === ACT_GRAPPLE) {
      if (isPlayer(victim)) this.grapple(victim, now);
      else this.release();
    } else if (act === ACT_SEAR) {
      if (now - this.getActStart() >= SEAR_TIME) this.incinerate(victim);
    } else if (victim instanceof Corpse) {
      this.holdCorpse(victim, this.holdPoint(now, this.frameTime), 8, 1);
      if (this.getAct() === ACT_FEED && this.getVictim() === victim) this.feed(victim, now);
    } else {
      this.release();
    }
  }
}
