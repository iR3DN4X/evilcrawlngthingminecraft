package com.ir3dn4x.evilcrawler.entity;

import com.ir3dn4x.evilcrawler.Hearing;
import com.ir3dn4x.evilcrawler.M;
import com.ir3dn4x.evilcrawler.Marks;
import com.ir3dn4x.evilcrawler.Presence;
import com.ir3dn4x.evilcrawler.Scent;
import com.ir3dn4x.evilcrawler.Settings;
import com.ir3dn4x.evilcrawler.Souls;
import com.ir3dn4x.evilcrawler.Trace;
import com.ir3dn4x.evilcrawler.Victims;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/** sv_brain.lua: how the crawler senses, decides and steers. */
public abstract class CrawlerBrain extends CrawlerBody {
    protected CrawlerBrain(EntityType<? extends Mob> type, Level level) {
        super(type, level);
    }

    static final Souls SOULS = Souls.CRAWLER;

    static final double THINK_INTERVAL = 0.25, QUICK_INTERVAL = 0.1, SNAP = 22;
    static final double SNAGGED_LO = 120, SNAGGED_HI = 400;
    static final double SNIFF_RADIUS = 400, SCENT_THRESHOLD = 0.12, TOUCH_RANGE = 220, TREMOR_RANGE = 1000, TREMOR_SPEED = 150;
    static final double SIGHT_CLEAR = 500, SIGHT_STILL = 0.2, SIGHT_RUN = 400, SIGHT_CROUCH = 0.5, SIGHT_LIT = 2, FIRED_TIME = 1;
    static final double SIGHT_GAIN = 3, SIGHT_FADE = 0.25, NOTICE = 0.35, LEAD = 0.6, REACHED = 72, SKIP_AHEAD = 260;
    static final double RETRACE_TIME = 4;
    static final int RETRACE_BACK = 30;
    static final double LIFT = 16, SEARCH_TIME = 8, SEARCH_SPREAD = 300, HUNT_MEMORY = 4, LOST_MEMORY = 20, LOST_PULL = 3;
    static final double STUCK_TIME = 2.5, OVER_VEER = 0.5, VEER_SPREAD = 0.6, LEAP_RANGE = 800, LEAP_SPEED = 600;
    static final double[] LEAP_ARCS = { 1, 1.5 };
    static final double LEAP_GAP = 3, LEAP_MISS = 150, POUNCE_REACH = 450, TIP_GAP = 45, TIP_FUZZ = 700;
    static final double HUNGRY_PULL = 2, DEATH_PULL = 4, SNIFF_TIME = 5, FEAR_PULL = 1.5, GRUDGE_PULL = 2.5, GRUDGE_HOLD = 8;
    static final double GRUDGE_OUTWEIGH = 2, RAGE_BALK = 4, BALK_STEP = 48, BALK_NEAR = 220, FLEE_TIME = 8, FLEE_MIN = 3;
    static final double HIDE_SPREAD_LO = 2.0 / 3, HIDE_SPREAD_HI = 4.0 / 3, HIDE_SIGHT = 1500, HIDE_CEILING = 3, SEEN_RESET = 1;
    static final double ANGER_MAX = 3, ANGER_FADE = 180, ANGER_PACE = 0.15, KNOW_PACE = 0.15;
    static final double RAGE_WINDOW = 30, RAGE_REACH = 110, OUT_SPREAD_LO = 0.8, OUT_SPREAD_HI = 1.2, RISE_TIME = 1.2, TIRED_SLOW = 0.5;
    static final double BASH_GAP = 2, LISTEN_TIME = 12, MUFFLE = 0.5;
    /** A tamed crawler sets off after its owner past FOLLOW_FAR and settles inside FOLLOW_NEAR (units); it hurries the further behind it is. */
    static final double FOLLOW_FAR = 360, FOLLOW_NEAR = 180, FOLLOW_PACE_LO = 0.25, FOLLOW_PACE_HI = 0.9, FOLLOW_HURRY = 900;
    /** A ridden crawler heads for a point this many body heights ahead along its surface. */
    static final double RIDE_AHEAD = 4;
    static final double VISIT_CELL = 512, VISIT_FORGET = 120;
    static final int HEADINGS = 6;
    static final double TEAR_STALL = 0.75, TEAR_LAPSE = 2, TEAR_GAP = 0.5, TEAR_TIME_LO = 1.5, TEAR_TIME_HI = 5, TEAR_MASS = 400;
    static final double TEAR_PASS = 6, WALL_RANGE = 400, SEEK_STEP = 24;
    static final int SEEK_STEPS = 24;
    static final double[] GAP_LEVELS = { 1, 0.5, 0.25 };
    static final double ROUTE_GAP = 1, WAY_TIME = 5, SKIRT_TIME = 15, SKIRT_MIN = 96, STUCK_BACK = 1;
    static final double THROW_GAP_LO = 2.5, THROW_GAP_HI = 5, THROW_REACH = 140, THROW_RANGE_LO = 160, THROW_RANGE_HI = 1400;
    static final double THROW_MASS = 150, THROW_SPEED = 1300;
    static final double SCATTER_RANGE = 3000, PRESENCE_REACH = 400;

    /** RHYTHM: how hard it moves in each state, and its fits of going and stopping. */
    record Rhythm(double pace, double[] go, double[] stop, double[] freeze) {}

    static final Map<String, Rhythm> RHYTHM = new HashMap<>();
    static final Map<String, Integer> MOOD_OF = new HashMap<>();

    static {
        RHYTHM.put("roam", new Rhythm(0.09, new double[] { 3, 8 }, new double[] { 1, 4 }, null));
        RHYTHM.put("search", new Rhythm(0.55, new double[] { 0.3, 0.8 }, new double[] { 0.5, 1.6 }, null));
        RHYTHM.put("listen", new Rhythm(0.8, new double[] { 0.4, 1.1 }, new double[] { 0.2, 0.8 }, new double[] { 0.4, 0.9 }));
        RHYTHM.put("scavenge", new Rhythm(1.2, new double[] { 0.6, 1.5 }, new double[] { 0.08, 0.3 }, null));
        RHYTHM.put("track", new Rhythm(0.7, new double[] { 0.4, 1.1 }, new double[] { 0.3, 1.2 }, null));
        RHYTHM.put("hunt", new Rhythm(1, new double[] { 0.6, 1.5 }, new double[] { 0.08, 0.3 }, new double[] { 0.3, 0.7 }));
        RHYTHM.put("chase", new Rhythm(1, new double[] { 0.6, 1.5 }, new double[] { 0.08, 0.3 }, null));
        RHYTHM.put("strike", new Rhythm(0, null, null, null));
        RHYTHM.put("drag", new Rhythm(1.15, null, null, null));
        RHYTHM.put("feed", new Rhythm(0, null, null, null));
        RHYTHM.put("flee", new Rhythm(1.2, null, null, null));
        RHYTHM.put("hide", new Rhythm(0, null, null, null));
        RHYTHM.put("grapple", new Rhythm(0, null, null, null));
        RHYTHM.put("stunned", new Rhythm(0, null, null, null));
        RHYTHM.put("watch", new Rhythm(0, null, null, null));
        RHYTHM.put("rage", new Rhythm(1.3, null, null, null));
        RHYTHM.put("out", new Rhythm(0, null, null, null));
        RHYTHM.put("dead", new Rhythm(0, null, null, null));
        RHYTHM.put("follow", new Rhythm(FOLLOW_PACE_LO, null, null, null));
        String[] names = { "roam", "search", "listen", "scavenge", "track", "chase", "hunt", "strike", "drag", "feed", "flee", "hide",
            "grapple", "stunned", "watch", "rage", "out", "dead", "follow" };
        int[] moods = { 0, 1, 1, 1, 1, 2, 2, 2, 2, 1, 2, 0, 2, 0, 2, 2, 0, 0, 0 };
        for (int i = 0; i < names.length; i++) MOOD_OF.put(names[i], moods[i]);
    }

    static boolean chasing(String s) {
        return "search".equals(s) || "listen".equals(s) || "track".equals(s) || "chase".equals(s) || "hunt".equals(s);
    }

    static boolean trailing(String s) {
        return "track".equals(s) || "chase".equals(s);
    }

