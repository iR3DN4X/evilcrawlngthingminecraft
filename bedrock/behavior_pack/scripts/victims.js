// Victims.java (sv_victim.lua): what happens to whoever the crawler gets hold of. A grabbed mob is
// swapped for a body (corpse.js) with the mob kept inside it; it thrashes and cries out while it goes
// under, bleeds when it has been torn, gets up and runs if it is dropped and comes round, and dies when
// it has been hurt enough. Players overpowered by it go into a body the same way.

import { U, clamp, rand, randInt } from "./lib/m.js";
import * as S from "./settings.js";
import * as Marks from "./marks.js";
import * as Effects from "./effects.js";
import { Presence } from "./api.js";
import { Corpse, playVoice } from "./corpse.js";
import { isPlayer, isCreative, alive, health, valid, hurt as hurtEntity } from "./lib/ents.js";

export const WEAR_OFF = 20, GETUP_SEDATION = 0.35, GETUP_TIME = 2, SETTLED = 60, THRASH_FORCE = 450;
export const WOUND_LO = 0.08, WOUND_HI = 0.13, FADING = 0.3;
export const CRY_FEAR_RADIUS = 900, CRY_FEAR_TIME = 30, STRIKE_FEAR_RADIUS = 600, STRIKE_FEAR_TIME = 20;
export const ESCAPE_FEAR = 90, BLEED = 0.02, TAKEN_SEDATION = 0.7, SHRUG_MEMORY = 60, SHRUG_TEST = 5;

function markOf(e) {
  return Marks.peek(e);
}

function gone(o) {
  return !o || (typeof o.isRemoved === "function" && o.isRemoved());
}

