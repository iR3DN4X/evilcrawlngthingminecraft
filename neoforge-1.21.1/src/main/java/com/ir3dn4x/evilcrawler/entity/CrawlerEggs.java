package com.ir3dn4x.evilcrawler.entity;

import com.ir3dn4x.evilcrawler.EvilCrawlerMod;
import com.ir3dn4x.evilcrawler.M;
import com.ir3dn4x.evilcrawler.Settings;
import com.ir3dn4x.evilcrawler.Trace;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/**
 * sv_eggs.lua: a crawler that has finished eating a body plants one egg somewhere secluded - a spot
 * nobody is looking at, closed in around it, ideally a corner under a roof, hidden from the open map.
 * Laying uses the meal up, so it has to finish another body before it can lay again.
 */
public abstract class CrawlerEggs extends CrawlerAttack {
    protected CrawlerEggs(EntityType<? extends Mob> type, Level level) {
        super(type, level);
    }

    static final double EGG_THICK = 32, EGG_LONG = 18, EGG_WIDE = 18, EGG_REST = 15.9, EGG_SINK = 1.5, WALL_GAP = 0.5;
    static final double SUPPORT_REACH = 10;
    static final int FIT_TRIES = 12;
    static final double EGG_REACH = 56, EGG_SCAN = 1.5, EGG_LAY_RANGE = 80;
    static final double NEST_MIN = 160, NEST_RANGE = 1600;
    static final int NEST_TRIES = 16;
    static final double NEST_GAP = 1.5, NEST_HOLD = 25, NEST_PACE = 0.8;
    static final double EGG_OPEN = EGG_THICK, OPEN_REACH = EGG_OPEN + 24, EGG_ROOF = 160, ROOF_REACH = EGG_ROOF + 40;
    static final int SHELL_RAYS = 20;
    static final double SHELL_NEAR = 192, SHELL_FAR = 1024, CORNER_REACH = 112, VIEW_RANGE = 1200, SECLUDED = 0.25, EDGE_SCORE = 0.8;
    static final double W_SHELL = 0.35, W_CLOSE = 0.15, W_CORNER = 0.3, W_ROOF = 0.2, EXPOSED = 0.3;
    static final double[][] SHELL = new double[SHELL_RAYS][];

    static {
        double golden = Math.PI * (3 - Math.sqrt(5));
        for (int i = 0; i < SHELL_RAYS; i++) {
            double z = 0.08 + 0.92 * (i + 0.5) / SHELL_RAYS;
            double r = Math.sqrt(1 - z * z);
            double a = golden * i;
            SHELL[i] = new double[] { Math.cos(a) * r, Math.sin(a) * r, z };
        }
    }

    static boolean walking(String s) {
        return "roam".equals(s) || "search".equals(s) || "track".equals(s) || "listen".equals(s) || "scavenge".equals(s);
    }

    static final Vec3[] DIRS = { new Vec3(0, -1, 0), new Vec3(0, 1, 0), new Vec3(1, 0, 0), new Vec3(-1, 0, 0), new Vec3(0, 0, 1), new Vec3(0, 0, -1) };

    static boolean debug() {
        return Settings.on("debug");
    }

    Trace.Hit brush(Vec3 from, Vec3 to) {
        return Trace.line(level(), from, to);
    }

    public static Vec3 frameOf(Vec3 normal) {
        return frame(normal)[0];
    }

    /** Frame(normal): two directions lying in the face. */
    static Vec3[] frame(Vec3 normal) {
        Vec3 side = normal.cross(M.UP);
        if (side.lengthSqr() < 1e-4) side = normal.cross(new Vec3(1, 0, 0));
        side = M.norm(side);
        return new Vec3[] { side, normal.cross(side) };
    }

