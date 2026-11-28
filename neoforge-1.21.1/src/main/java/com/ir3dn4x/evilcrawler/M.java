package com.ir3dn4x.evilcrawler;

import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;

/**
 * Garry's Mod's maths, in Minecraft space.
 *
 * Units: the Lua source works in Hammer units, where the player is 72 tall. Minecraft's player is 1.8
 * tall, so one unit is 1/40 of a block ({@link #U}) and every distance keeps its size next to the
 * player. Constants stay written in Hammer units (so they can be checked against the Lua line by line)
 * and are multiplied by U where they are used. Speeds are units per second, times U = blocks per second.
 *
 * Axes: Garry's Mod is Z-up, Minecraft is Y-up. A vertical Lua component ({@code v.z},
 * {@code Vector(0, 0, h)}) is {@code v.y} here. Directions in a body's own frame (fwd, left, up) are
 * unchanged.
 */
public final class M {
    private M() {}

    /** One Hammer unit in blocks. */
    public static final double U = 1.0 / 40.0;
    public static final Vec3 UP = new Vec3(0, 1, 0);
    public static final Vec3 ZERO = Vec3.ZERO;

    public static double clamp(double v, double lo, double hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    /** Lerp(t, a, b) */
    public static double lerp(double t, double a, double b) {
        return a + (b - a) * t;
    }

    /** LerpVector(t, a, b) */
    public static Vec3 lerp(double t, Vec3 a, Vec3 b) {
        return new Vec3(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t, a.z + (b.z - a.z) * t);
    }

    /** math.Approach(cur, target, inc) */
    public static double approach(double cur, double target, double inc) {
        inc = Math.abs(inc);
        if (cur < target) return Math.min(cur + inc, target);
        if (cur > target) return Math.max(cur - inc, target);
        return target;
    }

    /** The Lua Smooth(t): t * t * (3 - 2 * t) */
    public static double smooth(double t) {
        return t * t * (3 - 2 * t);
    }

    /** math.Rand(a, b) */
    public static double rand(RandomSource r, double a, double b) {
        return a + r.nextDouble() * (b - a);
    }

    /** math.random(a, b), inclusive. */
    public static int randInt(RandomSource r, int a, int b) {
        if (b < a) return a;
        return a + r.nextInt(b - a + 1);
    }

    /** math.random(n): 1..n */
    public static int randInt(RandomSource r, int n) {
        return n <= 1 ? 1 : 1 + r.nextInt(n);
    }

    /** VectorRand(): every component in -1..1 (not normalised). */
    public static Vec3 vectorRand(RandomSource r) {
        return new Vec3(r.nextDouble() * 2 - 1, r.nextDouble() * 2 - 1, r.nextDouble() * 2 - 1);
    }

    /** math.NormalizeAngle */
    public static double normalizeAngle(double a) {
        return ((a + 180) % 360 + 360) % 360 - 180;
    }

    /** math.AngleDifference(a, b) */
    public static double angleDiff(double a, double b) {
        double diff = normalizeAngle(a - b);
        if (diff < 180) return diff;
        return diff - 360;
    }

    /** math.Round(x, places) */
    public static double round(double x, int places) {
        double m = Math.pow(10, places);
        return Math.floor(x * m + 0.5) / m;
    }

    public static Vec3 v(double x, double y, double z) {
        return new Vec3(x, y, z);
    }

    /** v - up * v:Dot(up) */
    public static Vec3 flat(Vec3 v, Vec3 up) {
        return v.subtract(up.scale(v.dot(up)));
    }

    /** GetNormalized(): the zero vector stays zero. */
    public static Vec3 norm(Vec3 v) {
        double l = v.length();
        return l < 1e-9 ? Vec3.ZERO : new Vec3(v.x / l, v.y / l, v.z / l);
    }

    /** The Lua Rotate(v, axis, angle): Rodrigues around a unit axis. */
    public static Vec3 rotate(Vec3 v, Vec3 axis, double angle) {
        double c = Math.cos(angle), s = Math.sin(angle);
        return v.scale(c).add(axis.cross(v).scale(s)).add(axis.scale(axis.dot(v) * (1 - c)));
    }

    /**
     * The Lua Turn(up, facing, n, t): swings the body's up toward the surface normal n by fraction t,
     * carrying the facing along. Returns {up, facing}.
     */
    public static Vec3[] turn(Vec3 up, Vec3 facing, Vec3 n, double t) {
        Vec3 axis = up.cross(n);
        double s = axis.length(), c = up.dot(n);
        if (s < 1e-4) {
            if (c > 0) return new Vec3[] { up, facing };
            axis = facing;
        } else {
            axis = axis.scale(1 / s);
        }
        double angle = Math.atan2(s, c) * t;
        return new Vec3[] { norm(rotate(up, axis, angle)), norm(rotate(facing, axis, angle)) };
    }

    /** A unit vector square to d, the way {@code d:Angle():Up()} picks one. */
    public static Vec3 anyUp(Vec3 d) {
        Vec3 n = norm(d);
        Vec3 ref = Math.abs(n.y) < 0.999 ? UP : new Vec3(-1, 0, 0);
        Vec3 u = norm(ref.subtract(n.scale(n.dot(ref))));
        return u.lengthSqr() < 1e-8 ? new Vec3(1, 0, 0) : u;
    }

    /** A unit vector square to d, the way {@code d:Angle():Right()} picks one. */
    public static Vec3 anyRight(Vec3 d) {
        Vec3 n = norm(d);
        Vec3 r = n.cross(anyUp(n));
        return r.lengthSqr() < 1e-8 ? new Vec3(0, 0, 1) : norm(r);
    }

    /** Flesh.CatmullRom */
    public static Vec3 catmullRom(Vec3 p0, Vec3 p1, Vec3 p2, Vec3 p3, double t) {
        double t2 = t * t, t3 = t2 * t;
        double x = (p1.x * 2 + (p2.x - p0.x) * t + (p0.x * 2 - p1.x * 5 + p2.x * 4 - p3.x) * t2 + (p1.x * 3 - p0.x - p2.x * 3 + p3.x) * t3) * 0.5;
        double y = (p1.y * 2 + (p2.y - p0.y) * t + (p0.y * 2 - p1.y * 5 + p2.y * 4 - p3.y) * t2 + (p1.y * 3 - p0.y - p2.y * 3 + p3.y) * t3) * 0.5;
        double z = (p1.z * 2 + (p2.z - p0.z) * t + (p0.z * 2 - p1.z * 5 + p2.z * 4 - p3.z) * t2 + (p1.z * 3 - p0.z - p2.z * 3 + p3.z) * t3) * 0.5;
        return new Vec3(x, y, z);
    }

    /** The client's Wobble(t, phase, freq), a noise vector. */
    public static Vec3 wobble(double t, double phase, double freq) {
        return new Vec3(
            Math.sin(t * freq + phase) + 0.5 * Math.sin(t * freq * 2.3 + phase * 1.7),
            Math.sin(t * freq * 0.9 + phase * 3.3) + 0.5 * Math.sin(t * freq * 3.1 + phase * 0.6),
            Math.sin(t * freq * 1.3 + phase * 2.1) + 0.5 * Math.sin(t * freq * 2.9 + phase));
    }

    /** util.DistanceToLine(from, to, p): distance from p to the segment. */
    public static double distToSegment(Vec3 from, Vec3 to, Vec3 p) {
        Vec3 d = to.subtract(from);
        double len2 = d.lengthSqr();
        if (len2 < 1e-12) return p.distanceTo(from);
        double t = clamp(p.subtract(from).dot(d) / len2, 0, 1);
        return p.distanceTo(from.add(d.scale(t)));
    }

    /** Exponential smoothing factor 1 - exp(-dt * rate). */
    public static double ease(double dt, double rate) {
        return 1 - Math.exp(-dt * rate);
    }
}
