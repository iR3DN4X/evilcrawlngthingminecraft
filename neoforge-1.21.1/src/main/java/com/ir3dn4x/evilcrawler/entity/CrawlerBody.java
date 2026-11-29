package com.ir3dn4x.evilcrawler.entity;

import com.ir3dn4x.evilcrawler.M;
import com.ir3dn4x.evilcrawler.Morph;
import com.ir3dn4x.evilcrawler.Settings;
import com.ir3dn4x.evilcrawler.Stomach;
import com.ir3dn4x.evilcrawler.Trace;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * shared.lua + init.lua: the crawler's networked state and how its body gets about - sensing the surface
 * it clings to (floors, walls, ceilings), ducking under low ceilings and squeezing through gaps,
 * swimming, falling, and moving without passing through anything.
 *
 * The Lua's ENT is one table spread over init.lua, sv_brain.lua, sv_attack.lua and sv_eggs.lua; here it
 * is this class and the ones built on it (CrawlerBrain, CrawlerAttack, CrawlerEggs, EvilCrawler), one
 * file each. Positions are blocks, velocities blocks per second, times seconds of server time.
 */
public abstract class CrawlerBody extends Mob {
    // ---- shared.lua ----
    public static final int ACT_NONE = 0, ACT_STRIKE = 1, ACT_DRAG = 2, ACT_FEED = 3, ACT_GRAPPLE = 4, ACT_STUN = 5,
        ACT_SEAR = 6, ACT_OUT = 7, ACT_DEAD = 8;
    public static final double CORPSE_TIME = 60, ROT_TIME = 4, STUN_TIME = 3, STRIKE_WINDUP = 0.4, STRIKE_LUNGE = 0.08,
        WRAP_TIME = 0.15, PULL_TIME = 2, SEAR_TIME = 0.3, GRAVITY = 600;
    public static final int FEEDERS = 4;
    public static final double BITE_JAB = 0.5, BITE_IN = 0.56, BITE_RIP = 0.82, LUMP_TIME = 1.2, STROKE_PUSH = 0.3, GULP_RATE = 1.7;
    public static final double BELLY_WIDE = 0.32, BELLY_TALL = 0.26;
    public static final double SLURP_TIME = 0.9, TAKEN_GROW = 0.25, TAKEN_WITS = 0.06;
    public static final int TAKEN_MAX = 10;
    /** How long the body lingers after it dies: legs curl (1.5 s), it rots away, then it vanishes. */
    public static final double VANISH_TIME = 2.6;

    /** The six parts a body is eaten in (EvilCrawler.PARTS). */
    public static final Part[] PARTS = {
        new Part(new String[] { "Head1" }, new String[] { "Neck1" }, 6, 3.4),
        new Part(new String[] { "Spine2" }, new String[] { "Spine4" }, 8, 4.6),
        new Part(new String[] { "Spine2" }, new String[] { "Spine2", "Spine1" }, 8, 4.6),
        new Part(new String[] { "Pelvis" }, new String[] { "Spine", "Pelvis" }, 8, 3.8),
        new Part(new String[] { "L_Thigh", "R_Thigh" }, new String[] { "L_Thigh", "R_Thigh" }, 6, 3),
        new Part(new String[] { "L_Calf", "R_Calf" }, new String[0], 5, 2.5),
    };
    public static final String[] TORSO_BITES = { "Spine2", "Spine1", "Spine", "Pelvis" };

    public static final class Part {
        public final String[] grip, bites;
        public final int rips;
        public final double size;

        Part(String[] grip, String[] bones, int rips, double size) {
            this.grip = grip;
            List<String> b = new ArrayList<>(List.of(grip));
            for (String x : bones) if (!b.contains(x)) b.add(x);
            this.bites = b.toArray(new String[0]);
            this.rips = rips;
            this.size = size;
        }
    }

    /** EvilCrawler.Stroke(seed, t) -> {n, u} */
    public static double[] stroke(int seed, double t) {
        double x = t / (0.7 + Math.floorMod(seed, 7) * 0.05) + Math.floorMod(seed, 11) / 11.0;
        double n = Math.floor(x);
        return new double[] { n, x - n };
    }

    /** EvilCrawler.BiteCycle(k, t) -> {n, u} */
    public static double[] biteCycle(int k, double t) {
        double x = t / (1.3 + k * 0.29) - k * 0.37;
        double n = Math.floor(x);
        return new double[] { n, x - n };
    }

