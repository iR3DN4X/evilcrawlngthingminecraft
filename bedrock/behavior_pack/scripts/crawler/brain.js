// CrawlerBrain.java (sv_brain.lua): how the crawler senses, decides and steers.

import { Vec3 } from "../lib/vec.js";
import { U, UP, clamp, lerp, norm, rand, nextInt, vectorRand, turn, flat } from "../lib/m.js";
import * as Trace from "../lib/trace.js";
import { Mask } from "../lib/trace.js";
import * as S from "../settings.js";
import * as Marks from "../marks.js";
import * as Effects from "../effects.js";
import { S as SND } from "../effects.js";
import * as Debug from "../debug.js";
import * as Thrown from "../thrown.js";
import { Hearing, Presence, SOULS } from "../api.js";
import { Scent } from "../scent.js";
import { Victims } from "../victims.js";
import { CrawlerBody, sq } from "./body.js";
import { ACT_NONE, ACT_OUT, ACT_DEAD } from "./consts.js";
import {
  isObj, gone, same, positionOf, center, eye, nearestPoint, creature, living, mover, velocityOf, godMode, lit,
  visibilityPercent,
} from "./who.js";
import {
  isPlayer, isSpectator, alive, crouching, onGround, playersIn, near, playerById, look, valid, push, pos as posOf, boxCenter,
} from "../lib/ents.js";
import { blocksOf } from "../lib/blocks.js";
import { world } from "@minecraft/server";

export const THINK_INTERVAL = 0.25, QUICK_INTERVAL = 0.1, SNAP = 22;
export const SNAGGED_LO = 120, SNAGGED_HI = 400;
const SNIFF_RADIUS = 400, SCENT_THRESHOLD = 0.12, TOUCH_RANGE = 220, TREMOR_RANGE = 1000, TREMOR_SPEED = 150;
const SIGHT_CLEAR = 500, SIGHT_STILL = 0.2, SIGHT_RUN = 400, SIGHT_CROUCH = 0.5, SIGHT_LIT = 2, FIRED_TIME = 1;
const SIGHT_GAIN = 3, SIGHT_FADE = 0.25, NOTICE = 0.35, LEAD = 0.6, REACHED = 72, SKIP_AHEAD = 260;
const RETRACE_TIME = 4;
const RETRACE_BACK = 30;
const LIFT = 16, SEARCH_TIME = 8, SEARCH_SPREAD = 300, HUNT_MEMORY = 4, LOST_MEMORY = 20, LOST_PULL = 3;
const STUCK_TIME = 2.5, OVER_VEER = 0.5, VEER_SPREAD = 0.6, LEAP_RANGE = 800, LEAP_SPEED = 600;
const LEAP_ARCS = [1, 1.5];
const LEAP_GAP = 3, LEAP_MISS = 150, POUNCE_REACH = 450, TIP_GAP = 45, TIP_FUZZ = 700;
const HUNGRY_PULL = 2, DEATH_PULL = 4, SNIFF_TIME = 5, FEAR_PULL = 1.5, GRUDGE_PULL = 2.5, GRUDGE_HOLD = 8;
const GRUDGE_OUTWEIGH = 2, RAGE_BALK = 4, BALK_STEP = 48, BALK_NEAR = 220, FLEE_TIME = 8, FLEE_MIN = 3;
const HIDE_SPREAD_LO = 2.0 / 3, HIDE_SPREAD_HI = 4.0 / 3, HIDE_SIGHT = 1500, HIDE_CEILING = 3, SEEN_RESET = 1;
export const ANGER_MAX = 3, ANGER_FADE = 180, ANGER_PACE = 0.15, KNOW_PACE = 0.15;
const RAGE_WINDOW = 30, RAGE_REACH = 110, OUT_SPREAD_LO = 0.8, OUT_SPREAD_HI = 1.2, RISE_TIME = 1.2, TIRED_SLOW = 0.5;
const BASH_GAP = 2, LISTEN_TIME = 12, MUFFLE = 0.5;
const FOLLOW_FAR = 360, FOLLOW_NEAR = 180, FOLLOW_PACE_LO = 0.25, FOLLOW_PACE_HI = 0.9, FOLLOW_HURRY = 900;
const RIDE_AHEAD = 4;
const VISIT_CELL = 512, VISIT_FORGET = 120;
const HEADINGS = 6;
const TEAR_STALL = 0.75, TEAR_LAPSE = 2, TEAR_GAP = 0.5, TEAR_TIME_LO = 1.5, TEAR_TIME_HI = 5, TEAR_MASS = 400;
const TEAR_PASS = 6, WALL_RANGE = 400, SEEK_STEP = 24;
const SEEK_STEPS = 24;
const GAP_LEVELS = [1, 0.5, 0.25];
const ROUTE_GAP = 1, WAY_TIME = 5, SKIRT_TIME = 15, SKIRT_MIN = 96, STUCK_BACK = 1;
const THROW_GAP_LO = 2.5, THROW_GAP_HI = 5, THROW_REACH = 140, THROW_RANGE_LO = 160, THROW_RANGE_HI = 1400;
const THROW_MASS = 150, THROW_SPEED = 1300;
export const SCATTER_RANGE = 3000, PRESENCE_REACH = 400;

/** RHYTHM: how hard it moves in each state, and its fits of going and stopping. */
const RHYTHM = {
  roam: { pace: 0.09, go: [3, 8], stop: [1, 4], freeze: null },
  search: { pace: 0.55, go: [0.3, 0.8], stop: [0.5, 1.6], freeze: null },
  listen: { pace: 0.8, go: [0.4, 1.1], stop: [0.2, 0.8], freeze: [0.4, 0.9] },
  scavenge: { pace: 1.2, go: [0.6, 1.5], stop: [0.08, 0.3], freeze: null },
  track: { pace: 0.7, go: [0.4, 1.1], stop: [0.3, 1.2], freeze: null },
  hunt: { pace: 1, go: [0.6, 1.5], stop: [0.08, 0.3], freeze: [0.3, 0.7] },
  chase: { pace: 1, go: [0.6, 1.5], stop: [0.08, 0.3], freeze: null },
  strike: { pace: 0, go: null, stop: null, freeze: null },
  drag: { pace: 1.15, go: null, stop: null, freeze: null },
  feed: { pace: 0, go: null, stop: null, freeze: null },
  flee: { pace: 1.2, go: null, stop: null, freeze: null },
  hide: { pace: 0, go: null, stop: null, freeze: null },
  grapple: { pace: 0, go: null, stop: null, freeze: null },
  stunned: { pace: 0, go: null, stop: null, freeze: null },
  watch: { pace: 0, go: null, stop: null, freeze: null },
  rage: { pace: 1.3, go: null, stop: null, freeze: null },
  out: { pace: 0, go: null, stop: null, freeze: null },
  dead: { pace: 0, go: null, stop: null, freeze: null },
  follow: { pace: FOLLOW_PACE_LO, go: null, stop: null, freeze: null },
};
const MOOD_OF = {
  roam: 0, search: 1, listen: 1, scavenge: 1, track: 1, chase: 2, hunt: 2, strike: 2, drag: 2, feed: 1, flee: 2, hide: 0,
  grapple: 2, stunned: 0, watch: 2, rage: 2, out: 0, dead: 0, follow: 0,
};

export function chasing(s) {
  return s === "search" || s === "listen" || s === "track" || s === "chase" || s === "hunt";
}

function trailing(s) {
  return s === "track" || s === "chase";
}

export const PAIN_SOUNDS = [SND.PHANTOM_HURT, SND.PHANTOM_BITE];

/** Perceivable(ent) */
export function perceivable(ent) {
  if (!ent || gone(ent)) return false;
  if (creature(ent)) return living(ent) && !Victims.isVictim(ent);
  if (isPlayer(ent)) return alive(ent) && !Victims.isVictim(ent) && !isSpectator(ent);
  return false;
}

export function ignoresPlayers() {
  return S.get("attack_players") === 0;
}

function cell(p) {
  const c = VISIT_CELL * U;
  return Math.floor(p.x / c) + " " + Math.floor(p.z / c) + " " + Math.floor(p.y / c);
}

/** A heard noise, remembered as a one-node "trail" for the taunt. */
function toNode(n) {
  return { pos: n.pos, time: n.time, trail: { owner: n.source } };
}

