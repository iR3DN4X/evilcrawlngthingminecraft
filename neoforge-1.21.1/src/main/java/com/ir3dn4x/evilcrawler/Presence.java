package com.ir3dn4x.evilcrawler;

import com.ir3dn4x.evilcrawler.entity.EvilCrawler;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * iR3DN4X's Evil API (ported from the Garry's Mod Evil API's sh_presence.lua): anything evil scares the NPCs (mobs) around it. Scared ones run
 * from it when it gets close, and a scare can be pushed on a crowd at once (Frighten). The crawler
 * registers a presence of reach 400.
 */
public final class Presence {
    private Presence() {}

    private static final double UPDATE = 0.5;
    private static final double FULL = 90;
    private static final double FLEE_DIST = 400;
    private static final double FLEE_AGAIN = 1.5;
    private static final double SHY = 0.5;

    public record P(double reach) {}

    private static final Map<Entity, P> PRESENCES = new WeakHashMap<>();
    private static final Map<Entity, Double> FEAR_UNTIL = new WeakHashMap<>();
    private static final Map<Entity, Double> FLEE_AT = new WeakHashMap<>();
    private static double nextUpdate;

    private static double setting(String n) {
        return Settings.get("presence_" + n);
    }

    /** NPC = a mob that is not itself evil. */
    public static boolean creature(Entity e) {
        return e instanceof Mob && e.isAlive() && !(e instanceof EvilCrawler);
    }

    private static boolean busy(Entity e) {
        return Victims.held(e) || !e.isAlive() || (e instanceof Mob m && m.isNoAi());
    }

    public static void presence(Entity ent, double reach) {
        PRESENCES.put(ent, new P(reach));
    }

    public static void absent(Entity ent) {
        PRESENCES.remove(ent);
    }

    public static boolean afraid(Entity ent, double now) {
        Double until = FEAR_UNTIL.get(ent);
        return ent != null && until != null && now < until;
    }

    public static double fear(Entity ent, double now) {
        Double until = FEAR_UNTIL.get(ent);
        if (until == null) return 0;
        return M.clamp((until - now) / FULL, 0, 1);
    }

    /** Evil.Scare(ent, seconds) */
    public static void scare(Entity ent, double seconds, double now) {
        if (ent == null || (!creature(ent) && !(ent instanceof Player))) return;
        seconds = seconds * setting("fear");
        if (seconds <= 0) return;
        double was = FEAR_UNTIL.getOrDefault(ent, 0.0);
        FEAR_UNTIL.put(ent, Math.min(Math.max(was, now) + seconds, now + FULL * setting("fear")));
    }

    private static void run(Mob npc, Vec3 from, double now) {
        FLEE_AT.put(npc, now + FLEE_AGAIN);
        Vec3 pos = npc.position();
        Vec3 away = new Vec3(pos.x - from.x, 0, pos.z - from.z);
        if (away.lengthSqr() < 1 * M.U * M.U) {
            Vec3 r = M.vectorRand(npc.getRandom());
            away = new Vec3(r.x, 0, r.z);
        }
        away = M.norm(away);
        Vec3 to = pos.add(away.scale(FLEE_DIST * M.U));
        if (npc instanceof PathfinderMob pm) {
            if (pm.getTarget() instanceof EvilCrawler) pm.setTarget(null);
            pm.getNavigation().moveTo(to.x, to.y, to.z, 1.6);
        }
    }

    public static void flee(Mob npc, Vec3 from, double now) {
        if (!creature(npc) || busy(npc)) return;
        run(npc, from, now);
    }

    /** Evil.Frighten(pos, radius, seconds, flee) - radius in Hammer units. */
    public static void frighten(ServerLevel level, Vec3 pos, double radius, double seconds, boolean flee, double now) {
        double r = radius * M.U;
        for (Entity e : level.getEntities((Entity) null, new AABB(pos, pos).inflate(r), Presence::creature)) {
            if (e.position().distanceToSqr(pos) <= r * r && !busy(e)) {
                scare(e, seconds, now);
                if (flee && setting("flee") > 0 && afraid(e, now) && e instanceof Mob m) run(m, pos, now);
            }
        }
    }

    private static Object[] nearest(Mob npc, double fear) {
        Vec3 pos = npc.position();
        Vec3 best = null;
        double bestDist = 0;
        for (Map.Entry<Entity, P> e : PRESENCES.entrySet()) {
            Entity ent = e.getKey();
            if (ent == null || !ent.isAlive() || ent == npc || ent.level() != npc.level()) continue;
            if (ent instanceof EvilCrawler c && !c.awake()) continue;
            Vec3 point = ent instanceof EvilCrawler c ? c.bodyPos() : ent.position();
            double d = pos.distanceTo(point) / M.U;
            if (d <= e.getValue().reach() * M.lerp(fear, SHY, 1) && (best == null || d < bestDist)) {
                best = point;
                bestDist = d;
            }
        }
        return best == null ? null : new Object[] { best };
    }

    /** The Think hook: every half second scared NPCs run from the nearest presence. */
    public static void tick(double now) {
        if (now < nextUpdate) return;
        nextUpdate = now + UPDATE;
        if (setting("fear") <= 0) return;
        boolean flee = setting("flee") > 0;
        FEAR_UNTIL.entrySet().removeIf(e -> e.getKey() == null || !e.getKey().isAlive() || now >= e.getValue());
        if (!flee) return;
        for (Entity ent : FEAR_UNTIL.keySet().toArray(new Entity[0])) {
            if (!(ent instanceof Mob npc) || !creature(ent) || busy(ent)) continue;
            if (now < FLEE_AT.getOrDefault(ent, 0.0)) continue;
            Object[] from = nearest(npc, fear(ent, now));
            if (from != null) run(npc, (Vec3) from[0], now);
        }
    }

    /** Players respawning forget their fear. */
    public static void forget(LivingEntity ent) {
        FEAR_UNTIL.remove(ent);
    }

    public static void clear() {
        PRESENCES.clear();
        FEAR_UNTIL.clear();
        FLEE_AT.clear();
        nextUpdate = 0;
    }
}
