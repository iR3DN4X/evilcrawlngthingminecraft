// Corpse.java: the ragdoll. Garry's Mod swaps a grabbed NPC (or an overpowered player) for a physics
// ragdoll and hides the real one; this is that ragdoll: a body that wears the victim's look, is held
// and dragged by the crawler, thrashes while whoever is inside comes round or goes under, and is eaten
// a part at a time (head, chest, belly, pelvis, thighs, calves). A living mob is kept inside it until it
// dies or gets up and runs; a player inside is hidden and carried along with it.
//
// On Bedrock the body is an `evilcrawler:body` entity moved by this script (its own point physics,
// as the Java entity's move() does), drawn by the resource pack in the victim's own texture (data/
// kinds.js). A Bedrock script can't save a mob into a body the way Java stores its NBT, so a mob "kept
// inside" is removed from the world with a record of what it was (kind, name, health), and getting up
// summons that kind again with that name and health. A player inside rides an invisible seat that
// follows the body (grip.js), invisible, while the camera watches from outside (hud.js).

import { system, EntityDamageCause } from "@minecraft/server";
import { Vec3 } from "./lib/vec.js";
import { U, UP, clamp, lerpV, norm, rand, randInt, vectorRand } from "./lib/m.js";
import * as Trace from "./lib/trace.js";
import * as Clock from "./lib/clock.js";
import * as S from "./settings.js";
import * as Marks from "./marks.js";
import * as Grip from "./grip.js";
import { Stomach, Presence } from "./api.js";
import { Scent } from "./scent.js";
import { CORPSES, crawlersIn } from "./registry.js";
import {
  BODY_TYPE, valid, pos, isPlayer, isCreative, alive, health, maxHealth, setHealth, remove, teleport, dims, voiceOf,
  onFire, nameOf, yaw as yawOf, hurt as hurtEntity, playersIn,
} from "./lib/ents.js";
import { kindIndex, modelHeight } from "./data/kinds.js";
import { PARTS } from "./crawler/consts.js";

/** How long a body nobody is inside lies about before it is cleaned up. */
export const LINGER = 600;
const REEK_REFRESH = 40, REEK_MOVED = 150, FRESH_TIME = 60, REEK_FRESH = 3, REEK_STALE = 1.5;

const HUMANOID = /^minecraft:(player|villager|villager_v2|zombie_villager|zombie_villager_v2|wandering_trader|zombie|husk|drowned|skeleton|stray|wither_skeleton|bogged|parched|pillager|vindicator|evoker|illusioner|witch|piglin|piglin_brute|zombie_pigman|zombified_piglin|enderman)$/;

export function humanoid(e) {
  return HUMANOID.test(e.typeId || e);
}

/** Victim fields of Victims.java live here too (sedation, letGoAt...). */
export class Corpse {
  constructor(entity) {
    this.entity = entity;
    this.id = entity.id;
    this.dimension = entity.dimension;
    // synced (entity properties) - the client draws these
    this.kind = "minecraft:zombie";
    this.eaten = 0;
    this.kept = 0;
    this.whole_ = false;
    this.tint = 0xffffff;
    this.axis_ = new Vec3(1, 0, 0);
    this.thrashLevel_ = 0;
    this.isHumanoid_ = true;
    this.vdim = new Vec3(0.6, 1.8, 0);
    this.insideId_ = null;
    this.eaterId_ = null;
    // server state
    this.holder = null;
    this.sedation = 0;
    this.nextCry = 0;
    this.nextNip = 0;
    this.nextThrash = 0;
    this.letGoAt = NaN;
    this.bled = 0;
    this.maimed = false;
    this.opened = false;
    this.charred = false;
    this.voice = null;
    this.pitch = 1;
    this.ownerHealth = 0;
    this.ownerMaxHealth = 0;
    this.storedMob = null;     // { typeId, name, health, max } of a mob kept inside
    this.ownerPlayer = null;
    this.playerId = null;
    this.who = null;
    this.meals = new Map();    // crawler id -> Stomach Victim
    this.rips = 0;
    this.diedAt = NaN;
    this.reekAt = 0;
    this.reekPos = null;
    this.insideVoiced = false;
    this.bornAt = NaN;
    this.hangFrac = 0.7;
    this.p = Vec3.of(entity.location);
    this.v = Vec3.ZERO;      // blocks per tick
    this.grounded = false;
    this.ticks = 0;
    this.sent = {};
    this.dirty = true;
  }

