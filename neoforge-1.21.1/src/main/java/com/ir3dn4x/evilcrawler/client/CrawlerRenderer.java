package com.ir3dn4x.evilcrawler.client;

import com.ir3dn4x.evilcrawler.M;
import com.ir3dn4x.evilcrawler.Morph;
import com.ir3dn4x.evilcrawler.Settings;
import com.ir3dn4x.evilcrawler.Trace;
import com.ir3dn4x.evilcrawler.entity.Corpse;
import com.ir3dn4x.evilcrawler.entity.CrawlerBody;
import com.ir3dn4x.evilcrawler.entity.EvilCrawler;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/** cl_init.lua: the crawler's legs, worked out and drawn every frame on the client. */
public final class CrawlerRenderer extends EntityRenderer<EvilCrawler> {
    public CrawlerRenderer(EntityRendererProvider.Context ctx) {
        super(ctx);
        this.shadowRadius = 0;
    }

    @Override
    public ResourceLocation getTextureLocation(EvilCrawler e) {
        return Flesh.TEXTURE;
    }

    static final double U = M.U;
    static final double LEAD_TIME = 0.18, SNAP_GAP = 0.5, MAX_AIRBORNE = 0.4, SKITTER_LO = 400, SKITTER_HI = 1000, SKITTER_K = 0.6;
    static final double MAX_LEAD = 0.9, FOOT_SOUND_GAP = 0.03, THREAT_ARC = 35;
    static final int IK_ITERATIONS = 3;
    static final double LOD_DISTANCE = 1500, MIN_SHRINK = 0.3, SWIM_STILL = 60, SWIM_FAST = 250, SWIM_OPEN = 0.65;
    static final double STAB_DEPTH = 10, SWALLOW_GAP_LO = 1.2, SWALLOW_GAP_HI = 2.2, CURL = 0.25, SPRAWL = 0.85, DEATH_CURL = 1.5;
    static final int COIL_POINTS = 26, REACH_POINTS = 8;
    static final double SWELL_RATE = 0.1;
    static final int MAX_MEALS = 40;
    static final double MEAL_GAIN = 0.03, MEAL_FILL = 3;
    static final double[] SWEEP = { Math.toRadians(20), Math.toRadians(55), Math.toRadians(90), Math.toRadians(125), Math.toRadians(160), Math.toRadians(-35) };
    static final double[] WRAP = { 0, 0.3, 0.6 };
    static final double GROPE = 1.5, SEEK_GAP = 0.15;
    static final int STRANDS = 11, STRAND_POINTS = 12, MOUTH_TIPS = 7;
    static final double MOUTH_THETA = 0.8 * Math.PI, TAKEN_SWELL = 0.04, HEAVE = 0.22, HEAVE_TIME = 1.6, LUMP_HEAVE = 0.25, BULGE = 0.35;
    static final double[] MOOD_AGITATION = { 0, 0.45, 1 };
    static final double[] BONE = { 170, 160, 145 }, BLOOD = { 80, 6, 8 }, HOT = { 255, 60, 15 }, WHITE_HOT = { 255, 210, 140 };
    static final SoundEvent[] FOOT_SOUNDS = { SoundEvents.SPIDER_STEP, SoundEvents.BONE_BLOCK_STEP, SoundEvents.SPIDER_STEP, SoundEvents.SILVERFISH_STEP };
    static final Vec3 PLAYER_CHEST = new Vec3(0, 46 * U, 0);

    static int roleCount(int act) {
        return switch (act) {
            case CrawlerBody.ACT_STRIKE, CrawlerBody.ACT_DRAG, CrawlerBody.ACT_GRAPPLE -> 1;
            case CrawlerBody.ACT_FEED -> 1 + CrawlerBody.FEEDERS;
            case CrawlerBody.ACT_SEAR -> 4;
            default -> 0;
        };
    }

    record Role(int index, int count) {}

    /** LimbState */
    static final class Limb {
        Vec3[] points;
        Vec3 twitch = Vec3.ZERO;
        double raise, wrap, blood, t, work, soughtUntil;
        final List<Double> lumps = new ArrayList<>();
        Vec3 target, foot, from, sought, soughtFrom, ring;
        boolean grounded, stepping, soughtGrounded;
        Map<Long, String> bites;
        long biteN = Long.MIN_VALUE;
        int biteStage = -1;
        double nextSwallow = Double.NaN, holdSince = Double.NaN;
        Vec3[] coil, display;
        double[] lengths;
    }

    /** Everything the client keeps per crawler. */
    public static final class State {
        String grownFrom;
        Morph morph;
        Map<Morph.Leg, Limb> limbs;
        double swelling = Double.NaN, swelledAt = Double.NaN, lastUpdate = -1, churn, agitation, nextFootSound;
        int meals = -1;
        Vec3 smoothVel = Vec3.ZERO, lastPos, lastFeel;
        int rolesAct = -1, rolesVictim = -2;
        double rolesStart = Double.NaN;
        Map<Morph.Leg, Role> roles = new IdentityHashMap<>();
        Morph.Leg striker;
        long lastStroke = Long.MIN_VALUE;
        final List<double[]> heaves = new ArrayList<>();
        int seenTaken = -1;
        double bodyHeight = 64;
        // the frame the legs were last drawn in
        Vec3 pos = Vec3.ZERO, fwd = new Vec3(1, 0, 0), left = new Vec3(0, 0, 1), up = M.UP;
        boolean near;
    }

    static State state(EvilCrawler e) {
        if (!(e.limbs instanceof State)) e.limbs = new State();
        return (State) e.limbs;
    }

    static final RandomSource RNG = RandomSource.create();

    static double rand(double a, double b) {
        return a + RNG.nextDouble() * (b - a);
    }

    /** ENT:Creature(): the morph, swelling toward its size. */
    static Morph creature(EvilCrawler e, State st, double now) {
        int seed = e.getSeed();
        if (seed == 0) return null;
        String grown = seed + (e.getRunt() ? "r" : "");
        if (!grown.equals(st.grownFrom)) {
            st.grownFrom = grown;
            st.morph = Morph.grow(seed, e.legShare());
            st.limbs = null;
            st.meals = -1;
            st.swelling = Double.NaN;
        }
        Morph morph = st.morph;
        double size = e.size();
        if (Double.isNaN(st.swelling)) st.swelling = size;
        st.swelling = M.approach(st.swelling, size, (now - (Double.isNaN(st.swelledAt) ? now : st.swelledAt)) * SWELL_RATE);
        st.swelledAt = now;
        if (morph.size != st.swelling) morph.swell(st.swelling);
        st.bodyHeight = morph.height;
        gorge(st, morph, (Settings.get("grow") > 0 || Settings.on("integrate")) ? Math.min(e.getGorged(), MAX_MEALS) : 0, now);
        return morph;
    }

