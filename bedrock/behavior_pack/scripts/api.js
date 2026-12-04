// iR3DN4X's Evil API: the parts the crawler uses (ported from the Garry's Mod Evil API), as in the
// Java mod's Stomach.java, Souls.java, Hearing.java and Presence.java.

import { U, clamp, lerp, norm, vectorRand } from "./lib/m.js";
import { Vec3 } from "./lib/vec.js";
import * as S from "./settings.js";
import * as Marks from "./marks.js";
import { isMob, isPlayer, alive, valid, pos, nameOf, health, maxHealth, mainHand, near, push } from "./lib/ents.js";
import { crawlersIn, crawlerOf } from "./registry.js";

// ---------------------------------------------------------------- Stomach (sv_stomach.lua)
/** Evil.Describe(ent) plus what the stomach adds. */
export class Victim {
  constructor() {
    this.n = 0;
    this.name = "";
    this.kind = "thing";
    this.type = "";
    this.weapon = null;
    this.player = false;
    this.health = 0;
    this.at = 0;
    this.digested = -1;
    this.parts = 0;
    this.tricks = null;
  }

  copy() {
    const v = new Victim();
    v.name = this.name;
    v.kind = this.kind;
    v.type = this.type;
    v.weapon = this.weapon;
    v.player = this.player;
    v.health = this.health;
    return v;
  }
}

export class Stomach {
  constructor() {
    this.victims = [];
  }

  static describe(ent) {
    const v = new Victim();
    v.player = isPlayer(ent);
    v.name = nameOf(ent);
    v.type = ent.typeId;
    v.kind = v.player ? "player" : isMob(ent) ? "npc" : "thing";
    v.health = maxHealth(ent);
    const held = isPlayer(ent) ? mainHand(ent) : undefined;
    if (held) v.weapon = held.nameTag || held.typeId.replace(/^minecraft:/, "").replace(/_/g, " ");
    return v;
  }

  add(v, now) {
    v.n = this.victims.length + 1;
    v.at = now;
    this.victims.push(v);
    return v;
  }

  eat(ent, kind, now) {
    const v = Stomach.describe(ent);
    if (kind) v.kind = kind;
    return this.add(v, now);
  }

  settle(v, now) {
    if (v.digested >= 0) return;
    v.digested = now;
  }
}

// ---------------------------------------------------------------- Souls (sv_soul.lua)
/**
 * Watches players pull tricks on it (slip out of a grab, dodge a strike, outrun it) and hands the
 * crawler that eats them what they knew. tricks = { slip = 3, dodge = 5, outrun = 2 }.
 */
export class Souls {
  constructor(tricks) {
    this.tricks = tricks;
    this.profiles = new Map();
  }

  profile(id) {
    let p = this.profiles.get(id);
    if (!p) {
      p = { did: new Map(), at: new Map() };
      this.profiles.set(id, p);
    }
    return p;
  }

  watch(ply, trick, now, amount = 1) {
    if (!(trick in this.tricks) || !ply) return false;
    const p = this.profile(ply.id);
    const last = p.at.get(trick);
    if (last !== undefined && last === now) return false;
    p.at.set(trick, now);
    p.did.set(trick, (p.did.get(trick) || 0) + amount);
    return true;
  }

  did(who, trick) {
    const p = this.profiles.get(who);
    return p ? p.did.get(trick) || 0 : 0;
  }

  skill(who, trick) {
    const full = this.tricks[trick];
    if (full === undefined) return 0;
    return Math.min(1, this.did(who, trick) / full);
  }

  skills(who) {
    let out = null;
    for (const trick of Object.keys(this.tricks)) {
      const k = this.skill(who, trick);
      if (k > 0) {
        if (!out) out = new Map();
        out.set(trick, k);
      }
    }
    return out;
  }

  /** Souls:Digest(who): what they knew, then they forget it. */
  digest(who) {
    if (!who) return null;
    const skills = this.skills(who);
    const p = this.profiles.get(who);
    if (p) {
      p.did.clear();
      p.at.clear();
    }
    return skills;
  }
}

export const SOULS = new Souls({ slip: 3.0, dodge: 5.0, outrun: 2.0 });

// ---------------------------------------------------------------- Hearing (sv_hearing.lua)
/**
 * Loud noises are kept for two seconds for crawlers to hear: a position, a range in Hammer units, a
 * time and a source. Noises right next to a crawler are its own and ignored; noises close together
 * merge. Bedrock has no "a sound played" event, so the hooks in main.js feed it from what scripts can
 * see: explosions, projectiles fired, footsteps, blocks broken and placed, doors, hits, and deaths.
 */
export const Hearing = {
  KEEP: 2,
  LOUDEST: 4000,
  NEAR: 300,
  MERGE: 200,
  GUNFIRE: 3000,
  BLAST: 4000,
  SPRINT: 700,
  STEP: 300,
  SNEAK: 150,
  NOISES: new Map(),

  recent(dimension, now) {
    let noises = this.NOISES.get(dimension.id);
    if (!noises) {
      noises = [];
      this.NOISES.set(dimension.id, noises);
    }
    while (noises.length && now - noises[0].time > this.KEEP) noises.shift();
    return noises;
  },

  /** Hearing.Make(pos, range, source) */
  make(dimension, p, range, source, now) {
    const crawlers = crawlersIn(dimension);
    if (!crawlers.length) return;
    for (const c of crawlers) {
      if (c.bodyPos().distanceTo(p) < this.NEAR * U) return;
    }
    const noises = this.recent(dimension, now);
    for (let i = noises.length - 1; i >= 0; i--) {
      const n = noises[i];
      if (now - n.time > 0.5) break;
      if (n.pos.distanceTo(p) < this.MERGE * U) {
        n.range = Math.max(n.range, range);
        return;
      }
    }
    noises.push({ pos: p, range, time: now, source: source || null });
  },

  clear() {
    this.NOISES.clear();
  },
};

