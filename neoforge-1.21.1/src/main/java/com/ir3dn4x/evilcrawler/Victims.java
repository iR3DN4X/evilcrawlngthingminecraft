package com.ir3dn4x.evilcrawler;

import com.ir3dn4x.evilcrawler.entity.Corpse;
import com.ir3dn4x.evilcrawler.entity.EvilCrawler;
import com.ir3dn4x.evilcrawler.entity.Effects;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/**
 * sv_victim.lua: what happens to whoever the crawler gets hold of. A grabbed NPC is swapped for a body
 * (a {@link Corpse}, the ragdoll) with the NPC kept inside it; it thrashes and cries out while it goes
 * under, bleeds when it has been torn, gets up and runs if it is dropped and comes round, and dies when
 * it has been hurt enough. Players overpowered by it go into a body the same way.
 */
public final class Victims {
    private Victims() {}

    public static final double WEAR_OFF = 20, GETUP_SEDATION = 0.35, GETUP_TIME = 2, SETTLED = 60, THRASH_FORCE = 450;
    public static final double WOUND_LO = 0.08, WOUND_HI = 0.13, FADING = 0.3;
    public static final double CRY_FEAR_RADIUS = 900, CRY_FEAR_TIME = 30, STRIKE_FEAR_RADIUS = 600, STRIKE_FEAR_TIME = 20;
    public static final double ESCAPE_FEAR = 90, BLEED = 0.02, TAKEN_SEDATION = 0.7, SHRUG_MEMORY = 60, SHRUG_TEST = 5;

    /** ent.EvilCrawlerVictim, or inside a body. */
    public static boolean isVictim(Entity e) {
        Marks.Mark m = Marks.peek(e);
        if (m == null) return false;
        if (m.victimOf != null && !m.victimOf.isRemoved()) return true;
        return m.body != null && !m.body.isRemoved();
    }

    public static EvilCrawler victimOf(Entity e) {
        Marks.Mark m = Marks.peek(e);
        return m == null || m.victimOf == null || m.victimOf.isRemoved() ? null : m.victimOf;
    }

    public static void setVictimOf(Entity e, EvilCrawler c) {
        if (e == null) return;
        Marks.of(e).victimOf = c;
    }

    /** EvilCrawler.Held(ent): already in something's grip. */
    public static boolean held(Entity e) {
        Marks.Mark m = Marks.peek(e);
        if (m == null) return false;
        if (m.holder != null && !m.holder.isRemoved()) return true;
        return m.body != null && !m.body.isRemoved();
    }

    /** EvilCrawler.Holder(ply) */
    public static EvilCrawler holder(Entity e) {
        Marks.Mark m = Marks.peek(e);
        return m == null || m.holder == null || m.holder.isRemoved() ? null : m.holder;
    }

    /** The body a player or NPC is inside. */
    public static Corpse bodyOf(Entity e) {
        Marks.Mark m = Marks.peek(e);
        return m == null || m.body == null || m.body.isRemoved() ? null : m.body;
    }

    static boolean godly(Entity e) {
        return e instanceof Player p && (p.isCreative() || p.getAbilities().invulnerable);
    }

    /** Victim.Grab(npc, holder): swaps the NPC for a body it is kept inside. */
    public static Corpse grab(Mob npc, EvilCrawler holder, double now) {
        Corpse rag = Corpse.of(npc, true);
        if (rag == null) return null;
        setVictimOf(npc, holder);
        rag.hold(npc, holder, 0, now);
        rag.storeInside(npc);
        say(rag, "wake", 90, now);
        thrash(rag, 1.6, 6);
        return rag;
    }

    /** Victim.Take(ply, holder): a player it has overpowered goes into a body. */
    public static Corpse take(ServerPlayer ply, EvilCrawler holder, double now) {
        Corpse rag = Corpse.of(ply, true);
        if (rag == null) return null;
        rag.hold(ply, holder, TAKEN_SEDATION, now);
        rag.keepPlayer(ply);
        say(rag, "pain", 80, now);
        thrash(rag, 0.8, 4);
        return rag;
    }

