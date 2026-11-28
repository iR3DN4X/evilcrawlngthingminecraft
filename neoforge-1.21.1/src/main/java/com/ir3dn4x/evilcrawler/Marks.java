package com.ir3dn4x.evilcrawler;

import com.ir3dn4x.evilcrawler.entity.Corpse;
import com.ir3dn4x.evilcrawler.entity.EvilCrawler;
import net.minecraft.world.entity.Entity;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * The fields the Lua hangs on other entities: ply.EvilCrawlerFree, npc.EvilCrawlerVictim,
 * ent.EvilCrawlerFiredAt and the rest. One Mark per entity, dropped with the entity.
 */
public final class Marks {
    private Marks() {}

    public static final class Mark {
        /** EvilCrawlerVictim: the crawler striking at or holding it. */
        public EvilCrawler victimOf;
        /** EvilCrawlerBody: the body it is inside while taken (players, and NPCs before they are stored). */
        public Corpse body;
        /** Struggle: EvilCrawlerFree, EvilCrawlerCredit, EvilCrawlerPressAt, EvilCrawlerEscapes, EvilCrawlerEscapedAt */
        public double free, credit = Double.NaN, pressAt = Double.NaN, escapes, escapedAt = Double.NEGATIVE_INFINITY;
        /** EvilCrawlerFiredAt: shot something lately (lights them up). */
        public double firedAt = Double.NEGATIVE_INFINITY;
        /** EvilCrawlerShrugAt (Victim.Shrug) */
        public double shrugAt = Double.NEGATIVE_INFINITY;
        /** EvilCrawlerHolder: held by a crawler (Holder(ply), the HELD_VAR) */
        public EvilCrawler holder;
        /** EvilCrawlerInside: the crawler it is driving or kept inside (pilot) */
        public EvilCrawler inside;
        /** Footstep noise pacing */
        public double nextStep;
        /** A player's velocity measured on the server, blocks per second (GetVelocity). */
        public net.minecraft.world.phys.Vec3 velocity, lastPos;
        /** Holding sneak to let go while driving (EvilCrawlerLetGo). */
        public double letGoSince = Double.NaN;
        /** The pilot's last input (EvilCrawlerDrive). */
        public Object drive;
    }

    private static final Map<Entity, Mark> MARKS = new WeakHashMap<>();

    public static Mark of(Entity e) {
        return MARKS.computeIfAbsent(e, k -> new Mark());
    }

    public static Mark peek(Entity e) {
        return e == null ? null : MARKS.get(e);
    }

    public static void clear() {
        MARKS.clear();
    }
}