    /** ENT:Gorge(morph, meals, now) */
    static void gorge(State st, Morph morph, int meals, double now) {
        int had = Math.max(st.meals, 0);
        if (meals == st.meals) return;
        boolean first = st.meals < 0;
        if (meals < had || morph.meals == null) {
            morph.meals = new double[0];
            had = 0;
        }
        double born = first ? -1e9 : now;
        double[] m = java.util.Arrays.copyOf(morph.meals, meals);
        for (int k = had; k < meals; k++) m[k] = born;
        morph.meals = m;
        st.meals = meals;
    }

    static Vec3 rot(Vec3 v, Vec3 axis, double deg) {
        return M.rotate(v, axis, Math.toRadians(deg));
    }

    static Vec3 entityCenter(Entity e, float partial) {
        if (e instanceof EvilCrawler c) return c.renderBody(partial);
        Vec3 p = e.getPosition(partial);
        return p.add(0, e.getBbHeight() / 2, 0);
    }

    static Vec3 corpseMiddle(Corpse c, float partial) {
        return c.getPosition(partial).add(0, 0.15, 0);
    }

    /** Bone(ent, name): where a ValveBiped bone would be, or null if it has none. */
    static Vec3 bone(Entity e, String name, float partial) {
        if (e instanceof Corpse c) {
            if (!c.isHumanoid()) return null;
            return c.bone(name, corpseMiddle(c, partial), c.axis());
        }
        return null;
    }

    static Vec3 chest(Entity e, float partial) {
        if (e instanceof Player) return e.getPosition(partial).add(PLAYER_CHEST);
        if (e instanceof Corpse c) {
            Vec3 b = bone(c, "Spine2", partial);
            return b != null ? b : corpseMiddle(c, partial);
        }
        return entityCenter(e, partial);
    }

    static int currentPart(Entity e) {
        return e instanceof Corpse c ? c.currentPart() : 0;
    }

    static Vec3 grip(Entity e, float partial) {
        int part = e instanceof Player ? 0 : currentPart(e);
        if (part > 1) {
            Vec3 b = bone(e, CrawlerBody.PARTS[part - 1].grip[0], partial);
            if (b != null) return b;
        }
        return chest(e, partial);
    }

    /** ENT:AssignRoles(...): which legs strike, hold and feed. */
    static Map<Morph.Leg, Role> assignRoles(State st, Morph morph, int act, Entity victim, Vec3 pos, Vec3 fwd, Vec3 left, Vec3 jab, float partial) {
        Map<Morph.Leg, Role> roles = new IdentityHashMap<>();
        if (act == CrawlerBody.ACT_NONE || (victim == null && jab == null)) return roles;
        Vec3 d = (jab != null ? jab : entityCenter(victim, partial)).subtract(pos);
        double yaw = Math.toDegrees(Math.atan2(d.dot(left), d.dot(fwd)));
        List<Morph.Leg> order = new ArrayList<>(morph.legs);
        order.sort((a, b) -> Double.compare(Math.abs(M.angleDiff(a.angle, yaw)), Math.abs(M.angleDiff(b.angle, yaw))));
        if (act == CrawlerBody.ACT_STRIKE) {
            st.striker = order.get(0);
        } else if (st.striker != null && order.remove(st.striker)) {
            order.add(0, st.striker);
        }
        int count = Math.min(roleCount(act), order.size() - 3);
        for (int k = 1; k <= count; k++) roles.put(order.get(k - 1), new Role(k, count));
        return roles;
    }

    /** BitePose(...) -> {point, n, u} */
    static Object[] bitePose(Entity victim, int seed, int k, double t, Vec3 up, double now, Morph.Leg limb, Map<Long, String> bites, float partial) {
        double[] nu = CrawlerBody.biteCycle(k, t);
        long n = (long) nu[0];
        double u = nu[1];
        Vec3 center = victim instanceof Corpse c ? corpseMiddle(c, partial) : entityCenter(victim, partial);
        int part = currentPart(victim);
        Vec3[] spot = new Vec3[3];
        java.util.function.LongFunction<Vec3[]> spotOf = m -> {
            String name = bites.get(m);
            if (name == null) {
                name = CrawlerBody.biteBone(seed, k, m, part);
                bites.put(m, name);
            }
            Vec3 p = bone(victim, name, partial);
            if (p == null) p = center;
            Vec3 side = p.subtract(center);
            side = side.subtract(up.scale(side.dot(up)));
            side = side.lengthSqr() > U * U ? M.norm(side) : M.anyRight(up);
            double a = k * Math.PI * 0.5 + m * 0.6;
            side = side.scale(Math.cos(a)).add(up.cross(side).scale(Math.sin(a)));
            return new Vec3[] { p.add(side.scale(3 * U)), p.add(up.scale(45 * U)).add(side.scale(12 * U)), side };
        };
        Vec3[] cur = spotOf.apply(n);
        Vec3 biteAt = cur[0], out = cur[1], side = cur[2];
        Vec3 from = spotOf.apply(n - 1)[1];
        bites.remove(n - 3);
        if (Settings.on("integrate")) {
            Vec3 laid = biteAt.add(up.scale(16 * U)).add(side.scale(20 * U));
            if (u < CrawlerBody.BITE_IN) {
                return new Object[] { M.lerp(M.smooth(u / CrawlerBody.BITE_IN), from, laid).add(M.wobble(now * 4, limb.phase, limb.freq).scale(2 * U)), n, u };
            } else if (u < CrawlerBody.BITE_RIP) {
                double f = (u - CrawlerBody.BITE_IN) / (CrawlerBody.BITE_RIP - CrawlerBody.BITE_IN);
                return new Object[] { M.lerp(M.smooth(f), laid, biteAt.add(side.scale(4 * U))).add(M.wobble(now * 7, limb.phase, limb.freq).scale(2 * U)), n, u };
            }
            double f = (u - CrawlerBody.BITE_RIP) / (1 - CrawlerBody.BITE_RIP);
            return new Object[] { M.lerp(M.smooth(f), biteAt.add(side.scale(4 * U)), biteAt.add(up.scale(30 * U)).add(side.scale(10 * U))), n, u };
        }
        Vec3 cocked = biteAt.add(up.scale(38 * U)).add(side.scale(14 * U));
        Vec3 deep = biteAt.add(M.norm(biteAt.subtract(cocked)).scale(STAB_DEPTH * U));
        if (u < CrawlerBody.BITE_JAB) {
            double f = u / CrawlerBody.BITE_JAB;
            return new Object[] { M.lerp(M.smooth(f), from, cocked).add(M.wobble(now * 11, limb.phase, limb.freq).scale(2.5 * f * U)), n, u };
        } else if (u < CrawlerBody.BITE_IN) {
            double f = (u - CrawlerBody.BITE_JAB) / (CrawlerBody.BITE_IN - CrawlerBody.BITE_JAB);
            return new Object[] { M.lerp(f * f, cocked, deep), n, u };
        } else if (u < CrawlerBody.BITE_RIP) {
            return new Object[] { deep.add(M.wobble(now * 30, limb.phase, limb.freq).scale(1.5 * U)), n, u };
        }
        double f = (u - CrawlerBody.BITE_RIP) / (1 - CrawlerBody.BITE_RIP);
        return new Object[] { M.lerp(1 - Math.pow(1 - f, 3), deep, out), n, u };
    }