    /** Victim.Alive(rag): someone is still alive in there. */
    public static boolean alive(Entity rag) {
        return rag instanceof Corpse c && c.ownerAlive();
    }

    public static boolean fighting(Entity rag) {
        return alive(rag) && ((Corpse) rag).sedation < 1;
    }

    static double lucid(Corpse rag) {
        return 1 - rag.sedation;
    }

    /** Say(rag, kind, level): the victim cries out, and it scares everything that hears it. */
    public static void say(Corpse rag, String kind, double level, double now) {
        if (Settings.get("victim_voices") == 0 || rag.voice == null) return;
        if (!rag.voice.play(rag, kind, level)) return;
        Presence.frighten((ServerLevel) rag.level(), rag.position(), CRY_FEAR_RADIUS, CRY_FEAR_TIME, false, now);
    }

    /** Thrash(rag, strength, kicks) */
    public static void thrash(Corpse rag, double strength, int kicks) {
        rag.thrash(strength, kicks);
    }

    /** Victim.Kill(rag, attacker): whoever was inside dies. */
    public static void kill(Corpse rag, Entity attacker, double now) {
        if (!rag.ownerAlive() || rag.ownerGodly()) return;
        if (lucid(rag) > 0.3) say(rag, "die", 75, now);
        thrash(rag, 1.5, 4);
        rag.killOwner(attacker);
    }

    /** Victim.Hurt(rag, amount, attacker): amount in Minecraft health points. */
    public static void hurt(Corpse rag, double amount, Entity attacker, double now) {
        if (!rag.ownerAlive() || rag.ownerGodly()) return;
        rag.hurtOwner(amount, attacker);
        if (!rag.ownerAlive()) kill(rag, attacker, now);
    }

    /**
     * Victim.Wound(rag, attacker, at): one rip. An NPC loses 8-13% of its health, as in the original. A
     * player takes the bite: the "damage" setting in hearts, reduced by armour like any mob's attack.
     */
    public static void wound(Corpse rag, EvilCrawler attacker, Vec3 at, double now) {
        if (!rag.ownerAlive() || rag.ownerGodly()) return;
        if (rag.playerInside() != null) {
            rag.bitePlayer(attacker, Settings.get("damage") * 2);
            if (!rag.ownerAlive()) kill(rag, attacker, now);
            return;
        }
        hurt(rag, Math.max(1, rag.ownerMaxHealth) * M.rand(rag.level().getRandom(), WOUND_LO, WOUND_HI), attacker, now);
    }

    /** Victim.Opened(rag) */
    public static void opened(Corpse rag) {
        rag.opened = true;
    }

    /** Victim.Pierced(rag): a stab goes in. */
    public static void pierced(Corpse rag, double now) {
        opened(rag);
        if (!rag.ownerAlive()) return;
        double l = lucid(rag);
        if (l <= 0) {
            thrash(rag, 0.4, 1);
            if (rag.level().getRandom().nextDouble() < 0.15) say(rag, "die", 55, now);
            return;
        }
        if (rag.ownerHealth / Math.max(1, rag.ownerMaxHealth) > FADING) say(rag, "pain", 95, now);
        else if (rag.level().getRandom().nextDouble() < 0.5) say(rag, "die", 65, now);
        thrash(rag, 1.2 * l, 3);
    }

    /** Victim.Maimed(rag, bone, attacker): losing the head is the end; anything else and it bleeds. */
    public static void maimed(Corpse rag, String bone, Entity attacker, double now) {
        if (!alive(rag)) return;
        if ("Head1".equals(bone)) {
            rag.sedation = 1;
            kill(rag, attacker, now);
            return;
        }
        rag.maimed = true;
    }

    /** Victim.Shrug(npc): it took a hit and didn't care - an NPC that can't be hurt. */
    public static void shrug(Entity npc, double now) {
        Marks.of(npc).shrugAt = now;
    }

    public static boolean shrugged(Entity npc, double now) {
        Marks.Mark m = Marks.peek(npc);
        return m != null && now - m.shrugAt < SHRUG_MEMORY;
    }