    /** FitAngle(at, normal): a turn of the egg lying flat on the face that stays out of the walls. Returns its long axis. */
    Vec3 fitAngle(Vec3 at, Vec3 normal) {
        Vec3 along = frame(normal)[0];
        double turn = M.rand(random, 0, 360);
        for (int i = 1; i <= FIT_TRIES; i++) {
            double a = Math.toRadians(turn + (i - 1) * (180.0 / FIT_TRIES));
            Vec3 fwd = M.norm(M.rotate(along, normal, a));
            Vec3 right = M.norm(fwd.cross(normal));
            boolean clear = true;
            for (Vec3 d : new Vec3[] { fwd.scale(EGG_LONG * M.U), fwd.scale(-EGG_LONG * M.U), right.scale(EGG_WIDE * M.U), right.scale(-EGG_WIDE * M.U) }) {
                Trace.Hit tr = brush(at, at.add(d));
                if (tr.hit || tr.startSolid) {
                    clear = false;
                    break;
                }
                Vec3 rim = at.add(d.scale(0.6));
                Trace.Hit under = brush(rim, rim.subtract(normal.scale((EGG_REST + SUPPORT_REACH) * M.U)));
                if (!under.hit || under.startSolid) {
                    clear = false;
                    break;
                }
            }
            if (clear) return fwd;
        }
        return null;
    }

    /** Watched(spot): a living player near enough to notice it can see it (creative ones don't count, as everywhere). */
    boolean watched(Vec3 spot) {
        for (Player ply : level().players()) {
            if (ply.isAlive() && !ply.isSpectator() && !godMode(ply)) {
                Vec3 eye = ply.getEyePosition();
                if (eye.distanceToSqr(spot) < sq(VIEW_RANGE) * 1 && !brush(eye, spot).hit) return true;
            }
        }
        return false;
    }

    static double sqU(double u) {
        return u * u * M.U * M.U;
    }

    /** Every number a verdict is made of (Measure(at, normal)). */
    static final class Measure {
        Vec3 normal, at, fit;
        List<Vec3> rays = new ArrayList<>();
        double open, shell, close, corner, openview, roof = -2, shelter, exposure, seclusion = Double.NaN;
        int walls;
        Boolean clear, edge, fits, unseen, covered, secluded;
        boolean ok;
        double score;
    }

    Measure measure(Vec3 at, Vec3 normal) {
        Measure r = new Measure();
        r.normal = normal;
        Vec3 from = at.add(normal.scale(2 * M.U));
        Trace.Hit front = brush(from, from.add(normal.scale(OPEN_REACH * M.U)));
        r.open = front.startSolid ? 0 : front.fraction * OPEN_REACH;
        r.clear = r.open >= EGG_OPEN;
        r.at = at;
        if (!r.clear) return r;

        Vec3[] fr = frame(normal);
        Vec3 side = fr[0], other = fr[1];
        Vec3[] dirs = { side, other, side.scale(-1), other.scale(-1) };
        Double[] dist = new Double[4];
        for (int i = 0; i < 4; i++) {
            Trace.Hit tr = brush(from, from.add(dirs[i].scale(CORNER_REACH * M.U)));
            dist[i] = tr.hit && !tr.startSolid ? tr.fraction * CORNER_REACH : null;
        }
        Vec3 snug = at;
        for (int axis = 0; axis < 2; axis++) {
            Double a = dist[axis], b = dist[axis + 2];
            int i = a != null && (b == null || a <= b) ? axis : b != null ? axis + 2 : -1;
            if (i >= 0) {
                double shift = dist[i] - EGG_LONG - WALL_GAP;
                if (shift > 0) snug = snug.add(dirs[i].scale(shift * M.U));
            }
        }
        if (normal.y < 0.7) snug = snug.subtract(normal.scale(EGG_SINK * M.U));
        r.at = snug;
        from = snug.add(normal.scale(2 * M.U));

        int walls = 0;
        for (Double d : dist) if (d != null) walls++;
        boolean corner = (dist[0] != null || dist[2] != null) && (dist[1] != null || dist[3] != null);
        r.walls = walls;
        r.edge = walls > 0;
        r.corner = corner ? 1 : r.edge ? EDGE_SCORE : 0;
        if (!r.edge) return r;

        r.fit = fitAngle(snug, normal);
        r.fits = r.fit != null;
        if (!r.fits) return r;

        r.unseen = !watched(from);
        if (!r.unseen) return r;

        int near = 0, far = 0;
        double sum = 0;
        for (double[] d : SHELL) {
            Vec3 dir = side.scale(d[0]).add(other.scale(d[1])).add(normal.scale(d[2]));
            Trace.Hit tr = brush(from, from.add(dir.scale(SHELL_FAR * M.U)));
            double dd = tr.startSolid ? 0 : tr.fraction * SHELL_FAR;
            if (!tr.hit) {
                far++;
                dd = SHELL_FAR;
            } else if (dd <= SHELL_NEAR) {
                near++;
                r.rays.add(tr.pos);
            }
            sum += dd;
        }
        r.shell = near / (double) SHELL.length;
        r.close = 1 - sum / SHELL.length / SHELL_FAR;
        r.openview = far / (double) SHELL.length;

        Trace.Hit roof = brush(from, from.add(0, ROOF_REACH * M.U, 0));
        r.roof = roof.hit && !roof.startSolid ? roof.fraction * ROOF_REACH : -1;
        r.covered = r.roof >= 0 && r.roof <= EGG_ROOF;
        r.shelter = W_SHELL * r.shell + W_CLOSE * r.close + W_CORNER * r.corner + W_ROOF * (r.covered ? 1 : 0);
        // There is no navmesh to count walkways on: the open view out of the shell stands in for it.
        r.exposure = r.openview;
        r.seclusion = r.shelter * (1 - EXPOSED * r.exposure);
        r.secluded = r.seclusion >= SECLUDED;
        return r;
    }