    // ---- brain state ----
    public String state;
    double pace;
    boolean still;
    double fitUntil;
    double overSince = Double.NaN;
    Vec3 goal, lastKnown, heading, breach, detour;
    List<Vec3> way;
    Vec3 wayGoal;
    double wayUntil, nextRoute, nextThought, nextVeer, breachUntil, detourUntil = Double.NaN, riseUntil;
    Scent.Node trail, retrace, footing, sniffNode, taunt;
    Hearing.Noise noise;
    double loud, footAt, progressTime = Double.NaN, sniffedAt, searchUntil, heardAt = Double.NaN;
    final Map<Entity, Double> awareness = new WeakHashMap<>();
    final Map<Entity, Boolean> spotted = new WeakHashMap<>();
    Map<Entity, Boolean> inView = new WeakHashMap<>();
    double lastLook = Double.NaN;
    Entity grudge, hunted, closing;
    double grudgeAt = Double.NEGATIVE_INFINITY, sensedAt = Double.NEGATIVE_INFINITY, closestIn, closedAt;
    Map<Scent.Trail, Double> spent;
    final Map<String, Double> visited = new LinkedHashMap<>();
    Vec3 progressGoal;
    double bestDist;
    int skirtSide;
    Vec3 skirtGoal;
    double skirtSince;
    Trace.Hit tearing;
    BlockPos tearingPos;
    double tearAt, tearStart, tearNeed, nextRend;
    double nextLeap;
    Vec3 leapFrom, leapTo;
    double nextTip = Double.NaN;
    double tired, anger, calmAt;
    double blows, blowAt = Double.NEGATIVE_INFINITY, stings, stungAt = Double.NEGATIVE_INFINITY, fled;
    List<double[]> hits;
    double outUntil, nextPain;
    Vec3 fleeFrom;
    double fledAt, fleeUntil, restNeed, hideUntil, rest, restAt, seenSince = Double.NaN;
    boolean slunk;
    final Map<Entity, Double> balked = new WeakHashMap<>();
    double nextHurl;
    Vec3 puppetAim;

    // ---- what the attacks and eggs provide (sv_attack.lua, sv_eggs.lua) ----
    abstract boolean isHungry();
    abstract boolean isEdible(Entity ent);
    abstract boolean wants(Player ply);
    abstract boolean wouldTake(Player ply);
    abstract boolean canAttack(Entity ent);
    abstract boolean reachable(Entity ent);
    abstract void startStrike(Entity ent);
    abstract void sear(Entity victim);
    abstract boolean isCarrion(Entity rag);
    abstract boolean shuns(Entity corpse, double now);
    abstract Entity carrion();
    abstract boolean scavenge(Entity corpse);
    abstract Vec3 approach(Entity corpse, double now);
    abstract double knows(String trick);
    abstract void release();
    abstract void murmur(double now);
    abstract void ponderAct(double now);
    abstract boolean eggSeek(double now);
    abstract Vec3 findLair(Vec3 threat);
    abstract void die();

    // ---- helpers for other entities ----
    static boolean creature(Entity e) {
        return Presence.creature(e);
    }

    static boolean living(Entity e) {
        return e instanceof LivingEntity le && le.isAlive() && le.getHealth() > 0;
    }

    /** Perceivable(ent) */
    static boolean perceivable(Entity ent) {
        if (ent == null || ent.isRemoved()) return false;
        if (creature(ent)) return living(ent) && !Victims.isVictim(ent);
        if (ent instanceof Player p) return p.isAlive() && !Victims.isVictim(p) && !p.isSpectator();
        return false;
    }

    /** Mover(ent): what's carrying them about. */
    static Entity mover(Entity ent) {
        if (!(ent instanceof Player)) return ent;
        Entity v = ent.getVehicle();
        return v != null ? v : ent;
    }

    static Vec3 center(Entity e) {
        if (e instanceof CrawlerBody c) return c.bodyPos();
        return e.getBoundingBox().getCenter();
    }

    static Vec3 nearestPoint(Entity e, Vec3 p) {
        AABB b = e.getBoundingBox();
        return new Vec3(M.clamp(p.x, b.minX, b.maxX), M.clamp(p.y, b.minY, b.maxY), M.clamp(p.z, b.minZ, b.maxZ));
    }

    /** How fast it is going, in units per second (players are measured on the server each tick). */
    double speedOf(Entity ent) {
        if (creature(ent)) return Scent.of((ServerLevel) level()).speedOf(ent);
        return velocityOf(mover(ent)).length() / M.U;
    }

    static Vec3 velocityOf(Entity e) {
        Marks.Mark m = Marks.peek(e);
        if (m != null && m.velocity != null) return m.velocity;
        return e.getDeltaMovement().scale(20);
    }

    public static boolean ignoresPlayers() {
        return Settings.get("attack_players") == 0;
    }

    /** ENT:Clear(from, ent, to, mask) */
    boolean clear(Vec3 from, Entity ent, Vec3 to, Trace.Mask mask) {
        Trace.Hit tr = trace(from, to != null ? to : center(ent), mask);
        return !tr.hit;
    }

    boolean clear(Vec3 from, Entity ent) {
        return clear(from, ent, null, Trace.Mask.SOLID);
    }

    /** ENT:SurfaceDistance(point), units */
    double surfaceDistance(Vec3 point) {
        Vec3 to = point.subtract(pos);
        return to.subtract(bodyUp.scale(to.dot(bodyUp))).length() / M.U;
    }

    /** ENT:Reached(point) */
    boolean reached(Vec3 point) {
        return point != null && surfaceDistance(point) < REACHED && pos.distanceTo(point) / M.U < REACHED + bodyHeight;
    }

    /** ENT:Feels(ent, pos) -> distance (units), or -1 */
    double feels(Entity ent, Vec3 p) {
        if (!perceivable(ent) || (ent instanceof Player ply && !wants(ply))) return -1;
        Vec3 c = center(ent);
        double d = c.distanceTo(p) / M.U;
        if (Boolean.TRUE.equals(spotted.get(ent)) && Boolean.TRUE.equals(inView.get(ent))) return d;
        Entity body = mover(ent);
        boolean cr = creature(ent);
        double speed = speedOf(ent);
        boolean tremor = d < TREMOR_RANGE && (cr || body != ent || ent.onGround()) && speed > TREMOR_SPEED;
        if ((d < TOUCH_RANGE * scale || tremor) && clear(p, ent)) return d;
        return -1;
    }

    static boolean lit(Player p) {
        for (ItemStack s : new ItemStack[] { p.getMainHandItem(), p.getOffhandItem() }) {
            if (s.getItem() instanceof BlockItem bi && bi.getBlock().defaultBlockState().getLightEmission() > 0) return true;
        }
        return p.hasEffect(net.minecraft.world.effect.MobEffects.GLOWING);
    }

    /** ENT:Visibility(ent, pos, now) */
    double visibility(Entity ent, Vec3 p, double now) {
        if (!perceivable(ent) || (ent instanceof Player ply && !wants(ply))) return 0;
        double range = Settings.get("sight_range") * wits();
        Vec3 c = center(ent);
        double d = c.distanceTo(p) / M.U;
        if (d >= range) return 0;
        if (!clear(p, ent, ent.getEyePosition(), Trace.Mask.OPAQUE) && !clear(p, ent, c, Trace.Mask.OPAQUE)) return 0;
        double speed = speedOf(ent);
        double v = M.lerp(Math.min(1, speed / SIGHT_RUN), SIGHT_STILL, 1);
        v *= Math.min(1, 1 - (d - SIGHT_CLEAR) / Math.max(1, range - SIGHT_CLEAR));
        if (ent instanceof Player ply) {
            if (ply.isCrouching()) v *= SIGHT_CROUCH;
            v *= ply.getVisibilityPercent(this);
        }
        Marks.Mark m = Marks.peek(ent);
        if ((ent instanceof Player ply && lit(ply)) || (m != null && now - m.firedAt < FIRED_TIME)) v *= SIGHT_LIT;
        return v;
    }

    List<Mob> npcsNear(double rangeUnits) {
        List<Mob> out = new ArrayList<>();
        double r = rangeUnits * M.U;
        for (Mob npc : Scent.of((ServerLevel) level()).npcs) {
            if (npc != null && !npc.isRemoved() && npc.position().distanceToSqr(pos) < r * r) out.add(npc);
        }
        return out;
    }

    /** ENT:Look(now): builds up awareness of what it can see. */
    void look(double now) {
        Vec3 p = pos;
        double dt = Double.isNaN(lastLook) ? 0 : Math.min(now - lastLook, THINK_INTERVAL * 2);
        lastLook = now;
        inView = new WeakHashMap<>();
        Map<Entity, Double> seen = new HashMap<>();
        for (Player ply : level().players()) lookAt(ply, p, now, seen);
        if (isHungry()) {
            for (Mob npc : npcsNear(Settings.get("sight_range") * wits())) {
                if (isEdible(npc)) lookAt(npc, p, now, seen);
            }
        }
        for (Entity ent : awareness.keySet().toArray(new Entity[0])) {
            double sure = awareness.getOrDefault(ent, 0.0);
            double v = seen.getOrDefault(ent, 0.0);
            sure = M.clamp(sure + (v * SIGHT_GAIN - SIGHT_FADE) * dt, 0, 1);
            if (Boolean.TRUE.equals(spotted.get(ent)) && v > 0) sure = 1;
            if (sure >= 1) spotted.put(ent, true);
            else if (sure < NOTICE) spotted.remove(ent);
            if (sure <= 0 || ent.isRemoved()) {
                awareness.remove(ent);
                spotted.remove(ent);
            } else {
                awareness.put(ent, sure);
            }
        }
        if (grudge != null && Boolean.TRUE.equals(inView.get(grudge))) grudgeAt = now;
    }