    /** GripAxis(body) -> {a, b, r (units)} */
    static Object[] gripAxis(Entity body, float partial) {
        if (body instanceof Player) {
            Vec3 feet = body.getPosition(partial);
            return new Object[] { feet.add(0, 12 * U, 0), feet.add(0, 58 * U, 0), 11.0 };
        }
        int part = currentPart(body);
        if (part > 1) {
            Vec3 top = bone(body, CrawlerBody.PARTS[part - 1].grip[0], partial);
            Vec3 lf = bone(body, "L_Foot", partial), rf = bone(body, "R_Foot", partial);
            if (top != null && lf != null && rf != null) return new Object[] { top, lf.add(rf).scale(0.5), 7.0 };
        }
        Vec3 pelvis = bone(body, "Pelvis", partial), neck = bone(body, "Neck1", partial);
        if (pelvis != null && neck != null) return new Object[] { pelvis, neck, 9.0 };
        Vec3 c = body instanceof Corpse cc ? corpseMiddle(cc, partial) : entityCenter(body, partial);
        return new Object[] { c.subtract(0, 14 * U, 0), c.add(0, 14 * U, 0), 9.0 };
    }

    /** Girth(body) */
    static Object[] girth(Entity body, float partial) {
        if (body instanceof Player) return gripAxis(body, partial);
        Vec3 c = body instanceof Corpse cc ? corpseMiddle(cc, partial) : entityCenter(body, partial);
        double h = body instanceof Corpse cc ? cc.victimDims().y : body.getBbHeight();
        double w = body instanceof Corpse cc ? cc.victimDims().x : body.getBbWidth();
        return new Object[] { c.subtract(0, h * 0.3, 0), c.add(0, h * 0.3, 0), w / U * 0.5 };
    }

    /** Coil(st, leg, role, root, a, b, r, bulge, t): the leg wound round what it's holding. */
    static void coil(Limb st, Morph.Leg leg, Role role, Vec3 root, Vec3 a, Vec3 b, double r, Vec3 bulge, double t) {
        if (root.distanceToSqr(b) < root.distanceToSqr(a)) {
            Vec3 x = a;
            a = b;
            b = x;
        }
        Vec3 axis = b.subtract(a);
        double span = axis.length();
        axis = axis.scale(1 / Math.max(span, U));
        Vec3 u = axis.cross(bulge);
        if (u.lengthSqr() < 1e-4) u = M.anyRight(axis);
        u = M.norm(u);
        Vec3 v = axis.cross(u);
        r = (r + leg.width * 0.6) * U;
        double climb = M.clamp(t / CrawlerBody.WRAP_TIME, 0, 1);
        double turns = 2 + (leg.phase % 1) * 0.8;
        double spin = role.index() % 2 == 0 ? 1 : -1;
        double theta0 = leg.phase;
        Vec3 entry = a.add(u.scale(Math.cos(theta0)).add(v.scale(Math.sin(theta0))).scale(r));
        Vec3 mid = root.add(entry).scale(0.5).add(bulge.scale(root.distanceTo(entry) * 0.3));
        if (st.coil == null) st.coil = new Vec3[COIL_POINTS];
        Vec3[] pts = st.coil;
        for (int i = 0; i < REACH_POINTS; i++) {
            double f = i / (double) REACH_POINTS;
            pts[i] = root.scale((1 - f) * (1 - f)).add(mid.scale(2 * (1 - f) * f)).add(entry.scale(f * f));
        }
        int helix = COIL_POINTS - REACH_POINTS;
        for (int i = 0; i < helix; i++) {
            double f = i / (double) (helix - 1) * climb;
            double theta = theta0 + spin * f * turns * Math.PI * 2;
            pts[REACH_POINTS + i] = a.add(axis.scale(span * f)).add(u.scale(Math.cos(theta)).add(v.scale(Math.sin(theta))).scale(r));
        }
    }

    /** ENT:Seek(root, rest, up, reach): wraps round an edge, or gropes for a surface. reach in units. */
    static Object[] seek(net.minecraft.world.level.Level level, double h, Vec3 root, Vec3 rest, Vec3 up, double reach) {
        for (double k : WRAP) {
            Vec3 depth = up.scale((h + 12 + reach * k) * U);
            Trace.Hit tr = Trace.line(level, rest.subtract(depth), root.subtract(depth));
            if (tr.hit && !tr.startSolid && tr.pos.distanceToSqr(root) < reach * reach * U * U) return new Object[] { tr.pos, true };
        }
        Vec3 out = rest.subtract(root);
        out = M.norm(out.subtract(up.scale(out.dot(up))));
        Vec3 grope = null;
        double best = Double.POSITIVE_INFINITY;
        for (double a : SWEEP) {
            Vec3 dir = out.scale(Math.cos(a)).subtract(up.scale(Math.sin(a)));
            Trace.Hit tr = Trace.line(level, root, root.add(dir.scale(reach * GROPE * U)));
            if (tr.hit && !tr.startSolid) {
                double d = tr.fraction * GROPE;
                if (d < 1) return new Object[] { tr.pos, true };
                if (d < best) {
                    grope = dir;
                    best = d;
                }
            }
        }
        if (grope != null) return new Object[] { root.add(grope.scale(reach * U)), false };
        return new Object[] { root.add(M.norm(out.scale(0.4).subtract(M.UP)).scale(reach * 0.8 * U)), false };
    }

    /** ENT:FootTarget(st, limb, root, rest, up, shrink, now) */
    static Object[] footTarget(net.minecraft.world.level.Level level, double h, Limb st, Morph.Leg limb, Vec3 root, Vec3 rest, Vec3 up, double shrink, double now) {
        Trace.Hit tr = Trace.line(level, root, rest);
        if (tr.hit) return new Object[] { tr.pos, true };
        tr = Trace.line(level, rest, rest.subtract(up.scale(h * 1.6 * U)));
        if (tr.hit) return new Object[] { tr.pos, true };
        double slack = limb.stepDistance * shrink * 0.3 * U;
        if (st.sought != null && now < st.soughtUntil && st.soughtFrom.distanceToSqr(rest) < slack * slack) return new Object[] { st.sought, st.soughtGrounded };
        Object[] s = seek(level, h, root, rest, up, limb.length * shrink * 0.95);
        st.sought = (Vec3) s[0];
        st.soughtGrounded = (boolean) s[1];
        st.soughtFrom = rest;
        st.soughtUntil = now + SEEK_GAP;
        return s;
    }