/** Rough hardness of what it tears through (Java's getDestroySpeed), for how long a tear takes. */
function hardness(id) {
  if (/glass|pane|leaves|ice|web|cobweb/.test(id)) return 0.3;
  if (/wool|carpet|bed|banner|sponge|hay/.test(id)) return 0.8;
  if (/bars|anvil/.test(id)) return 5;
  if (/pumpkin|melon|mushroom_block|scaffolding|ladder/.test(id)) return 1;
  return 2;
}

export class CrawlerBrain extends CrawlerBody {
  constructor(entity) {
    super(entity);
    // ---- brain state ----
    this.state = null;
    this.pace = 0;
    this.still = false;
    this.fitUntil = 0;
    this.overSince = NaN;
    this.goal = null;
    this.lastKnown = null;
    this.heading = null;
    this.breach = null;
    this.detour = null;
    this.way = null;
    this.wayGoal = null;
    this.wayUntil = 0;
    this.nextRoute = 0;
    this.nextThought = 0;
    this.nextVeer = 0;
    this.breachUntil = 0;
    this.detourUntil = NaN;
    this.riseUntil = 0;
    this.trail = null;
    this.retrace = null;
    this.footing = null;
    this.sniffNode = null;
    this.taunt = null;
    this.noise = null;
    this.loud = 0;
    this.footAt = 0;
    this.progressTime = NaN;
    this.sniffedAt = 0;
    this.searchUntil = 0;
    this.heardAt = NaN;
    this.awareness = new Map();   // id -> { ent, sure }
    this.spotted = new Set();     // ids
    this.inView = new Map();      // id -> ent
    this.lastLook = NaN;
    this.grudge = null;
    this.hunted = null;
    this.closing = null;
    this.grudgeAt = -Infinity;
    this.sensedAt = -Infinity;
    this.closestIn = 0;
    this.closedAt = 0;
    this.spent = null;            // Map<Trail, time>
    this.visited = new Map();
    this.progressGoal = null;
    this.bestDist = 0;
    this.skirtSide = 0;
    this.skirtGoal = null;
    this.skirtSince = 0;
    this.tearing = null;
    this.tearingPos = null;
    this.tearAt = 0;
    this.tearStart = 0;
    this.tearNeed = 0;
    this.nextRend = 0;
    this.nextLeap = 0;
    this.leapFrom = null;
    this.leapTo = null;
    this.nextTip = NaN;
    this.tired = 0;
    this.anger = 0;
    this.calmAt = 0;
    this.blows = 0;
    this.blowAt = -Infinity;
    this.stings = 0;
    this.stungAt = -Infinity;
    this.fled = 0;
    this.hits = null;
    this.outUntil = 0;
    this.nextPain = 0;
    this.fleeFrom = null;
    this.fledAt = 0;
    this.fleeUntil = 0;
    this.restNeed = 0;
    this.hideUntil = 0;
    this.rest = 0;
    this.restAt = 0;
    this.seenSince = NaN;
    this.slunk = false;
    this.balked = new Map();      // id -> until
    this.nextHurl = 0;
    this.puppetAim = null;
    this.bashed = new Map();
    this.frameTime = 1 / 60.0;
    this.holdLag = 0;
  }

  /** How fast it is going, in units per second. */
  speedOf(ent) {
    if (creature(ent)) return Scent.of(this.dimension).speedOf(ent);
    return velocityOf(mover(ent)).length() / U;
  }

  /** ENT:Clear(from, ent, to, mask) */
  clear(from, ent, to, mask = Mask.SOLID) {
    const tr = this.trace(from, to ? to : center(ent), mask);
    return !tr.hit;
  }

  /** ENT:SurfaceDistance(point), units */
  surfaceDistance(point) {
    const to = point.subtract(this.pos);
    return to.subtract(this.bodyUp.scale(to.dot(this.bodyUp))).length() / U;
  }

  /** ENT:Reached(point) */
  reached(point) {
    return !!point && this.surfaceDistance(point) < REACHED && this.pos.distanceTo(point) / U < REACHED + this.bodyHeight_;
  }

  /** ENT:Feels(ent, pos) -> distance (units), or -1 */
  feels(ent, p) {
    if (!perceivable(ent) || (isPlayer(ent) && !this.wants(ent))) return -1;
    const c = center(ent);
    const d = c.distanceTo(p) / U;
    if (this.spotted.has(ent.id) && this.inView.has(ent.id)) return d;
    const body = mover(ent);
    const cr = creature(ent);
    const speed = this.speedOf(ent);
    const tremor = d < TREMOR_RANGE && (cr || !same(body, ent) || onGround(ent)) && speed > TREMOR_SPEED;
    if ((d < TOUCH_RANGE * this.scale || tremor) && this.clear(p, ent)) return d;
    return -1;
  }

  /** ENT:Visibility(ent, pos, now) */
  visibility(ent, p, now) {
    if (!perceivable(ent) || (isPlayer(ent) && !this.wants(ent))) return 0;
    const range = S.get("sight_range") * this.wits();
    const c = center(ent);
    const d = c.distanceTo(p) / U;
    if (d >= range) return 0;
    if (!this.clear(p, ent, eye(ent), Mask.OPAQUE) && !this.clear(p, ent, c, Mask.OPAQUE)) return 0;
    const speed = this.speedOf(ent);
    let v = lerp(Math.min(1, speed / SIGHT_RUN), SIGHT_STILL, 1);
    v *= Math.min(1, 1 - (d - SIGHT_CLEAR) / Math.max(1, range - SIGHT_CLEAR));
    if (isPlayer(ent)) {
      if (crouching(ent)) v *= SIGHT_CROUCH;
      v *= visibilityPercent(ent);
    }
    const m = Marks.peek(ent);
    if ((isPlayer(ent) && lit(ent)) || (m && now - m.firedAt < FIRED_TIME)) v *= SIGHT_LIT;
    return v;
  }

  npcsNear(rangeUnits) {
    const out = [];
    const r = rangeUnits * U;
    for (const npc of Scent.of(this.dimension).npcs) {
      if (valid(npc) && posOf(npc).distanceToSqr(this.pos) < r * r) out.push(npc);
    }
    return out;
  }

  /** ENT:Look(now): builds up awareness of what it can see. */
  look(now) {
    const p = this.pos;
    const dt = Number.isNaN(this.lastLook) ? 0 : Math.min(now - this.lastLook, THINK_INTERVAL * 2);
    this.lastLook = now;
    this.inView = new Map();
    const seen = new Map();
    for (const ply of playersIn(this.dimension)) this.lookAt(ply, p, now, seen);
    if (this.isHungry()) {
      for (const npc of this.npcsNear(S.get("sight_range") * this.wits())) {
        if (this.isEdible(npc)) this.lookAt(npc, p, now, seen);
      }
    }
    for (const [id, a] of [...this.awareness]) {
      let sure = a.sure;
      const v = seen.get(id) || 0;
      sure = clamp(sure + (v * SIGHT_GAIN - SIGHT_FADE) * dt, 0, 1);
      if (this.spotted.has(id) && v > 0) sure = 1;
      if (sure >= 1) this.spotted.add(id);
      else if (sure < NOTICE) this.spotted.delete(id);
      if (sure <= 0 || gone(a.ent)) {
        this.awareness.delete(id);
        this.spotted.delete(id);
      } else {
        a.sure = sure;
      }
    }
    if (this.grudge && this.inView.has(this.grudge.id)) this.grudgeAt = now;
  }

  lookAt(ent, p, now, seen) {
    const v = this.visibility(ent, p, now);
    if (v <= 0) return;
    seen.set(ent.id, v);
    this.inView.set(ent.id, ent);
    if (!this.awareness.has(ent.id)) this.awareness.set(ent.id, { ent, sure: 0 });
    else this.awareness.get(ent.id).ent = ent;
  }

  /** ENT:Glimpse(): something it has noticed but not made out yet. */
  glimpse() {
    let best = null, bestSure = 0;
    for (const [id, ent] of this.inView) {
      const a = this.awareness.get(id);
      const sure = a ? a.sure : 0;
      if (sure >= NOTICE && !this.spotted.has(id) && (best === null || sure > bestSure)) {
        best = ent;
        bestSure = sure;
      }
    }
    return best;
  }