  isRemoved() {
    return !valid(this.entity);
  }

  position() {
    return this.p;
  }

  // ---- what's inside ----

  /** Victim.Body(ent): a body that looks like ent, where ent is. */
  static of(ent, living) {
    let e;
    const at = pos(ent);
    const [w, h] = dims(ent);
    try {
      e = ent.dimension.spawnEntity(BODY_TYPE, { x: at.x, y: at.y + Math.min(0.3, h * 0.3), z: at.z });
    } catch (err) { return null; }
    const rag = new Corpse(e);
    rag.kind = ent.typeId;
    if (isPlayer(ent)) rag.playerId = ent.id;
    rag.isHumanoid_ = humanoid(ent);
    rag.vdim = new Vec3(w, h, 0);
    const yaw = yawOf(ent) * Math.PI / 180;
    rag.setAxis(living ? UP : new Vec3(-Math.sin(yaw), 0, Math.cos(yaw)));
    rag.who = Stomach.describe(ent);
    rag.voice = voiceOf(ent.typeId);
    rag.bornAt = Clock.now();
    rag.diedAt = living ? NaN : Clock.now();
    if (onFire(ent)) try { e.setOnFire(4, true); } catch (err) {}
    try { e.setRotation({ x: 0, y: 0 }); } catch (err) {}
    CORPSES.set(rag.id, rag);
    rag.save();
    rag.sync(true);
    return rag;
  }

  /** Hold(rag, ent, holder, sedation) */
  hold(owner, by, sed, now) {
    this.holder = by;
    if (isPlayer(owner)) this.playerId = owner.id;
    this.sedation = sed;
    this.pitch = randInt(94, 106) / 100;
    this.nextCry = now + rand(0.8, 1.4);
    this.ownerHealth = health(owner);
    this.ownerMaxHealth = maxHealth(owner);
    Presence.frighten(this.dimension, this.p, 600, 20, false, now);
  }

  /** Hide(npc): the mob goes into the body, out of the world, until it dies or gets up. */
  storeInside(npc) {
    this.storedMob = { typeId: npc.typeId, name: (() => { try { return npc.nameTag || ""; } catch (e) { return ""; } })(), health: health(npc), max: maxHealth(npc) };
    this.ownerHealth = health(npc);
    this.ownerMaxHealth = maxHealth(npc);
    const m = Marks.of(npc);
    m.victimOf = null;
    m.body = this;
    remove(npc);
    this.save();
  }

  /** A player overpowered by it: hidden, carried along inside the body. */
  keepPlayer(ply) {
    this.ownerPlayer = ply;
    this.playerId = ply.id;
    this.ownerHealth = health(ply);
    this.ownerMaxHealth = maxHealth(ply);
    Marks.of(ply).body = this;
    try { ply.addEffect("invisibility", 40, { showParticles: false }); } catch (e) {}
    Grip.hold(ply, this.middle().subtract(0, 0.6, 0));
    this.insideId_ = ply.id;
    this.dirty = true;
  }

  playerInside() {
    const p = this.ownerPlayer;
    if (!p) return null;
    const m = Marks.peek(p);
    if (!valid(p) || !alive(p) || !m || m.body !== this) {
      this.ownerPlayer = null;
      this.insideId_ = null;
      if (valid(p)) this.released(p);
      return null;
    }
    return p;
  }

  insideId() {
    return this.insideId_;
  }

  ownerAlive() {
    if (this.storedMob) return this.ownerHealth > 0;
    return this.playerInside() !== null;
  }

  ownerGodly() {
    const p = this.playerInside();
    return !!p && isCreative(p);
  }

