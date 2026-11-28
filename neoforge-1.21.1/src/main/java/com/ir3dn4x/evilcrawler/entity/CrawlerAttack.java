package com.ir3dn4x.evilcrawler.entity;

import com.ir3dn4x.evilcrawler.EvilCrawlerMod;
import com.ir3dn4x.evilcrawler.M;
import com.ir3dn4x.evilcrawler.Marks;
import com.ir3dn4x.evilcrawler.Presence;
import com.ir3dn4x.evilcrawler.Scent;
import com.ir3dn4x.evilcrawler.Settings;
import com.ir3dn4x.evilcrawler.Stomach;
import com.ir3dn4x.evilcrawler.Trace;
import com.ir3dn4x.evilcrawler.Victims;
import com.ir3dn4x.evilcrawler.net.Net;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.RelativeMovement;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/** sv_attack.lua: striking, grabbing, holding, dragging off and eating. */
public abstract class CrawlerAttack extends CrawlerBrain {
    protected CrawlerAttack(EntityType<? extends Mob> type, Level level) {
        super(type, level);
    }

    static final double IMPACT_TIME = STRIKE_WINDUP + STRIKE_LUNGE;
    static final double ATTACK_REACH = 140, MISS_REACH = ATTACK_REACH * 1.5, TRAIL_RATE = 1.5, TRAIL_SPEED = 250;
    static final double TORSO_TIME = 6, FINISH_TIME = 2, GULP_DEPTH = 5, HEAVE_DEPTH = 22, FEED_CAP = 60;
    static final double STAB_FORCE = 120, RIP_FORCE = 350, DRAINED = 40, SNAG_LAG = 300, SNAG_TIME = 1.5, DRAG_TIME = 15;
    static final double ANGER_HUNGER = 0.5;
    static final int LAIR_TRIES = 12;
    static final double LAIR_RANGE_LO = 700, LAIR_RANGE_HI = 2500, OUT_OF_SIGHT = 1500, DISTURB_RANGE = 330;
    static final double PRESS_GAIN = 0.1, PRESS_RATE = 16, PRESS_BURST = 4, SLIP = 0.3, ESCAPE_MEMORY = 90;
    static final double KNOW_MAX = 3, KNOW_GRIP = 0.5, KNOW_REACH = 0.25, REEL = 0.45, LIFT_UP = 18;
    static final double NIP_TIME_LO = 0.45, NIP_TIME_HI = 0.9, NIP_DAMAGE = 2;
    static final double THROWN_OUT = 420, THROWN_UP = 220, STUN_KNOCK = 300, SPOOKED = 60;
    static final double FLUNG_OUT = 900, FLUNG_UP = 420, FLUNG_RAND = 120, BURN_TIME = 6;
    static final double CARRION_RANGE = 1500, LEFTOVER_RANGE = 4000, AIRBORNE = 10, SMELL_NEAR = 600;
    static final int RING_TRIES = 12;
    static final double RING_GAP = 1, CRAVE_GAP = 2, CRAVE_CLOSER = 48, GIVE_UP = 10, SHUN_TIME = 60;
    static final double SPIT_DELAY_LO = 1, SPIT_DELAY_HI = 2, SPIT_SPEED_LO = 120, SPIT_SPEED_HI = 280;
    static final int MAX_BONES = 60, MAX_VOICES = 12;
    static final double MURMUR_GAP_LO = 25, MURMUR_GAP_HI = 60, PILOT_STRIKE_GAP = 0.25, PILOT_AIM = 0.85, JAB_RADIUS = 40;
    /** NIP_DAMAGE was out of a Garry's Mod player's 100 health; here it is the same share of a player's 20. */
    static final double HEALTH_SCALE = 0.2;
    /** BONES: how many bones each eaten part spits out (skull, scapulas and rib, ribs and spine, spine). */
    static final int[] BONES = { 1, 3, 3, 1, 0, 0 };

    static final SoundEvent[] GRAB_SOUNDS = { SoundEvents.SLIME_ATTACK, SoundEvents.PLAYER_ATTACK_KNOCKBACK };
    static final SoundEvent[] STAB_SOUNDS = { SoundEvents.PLAYER_ATTACK_STRONG, SoundEvents.TRIDENT_HIT };
    static final SoundEvent[] CRUNCH_SOUNDS = { SoundEvents.GENERIC_EAT, SoundEvents.SKELETON_HURT };
    static final SoundEvent[] RIP_SOUNDS = { SoundEvents.SLIME_SQUISH, SoundEvents.SLIME_DEATH, SoundEvents.HONEY_BLOCK_BREAK };
    static final SoundEvent[] CONSUME_SOUNDS = { SoundEvents.BONE_BLOCK_BREAK, SoundEvents.SKELETON_DEATH };
    static final SoundEvent[] GULP_SOUNDS = { SoundEvents.GENERIC_DRINK, SoundEvents.PLAYER_BURP };

    static SoundEvent pick(SoundEvent[] s, net.minecraft.util.RandomSource r) {
        return s[r.nextInt(s.length)];
    }

    // ---- attack state ----
    boolean lunged;
    Entity leftover;
    Vec3 lair, carryDir, seizedAt;
    int[] biteStage;
    int[] bitePart;
    boolean devoured;
    double snaggedSince = Double.NaN;
    int eaten;
    double nextNip, fedAt = Double.NEGATIVE_INFINITY, satedUntil;
    Map<String, Double> know;
    final Map<Entity, Double> shunned = new WeakHashMap<>();
    Entity craving;
    double craveLeft, craveSince, cravedAt;
    final Map<Entity, Ring> rings = new WeakHashMap<>();
    double actDeadline, feedUntil, stunUntil;
    final List<Corpse.Voice> voices = new ArrayList<>();
    final List<Float> voicePitch = new ArrayList<>();
    double nextMurmur = Double.NaN, nextPilotStrike;
    public boolean eggReady;
    static final List<Entity> SPAT = new ArrayList<>();

    static final class Ring {
        double at;
        boolean open;
        Scent.Node node; // null when none was found
        boolean searched;
    }

    // ---- who it goes for ----

    /** Creatures that walk (MOVETYPE_STEP): not flyers or swimmers. */
    public static boolean walks(Mob m) {
        return !(m instanceof net.minecraft.world.entity.FlyingMob || m instanceof net.minecraft.world.entity.animal.FlyingAnimal
            || m instanceof net.minecraft.world.entity.animal.WaterAnimal || m instanceof net.minecraft.world.entity.ambient.Bat
            || m instanceof net.minecraft.world.entity.monster.Blaze || m instanceof net.minecraft.world.entity.monster.Vex
            || m instanceof net.minecraft.world.entity.animal.allay.Allay || m.isNoGravity());
    }