// ---------------------------------------------------------------- Presence (sh_presence.lua)
/**
 * Anything evil scares the mobs around it. Scared ones run from it when it gets close, and a scare
 * can be pushed on a crowd at once (Frighten). The crawler registers a presence of reach 400.
 *
 * Bedrock scripts can't send a vanilla mob somewhere (there is no navigation call), so "runs from it"
 * is a shove away from the threat, repeated while it stays scared and the threat stays near.
 */
export const Presence = {
  UPDATE: 0.5,
  FULL: 90,
  FLEE_DIST: 400,
  FLEE_AGAIN: 1.5,
  SHY: 0.5,
  PRESENCES: new Map(),   // id -> { entity or crawler, reach }
  FEAR_UNTIL: new Map(),  // id -> time
  FLEE_AT: new Map(),
  nextUpdate: 0,

  setting(n) {
    return S.get("presence_" + n);
  },

  /** NPC = a mob that is not itself evil. */
  creature(e) {
    return isMob(e) && alive(e);
  },

  busy(e) {
    const m = Marks.peek(e);
    const held = !!m && ((m.holder && !m.holder.isRemoved()) || (m.body && !m.body.isRemoved()));
    return held || !alive(e);
  },

  presence(c, reach) {
    this.PRESENCES.set(c.id, { who: c, reach });
  },

  absent(c) {
    this.PRESENCES.delete(c.id);
  },

  afraid(ent, now) {
    if (!ent) return false;
    const until = this.FEAR_UNTIL.get(ent.id);
    return until !== undefined && now < until;
  },

  fear(ent, now) {
    const until = this.FEAR_UNTIL.get(ent.id);
    if (until === undefined) return 0;
    return clamp((until - now) / this.FULL, 0, 1);
  },

  /** Evil.Scare(ent, seconds) */
  scare(ent, seconds, now) {
    if (!ent || (!this.creature(ent) && !isPlayer(ent))) return;
    seconds = seconds * this.setting("fear");
    if (seconds <= 0) return;
    const was = this.FEAR_UNTIL.get(ent.id) || 0;
    this.FEAR_UNTIL.set(ent.id, Math.min(Math.max(was, now) + seconds, now + this.FULL * this.setting("fear")));
  },

  run(npc, from, now) {
    this.FLEE_AT.set(npc.id, now + this.FLEE_AGAIN);
    const p = pos(npc);
    let away = new Vec3(p.x - from.x, 0, p.z - from.z);
    if (away.lengthSqr() < U * U) {
      const r = vectorRand();
      away = new Vec3(r.x, 0, r.z);
    }
    away = norm(away);
    // the stand-in for getNavigation().moveTo(p + away * FLEE_DIST, 1.6): a shove that way
    push(npc, new Vec3(away.x * 0.55, 0.18, away.z * 0.55));
  },

  flee(npc, from, now) {
    if (!this.creature(npc) || this.busy(npc)) return;
    this.run(npc, from, now);
  },

  /** Evil.Frighten(pos, radius, seconds, flee) - radius in Hammer units. */
  frighten(dimension, p, radius, seconds, flee, now) {
    const r = radius * U;
    for (const e of near(dimension, p, r, { families: ["mob"] })) {
      if (!this.creature(e) || this.busy(e)) continue;
      this.scare(e, seconds, now);
      if (flee && this.setting("flee") > 0 && this.afraid(e, now)) this.run(e, p, now);
    }
  },

  nearest(npc, fear) {
    const p = pos(npc);
    let best = null, bestDist = 0;
    for (const [id, pr] of this.PRESENCES) {
      const c = pr.who;
      if (!c || c.isRemoved() || c.dimension.id !== npc.dimension.id) {
        if (!c || c.isRemoved()) this.PRESENCES.delete(id);
        continue;
      }
      if (c.awake && !c.awake()) continue;
      const point = c.bodyPos();
      const d = p.distanceTo(point) / U;
      if (d <= pr.reach * lerp(fear, this.SHY, 1) && (best === null || d < bestDist)) {
        best = point;
        bestDist = d;
      }
    }
    return best;
  },

  /** The Think hook: every half second scared mobs run from the nearest presence. */
  tick(now, entityById) {
    if (now < this.nextUpdate) return;
    this.nextUpdate = now + this.UPDATE;
    if (this.setting("fear") <= 0) return;
    const flee = this.setting("flee") > 0;
    for (const [id, until] of this.FEAR_UNTIL) if (now >= until) this.FEAR_UNTIL.delete(id);
    if (!flee) return;
    for (const id of [...this.FEAR_UNTIL.keys()]) {
      const ent = entityById(id);
      if (!ent || !valid(ent)) {
        this.FEAR_UNTIL.delete(id);
        continue;
      }
      if (!this.creature(ent) || this.busy(ent)) continue;
      if (now < (this.FLEE_AT.get(id) || 0)) continue;
      const from = this.nearest(ent, this.fear(ent, now));
      if (from) this.run(ent, from, now);
    }
  },

  forget(ent) {
    this.FEAR_UNTIL.delete(ent.id);
  },

  clear() {
    this.PRESENCES.clear();
    this.FEAR_UNTIL.clear();
    this.FLEE_AT.clear();
    this.nextUpdate = 0;
  },
};

export function isCrawlerEntity(e) {
  return !!crawlerOf(e);
}

export { health };
