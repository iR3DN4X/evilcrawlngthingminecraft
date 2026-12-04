// Scent.java (sv_scent.lua): every quarter second players and mobs leave a node on their trail. Nodes
// fade with a 45 second half-life and are gone after 240. Crawlers sniff the strongest node within 400
// units and follow the trail forward. A body that dies leaves a "reek" of spokes leading in to it.
//
// One scent map per dimension. Mobs leave trails only while a crawler is out in their dimension
// (players always do, as in the original).

import { Vec3 } from "./lib/vec.js";
import { U, clamp, lerp, rand } from "./lib/m.js";
import * as Trace from "./lib/trace.js";
import { isMob, isPlayer, alive, valid, pos, crouching, sprinting, isSpectator, walks } from "./lib/ents.js";
import { Presence } from "./api.js";
import * as Marks from "./marks.js";
import * as S from "./settings.js";

export const DROP_INTERVAL = 0.25;
const DROP_SPACING = 48;
const LINGER_REFRESH = 3;
const TELEPORT = 512;
const HALF_LIFE = 45;
const MAX_AGE = 240;
const BLEED_TIME = 10;
const NPC_SLOW = 40, NPC_FAST = 240;
const FEAR = 1.5;
const FIGHTING = 0.4;
const CELL = 128;
const DEATH_SPOKES = 8;
const DEATH_STEP = 120;
const DEATH_REACH = 960;
const DEATH_LIFT = 16;
export const FRESH = 3;

export class Node {
  constructor() {
    this.pos = null;
    this.time = 0;
    this.strength = 0;
    this.trail = null;
    this.prev = null;
    this.next = null;
    this.npc = false;
    this.fear = false;
    this.dead = false;
    this.cell = 0;
    this.ground = null;
    this.normal = null;
  }
}

export class Trail {
  constructor() {
    this.owner = null;   // the entity (or corpse object) the trail belongs to
    this.ownerId = null;
    this.death = false;
    this.cloud = null;
    this.first = null;
    this.last = null;
  }
}

const LEVELS = new Map();
const HURT_AT = new Map();

function key(ix, iy, iz) {
  return `${ix},${iy},${iz}`;
}

function cellOf(p) {
  return key(Math.floor(p.x / (CELL * U)), Math.floor(p.y / (CELL * U)), Math.floor(p.z / (CELL * U)));
}

export class Scent {
  static of(dimension) {
    let s = LEVELS.get(dimension.id);
    if (!s) {
      s = new Scent(dimension);
      LEVELS.set(dimension.id, s);
    }
    return s;
  }

  static clearAll() {
    LEVELS.clear();
    HURT_AT.clear();
  }

  constructor(dimension) {
    this.dimension = dimension;
    this.cells = new Map();
    this.trails = new Set();
    this.active = new Map();   // owner id -> Trail
    this.reeks = new Map();    // owner id -> Trail[]
    /** Scent.npcs: the mobs in this dimension that crawlers look at (refreshed every drop). */
    this.npcs = [];
    this.lastPos = new Map();
    this.speed = new Map();
  }

  insert(node) {
    const k = cellOf(node.pos);
    let cell = this.cells.get(k);
    if (!cell) {
      cell = new Set();
      this.cells.set(k, cell);
    }
    cell.add(node);
    node.cell = k;
  }

  remove(node) {
    const cell = this.cells.get(node.cell);
    if (cell) {
      cell.delete(node);
      if (!cell.size) this.cells.delete(node.cell);
    }
    node.dead = true;
  }

  air(cloud) {
    for (const trail of cloud) {
      let node = trail.first;
      while (node) {
        this.remove(node);
        node = node.next;
      }
      this.trails.delete(trail);
    }
  }

  /** Scent.Reek(pos, owner, strength): spokes of scent leading in to a body. */
  reek(p, owner, strength, now) {
    const ownerId = owner ? owner.id : null;
    if (ownerId && this.reeks.has(ownerId)) this.air(this.reeks.get(ownerId));
    const center = p.add(0, DEATH_LIFT * U, 0);
    const cloud = [];
    const turn = rand(0, Math.PI * 2);
    for (let i = 1; i <= DEATH_SPOKES; i++) {
      const a = turn + i / DEATH_SPOKES * Math.PI * 2;
      const dir = new Vec3(Math.cos(a), 0, Math.sin(a));
      const tr = Trace.line(this.dimension, center, center.add(dir.scale(DEATH_REACH * U)));
      const trail = new Trail();
      trail.owner = owner;
      trail.ownerId = ownerId;
      trail.death = true;
      trail.cloud = cloud;
      for (let k = Math.floor(tr.fraction * DEATH_REACH / DEATH_STEP); k >= 0; k--) {
        const node = new Node();
        node.pos = center.add(dir.scale(k * DEATH_STEP * U));
        node.time = now;
        node.trail = trail;
        node.prev = trail.last;
        node.strength = strength / (1 + k * DEATH_STEP / DEATH_REACH);
        if (trail.last) trail.last.next = node;
        else trail.first = node;
        trail.last = node;
        this.insert(node);
      }
      this.trails.add(trail);
      cloud.push(trail);
    }
    if (ownerId) this.reeks.set(ownerId, cloud);
  }

  static intensity(node, now) {
    return node.strength * Math.pow(0.5, (now - node.time) / HALF_LIFE);
  }

  static hurt(ent, now) {
    HURT_AT.set(ent.id, now);
  }

  static hurtAt(ent) {
    const t = HURT_AT.get(ent.id);
    return t === undefined ? -Infinity : t;
  }