    private void lookAt(Entity ent, Vec3 p, double now, Map<Entity, Double> seen) {
        double v = visibility(ent, p, now);
        if (v <= 0) return;
        seen.put(ent, v);
        inView.put(ent, true);
        awareness.putIfAbsent(ent, 0.0);
    }

    /** ENT:Glimpse(): something it has noticed but not made out yet. */
    Entity glimpse() {
        Entity best = null;
        double bestSure = 0;
        for (Entity ent : inView.keySet()) {
            double sure = awareness.getOrDefault(ent, 0.0);
            if (sure >= NOTICE && !Boolean.TRUE.equals(spotted.get(ent)) && (best == null || sure > bestSure)) {
                best = ent;
                bestSure = sure;
            }
        }
        return best;
    }

    /** ENT:Lead(ent): where a player is heading. */
    Vec3 lead(Entity ent) {
        if (!(ent instanceof Player)) return ent.position();
        Vec3 from = ent.position().add(0, 32 * M.U, 0);
        Trace.Hit tr = trace(from, from.add(velocityOf(mover(ent)).scale(LEAD)));
        return tr.pos.add(tr.normal.scale(16 * M.U)).subtract(0, 32 * M.U, 0);
    }

    /** ENT:Sense(): the meal or person it can feel nearest. */
    Entity sense() {
        Vec3 p = pos;
        double now = this.now;
        Entity meal = null, person = null;
        double mealDist = 0, personDist = 0;
        if (isHungry()) {
            for (Mob npc : npcsNear(Math.max(TREMOR_RANGE, TOUCH_RANGE * scale) + 64)) {
                if (isEdible(npc) && !balks(npc, now)) {
                    double d = feels(npc, p);
                    if (d >= 0 && (meal == null || d < mealDist)) {
                        meal = npc;
                        mealDist = d;
                    }
                }
            }
            // the ones it has seen but which are further than it can feel
            for (Entity ent : spotted.keySet()) {
                if (ent instanceof Mob npc && isEdible(npc) && !balks(npc, now)) {
                    double d = feels(npc, p);
                    if (d >= 0 && (meal == null || d < mealDist)) {
                        meal = npc;
                        mealDist = d;
                    }
                }
            }
        }
        if (meal != null) return meal;
        for (Player ply : level().players()) {
            if (!balks(ply, now)) {
                double d = feels(ply, p);
                if (d >= 0 && (person == null || d < personDist)) {
                    person = ply;
                    personDist = d;
                }
            }
        }
        return person;
    }

    /** ENT:Appeal(node, now): how much it wants to follow this node. */
    double appeal(Scent.Node node, double now) {
        Scent.Trail tr = node.trail;
        Entity owner = tr.owner;
        Double sp = spent == null ? null : spent.get(tr);
        if (sp != null && node.time <= sp) return 0;
        if (tr.death) {
            if (Settings.get("eat_corpses") == 0 || !isHungry() || (owner != null && (!isCarrion(owner) || shuns(owner, now)))) return 0;
            return Scent.intensity(node, now) * DEATH_PULL;
        }
        if (owner == null || owner.isRemoved() || balks(owner, now)) return 0;
        double w = 1;
        if (node.npc) {
            if (!(isHungry() && isEdible(owner))) return 0;
            w = HUNGRY_PULL;
        } else if (!(owner instanceof Player ply) || !wouldTake(ply)) {
            return 0;
        }
        if (node.fear) w *= FEAR_PULL;
        if (owner == grudge) w *= GRUDGE_PULL;
        if (owner == hunted && now - sensedAt < LOST_MEMORY) w *= LOST_PULL;
        return Scent.intensity(node, now) * w;
    }

    /** ENT:Spend(node): done with this trail up to here. */
    void spend(Scent.Node node) {
        if (spent == null) spent = new WeakHashMap<>();
        List<Scent.Trail> cloud = node.trail.cloud != null ? node.trail.cloud : List.of(node.trail);
        for (Scent.Trail t : cloud) spent.put(t, Math.max(spent.getOrDefault(t, node.time), node.time));
    }

    /** ENT:Smells(node) */
    boolean smells(Scent.Node node) {
        return !trace(pos, node.pos.add(0, LIFT * M.U, 0)).hit;
    }

    /** ENT:FollowTrail(node) */
    Scent.Node followTrail(Scent.Node node) {
        Vec3 p = pos;
        while (node.next != null && !node.next.dead) {
            if (reached(node.pos) || (retrace == null && node.next.pos.distanceTo(p) / M.U < SKIP_AHEAD && smells(node.next))) {
                node = node.next;
            } else {
                break;
            }
        }
        return node;
    }

    /** ENT:Tread(node, now) */
    void tread(Scent.Node node, double now) {
        if (footing != null && footing.trail != node.trail) {
            footing = null;
            footAt = now;
        }
        Scent.Node foot = footing, n = node;
        for (int i = 0; i < 8; i++) {
            if (n == null || (foot != null && n.time <= foot.time)) return;
            if (reached(n.pos)) {
                footing = n;
                footAt = now;
                progressTime = now;
                return;
            }
            n = n.prev;
        }
    }

    /** ENT:Backtrack(node) */
    Scent.Node backtrack(Scent.Node node) {
        if (footing != null) return footing;
        Vec3 p = pos;
        Scent.Node best = null;
        double bestDist = Double.POSITIVE_INFINITY;
        Scent.Node n = node.prev;
        for (int i = 0; i < RETRACE_BACK; i++) {
            if (n == null) break;
            double d = n.pos.distanceTo(p);
            if (d < bestDist && smells(n)) {
                best = n;
                bestDist = d;
            }
            n = n.prev;
        }
        return best;
    }

    /** ENT:Pickup(ent, at): the bit of their trail nearest where they were last seen. */
    Scent.Node pickup(Entity ent, Vec3 at) {
        if (ent == null || at == null) return null;
        Scent.Trail tr = Scent.of((ServerLevel) level()).active.get(ent);
        Scent.Node n = tr != null ? tr.last : null, best = null;
        double bestDist = SNIFF_RADIUS * M.U;
        while (n != null) {
            double d = n.pos.distanceTo(at);
            if (d < bestDist) {
                best = n;
                bestDist = d;
            }
            n = n.prev;
        }
        return best;
    }

    /** ENT:Around(center, spread): a random spot on its surface near center. spread in units. */
    Vec3 around(Vec3 c, double spread) {
        Vec3 offset = M.vectorRand(random).scale(spread * M.U);
        return c.add(offset).subtract(bodyUp.scale(offset.dot(bodyUp)));
    }

    /** ENT:SetState(state) */
    void setState(String s) {
        Rhythm r = RHYTHM.get(s);
        if (!s.equals(state)) {
            double[] first = r.freeze != null ? r.freeze : r.go;
            still = r.freeze != null;
            fitUntil = first != null ? now + M.rand(random, first[0], first[1]) : 0;
            overSince = Double.NaN;
        }
        state = s;
        pace = r.pace;
        setMood(MOOD_OF.get(s));
    }

    static String cell(Vec3 p) {
        double c = VISIT_CELL * M.U;
        return (long) Math.floor(p.x / c) + " " + (long) Math.floor(p.z / c) + " " + (long) Math.floor(p.y / c);
    }