    /** EvilCrawler.BiteBone(seed, k, n, part), part 1..6 or 0 for the torso. */
    public static String biteBone(int seed, int k, long n, int part) {
        String[] bones = part > 0 ? PARTS[part - 1].bites : TORSO_BITES;
        return bones[(int) Math.floorMod(seed + k * 7L + n * 5L, (long) bones.length)];
    }

    // ---- networked state (ENT:SetupDataTables) ----
    static final EntityDataAccessor<Integer> SEED = SynchedEntityData.defineId(CrawlerBody.class, EntityDataSerializers.INT);
    static final EntityDataAccessor<Integer> MOOD = SynchedEntityData.defineId(CrawlerBody.class, EntityDataSerializers.INT);
    static final EntityDataAccessor<Integer> PREY = SynchedEntityData.defineId(CrawlerBody.class, EntityDataSerializers.INT);
    static final EntityDataAccessor<Integer> ACT = SynchedEntityData.defineId(CrawlerBody.class, EntityDataSerializers.INT);
    static final EntityDataAccessor<Float> ACT_START = SynchedEntityData.defineId(CrawlerBody.class, EntityDataSerializers.FLOAT);
    static final EntityDataAccessor<Float> RAGE_UNTIL = SynchedEntityData.defineId(CrawlerBody.class, EntityDataSerializers.FLOAT);
    static final EntityDataAccessor<Float> SQUEEZE = SynchedEntityData.defineId(CrawlerBody.class, EntityDataSerializers.FLOAT);
    static final EntityDataAccessor<Integer> VICTIM = SynchedEntityData.defineId(CrawlerBody.class, EntityDataSerializers.INT);
    static final EntityDataAccessor<Boolean> SWIMMING = SynchedEntityData.defineId(CrawlerBody.class, EntityDataSerializers.BOOLEAN);
    static final EntityDataAccessor<Integer> GORGED = SynchedEntityData.defineId(CrawlerBody.class, EntityDataSerializers.INT);
    static final EntityDataAccessor<Integer> TAKEN = SynchedEntityData.defineId(CrawlerBody.class, EntityDataSerializers.INT);
    /** Tamed with the Crawler Tamer: it follows whoever tamed it, never goes for anyone, and can be ridden. */
    static final EntityDataAccessor<Boolean> TAMED = SynchedEntityData.defineId(CrawlerBody.class, EntityDataSerializers.BOOLEAN);
    static final EntityDataAccessor<Vector3f> STAB_AT = SynchedEntityData.defineId(CrawlerBody.class, EntityDataSerializers.VECTOR3);
    static final EntityDataAccessor<Float> BORN = SynchedEntityData.defineId(CrawlerBody.class, EntityDataSerializers.FLOAT);
    static final EntityDataAccessor<Boolean> RUNT = SynchedEntityData.defineId(CrawlerBody.class, EntityDataSerializers.BOOLEAN);
    static final EntityDataAccessor<Vector3f> BODY_UP = SynchedEntityData.defineId(CrawlerBody.class, EntityDataSerializers.VECTOR3);
    static final EntityDataAccessor<Vector3f> FACING = SynchedEntityData.defineId(CrawlerBody.class, EntityDataSerializers.VECTOR3);
    static final EntityDataAccessor<Long> EPOCH = SynchedEntityData.defineId(CrawlerBody.class, EntityDataSerializers.LONG);
    static final EntityDataAccessor<Integer> COLOR = SynchedEntityData.defineId(CrawlerBody.class, EntityDataSerializers.INT);
    /** -1 not rolled yet, 0 the usual flesh, 1 the black variant. */
    static final EntityDataAccessor<Integer> VARIANT = SynchedEntityData.defineId(CrawlerBody.class, EntityDataSerializers.INT);
    public static final int NORMAL = 0, BLACK = 1;
    /** The black variant's flesh, and the darker bone its leg tips fade to. */
    public static final int BLACK_FLESH = 0x1E1A1C, BLACK_BONE = 0x4A4542;

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder b) {
        super.defineSynchedData(b);
        b.define(SEED, 0);
        b.define(MOOD, 0);
        b.define(PREY, -1);
        b.define(ACT, ACT_NONE);
        b.define(ACT_START, 0f);
        b.define(RAGE_UNTIL, -1e6f);
        b.define(SQUEEZE, 0f);
        b.define(VICTIM, -1);
        b.define(SWIMMING, false);
        b.define(GORGED, 0);
        b.define(TAKEN, 0);
        b.define(TAMED, false);
        b.define(STAB_AT, new Vector3f());
        b.define(BORN, 0f);
        b.define(RUNT, false);
        b.define(BODY_UP, new Vector3f(0, 1, 0));
        b.define(FACING, new Vector3f(1, 0, 0));
        b.define(EPOCH, 0L);
        b.define(COLOR, -1);
        b.define(VARIANT, -1);
    }

    public int getVariant() {
        return entityData.get(VARIANT);
    }

    public void setVariant(int v) {
        entityData.set(VARIANT, v);
    }

    /** The flesh colour it's drawn in: a dye or /crawler paint first, then the black variant, then the setting. */
    public int fleshColor() {
        int c = getColorOverride();
        if (c >= 0) return c;
        if (getVariant() == BLACK) return BLACK_FLESH;
        return Settings.color("flesh_color");
    }

    protected CrawlerBody(EntityType<? extends Mob> type, Level level) {
        super(type, level);
        this.noPhysics = true;
        this.setNoGravity(true);
    }

    // ---- time ----
    /** CurTime() on the server: seconds of game time, advanced through the sub-steps of a tick. */
    double now;

    public double epochSeconds() {
        return entityData.get(EPOCH) / 20.0;
    }

    float rel(double t) {
        return (float) (t - epochSeconds());
    }

    double abs(float t) {
        return epochSeconds() + t;
    }

    // ---- accessors (GetX / SetX) ----
    public int getSeed() { return entityData.get(SEED); }
    public void setSeed(int v) { entityData.set(SEED, v); }
    public int getMood() { return entityData.get(MOOD); }
    void setMood(int v) { if (getMood() != v) entityData.set(MOOD, v); }
    public int getAct() { return entityData.get(ACT); }
    void setAct(int v) { entityData.set(ACT, v); }
    public double getActStart() { return abs(entityData.get(ACT_START)); }
    void setActStart(double t) { entityData.set(ACT_START, rel(t)); }
    public double getRageUntil() { return abs(entityData.get(RAGE_UNTIL)); }
    void setRageUntil(double t) { entityData.set(RAGE_UNTIL, rel(t)); }
    public double getSqueeze() { return entityData.get(SQUEEZE); }
    void setSqueeze(double v) { entityData.set(SQUEEZE, (float) v); }
    public boolean isSwimmingNow() { return entityData.get(SWIMMING); }
    void setSwimmingNow(boolean v) { if (isSwimmingNow() != v) entityData.set(SWIMMING, v); }
    public int getGorged() { return entityData.get(GORGED); }
    void setGorged(int v) { entityData.set(GORGED, v); }
    public int getTaken() { return entityData.get(TAKEN); }
    void setTaken(int v) { entityData.set(TAKEN, v); }
    public double getBorn() { return entityData.get(BORN); }
    public void setBorn(double v) { entityData.set(BORN, (float) v); }
    public boolean getRunt() { return entityData.get(RUNT); }
    public void setRunt(boolean v) { entityData.set(RUNT, v); }
    public int getColorOverride() { return entityData.get(COLOR); }
    public void setColorOverride(int rgb) { entityData.set(COLOR, rgb); }

    public Entity getPrey() {
        int id = entityData.get(PREY);
        return id < 0 ? null : level().getEntity(id);
    }

    void setPrey(Entity e) {
        int id = e == null ? -1 : e.getId();
        if (entityData.get(PREY) != id) entityData.set(PREY, id);
    }

    public Entity getVictim() {
        int id = entityData.get(VICTIM);
        return id < 0 ? null : level().getEntity(id);
    }

    void setVictim(Entity e) {
        int id = e == null ? -1 : e.getId();
        if (entityData.get(VICTIM) != id) entityData.set(VICTIM, id);
    }

    public boolean isTamed() {
        return entityData.get(TAMED);
    }

    void setTamed(boolean v) {
        entityData.set(TAMED, v);
    }

    /** The player riding it (only a tamed crawler can be ridden), or null. */
    public Player rider() {
        return getFirstPassenger() instanceof Player p ? p : null;
    }

    /** StabAt is kept relative to the body so it stays exact far from the world origin. */
    public Vec3 getStabAt() {
        Vector3f v = entityData.get(STAB_AT);
        return bodyPos().add(v.x, v.y, v.z);
    }

    void setStabAt(Vec3 at) {
        Vec3 d = at.subtract(pos);
        entityData.set(STAB_AT, new Vector3f((float) d.x, (float) d.y, (float) d.z));
    }

    public Vec3 syncedUp() {
        Vector3f v = entityData.get(BODY_UP);
        return new Vec3(v.x, v.y, v.z);
    }

    public Vec3 syncedFacing() {
        Vector3f v = entityData.get(FACING);
        return new Vec3(v.x, v.y, v.z);
    }

    /** ENT:LegShare() */
    public double legShare() {
        return getRunt() ? Morph.RUNT_LEGS : 1;
    }

    /** ENT:Inside() */
    public double inside() {
        return getTaken() / (double) PARTS.length;
    }

    /** ENT:Size() */
    public double size() {
        double grow = 1 + Settings.get("grow") * getGorged() / PARTS.length + TAKEN_GROW * inside();
        return birth() * Math.min(grow, Settings.get("grow_max"));
    }

    /** ENT:Birth() */
    public double birth() {
        double born = getBorn();
        return born > 0 ? born : 1;
    }

    /** ENT:Wits() */
    public double wits() {
        return 1 + TAKEN_WITS * Math.min(inside(), TAKEN_MAX);
    }

    // ---- server body state ----
    /** GetPos(): the point where the legs meet. The Minecraft entity's box is centred on it. */
    Vec3 pos = Vec3.ZERO;
    Vec3 bodyUp = M.UP, facing = new Vec3(1, 0, 0), vel = Vec3.ZERO;
    boolean falling;
    /** Room, BodyHeight, BaseHeight, Gap in Hammer units, like the Lua. */
    double room = 64, bodyHeight = 64, baseHeight = 64;
    Vec3 gap;
    double gapAt;
    double scale = -1;
    boolean off;
    double letGoUntil;
    Vec3 spawnUp;
    UUID master;
    /** Whoever tamed it: the one a tamed crawler follows around. */
    UUID owner;
    /** While a rider is steering: the way they're facing, on the surface it clings to. It turns to face it. */
    Vec3 rideFacing;
    boolean stillborn;
    Morph morph;
    final Stomach stomach = new Stomach();

    public Vec3 bodyPos() {
        return pos;
    }

    public double bodyHeight() {
        return bodyHeight;
    }

    /** The radius shots and blows land within (ShotHits: BodyHeight * 0.9), in blocks. */
    public double hitRadius() {
        return bodyHeight * 0.9 * M.U;
    }

    // ---- init.lua ----
    static final double STICK_RATE = 8, HOLD_RATE = 10, GRIP = 0.05, REGRIP = 0.2, PROBE_REACH = 2.2, RUSH_SPEED = 250;
    static final double CROUCH_LO = 300, CROUCH_HI = 1000, CROUCH_K = 0.35;
    static final double[] LEVELS = { 1, 0.5, 0.25 };
    static final double AHEAD = 1.5, ROOM_PAD = 40, ROOM_MIN = 10, SQUEEZED = 0.35, DUCK_RATE = 12, RISE_RATE = 4;
    static final double FACING_DOT = -0.5, GAP_GRIP = 0.1, GAP_HOLD = 2;
    /** Ridden, it only grips surfaces facing up at least this much (floors and walls, not ceilings: the rider stays upright). */
    static final double RIDDEN_GRIP = -0.3;
    /** How fast a ridden crawler turns to face where its rider is facing. */
    static final double RIDE_TURN = 8;
    static final double SWIM_PACE = 0.6, SWIM_PUSH = 9, SWIM_DRAG = 1.6, SWIM_TURN = 5, SURFACE = 8, SINK = -20, SINK_GRAVITY = 0.15;
    static final Vec3[] DOWN, RING;
    static final double[] WRAP_DEPTHS = { 1.15, 1.6 };

    static {
        List<Vec3> down = new ArrayList<>(), ring = new ArrayList<>();
        down.add(new Vec3(0, 0, -1));
        for (int i = 0; i <= 7; i++) {
            double a = i / 8.0 * Math.PI * 2;
            Vec3 h = new Vec3(Math.cos(a), Math.sin(a), 0);
            down.add(M.norm(h.scale(0.7).subtract(0, 0, 1)));
            down.add(M.norm(h.scale(1.6).subtract(0, 0, 1)));
            ring.add(h);
        }
        DOWN = down.toArray(new Vec3[0]);
        RING = ring.toArray(new Vec3[0]);
    }

    /** ENT:Trace(from, to, mask): blocks only (it skips players, NPCs, ragdolls and debris). */
    Trace.Hit trace(Vec3 from, Vec3 to) {
        return Trace.line(level(), from, to);
    }

    Trace.Hit trace(Vec3 from, Vec3 to, Trace.Mask mask) {
        return Trace.line(level(), from, to, mask);
    }

    /** ENT:Resize() */
    void resize() {
        double size = size();
        if (size == scale) return;
        scale = size;
        bodyHeight = baseHeight * size;
        refreshDimensions();
        placeBox();
    }

    /** The entity sits so its hit box is centred on the body point. */
    void placeBox() {
        double r = hitRadius();
        setPos(pos.x, pos.y - r, pos.z);
    }

    /** ENT:SenseSurface(pos, fwd, left, up, move) -> {normal, point, grip} or null when nothing grips. */
    Object[] senseSurface(Vec3 p, Vec3 fwd, Vec3 left, Vec3 up, Vec3 move) {
        double h = bodyHeight;
        double reach = h * PROBE_REACH;
        double[] acc = new double[7]; // normal xyz, point xyz, grip
        boolean debug = Settings.on("debug_probes") || Settings.on("debug");
        boolean ridden = rider() != null;
        class Probe {
            boolean probe(Vec3 from, Vec3 dir, double len, double weight) {
                Trace.Hit tr = trace(from, from.add(dir.scale(len * M.U)));
                if (!tr.hit || tr.startSolid || tr.noDraw) return false;
                if (tr.isSwinging()) return false;
                if (ridden && tr.normal.y < RIDDEN_GRIP) return false;
                if (debug) Debug.probe(CrawlerBody.this, from, tr.pos);
                double near = 1 - Math.min(1, tr.pos.distanceTo(p) / (reach * M.U));
                double w = weight * near * near;
                if (gap != null && tr.normal.dot(gap) < FACING_DOT) w *= GAP_GRIP;
                acc[0] += tr.normal.x * w;
                acc[1] += tr.normal.y * w;
                acc[2] += tr.normal.z * w;
                acc[3] += tr.pos.x * w;
                acc[4] += tr.pos.y * w;
                acc[5] += tr.pos.z * w;
                acc[6] += w;
                return true;
            }
        }
        Probe pr = new Probe();
        int downHits = 0;
        for (Vec3 d : DOWN) {
            if (pr.probe(p, world(d, fwd, left, up), reach, 1)) downHits++;
        }
        for (Vec3 d : RING) {
            Vec3 dir = world(d, fwd, left, up);
            pr.probe(p, dir, h * 1.5, Math.max(0.25, dir.dot(move)));
        }
        if (downHits < DOWN.length * 0.6) {
            for (double depth : WRAP_DEPTHS) {
                Vec3 below = p.subtract(up.scale(h * depth * M.U));
                for (Vec3 d : RING) {
                    Vec3 dir = world(d, fwd, left, up);
                    pr.probe(below.add(dir.scale(h * 1.3 * M.U)), dir.scale(-1), h * 1.3, Math.max(0.3, dir.dot(move)));
                }
            }
        }
        if (acc[6] <= 0) return null;
        return new Object[] { M.norm(new Vec3(acc[0], acc[1], acc[2])), new Vec3(acc[3], acc[4], acc[5]).scale(1 / acc[6]), acc[6] };
    }

    static Vec3 world(Vec3 v, Vec3 fwd, Vec3 left, Vec3 up) {
        return fwd.scale(v.x).add(left.scale(v.y)).add(up.scale(v.z));
    }

    /** ENT:Headroom(pos, up, height, dir) -> {room (units), gap dir or null} */
    Object[] headroom(Vec3 p, Vec3 up, double height, Vec3 dir) {
        double h = bodyHeight;
        Vec3 floor = p.subtract(up.scale(height * M.U));
        boolean squeeze = Settings.on("squeeze");
        double room = Double.POSITIVE_INFINITY, ceiling = h + ROOM_PAD;
        if (squeeze) {
            Trace.Hit tr = trace(floor.add(up.scale(M.U)), floor.add(up.scale(ceiling * M.U)));
            if (tr.hit && !tr.startSolid) {
                ceiling = tr.pos.subtract(floor).dot(up) / M.U;
                room = Math.max(ceiling * 0.5, ceiling - ROOM_PAD);
            }
        }
        if (dir == null) return new Object[] { room, null };
        for (int i = 0; i < LEVELS.length; i++) {
            double k = LEVELS[i];
            if (i > 0 && !squeeze) break;
            Vec3 from = floor.add(up.scale(h * k * M.U));
            if (h * k < ceiling) {
                Trace.Hit tr = trace(from, from.add(dir.scale(h * AHEAD * M.U)));
                if (i == 0 && tr.hit && !tr.startSolid) bash(tr, tr.pos);
                if (!tr.hit) return new Object[] { i > 0 ? Math.min(room, h * k) : room, dir };
            }
        }
        return new Object[] { room, null };
    }

    /** ENT:Wet(at) */
    boolean wet(Vec3 at) {
        return Trace.wet(level(), at);
    }

    /** ENT:SafeMove(from, to) */
    Vec3 safeMove(Vec3 from, Vec3 to) {
        Trace.Hit tr = trace(from, to);
        if (!tr.hit) return to;
        bash(tr, tr.pos);
        if (tr.startSolid) return from;
        vel = vel.subtract(tr.normal.scale(Math.min(0, vel.dot(tr.normal))));
        return tr.pos.add(tr.normal.scale(M.U));
    }

    /** ENT:Crawl(dt) */
    void crawl(double dt) {
        double h = bodyHeight;
        Vec3 p = pos;
        Vec3 up = bodyUp, fwd = facing;
        Vec3 move = vel.lengthSqr() > sq(10) ? M.norm(vel) : fwd;
        Object[] sensed = senseSurface(p, fwd, up.cross(fwd), up, move);
        Vec3 normal = sensed == null ? Vec3.ZERO : (Vec3) sensed[0];
        Vec3 anchor = sensed == null ? Vec3.ZERO : (Vec3) sensed[1];
        double grip = sensed == null ? 0 : (double) sensed[2];

        boolean loose = grip < (falling ? REGRIP : GRIP);
        boolean held = now < letGoUntil;
        falling = loose || held;
        boolean wet = wet(p);

        Vec3 target = null;
        double topSpeed = 0, accel = 0;
        if (!falling || (wet && !held)) {
            Object[] s = steer();
            target = (Vec3) s[0];
            topSpeed = (double) s[1];
            accel = (double) s[2];
        }
        if (!held && now < letGoUntil) {
            held = true;
            falling = true;
        }
        boolean swimming = isSwimmingNow();
        boolean swim = wet && !held && (loose || (target == null && swimming)
            || (target != null && wet(target) && (swimming || target.subtract(p).dot(up) > h * 0.5 * M.U)));
        setSwimmingNow(swim);

        double speed = vel.length() / M.U;
        double rush = Math.max(1, speed / RUSH_SPEED);
        double crouch = M.clamp((speed - CROUCH_LO) / (CROUCH_HI - CROUCH_LO), 0, 1) * CROUCH_K;

        if (swim) {
            falling = false;
            gap = null;
            double u = stroke(getSeed(), now)[1];
            boolean push = target != null && u < STROKE_PUSH;
            Vec3 want = new Vec3(0, SINK * M.U, 0);
            if (target != null) {
                Vec3 to = target.subtract(p);
                want = push ? M.norm(to).scale(topSpeed * SWIM_PACE * M.clamp((to.length() / M.U - 24) / (h * 1.5), 0, 1)) : Vec3.ZERO;
            }
            vel = M.lerp(M.ease(dt, push ? SWIM_PUSH : SWIM_DRAG), vel, want);
            Vec3 step = p.add(vel.scale(dt));
            if (vel.y > 0 && !wet(step.add(0, SURFACE * M.U, 0))) {
                vel = new Vec3(vel.x, 0, vel.z);
                step = p.add(vel.scale(dt));
            }
            p = safeMove(p, step);
            if (vel.lengthSqr() > sq(20)) fwd = M.norm(M.lerp(M.ease(dt, SWIM_TURN), fwd, M.norm(vel)));
            up = up.subtract(fwd.scale(up.dot(fwd)));
            if (up.lengthSqr() < 1e-4) up = M.anyUp(fwd);
            up = M.norm(up);
        } else if (!falling) {
            Vec3[] t = M.turn(up, fwd, normal, M.ease(dt, STICK_RATE * rush));
            up = t[0];
            fwd = t[1];

            Vec3 wish = Vec3.ZERO;
            if (target != null) {
                Vec3 to = target.subtract(p);
                Vec3 flat = to.subtract(up.scale(to.dot(up)));
                double along = flat.length() / M.U;
                if (puppeting && along < to.length() / M.U * 0.3) {
                    flat = fwd;
                    along = h * 3;
                }
                wish = M.norm(flat).scale(topSpeed * M.clamp((along - 24) / (h * 1.5), 0, 1));
            }

            double height = p.subtract(anchor).dot(normal) / M.U;
            Vec3 dir = wish.lengthSqr() > sq(1) ? M.norm(wish) : null;
            Object[] hr = headroom(p, normal, height, dir);
            double rm = (double) hr[0];
            if (dir != null) {
                gap = (Vec3) hr[1];
                gapAt = now;
            } else if (now - gapAt > GAP_HOLD) {
                gap = null;
            }
            rm = M.clamp(rm, ROOM_MIN, h);
            room = M.lerp(M.ease(dt, rm < room ? DUCK_RATE : RISE_RATE), room, rm);
            double squeeze = M.round(1 - room / h, 2);
            if (squeeze != getSqueeze()) setSqueeze(squeeze);
            wish = wish.scale(Math.max(SQUEEZED, Math.min(1, room / baseHeight)));

            vel = M.lerp(M.ease(dt, accel), vel, wish);
            vel = vel.subtract(up.scale(vel.dot(up)));

            double err = Math.min(h * (1 - crouch), room) - height;
            p = safeMove(p, p.add(vel.scale(dt)).add(normal.scale(err * M.U * M.ease(dt, HOLD_RATE * rush))));
        } else {
            gap = null;
            Vec3[] t = M.turn(up, fwd, M.UP, M.ease(dt, 3));
            up = t[0];
            fwd = t[1];
            vel = vel.subtract(0, GRAVITY * M.U * (wet ? SINK_GRAVITY : 1) * dt, 0);
            if (wet) vel = vel.scale(Math.exp(-dt * SWIM_DRAG));
            Vec3 want = p.add(vel.scale(dt));
            p = safeMove(p, want);
            if (!p.equals(want)) vel = vel.scale(Math.exp(-dt * 6));
        }

        if (!falling && !swim && rideFacing != null) {
            // ridden: it faces the way its rider is facing, whichever way it's going (it can strafe)
            fwd = M.lerp(M.ease(dt, RIDE_TURN), fwd, rideFacing);
        } else if (!falling && !swim && vel.lengthSqr() > sq(10)) {
            fwd = M.lerp(M.ease(dt, 6 * rush), fwd, M.norm(vel));
        }
        fwd = fwd.subtract(up.scale(fwd.dot(up)));
        if (fwd.lengthSqr() < 1e-4) fwd = M.anyUp(up);
        fwd = M.norm(fwd);

        bodyUp = up;
        facing = fwd;
        pos = p;
        placeBox();
    }

    /** (units per second)^2 in blocks per second, for the Lua's LengthSqr() thresholds. */
    static double sq(double units) {
        return units * units * M.U * M.U;
    }

    /** Sends the frame (SetAngles(fwd:AngleEx(up))) once per tick. */
    void syncFrame() {
        entityData.set(BODY_UP, new Vector3f((float) bodyUp.x, (float) bodyUp.y, (float) bodyUp.z));
        entityData.set(FACING, new Vector3f((float) facing.x, (float) facing.y, (float) facing.z));
        float yaw = (float) Math.toDegrees(Math.atan2(-facing.x, facing.z));
        setYRot(yaw);
        setYHeadRot(yaw);
        yBodyRot = yaw;
    }

    // ---- what the brain and the attacks provide ----
    boolean puppeting;

    /** ENT:Steer() -> {target (or null), topSpeed (blocks/s), accel} */
    abstract Object[] steer();

    /** ENT:Bash(ent, at): force doors, tear through props. */
    abstract void bash(Trace.Hit tr, Vec3 at);

    public boolean isServer() {
        return level() instanceof ServerLevel;
    }

    /** ent.Master: the player who spawned it (puppet mode follows their aim; its eggs are theirs). */
    public void setMaster(net.minecraft.world.entity.player.Player p) {
        master = p == null ? null : p.getUUID();
    }
}