    static Vec3 lift(Vec3 p, Trace.Hit tr, double gap) {
        return p.add(tr.normal.scale(gap * U - p.subtract(tr.pos).dot(tr.normal)));
    }

    /** ENT:Unclip(pts, gap): pushes the leg's joints back out of walls. */
    static void unclip(net.minecraft.world.level.Level level, Vec3[] pts, double gap) {
        for (int i = 1; i < pts.length - 1; i++) {
            Trace.Hit tr = Trace.line(level, pts[i - 1], pts[i]);
            if (tr.hit && !tr.startSolid) pts[i] = lift(pts[i], tr, gap);
            tr = Trace.line(level, pts[i + 1], pts[i]);
            if (tr.hit && !tr.startSolid) pts[i] = lift(pts[i], tr, gap);
        }
    }

    static boolean neighboursPlanted(State s, Morph.Leg leg) {
        for (Morph.Leg other : leg.neighbours) {
            Limb st = s.limbs.get(other);
            if (st != null && st.stepping) return false;
        }
        return true;
    }

    /** Pose(st, limb, root, target, bow, t, shake, shrink) */
    static void pose(Limb st, Morph.Leg limb, Vec3 root, Vec3 target, Vec3 bow, double t, double shake, double shrink) {
        int n = limb.segments + 1;
        if (st.points == null || st.points.length != n) st.points = new Vec3[n];
        Vec3[] pts = st.points;
        double wobble = limb.length * shake * shrink;
        double[] lengths = new double[limb.lengths.length];
        for (int i = 0; i < lengths.length; i++) lengths[i] = limb.lengths[i] * (shrink < 1 ? shrink : 1) * U;
        for (int i = 0; i < n; i++) {
            double f = i / (double) (n - 1);
            double arch = Math.sin(f * Math.PI);
            Vec3 noise = M.wobble(t, limb.phase + (i + 1) * 1.9, limb.freq).scale(wobble * U).add(st.twitch.scale(U));
            pts[i] = M.lerp(f, root, target).add(bow.add(noise).scale(arch));
        }
        Morph.solveChain(pts, lengths, root, target, IK_ITERATIONS);
    }

    static Vec3[] resample(Vec3[] pts, int m, Vec3[] out) {
        int n = pts.length;
        if (out == null || out.length != m) out = new Vec3[m];
        for (int i = 0; i < m; i++) {
            double u = i / (double) (m - 1) * (n - 1);
            int seg = Math.min((int) Math.floor(u), n - 2);
            out[i] = M.catmullRom(pts[Math.max(seg - 1, 0)], pts[seg], pts[seg + 1], pts[Math.min(seg + 2, n - 1)], u - seg);
        }
        return out;
    }

    static void play(net.minecraft.world.level.Level level, Vec3 at, SoundEvent s, double dbLevel, double pitch, double vol) {
        float v = (float) (Math.pow(2, (dbLevel - 75) / 10.0) * vol);
        level.playLocalSound(at.x, at.y, at.z, s, SoundSource.HOSTILE, v, (float) M.clamp(pitch / 100, 0.5, 2), false);
    }