  /** ENT:Lead(ent): where a player is heading. */
  lead(ent) {
    if (!isPlayer(ent)) return positionOf(ent);
    const from = positionOf(ent).add(0, 32 * U, 0);
    const tr = this.trace(from, from.add(velocityOf(mover(ent)).scale(LEAD)));
    return tr.pos.add(tr.normal.scale(16 * U)).subtract(0, 32 * U, 0);
  }

  /** ENT:Sense(): the meal or person it can feel nearest. */
  sense() {
    const p = this.pos;
    const now = this.now;
    let meal = null, person = null, mealDist = 0, personDist = 0;
    if (this.isHungry()) {
      for (const npc of this.npcsNear(Math.max(TREMOR_RANGE, TOUCH_RANGE * this.scale) + 64)) {
        if (this.isEdible(npc) && !this.balks(npc, now)) {
          const d = this.feels(npc, p);
          if (d >= 0 && (meal === null || d < mealDist)) {
            meal = npc;
            mealDist = d;
          }
        }
      }
      // the ones it has seen but which are further than it can feel
      for (const id of this.spotted) {
        const a = this.awareness.get(id);
        const npc = a && a.ent;
        if (npc && !isPlayer(npc) && creature(npc) && this.isEdible(npc) && !this.balks(npc, now)) {
          const d = this.feels(npc, p);
          if (d >= 0 && (meal === null || d < mealDist)) {
            meal = npc;
            mealDist = d;
          }
        }
      }
    }
    if (meal) return meal;
    for (const ply of playersIn(this.dimension)) {
      if (!this.balks(ply, now)) {
        const d = this.feels(ply, p);
        if (d >= 0 && (person === null || d < personDist)) {
          person = ply;
          personDist = d;
        }
      }
    }
    return person;
  }

  /** ENT:Appeal(node, now): how much it wants to follow this node. */
  appeal(node, now) {
    const tr = node.trail;
    const owner = tr.owner;
    const sp = this.spent ? this.spent.get(tr) : undefined;
    if (sp !== undefined && node.time <= sp) return 0;
    if (tr.death) {
      if (S.get("eat_corpses") === 0 || !this.isHungry() || (owner && (!this.isCarrion(owner) || this.shuns(owner, now)))) return 0;
      return Scent.intensity(node, now) * DEATH_PULL;
    }
    if (!owner || gone(owner) || this.balks(owner, now)) return 0;
    let w = 1;
    if (node.npc) {
      if (!(this.isHungry() && this.isEdible(owner))) return 0;
      w = HUNGRY_PULL;
    } else if (!isPlayer(owner) || !this.wouldTake(owner)) {
      return 0;
    }
    if (node.fear) w *= FEAR_PULL;
    if (same(owner, this.grudge)) w *= GRUDGE_PULL;
    if (same(owner, this.hunted) && now - this.sensedAt < LOST_MEMORY) w *= LOST_PULL;
    return Scent.intensity(node, now) * w;
  }

  /** ENT:Spend(node): done with this trail up to here. */
  spend(node) {
    if (!this.spent) this.spent = new Map();
    const cloud = node.trail.cloud ? node.trail.cloud : [node.trail];
    for (const t of cloud) this.spent.set(t, Math.max(this.spent.has(t) ? this.spent.get(t) : node.time, node.time));
  }

  /** ENT:Smells(node) */
  smells(node) {
    return !this.trace(this.pos, node.pos.add(0, LIFT * U, 0)).hit;
  }

  /** ENT:FollowTrail(node) */
  followTrail(node) {
    const p = this.pos;
    while (node.next && !node.next.dead) {
      if (this.reached(node.pos) || (this.retrace === null && node.next.pos.distanceTo(p) / U < SKIP_AHEAD && this.smells(node.next))) {
        node = node.next;
      } else {
        break;
      }
    }
    return node;
  }

  /** ENT:Tread(node, now) */
  tread(node, now) {
    if (this.footing && this.footing.trail !== node.trail) {
      this.footing = null;
      this.footAt = now;
    }
    const foot = this.footing;
    let n = node;
    for (let i = 0; i < 8; i++) {
      if (!n || (foot && n.time <= foot.time)) return;
      if (this.reached(n.pos)) {
        this.footing = n;
        this.footAt = now;
        this.progressTime = now;
        return;
      }
      n = n.prev;
    }
  }

  /** ENT:Backtrack(node) */
  backtrack(node) {
    if (this.footing) return this.footing;
    const p = this.pos;
    let best = null, bestDist = Infinity;
    let n = node.prev;
    for (let i = 0; i < RETRACE_BACK; i++) {
      if (!n) break;
      const d = n.pos.distanceTo(p);
      if (d < bestDist && this.smells(n)) {
        best = n;
        bestDist = d;
      }
      n = n.prev;
    }
    return best;
  }

  /** ENT:Pickup(ent, at): the bit of their trail nearest where they were last seen. */
  pickup(ent, at) {
    if (!ent || !at) return null;
    const tr = Scent.of(this.dimension).active.get(ent.id);
    let n = tr ? tr.last : null, best = null;
    let bestDist = SNIFF_RADIUS * U;
    while (n) {
      const d = n.pos.distanceTo(at);
      if (d < bestDist) {
        best = n;
        bestDist = d;
      }
      n = n.prev;
    }
    return best;
  }

  /** ENT:Around(center, spread): a random spot on its surface near center. spread in units. */
  around(c, spread) {
    const offset = vectorRand().scale(spread * U);
    return c.add(offset).subtract(this.bodyUp.scale(offset.dot(this.bodyUp)));
  }

  /** ENT:SetState(state) */
  setState(s) {
    const r = RHYTHM[s];
    if (s !== this.state) {
      const first = r.freeze ? r.freeze : r.go;
      this.still = !!r.freeze;
      this.fitUntil = first ? this.now + rand(first[0], first[1]) : 0;
      this.overSince = NaN;
    }
    this.state = s;
    this.pace = r.pace;
    this.setMood(MOOD_OF[s]);
  }