    /** ENT:IsEdible(ent) */
    @Override
    boolean isEdible(Entity ent) {
        if (!(ent instanceof Mob m) || !creature(ent) || !living(ent) || Victims.isVictim(ent) || Victims.held(ent)
            || Victims.shrugged(ent, now)) return false;
        if (Settings.get("attack_npcs") == 0 && ent != grudge) return false;
        if (m instanceof net.minecraft.world.entity.boss.wither.WitherBoss || m instanceof net.minecraft.world.entity.boss.enderdragon.EnderDragon) return false;
        if (!walks(m)) return false;
        double h = m.getBbHeight() / M.U, w = m.getBbWidth() / M.U;
        return h >= 30 && h <= 100 && w <= 60;
    }

    /** ENT:IsHungry() */
    @Override
    boolean isHungry() {
        return now >= satedUntil;
    }

    /** ENT:Wants(ply) */
    @Override
    boolean wants(Player ply) {
        if (ignoresPlayers() || godMode(ply)) return false;
        boolean digesting = now - fedAt < Settings.get("digest_time");
        return !digesting || ply == grudge;
    }

    /** ENT:WouldTake(ply) */
    @Override
    boolean wouldTake(Player ply) {
        return wants(ply) && ply.isAlive() && !Victims.isVictim(ply) && !Victims.held(ply);
    }

    /** ENT:CanAttack(ent) */
    @Override
    boolean canAttack(Entity ent) {
        if (center(ent).distanceTo(pos) / M.U >= ATTACK_REACH * scale) return false;
        if (!reachable(ent)) return false;
        if (ent instanceof Player ply) return wouldTake(ply);
        return isHungry() && isEdible(ent);
    }

    /** ENT:Reachable(ent): no fences, grates or windows in the way. */
    @Override
    boolean reachable(Entity ent) {
        return clear(pos, ent) || clear(pos, ent, ent.getEyePosition(), Trace.Mask.SOLID);
    }

    /** ENT:StartStrike(npc) */
    @Override
    void startStrike(Entity npc) {
        Victims.setVictimOf(npc, (EvilCrawler) this);
        Effects.at((ServerLevel) level(), pos, SoundEvents.SPIDER_AMBIENT, 60, M.randInt(random, 70, 85), 0.7);
        setPrey(null);
        setVictim(npc);
        setAct(ACT_STRIKE);
        setActStart(now);
        setState("strike");
        lunged = false;
        detourUntil = Double.NaN;
    }

    /** ENT:Sear(victim) */
    @Override
    void sear(Entity victim) {
        Victims.setVictimOf(victim, (EvilCrawler) this);
        Effects.at((ServerLevel) level(), center(victim), SoundEvents.FLINTANDSTEEL_USE, 80, M.randInt(random, 90, 110), 1);
        setPrey(null);
        setVictim(victim);
        setAct(ACT_SEAR);
        setActStart(now);
        goal = null;
    }

    /** ENT:Incinerate(victim): the rage's burning grab - a bite, and it flings them away on fire. */
    void incinerate(Entity victim) {
        release();
        Victims.setVictimOf(victim, null);
        if (victim instanceof Player p && (!p.isAlive() || p.isSpectator())) return;
        if (!(victim instanceof Player) && Victims.shrugs(victim, (EvilCrawler) this, now)) return;
        victim.stopRiding();
        ServerLevel sl = (ServerLevel) level();
        Vec3 c = center(victim);
        Effects.flash(sl, c);
        Effects.at(sl, c, SoundEvents.BLAZE_SHOOT, 85, M.randInt(random, 90, 110), 1);
        Effects.at(sl, c, pick(RIP_SOUNDS, random), 85, M.randInt(random, 70, 85), 1);

        Vec3 away = c.subtract(pos);
        away = new Vec3(away.x, 0, away.z);
        away = away.lengthSqr() > M.U * M.U ? M.norm(away) : facing;
        Vec3 v = away.scale(FLUNG_OUT * M.U).add(0, FLUNG_UP * M.U, 0);

        if (victim instanceof ServerPlayer ply) {
            ply.hurt(damageSources().mobAttack(this), (float) (Settings.get("damage") * 2));
            ply.igniteForSeconds((float) BURN_TIME);
            if (ply.isAlive()) {
                ply.setDeltaMovement(v.add(M.vectorRand(random).scale(FLUNG_RAND * M.U)).scale(1 / 20.0));
                ply.hurtMarked = true;
            } else {
                fling(Corpse.of(ply, false), v);
            }
            return;
        }
        if (victim instanceof Mob npc) {
            Corpse body = Corpse.of(npc, false);
            if (body == null) {
                npc.hurt(damageSources().mobAttack(this), Float.MAX_VALUE);
                return;
            }
            fling(body, v);
            npc.discard();
        }
    }

    /** Fling(body, vel): charred and burning. */
    static void fling(Corpse body, Vec3 v) {
        if (body == null) return;
        body.charred = true;
        body.setTint(0x46322D);
        body.igniteForSeconds((float) BURN_TIME);
        body.setDeltaMovement(v.add(M.vectorRand(body.getRandom()).scale(FLUNG_RAND * M.U)).scale(1 / 20.0));
    }

    /** ENT:Release() */
    @Override
    void release() {
        Entity victim = getVictim();
        if (victim != null && Victims.victimOf(victim) == this) Victims.setVictimOf(victim, null);
        if (victim instanceof Corpse c && c.rotting() && !devoured) leftover = victim;
        if (victim instanceof Corpse c && !devoured && c.playerId != null) {
            Player p = level().getPlayerByUUID(c.playerId);
            if (p != null) letGoOf(p);
        }
        if (victim instanceof Player p) letGo(p);
        setVictim(null);
        setAct(ACT_NONE);
        lair = null;
        carryDir = null;
        biteStage = null;
        bitePart = null;
        devoured = false;
        jabbing = null;
        snaggedSince = Double.NaN;
    }

    /** ENT:Mercy(): god-mode victims go free. */
    boolean mercy() {
        Entity victim = getVictim();
        if (victim == null) return false;
        if (victim instanceof Player p) {
            if (!godMode(p)) return false;
            release();
            return true;
        }
        if (!(victim instanceof Corpse c) || !Victims.spared(c)) return false;
        release();
        Victims.spare(c, now);
        return true;
    }

    // ---- bodies ----

    /** ENT:IsCarrion(rag) */
    @Override
    boolean isCarrion(Entity rag) {
        return rag instanceof Corpse c && c.rotting();
    }

    /** ENT:Heart(rag) */
    Vec3 heart(Entity rag) {
        return rag instanceof Corpse c ? c.chest() : center(rag);
    }

    /** ENT:Shun(corpse, now): gives up on a body it can't get to. */
    void shun(Entity corpse, double now) {
        shunned.put(corpse, now + SHUN_TIME);
        craving = null;
        if (leftover == corpse) leftover = null;
    }