  /** Our own damage to a player kept inside (everything else is stopped: main.js entityHurt). */
  hurtOwner(amount, attacker) {
    if (this.storedMob) {
      this.ownerHealth -= amount;
      return;
    }
    const p = this.playerInside();
    if (!p) return;
    Corpse.letThrough = true;
    try {
      hurtEntity(p, amount, attacker && valid(attacker) ? attacker : undefined);
    } finally {
      Corpse.letThrough = false;
    }
    this.ownerHealth = alive(p) ? health(p) : 0;
  }

  /** A rip on a player inside: an ordinary mob bite, armour and all. */
  bitePlayer(crawler, amount) {
    const p = this.playerInside();
    if (!p) return;
    Corpse.letThrough = true;
    try {
      hurtEntity(p, amount, crawler.entity);
    } finally {
      Corpse.letThrough = false;
    }
    this.ownerHealth = alive(p) ? health(p) : 0;
  }

  /** Victim.Kill's ending: whoever was inside is dead; the body stays to be eaten. */
  killOwner(attacker) {
    if (this.storedMob) {
      this.storedMob = null;
      this.ownerHealth = 0;
      this.diedAt = Clock.now();
      this.save();
      return;
    }
    const p = this.playerInside();
    if (p) {
      Corpse.letThrough = true;
      try {
        hurtEntity(p, 100000, attacker && attacker.entity ? attacker.entity : undefined);
        if (alive(p)) {
          try { p.kill(); } catch (e) {}
        }
      } finally {
        Corpse.letThrough = false;
      }
      if (alive(p)) return; // a totem saved them
      this.released(p);
    }
    this.ownerHealth = 0;
    this.diedAt = Clock.now();
    this.save();
  }

  /** Called when a player inside dies or gets out. */
  released(p) {
    const m = Marks.peek(p);
    if (m && m.body === this) m.body = null;
    Grip.free(p);
    try { p.removeEffect("invisibility"); } catch (e) {}
    try { p.camera.clear(); } catch (e) {}
    if (this.ownerPlayer === p || (this.ownerPlayer && this.ownerPlayer.id === p.id)) this.ownerPlayer = null;
    this.insideId_ = null;
    this.dirty = true;
  }

  /** GetUp(rag, npc): it comes round and runs for it. */
  getUp(now) {
    if (this.storedMob) {
      const sm = this.storedMob;
      this.storedMob = null;
      const spot = this.standingSpot(this.vdim);
      let le;
      try { le = this.dimension.spawnEntity(sm.typeId, spot.plain()); } catch (e) {}
      if (le) {
        try { if (sm.name) le.nameTag = sm.name; } catch (e) {}
        try { le.setRotation({ x: 0, y: Math.random() * 360 }); } catch (e) {}
        setHealth(le, Math.max(1, this.ownerHealth));
        const m = Marks.of(le);
        m.body = null;
        m.victimOf = null;
        Presence.scare(le, 90, now);
        Presence.run(le, spot.add(vectorRand().x, 0, vectorRand().z), now);
      }
    } else {
      const p = this.playerInside();
      if (p) {
        this.released(p);
        const spot = this.standingSpot(new Vec3(0.6, 1.8, 0));
        teleport(p, spot);
        Presence.scare(p, 90, now);
      }
    }
    this.discard();
  }

  /** StandingSpot(npc, rag) */
  standingSpot(d) {
    const w = Math.max(0.2, d.x) / 2, h = Math.max(0.2, d.y);
    for (const off of [[0, 0], [24, 0], [-24, 0], [0, 24], [0, -24]]) {
      const from = this.p.add(off[0] * U, 8 * U, off[1] * U);
      for (let i = 0; i <= 24; i++) {
        const at = from.subtract(0, i * 4 * U, 0);
        if (!Trace.noCollision(this.dimension, at.x - w, at.y, at.z - w, at.x + w, at.y + h, at.z + w)) {
          if (i === 0) break;
          return at.add(0, 4 * U, 0);
        }
        if (i === 24) return at;
      }
    }
    return this.p;
  }