  /** ENT:Ponder(): one thought. */
  ponder() {
    const now = this.now;
    const p = this.pos;
    this.murmur(now);

    if (this.getAct() !== ACT_NONE) {
      this.ponderAct(now);
      return;
    }
    if (this.isTamed()) {
      this.follow(now);
      return;
    }
    if (this.state === "rage" && this.rampage(now)) return;
    this.cool(now);
    if (this.state === "flee" && this.lyingLow(now)) return;
    const puppet = S.on("puppet");
    let meal = !puppet ? this.carrion() : null;
    let reek = meal === null && !puppet ? this.reeks(p, now) : null;
    let looked = false;
    let prey = null;
    if ((meal || reek) && this.state !== "hide") {
      this.look(now);
      looked = true;
      prey = this.sense();
      const huntedCreature = this.state === "hunt" && this.hunted && !gone(this.hunted) && creature(this.hunted) && now - this.sensedAt < HUNT_MEMORY;
      if ((prey && creature(prey)) || huntedCreature) {
        meal = null;
        reek = null;
      }
    }
    if (meal) {
      this.taunt = null;
      this.setPrey(null);
      if (this.scavenge(meal)) return;
      this.setState("scavenge");
      this.goal = this.approach(meal, now);
      return;
    }
    if (reek) {
      const heart = reek.trail.last;
      if (!this.reached(heart.pos)) {
        this.taunt = null;
        this.setPrey(null);
        this.setState("scavenge");
        this.trail = reek;
        this.goal = this.approach(reek.trail.owner, now);
        return;
      }
      this.spend(heart);
    }
    if (this.lyingLow(now)) return;

    this.puppeting = puppet;
    if (this.puppeting) {
      this.goal = this.puppetGoal();
      this.pace = 0.4;
      for (const npc of this.npcsNear(TOUCH_RANGE * 4)) {
        if (this.canAttack(npc)) {
          this.startStrike(npc);
          return;
        }
      }
      return;
    }

    this.visited.set(cell(p), now);
    if (this.visited.size > 4096) {
      for (const [k, t] of [...this.visited]) if (now - t > VISIT_FORGET) this.visited.delete(k);
    }

    if (!looked) {
      this.look(now);
      prey = this.sense();
    }
    // Looked for prey first: on its way to a nest a crawler still turns on whoever is standing in front of it.
    if (prey === null && this.eggSeek(now)) return;
    this.setPrey(prey);
    if (prey) {
      this.taunt = null;
      if (this.canAttack(prey)) {
        this.startStrike(prey);
        return;
      }
      if (center(prey).distanceTo(p) / U < BALK_NEAR * this.scale) {
        this.closes(prey, p, now);
      } else if (same(this.closing, prey)) {
        this.closing = null;
      }
      this.setState("hunt");
      this.trail = null;
      this.goal = positionOf(prey);
      this.lastKnown = this.lead(prey);
      this.hunted = prey;
      this.sensedAt = now;
      if (this.pounce(prey, now)) return;
      this.overhead(prey, now);
      return;
    }
    if (this.state === "hunt") {
      if (this.balks(this.hunted, now)) {
        this.setState("roam");
        this.goal = null;
      } else {
        if (now - this.sensedAt < HUNT_MEMORY && !this.reached(this.lastKnown)) {
          this.goal = this.lastKnown;
          return;
        }
        this.setState("search");
        this.goal = this.lastKnown;
        this.searchUntil = now + SEARCH_TIME;
        this.trail = this.pickup(this.hunted, this.lastKnown);
      }
    }

    const gl = this.glimpse();
    if (gl) {
      this.setPrey(gl);
      this.setState("watch");
      this.goal = null;
      this.lastKnown = positionOf(gl);
      return;
    }
    if (this.state === "watch") {
      this.setState("search");
      this.goal = this.lastKnown;
      this.searchUntil = now + SEARCH_TIME;
    }

    const heard = this.listen(now);
    if (heard) {
      const n = heard[0];
      const l = heard[1];
      const need = this.state === "listen" ? this.loud * 0.5 : this.state === "chase" ? 0.5 : this.state === "track" ? 0.3 : 0;
      if (l >= need) {
        this.setState("listen");
        this.noise = n;
        this.loud = l;
        this.goal = n.pos;
        this.lastKnown = n.pos;
        this.trail = null;
        this.pace = RHYTHM.listen.pace * lerp(l, 0.6, 1.2);
      }
    }
    if (this.state === "listen") {
      if (!this.reached(this.goal) && this.noise && now - this.noise.time < LISTEN_TIME) return;
      this.setState("search");
      this.searchUntil = now + SEARCH_TIME;
      this.taunt = this.noise ? toNode(this.noise) : null;
    }

    if (!this.spent) this.spent = new Map();
    if (!trailing(this.state)) {
      this.footing = null;
      this.footAt = now;
      this.retrace = null;
    }
    let node = this.trail;
    if (node && (node.dead || this.appeal(node, now) < SCENT_THRESHOLD * 0.5)) {
      node = null;
      this.retrace = null;
    }
    if (this.retrace === null) {
      const [whiff, strength] = Scent.of(this.dimension).strongest(p, SNIFF_RADIUS, now, (n, t) => this.appeal(n, t), (n) => this.smells(n));
      const behind = !!node && !!whiff && whiff.trail === node.trail && whiff.time < node.time;
      if (whiff && strength >= SCENT_THRESHOLD && !behind && (node === null || strength > this.appeal(node, now) * 1.5)) {
        node = whiff;
      }
    }

    if (node) {
      node = this.followTrail(node);
      this.tread(node, now);
      if (this.retrace && this.footing && this.footing.time >= this.retrace.time) this.retrace = null;
    }
    if (node && now - this.footAt > RETRACE_TIME && !this.reached(node.pos)) {
      const back = this.retrace === null ? this.backtrack(node) : null;
      if (back && back !== node) {
        this.retrace = node;
        node = back;
        this.footAt = now;
      } else {
        this.spent.set(node.trail, node.trail.last.time);
        this.retrace = null;
        node = null;
      }
    }
    if (node) {
      if (this.sniffNode !== node) {
        this.sniffNode = !node.next && this.reached(node.pos) ? node : null;
        this.sniffedAt = now;
      } else if (now - this.sniffedAt > SNIFF_TIME) {
        this.spend(node);
        node = null;
      }
    }
    if (node) {
      this.trail = node;
      this.taunt = null;
      if (node.trail.death) {
        this.setState("scavenge");
      } else if (same(node.trail.owner, this.hunted) && now - this.sensedAt < LOST_MEMORY) {
        this.setState("chase");
      } else {
        this.setState("track");
        this.pace = RHYTHM.track.pace * lerp(Math.min(1, Scent.intensity(node, now)), 0.6, 1);
      }
      if (node.next || !this.reached(node.pos)) {
        this.goal = node.pos;
      } else if (!this.goal || this.reached(this.goal) || this.goal.distanceTo(node.pos) / U > 200) {
        this.goal = this.around(node.pos, 150);
      }
      return;
    }
    this.trail = null;

    if (this.breach && now < this.breachUntil && !this.reached(this.breach)) {
      this.goal = this.breach;
      return;
    }
    this.breach = null;

    if (this.state === "search" && now < this.searchUntil) {
      if (this.reached(this.goal)) this.goal = this.around(this.lastKnown ? this.lastKnown : p, SEARCH_SPREAD);
      return;
    }
    if (this.tipped(now)) return;

    if (this.taunt) {
      const by = this.taunt.trail ? this.taunt.trail.owner : null;
      this.enrage(isPlayer(by) ? by : null, now);
      this.taunt = null;
    }
    if (this.state !== "roam" || now > this.nextVeer) {
      this.heading = this.freshHeading(p, now);
      this.nextVeer = now + rand(4, 9);
    }
    const fledFrom = this.hunted;
    if (this.state === "search" && isPlayer(fledFrom) && alive(fledFrom) && now - this.sensedAt < LOST_MEMORY) {
      SOULS.watch(fledFrom, "outrun", now);
    }
    this.setState("roam");
    this.goal = p.add(this.heading.scale(1000 * U));
  }

  /** ENT:Reeks(pos, now) */
  reeks(p, now) {
    if (!this.spent) this.spent = new Map();
    const [whiff, strength] = Scent.of(this.dimension).strongest(p, SNIFF_RADIUS, now,
      (n, t) => (n.trail.death && n.trail.owner ? this.appeal(n, t) : 0), (n) => this.smells(n));
    return strength >= SCENT_THRESHOLD ? whiff : null;
  }

  /** ENT:FreshHeading(pos, now): somewhere it hasn't been lately. */
  freshHeading(p, now) {
    let best = null, bestAge = 0;
    for (let i = 0; i < HEADINGS; i++) {
      const dir = norm(vectorRand());
      const seen = this.visited.get(cell(p.add(dir.scale(800 * U))));
      const age = seen !== undefined ? now - seen : VISIT_FORGET;
      if (best === null || age > bestAge) {
        best = dir;
        bestAge = age;
      }
    }
    return best;
  }

  /** ENT:Heeds(source) */
  heeds(source) {
    if (!source || gone(source)) return true;
    if (source.typeId && source.getComponent) {
      try {
        const pr = source.getComponent("minecraft:projectile");
        if (pr && pr.owner) source = pr.owner;
      } catch (e) {}
    }
    if (isPlayer(source)) return perceivable(source) && this.wants(source);
    if (creature(source)) return this.isHungry() && this.isEdible(source);
    return true;
  }

  /** ENT:Listen(now) -> [noise, loudness] or null */
  listen(now) {
    const since = Number.isNaN(this.heardAt) ? now : this.heardAt;
    this.heardAt = now;
    const mult = S.get("hearing") * this.wits();
    if (mult <= 0) return null;
    const p = this.pos;
    let best = null, bestLoud = 0;
    for (const n of Hearing.recent(this.dimension, now)) {
      if (n.time > since && this.heeds(n.source)) {
        let range = n.range * mult;
        const d = n.pos.distanceTo(p) / U;
        if (d < range && this.trace(p, n.pos.add(0, LIFT * U, 0)).hit) range *= MUFFLE;
        const l = 1 - d / range;
        if (l > 0 && (best === null || l > bestLoud)) {
          best = n;
          bestLoud = l;
        }
      }
    }
    return best === null ? null : [best, bestLoud];
  }

