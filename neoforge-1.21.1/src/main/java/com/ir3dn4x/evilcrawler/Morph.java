package com.ir3dn4x.evilcrawler;

import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * sh_morph.lua: the creature grown from a seed. Same generator, same call order, so a seed gives the
 * same legs as in Garry's Mod. Lengths are in Hammer units (multiply by {@link M#U} for blocks).
 * Leg roots are in the body's own frame: x forward, y left, z up.
 */
public final class Morph {
    /** Share of the usual legs a runt (the stillborn crawler from a broken egg) grows. */
    public static final double RUNT_LEGS = 0.25;

    public final List<Leg> legs = new ArrayList<>();
    public final double churn, phase;
    public double height, baseHeight, size = 1;
    /** Client: the meal swell of each eaten part (born times), see the renderer. */
    public double[] meals = new double[0];
    /** Client: the belly's strands and mouth tips, built on first draw. */
    public Object bundle;

    public static final class Leg {
        public final int index;
        public Vec3 root; // local: x fwd, y left, z up (Hammer units)
        public final double angle, spread;
        public final int segments;
        public double[] lengths;
        public double length, width, stepDistance;
        public final double stepTime;
        public double stepHeight;
        public final int pitch;
        public final double phase, freq, shade;
        public final List<Leg> neighbours = new ArrayList<>();
        // the unswollen values
        final double baseLength, baseWidth, baseStepDistance, baseStepHeight;
        final double[] baseLengths;
        final Vec3 baseRoot;

        Leg(int index, Vec3 root, double angle, double spread, int segments, double[] lengths, double length, double width,
            double stepDistance, double stepTime, double stepHeight, int pitch, double phase, double freq, double shade) {
            this.index = index;
            this.root = root;
            this.angle = angle;
            this.spread = spread;
            this.segments = segments;
            this.lengths = lengths;
            this.length = length;
            this.width = width;
            this.stepDistance = stepDistance;
            this.stepTime = stepTime;
            this.stepHeight = stepHeight;
            this.pitch = pitch;
            this.phase = phase;
            this.freq = freq;
            this.shade = shade;
            this.baseLength = length;
            this.baseLengths = lengths.clone();
            this.baseRoot = root;
            this.baseWidth = width;
            this.baseStepDistance = stepDistance;
            this.baseStepHeight = stepHeight;
        }
    }

    /** EvilCrawler.Rng: Park-Miller minimal standard, as the Lua writes it. */
    public static final class Rng {
        private long s;

        public Rng(long seed) {
            long m = ((seed % 2147483646L) + 2147483646L) % 2147483646L;
            s = m + 1;
        }

        public double next() {
            s = s * 16807L % 2147483647L;
            return (s - 1) / 2147483646.0;
        }

        public double next(double a, double b) {
            return a + next() * (b - a);
        }

        int nextInt(double a, double b) {
            return (int) Math.floor(next(a, b + 1));
        }
    }

    private Morph(double churn, double phase) {
        this.churn = churn;
        this.phase = phase;
    }

    private static Vec3 onSphere(Rng rand, double r, double minZ, double maxZ) {
        double yaw = Math.toRadians(rand.next(0, 360));
        double z = rand.next(minZ, maxZ);
        double flat = Math.sqrt(1 - z * z);
        return new Vec3(Math.cos(yaw) * flat * r, Math.sin(yaw) * flat * r, z * r);
    }

    private static double[] segments(Rng rand, int count, double total) {
        double[] lengths = new double[count];
        double sum = 0;
        for (int i = 0; i < count; i++) {
            lengths[i] = rand.next(0.6, 1.4);
            sum += lengths[i];
        }
        for (int i = 0; i < count; i++) lengths[i] = lengths[i] / sum * total;
        return lengths;
    }

    /** EvilCrawler.Grow(seed, legShare). legShare below 1 (a runt) grows fewer legs, never below two. */
    public static Morph grow(long seed, double legShare) {
        Rng rand = new Rng(seed);
        double churn = rand.next(-30, 30);
        double phase = rand.next(0, 100);
        Morph creature = new Morph(churn, phase);

        int count = rand.nextInt(8, 12);
        if (legShare < 1) count = Math.max(2, (int) Math.floor(count * legShare + 0.5));
        double reach = 0;
        for (int i = 1; i <= count; i++) {
            int segs = rand.nextInt(3, 5);
            double length = rand.next(150, 230);
            reach += length;
            double r = rand.next(3, 7);
            Vec3 root = onSphere(rand, r, -0.5, 1);
            double angle = (i - 1) / (double) count * 360 + rand.next(-14, 14);
            double spread = rand.next(0.45, 0.65);
            double[] lengths = segments(rand, segs, length);
            double width = rand.next(2.5, 4.5);
            double stepDistance = rand.next(35, 65);
            double stepTime = rand.next(0.2, 0.34);
            double stepHeight = rand.next(20, 45);
            int pitch = rand.nextInt(55, 120);
            double legPhase = rand.next(0, 100);
            double freq = rand.next(0.6, 2.4);
            double shade = rand.next(0.75, 1.2);
            creature.legs.add(new Leg(i - 1, root, angle, spread, segs, lengths, length, width, stepDistance, stepTime,
                stepHeight, pitch, legPhase, freq, shade));
        }
        creature.height = reach / count * 0.36;
        creature.baseHeight = creature.height;

        double gap = 360.0 / count * 1.6;
        for (Leg leg : creature.legs) {
            for (Leg other : creature.legs) {
                if (other != leg && Math.abs(M.angleDiff(leg.angle, other.angle)) < gap) leg.neighbours.add(other);
            }
        }
        return creature;
    }

    /** EvilCrawler.Swell(creature, size) */
    public void swell(double size) {
        this.size = size;
        double girth = Math.pow(size, 1.5);
        for (Leg leg : legs) {
            leg.length = leg.baseLength * size;
            for (int i = 0; i < leg.baseLengths.length; i++) leg.lengths[i] = leg.baseLengths[i] * size;
            leg.root = leg.baseRoot.scale(size);
            leg.width = leg.baseWidth * girth;
            leg.stepDistance = leg.baseStepDistance * size;
            leg.stepHeight = leg.baseStepHeight * size;
        }
        height = baseHeight * size;
    }

    /** EvilCrawler.SolveChain (sh_ik.lua): FABRIK, root pinned, tip on the target. */
    public static void solveChain(Vec3[] points, double[] lengths, Vec3 root, Vec3 target, int iterations) {
        int n = points.length;
        for (int it = 0; it < iterations; it++) {
            points[n - 1] = target;
            for (int i = n - 2; i >= 0; i--) {
                points[i] = points[i + 1].add(M.norm(points[i].subtract(points[i + 1])).scale(lengths[i]));
            }
            points[0] = root;
            for (int i = 1; i < n; i++) {
                points[i] = points[i - 1].add(M.norm(points[i].subtract(points[i - 1])).scale(lengths[i - 1]));
            }
        }
    }
}