  // ---- the body's parts ----
  eatenMask() { return this.eaten; }
  setEatenMask(v) { this.eaten = v; this.dirty = true; this.save(); }
  keptMask() { return this.kept; }
  setKeptMask(v) { this.kept = v; this.dirty = true; }
  whole() { return this.whole_; }
  setWhole(v) { this.whole_ = v; this.dirty = true; }
  isHumanoid() { return this.isHumanoid_; }
  victimDims() { return this.vdim; }
  setTint(rgb) { this.tint = rgb; this.dirty = true; }
  thrashLevel() { return this.thrashLevel_; }
  setEater(c) { this.eaterId_ = c ? c.id : null; }
  eaterId() { return this.eaterId_; }

  axis() {
    return this.axis_;
  }

  setAxis(a) {
    let n = norm(a);
    if (n.lengthSqr() < 0.5) n = new Vec3(1, 0, 0);
    this.axis_ = n;
    this.dirty = true;
  }

  /** EvilCrawler.Eaten(corpse, part), part 1..6 */
  isEaten(part) {
    return (this.eaten & (1 << (part - 1))) !== 0;
  }

  isKept(part) {
    return (this.kept & (1 << (part - 1))) !== 0;
  }

  shared() {
    return this.kept !== 0;
  }

  /** EvilCrawler.CurrentPart(corpse): the next part to eat, 0 when there's none. */
  currentPart() {
    if (!this.isHumanoid()) return 0;
    for (let part = 1; part <= PARTS.length; part++) {
      if (!this.isEaten(part) && !this.isKept(part)) return part;
    }
    return 0;
  }

  partless() {
    return this.currentPart() === 0 && this.eaten === 0 && !this.shared();
  }

  static boneFrac(bone) {
    switch (bone) {
      case "Head1": return 0.93;
      case "Neck1": return 0.85;
      case "L_Clavicle": case "R_Clavicle": return 0.8;
      case "Spine4": return 0.78;
      case "Spine2": return 0.7;
      case "Spine1": return 0.62;
      case "Spine": return 0.56;
      case "Pelvis": return 0.5;
      case "L_Thigh": case "R_Thigh": return 0.42;
      case "L_Hand": case "R_Hand": return 0.48;
      case "L_Forearm": case "R_Forearm": return 0.6;
      case "L_Calf": case "R_Calf": return 0.22;
      case "L_Foot": case "R_Foot": return 0.04;
      default: return 0.6;
    }
  }

  static boneSide(bone) {
    if (bone.startsWith("L_")) return bone.includes("Hand") || bone.includes("Forearm") ? 0.55 : 0.25;
    if (bone.startsWith("R_")) return bone.includes("Hand") || bone.includes("Forearm") ? -0.55 : -0.25;
    return 0;
  }

  /** The middle of the body in the world. */
  middle() {
    return this.p.add(0, 0.15, 0);
  }

  /** Where a bone is (GetBonePosition): along the body's axis from the feet to the head. */
  bone(name, middle, axis) {
    middle = middle || this.middle();
    axis = axis || this.axis();
    const d = this.vdim;
    const h = Math.max(0.3, d.y), w = Math.max(0.2, d.x);
    let side = axis.cross(UP);
    if (side.lengthSqr() < 1e-4) side = new Vec3(1, 0, 0);
    side = norm(side);
    const f = Corpse.boneFrac(name);
    return middle.add(axis.scale((f - 0.5) * h)).add(side.scale(Corpse.boneSide(name) * w));
  }

  /** Chest(corpse) */
  chest() {
    return this.isHumanoid() ? this.bone("Spine2") : this.middle();
  }