  /** ENT:CheckProgress(now): notices when it is stuck and tries something else. */
  checkProgress(now) {
    const g = this.way && this.way.length ? this.way[0] : this.goal;
    if (!g) return;
    if (!this.progressGoal || this.progressGoal.distanceTo(g) / U > 100) {
      this.progressGoal = g;
      this.bestDist = Infinity;
      this.progressTime = now;
    }
    if (this.still) {
      this.progressTime = now;
      return;
    }
    const d = this.surfaceDistance(g);
    if (d < this.bestDist - 16 || this.reached(g)) {
      this.bestDist = d;
      this.progressTime = now;
    } else if (now - this.progressTime > STUCK_TIME && !(this.tearing && now - this.tearAt < TEAR_LAPSE)) {
      this.bestDist = d;
      this.progressTime = now;
      this.way = null;
      if (this.skirtSide !== 0) this.skirtSide = 3 - this.skirtSide;
      this.nextRoute = now + STUCK_BACK;
      this.unstick(g, now, STUCK_BACK, g);
    }
  }

  /** ENT:Opening(p, into, up): a way through the wall at p. */
  opening(p, into, up) {
    const h = this.bodyHeight_;
    const squeeze = S.on("squeeze");
    const doors = S.on("open_doors");
    for (let i = 0; i < GAP_LEVELS.length; i++) {
      if (i > 0 && !squeeze) break;
      const from = p.subtract(up.scale(h * (1 - GAP_LEVELS[i]) * U));
      const tr = this.trace(from, from.add(into.scale(h * 3 * U)));
      if (!tr.hit || (doors && tr.isDoor())) return true;
    }
    return false;
  }

  /** ENT:Route(now): a way round the wall between it and the goal. */
  route(now) {
    const g = this.goal;
    if (this.way) {
      if (!g || now > this.wayUntil || this.wayGoal.distanceTo(g) / U > 300) {
        this.way = null;
      } else if (this.reached(this.way[0])) {
        this.way.shift();
        if (!this.way.length) this.way = null;
      }
      if (this.way) return;
    }
    if (!g || this.puppeting || now < this.nextRoute || this.bodyUp.y < 0.7 || this.isSwimmingNow()) return;
    this.nextRoute = now + ROUTE_GAP;

    const p = this.pos, up = this.bodyUp;
    const h = this.bodyHeight_;
    let to = g.subtract(p);
    if (Math.abs(to.dot(up)) / U > h * 2) return;
    to = to.subtract(up.scale(to.dot(up)));
    const dist = to.length() / U;
    if (dist < h * 2) return;
    const tr = this.trace(p, p.add(to.scale(Math.min(dist, WALL_RANGE) / dist)));
    if (!tr.hit || tr.startSolid || tr.isDoor()) return;
    let n = tr.normal.subtract(up.scale(tr.normal.dot(up)));
    if (n.lengthSqr() < 0.25) return;
    n = norm(n);

    const along = n.cross(up), base = tr.pos.add(n.scale(h * U));
    const side = this.side(g, to.dot(along) >= 0 ? 1 : 2, now);
    const reach = [base, base];
    const blocked = [false, false];
    const far = [null, null];
    const order = [side, 3 - side];
    for (let i = 1; i <= SEEK_STEPS; i++) {
      for (const s of order) {
        if (blocked[s - 1]) continue;
        const last = reach[s - 1];
        const q = base.add(along.scale((s === 1 ? 1 : -1) * i * SEEK_STEP * U));
        if (this.trace(last, q).hit) {
          blocked[s - 1] = true;
        } else {
          reach[s - 1] = q;
          far[s - 1] = q;
          if (this.opening(q, n.scale(-1), up)) {
            this.way = [q, q.subtract(n.scale(h * 3 * U))];
            this.wayGoal = g;
            this.wayUntil = now + WAY_TIME;
            return;
          }
        }
      }
    }
    if (now - this.skirtSince > SKIRT_TIME) return;
    for (const s of order) {
      const q = far[s - 1];
      if (q && q.distanceTo(base) / U >= SKIRT_MIN && !this.reached(q)) {
        this.skirtSide = s;
        this.way = [q];
        this.wayGoal = g;
        this.wayUntil = now + WAY_TIME;
        return;
      }
    }
  }

  /** ENT:Side(goal, toward, now) */
  side(g, toward, now) {
    if (!this.skirtGoal || this.skirtGoal.distanceTo(g) / U > 300) {
      this.skirtGoal = g;
      this.skirtSide = toward;
      this.skirtSince = now;
    }
    return this.skirtSide;
  }

  /** ENT:Unstick(to, now, time, from) */
  unstick(to, now, time, from) {
    if (this.isSwimmingNow()) {
      this.veer(now, time, from);
      return;
    }
    if (this.leap(to, now, false)) return;
    if (this.bodyUp.y < -0.5) {
      this.letGoUntil = now + 0.4;
    } else {
      this.veer(now, time, from);
    }
  }

  /** ENT:Leap(to, now, meant): a ballistic jump that clears everything on the way. */
  leap(to, now, meant) {
    if (now < this.nextLeap || this.getAct() !== ACT_NONE) return false;
    const from = this.pos;
    if (!meant && this.leapFrom && from.distanceTo(this.leapFrom) / U < LEAP_MISS && to.distanceTo(this.leapTo) / U < LEAP_MISS) return false;
    const d = to.add(0, LIFT * U, 0).subtract(from);
    const dist = d.length() / U;
    if (dist > LEAP_RANGE || dist < REACHED) return false;
    const g = 600 * U;
    for (const arc of LEAP_ARCS) {
      const t = Math.max(0.35, dist / LEAP_SPEED) * arc;
      const v = d.scale(1 / t).add(0, g * t / 2, 0);
      let last = from;
      let clr = true;
      for (let i = 1; i <= 6; i++) {
        const s = t * i / 6;
        const q = from.add(v.scale(s)).subtract(0, g * s * s / 2, 0);
        if (this.trace(last, q).hit) {
          clr = false;
          break;
        }
        last = q;
      }
      if (clr) {
        this.vel = v;
        this.letGoUntil = now + t * 0.6;
        this.nextLeap = now + t + LEAP_GAP;
        this.leapFrom = from;
        this.leapTo = to;
        this.progressTime = now + t;
        return true;
      }
    }
    return false;
  }

  /** ENT:Bash(door, at): forces a door open, or tears through a prop. */
  bash(tr, at) {
    if (!tr || !tr.info) return;
    if (!tr.isDoor()) {
      this.tear(tr, at);
      return;
    }
    if (!S.on("open_doors")) return;
    const b = tr.block;
    const id = tr.info.id;
    const key = `${b.x},${b.y},${b.z}`;
    if (this.now < (this.bashed.get(key) || 0)) return;
    this.bashed.set(key, this.now + BASH_GAP);
    if (this.bashed.size > 256) for (const [k, t] of [...this.bashed]) if (t < this.now) this.bashed.delete(k);
    const w = blocksOf(this.dimension);
    try {
      const block = w.block(b.x, b.y, b.z);
      if (block) {
        let perm = block.permutation;
        if (perm.getState("open_bit") === false) {
          block.setPermutation(perm.withState("open_bit", true));
          w.forget(b.x, b.y, b.z);
          // a door's other half
          if (/door$/.test(id) && !/trapdoor$/.test(id)) {
            const upper = perm.getState("upper_block_bit") === true;
            const oy = upper ? b.y - 1 : b.y + 1;
            const other = w.block(b.x, oy, b.z);
            if (other && other.typeId === block.typeId) {
              try { other.setPermutation(other.permutation.withState("open_bit", true)); } catch (e) {}
              w.forget(b.x, oy, b.z);
            }
          }
          Effects.play(this.dimension, at, SND.DOOR_OPEN, 1, 1);
        }
      }
    } catch (e) {}
    const bang = /iron/.test(id) ? SND.ZOMBIE_ATTACK_IRON_DOOR : SND.ZOMBIE_ATTACK_WOODEN_DOOR;
    Effects.play(this.dimension, at, bang, 1.2, (80 + nextInt(16)) / 100);
  }