    @Override
    boolean shuns(Entity corpse, double now) {
        return shunned.getOrDefault(corpse, 0.0) > now;
    }

    /** ENT:Ring(corpse, now): a way in to a body it can't see, along the reek. */
    Ring ring(Entity corpse, double now) {
        Ring seen = rings.get(corpse);
        if (seen != null && now - seen.at < RING_GAP && !(seen.node != null && seen.node.dead)) return seen;
        Vec3 p = pos, h = heart(corpse);
        seen = new Ring();
        seen.at = now;
        seen.open = !trace(p, h).hit;
        rings.put(corpse, seen);
        if (seen.open) return seen;
        List<Scent.Trail> cloud = Scent.of((ServerLevel) level()).reeks.get(corpse);
        List<Object[]> nodes = new ArrayList<>();
        if (cloud != null) {
            for (Scent.Trail t : cloud) {
                Scent.Node n = t.first;
                while (n != null) {
                    if (!n.dead) nodes.add(new Object[] { n, n.pos.distanceTo(p) + n.pos.distanceTo(h) });
                    n = n.next;
                }
            }
        }
        nodes.sort((a, b) -> Double.compare((double) a[1], (double) b[1]));
        for (int i = 0; i < Math.min(nodes.size(), RING_TRIES); i++) {
            Scent.Node n = (Scent.Node) nodes.get(i)[0];
            if (smells(n)) {
                seen.node = n;
                break;
            }
        }
        seen.searched = true;
        return seen;
    }

    /** ENT:Approach(corpse, now) */
    @Override
    Vec3 approach(Entity corpse, double now) {
        Vec3 p = pos, h = heart(corpse);
        Vec3 g = h;
        Ring r = ring(corpse, now);
        if (!r.open && r.node != null) {
            r.node = followTrail(r.node);
            g = r.node.pos;
        }
        double left = (p.distanceTo(g) + g.distanceTo(h)) / M.U;
        if (craving != corpse || now - cravedAt > CRAVE_GAP) {
            craving = corpse;
            craveLeft = left;
            craveSince = now;
        } else if (left < craveLeft - CRAVE_CLOSER) {
            craveLeft = left;
            craveSince = now;
        } else if (now - craveSince > GIVE_UP) {
            shun(corpse, now);
        }
        cravedAt = now;
        return g;
    }

    /** ENT:Carrion(): the nearest body it knows of, can smell, or can see. */
    @Override
    Entity carrion() {
        if (Settings.get("eat_corpses") == 0 || !isHungry()) return null;
        double now = this.now;
        Vec3 p = pos;
        Entity best = null;
        double bestDist = 0;
        for (Corpse rag : Corpse.all((ServerLevel) level())) {
            if (isCarrion(rag) && !shuns(rag, now)) {
                Vec3 h = heart(rag);
                double d = h.distanceTo(p) / M.U;
                if (best == null || d < bestDist) {
                    boolean known = rag == leftover && d < LEFTOVER_RANGE;
                    double diedAt = Double.isNaN(rag.diedAt) ? now : rag.diedAt;
                    boolean smelt = d < CARRION_RANGE && now - diedAt > AIRBORNE;
                    Ring way = smelt && d >= SMELL_NEAR ? ring(rag, now) : null;
                    if (way != null) smelt = way.open || way.node != null;
                    if (known || smelt || (d < CARRION_RANGE && clear(p, rag, h, Trace.Mask.OPAQUE))) {
                        best = rag;
                        bestDist = d;
                    }
                }
            }
        }
        return best;
    }

    /** ENT:Scavenge(corpse): takes hold of a body it has reached. */
    @Override
    boolean scavenge(Entity corpse) {
        Vec3 c = heart(corpse);
        if (c.distanceTo(pos) / M.U >= ATTACK_REACH * scale || !clear(pos, corpse, c, Trace.Mask.SOLID)) return false;
        Effects.at((ServerLevel) level(), c, pick(GRAB_SOUNDS, random), 75, M.randInt(random, 80, 95), 1);
        setPrey(null);
        setVictim(corpse);
        carryDir = M.norm(c.subtract(pos));
        eaten = 0;
        if (corpse instanceof Corpse rag && rag.shared()) feedHere(now);
        else startDrag(now);
        return true;
    }

    /** ENT:Sate(now) */
    void sate(double now) {
        fedAt = now;
        satedUntil = now + Settings.get("sated_time") / (1 + ANGER_HUNGER * anger) / wits();
    }

    /** ENT:Strike(npc): the strike lands on an NPC. */
    void strike(Entity target) {
        double now = this.now;
        if (!(target instanceof Mob npc) || !living(npc) || Victims.shrugs(npc, (EvilCrawler) this, now)) {
            release();
            return;
        }
        Vec3 c = center(npc);
        Vec3 dir = M.norm(c.subtract(pos));
        npc.stopRiding();
        npc.ejectPassengers();
        Corpse corpse = Victims.grab(npc, (EvilCrawler) this, now);
        if (corpse == null) {
            release();
            skewer(npc, now);
            return;
        }
        Effects.at((ServerLevel) level(), c, pick(GRAB_SOUNDS, random), 75, M.randInt(random, 80, 95), 1);
        setVictim(corpse);
        carryDir = dir;
        eaten = 0;
        startDrag(now);
    }

    /** ENT:Skewer(npc, now): no body could be made - it eats it on the spot. */
    void skewer(Mob npc, double now) {
        Vec3 c = center(npc);
        ServerLevel sl = (ServerLevel) level();
        if (Settings.on("integrate")) {
            setTaken(getTaken() + PARTS.length);
            Effects.at(sl, c, pick(GULP_SOUNDS, random), 75, M.randInt(random, 45, 55), 1);
            npc.discard();
            sate(now);
            return;
        }
        Effects.spray(sl, c, bodyUp, 14);
        Effects.blood(sl, c, false, 10);
        Effects.at(sl, c, pick(RIP_SOUNDS, random), 80, M.randInt(random, 85, 100), 1);
        Effects.at(sl, c, pick(CRUNCH_SOUNDS, random), 75, M.randInt(random, 80, 95), 1);
        npc.hurt(damageSources().mobAttack(this), Math.max(npc.getHealth(), 1) * 10 + 1000);
        if (npc.isAlive() && living(npc)) {
            Victims.shrug(npc, now);
            return;
        }
        spit(BONES[0]);
        sate(now);
    }