    /** ENT:Ponder(): one thought. */
    void ponder() {
        double now = this.now;
        Vec3 p = pos;
        murmur(now);

        if (getAct() != ACT_NONE) {
            ponderAct(now);
            return;
        }
        if (isTamed()) {
            follow(now);
            return;
        }
        if ("rage".equals(state) && rampage(now)) return;
        cool(now);
        if ("flee".equals(state) && lyingLow(now)) return;
        boolean puppet = Settings.on("puppet");
        Entity meal = !puppet ? carrion() : null;
        Scent.Node reek = meal == null && !puppet ? reeks(p, now) : null;
        boolean looked = false;
        Entity prey = null;
        if ((meal != null || reek != null) && !"hide".equals(state)) {
            look(now);
            looked = true;
            prey = sense();
            boolean huntedCreature = "hunt".equals(state) && hunted != null && !hunted.isRemoved() && creature(hunted) && now - sensedAt < HUNT_MEMORY;
            if ((prey != null && creature(prey)) || huntedCreature) {
                meal = null;
                reek = null;
            }
        }
        if (meal != null) {
            taunt = null;
            setPrey(null);
            if (scavenge(meal)) return;
            setState("scavenge");
            goal = approach(meal, now);
            return;
        }
        if (reek != null) {
            Scent.Node heart = reek.trail.last;
            if (!reached(heart.pos)) {
                taunt = null;
                setPrey(null);
                setState("scavenge");
                trail = reek;
                goal = approach(reek.trail.owner, now);
                return;
            }
            spend(heart);
        }
        if (lyingLow(now)) return;

        puppeting = puppet;
        if (puppeting) {
            goal = puppetGoal();
            pace = 0.4;
            for (Mob npc : npcsNear(TOUCH_RANGE * 4)) {
                if (canAttack(npc)) {
                    startStrike(npc);
                    return;
                }
            }
            return;
        }

        visited.put(cell(p), now);
        if (visited.size() > 4096) visited.entrySet().removeIf(e -> now - e.getValue() > VISIT_FORGET);

        if (!looked) {
            look(now);
            prey = sense();
        }
        // Looked for prey first: on its way to a nest a crawler still turns on whoever is standing in front of it.
        if (prey == null && eggSeek(now)) return;
        setPrey(prey);
        if (prey != null) {
            taunt = null;
            if (canAttack(prey)) {
                startStrike(prey);
                return;
            }
            if (center(prey).distanceTo(p) / M.U < BALK_NEAR * scale) {
                closes(prey, p, now);
            } else if (closing == prey) {
                closing = null;
            }
            setState("hunt");
            trail = null;
            goal = prey.position();
            lastKnown = lead(prey);
            hunted = prey;
            sensedAt = now;
            if (pounce(prey, now)) return;
            overhead(prey, now);
            return;
        }
        if ("hunt".equals(state)) {
            if (balks(hunted, now)) {
                setState("roam");
                goal = null;
            } else {
                if (now - sensedAt < HUNT_MEMORY && !reached(lastKnown)) {
                    goal = lastKnown;
                    return;
                }
                setState("search");
                goal = lastKnown;
                searchUntil = now + SEARCH_TIME;
                trail = pickup(hunted, lastKnown);
            }
        }

        Entity glimpse = glimpse();
        if (glimpse != null) {
            setPrey(glimpse);
            setState("watch");
            goal = null;
            lastKnown = glimpse.position();
            return;
        }
        if ("watch".equals(state)) {
            setState("search");
            goal = lastKnown;
            searchUntil = now + SEARCH_TIME;
        }

        Object[] heard = listen(now);
        if (heard != null) {
            Hearing.Noise n = (Hearing.Noise) heard[0];
            double l = (double) heard[1];
            double need = "listen".equals(state) ? loud * 0.5 : "chase".equals(state) ? 0.5 : "track".equals(state) ? 0.3 : 0;
            if (l >= need) {
                setState("listen");
                noise = n;
                loud = l;
                goal = n.pos;
                lastKnown = n.pos;
                trail = null;
                pace = RHYTHM.get("listen").pace * M.lerp(l, 0.6, 1.2);
            }
        }
        if ("listen".equals(state)) {
            if (!reached(goal) && now - noise.time < LISTEN_TIME) return;
            setState("search");
            searchUntil = now + SEARCH_TIME;
            taunt = toNode(noise);
        }

        if (spent == null) spent = new WeakHashMap<>();
        if (!trailing(state)) {
            footing = null;
            footAt = now;
            retrace = null;
        }
        Scent.Node node = trail;
        if (node != null && (node.dead || appeal(node, now) < SCENT_THRESHOLD * 0.5)) {
            node = null;
            retrace = null;
        }
        if (retrace == null) {
            double[] strength = new double[1];
            Scent.Node whiff = Scent.of((ServerLevel) level()).strongest(p, SNIFF_RADIUS, now, this::appeal, this::smells, strength);
            boolean behind = node != null && whiff != null && whiff.trail == node.trail && whiff.time < node.time;
            if (whiff != null && strength[0] >= SCENT_THRESHOLD && !behind && (node == null || strength[0] > appeal(node, now) * 1.5)) {
                node = whiff;
            }
        }

        if (node != null) {
            node = followTrail(node);
            tread(node, now);
            if (retrace != null && footing != null && footing.time >= retrace.time) retrace = null;
        }
        if (node != null && now - footAt > RETRACE_TIME && !reached(node.pos)) {
            Scent.Node back = retrace == null ? backtrack(node) : null;
            if (back != null && back != node) {
                retrace = node;
                node = back;
                footAt = now;
            } else {
                spent.put(node.trail, node.trail.last.time);
                retrace = null;
                node = null;
            }
        }
        if (node != null) {
            if (sniffNode != node) {
                sniffNode = node.next == null && reached(node.pos) ? node : null;
                sniffedAt = now;
            } else if (now - sniffedAt > SNIFF_TIME) {
                spend(node);
                node = null;
            }
        }
        if (node != null) {
            trail = node;
            taunt = null;
            if (node.trail.death) {
                setState("scavenge");
            } else if (node.trail.owner == hunted && now - sensedAt < LOST_MEMORY) {
                setState("chase");
            } else {
                setState("track");
                pace = RHYTHM.get("track").pace * M.lerp(Math.min(1, Scent.intensity(node, now)), 0.6, 1);
            }
            if (node.next != null || !reached(node.pos)) {
                goal = node.pos;
            } else if (goal == null || reached(goal) || goal.distanceTo(node.pos) / M.U > 200) {
                goal = around(node.pos, 150);
            }
            return;
        }
        trail = null;

        if (breach != null && now < breachUntil && !reached(breach)) {
            goal = breach;
            return;
        }
        breach = null;

        if ("search".equals(state) && now < searchUntil) {
            if (reached(goal)) goal = around(lastKnown != null ? lastKnown : p, SEARCH_SPREAD);
            return;
        }
        if (tipped(now)) return;

        if (taunt != null) {
            Entity by = taunt.trail != null ? taunt.trail.owner : null;
            enrage(by instanceof Player ? by : null, now);
            taunt = null;
        }
        if (!"roam".equals(state) || now > nextVeer) {
            heading = freshHeading(p, now);
            nextVeer = now + M.rand(random, 4, 9);
        }
        Entity fled = hunted;
        if ("search".equals(state) && fled instanceof Player ply && ply.isAlive() && now - sensedAt < LOST_MEMORY) {
            SOULS.watch(ply, "outrun", now);
        }
        setState("roam");
        goal = p.add(heading.scale(1000 * M.U));
    }

    /** A heard noise, remembered as a one-node "trail" for the taunt. */
    private static Scent.Node toNode(Hearing.Noise n) {
        Scent.Node node = new Scent.Node();
        node.pos = n.pos;
        node.time = n.time;
        Scent.Trail t = new Scent.Trail();
        t.owner = n.source;
        node.trail = t;
        return node;
    }

    /** ENT:Reeks(pos, now) */
    Scent.Node reeks(Vec3 p, double now) {
        if (spent == null) spent = new WeakHashMap<>();
        double[] strength = new double[1];
        Scent.Node whiff = Scent.of((ServerLevel) level()).strongest(p, SNIFF_RADIUS, now,
            (n, t) -> n.trail.death && n.trail.owner != null ? appeal(n, t) : 0.0, this::smells, strength);
        return strength[0] >= SCENT_THRESHOLD ? whiff : null;
    }

    /** ENT:FreshHeading(pos, now): somewhere it hasn't been lately. */
    Vec3 freshHeading(Vec3 p, double now) {
        Vec3 best = null;
        double bestAge = 0;
        for (int i = 0; i < HEADINGS; i++) {
            Vec3 dir = M.norm(M.vectorRand(random));
            Double seen = visited.get(cell(p.add(dir.scale(800 * M.U))));
            double age = seen != null ? now - seen : VISIT_FORGET;
            if (best == null || age > bestAge) {
                best = dir;
                bestAge = age;
            }
        }
        return best;
    }

    /** ENT:Heeds(source) */
    boolean heeds(Entity source) {
        if (source == null || source.isRemoved()) return true;
        if (source instanceof net.minecraft.world.entity.projectile.Projectile pr && pr.getOwner() != null) source = pr.getOwner();
        if (source instanceof Player ply) return perceivable(ply) && wants(ply);
        if (creature(source)) return isHungry() && isEdible(source);
        return true;
    }

    /** ENT:Listen(now) -> {noise, loudness} or null */
    Object[] listen(double now) {
        double since = Double.isNaN(heardAt) ? now : heardAt;
        heardAt = now;
        double mult = Settings.get("hearing") * wits();
        if (mult <= 0) return null;
        Vec3 p = pos;
        Hearing.Noise best = null;
        double bestLoud = 0;
        for (Hearing.Noise n : Hearing.recent((ServerLevel) level(), now)) {
            if (n.time > since && heeds(n.source)) {
                double range = n.range * mult;
                double d = n.pos.distanceTo(p) / M.U;
                if (d < range && trace(p, n.pos.add(0, LIFT * M.U, 0)).hit) range *= MUFFLE;
                double l = 1 - d / range;
                if (l > 0 && (best == null || l > bestLoud)) {
                    best = n;
                    bestLoud = l;
                }
            }
        }
        return best == null ? null : new Object[] { best, bestLoud };
    }