  /** ENT:Tear(ent, at): rips through a prop in its way while it's after someone. */
  tear(tr, at) {
    if (S.get("tear") === 0 || !tr.info.tearable) return;
    let griefing = true;
    try { griefing = world.gameRules.mobGriefing !== false; } catch (e) {}
    if (!griefing) return;
    const breaching = this.now < this.breachUntil && this.getAct() === ACT_NONE;
    const since = Number.isNaN(this.progressTime) ? this.now : this.progressTime;
    if (!(chasing(this.state) || this.state === "rage" || breaching) || this.now - since < TEAR_STALL) return;
    const b = tr.block;
    const key = `${b.x},${b.y},${b.z}`;
    if (this.tearingPos !== key || this.now - this.tearAt > TEAR_LAPSE) {
      const mass = hardness(tr.info.id) * 200;
      this.tearing = tr;
      this.tearingPos = key;
      this.tearStart = this.now;
      this.tearNeed = lerp(Math.min(1, mass / TEAR_MASS), TEAR_TIME_LO, TEAR_TIME_HI);
    }
    this.tearAt = this.now;
    if (this.goal) {
      this.breach = this.goal;
      this.breachUntil = Math.max(this.breachUntil, this.now + TEAR_LAPSE);
    }
    const isMetal = tr.info.metal;
    if (this.now >= this.nextRend) {
      this.nextRend = this.now + TEAR_GAP * rand(0.7, 1.3);
      const strain = isMetal ? SND.ZOMBIE_ATTACK_IRON_DOOR : SND.ZOMBIE_ATTACK_WOODEN_DOOR;
      Effects.play(this.dimension, at, strain, 1.4, (80 + nextInt(31)) / 100);
      Effects.shake(this.dimension, at, 2, 700);
      if (isMetal) Effects.sparks(this.dimension, at);
      Effects.spread(this.dimension, (q) => Effects.particle(this.dimension, "minecraft:critical_hit_emitter", q), at, 1, 0.2, 0.2, 0.2);
    }
    if (this.now - this.tearStart < this.tearNeed) return;
    this.tearing = null;
    this.tearingPos = null;
    if (this.breach) this.breachUntil = this.now + TEAR_PASS;
    const snap = isMetal ? SND.ANVIL_LAND : SND.ZOMBIE_BREAK_WOODEN_DOOR;
    Effects.play(this.dimension, at, snap, 1.4, (80 + nextInt(21)) / 100);
    try { this.dimension.runCommand(`setblock ${b.x} ${b.y} ${b.z} air destroy`); } catch (e) {}
    blocksOf(this.dimension).forget(b.x, b.y, b.z);
  }

  /** ENT:Veer(now, time, from): a short detour off to one side. */
  veer(now, time, from) {
    const p = this.pos, up = this.bodyUp;
    let dir = norm(this.around(p, 1).subtract(p));
    if (from) {
      let away = p.subtract(from);
      away = away.subtract(up.scale(away.dot(up)));
      if (away.lengthSqr() > U * U) dir = norm(norm(away).add(dir.scale(VEER_SPREAD)));
    }
    this.detour = dir.scale(400 * U);
    this.detourUntil = now + time;
  }

  /** ENT:Tipped(now): the hunter setting's hunch. */
  tipped(now) {
    const hunter = S.get("hunter");
    if (hunter <= 0 || ignoresPlayers() || !this.isHungry()) return false;
    if (Number.isNaN(this.nextTip)) this.nextTip = now + TIP_GAP / hunter * rand(0.3, 1);
    if (now < this.nextTip) return false;
    this.nextTip = now + TIP_GAP / hunter * rand(0.7, 1.3);
    const picks = [];
    for (const ply of playersIn(this.dimension)) {
      if (alive(ply) && !isSpectator(ply) && this.wants(ply)) picks.push(ply);
    }
    if (!picks.length) return false;
    const fuzz = TIP_FUZZ / hunter * U;
    this.lastKnown = positionOf(picks[nextInt(picks.length)]).add(rand(-fuzz, fuzz), 0, rand(-fuzz, fuzz));
    this.setState("search");
    this.goal = this.lastKnown;
    this.searchUntil = now + SEARCH_TIME * 2;
    return true;
  }

  /** ENT:Pounce(prey, now): drops on them from the ceiling. */
  pounce(prey, now) {
    if (this.bodyUp.y > -0.5 || this.isSwimmingNow()) return false;
    const p = this.pos, at = positionOf(prey);
    if ((p.y - at.y) / U < this.bodyHeight_ * 2) return false;
    if (new Vec3(at.x - p.x, 0, at.z - p.z).length() / U > POUNCE_REACH * this.scale || !this.clear(p, prey)) return false;
    return this.leap(at, now, false);
  }

  /** ENT:Overhead(prey, now): it is right over someone it can't get at - go round. */
  overhead(prey, now) {
    if (this.isSwimmingNow() || this.surfaceDistance(positionOf(prey)) >= REACHED) {
      this.overSince = NaN;
      return;
    }
    if (!Number.isNaN(this.detourUntil) && now < this.detourUntil) return;
    const below = center(prey).subtract(this.pos).dot(this.bodyUp) / U < -this.bodyHeight_;
    if (Number.isNaN(this.overSince)) this.overSince = now;
    if ((below && this.bodyUp.y < -0.5) || now - this.overSince > S.get("reroute_time") / this.wits()) {
      this.overSince = NaN;
      this.unstick(positionOf(prey), now, OVER_VEER, positionOf(prey));
    }
  }

  /** ENT:Fits(now): the stop-start rhythm. */
  fits(now) {
    const r = this.state ? RHYTHM[this.state] : null;
    if (this.puppeting || !r || !r.go) {
      this.still = false;
      return;
    }
    if (now < this.fitUntil) return;
    this.still = !this.still;
    const span = this.still ? r.stop : r.go;
    this.fitUntil = now + rand(span[0], span[1]);
  }

  /** ENT:Winded(): slow until it has chased its strength back after a knockout. */
  winded() {
    if (this.tired <= 0) return 1;
    const span = S.get("tired_time");
    if (span <= 0) {
      this.tired = 0;
      return 1;
    }
    if (chasing(this.state) && !this.still) this.tired = Math.max(0, this.tired - this.frameTime / span);
    return 1 - TIRED_SLOW * this.tired;
  }

  /** ENT:Switched(): ai_disabled - here the "noai" tag on the crawler (/tag @e add noai). */
  switched() {
    let tagged = false;
    try { tagged = this.entity.hasTag("noai"); } catch (e) {}
    if (!tagged) return false;
    if (this.awake() && this.getAct() !== ACT_NONE) this.release();
    this.setPrey(null);
    this.setMood(0);
    this.detourUntil = NaN;
    return true;
  }

  /** ENT:Steer() -> [target (or null), topSpeed (blocks/s), accel] */
  steer() {
    this.rideFacing = null;
    if (this.off) return [null, 0.0, SNAP];
    const rider = this.rider();
    if (rider) return this.ride(rider);
    const now = this.now;
    if (now >= this.nextThought) {
      this.nextThought = now + (this.pace > 0.3 ? QUICK_INTERVAL : THINK_INTERVAL);
      this.ponder();
      this.route(now);
      this.checkProgress(now);
      if (S.on("debug_scent") || S.on("debug")) Debug.goal(this);
    }

    const burst = S.get("burst") * U * this.winded();
    if (!Number.isNaN(this.detourUntil) && now < this.detourUntil) {
      return [this.pos.add(this.detour), this.pace * burst, SNAP];
    }
    if (now < this.riseUntil) return [null, 0.0, SNAP];
    this.fits(now);
    if (this.still) return [null, 0.0, SNAP];
    let pc = this.pace;
    if (chasing(this.state)) pc *= 1 + ANGER_PACE * this.anger + KNOW_PACE * this.knows("outrun");
    if (this.state === "drag") pc *= 1 - clamp((this.holdLag - SNAGGED_LO) / (SNAGGED_HI - SNAGGED_LO), 0, 0.9);
    const target = this.way && this.way.length ? this.way[0] : this.goal;
    return [target, pc * burst, SNAP];
  }

  /** The scent node it is following (crawler.Trail), for the scent view. */
  followedNode() {
    return this.trail;
  }

  // ---- being hurt (ENT:OnTakeDamage -> ENT:Hurt) ----