  // ---- moving about (the entity's move(MoverType.SELF, v) with collision, as point physics) ----
  move(v) {
    const from = this.p;
    const to = from.add(v);
    const tr = Trace.line(this.dimension, from.add(0, 0.05, 0), to.add(0, 0.05, 0));
    this.grounded = false;
    if (!tr.hit) {
      this.p = to;
      // standing on something?
      const down = Trace.line(this.dimension, this.p.add(0, 0.06, 0), this.p.subtract(0, 0.02, 0));
      this.grounded = down.hit && !down.startSolid;
      return { vertical: false, horizontal: false };
    }
    if (tr.startSolid) {
      // inside something: pop up out of it
      this.p = from.add(0, 0.2, 0);
      this.v = new Vec3(this.v.x * 0.5, Math.max(0, this.v.y), this.v.z * 0.5);
      return { vertical: true, horizontal: false };
    }
    const n = tr.normal;
    this.p = tr.pos.subtract(0, 0.05, 0).add(n.scale(0.01));
    const vertical = Math.abs(n.y) > 0.5;
    if (vertical && n.y > 0) this.grounded = true;
    // slide along the face for the rest of the step
    const left = v.scale(1 - tr.fraction);
    const along = left.subtract(n.scale(left.dot(n)));
    const tr2 = Trace.line(this.dimension, this.p.add(0, 0.05, 0), this.p.add(along).add(0, 0.05, 0));
    if (!tr2.hit) this.p = this.p.add(along);
    this.v = this.v.subtract(n.scale(this.v.dot(n)));
    return { vertical, horizontal: !vertical };
  }

  tick() {
    if (this.isRemoved()) return;
    this.ticks++;
    const now = Clock.now();
    if (this.holder && this.holder.isRemoved()) this.holder = null;
    const isHeld = !!this.holder && this.holder.getVictim() === this;
    this.setEater(isHeld ? this.holder : null);

    let v = this.v;
    if (!isHeld) v = v.add(0, -0.04, 0);
    this.v = v;
    this.move(v);
    v = this.v;
    if (this.grounded) v = v.multiply(0.6, 1, 0.6);
    this.v = v.scale(isHeld ? 1 : 0.98);

    // the body's attitude: hanging from what it's held by, or lying flat
    const axis = this.axis();
    let want;
    if (isHeld) {
      const motion = this.v.scale(20 * 0.15);
      const sign = this.hangFrac >= 0.45 ? 1 : -1;
      want = norm(new Vec3(motion.x, 1, motion.z).scale(sign));
    } else {
      const flat = new Vec3(axis.x, 0, axis.z);
      want = flat.lengthSqr() < 1e-3 ? new Vec3(1, 0, 0) : norm(flat);
    }
    this.setAxis(lerpV(isHeld ? 0.25 : 0.12, axis, want));

    if (this.thrashLevel_ > 0) {
      this.thrashLevel_ = Math.max(0, this.thrashLevel_ - 0.08);
      this.dirty = true;
    }

    const p = this.playerInside();
    if (p) {
      Grip.hold(p, this.middle().subtract(0, 0.6, 0));
      if (this.ticks % 20 === 0) try { p.addEffect("invisibility", 40, { showParticles: false }); } catch (e) {}
    }

    this.victims.update(this, now);
    if (this.isRemoved()) return;
    this.reek(now);

    const someone = this.ownerAlive() || isHeld;
    if (!someone && !Number.isNaN(this.bornAt) && now - Math.max(this.bornAt, Number.isNaN(this.diedAt) ? this.bornAt : this.diedAt) > LINGER) {
      this.discard();
      return;
    }
    teleport(this.entity, this.p);
    this.sync(false);
    if (this.ticks % 40 === 0) this.save();
  }

  /** The EvilCrawlerReek timer: a rotting body gives off scent while crawlers are about. */
  reek(now) {
    if (this.ticks % 20 !== 0 || S.get("eat_corpses") === 0) return;
    if (!crawlersIn(this.dimension).length || !this.rotting()) return;
    const p = this.p;
    if (now >= this.reekAt || !this.reekPos || p.distanceTo(this.reekPos) / U > REEK_MOVED) {
      this.reekAt = now + REEK_REFRESH;
      this.reekPos = p;
      const since = Number.isNaN(this.diedAt) ? 0 : now - this.diedAt;
      Scent.of(this.dimension).reek(p, this, since < FRESH_TIME ? REEK_FRESH : REEK_STALE, now);
    }
  }