    /** ENT:CheckProgress(now): notices when it is stuck and tries something else. */
    void checkProgress(double now) {
        Vec3 g = way != null && !way.isEmpty() ? way.get(0) : goal;
        if (g == null) return;
        if (progressGoal == null || progressGoal.distanceTo(g) / M.U > 100) {
            progressGoal = g;
            bestDist = Double.POSITIVE_INFINITY;
            progressTime = now;
        }
        if (still) {
            progressTime = now;
            return;
        }
        double d = surfaceDistance(g);
        if (d < bestDist - 16 || reached(g)) {
            bestDist = d;
            progressTime = now;
        } else if (now - progressTime > STUCK_TIME && !(tearing != null && now - tearAt < TEAR_LAPSE)) {
            bestDist = d;
            progressTime = now;
            way = null;
            if (skirtSide != 0) skirtSide = 3 - skirtSide;
            nextRoute = now + STUCK_BACK;
            unstick(g, now, STUCK_BACK, g);
        }
    }

    /** ENT:Opening(p, into, up): a way through the wall at p. */
    boolean opening(Vec3 p, Vec3 into, Vec3 up) {
        double h = bodyHeight;
        boolean squeeze = Settings.on("squeeze");
        boolean doors = Settings.on("open_doors");
        for (int i = 0; i < GAP_LEVELS.length; i++) {
            if (i > 0 && !squeeze) break;
            Vec3 from = p.subtract(up.scale(h * (1 - GAP_LEVELS[i]) * M.U));
            Trace.Hit tr = trace(from, from.add(into.scale(h * 3 * M.U)));
            if (!tr.hit || (doors && tr.isDoor())) return true;
        }
        return false;
    }

    /** ENT:Route(now): a way round the wall between it and the goal. */
    void route(double now) {
        Vec3 g = goal;
        if (way != null) {
            if (g == null || now > wayUntil || wayGoal.distanceTo(g) / M.U > 300) {
                way = null;
            } else if (reached(way.get(0))) {
                way.remove(0);
                if (way.isEmpty()) way = null;
            }
            if (way != null) return;
        }
        if (g == null || puppeting || now < nextRoute || bodyUp.y < 0.7 || isSwimmingNow()) return;
        nextRoute = now + ROUTE_GAP;

        Vec3 p = pos, up = bodyUp;
        double h = bodyHeight;
        Vec3 to = g.subtract(p);
        if (Math.abs(to.dot(up)) / M.U > h * 2) return;
        to = to.subtract(up.scale(to.dot(up)));
        double dist = to.length() / M.U;
        if (dist < h * 2) return;
        Trace.Hit tr = trace(p, p.add(to.scale(Math.min(dist, WALL_RANGE) / dist)));
        if (!tr.hit || tr.startSolid || tr.isDoor()) return;
        Vec3 n = tr.normal.subtract(up.scale(tr.normal.dot(up)));
        if (n.lengthSqr() < 0.25) return;
        n = M.norm(n);

        Vec3 along = n.cross(up), base = tr.pos.add(n.scale(h * M.U));
        int side = side(g, to.dot(along) >= 0 ? 1 : 2, now);
        Vec3[] reach = { base, base };
        boolean[] blocked = { false, false };
        Vec3[] far = { null, null };
        int[] order = { side, 3 - side };
        for (int i = 1; i <= SEEK_STEPS; i++) {
            for (int s : order) {
                if (blocked[s - 1]) continue;
                Vec3 last = reach[s - 1];
                Vec3 q = base.add(along.scale((s == 1 ? 1 : -1) * i * SEEK_STEP * M.U));
                if (trace(last, q).hit) {
                    blocked[s - 1] = true;
                } else {
                    reach[s - 1] = q;
                    far[s - 1] = q;
                    if (opening(q, n.scale(-1), up)) {
                        way = new ArrayList<>(List.of(q, q.subtract(n.scale(h * 3 * M.U))));
                        wayGoal = g;
                        wayUntil = now + WAY_TIME;
                        return;
                    }
                }
            }
        }
        if (now - skirtSince > SKIRT_TIME) return;
        for (int s : order) {
            Vec3 q = far[s - 1];
            if (q != null && q.distanceTo(base) / M.U >= SKIRT_MIN && !reached(q)) {
                skirtSide = s;
                way = new ArrayList<>(List.of(q));
                wayGoal = g;
                wayUntil = now + WAY_TIME;
                return;
            }
        }
    }

    /** ENT:Side(goal, toward, now) */
    int side(Vec3 g, int toward, double now) {
        if (skirtGoal == null || skirtGoal.distanceTo(g) / M.U > 300) {
            skirtGoal = g;
            skirtSide = toward;
            skirtSince = now;
        }
        return skirtSide;
    }

    /** ENT:Unstick(to, now, time, from) */
    void unstick(Vec3 to, double now, double time, Vec3 from) {
        if (isSwimmingNow()) {
            veer(now, time, from);
            return;
        }
        if (leap(to, now, false)) return;
        if (bodyUp.y < -0.5) {
            letGoUntil = now + 0.4;
        } else {
            veer(now, time, from);
        }
    }

    /** ENT:Leap(to, now, meant): a ballistic jump that clears everything on the way. */
    boolean leap(Vec3 to, double now, boolean meant) {
        if (now < nextLeap || getAct() != ACT_NONE) return false;
        Vec3 from = pos;
        if (!meant && leapFrom != null && from.distanceTo(leapFrom) / M.U < LEAP_MISS && to.distanceTo(leapTo) / M.U < LEAP_MISS) return false;
        Vec3 d = to.add(0, LIFT * M.U, 0).subtract(from);
        double dist = d.length() / M.U;
        if (dist > LEAP_RANGE || dist < REACHED) return false;
        double g = GRAVITY * M.U;
        for (double arc : LEAP_ARCS) {
            double t = Math.max(0.35, dist / LEAP_SPEED) * arc;
            Vec3 v = d.scale(1 / t).add(0, g * t / 2, 0);
            Vec3 last = from;
            boolean clear = true;
            for (int i = 1; i <= 6; i++) {
                double s = t * i / 6;
                Vec3 q = from.add(v.scale(s)).subtract(0, g * s * s / 2, 0);
                if (trace(last, q).hit) {
                    clear = false;
                    break;
                }
                last = q;
            }
            if (clear) {
                vel = v;
                letGoUntil = now + t * 0.6;
                nextLeap = now + t + LEAP_GAP;
                leapFrom = from;
                leapTo = to;
                progressTime = now + t;
                return true;
            }
        }
        return false;
    }

    final Map<BlockPos, Double> bashed = new HashMap<>();

    /** ENT:Bash(door, at): forces a door open, or tears through a prop. */
    @Override
    void bash(Trace.Hit tr, Vec3 at) {
        if (tr == null || tr.state == null || !isServer()) return;
        if (!tr.isDoor()) {
            tear(tr, at);
            return;
        }
        if (!Settings.on("open_doors")) return;
        BlockPos bp = tr.block;
        BlockState s = tr.state;
        if (s.getBlock() instanceof DoorBlock && s.getValue(DoorBlock.HALF) == net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER) bp = bp.below();
        if (now < bashed.getOrDefault(bp, 0.0)) return;
        bashed.put(bp, now + BASH_GAP);
        if (bashed.size() > 256) bashed.entrySet().removeIf(e -> e.getValue() < now);
        BlockState st = level().getBlockState(bp);
        if (st.getBlock() instanceof DoorBlock door) {
            if (!st.getValue(DoorBlock.OPEN)) door.setOpen(this, level(), st, bp, true);
        } else if (st.hasProperty(BlockStateProperties.OPEN) && !st.getValue(BlockStateProperties.OPEN)) {
            level().setBlock(bp, st.setValue(BlockStateProperties.OPEN, true), 10);
            boolean metal = st.is(Blocks.IRON_TRAPDOOR);
            level().playSound(null, bp, st.getBlock() instanceof FenceGateBlock ? SoundEvents.FENCE_GATE_OPEN
                : metal ? SoundEvents.IRON_TRAPDOOR_OPEN : SoundEvents.WOODEN_TRAPDOOR_OPEN, SoundSource.BLOCKS, 1, 1);
        }
        SoundEvent bang = st.is(Blocks.IRON_DOOR) || st.is(Blocks.IRON_TRAPDOOR) ? SoundEvents.ZOMBIE_ATTACK_IRON_DOOR : SoundEvents.ZOMBIE_ATTACK_WOODEN_DOOR;
        level().playSound(null, at.x, at.y, at.z, bang, SoundSource.HOSTILE, 1.2f, M.randInt(random, 80, 95) / 100f);
    }