    /** ENT:Seize(ply, now): the strike lands on a player. */
    void seize(Player ply, double now) {
        if (!ply.isAlive() || godMode(ply) || ply.isSpectator()) {
            release();
            return;
        }
        ply.stopRiding();
        Effects.at((ServerLevel) level(), center(ply), pick(GRAB_SOUNDS, random), 75, M.randInt(random, 80, 95), 1);
        seizedAt = ply.position();
        nextNip = now + M.rand(random, NIP_TIME_LO, NIP_TIME_HI);
        carryDir = M.norm(center(ply).subtract(pos));
        Marks.Mark m = Marks.of(ply);
        m.free = 0;
        m.holder = (EvilCrawler) this;
        if (ply instanceof ServerPlayer sp) Net.struggle(sp, getId(), 0);
        Effects.punch(ply, -12, M.rand(random, -8, 8), M.rand(random, -10, 10));
        Presence.frighten((ServerLevel) level(), seizedAt, 600, 20, false, now);
        setAct(ACT_GRAPPLE);
        setActStart(now);
        setState("grapple");
    }

    /** ENT:LetGo(ply) */
    void letGo(Player ply) {
        if (Victims.holder(ply) != this) return;
        Marks.of(ply).holder = null;
        if (ply instanceof ServerPlayer sp) Net.struggle(sp, -1, 0);
    }

    /** ENT:Knows(trick) */
    @Override
    double knows(String trick) {
        return know == null ? 0 : know.getOrDefault(trick, 0.0);
    }

    /** ENT:Learn(ply): what it gets from eating someone who's slipped it before. */
    Map<String, Double> learn(java.util.UUID ply) {
        Map<String, Double> skills = ply != null ? SOULS.digest(ply) : null;
        if (skills == null) return null;
        if (know == null) know = new java.util.HashMap<>();
        for (Map.Entry<String, Double> e : skills.entrySet()) know.put(e.getKey(), Math.min(KNOW_MAX, know.getOrDefault(e.getKey(), 0.0) + e.getValue()));
        return skills;
    }

    /** ENT:Meal(corpse): its stomach's record of this body. */
    Stomach.Victim meal(Corpse corpse) {
        Stomach.Victim v = corpse.meals.get(this);
        if (v != null) return v;
        if (corpse.who != null) v = stomach.add(corpse.who.copy(), now);
        else v = stomach.eat(corpse, "corpse", now);
        v.parts = 0;
        corpse.meals.put((EvilCrawler) this, v);
        return v;
    }

    /** ENT:Finish(corpse, v): a body is done. */
    void finish(Corpse corpse, Stomach.Victim v) {
        if (v.digested >= 0) return;
        if (random.nextDouble() * 100 < Settings.get("egg_chance")) eggReady = true;
        v.tricks = learn(corpse.playerId);
        stomach.settle(v, now);
    }

    /** ENT:GripOn(ply): how fast the coil tightens. */
    double gripOn(Player ply) {
        Marks.Mark m = Marks.of(ply);
        boolean recent = now - m.escapedAt < ESCAPE_MEMORY;
        double tighten = 1 + Settings.get("escape_tighten") * (recent ? m.escapes : 0);
        return SLIP * wits() * tighten * (1 + KNOW_GRIP * knows("slip"));
    }

    int lastReel = -1;

    /** ENT:Grapple(ply, now): reels them in while they struggle. */
    void grapple(Player ply, double now) {
        if (!ply.isAlive() || godMode(ply) || ply.isSpectator()) {
            release();
            return;
        }
        double span = Math.max(0.5, Settings.get("struggle_time"));
        double t = now - getActStart();
        if (t >= span) {
            overpower(ply, now);
            return;
        }
        Vec3 from = seizedAt;
        Vec3 want = from.add(pos.subtract(from).scale(REEL * M.smooth(t / span))).add(0, LIFT_UP * M.U * Math.min(1, t * 4), 0);
        if (tickCount != lastReel && ply instanceof ServerPlayer sp) {
            lastReel = tickCount;
            AABB box = sp.getDimensions(sp.getPose()).makeBoundingBox(want);
            if (level().noCollision(sp, box)) {
                sp.connection.teleport(want.x, want.y, want.z, 0, 0, EnumSet.of(RelativeMovement.X_ROT, RelativeMovement.Y_ROT));
            }
            sp.setDeltaMovement(Vec3.ZERO);
            sp.fallDistance = 0;
        }
        Marks.Mark m = Marks.of(ply);
        m.free = Math.max(0, m.free - frameTime * gripOn(ply));
        if (ply instanceof ServerPlayer sp && tickCount % 2 == 0) Net.struggle(sp, getId(), (float) m.free);

        if (now >= nextNip) {
            nextNip = now + M.rand(random, NIP_TIME_LO, NIP_TIME_HI);
            ply.hurt(damageSources().mobAttack(this), (float) (NIP_DAMAGE * HEALTH_SCALE));
            Effects.punch(ply, M.rand(random, 2, 5), M.rand(random, -3, 3), M.rand(random, -4, 4));
            Effects.at((ServerLevel) level(), center(ply), SoundEvents.PLAYER_ATTACK_WEAK, 60, M.randInt(random, 130, 160), 0.5);
        }
    }

    /** ENT:Struggled(ply): a jump press while it has them. */
    public void struggled(Player ply) {
        if (getAct() != ACT_GRAPPLE || getVictim() != ply) return;
        double now = EvilCrawlerMod.now();
        Marks.Mark m = Marks.of(ply);
        double credit = Math.min(PRESS_BURST, (Double.isNaN(m.credit) ? PRESS_BURST : m.credit) + (now - (Double.isNaN(m.pressAt) ? now : m.pressAt)) * PRESS_RATE);
        m.pressAt = now;
        m.credit = Math.max(0, credit - 1);
        if (credit < 1) return;
        m.free += PRESS_GAIN;
        Effects.punch(ply, M.rand(random, -3, 3), M.rand(random, -3, 3), M.rand(random, -5, 5));
        if (m.free >= 1) {
            brokeFree(ply, now);
            return;
        }
        if (ply instanceof ServerPlayer sp) Net.struggle(sp, getId(), (float) m.free);
        if (random.nextDouble() < 0.35) Effects.at((ServerLevel) level(), center(ply), pick(GRAB_SOUNDS, random), 60, M.randInt(random, 100, 120), 0.5);
    }

    /** ENT:BrokeFree(ply, now) */
    void brokeFree(Player ply, double now) {
        release();
        Marks.Mark m = Marks.of(ply);
        m.free = 0;
        boolean recent = now - m.escapedAt < ESCAPE_MEMORY;
        m.escapes = (recent ? m.escapes : 0) + 1;
        m.escapedAt = now;
        SOULS.watch(ply, "slip", now);
        Presence.scare(ply, SPOOKED, now);
        Vec3 away = center(ply).subtract(pos);
        away = new Vec3(away.x, 0, away.z);
        away = away.lengthSqr() > M.U * M.U ? M.norm(away) : facing;
        Vec3 push = away.scale(THROWN_OUT * M.U).add(0, THROWN_UP * M.U, 0);
        ply.setDeltaMovement(push.scale(1 / 20.0));
        ply.hurtMarked = true;
        Effects.punch(ply, -15, 0, M.rand(random, -10, 10));
        stun(ply, now);
    }