  /** Rotting(rag): a body nobody's alive in or holding, with something left to eat. */
  rotting() {
    if (this.isRemoved() || this.ownerAlive()) return false;
    if (this.victims.victimOf(this)) return false;
    if (this.holder && !this.holder.isRemoved() && this.holder.getVictim() === this) return false;
    if (this.currentPart() === 0 && !this.partless()) return false;
    return true;
  }

  /** Thrash(rag, strength, kicks): random kicks of its limbs. */
  thrash(strength, kicks) {
    let v = this.v;
    for (let i = 0; i < kicks; i++) {
      v = v.add(vectorRand().scale(450 * U * strength / 20 * 0.05));
    }
    this.v = v;
    this.thrashLevel_ = Math.min(1, this.thrashLevel_ + strength * 0.5);
    this.dirty = true;
  }

  /** Pushes the held bone toward a point: HoldCorpse's phys:SetVelocity. vel in blocks/s. */
  pullTo(gripAt, at, stiffness, grip, crawlerVel, frac) {
    this.hangFrac = frac;
    const cur = this.v.scale(20);
    const want = at.subtract(gripAt).scale(stiffness).add(crawlerVel);
    let v = lerpV(0.5 * grip, cur, want);
    if (v.lengthSqr() > 60 * 60) v = norm(v).scale(60);
    this.v = v.scale(1 / 20.0);
  }

  /** An impulse on the body, blocks/s. */
  push(dv) {
    this.v = this.v.add(dv.scale(1 / 20.0));
  }

  // ---- damage: blows to the body hurt whoever is inside (main.js routes entityHurt here) ----
  hurt(amount, attacker) {
    if (this.isRemoved()) return;
    const by = attacker;
    if (this.ownerAlive() && by && (isPlayer(by) || Presence.creature(by) || by.typeId === "evilcrawler:evil_crawler")) {
      const now = Clock.now();
      Clock.later(() => {
        if (!this.isRemoved()) this.victims.hurt(this, amount, by, now);
      });
    }
    if (by && valid(by)) {
      const d = this.p.subtract(pos(by));
      this.push(norm(new Vec3(d.x, 0.3, d.z)).scale(3));
    }
  }

  discard() {
    const p = this.playerInside();
    if (p) {
      // EntityRemoved: a player still inside a body that's gone is dead.
      this.released(p);
      if (!isCreative(p)) {
        Corpse.letThrough = true;
        try {
          hurtEntity(p, 100000, this.holder && this.holder.entity, EntityDamageCause.entityAttack);
          if (alive(p)) try { p.kill(); } catch (e) {}
        } finally {
          Corpse.letThrough = false;
        }
      }
    }
    Scent.of(this.dimension).removed(this.id);
    CORPSES.delete(this.id);
    remove(this.entity);
  }

  // ---- what the client draws: entity properties ----
  sync(force) {
    if (!force && !this.dirty) return;
    this.dirty = false;
    const eatenCount = popcount(this.eaten & 63);
    let scale = this.isHumanoid() ? 1 - 0.75 * eatenCount / 6.0 : 1 - 0.75 * (eatenCount > 0 ? 1 : 0);
    if (this.whole()) scale = Math.max(0.05, scale);
    const a = this.axis_;
    // the victim's own vanilla model (resource pack corpse.geo.json), scaled to the victim's height
    this.prop("evilcrawler:kind", kindIndex(this.kind));
    this.prop("evilcrawler:ax", a.x);
    this.prop("evilcrawler:ay", a.y);
    this.prop("evilcrawler:az", a.z);
    this.prop("evilcrawler:th", clamp(this.thrashLevel_, 0, 1));
    this.prop("evilcrawler:sc", clamp(scale, 0, 1));
    this.prop("evilcrawler:tint", this.tint & 0xffffff);
    this.prop("evilcrawler:h", clamp(this.vdim.y / modelHeight(this.kind), 0.05, 4));
  }