  /** How fast a mob moved over the last drop interval (EvilCrawlerSpeed), units per second. */
  speedOf(ent) {
    return this.speed.get(ent.id) || 0;
  }

  strengthOf(ent, now) {
    let s = 1;
    if (isMob(ent)) {
      s = lerp(clamp((this.speedOf(ent) - NPC_SLOW) / (NPC_FAST - NPC_SLOW), 0, 1), 0.6, 1.6);
      // mob.getTarget() != null: Bedrock can't read a target, so "it has been fighting lately" (main.js)
      const mk = Marks.peek(ent);
      if (mk && mk.fightingUntil > now) s += FIGHTING;
      if (Presence.afraid(ent, now)) s += FEAR;
    } else if (isPlayer(ent)) {
      if (crouching(ent)) s = 0.35;
      else if (sprinting(ent)) s = 1.6;
    }
    if (now - Scent.hurtAt(ent) < BLEED_TIME) s += 1.5;
    return s;
  }

  static leavesScent(ent, victims) {
    if (isMob(ent)) return alive(ent) && !victims.isVictim(ent) && walks(ent);
    if (isPlayer(ent)) return alive(ent) && !isSpectator(ent) && !victims.isVictim(ent) && S.get("attack_players") !== 0;
    return false;
  }

  drop(ent, now) {
    const p = pos(ent);
    let trail = this.active.get(ent.id);
    const last = trail ? trail.last : null;
    if (last) {
      const moved = p.distanceTo(last.pos) / U;
      if (moved > TELEPORT) trail = null;
      else if (moved < DROP_SPACING && now - last.time < LINGER_REFRESH) return;
    }
    if (!trail) {
      trail = new Trail();
      trail.owner = ent;
      trail.ownerId = ent.id;
      this.active.set(ent.id, trail);
      this.trails.add(trail);
    }
    trail.owner = ent;
    const node = new Node();
    node.pos = p;
    node.time = now;
    node.strength = this.strengthOf(ent, now);
    node.trail = trail;
    node.prev = trail.last;
    node.npc = isMob(ent);
    node.fear = Presence.afraid(ent, now);
    if (trail.last) trail.last.next = node;
    else trail.first = node;
    trail.last = node;
    this.insert(node);
  }

  prune(now) {
    for (const trail of [...this.trails]) {
      let node = trail.first;
      while (node && now - node.time > MAX_AGE) {
        this.remove(node);
        node = node.next;
      }
      if (node) {
        node.prev = null;
        trail.first = node;
      } else {
        this.trails.delete(trail);
        if (trail.ownerId && this.active.get(trail.ownerId) === trail) this.active.delete(trail.ownerId);
      }
    }
  }

  /** Scent.Strongest(pos, radius, now, weigh, reach), radius in Hammer units. Returns [node, intensity]. */
  strongest(p, radius, now, weigh, reach) {
    let best = null, bestIntensity = 0;
    const r = radius * U, r2 = r * r, c = CELL * U;
    const x0 = Math.floor((p.x - r) / c), x1 = Math.floor((p.x + r) / c);
    const y0 = Math.floor((p.y - r) / c), y1 = Math.floor((p.y + r) / c);
    const z0 = Math.floor((p.z - r) / c), z1 = Math.floor((p.z + r) / c);
    for (let ix = x0; ix <= x1; ix++) {
      for (let iy = y0; iy <= y1; iy++) {
        for (let iz = z0; iz <= z1; iz++) {
          const cell = this.cells.get(key(ix, iy, iz));
          if (!cell) continue;
          for (const node of [...cell]) {
            if (node.pos.distanceToSqr(p) <= r2) {
              const i = weigh ? weigh(node, now) : Scent.intensity(node, now);
              if (i > bestIntensity && (!reach || reach(node))) {
                best = node;
                bestIntensity = i;
              }
            }
          }
        }
      }
    }
    return [best, bestIntensity];
  }

  /** The EvilCrawlerScent timer, every DROP_INTERVAL. */
  tick(now, crawlersOut, victims) {
    for (const ply of this.dimension.getPlayers()) this.visit(ply, now, victims);
    if (crawlersOut) {
      let mobs = [];
      try { mobs = this.dimension.getEntities({ families: ["mob"] }); } catch (e) {}
      this.npcs = mobs.filter((m) => isMob(m));
      for (const npc of this.npcs) this.visit(npc, now, victims);
      const live = new Set(this.npcs.map((m) => m.id));
      for (const id of [...this.lastPos.keys()]) {
        if (!live.has(id)) {
          this.lastPos.delete(id);
          this.speed.delete(id);
        }
      }
    } else {
      this.npcs = [];
    }
    this.prune(now);
  }

  visit(ent, now, victims) {
    if (!valid(ent)) return;
    if (isMob(ent)) {
      const p = pos(ent);
      const lp = this.lastPos.get(ent.id);
      this.speed.set(ent.id, lp ? p.distanceTo(lp) / U / DROP_INTERVAL : 0);
      this.lastPos.set(ent.id, p);
    }
    if (Scent.leavesScent(ent, victims)) this.drop(ent, now);
    else this.active.delete(ent.id);
  }

  removed(id) {
    this.active.delete(id);
    const cloud = this.reeks.get(id);
    this.reeks.delete(id);
    if (cloud) this.air(cloud);
  }

  trailList() {
    return [...this.trails];
  }

  static levels() {
    return [...LEVELS.values()];
  }
}