    static boolean verdict(Measure r) {
        r.ok = Boolean.TRUE.equals(r.clear) && Boolean.TRUE.equals(r.edge) && Boolean.TRUE.equals(r.fits) && Boolean.TRUE.equals(r.unseen)
            && Boolean.TRUE.equals(r.secluded);
        r.score = !Double.isNaN(r.seclusion) ? r.seclusion : Boolean.FALSE.equals(r.unseen) ? -0.5 : -1;
        return r.ok;
    }

    static String why(Measure r) {
        List<String> out = new ArrayList<>();
        if (!Boolean.TRUE.equals(r.clear)) out.add("open");
        if (Boolean.FALSE.equals(r.edge)) out.add("edge");
        if (Boolean.FALSE.equals(r.fits)) out.add("fit");
        if (Boolean.FALSE.equals(r.unseen)) out.add("watched");
        if (!Double.isNaN(r.seclusion) && !Boolean.TRUE.equals(r.secluded)) out.add("exposed");
        return out.isEmpty() ? "none" : String.join(",", out);
    }

    static String num(double v) {
        return Double.isNaN(v) ? "-" : String.format("%.2f", v);
    }

    void report(Measure r, double dist) {
        boolean ok = verdict(r);
        Debug.say(this, String.format("probe d=%d open=%d (need >=%d) walls=%d/4 fit=%s watched=%s | shell=%s close=%s corner=%s roof=%s shelter=%s | openview=%s -> seclusion=%s (need >=%.2f) -> %s%s",
            (int) dist, (int) r.open, (int) EGG_OPEN, r.walls, r.fits == null ? "-" : r.fits ? "yes" : "no",
            r.unseen == null ? "-" : r.unseen ? "no" : "YES", num(r.shell), num(r.close), num(r.corner),
            r.roof == -2 ? "-" : r.roof >= 0 ? String.valueOf((int) r.roof) : "none", num(r.shelter), num(r.openview), num(r.seclusion), SECLUDED,
            ok ? "PASS" : "FAIL", ok ? "" : " on " + why(r)));
    }

    void drawProbe(Measure r) {
        if (!(level() instanceof ServerLevel sl)) return;
        verdict(r);
        DustParticleOptions c = new DustParticleOptions(r.ok ? new Vector3f(0, 1, 0.55f) : new Vector3f(1, 0.35f, 0.35f), 1);
        sl.sendParticles(c, r.at.x, r.at.y, r.at.z, 4, 0.05, 0.05, 0.05, 0);
    }