    /** What counts as a prop it can rip through (evilcrawler:tearable), and how heavy it is. */
    static boolean tearable(BlockState s) {
        return s.is(EvilCrawler.TEARABLE);
    }

    static boolean metal(BlockState s) {
        return s.is(Blocks.IRON_BARS) || s.is(Blocks.CHAIN) || s.is(Blocks.IRON_TRAPDOOR) || s.is(BlockTags.ANVIL);
    }

    /** ENT:Tear(ent, at): rips through a prop in its way while it's after someone. */
    void tear(Trace.Hit tr, Vec3 at) {
        if (Settings.get("tear") == 0 || !tearable(tr.state)) return;
        ServerLevel sl = (ServerLevel) level();
        if (!net.neoforged.neoforge.event.EventHooks.canEntityGrief(sl, this)) return;
        boolean breaching = now < breachUntil && getAct() == ACT_NONE;
        double since = Double.isNaN(progressTime) ? now : progressTime;
        if (!(chasing(state) || "rage".equals(state) || breaching) || now - since < TEAR_STALL) return;
        if (tearingPos == null || !tearingPos.equals(tr.block) || now - tearAt > TEAR_LAPSE) {
            float hard = tr.state.getDestroySpeed(sl, tr.block);
            double mass = hard < 0 ? TEAR_MASS : hard * 200;
            tearing = tr;
            tearingPos = tr.block;
            tearStart = now;
            tearNeed = M.lerp(Math.min(1, mass / TEAR_MASS), TEAR_TIME_LO, TEAR_TIME_HI);
        }
        tearAt = now;
        if (goal != null) {
            breach = goal;
            breachUntil = Math.max(breachUntil, now + TEAR_LAPSE);
        }
        boolean isMetal = metal(tr.state);
        if (now >= nextRend) {
            nextRend = now + TEAR_GAP * M.rand(random, 0.7, 1.3);
            SoundEvent strain = isMetal ? SoundEvents.ZOMBIE_ATTACK_IRON_DOOR : SoundEvents.ZOMBIE_ATTACK_WOODEN_DOOR;
            sl.playSound(null, at.x, at.y, at.z, strain, SoundSource.HOSTILE, 1.4f, M.randInt(random, 80, 110) / 100f);
            Effects.shake(sl, at, 2, 700);
            if (isMetal) Effects.sparks(sl, at, facing.scale(-1));
            int stage = (int) M.clamp((now - tearStart) / tearNeed * 10, 0, 9);
            sl.destroyBlockProgress(getId(), tr.block, stage);
        }
        if (now - tearStart < tearNeed) return;
        tearing = null;
        tearingPos = null;
        if (breach != null) breachUntil = now + TEAR_PASS;
        sl.destroyBlockProgress(getId(), tr.block, -1);
        SoundEvent snap = isMetal ? SoundEvents.ANVIL_LAND : SoundEvents.ZOMBIE_BREAK_WOODEN_DOOR;
        sl.playSound(null, at.x, at.y, at.z, snap, SoundSource.HOSTILE, 1.4f, M.randInt(random, 80, 100) / 100f);
        sl.destroyBlock(tr.block, true, this);
    }

    /** ENT:Veer(now, time, from): a short detour off to one side. */
    void veer(double now, double time, Vec3 from) {
        Vec3 p = pos, up = bodyUp;
        Vec3 dir = M.norm(around(p, 1).subtract(p));
        if (from != null) {
            Vec3 away = p.subtract(from);
            away = away.subtract(up.scale(away.dot(up)));
            if (away.lengthSqr() > M.U * M.U) dir = M.norm(M.norm(away).add(dir.scale(VEER_SPREAD)));
        }
        detour = dir.scale(400 * M.U);
        detourUntil = now + time;
    }

    /** ENT:Tipped(now): the hunter setting's hunch. */
    boolean tipped(double now) {
        double hunter = Settings.get("hunter");
        if (hunter <= 0 || ignoresPlayers() || !isHungry()) return false;
        if (Double.isNaN(nextTip)) nextTip = now + TIP_GAP / hunter * M.rand(random, 0.3, 1);
        if (now < nextTip) return false;
        nextTip = now + TIP_GAP / hunter * M.rand(random, 0.7, 1.3);
        List<Player> picks = new ArrayList<>();
        for (Player ply : level().players()) {
            if (ply.isAlive() && !ply.isSpectator() && wants(ply)) picks.add(ply);
        }
        if (picks.isEmpty()) return false;
        double fuzz = TIP_FUZZ / hunter * M.U;
        lastKnown = picks.get(random.nextInt(picks.size())).position().add(M.rand(random, -fuzz, fuzz), 0, M.rand(random, -fuzz, fuzz));
        setState("search");
        goal = lastKnown;
        searchUntil = now + SEARCH_TIME * 2;
        return true;
    }

    /** ENT:Pounce(prey, now): drops on them from the ceiling. */
    boolean pounce(Entity prey, double now) {
        if (bodyUp.y > -0.5 || isSwimmingNow()) return false;
        Vec3 p = pos, at = prey.position();
        if ((p.y - at.y) / M.U < bodyHeight * 2) return false;
        if (new Vec3(at.x - p.x, 0, at.z - p.z).length() / M.U > POUNCE_REACH * scale || !clear(p, prey)) return false;
        return leap(at, now, false);
    }

    /** ENT:Overhead(prey, now): it is right over someone it can't get at - go round. */
    void overhead(Entity prey, double now) {
        if (isSwimmingNow() || surfaceDistance(prey.position()) >= REACHED) {
            overSince = Double.NaN;
            return;
        }
        if (!Double.isNaN(detourUntil) && now < detourUntil) return;
        boolean below = center(prey).subtract(pos).dot(bodyUp) / M.U < -bodyHeight;
        if (Double.isNaN(overSince)) overSince = now;
        if ((below && bodyUp.y < -0.5) || now - overSince > Settings.get("reroute_time") / wits()) {
            overSince = Double.NaN;
            unstick(prey.position(), now, OVER_VEER, prey.position());
        }
    }

    /** ENT:Fits(now): the stop-start rhythm. */
    void fits(double now) {
        Rhythm r = state == null ? null : RHYTHM.get(state);
        if (puppeting || r == null || r.go == null) {
            still = false;
            return;
        }
        if (now < fitUntil) return;
        still = !still;
        double[] span = still ? r.stop : r.go;
        fitUntil = now + M.rand(random, span[0], span[1]);
    }

    double frameTime = 1 / 60.0;

    /** ENT:Winded(): slow until it has chased its strength back after a knockout. */
    double winded() {
        if (tired <= 0) return 1;
        double span = Settings.get("tired_time");
        if (span <= 0) {
            tired = 0;
            return 1;
        }
        if (chasing(state) && !still) tired = Math.max(0, tired - frameTime / span);
        return 1 - TIRED_SLOW * tired;
    }

    /** ENT:Switched(): ai_disabled - here the NoAI tag on the crawler. */
    boolean switched() {
        if (!isNoAi()) return false;
        if (awake() && getAct() != ACT_NONE) release();
        setPrey(null);
        setMood(0);
        detourUntil = Double.NaN;
        return true;
    }

    /** ENT:Steer() */
    @Override
    Object[] steer() {
        rideFacing = null;
        if (off) return new Object[] { null, 0.0, SNAP };
        Player rider = rider();
        if (rider != null) return ride(rider);
        double now = this.now;
        if (now >= nextThought) {
            nextThought = now + (pace > 0.3 ? QUICK_INTERVAL : THINK_INTERVAL);
            ponder();
            route(now);
            checkProgress(now);
            if (Settings.on("debug_scent") || Settings.on("debug")) Debug.goal(this);
        }

        double burst = Settings.get("burst") * M.U * winded();
        if (!Double.isNaN(detourUntil) && now < detourUntil) {
            return new Object[] { pos.add(detour), pace * burst, SNAP };
        }
        if (now < riseUntil) return new Object[] { null, 0.0, SNAP };
        fits(now);
        if (still) return new Object[] { null, 0.0, SNAP };
        double pc = pace;
        if (chasing(state)) pc *= 1 + ANGER_PACE * anger + KNOW_PACE * knows("outrun");
        if ("drag".equals(state)) pc *= 1 - M.clamp((holdLag - SNAGGED_LO) / (SNAGGED_HI - SNAGGED_LO), 0, 0.9);
        Vec3 target = way != null && !way.isEmpty() ? way.get(0) : goal;
        return new Object[] { target, pc * burst, SNAP };
    }

    double holdLag;

    /** The scent node it is following (crawler.Trail), for the scent view. */
    public Scent.Node followedNode() {
        return trail;
    }

    // ---- being hurt (ENT:OnTakeDamage -> ENT:Hurt) ----
    static final SoundEvent[] PAIN_SOUNDS = { SoundEvents.PHANTOM_HURT, SoundEvents.PHANTOM_BITE };