    /** Victim.Shrugs(npc, attacker): tests whether it can be hurt at all. */
    public static boolean shrugs(Entity npc, EvilCrawler attacker, double now) {
        if (shrugged(npc, now)) return true;
        if (!(npc instanceof LivingEntity le) || npc instanceof Player) return false;
        float before = le.getHealth();
        if (before <= 0) return false;
        int iframes = le.invulnerableTime;
        le.invulnerableTime = 0;
        le.hurt(attacker.damageSources().mobAttack(attacker), (float) (SHRUG_TEST * 0.2));
        if (npc.isRemoved() || !le.isAlive() || le.getHealth() < before) {
            le.invulnerableTime = iframes;
            return false;
        }
        shrug(npc, now);
        return true;
    }

    /** Victim.Spared(rag): someone in god mode is inside. */
    public static boolean spared(Corpse rag) {
        return rag.ownerAlive() && rag.ownerGodly();
    }

    /** Victim.Spare(rag): lets them go and get up. */
    public static void spare(Corpse rag, double now) {
        EvilCrawler h = rag.holder;
        if (h != null && h.getVictim() == rag) h.releaseNow();
        if (rag.ownerAlive()) rag.getUp(now);
    }

    /** Victim.Update(rag, now), run from the body's tick. */
    public static void update(Corpse rag, double now) {
        if (!rag.ownerAlive()) return;
        if (rag.ownerGodly()) {
            spare(rag, now);
            return;
        }
        EvilCrawler holder = rag.holder;
        boolean isHeld = holder != null && !holder.isRemoved() && holder.getVictim() == rag;
        boolean eaten = isHeld && holder.getAct() == EvilCrawler.ACT_FEED;
        if (isHeld) rag.letGoAt = Double.NaN;
        else if (Double.isNaN(rag.letGoAt)) rag.letGoAt = now;

        double dt = 1 / 20.0;
        if (isHeld) rag.sedation = Math.min(1, rag.sedation + dt * holder.wits() / Math.max(0.1, Settings.get("sedate_time")));
        else rag.sedation = Math.max(0, rag.sedation - dt / WEAR_OFF);
        double l = lucid(rag);
        boolean bleeding = rag.maimed;
        var rnd = rag.level().getRandom();

        if (bleeding) {
            rag.bled += dt;
            if (rag.bled >= 0.5) {
                hurt(rag, rag.ownerMaxHealth * BLEED * rag.bled, null, now);
                rag.bled = 0;
                if (!alive(rag)) return;
            }
        }

        if (!isHeld) {
            if (bleeding) {
                if (l < 0.15) return;
                if (now >= rag.nextThrash) {
                    double life = M.clamp(rag.ownerHealth / Math.max(1, rag.ownerMaxHealth), 0.1, 1);
                    rag.nextThrash = now + M.rand(rnd, 0.5, 1.5) / (life * l);
                    thrash(rag, life * l * 0.6, 1);
                }
                if (now >= rag.nextCry) {
                    rag.nextCry = now + M.rand(rnd, 2.5, 5);
                    say(rag, "die", 70, now);
                }
                return;
            }
            boolean still = rag.getDeltaMovement().length() * 20 / M.U < SETTLED;
            if (still && rag.sedation < GETUP_SEDATION && now - rag.letGoAt > GETUP_TIME) rag.getUp(now);
            return;
        }

        if (l > 0 && now >= rag.nextNip) {
            rag.nextNip = now + M.rand(rnd, 0.5, 1.1);
            Effects.nip(rag);
        }
        if (l < 0.15) return;
        double life = M.clamp(rag.ownerHealth / Math.max(1, rag.ownerMaxHealth), 0.2, 1);
        if (now >= rag.nextThrash) {
            rag.nextThrash = now + M.rand(rnd, 0.12, 0.4) / (life * l);
            thrash(rag, life * l, M.randInt(rnd, 1, 2));
        }
        if (!eaten && now >= rag.nextCry) {
            rag.nextCry = now + M.rand(rnd, 1.8, 3.4) * (1 + 1.5 * rag.sedation);
            if (l > 0.6) say(rag, "help", 90, now);
            else if (l > 0.3) say(rag, "pain", 78, now);
            else say(rag, "die", 62, now);
        }
    }
}