    /** ENT:EggPlantable(at, normal): measured again on arrival. */
    Object[] eggPlantable(Vec3 at, Vec3 normal) {
        Measure r = measure(at, normal);
        if (debug()) report(r, pos.distanceTo(at) / M.U);
        return new Object[] { verdict(r), r };
    }

    /** ENT:EggSpot(): a secluded face right by the body. */
    Object[] eggSpot() {
        Vec3 p = pos;
        double h = bodyHeight;
        double reach = EGG_REACH + h;
        List<Vec3[]> probes = new ArrayList<>();
        List<Double> lens = new ArrayList<>();
        for (Vec3 d : DIRS) {
            probes.add(new Vec3[] { p, d });
            lens.add(reach);
        }
        Vec3 up = bodyUp;
        Trace.Hit feet = brush(p, p.subtract(up.scale(reach * M.U)));
        if (feet.hit && !feet.startSolid) {
            Vec3 low = feet.pos.add(feet.normal.scale(EGG_REST * M.U));
            Vec3[] fr = frame(feet.normal);
            Vec3 side = fr[0], other = fr[1];
            for (Vec3 d : new Vec3[] { side, other, side.scale(-1), other.scale(-1), M.norm(side.add(other)), M.norm(side.subtract(other)),
                M.norm(other.subtract(side)), M.norm(side.scale(-1).subtract(other)) }) {
                probes.add(new Vec3[] { low, d });
                lens.add(EGG_REACH + EGG_LONG);
            }
        }
        for (int i = 0; i < probes.size(); i++) {
            Vec3 from = probes.get(i)[0], dir = probes.get(i)[1];
            Trace.Hit tr = brush(from, from.add(dir.scale(lens.get(i) * M.U)));
            if (tr.hit && !tr.startSolid) {
                Vec3 normal = tr.normal;
                Vec3 at = tr.pos.add(normal.scale(EGG_REST * M.U));
                Measure r = measure(at, normal);
                if (verdict(r)) {
                    if (debug()) {
                        report(r, p.distanceTo(at) / M.U);
                        drawProbe(r);
                    }
                    return new Object[] { r.at, normal };
                }
                if (debug()) {
                    report(r, p.distanceTo(at) / M.U);
                    drawProbe(r);
                }
            }
        }
        return null;
    }

    /** ENT:EggNest(): a secluded face out in the map that it can see, to walk to. */
    Object[] eggNest() {
        Vec3 from = pos.add(bodyUp.scale(8 * M.U));
        Measure bestR = null;
        int faces = 0;
        for (int i = 0; i < NEST_TRIES; i++) {
            Vec3 dir = M.norm(M.vectorRand(random));
            dir = new Vec3(dir.x, dir.y * 0.7, dir.z);
            double dist = M.rand(random, NEST_MIN, NEST_RANGE);
            Trace.Hit tr = brush(from, from.add(M.norm(dir).scale(dist * M.U)));
            if (tr.hit && !tr.startSolid) {
                faces++;
                Vec3 normal = tr.normal;
                Vec3 at = tr.pos.add(normal.scale(EGG_REST * M.U));
                Trace.Hit look = brush(from, at.add(normal.scale(3 * M.U)));
                if (!look.hit) {
                    Measure r = measure(at, normal);
                    if (verdict(r)) {
                        if (debug()) {
                            report(r, from.distanceTo(at) / M.U);
                            drawProbe(r);
                        }
                        return new Object[] { r.at, normal };
                    }
                    if (debug()) {
                        report(r, from.distanceTo(at) / M.U);
                        drawProbe(r);
                    }
                    if (bestR == null || r.score > bestR.score) bestR = r;
                }
            }
        }
        if (debug()) Debug.say(this, String.format("search: %d probes, %d world faces, best %.2f", NEST_TRIES, faces, bestR != null ? bestR.score : 0));
        return null;
    }