    /** ENT:Stun(by, now): knocked back reeling when someone fights free. */
    void stun(Entity by, double now) {
        setAct(ACT_STUN);
        setActStart(now);
        setState("stunned");
        stunUntil = now + STUN_TIME;
        letGoUntil = now + 0.3;
        vel = M.norm(pos.subtract(center(by))).scale(STUN_KNOCK * M.U);
        goal = null;
        Effects.sound(this, PAIN_SOUNDS[random.nextInt(PAIN_SOUNDS.length)], 90, M.randInt(random, 160, 185));
        Effects.at((ServerLevel) level(), pos, SoundEvents.SLIME_SQUISH, 75, M.randInt(random, 70, 85), 1);
        enrage(by, now);
    }

    /** ENT:Overpower(ply, now): they didn't get free in time. It bites, and drags them off. */
    void overpower(Player ply, double now) {
        letGo(ply);
        Victims.setVictimOf(ply, null);
        if (!(ply instanceof ServerPlayer sp)) {
            release();
            return;
        }
        sp.invulnerableTime = 0;
        sp.hurt(damageSources().mobAttack(this), (float) (Settings.get("damage") * 2));
        Corpse rag = sp.isAlive() ? Victims.take(sp, (EvilCrawler) this, now) : Corpse.of(sp, false);
        if (rag == null) {
            release();
            sp.hurt(EvilCrawlerMod.eaten(level(), this), Float.MAX_VALUE);
            return;
        }
        Effects.at((ServerLevel) level(), rag.position(), pick(GRAB_SOUNDS, random), 75, M.randInt(random, 70, 85), 1);
        setVictim(rag);
        eaten = 0;
        startDrag(now);
    }

    /** ENT:FeedHere(now) */
    void feedHere(double now) {
        Entity v = getVictim();
        Victims.setVictimOf(v, (EvilCrawler) this);
        lair = pos;
        setAct(ACT_FEED);
        setActStart(now);
        setState("feed");
        biteStage = null;
        bitePart = null;
        feedUntil = now + PULL_TIME + (v instanceof Corpse c && c.partless() ? TORSO_TIME : FEED_CAP);
    }

    /** ENT:StartDrag(now) */
    void startDrag(double now) {
        if (piloted() != null) {
            feedHere(now);
            return;
        }
        Entity v = getVictim();
        Victims.setVictimOf(v, (EvilCrawler) this);
        if (v instanceof Corpse c) c.holder = (EvilCrawler) this;
        setAct(ACT_DRAG);
        setActStart(now);
        setState("drag");
        lair = findLair(null);
        actDeadline = now + DRAG_TIME;
        biteStage = null;
        bitePart = null;
    }

    double nearestPlayer(Vec3 spot) {
        double nearest = Double.POSITIVE_INFINITY;
        if (ignoresPlayers()) return nearest;
        for (Player ply : level().players()) {
            if (ply.isAlive() && !ply.isSpectator()) nearest = Math.min(nearest, ply.position().distanceTo(spot) / M.U);
        }
        return nearest;
    }

    static final Vec3[] SIDES = { new Vec3(1, 0, 0), new Vec3(-1, 0, 0), new Vec3(0, 0, 1), new Vec3(0, 0, -1) };