    /** ENT:UpdateLimbs() */
    static void updateLimbs(EvilCrawler e, State s, double now, Vec3 pos, Vec3 fwd, Vec3 up, float partial) {
        Morph morph = creature(e, s, now);
        if (morph == null) return;
        double dt = now - s.lastUpdate;
        if (dt <= 0) return;
        s.lastUpdate = now;
        var level = e.level();
        double h = s.bodyHeight;

        if (s.limbs == null || dt > SNAP_GAP) {
            s.limbs = new IdentityHashMap<>();
            s.smoothVel = Vec3.ZERO;
            s.lastPos = pos;
            s.churn = 0;
            s.agitation = 0;
        }
        s.smoothVel = M.lerp(Math.min(1, dt * 20), s.smoothVel, pos.subtract(s.lastPos).scale(1 / dt));
        s.lastPos = pos;
        double speed = s.smoothVel.length() / U;

        Entity prey = e.getPrey();
        Vec3 feel = prey != null ? prey.getEyePosition(partial) : null;
        if (feel != null) s.lastFeel = feel;
        s.agitation = M.approach(s.agitation, MOOD_AGITATION[Math.max(0, Math.min(2, e.getMood()))], dt * 0.8);
        double agit = s.agitation;

        int act = e.getAct();
        Entity victim = e.getVictim();
        double actStart = e.getActStart();
        Vec3 jab = act == CrawlerBody.ACT_STRIKE && victim == null ? e.getStabAt() : null;
        boolean limp = act == CrawlerBody.ACT_OUT || act == CrawlerBody.ACT_DEAD;

        if (act == CrawlerBody.ACT_NONE) s.churn += dt * morph.churn * (1 + Math.sin(now * 0.3 + morph.phase)) * (1 + 2 * agit);
        fwd = rot(fwd, up, s.churn);
        Vec3 left = up.cross(fwd);

        int victimId = victim == null ? -1 : victim.getId();
        if (s.rolesAct != act || s.rolesStart != actStart || s.rolesVictim != victimId) {
            s.rolesAct = act;
            s.rolesStart = actStart;
            s.rolesVictim = victimId;
            s.roles = assignRoles(s, morph, act, victim, pos, fwd, left, jab, partial);
        }
        s.pos = pos;
        s.fwd = fwd;
        s.left = left;
        s.up = up;

        Vec3 lead = s.smoothVel.scale(LEAD_TIME);
        double maxLead = h * MAX_LEAD * U;
        if (lead.lengthSqr() > maxLead * maxLead) lead = M.norm(lead).scale(maxLead);
        double skitter = M.clamp((speed - SKITTER_LO) / (SKITTER_HI - SKITTER_LO), 0, 1);
        double hurry = M.clamp(1 - speed * 0.0015, 0.45, 1) * Math.min(1, SKITTER_LO / Math.max(speed, 1));
        double low = 1 - 0.65 * skitter;
        double loud = M.clamp(speed / SKITTER_HI, 0, 1);
        double shake = 0.04 + 0.04 * agit;
        double squeezed = Math.max(MIN_SHRINK / morph.size, 1 - e.getSqueeze());
        Vec3 eye = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        boolean near = eye.distanceToSqr(pos) < Math.pow(LOD_DISTANCE * morph.size * U, 2);
        s.near = near;

        boolean swimming = e.isSwimmingNow() && !limp;
        Vec3 axis = null, lift = null, side = null;
        double stroke = 0;
        if (swimming) {
            axis = speed > SWIM_STILL ? s.smoothVel.scale(1 / s.smoothVel.length()) : fwd;
            lift = up.subtract(axis.scale(up.dot(axis)));
            if (lift.lengthSqr() < 1e-4) lift = M.anyUp(axis);
            lift = M.norm(lift);
            side = axis.cross(lift);
            double[] nu = CrawlerBody.stroke(e.getSeed(), now);
            long n = (long) nu[0];
            double u = nu[1];
            double open = u < CrawlerBody.STROKE_PUSH ? 1 - M.smooth(u / CrawlerBody.STROKE_PUSH) : u < SWIM_OPEN ? 0 : M.smooth((u - SWIM_OPEN) / (1 - SWIM_OPEN));
            double hover = 0.55 + 0.1 * Math.sin(now * 1.5 + morph.phase);
            stroke = M.lerp(M.clamp(speed / SWIM_FAST, 0, 1), hover, open);
            if (n != s.lastStroke && speed > SWIM_STILL) play(level, pos, SoundEvents.GENERIC_SWIM, 60, 70 + RNG.nextInt(21), 0.4);
            s.lastStroke = n;
        }
        double twitchRate = 0.2 + 1.2 * agit;

        Double threatYaw = null;
        if (feel != null && agit > 0.5 && speed < 60) {
            Vec3 d = feel.subtract(pos);
            threatYaw = Math.toDegrees(Math.atan2(d.dot(left), d.dot(fwd)));
        }

        int airborne = 0;
        int maxAirborne = (int) Math.ceil(morph.legs.size() * M.lerp(skitter, MAX_AIRBORNE, SKITTER_K));
        for (Morph.Leg leg : morph.legs) {
            Limb st = s.limbs.get(leg);
            if (st != null && st.stepping) airborne++;
        }

        for (Morph.Leg limb : morph.legs) {
            Limb st = s.limbs.get(limb);
            if (st == null) {
                st = new Limb();
                s.limbs.put(limb, st);
            }
            st.twitch = st.twitch.scale(Math.exp(-dt * 7));
            if (RNG.nextDouble() < dt * twitchRate) st.twitch = M.vectorRand(RNG).scale(limb.length * 0.2);

            Vec3 root = pos.add(fwd.scale(limb.root.x * U)).add(left.scale(limb.root.y * U)).add(up.scale(limb.root.z * U));
            Role role = s.roles.get(limb);
            double shrink = role != null ? 1 : squeezed;
            double yaw = Math.toRadians(limb.angle);
            Vec3 out = fwd.scale(Math.cos(yaw)).add(left.scale(Math.sin(yaw)));
            Vec3 rest = pos.add(out.scale(limb.length * limb.spread * shrink * U)).add(lead);
            Object[] ft = footTarget(level, h, st, limb, root, rest, up, shrink, now);
            Vec3 target = (Vec3) ft[0];
            boolean grounded = (boolean) ft[1];
            if (!grounded) target = target.add(M.wobble(now * 2, limb.phase, limb.freq).scale(limb.length * 0.2 * U));
            st.target = target;
            st.grounded = grounded;
            if (st.foot == null) st.foot = target;

            if (role != null && ((victim == null && jab == null) || (act == CrawlerBody.ACT_FEED && role.index() > 1 && now - actStart < CrawlerBody.PULL_TIME))) {
                role = null;
            }
            if (role != null && st.stepping) {
                st.stepping = false;
                airborne--;
            }

            boolean threatened = threatYaw != null && role == null && !st.stepping && Math.abs(M.angleDiff(limb.angle, threatYaw)) < THREAT_ARC;
            st.raise = M.approach(st.raise, threatened ? 1 : 0, dt * 2.5);

            if (limp) {
                Vec3 flat = pos.add(out.scale(limb.length * SPRAWL * U));
                Trace.Hit tr = Trace.line(level, flat.add(up.scale(limb.length * 0.3 * U)), flat.subtract(up.scale(limb.length * U)));
                st.foot = M.lerp(Math.min(1, dt * 5), st.foot, tr.hit ? tr.pos : flat);
                st.stepping = false;
            } else if (swimming) {
                if (st.stepping) {
                    st.stepping = false;
                    airborne--;
                }
                Vec3 ring = side.scale(Math.cos(yaw)).add(lift.scale(Math.sin(yaw)));
                double open = M.clamp(stroke + (limb.phase % 1 - 0.5) * 0.1, 0, 1);
                Vec3 trail = pos.subtract(axis.scale(limb.length * 0.85 * U)).add(ring.scale(limb.length * 0.2 * U));
                Vec3 flare = pos.add(axis.scale(limb.length * 0.1 * U)).add(ring.scale(limb.length * 0.65 * U));
                st.foot = M.lerp(open, trail, flare).add(M.wobble(now * 3, limb.phase, limb.freq).scale(limb.length * 0.05 * U));
                st.ring = ring;
            } else if (st.stepping) {
                st.t += dt / (limb.stepTime * hurry);
                if (st.t >= 1) {
                    st.stepping = false;
                    st.foot = target;
                    airborne--;
                    if (grounded && now >= s.nextFootSound) {
                        s.nextFootSound = now + FOOT_SOUND_GAP;
                        SoundEvent snd = FOOT_SOUNDS[RNG.nextInt(FOOT_SOUNDS.length)];
                        play(level, target, snd, 65 + 12 * loud, limb.pitch / Math.sqrt(morph.size) + RNG.nextInt(21) - 10 + 15 * loud, 0.35 + 0.4 * loud);
                    }
                }
            } else if (role == null && st.raise == 0) {
                if (!grounded) {
                    st.foot = M.lerp(Math.min(1, dt * 6), st.foot, target);
                } else {
                    double drift = st.foot.distanceTo(target) / U;
                    boolean overreach = st.foot.distanceTo(root) / U > limb.length * shrink * 0.97;
                    if (overreach || (drift > limb.stepDistance * shrink && airborne < maxAirborne && neighboursPlanted(s, limb))) {
                        st.stepping = true;
                        st.t = 0;
                        st.from = st.foot;
                        airborne++;
                    }
                }
            }

            Vec3 foot = st.foot;
            if (st.stepping) {
                double t = st.t;
                foot = M.lerp(M.smooth(t), st.from, target).add(up.scale(Math.sin(t * Math.PI) * limb.stepHeight * low * shrink * U));
            }
            if (st.raise > 0 && s.lastFeel != null) {
                Vec3 aim = root.add(M.norm(s.lastFeel.subtract(root)).scale(limb.length * 0.75 * U)).add(up.scale(limb.length * 0.25 * U))
                    .add(M.wobble(now * 3, limb.phase, limb.freq).scale(limb.length * 0.04 * U));
                foot = M.lerp(M.smooth(st.raise), foot, aim);
            }

            if (act == CrawlerBody.ACT_STUN) {
                double t = now - actStart;
                double k = M.smooth(M.clamp(t / 0.12, 0, 1)) * M.smooth(M.clamp((CrawlerBody.STUN_TIME - t) / 0.8, 0, 1));
                Vec3 curled = root.add(foot.subtract(root).scale(CURL)).subtract(up.scale(limb.length * 0.1 * U))
                    .add(M.wobble(now * 26, limb.phase, limb.freq).scale(limb.length * 0.04 * k * U));
                foot = M.lerp(k, foot, curled);
            }
            if (act == CrawlerBody.ACT_DEAD) {
                double k = M.smooth(M.clamp((now - actStart) / DEATH_CURL, 0, 1));
                Vec3 curled = root.add(foot.subtract(root).scale(0.2)).add(up.scale(limb.length * 0.3 * U))
                    .add(M.wobble(now * 30, limb.phase, limb.freq).scale(limb.length * 0.03 * (1 - k) * U));
                foot = M.lerp(k, foot, curled);
            }

            boolean holding = role != null && (((act == CrawlerBody.ACT_DRAG || act == CrawlerBody.ACT_FEED || act == CrawlerBody.ACT_GRAPPLE) && role.index() == 1)
                || act == CrawlerBody.ACT_SEAR);
            if (role != null) {
                if (act == CrawlerBody.ACT_STRIKE) {
                    double t = now - actStart;
                    Vec3 ch = jab != null ? jab : chest(victim, partial);
                    Vec3 away = root.subtract(ch);
                    away = M.norm(away.subtract(up.scale(away.dot(up))));
                    Vec3 cocked = root.add(up.scale(limb.length * 0.55 * U)).add(away.scale(limb.length * 0.2 * U))
                        .add(M.wobble(now * 9, limb.phase, limb.freq).scale(limb.length * 0.015 * U));
                    if (t < CrawlerBody.STRIKE_WINDUP) {
                        foot = M.lerp(M.smooth(t / CrawlerBody.STRIKE_WINDUP), foot, cocked);
                    } else {
                        double f = Math.min(1, (t - CrawlerBody.STRIKE_WINDUP) / CrawlerBody.STRIKE_LUNGE);
                        foot = M.lerp(f * f, cocked, ch.add(M.norm(ch.subtract(root)).scale(8 * U)));
                    }
                } else if (holding) {
                    foot = grip(victim, partial);
                } else if (act == CrawlerBody.ACT_FEED) {
                    if (st.bites == null) st.bites = new HashMap<>();
                    Object[] bp = bitePose(victim, e.getSeed(), role.index() - 1, now - actStart - CrawlerBody.PULL_TIME, up, now, limb, st.bites, partial);
                    Vec3 biteAt = (Vec3) bp[0];
                    long n = (long) bp[1];
                    double u = (double) bp[2];
                    st.work = M.approach(st.work, 1, dt * 3);
                    foot = M.lerp(M.smooth(st.work), foot, biteAt);
                    int stage = u < CrawlerBody.BITE_IN ? 0 : u < CrawlerBody.BITE_RIP ? 1 : 2;
                    if (st.biteN == n && st.biteStage != stage) {
                        if (stage == 1 && !Settings.on("integrate")) st.blood = 1;
                        if (stage == 2) st.lumps.add(now);
                    }
                    st.biteN = n;
                    st.biteStage = stage;
                }
            }
            if (!(role != null && act == CrawlerBody.ACT_FEED)) {
                st.work = 0;
                st.bites = null;
            }

            if (act == CrawlerBody.ACT_FEED && role != null && role.index() == 1 && now - actStart > CrawlerBody.PULL_TIME) {
                if (Double.isNaN(st.nextSwallow) || now >= st.nextSwallow) {
                    if (!Double.isNaN(st.nextSwallow)) st.lumps.add(now);
                    st.nextSwallow = now + rand(SWALLOW_GAP_LO, SWALLOW_GAP_HI);
                }
            } else {
                st.nextSwallow = Double.NaN;
            }
            while (!st.lumps.isEmpty() && now - st.lumps.get(0) > CrawlerBody.LUMP_TIME) {
                st.lumps.remove(0);
                if (Settings.on("integrate")) heave(s, now, LUMP_HEAVE);
            }
            st.blood = Math.max(0, st.blood - dt * 0.02);

            Vec3 bow = swimming ? st.ring.scale(limb.length * 0.1 * U) : up.scale(limb.length * shrink * (act == CrawlerBody.ACT_OUT ? 0.08 : 0.35) * U);
            pose(st, limb, root, foot, bow, now, shake, shrink);
            if (near) unclip(level, st.points, limb.width);

            if (holding && Double.isNaN(st.holdSince)) st.holdSince = now;
            if (!holding) st.holdSince = Double.NaN;
            if (holding) {
                Object[] g = act == CrawlerBody.ACT_SEAR ? girth(victim, partial) : gripAxis(victim, partial);
                coil(st, limb, role, root, (Vec3) g[0], (Vec3) g[1], (double) g[2], up, now - st.holdSince);
            }
            st.wrap = M.approach(st.wrap, holding ? 1 : 0, dt * (holding ? 12 : 2.5));
        }
    }