    /** ENT:Hurt(attacker, from) */
    void hurtBy(Entity attacker, Vec3 from) {
        double now = this.now;
        if (getAct() == ACT_DEAD) return;
        if (now >= nextPain) {
            nextPain = now + 1.5;
            Effects.sound(this, PAIN_SOUNDS[random.nextInt(PAIN_SOUNDS.length)], 85, M.randInt(random, 135, 155));
        }
        if (off) return;
        // tamed: it takes the hit, but doesn't run, rage or turn on anyone
        if (isTamed()) return;
        if (getAct() == ACT_OUT) {
            blame(attacker);
            if (attacker instanceof Player) blows += 1;
            if (Settings.on("killable") && blows >= Settings.get("kill_hits") * birth()) die();
            return;
        }
        if (raging(now)) {
            blame(attacker);
            blows += weight(attacker);
            double need = Settings.get("knockout_hits");
            if (need > 0 && blows >= need) knockOut(now);
            return;
        }
        if (Settings.on("knockout_anytime") && battered(now, weight(attacker))) {
            blame(attacker);
            knockOut(now);
            return;
        }
        if (provoked(now, weight(attacker))) {
            rage(attacker, now);
            return;
        }
        if ("flee".equals(state)) {
            accuse(attacker, now);
            return;
        }
        enrage(attacker, now);
        if (!flinches(now, weight(attacker))) return;

        if (getAct() != ACT_NONE) release();
        flee(attacker != null ? attacker.getEyePosition() : from, now, false);
        trail = null;
        detourUntil = Double.NaN;
    }

    /** ENT:Blame(by) */
    void blame(Entity by) {
        if (by == null || by == this) return;
        accuse(by, now);
        if (grudge != null) lastKnown = grudge.position();
    }

    /** ENT:Awake() */
    public boolean awake() {
        int act = getAct();
        return act != ACT_OUT && act != ACT_DEAD;
    }

    /** ENT:KnockOut(now) */
    void knockOut(double now) {
        if (getAct() != ACT_NONE) release();
        setRageUntil(now);
        setPrey(null);
        setAct(ACT_OUT);
        setActStart(now);
        setState("out");
        blows = 0;
        outUntil = now + Settings.get("knockout_time") * M.rand(random, OUT_SPREAD_LO, OUT_SPREAD_HI);
        letGoUntil = outUntil;
        goal = null;
        trail = null;
        detourUntil = Double.NaN;
        breach = null;
        breachUntil = 0;
        scatter(now);
        Effects.sound(this, SoundEvents.RAVAGER_STUNNED, 80, M.randInt(random, 70, 80));
        Effects.sound(this, PAIN_SOUNDS[random.nextInt(PAIN_SOUNDS.length)], 85, M.randInt(random, 70, 85));
    }

    /** ENT:Wake(now) */
    void wake(double now) {
        setAct(ACT_NONE);
        regroup();
        Effects.sound(this, SoundEvents.SPIDER_AMBIENT, 80, M.randInt(random, 60, 70));
        letGoUntil = 0;
        riseUntil = now + RISE_TIME;
        tired = 1;
        anger = ANGER_MAX;
        calmAt = now + ANGER_FADE;
        spent = null;
        heardAt = now;
        noise = null;
        taunt = null;
        setState("search");
        goal = lastKnown;
        searchUntil = now + SEARCH_TIME;
        if (grudge != null && !grudge.isRemoved()) {
            hunted = grudge;
            sensedAt = now;
        }
    }

    /** ENT:Scatter(now): everything nearby runs while it is down. */
    void scatter(double now) {
        Presence.frighten((ServerLevel) level(), pos, SCATTER_RANGE, outUntil - now, true, now);
    }

    /** ENT:Regroup() */
    void regroup() {
    }

    boolean raging(double now) {
        return now < getRageUntil();
    }

    /** ENT:Weight(attacker): a player's hit counts 1, an NPC's npc_hits, both less on a bigger crawler. */
    double weight(Entity attacker) {
        return (attacker instanceof Player ? 1 : Settings.get("npc_hits")) / birth();
    }

    /** ENT:Provoked(now, w) */
    boolean provoked(double now, double w) {
        if (Settings.get("rage_time") <= 0) return false;
        if (hits == null) hits = new ArrayList<>();
        hits.add(new double[] { now, w });
        while (!hits.isEmpty() && now - hits.get(0)[0] > RAGE_WINDOW) hits.remove(0);
        double sum = 0;
        for (double[] hit : hits) sum += hit[1];
        return sum >= Settings.get("rage_hits");
    }

    /** ENT:Battered(now, w) */
    boolean battered(double now, double w) {
        double need = Settings.get("knockout_hits");
        if (need <= 0) return false;
        if (now - blowAt > RAGE_WINDOW) blows = 0;
        blows += w;
        blowAt = now;
        return blows >= need;
    }

    /** ENT:Flinches(now, w) */
    boolean flinches(double now, double w) {
        if (Settings.get("flee") == 0) return false;
        if (now - stungAt > RAGE_WINDOW) stings = 0;
        stings += w;
        stungAt = now;
        if (stings < Settings.get("flee_hits") + Settings.get("nerve") * fled) return false;
        stings = 0;
        fled += 1;
        return true;
    }

    /** ENT:Rage(by, now) */
    void rage(Entity by, double now) {
        hits = null;
        blows = 0;
        if (getAct() != ACT_NONE) release();
        accuse(by, now);
        closing = null;
        setRageUntil(now + Settings.get("rage_time"));
        setState("rage");
        trail = null;
        detourUntil = Double.NaN;
        goal = null;
        Effects.sound(this, SoundEvents.FIRECHARGE_USE, 90, 80);
        Effects.sound(this, SoundEvents.BLAZE_SHOOT, 90, 70);
    }

    /** Burnable(ent): who a rage can go for. */
    boolean burnable(Entity ent) {
        if (ent == null || ent.isRemoved() || !(ent instanceof Player || creature(ent))) return false;
        if (Victims.isVictim(ent) || isTamed()) return false;
        if (ent instanceof Player p) {
            return p.isAlive() && !ignoresPlayers() && !godMode(p) && !p.isSpectator();
        }
        return living(ent) && !Victims.shrugged(ent, now);
    }

    static boolean godMode(Player p) {
        return p.isCreative() || p.getAbilities().invulnerable;
    }

    /** ENT:Accuse(by, now) */
    void accuse(Entity by, double now) {
        if (by == null || by == this) return;
        Entity held = grudge;
        if (by != held && burnable(held) && now - grudgeAt < GRUDGE_HOLD && weight(by) <= weight(held) * GRUDGE_OUTWEIGH) return;
        grudge = by;
        grudgeAt = now;
    }

    /** ENT:Balks(ent, now) */
    boolean balks(Entity ent, double now) {
        return ent != null && balked.getOrDefault(ent, 0.0) > now;
    }

    /** ENT:Quarry(now): who a rage goes for. */
    Entity quarry(double now) {
        Vec3 p = pos;
        Entity g = burnable(grudge) ? grudge : null;
        if (g != null && !balks(g, now)) {
            if (clear(p, g, null, Trace.Mask.OPAQUE)) grudgeAt = now;
            if (now - grudgeAt < GRUDGE_HOLD) return g;
        }
        Entity best = null;
        double bestDist = Settings.get("sight_range") * wits();
        double r = bestDist * M.U;
        for (Entity ent : level().getEntities(this, new AABB(p, p).inflate(r), e -> e instanceof LivingEntity)) {
            if (ent != g && burnable(ent) && !balks(ent, now)) {
                double d = center(ent).distanceTo(p) / M.U;
                if (d < bestDist && clear(p, ent, null, Trace.Mask.OPAQUE)) {
                    best = ent;
                    bestDist = d;
                }
            }
        }
        if (best == null) return g;
        grudge = best;
        grudgeAt = now;
        return best;
    }

    /** ENT:Closes(target, pos, now): gives up on someone it can't get any closer to. */
    void closes(Entity target, Vec3 p, double now) {
        double d = nearestPoint(target, p).distanceTo(p) / M.U;
        if (closing != target || d < closestIn - BALK_STEP) {
            closing = target;
            closestIn = d;
            closedAt = now;
        } else if (now - closedAt > RAGE_BALK) {
            balked.put(target, now + GRUDGE_HOLD);
            closing = null;
        }
    }

    /** ENT:Rampage(now) */
    boolean rampage(double now) {
        if (!raging(now)) {
            flee(null, now, false);
            return false;
        }
        Vec3 p = pos;
        Entity target = quarry(now);
        setPrey(target);
        if (target == null) {
            if (goal == null || reached(goal)) goal = around(p, 600);
            return true;
        }
        if (nearestPoint(target, p).distanceTo(p) / M.U < RAGE_REACH * scale && reachable(target)) {
            sear(target);
            return true;
        }
        goal = target.position();
        hurl(target, now);
        closes(target, p, now);
        overhead(target, now);
        return true;
    }