  /** ENT:Hurt(attacker, from) */
  hurtBy(attacker, from) {
    const now = this.now;
    if (this.getAct() === ACT_DEAD) return;
    if (now >= this.nextPain) {
      this.nextPain = now + 1.5;
      Effects.sound(this, PAIN_SOUNDS[nextInt(PAIN_SOUNDS.length)], 85, 135 + nextInt(21));
    }
    if (this.off) return;
    // tamed: it takes the hit, but doesn't run, rage or turn on anyone
    if (this.isTamed()) return;
    if (this.getAct() === ACT_OUT) {
      this.blame(attacker);
      if (isPlayer(attacker)) this.blows += 1;
      if (S.on("killable") && this.blows >= S.get("kill_hits") * this.birth()) this.die();
      return;
    }
    if (this.raging(now)) {
      this.blame(attacker);
      this.blows += this.weight(attacker);
      const need = S.get("knockout_hits");
      if (need > 0 && this.blows >= need) this.knockOut(now);
      return;
    }
    if (S.on("knockout_anytime") && this.battered(now, this.weight(attacker))) {
      this.blame(attacker);
      this.knockOut(now);
      return;
    }
    if (this.provoked(now, this.weight(attacker))) {
      this.rage(attacker, now);
      return;
    }
    if (this.state === "flee") {
      this.accuse(attacker, now);
      return;
    }
    this.enrage(attacker, now);
    if (!this.flinches(now, this.weight(attacker))) return;

    if (this.getAct() !== ACT_NONE) this.release();
    this.flee(attacker ? eye(attacker) : from, now, false);
    this.trail = null;
    this.detourUntil = NaN;
  }

  /** ENT:Blame(by) */
  blame(by) {
    if (!by || same(by, this)) return;
    this.accuse(by, this.now);
    if (this.grudge) this.lastKnown = positionOf(this.grudge);
  }

  /** ENT:Awake() */
  awake() {
    const act = this.getAct();
    return act !== ACT_OUT && act !== ACT_DEAD;
  }

  /** ENT:KnockOut(now) */
  knockOut(now) {
    if (this.getAct() !== ACT_NONE) this.release();
    this.setRageUntil(now);
    this.setPrey(null);
    this.setAct(ACT_OUT);
    this.setActStart(now);
    this.setState("out");
    this.blows = 0;
    this.outUntil = now + S.get("knockout_time") * rand(OUT_SPREAD_LO, OUT_SPREAD_HI);
    this.letGoUntil = this.outUntil;
    this.goal = null;
    this.trail = null;
    this.detourUntil = NaN;
    this.breach = null;
    this.breachUntil = 0;
    this.scatter(now);
    Effects.sound(this, SND.RAVAGER_STUNNED, 80, 70 + nextInt(11));
    Effects.sound(this, PAIN_SOUNDS[nextInt(PAIN_SOUNDS.length)], 85, 70 + nextInt(16));
  }

  /** ENT:Wake(now) */
  wake(now) {
    this.setAct(ACT_NONE);
    this.regroup();
    Effects.sound(this, SND.SPIDER_AMBIENT, 80, 60 + nextInt(11));
    this.letGoUntil = 0;
    this.riseUntil = now + RISE_TIME;
    this.tired = 1;
    this.anger = ANGER_MAX;
    this.calmAt = now + ANGER_FADE;
    this.spent = null;
    this.heardAt = now;
    this.noise = null;
    this.taunt = null;
    this.setState("search");
    this.goal = this.lastKnown;
    this.searchUntil = now + SEARCH_TIME;
    if (this.grudge && !gone(this.grudge)) {
      this.hunted = this.grudge;
      this.sensedAt = now;
    }
  }

  /** ENT:Scatter(now): everything nearby runs while it is down. */
  scatter(now) {
    Presence.frighten(this.dimension, this.pos, SCATTER_RANGE, this.outUntil - now, true, now);
  }

  /** ENT:Regroup() */
  regroup() {}

  raging(now) {
    return now < this.getRageUntil();
  }

  /** ENT:Weight(attacker): a player's hit counts 1, a mob's npc_hits, both less on a bigger crawler. */
  weight(attacker) {
    return (isPlayer(attacker) ? 1 : S.get("npc_hits")) / this.birth();
  }

  /** ENT:Provoked(now, w) */
  provoked(now, w) {
    if (S.get("rage_time") <= 0) return false;
    if (!this.hits) this.hits = [];
    this.hits.push([now, w]);
    while (this.hits.length && now - this.hits[0][0] > RAGE_WINDOW) this.hits.shift();
    let sum = 0;
    for (const hit of this.hits) sum += hit[1];
    return sum >= S.get("rage_hits");
  }

  /** ENT:Battered(now, w) */
  battered(now, w) {
    const need = S.get("knockout_hits");
    if (need <= 0) return false;
    if (now - this.blowAt > RAGE_WINDOW) this.blows = 0;
    this.blows += w;
    this.blowAt = now;
    return this.blows >= need;
  }

  /** ENT:Flinches(now, w) */
  flinches(now, w) {
    if (S.get("flee") === 0) return false;
    if (now - this.stungAt > RAGE_WINDOW) this.stings = 0;
    this.stings += w;
    this.stungAt = now;
    if (this.stings < S.get("flee_hits") + S.get("nerve") * this.fled) return false;
    this.stings = 0;
    this.fled += 1;
    return true;
  }

  /** ENT:Rage(by, now) */
  rage(by, now) {
    this.hits = null;
    this.blows = 0;
    if (this.getAct() !== ACT_NONE) this.release();
    this.accuse(by, now);
    this.closing = null;
    this.setRageUntil(now + S.get("rage_time"));
    this.setState("rage");
    this.trail = null;
    this.detourUntil = NaN;
    this.goal = null;
    Effects.sound(this, SND.FIRECHARGE_USE, 90, 80);
    Effects.sound(this, SND.BLAZE_SHOOT, 90, 70);
  }

  /** Burnable(ent): who a rage can go for. */
  burnable(ent) {
    if (!ent || gone(ent) || !(isPlayer(ent) || creature(ent))) return false;
    if (Victims.isVictim(ent) || this.isTamed()) return false;
    if (isPlayer(ent)) return alive(ent) && !ignoresPlayers() && !godMode(ent) && !isSpectator(ent);
    return living(ent) && !Victims.shrugged(ent, this.now);
  }

  /** ENT:Accuse(by, now) */
  accuse(by, now) {
    if (!by || same(by, this) || isObj(by)) return;
    const held = this.grudge;
    if (!same(by, held) && this.burnable(held) && now - this.grudgeAt < GRUDGE_HOLD && this.weight(by) <= this.weight(held) * GRUDGE_OUTWEIGH) return;
    this.grudge = by;
    this.grudgeAt = now;
  }

  /** ENT:Balks(ent, now) */
  balks(ent, now) {
    return !!ent && (this.balked.get(ent.id) || 0) > now;
  }

  /** ENT:Quarry(now): who a rage goes for. */
  quarry(now) {
    const p = this.pos;
    const g = this.burnable(this.grudge) ? this.grudge : null;
    if (g && !this.balks(g, now)) {
      if (this.clear(p, g, null, Mask.OPAQUE)) this.grudgeAt = now;
      if (now - this.grudgeAt < GRUDGE_HOLD) return g;
    }
    let best = null;
    let bestDist = S.get("sight_range") * this.wits();
    const r = bestDist * U;
    for (const ent of near(this.dimension, p, r)) {
      if (ent.id === this.id || same(ent, g)) continue;
      if (this.burnable(ent) && !this.balks(ent, now)) {
        const d = center(ent).distanceTo(p) / U;
        if (d < bestDist && this.clear(p, ent, null, Mask.OPAQUE)) {
          best = ent;
          bestDist = d;
        }
      }
    }
    if (!best) return g;
    this.grudge = best;
    this.grudgeAt = now;
    return best;
  }

  /** ENT:Closes(target, pos, now): gives up on someone it can't get any closer to. */
  closes(target, p, now) {
    const d = nearestPoint(target, p).distanceTo(p) / U;
    if (!same(this.closing, target) || d < this.closestIn - BALK_STEP) {
      this.closing = target;
      this.closestIn = d;
      this.closedAt = now;
    } else if (now - this.closedAt > RAGE_BALK) {
      this.balked.set(target.id, now + GRUDGE_HOLD);
      this.closing = null;
    }
  }

  /** ENT:Rampage(now) */
  rampage(now) {
    if (!this.raging(now)) {
      this.flee(null, now, false);
      return false;
    }
    const p = this.pos;
    const target = this.quarry(now);
    this.setPrey(target);
    if (!target) {
      if (!this.goal || this.reached(this.goal)) this.goal = this.around(p, 600);
      return true;
    }
    if (nearestPoint(target, p).distanceTo(p) / U < RAGE_REACH * this.scale && this.reachable(target)) {
      this.sear(target);
      return true;
    }
    this.goal = positionOf(target);
    this.hurl(target, now);
    this.closes(target, p, now);
    this.overhead(target, now);
    return true;
  }