    static void heave(State s, double now, double power) {
        s.heaves.add(new double[] { now, power });
    }

    static double jiggle(State s, double now) {
        double j = 0;
        for (int i = s.heaves.size() - 1; i >= 0; i--) {
            double a = now - s.heaves.get(i)[0];
            if (a > HEAVE_TIME) s.heaves.remove(i);
            else j += s.heaves.get(i)[1] * HEAVE * Math.exp(-a * 4) * Math.cos(a * 14);
        }
        return j;
    }

    /** What a draw call needs to know (the Lua's drawing, drawNow, drawHeat, drawRot, ... upvalues). */
    static final class Draw {
        Limb drawing;
        double now, heat, rot, full, jiggle;
        boolean whole;
        double[] flesh = new double[3];
        double[] bone = { 170, 160, 145 };
    }

    static final Draw D = new Draw();

    /** LimbRadius(f, limb) */
    static double limbRadius(double f, Morph.Leg limb) {
        double r = limb.width * (1 - 0.9 * Math.pow(f, 1.3));
        for (int k = 1; k <= limb.segments - 1; k++) {
            double d = (f - k / (double) limb.segments) / 0.035;
            r += limb.width * 0.12 * Math.exp(-d * d);
        }
        for (double born : D.drawing.lumps) {
            double d = (f - (1 - (D.now - born) / CrawlerBody.LUMP_TIME)) / (D.whole ? 0.1 : 0.07);
            r += limb.width * (D.whole ? 1.6 : 0.9) * Math.exp(-d * d);
        }
        if (D.full > 0) r *= 1 + D.full * (1 + 0.08 * Math.sin(D.now * 1.3 + limb.phase));
        if (D.jiggle != 0) r *= 1 + D.jiggle * (1 - f) * (1 - f);
        return r * D.rot;
    }

    static void shaded(double r, double g, double b, double f, double[] out) {
        if (D.heat <= 0) {
            out[0] = r;
            out[1] = g;
            out[2] = b;
            return;
        }
        double t = f * f;
        out[0] = M.lerp(D.heat, r, M.lerp(t, HOT[0], WHITE_HOT[0]));
        out[1] = M.lerp(D.heat, g, M.lerp(t, HOT[1], WHITE_HOT[1]));
        out[2] = M.lerp(D.heat, b, M.lerp(t, HOT[2], WHITE_HOT[2]));
    }

