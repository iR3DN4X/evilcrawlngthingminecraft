package com.ir3dn4x.evilcrawler;

import com.ir3dn4x.evilcrawler.entity.EvilCrawler;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * sv_hearing.lua: loud noises are kept for two seconds for crawlers to hear. A noise has a position,
 * a range in Hammer units, a time and a source. Noises right next to a crawler are its own and ignored;
 * noises close together merge.
 *
 * Garry's Mod feeds this from every sound of 80 dB and up, bullets (3000), explosions (4000) and
 * footsteps (700 running, 300 walking). Minecraft feeds it from sounds of volume 0.9 and up (range
 * 1000 x volume, so an ordinary block or mob sound is the original's 80 dB), arrows and other
 * projectiles a player or mob fires (the gunfire), explosions, and footsteps.
 */
public final class Hearing {
    private Hearing() {}

    private static final double KEEP = 2;
    public static final double LOUDEST = 4000;
    private static final double NEAR = 300;
    private static final double MERGE = 200;
    public static final double GUNFIRE = 3000;
    public static final double BLAST = 4000;
    public static final double SPRINT = 700, STEP = 300;
    public static final double SNEAK = 150;

    public static final class Noise {
        public Vec3 pos;
        public double range, time;
        public Entity source;
    }

    private static final Map<ServerLevel, List<Noise>> NOISES = new WeakHashMap<>();

    public static List<Noise> recent(ServerLevel level, double now) {
        List<Noise> noises = NOISES.computeIfAbsent(level, l -> new ArrayList<>());
        while (!noises.isEmpty() && now - noises.get(0).time > KEEP) noises.remove(0);
        return noises;
    }

    /** Hearing.Make(pos, range, source) */
    public static void make(ServerLevel level, Vec3 pos, double range, Entity source, double now) {
        List<EvilCrawler> crawlers = EvilCrawler.all(level);
        if (crawlers.isEmpty()) return;
        for (EvilCrawler c : crawlers) {
            if (c.bodyPos().distanceTo(pos) < NEAR * M.U) return;
        }
        List<Noise> noises = recent(level, now);
        for (int i = noises.size() - 1; i >= 0; i--) {
            Noise n = noises.get(i);
            if (now - n.time > 0.5) break;
            if (n.pos.distanceTo(pos) < MERGE * M.U) {
                n.range = Math.max(n.range, range);
                return;
            }
        }
        Noise n = new Noise();
        n.pos = pos;
        n.range = range;
        n.time = now;
        n.source = source;
        noises.add(n);
    }

    public static void clear() {
        NOISES.clear();
    }
}