    Vec3 eggGoalPos, eggGoalNormal;
    double eggGoalExpires, nextNest, nextEgg;
    int nestMisses;
    String eggNote;

    /** ENT:EggSeek(now): walks to a nest it chose, or picks a new one now and then. */
    @Override
    boolean eggSeek(double now) {
        if (Settings.get("eggs") <= 0 || !eggReady) {
            eggGoalPos = null;
            return false;
        }
        String hold = null;
        if (getAct() != ACT_NONE) hold = "mid-action";
        else if (isTamed()) hold = "tamed";
        else if (!walking(state)) hold = "in " + state;
        if (hold != null) {
            if (debug() && !hold.equals(eggNote)) {
                eggNote = hold;
                Debug.say(this, "ready, but holding off: " + hold);
            }
            return false;
        }
        eggNote = null;

        if (eggGoalPos != null) {
            double d = pos.distanceTo(eggGoalPos) / M.U;
            if (d < EGG_LAY_RANGE + bodyHeight) {
                if (debug()) Debug.say(this, String.format("arrived at nest d=%d, planting", (int) d));
                layAt(eggGoalPos, eggGoalNormal);
                eggGoalPos = null;
                return false;
            } else if (now > eggGoalExpires) {
                if (debug()) Debug.say(this, String.format("giving up on nest after %ds at d=%d", (int) NEST_HOLD, (int) d));
                eggGoalPos = null;
            }
        }
        if (eggGoalPos == null) {
            if (now < nextNest) return false;
            Object[] nest = eggNest();
            if (nest == null) {
                int misses = Math.min(nestMisses + 1, 6);
                nestMisses = misses;
                nextNest = now + NEST_GAP * Math.pow(2, misses);
                if (debug()) Debug.say(this, String.format("no nest anywhere, backing off %ds (%d misses)", (int) (NEST_GAP * Math.pow(2, misses)), misses));
                return false;
            }
            nestMisses = 0;
            nextNest = now + NEST_GAP;
            eggGoalPos = (Vec3) nest[0];
            eggGoalNormal = (Vec3) nest[1];
            eggGoalExpires = now + NEST_HOLD;
            if (debug()) Debug.say(this, String.format("nest chosen d=%d, walking to it", (int) (pos.distanceTo(eggGoalPos) / M.U)));
        }
        still = false;
        pace = NEST_PACE;
        goal = eggGoalPos;
        return true;
    }

    /** ENT:LayAt(at, normal) */
    boolean layAt(Vec3 at, Vec3 normal) {
        if (CrawlerEgg.eggsFull((ServerLevel) level())) {
            if (debug()) Debug.say(this, "at the cap, not laying");
            return false;
        }
        Object[] pl = eggPlantable(at, normal);
        if (!(boolean) pl[0]) {
            if (debug()) Debug.say(this, "refused at the last check");
            return false;
        }
        Measure r = (Measure) pl[1];
        CrawlerEgg egg = EvilCrawlerMod.EGG.get().create(level());
        if (egg == null) return false;
        egg.lay(r.at, normal, r.fit, master);
        level().addFreshEntity(egg);
        eggReady = false;
        Effects.sound(this, SoundEvents.SLIME_SQUISH, 65, M.rand(random, 90, 105));
        if (debug()) Debug.say(this, "egg planted");
        return true;
    }

    /** ENT:LayEgg() */
    boolean layEgg() {
        Object[] spot = eggSpot();
        if (spot == null) return false;
        return layAt((Vec3) spot[0], (Vec3) spot[1]);
    }

    /** ENT:EggCheck(now): only while it's walking about. */
    void eggCheck(double now) {
        if (Settings.get("eggs") <= 0 || !eggReady) return;
        if (now < nextEgg) return;
        nextEgg = now + EGG_SCAN;
        if (getAct() != ACT_NONE) return;
        if (isTamed()) return;
        if (!walking(state)) return;
        layEgg();
    }
}