  /** ENT:Throwable(ent) -> mass in kg, or -1 */
  throwable(ent) {
    const t = ent.typeId || "";
    let mass;
    if (t === "minecraft:item") mass = 5;
    else if (t === "minecraft:armor_stand") mass = 10;
    else if (t === "minecraft:tnt") mass = 50;
    else if (t === "minecraft:falling_block") mass = 80;
    else if (/boat$/.test(t) || /raft$/.test(t)) mass = 100;
    else if (/minecart$/.test(t)) mass = 140;
    else return -1;
    try {
      const r = ent.getComponent("minecraft:rideable");
      if (r && r.getRiders().length) return -1;
      const riding = ent.getComponent("minecraft:riding");
      if (riding) return -1;
    } catch (e) {}
    if (mass > THROW_MASS * this.scale) return -1;
    return mass;
  }

  /** ENT:Hurl(target, now): flings a loose prop at them. */
  hurl(target, now) {
    if (S.get("throw") === 0 || now < this.nextHurl || !this.burnable(target)) return false;
    this.nextHurl = now + rand(THROW_GAP_LO, THROW_GAP_HI);
    const p = this.pos;
    const aim = center(target);
    const d = aim.distanceTo(p) / U;
    if (d < THROW_RANGE_LO || d > THROW_RANGE_HI || !this.clear(p, target, null, Mask.OPAQUE)) return false;
    let best = null, bestMass = 0;
    const r = THROW_REACH * this.scale * U;
    for (const ent of near(this.dimension, p, r)) {
      const mass = this.throwable(ent);
      if (mass > 0 && (best === null || mass > bestMass) && !Trace.line(this.dimension, boxCenter(ent), aim).hit) {
        best = ent;
        bestMass = mass;
      }
    }
    if (!best) return false;
    const from = boxCenter(best);
    const t = Math.max(0.15, from.distanceTo(aim) / U / THROW_SPEED);
    const fall = 16;
    const v = aim.subtract(from).scale(1 / t).add(0, 0.5 * fall * t, 0);
    push(best, v.scale(1 / 20.0));
    Thrown.track(best, target, this, bestMass, now);
    Effects.play(this.dimension, from, SND.PLAYER_ATTACK_SWEEP, 1, (70 + nextInt(21)) / 100);
    return true;
  }

  /** ENT:Flee(threat, now, slink) */
  flee(threat, now, slink) {
    this.setPrey(null);
    this.setState("flee");
    this.goal = this.findLair(threat);
    this.fleeFrom = threat;
    this.fledAt = now;
    this.fleeUntil = now + FLEE_TIME;
    this.slunk = slink;
    this.breach = null;
    this.breachUntil = 0;
  }

  /** ENT:Watcher(): someone who can see where it's hiding. */
  watcher() {
    const p = this.pos;
    const r = HIDE_SIGHT * U;
    for (const ent of near(this.dimension, p, r)) {
      if (!(isPlayer(ent) || creature(ent))) continue;
      if (perceivable(ent) && !this.trace(eye(ent), p, Mask.OPAQUE).hit) return ent;
    }
    return null;
  }

  /** ENT:LyingLow(now): fleeing to a lair, then hiding until it has rested unseen long enough. */
  lyingLow(now) {
    if (this.state === "flee") {
      this.hurl(this.grudge, now);
      if (this.goal && !this.reached(this.goal) && now < this.fleeUntil) return true;
      if (now - this.fledAt < FLEE_MIN) {
        this.goal = this.findLair(this.fleeFrom);
        return true;
      }
      this.setState("hide");
      if (!this.slunk) {
        this.restNeed = S.get("hide_time") * rand(HIDE_SPREAD_LO, HIDE_SPREAD_HI);
        this.hideUntil = now + this.restNeed * HIDE_CEILING;
      }
      this.rest = 0;
      this.restAt = now;
      this.seenSince = NaN;
    }
    if (this.state !== "hide") return false;
    if (this.rest < this.restNeed && now < this.hideUntil) {
      this.goal = null;
      const w = this.watcher();
      if (w) {
        if (Number.isNaN(this.seenSince)) this.seenSince = now;
        if (now - this.seenSince > SEEN_RESET) this.flee(eye(w), now, true);
      } else {
        this.rest += now - this.restAt;
        this.seenSince = NaN;
      }
      this.restAt = now;
      return true;
    }
    this.setState("roam");
    return false;
  }

  /** ENT:Enrage(by, now) */
  enrage(by, now) {
    this.accuse(by, now);
    this.anger = Math.min(ANGER_MAX, this.anger + 1);
    this.calmAt = now + ANGER_FADE;
  }

  /** ENT:Cool(now) */
  cool(now) {
    if (this.anger > 0 && now > this.calmAt) {
      this.anger -= 1;
      this.calmAt = now + ANGER_FADE;
      if (this.anger === 0) this.grudge = null;
    }
  }

  // ---- tamed (the Crawler Tamer): following its owner about, and being ridden ----

  /** Whoever tamed it, while they're in this world and not spectating. */
  ownerPlayer() {
    if (!this.owner) return null;
    const p = playerById(this.owner);
    return p && alive(p) && !isSpectator(p) && p.dimension.id === this.dimension.id ? p : null;
  }

  /** A tamed crawler's whole thought: keep near whoever tamed it. */
  follow(now) {
    this.setPrey(null);
    this.trail = null;
    this.retrace = null;
    this.taunt = null;
    this.noise = null;
    this.hunted = null;
    this.grudge = null;
    this.closing = null;
    this.puppeting = false;
    const o = this.ownerPlayer();
    const d = o === null ? 0 : center(o).distanceTo(this.pos) / U;
    const going = this.state === "follow";
    if (o === null || d < FOLLOW_NEAR || (!going && d < FOLLOW_FAR)) {
      if (this.state !== "roam") this.setState("roam");
      this.goal = null;
      this.way = null;
      this.detourUntil = NaN;
      return;
    }
    this.setState("follow");
    this.pace = clamp((d - FOLLOW_NEAR) / FOLLOW_HURRY, FOLLOW_PACE_LO, FOLLOW_PACE_HI);
    this.goal = positionOf(o);
    this.lastKnown = this.goal;
  }

  /**
   * Ridden: steered the way the netherite spider is. W/S drive it the way the rider is facing and A/D
   * strafe across that while it turns to face the same way, so it goes in any direction. The keys come
   * from the rider's movement input (InputInfo.getMovementVector: y forward, x > 0 left - Java's zza/xxa).
   */
  ride(rider) {
    this.setPrey(null);
    this.puppeting = false;
    if (this.getAct() !== ACT_NONE) return [null, 0.0, SNAP];
    let mv = { x: 0, y: 0 };
    try { mv = rider.inputInfo.getMovementVector(); } catch (e) {}
    const forward = clamp(mv.y, -1, 1), strafe = clamp(mv.x, -1, 1);
    if (forward * forward + strafe * strafe < 1e-4) return [null, 0.0, SNAP];
    let yaw = 0;
    try { yaw = rider.getRotation().y; } catch (e) {}
    const ahead = this.surfaceWay(Vec3.directionFromRotation(0, yaw));
    const left = this.surfaceWay(Vec3.directionFromRotation(0, yaw - 90));
    const wish = ahead.scale(forward).add(left.scale(strafe));
    if (wish.lengthSqr() < 1e-4) return [null, 0.0, SNAP];
    if (ahead.lengthSqr() > 0.5) this.rideFacing = ahead;
    return [this.pos.add(norm(wish).scale(this.bodyHeight_ * RIDE_AHEAD * U)), S.get("ride_speed"), SNAP];
  }

  /** A level direction turned onto the surface it clings to, the way the floor turns to become it. */
  surfaceWay(lvl) {
    const d = turn(UP, lvl, this.bodyUp, 1)[1];
    return norm(flat(d, this.bodyUp));
  }

  /** ENT:PuppetGoal(): where the player who spawned it is aiming. */
  puppetGoal() {
    if (!this.master) return null;
    const ply = playerById(this.master);
    if (!ply) return null;
    const e = eye(ply);
    const tr = this.trace(e, e.add(look(ply).scale(4096 * U)));
    return tr.hit ? tr.pos : null;
  }
}