export const Victims = {
  /** ent.EvilCrawlerVictim, or inside a body. */
  isVictim(e) {
    const m = markOf(e);
    if (!m) return false;
    if (m.victimOf && !gone(m.victimOf)) return true;
    return !!m.body && !gone(m.body);
  },

  victimOf(e) {
    const m = markOf(e);
    return !m || !m.victimOf || gone(m.victimOf) ? null : m.victimOf;
  },

  setVictimOf(e, c) {
    if (!e) return;
    Marks.of(e).victimOf = c;
  },

  /** EvilCrawler.Held(ent): already in something's grip. */
  held(e) {
    const m = markOf(e);
    if (!m) return false;
    if (m.holder && !gone(m.holder)) return true;
    return !!m.body && !gone(m.body);
  },

  holder(e) {
    const m = markOf(e);
    return !m || !m.holder || gone(m.holder) ? null : m.holder;
  },

  bodyOf(e) {
    const m = markOf(e);
    return !m || !m.body || gone(m.body) ? null : m.body;
  },

  /** Victim.Grab(npc, holder): swaps the mob for a body it is kept inside. */
  grab(npc, holder, now) {
    const rag = Corpse.of(npc, true);
    if (!rag) return null;
    this.setVictimOf(npc, holder);
    this.setVictimOf(rag, holder);
    rag.hold(npc, holder, 0, now);
    rag.storeInside(npc);
    this.say(rag, "wake", 90, now);
    this.thrash(rag, 1.6, 6);
    return rag;
  },

  /** Victim.Take(ply, holder): a player it has overpowered goes into a body. */
  take(ply, holder, now) {
    const rag = Corpse.of(ply, true);
    if (!rag) return null;
    rag.hold(ply, holder, TAKEN_SEDATION, now);
    rag.keepPlayer(ply);
    this.say(rag, "pain", 80, now);
    this.thrash(rag, 0.8, 4);
    return rag;
  },

  /** Victim.Alive(rag): someone is still alive in there. */
  alive(rag) {
    return rag instanceof Corpse && rag.ownerAlive();
  },

  fighting(rag) {
    return this.alive(rag) && rag.sedation < 1;
  },

  lucid(rag) {
    return 1 - rag.sedation;
  },

  /** Say(rag, kind, level): the victim cries out, and it scares everything that hears it. */
  say(rag, kind, level, now) {
    if (S.get("victim_voices") === 0 || !rag.voice) return;
    if (!playVoice(rag, kind, level)) return;
    Presence.frighten(rag.dimension, rag.position(), CRY_FEAR_RADIUS, CRY_FEAR_TIME, false, now);
  },

  thrash(rag, strength, kicks) {
    rag.thrash(strength, kicks);
  },

  /** Victim.Kill(rag, attacker): whoever was inside dies. */
  kill(rag, attacker, now) {
    if (!rag.ownerAlive() || rag.ownerGodly()) return;
    if (this.lucid(rag) > 0.3) this.say(rag, "die", 75, now);
    this.thrash(rag, 1.5, 4);
    rag.killOwner(attacker);
  },

  /** Victim.Hurt(rag, amount, attacker): amount in Minecraft health points. */
  hurt(rag, amount, attacker, now) {
    if (!rag.ownerAlive() || rag.ownerGodly()) return;
    rag.hurtOwner(amount, attacker);
    if (!rag.ownerAlive()) this.kill(rag, attacker, now);
  },

  /**
   * Victim.Wound(rag, attacker, at): one rip. A mob loses 8-13% of its health, as in the original. A
   * player takes the bite: the "damage" setting in hearts, reduced by armour like any mob's attack.
   */
  wound(rag, attacker, at, now) {
    if (!rag.ownerAlive() || rag.ownerGodly()) return;
    if (rag.playerInside()) {
      rag.bitePlayer(attacker, S.get("damage") * 2);
      if (!rag.ownerAlive()) this.kill(rag, attacker, now);
      return;
    }
    this.hurt(rag, Math.max(1, rag.ownerMaxHealth) * rand(WOUND_LO, WOUND_HI), attacker, now);
  },

  opened(rag) {
    rag.opened = true;
  },

  /** Victim.Pierced(rag): a stab goes in. */
  pierced(rag, now) {
    this.opened(rag);
    if (!rag.ownerAlive()) return;
    const l = this.lucid(rag);
    if (l <= 0) {
      this.thrash(rag, 0.4, 1);
      if (Math.random() < 0.15) this.say(rag, "die", 55, now);
      return;
    }
    if (rag.ownerHealth / Math.max(1, rag.ownerMaxHealth) > FADING) this.say(rag, "pain", 95, now);
    else if (Math.random() < 0.5) this.say(rag, "die", 65, now);
    this.thrash(rag, 1.2 * l, 3);
  },

  /** Victim.Maimed(rag, bone, attacker): losing the head is the end; anything else and it bleeds. */
  maimed(rag, bone, attacker, now) {
    if (!this.alive(rag)) return;
    if (bone === "Head1") {
      rag.sedation = 1;
      this.kill(rag, attacker, now);
      return;
    }
    rag.maimed = true;
  },

  /** Victim.Shrug(npc): it took a hit and didn't care - a mob that can't be hurt. */
  shrug(npc, now) {
    Marks.of(npc).shrugAt = now;
  },

  shrugged(npc, now) {
    const m = markOf(npc);
    return !!m && now - m.shrugAt < SHRUG_MEMORY;
  },

  /** Victim.Shrugs(npc, attacker): tests whether it can be hurt at all. */
  shrugs(npc, attacker, now) {
    if (this.shrugged(npc, now)) return true;
    if (isPlayer(npc) || !valid(npc)) return false;
    const before = health(npc);
    if (before <= 0) return false;
    hurtEntity(npc, SHRUG_TEST * 0.2, attacker.entity);
    if (!valid(npc) || !alive(npc) || health(npc) < before) return false;
    this.shrug(npc, now);
    return true;
  },

  /** Victim.Spared(rag): someone in god mode is inside. */
  spared(rag) {
    return rag.ownerAlive() && rag.ownerGodly();
  },

  /** Victim.Spare(rag): lets them go and get up. */
  spare(rag, now) {
    const h = rag.holder;
    if (h && h.getVictim() === rag) h.release();
    if (rag.ownerAlive()) rag.getUp(now);
  },

  /** Victim.Update(rag, now), run from the body's tick. */
  update(rag, now) {
    if (!rag.ownerAlive()) return;
    if (rag.ownerGodly()) {
      this.spare(rag, now);
      return;
    }
    const holder = rag.holder;
    const isHeld = !!holder && !holder.isRemoved() && holder.getVictim() === rag;
    const eaten = isHeld && holder.getAct() === 3; // ACT_FEED
    if (isHeld) rag.letGoAt = NaN;
    else if (Number.isNaN(rag.letGoAt)) rag.letGoAt = now;

    const dt = 1 / 20.0;
    if (isHeld) rag.sedation = Math.min(1, rag.sedation + dt * holder.wits() / Math.max(0.1, S.get("sedate_time")));
    else rag.sedation = Math.max(0, rag.sedation - dt / WEAR_OFF);
    const l = this.lucid(rag);
    const bleeding = rag.maimed;

    if (bleeding) {
      rag.bled += dt;
      if (rag.bled >= 0.5) {
        this.hurt(rag, rag.ownerMaxHealth * BLEED * rag.bled, null, now);
        rag.bled = 0;
        if (!this.alive(rag)) return;
      }
    }

    if (!isHeld) {
      if (bleeding) {
        if (l < 0.15) return;
        if (now >= rag.nextThrash) {
          const life = clamp(rag.ownerHealth / Math.max(1, rag.ownerMaxHealth), 0.1, 1);
          rag.nextThrash = now + rand(0.5, 1.5) / (life * l);
          this.thrash(rag, life * l * 0.6, 1);
        }
        if (now >= rag.nextCry) {
          rag.nextCry = now + rand(2.5, 5);
          this.say(rag, "die", 70, now);
        }
        return;
      }
      const still = rag.v.length() * 20 / U < SETTLED;
      if (still && rag.sedation < GETUP_SEDATION && now - rag.letGoAt > GETUP_TIME) rag.getUp(now);
      return;
    }

    if (l > 0 && now >= rag.nextNip) {
      rag.nextNip = now + rand(0.5, 1.1);
      Effects.nip(rag);
    }
    if (l < 0.15) return;
    const life = clamp(rag.ownerHealth / Math.max(1, rag.ownerMaxHealth), 0.2, 1);
    if (now >= rag.nextThrash) {
      rag.nextThrash = now + rand(0.12, 0.4) / (life * l);
      this.thrash(rag, life * l, randInt(1, 2));
    }
    if (!eaten && now >= rag.nextCry) {
      rag.nextCry = now + rand(1.8, 3.4) * (1 + 1.5 * rag.sedation);
      if (l > 0.6) this.say(rag, "help", 90, now);
      else if (l > 0.3) this.say(rag, "pain", 78, now);
      else this.say(rag, "die", 62, now);
    }
  },
};

Corpse.prototype.victims = Victims;

export { isCreative };