    /** LimbColor(f, limb) */
    static void limbColor(double f, Morph.Leg limb, double[] out) {
        double k = f * f * f;
        double b = limb.shade;
        double r = M.lerp(k, D.flesh[0], D.bone[0]), g = M.lerp(k, D.flesh[1], D.bone[1]), bl = M.lerp(k, D.flesh[2], D.bone[2]);
        double stain = D.drawing.blood * M.clamp((f - 0.55) / 0.3, 0, 1);
        r = M.lerp(stain, r, BLOOD[0]) * b;
        g = M.lerp(stain, g, BLOOD[1]) * b;
        bl = M.lerp(stain, bl, BLOOD[2]) * b;
        shaded(r, g, bl, f, out);
    }

    // ---- the belly (ENT:Bundle, ENT:DrawBelly) ----
    static final class Strand {
        double phi, span, lat, amp, waves, wave, depth, width, shade, phase, freq, fill;
        int taken;
        final Vec3[] points = new Vec3[STRAND_POINTS];
    }

    static final class Tip {
        double phi, reach, width, shade, phase, freq;
        final Vec3[] points = new Vec3[4];
    }

    static final class Bundle {
        final List<Strand> strands = new ArrayList<>();
        final List<Tip> tips = new ArrayList<>();
    }

    static Bundle bundle(Morph morph, int seed) {
        if (morph.bundle instanceof Bundle b) return b;
        Morph.Rng rand = new Morph.Rng(seed * 5L + 2);
        Bundle b = new Bundle();
        for (int i = 0; i < STRANDS; i++) {
            Strand s = new Strand();
            s.phi = rand.next(0, Math.PI * 2);
            s.span = rand.next(1.4, 2.4) * Math.PI * (rand.next() < 0.5 ? -1 : 1);
            s.lat = rand.next(0.3, 0.68) * Math.PI;
            s.amp = rand.next(0.1, 0.25) * Math.PI;
            s.waves = rand.next(1, 2.5);
            s.wave = rand.next(0, Math.PI * 2);
            s.depth = rand.next(0.6, 1);
            s.width = rand.next(0.17, 0.25);
            s.shade = rand.next(0.8, 1.15);
            s.phase = rand.next(0, 100);
            s.freq = rand.next(0.4, 1.2);
            b.strands.add(s);
        }
        for (int i = 0; i < MOUTH_TIPS; i++) {
            Tip m = new Tip();
            m.phi = i / (double) MOUTH_TIPS * Math.PI * 2 + rand.next(-0.2, 0.2);
            m.reach = rand.next(0.7, 0.9);
            m.width = rand.next(0.09, 0.13);
            m.shade = rand.next(0.8, 1.15);
            m.phase = rand.next(0, 100);
            m.freq = rand.next(0.6, 1.6);
            b.tips.add(m);
        }
        for (int i = 1; i <= CrawlerBody.TAKEN_MAX; i++) {
            Strand s = new Strand();
            s.phi = rand.next(0, Math.PI * 2);
            s.span = rand.next(1.2, 2.2) * Math.PI * (rand.next() < 0.5 ? -1 : 1);
            s.lat = rand.next(0.25, 0.7) * Math.PI;
            s.amp = rand.next(0.1, 0.3) * Math.PI;
            s.waves = rand.next(1, 3);
            s.wave = rand.next(0, Math.PI * 2);
            s.depth = rand.next(0.8, 1.05);
            s.width = rand.next(0.14, 0.22);
            s.shade = rand.next(1.15, 1.45);
            s.phase = rand.next(0, 100);
            s.freq = rand.next(0.6, 1.6);
            s.taken = i;
            b.strands.add(s);
        }
        morph.bundle = b;
        return b;
    }

    static double bW, bT;
    static Vec3 bFwd, bLeft, bUp, bCenter;

    static Vec3 shell(double phi, double theta, double k) {
        double rho = Math.sin(theta) * bW * k;
        return bCenter.add(bFwd.scale(Math.cos(phi) * rho * U)).add(bLeft.scale(Math.sin(phi) * rho * U)).add(bUp.scale(Math.cos(theta) * bT * k * U));
    }

    static void drawBelly(EvilCrawler e, State s, Morph morph, boolean near, VertexConsumer vc, PoseStack.Pose pose, Vec3 origin, int light) {
        Bundle bundle = bundle(morph, e.getSeed());
        double h = s.bodyHeight * D.rot;
        double squeezed = Math.max(MIN_SHRINK / morph.size, 1 - e.getSqueeze());
        double inside = Math.min(e.inside(), CrawlerBody.TAKEN_MAX);
        double knot = 1 + TAKEN_SWELL * inside;
        bW = h * CrawlerBody.BELLY_WIDE * Math.sqrt(squeezed) * knot * (1 + D.jiggle);
        bT = h * CrawlerBody.BELLY_TALL * squeezed * knot * (1 - 0.6 * D.jiggle);
        bFwd = s.fwd;
        bLeft = s.left;
        bUp = s.up;
        bCenter = s.pos;
        int sides = near ? 6 : 4, sub = near ? 2 : 1;

        double gape = s.agitation * 0.15;
        double since = D.now - e.getActStart() - CrawlerBody.PULL_TIME;
        if (e.getAct() == CrawlerBody.ACT_FEED && since > 0) gape = 0.45 + 0.55 * Math.pow(Math.max(0, Math.sin(since * CrawlerBody.GULP_RATE * Math.PI * 2)), 2);
        double wave = Double.NaN, pump = 0;
        if (D.whole && e.getAct() == CrawlerBody.ACT_FEED && since > 0) {
            double c = (since * CrawlerBody.GULP_RATE) % 1;
            if (c > 0.25) {
                double f = (c - 0.25) / 0.75;
                wave = 1 - f;
                pump = Math.sin(Math.PI * f);
            }
        }
        for (Strand st : bundle.strands) {
            st.fill = st.taken > 0 ? M.clamp(inside - (st.taken - 1), 0, 1) : 1;
            if (st.fill <= 0) break;
            for (int i = 0; i < STRAND_POINTS; i++) {
                double u = i / (double) (STRAND_POINTS - 1);
                double phi = st.phi + st.span * u + 0.15 * Math.sin(D.now * st.freq + st.phase + u * 3);
                double theta = M.clamp(st.lat + st.amp * Math.sin(st.waves * u * Math.PI * 2 + st.wave), 0.12 * Math.PI, MOUTH_THETA);
                double tuck = 1 - 0.45 * Math.max(0, 1 - Math.min(u, 1 - u) / 0.15);
                double k = st.depth * tuck * (1 + 0.04 * Math.sin(D.now * 1.4 + st.phase + u * 6));
                if (!Double.isNaN(wave)) {
                    double d = (theta / MOUTH_THETA - wave) / 0.2;
                    k *= 1 + BULGE * pump * Math.exp(-d * d);
                }
                st.points[i] = shell(phi, theta, k);
            }
            Flesh.tube(vc, pose, origin, st.points, STRAND_POINTS, sides, sub,
                (f, x) -> x.width * x.fill * bW * (0.4 + 0.6 * Math.pow(Math.sin(Math.PI * f), 0.5)),
                (f, x, out) -> {
                    double k = x.shade * M.lerp((x.depth - 0.6) / 0.4, 0.4, 1);
                    shaded(D.flesh[0] * k, D.flesh[1] * k, D.flesh[2] * k, 0.5, out);
                }, st, light);
        }
        for (Tip m : bundle.tips) {
            Vec3 o = bFwd.scale(Math.cos(m.phi)).add(bLeft.scale(Math.sin(m.phi)));
            Vec3 base = shell(m.phi, MOUTH_THETA - 0.06 * Math.PI, 0.95);
            double len = bW * m.reach;
            Vec3 dir = M.norm(M.lerp(gape, o.scale(-0.85).subtract(bUp.scale(0.35)), o.scale(0.45).subtract(bUp)));
            Vec3 wob = M.wobble(D.now, m.phase, m.freq).scale(len * (0.05 + 0.1 * gape) * U);
            m.points[0] = base;
            m.points[1] = base.add(dir.scale(len * 0.35 * U)).subtract(bUp.scale(len * 0.12 * U));
            m.points[2] = base.add(dir.scale(len * 0.7 * U)).add(wob.scale(0.5));
            m.points[3] = base.add(dir.scale(len * U)).add(wob);
            Flesh.tube(vc, pose, origin, m.points, 4, sides, sub + 1, (f, x) -> x.width * bW * (1 - 0.85 * Math.pow(f, 1.3)),
                (f, x, out) -> {
                    double k = f * f * f;
                    shaded(M.lerp(k, D.flesh[0], D.bone[0]) * x.shade, M.lerp(k, D.flesh[1], D.bone[1]) * x.shade, M.lerp(k, D.flesh[2], D.bone[2]) * x.shade, f, out);
                }, m, light);
        }
    }