    /** ENT:FindLair(threat): somewhere tucked away, far from people and out of the threat's sight. */
    @Override
    Vec3 findLair(Vec3 threat) {
        Vec3 p = pos;
        Vec3 best = p;
        double bestScore = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < LAIR_TRIES; i++) {
            Vec3 dir = M.vectorRand(random);
            dir = M.norm(new Vec3(dir.x, dir.y * 0.3, dir.z));
            Trace.Hit tr = trace(p, p.add(dir.scale(M.rand(random, LAIR_RANGE_LO, LAIR_RANGE_HI) * M.U)));
            Vec3 spot = tr.pos.subtract(dir.scale(32 * M.U));
            double score = Math.min(nearestPlayer(spot), 3000);
            if (threat != null) {
                score += Math.min(threat.distanceTo(spot) / M.U, 3000);
                if (trace(threat, spot).hit) score += OUT_OF_SIGHT;
            }
            if (trace(spot, spot.add(0, 400 * M.U, 0)).hit) score += 600;
            for (Vec3 side : SIDES) {
                if (trace(spot, spot.add(side.scale(200 * M.U))).hit) score += 150;
            }
            if (score > bestScore) {
                best = spot;
                bestScore = score;
            }
        }
        return best;
    }

    /** ENT:Disturbed(): someone's come too close while it eats. */
    boolean disturbed() {
        if (ignoresPlayers()) return false;
        for (Player ply : level().players()) {
            if (ply.isAlive() && !ply.isSpectator() && !Victims.isVictim(ply) && center(ply).distanceTo(pos) / M.U < DISTURB_RANGE) return true;
        }
        return false;
    }

    /** ENT:Pull(now): how far the body has been drawn in to the mouth. */
    double pull(double now) {
        if (getAct() != ACT_FEED) return 0;
        double t = now - getActStart();
        return M.clamp((t + 0.06 * Math.sin(t * 12)) / PULL_TIME, 0, 1);
    }

    /** ENT:HoldPoint(now, dt): where the body is held - trailing behind, or up at the mouth to be eaten. */
    Vec3 holdPoint(double now, double dt) {
        Vec3 p = pos, up = bodyUp;
        double h = bodyHeight;
        Vec3 dir = carryDir != null ? carryDir : facing.scale(-1);
        double speed = vel.length() / M.U;
        if (speed > 20) {
            double rate = TRAIL_RATE * Math.max(1, speed / TRAIL_SPEED);
            dir = M.lerp(M.ease(dt, rate), dir, facing.scale(-1));
        }
        dir = dir.subtract(up.scale(dir.dot(up)));
        if (dir.lengthSqr() < 1e-4) dir = facing.scale(-1);
        dir = M.norm(dir);
        carryDir = dir;

        Vec3 carry = p.subtract(up.scale(h * 0.6 * M.U)).add(dir.scale(h * 1.1 * M.U));
        double t = now - getActStart() - PULL_TIME;
        Vec3 mouth = p;
        if (Settings.on("abdomen")) mouth = p.subtract(up.scale(Math.min(h, room) * BELLY_TALL * M.U));
        if (getAct() == ACT_FEED && t > 0) {
            double s = Math.max(0, Math.sin(t * GULP_RATE * Math.PI * 2));
            mouth = mouth.add(up.scale((Settings.on("integrate") ? HEAVE_DEPTH : GULP_DEPTH) * s * s * M.U));
        }
        return M.lerp(M.smooth(pull(now)), carry, mouth);
    }

    /** ENT:Held(corpse): the bones it holds the body by. */
    String[] heldBones(Corpse corpse) {
        int part = corpse.currentPart();
        if (part == 0 || (part == 1 && getAct() != ACT_FEED)) return new String[] { "Spine2" };
        return PARTS[part - 1].grip;
    }

    /** ENT:HoldCorpse(corpse, hold, stiffness, grip) */
    void holdCorpse(Corpse corpse, Vec3 hold, double stiffness, double grip) {
        String[] held = heldBones(corpse);
        Vec3 gripAt = Vec3.ZERO;
        double frac = 0;
        for (String b : held) {
            gripAt = gripAt.add(corpse.isHumanoid() ? corpse.bone(b) : corpse.middle());
            frac += Corpse.boneFrac(b);
        }
        gripAt = gripAt.scale(1.0 / held.length);
        frac /= held.length;
        holdLag = gripAt.distanceTo(hold) / M.U;
        if (holdLag > 600) {
            release();
            return;
        }
        corpse.pullTo(gripAt, hold, stiffness, grip, vel, corpse.isHumanoid() ? frac : 0.5);

        double now = this.now;
        if (holdLag > SNAG_LAG || trace(pos, gripAt).hit) {
            if (Double.isNaN(snaggedSince)) snaggedSince = now;
            if (now - snaggedSince > SNAG_TIME) release();
        } else {
            snaggedSince = Double.NaN;
        }
    }

    /** ENT:Stab(phys): the bite goes in. */
    void stab(Corpse corpse, Vec3 p) {
        ServerLevel sl = (ServerLevel) level();
        corpse.thrash(0.25, 1);
        Effects.blood(sl, p, false, 4);
        Effects.at(sl, p, pick(STAB_SOUNDS, random), 70, M.randInt(random, 80, 100), 0.8);
        if (random.nextDouble() < 0.5) Effects.at(sl, p, pick(CRUNCH_SOUNDS, random), 65, M.randInt(random, 85, 110), 0.6);
    }

    /** ENT:Rip(phys, corpse): it tears a mouthful out. */
    void rip(Corpse corpse, Vec3 p) {
        ServerLevel sl = (ServerLevel) level();
        Vec3 dir = M.norm(bodyUp.add(M.vectorRand(random).scale(0.5)));
        corpse.thrash(0.5, 1);
        Effects.spray(sl, p, dir, 8);
        Effects.blood(sl, p, false, 6);
        Effects.at(sl, p, pick(RIP_SOUNDS, random), 72, M.randInt(random, 85, 110), 0.8);
        Victims.wound(corpse, (EvilCrawler) this, p, now);
        eaten++;
        double k = Math.min(1, eaten / DRAINED);
        corpse.setTint(rgb(255 - 150 * k, 255 - 205 * k, 255 - 205 * k));
        EvilCrawlerMod.after(LUMP_TIME, () -> {
            if (!isRemoved()) Effects.at(sl, pos, pick(GULP_SOUNDS, random), 60, M.randInt(random, 70, 90), 0.6);
        });
    }

    static int rgb(double r, double g, double b) {
        return ((int) M.clamp(r, 0, 255) << 16) | ((int) M.clamp(g, 0, 255) << 8) | (int) M.clamp(b, 0, 255);
    }

    /** ENT:Knead(phys): integration mode's stab, pressing the body in. */
    void knead(Corpse corpse) {
        corpse.thrash(0.1, 1);
    }

    /** ENT:Suck(phys, corpse): integration mode's rip, drawing it in whole. */
    void suck(Corpse corpse, Vec3 p) {
        corpse.push(M.norm(pos.subtract(p)).scale(RIP_FORCE * 0.5 * M.U * 0.1));
        Victims.wound(corpse, (EvilCrawler) this, p, now);
        eaten++;
        double k = Math.min(1, eaten / DRAINED);
        corpse.setTint(rgb(255 - 165 * k, 255 - 190 * k, 255 - 175 * k));
    }

    /** ENT:Consume(corpse, part, now): a whole part is gone. */
    void consume(Corpse corpse, int part, double now) {
        Vec3 p = pos;
        ServerLevel sl = (ServerLevel) level();
        setGorged(getGorged() + 1);
        if (Settings.on("integrate")) {
            takeIn(corpse, part, now);
            return;
        }
        corpse.setEatenMask(corpse.eatenMask() | (1 << (part - 1)));
        Effects.spray(sl, p, bodyUp, 16);
        Effects.at(sl, p, pick(CONSUME_SOUNDS, random), 80, M.randInt(random, 85, 100), 1);
        EvilCrawlerMod.after(0.6, () -> {
            if (!isRemoved()) Effects.at(sl, pos, pick(GULP_SOUNDS, random), 70, M.randInt(random, 55, 70), 1);
        });
        swallowed(corpse, part, now);
        spit(BONES[part - 1]);
    }

    /** ENT:Swallowed(corpse, part, now) */
    void swallowed(Corpse corpse, int part, double now) {
        Stomach.Victim v = meal(corpse);
        v.parts = Math.min(v.parts + 1, PARTS.length);
        if (corpse.currentPart() == 0) {
            v.parts = PARTS.length;
            finish(corpse, v);
            devoured = true;
            feedUntil = Math.min(feedUntil, now + FINISH_TIME);
        }
        Victims.maimed(corpse, PARTS[part - 1].grip[0], this, now);
    }

    /** ENT:Gulp(corpse): a body with no parts goes down whole. */
    void gulp(Corpse corpse) {
        Vec3 p = pos;
        ServerLevel sl = (ServerLevel) level();
        Stomach.Victim v = meal(corpse);
        v.parts = PARTS.length;
        finish(corpse, v);
        devoured = true;
        setGorged(getGorged() + PARTS.length);
        if (Settings.on("integrate")) {
            setTaken(getTaken() + PARTS.length);
            Effects.at(sl, p, pick(GULP_SOUNDS, random), 75, M.randInt(random, 40, 50), 1);
            return;
        }
        Effects.spray(sl, corpse.middle(), bodyUp, 16);
        Effects.at(sl, p, pick(CONSUME_SOUNDS, random), 80, M.randInt(random, 75, 90), 1);
        EvilCrawlerMod.after(0.6, () -> {
            if (!isRemoved()) Effects.at(sl, pos, pick(GULP_SOUNDS, random), 75, M.randInt(random, 45, 60), 1);
        });
    }

    /** ENT:TakeIn(corpse, part, now): integration mode keeps what it eats. */
    void takeIn(Corpse corpse, int part, double now) {
        setTaken(getTaken() + 1);
        corpse.setWhole(true);
        corpse.setEatenMask(corpse.eatenMask() | (1 << (part - 1)));
        Effects.at((ServerLevel) level(), pos, pick(GULP_SOUNDS, random), 75, M.randInt(random, 45, 55), 1);
        if (corpse.voice != null && !corpse.insideVoiced) {
            corpse.insideVoiced = true;
            voices.add(corpse.voice);
            voicePitch.add(corpse.pitch);
            if (voices.size() > MAX_VOICES) {
                voices.remove(0);
                voicePitch.remove(0);
            }
        }
        swallowed(corpse, part, now);
        if (corpse.playerId != null) keepInside(level().getPlayerByUUID(corpse.playerId));
    }

    /** ENT:Murmur(now): those it has taken in cry out from inside it. */
    @Override
    void murmur(double now) {
        if (voices.isEmpty() || Settings.get("victim_voices") == 0) return;
        if (Double.isNaN(nextMurmur)) nextMurmur = now + M.rand(random, MURMUR_GAP_LO, MURMUR_GAP_HI);
        if (now < nextMurmur || getAct() != ACT_NONE) return;
        nextMurmur = now + M.rand(random, MURMUR_GAP_LO, MURMUR_GAP_HI);
        int i = random.nextInt(voices.size());
        Corpse.Voice v = voices.get(i);
        SoundEvent s = getPrey() != null ? v.help : v.die;
        if (s != null) level().playSound(null, pos.x, pos.y, pos.z, s, net.minecraft.sounds.SoundSource.HOSTILE, 0.35f, voicePitch.get(i) * 0.92f * v.base);
    }

    // ---- pilot mode: the first player it takes in whole drives it ----

    /** ENT:Piloted() */
    @Override
    Player piloted() {
        Entity p = getPilot();
        if (p instanceof Player ply && Marks.peek(ply) != null && Marks.peek(ply).inside == this && ply.isAlive()) return ply;
        return null;
    }

    /** ENT:KeepInside(ply) */
    void keepInside(Player ply) {
        if (ply == null || !Settings.on("pilot") || !Settings.on("integrate")) return;
        Marks.Mark m = Marks.of(ply);
        if (m.inside != null && !m.inside.isRemoved()) return;
        m.inside = (EvilCrawler) this;
    }

    /** ENT:Board(ply) */
    void board(Player ply) {
        if (ply == null || Marks.peek(ply) == null || Marks.peek(ply).inside != this) return;
        if (piloted() != null) {
            letGoOf(ply);
            return;
        }
        setPilot(ply);
    }

    /** ENT:LetGoOf(ply) */
    void letGoOf(Player ply) {
        Marks.Mark m = Marks.peek(ply);
        if (m == null || m.inside != this) return;
        m.inside = null;
        m.drive = null;
        if (getPilot() == ply) setPilot(null);
        ply.setInvisible(false);
    }

    /** ENT:LetOut(ply): the pilot held to let go - they finally die and respawn. */
    public void letOut(Player ply) {
        letGoOf(ply);
        if (ply.isAlive() && !godMode(ply)) {
            Corpse.letThrough = true;
            try {
                ply.hurt(EvilCrawlerMod.eaten(level(), this), Float.MAX_VALUE);
            } finally {
                Corpse.letThrough = false;
            }
        }
    }

    /** ENT:Empty() */
    @Override
    void empty() {
        for (Player ply : level().players()) {
            Marks.Mark m = Marks.peek(ply);
            if (m != null && m.inside == this) letOut(ply);
        }
    }

    boolean takeable(Player ply) {
        return !ignoresPlayers() && ply.isAlive() && !godMode(ply) && !Victims.isVictim(ply) && !Victims.held(ply);
    }

    boolean catchable(Entity ent, Player pilot) {
        if (ent == pilot || ent == this) return false;
        if (ent instanceof Player p) return takeable(p);
        return isEdible(ent);
    }

    /** ENT:PilotStrike(pilot, aim) */
    @Override
    void pilotStrike(Player pilot, Vec3 aim) {
        double now = this.now;
        if (now < nextPilotStrike || getAct() != ACT_NONE) return;
        nextPilotStrike = now + PILOT_STRIKE_GAP;
        Vec3 p = pos, up = bodyUp;
        double reach = ATTACK_REACH * scale * M.U;
        Entity best = null;
        double bestDot = PILOT_AIM;
        for (Entity ent : level().getEntities(this, new AABB(p, p).inflate(reach), e -> e instanceof LivingEntity)) {
            if (catchable(ent, pilot)) {
                double d = M.norm(center(ent).subtract(p)).dot(aim);
                if (d > bestDot && clear(p, ent)) {
                    best = ent;
                    bestDot = d;
                }
            }
        }
        if (best != null) {
            startStrike(best);
            return;
        }
        Vec3 dir = aim.subtract(up.scale(aim.dot(up)));
        if (dir.lengthSqr() < 0.01) dir = facing;
        dir = M.norm(dir);
        jabbing = trace(p, p.add(dir.scale(reach)).subtract(up.scale(bodyHeight * 0.4 * M.U))).pos;
        lunged = false;
        setStabAt(jabbing);
        setPrey(null);
        setVictim(null);
        setAct(ACT_STRIKE);
        setActStart(now);
    }

    /** ENT:JabHit(from, to) */
    Entity jabHit(Vec3 from, Vec3 to) {
        Player pilot = piloted();
        double r = JAB_RADIUS * scale * M.U;
        Entity best = null;
        double bestDist = 0;
        Vec3 mid = from.add(to).scale(0.5);
        for (Entity ent : level().getEntities(this, new AABB(mid, mid).inflate(from.distanceTo(to) * 0.5 + r * 2), e -> true)) {
            boolean corpse = ent instanceof Corpse && Settings.get("eat_corpses") > 0 && isCarrion(ent);
            if (corpse || catchable(ent, pilot)) {
                double d = M.distToSegment(from, to, corpse ? heart(ent) : center(ent));
                if (d < r && (best == null || d < bestDist) && clear(from, ent)) {
                    best = ent;
                    bestDist = d;
                }
            }
        }
        return best;
    }

    /** ENT:Jabbed(now) */
    void jabbed(double now) {
        double t = now - getActStart();
        if (!lunged && t >= STRIKE_WINDUP) {
            lunged = true;
            Effects.at((ServerLevel) level(), pos, SoundEvents.PLAYER_ATTACK_SWEEP, 62, M.randInt(random, 70, 90), 0.4);
        }
        if (t < IMPACT_TIME) return;
        Entity hit = jabHit(pos, jabbing);
        release();
        if (hit == null) return;
        if (hit instanceof Corpse) {
            scavenge(hit);
            return;
        }
        Victims.setVictimOf(hit, (EvilCrawler) this);
        setVictim(hit);
        setAct(ACT_STRIKE);
        if (hit instanceof Player p) seize(p, now);
        else strike(hit);
    }

    /** ENT:Spit(models): coughs up the bones a moment later. */
    void spit(int count) {
        if (count <= 0) return;
        ServerLevel sl = (ServerLevel) level();
        EvilCrawlerMod.after(M.rand(random, SPIT_DELAY_LO, SPIT_DELAY_HI), () -> {
            if (isRemoved()) return;
            Vec3 p = pos, up = bodyUp;
            Effects.at(sl, p, SoundEvents.LLAMA_SPIT, 70, M.randInt(random, 80, 100), 0.8);
            for (int i = 0; i < count; i++) {
                Vec3 at = p.add(M.vectorRand(random).scale(4 * M.U));
                ItemEntity bone = new ItemEntity(sl, at.x, at.y, at.z, new ItemStack(Items.BONE));
                Vec3 v = M.norm(up.add(M.vectorRand(random).scale(0.6))).scale(M.rand(random, SPIT_SPEED_LO, SPIT_SPEED_HI) * M.U);
                bone.setDeltaMovement(v.scale(1 / 20.0));
                bone.setPickUpDelay(10);
                sl.addFreshEntity(bone);
                SPAT.add(bone);
                SPAT.removeIf(Entity::isRemoved);
                if (SPAT.size() > MAX_BONES) SPAT.remove(0).discard();
            }
        });
    }

    /** ENT:Feed(corpse, now): the feeders bite, stab, rip and swallow. */
    void feed(Corpse corpse, double now) {
        double t = now - getActStart() - PULL_TIME;
        if (t < 0) return;
        int seed = getSeed();
        boolean whole = Settings.on("integrate");
        if (biteStage == null || bitePart == null) {
            biteStage = new int[FEEDERS + 1];
            bitePart = new int[FEEDERS + 1];
            java.util.Arrays.fill(biteStage, Integer.MIN_VALUE);
        }
        for (int k = 1; k <= FEEDERS; k++) {
            double[] nu = biteCycle(k, t);
            long n = (long) nu[0];
            double u = nu[1];
            int stage = (int) (n * 3 + (u < BITE_IN ? 0 : u < BITE_RIP ? 1 : 2));
            int last = biteStage[k];
            biteStage[k] = stage;
            int s3 = Math.floorMod(stage, 3);
            if (last != Integer.MIN_VALUE && stage != last && s3 != 0) {
                if (s3 == 1) bitePart[k] = corpse.currentPart();
                int part = bitePart[k];
                String bone = biteBone(seed, k, n, part);
                Vec3 at = corpse.isHumanoid() ? corpse.bone(bone) : corpse.middle();
                if (s3 == 1) {
                    if (whole) knead(corpse);
                    else stab(corpse, at);
                    Victims.pierced(corpse, now);
                } else {
                    if (whole) suck(corpse, at);
                    else rip(corpse, at);
                    if (part != 0 && part == corpse.currentPart()) {
                        corpse.rips++;
                        if (corpse.rips >= Math.max(2, (int) Math.ceil(PARTS[part - 1].rips / wits()))) {
                            corpse.rips = 0;
                            consume(corpse, part, now);
                        }
                    }
                }
                if (corpse.isRemoved()) return;
            }
        }
    }

    /** ENT:PonderAct(now): thinking while it's busy with someone. */
    @Override
    void ponderAct(double now) {
        int act = getAct();
        if (!awake()) {
            goal = null;
            return;
        }
        if (jabbing != null) {
            goal = null;
            return;
        }
        if (mercy()) {
            goal = null;
            return;
        }
        Entity victim = getVictim();
        if (act != ACT_STUN && (victim == null || victim.isRemoved())) {
            release();
            return;
        }
        if (act == ACT_STRIKE) {
            goal = victim.position();
            pace = 1;
        } else if (act == ACT_GRAPPLE || act == ACT_SEAR) {
            goal = null;
        } else if (act == ACT_STUN) {
            goal = null;
            if (now >= stunUntil) release();
        } else if (act == ACT_DRAG) {
            goal = lair;
            boolean there = reached(lair) || now > actDeadline;
            if (there && Victims.fighting(victim)) {
                goal = null;
                if (disturbed()) startDrag(now);
            } else if (there) {
                setAct(ACT_FEED);
                setActStart(now);
                setState("feed");
                feedUntil = now + PULL_TIME + FEED_CAP;
                if (victim instanceof Corpse c && c.currentPart() == 0) feedUntil = now + PULL_TIME + TORSO_TIME;
            }
        } else if (act == ACT_FEED) {
            goal = null;
            Corpse corpse = victim instanceof Corpse c ? c : null;
            boolean shared = corpse != null && corpse.shared();
            if (!devoured && !shared && piloted() == null && disturbed()) {
                startDrag(now);
            } else if (now > feedUntil) {
                if (corpse != null && Victims.alive(corpse)) Victims.kill(corpse, this, now);
                if (corpse != null && !devoured && corpse.partless()) gulp(corpse);
                if (devoured && !shared && corpse != null) {
                    if (corpse.playerId != null) board(level().getPlayerByUUID(corpse.playerId));
                    corpse.discard();
                }
                sate(now);
                release();
            }
        }
    }

    /** ENT:UpdateAct(now): every step of an attack. */
    void updateAct(double now) {
        int act = getAct();
        if (act == ACT_OUT && now >= outUntil) wake(now);
        if (act == ACT_NONE || act == ACT_STUN || !awake()) return;
        if (jabbing != null) {
            jabbed(now);
            return;
        }
        Entity victim = getVictim();
        if (victim == null || victim.isRemoved()) {
            release();
            return;
        }
        if (mercy()) return;

        if (act == ACT_STRIKE) {
            if (!(victim instanceof LivingEntity) || !living(victim)) {
                release();
                return;
            }
            double t = now - getActStart();
            if (!lunged && t >= STRIKE_WINDUP) {
                lunged = true;
                Effects.at((ServerLevel) level(), pos, SoundEvents.PLAYER_ATTACK_SWEEP, 75, M.randInt(random, 60, 75), 1);
            }
            if (t >= IMPACT_TIME) {
                Vec3 c = center(victim);
                double reach = MISS_REACH * scale * (1 + KNOW_REACH * knows("dodge"));
                if (c.distanceTo(pos) / M.U >= reach || !reachable(victim)) {
                    if (victim instanceof Player p) SOULS.watch(p, "dodge", now);
                    release();
                } else if (victim instanceof Player p) {
                    seize(p, now);
                } else {
                    strike(victim);
                }
            }
        } else if (act == ACT_GRAPPLE) {
            if (victim instanceof Player p) grapple(p, now);
            else release();
        } else if (act == ACT_SEAR) {
            if (now - getActStart() >= SEAR_TIME) incinerate(victim);
        } else if (victim instanceof Corpse corpse) {
            holdCorpse(corpse, holdPoint(now, frameTime), 8, 1);
            if (getAct() == ACT_FEED && getVictim() == corpse) feed(corpse, now);
        } else {
            release();
        }
    }

    /** Release without the caller needing the class. */
    public void releaseNow() {
        release();
    }
}