  prop(k, v) {
    const last = this.sent[k];
    if (last !== undefined && Math.abs(last - v) < 1e-3) return;
    try {
      this.entity.setProperty(k, v);
      this.sent[k] = v;
    } catch (e) {}
  }

  // ---- saving: dynamic properties on the body entity ----
  save() {
    if (this.isRemoved()) return;
    const now = Clock.now();
    const o = {
      kind: this.kind, eaten: this.eaten, kept: this.kept, whole: this.whole_, tint: this.tint, humanoid: this.isHumanoid_,
      vw: this.vdim.x, vh: this.vdim.y, stored: this.storedMob, oh: this.ownerHealth, om: this.ownerMaxHealth, rips: this.rips,
      pid: this.playerId, age: Number.isNaN(this.bornAt) ? 0 : now - this.bornAt,
      died: Number.isNaN(this.diedAt) ? null : now - this.diedAt, sed: this.sedation, maimed: this.maimed,
      ax: this.axis_.x, ay: this.axis_.y, az: this.axis_.z, charred: this.charred,
      who: this.who ? { name: this.who.name, kind: this.who.kind, type: this.who.type, player: this.who.player, health: this.who.health, weapon: this.who.weapon } : null,
    };
    try { this.entity.setDynamicProperty("evilcrawler:body", JSON.stringify(o)); } catch (e) {}
  }

  /** A body loaded with the world (Corpse.readAdditionalSaveData). A player is never saved inside one. */
  static load(entity) {
    const rag = new Corpse(entity);
    let o = null;
    try {
      const raw = entity.getDynamicProperty("evilcrawler:body");
      if (typeof raw === "string") o = JSON.parse(raw);
    } catch (e) {}
    if (!o) return null;
    const now = Clock.now();
    rag.kind = o.kind || "minecraft:zombie";
    rag.eaten = o.eaten | 0;
    rag.kept = o.kept | 0;
    rag.whole_ = !!o.whole;
    rag.tint = typeof o.tint === "number" ? o.tint : 0xffffff;
    rag.isHumanoid_ = !!o.humanoid;
    rag.vdim = new Vec3(o.vw || 0.6, o.vh || 1.8, 0);
    rag.storedMob = o.stored || null;
    rag.ownerHealth = o.oh || 0;
    rag.ownerMaxHealth = o.om || 0;
    rag.rips = o.rips | 0;
    rag.playerId = o.pid || null;
    rag.bornAt = now - (o.age || 0);
    rag.diedAt = typeof o.died === "number" ? now - o.died : NaN;
    rag.sedation = o.sed || 0;
    rag.maimed = !!o.maimed;
    rag.charred = !!o.charred;
    rag.setAxis(new Vec3(o.ax || 1, o.ay || 0, o.az || 0));
    rag.voice = voiceOf(rag.kind);
    if (o.who) {
      const v = Stomach.describe({ typeId: rag.kind, id: "", dimension: entity.dimension });
      Object.assign(v, o.who);
      rag.who = v;
    }
    CORPSES.set(rag.id, rag);
    rag.sync(true);
    return rag;
  }
}

Corpse.letThrough = false;

function popcount(x) {
  let n = 0;
  while (x) {
    n += x & 1;
    x >>>= 1;
  }
  return n;
}

/** The victim's voice (VoiceOf): its own wake, help, pain and dying sounds. */
export function playVoice(rag, kind, level) {
  const v = rag.voice;
  if (!v) return false;
  let s;
  if (rag.kind === "minecraft:player") s = "game.player.hurt";
  else if (kind === "wake") s = v.hurt || v.death;
  else if (kind === "help") s = /villager|wandering_trader/.test(rag.kind) ? "mob.villager.no" : v.ambient || v.hurt;
  else if (kind === "pain") s = v.hurt || v.death;
  else s = v.death || v.hurt;
  if (!s) return false;
  const vol = Math.pow(2, (level - 75) / 10.0);
  try { rag.dimension.playSound(s, rag.p.plain(), { volume: vol, pitch: clamp(rag.pitch * v.pitch, 0.5, 2) }); } catch (e) { return false; }
  return true;
}