    // ---- ENT:Draw ----
    @Override
    public void render(EvilCrawler e, float yaw, float partial, PoseStack poseStack, MultiBufferSource buffers, int packedLight) {
        State s = state(e);
        double now = e.clientNow(partial);
        Vec3 pos = e.renderBody(partial);
        Vec3 up = M.norm(M.lerp(partial, e.prevUp, e.curUp));
        if (up.lengthSqr() < 0.5) up = M.UP;
        Vec3 facing = M.lerp(partial, e.prevFacing, e.curFacing);
        facing = facing.subtract(up.scale(facing.dot(up)));
        if (facing.lengthSqr() < 1e-4) facing = M.anyUp(up);
        facing = M.norm(facing);

        updateLimbs(e, s, now, pos, facing, up, partial);
        Morph morph = s.morph;
        if (morph == null || s.limbs == null) return;
        boolean near = s.near;
        int sides = near ? 6 : 4, sub = near ? 3 : 1;

        D.now = now;
        D.heat = e.heat * (0.85 + 0.15 * Math.sin(now * 23 + Math.sin(now * 7) * 2));
        D.rot = 1;
        int col = e.fleshColor();
        int bone = e.getVariant() == CrawlerBody.BLACK && e.getColorOverride() < 0 ? CrawlerBody.BLACK_BONE : 0xAAA091;
        D.bone[0] = (bone >> 16) & 255;
        D.bone[1] = (bone >> 8) & 255;
        D.bone[2] = bone & 255;
        D.flesh[0] = (col >> 16) & 255;
        D.flesh[1] = (col >> 8) & 255;
        D.flesh[2] = col & 255;
        if (e.getAct() == CrawlerBody.ACT_DEAD) {
            double rotStart = DEATH_CURL, rotTime = CrawlerBody.VANISH_TIME - DEATH_CURL;
            D.rot = 1 - M.smooth(M.clamp((now - e.getActStart() - rotStart) / rotTime, 0, 1));
            if (D.rot <= 0) return;
        }
        D.whole = Settings.on("integrate");
        int taken = e.getTaken();
        if (s.seenTaken >= 0 && taken > s.seenTaken) heave(s, now, 1);
        s.seenTaken = taken;
        D.jiggle = D.whole ? jiggle(s, now) : 0;
        D.full = 0;
        if (morph.meals != null) for (double born : morph.meals) D.full += MEAL_GAIN * M.smooth(Math.min(1, (now - born) / MEAL_FILL));

        int light = packedLight;
        if (D.heat > 0) {
            int block = LightTexture.block(packedLight), sky = LightTexture.sky(packedLight);
            light = LightTexture.pack((int) Math.round(M.lerp(D.heat, block, 15)), (int) Math.round(M.lerp(D.heat, sky, 15)));
        }

        Vec3 origin = e.getPosition(partial);
        VertexConsumer vc = buffers.getBuffer(Flesh.TYPE);
        PoseStack.Pose pose = poseStack.last();
        for (Morph.Leg limb : morph.legs) {
            Limb st = s.limbs.get(limb);
            if (st == null || st.points == null) continue;
            D.drawing = st;
            if (st.wrap > 0 && st.coil != null && st.coil[COIL_POINTS - 1] != null) {
                Vec3[] pts = resample(st.points, COIL_POINTS, st.display);
                st.display = pts;
                double b = M.smooth(st.wrap);
                for (int i = 0; i < COIL_POINTS; i++) pts[i] = M.lerp(b, pts[i], st.coil[i]);
                Flesh.tube(vc, pose, origin, pts, COIL_POINTS, sides, 1, CrawlerRenderer::limbRadius, CrawlerRenderer::limbColor, limb, light);
            } else {
                Flesh.tube(vc, pose, origin, st.points, st.points.length, sides, !st.lumps.isEmpty() ? sub * 2 : sub,
                    CrawlerRenderer::limbRadius, CrawlerRenderer::limbColor, limb, light);
            }
        }
        if (Settings.on("abdomen")) drawBelly(e, s, morph, near, vc, pose, origin, light);
        super.render(e, yaw, partial, poseStack, buffers, packedLight);
    }

    @Override
    protected boolean shouldShowName(EvilCrawler e) {
        return e.hasCustomName() && e.isCustomNameVisible();
    }

    /** A random point on one of its legs, for the embers of a rage. */
    public static Vec3 randomLegPoint(EvilCrawler e) {
        if (!(e.limbs instanceof State s) || s.limbs == null || s.limbs.isEmpty()) return null;
        List<Limb> all = new ArrayList<>(s.limbs.values());
        Limb st = all.get(RNG.nextInt(all.size()));
        if (st.points == null || st.points.length == 0) return null;
        return st.points[RNG.nextInt(st.points.length)];
    }
}