    /** ENT:Throwable(ent) -> mass in kg, or -1 */
    double throwable(Entity ent) {
        double mass;
        if (ent instanceof ItemEntity) mass = 5;
        else if (ent instanceof ArmorStand) mass = 10;
        else if (ent instanceof PrimedTnt) mass = 50;
        else if (ent instanceof FallingBlockEntity) mass = 80;
        else if (ent instanceof Boat) mass = 100;
        else if (ent instanceof AbstractMinecart) mass = 140;
        else return -1;
        if (ent.isVehicle() || ent.isPassenger()) return -1;
        if (mass > THROW_MASS * scale) return -1;
        return mass;
    }

    /** ENT:Hurl(target, now): flings a loose prop at them. */
    boolean hurl(Entity target, double now) {
        if (Settings.get("throw") == 0 || now < nextHurl || !burnable(target)) return false;
        nextHurl = now + M.rand(random, THROW_GAP_LO, THROW_GAP_HI);
        Vec3 p = pos;
        Vec3 aim = center(target);
        double d = aim.distanceTo(p) / M.U;
        if (d < THROW_RANGE_LO || d > THROW_RANGE_HI || !clear(p, target, null, Trace.Mask.OPAQUE)) return false;
        Entity best = null;
        double bestMass = 0;
        double r = THROW_REACH * scale * M.U;
        for (Entity ent : level().getEntities(this, new AABB(p, p).inflate(r), e -> true)) {
            double mass = throwable(ent);
            if (mass > 0 && (best == null || mass > bestMass) && ent.position().distanceTo(p) <= r
                && !Trace.line(level(), ent.getBoundingBox().getCenter(), aim).hit) {
                best = ent;
                bestMass = mass;
            }
        }
        if (best == null) return false;
        Vec3 from = best.getBoundingBox().getCenter();
        double t = Math.max(0.15, from.distanceTo(aim) / M.U / THROW_SPEED);
        double fall = 16; // blocks/s^2, what Minecraft pulls loose things down with
        Vec3 v = aim.subtract(from).scale(1 / t).add(0, 0.5 * fall * t, 0);
        best.setDeltaMovement(v.scale(1 / 20.0));
        best.hurtMarked = true;
        Thrown.track(best, target, this, bestMass, now);
        level().playSound(null, from.x, from.y, from.z, SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.HOSTILE, 1, M.randInt(random, 70, 90) / 100f);
        return true;
    }

    /** ENT:Flee(threat, now, slink) */
    void flee(Vec3 threat, double now, boolean slink) {
        setPrey(null);
        setState("flee");
        goal = findLair(threat);
        fleeFrom = threat;
        fledAt = now;
        fleeUntil = now + FLEE_TIME;
        slunk = slink;
        breach = null;
        breachUntil = 0;
    }

    /** ENT:Watcher(): someone who can see where it's hiding. */
    Entity watcher() {
        Vec3 p = pos;
        double r = HIDE_SIGHT * M.U;
        for (Entity ent : level().getEntities(this, new AABB(p, p).inflate(r), e -> e instanceof Player || creature(e))) {
            if (ent.position().distanceTo(p) <= r && perceivable(ent) && !trace(ent.getEyePosition(), p, Trace.Mask.OPAQUE).hit) return ent;
        }
        return null;
    }

    /** ENT:LyingLow(now): fleeing to a lair, then hiding until it has rested unseen long enough. */
    boolean lyingLow(double now) {
        if ("flee".equals(state)) {
            hurl(grudge, now);
            if (goal != null && !reached(goal) && now < fleeUntil) return true;
            if (now - fledAt < FLEE_MIN) {
                goal = findLair(fleeFrom);
                return true;
            }
            setState("hide");
            if (!slunk) {
                restNeed = Settings.get("hide_time") * M.rand(random, HIDE_SPREAD_LO, HIDE_SPREAD_HI);
                hideUntil = now + restNeed * HIDE_CEILING;
            }
            rest = 0;
            restAt = now;
            seenSince = Double.NaN;
        }
        if (!"hide".equals(state)) return false;
        if (rest < restNeed && now < hideUntil) {
            goal = null;
            Entity w = watcher();
            if (w != null) {
                if (Double.isNaN(seenSince)) seenSince = now;
                if (now - seenSince > SEEN_RESET) flee(w.getEyePosition(), now, true);
            } else {
                rest += now - restAt;
                seenSince = Double.NaN;
            }
            restAt = now;
            return true;
        }
        setState("roam");
        return false;
    }

    /** ENT:Enrage(by, now) */
    void enrage(Entity by, double now) {
        accuse(by, now);
        anger = Math.min(ANGER_MAX, anger + 1);
        calmAt = now + ANGER_FADE;
    }

    /** ENT:Cool(now) */
    void cool(double now) {
        if (anger > 0 && now > calmAt) {
            anger -= 1;
            calmAt = now + ANGER_FADE;
            if (anger == 0) grudge = null;
        }
    }

    // ---- tamed (the Crawler Tamer): following its owner about, and being ridden ----

    /** Whoever tamed it, while they're in this world and not spectating. */
    Player owner() {
        if (owner == null) return null;
        Player p = level().getPlayerByUUID(owner);
        return p != null && p.isAlive() && !p.isSpectator() ? p : null;
    }

    /**
     * A tamed crawler's whole thought: keep near whoever tamed it. It goes for nobody, player or mob. It
     * sets off after its owner once they're FOLLOW_FAR away, hurrying the further behind it is, and
     * settles again inside FOLLOW_NEAR. With its owner gone it stays where it is.
     */
    void follow(double now) {
        setPrey(null);
        trail = null;
        retrace = null;
        taunt = null;
        noise = null;
        hunted = null;
        grudge = null;
        closing = null;
        puppeting = false;
        Player o = owner();
        double d = o == null ? 0 : center(o).distanceTo(pos) / M.U;
        boolean going = "follow".equals(state);
        if (o == null || d < FOLLOW_NEAR || (!going && d < FOLLOW_FAR)) {
            if (!"roam".equals(state)) setState("roam");
            goal = null;
            way = null;
            detourUntil = Double.NaN;
            return;
        }
        setState("follow");
        pace = M.clamp((d - FOLLOW_NEAR) / FOLLOW_HURRY, FOLLOW_PACE_LO, FOLLOW_PACE_HI);
        goal = o.position();
        lastKnown = goal;
    }

    /**
     * Ridden: steered the way the netherite spider is. W/S drive it the way the rider is facing and A/D
     * strafe across that while it turns to face the same way, so it goes in any direction (omni). The keys
     * come in the vanilla ride-input packet: zza is forward, xxa > 0 is LEFT (vanilla's own getInputVector
     * reads them that way), as signed floats, so a controller stick works part-way too. No keys, it stops.
     * On a wall the floor is simply turned up onto it: facing the wall, W climbs and S comes down, and A/D
     * go along it; facing away from it, W goes down.
     */
    Object[] ride(Player rider) {
        setPrey(null);
        puppeting = false;
        if (getAct() != ACT_NONE) return new Object[] { null, 0.0, SNAP };
        double forward = M.clamp(rider.zza, -1, 1), strafe = M.clamp(rider.xxa, -1, 1);
        if (forward * forward + strafe * strafe < 1e-4) return new Object[] { null, 0.0, SNAP };
        float yaw = rider.getYRot();
        Vec3 ahead = surfaceWay(Vec3.directionFromRotation(0, yaw));
        Vec3 left = surfaceWay(Vec3.directionFromRotation(0, yaw - 90));
        Vec3 wish = ahead.scale(forward).add(left.scale(strafe));
        if (wish.lengthSqr() < 1e-4) return new Object[] { null, 0.0, SNAP };
        if (ahead.lengthSqr() > 0.5) rideFacing = ahead;
        return new Object[] { pos.add(M.norm(wish).scale(bodyHeight * RIDE_AHEAD * M.U)), Settings.get("ride_speed"), SNAP };
    }

    /** A level direction turned onto the surface it clings to, the same way the floor turns to become that surface. */
    Vec3 surfaceWay(Vec3 level) {
        Vec3 d = M.turn(M.UP, level, bodyUp, 1)[1];
        return M.norm(M.flat(d, bodyUp));
    }

    /** ENT:PuppetGoal(): where the player who spawned it is aiming. */
    Vec3 puppetGoal() {
        if (master == null) return null;
        Player ply = level().getPlayerByUUID(master);
        if (ply == null) return null;
        Vec3 eye = ply.getEyePosition();
        Trace.Hit tr = trace(eye, eye.add(ply.getLookAngle().scale(4096 * M.U)));
        return tr.hit ? tr.pos : null;
    }
}
