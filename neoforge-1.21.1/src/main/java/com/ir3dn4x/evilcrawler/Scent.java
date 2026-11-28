package com.ir3dn4x.evilcrawler;

import com.ir3dn4x.evilcrawler.entity.EvilCrawler;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.BiFunction;
import java.util.function.Predicate;

/**
 * sv_scent.lua: every quarter second players and NPCs (mobs) leave a node on their trail. Nodes fade with
 * a 45 second half-life and are gone after 240. Crawlers sniff the strongest node within 400 units and
 * follow the trail forward. A body that dies leaves a "reek" of spokes leading in to it.
 *
 * One scent map per dimension. To keep servers that never see a crawler from paying for it, mobs leave
 * trails only while a crawler is out in their dimension (players always do, as in the original).
 */
public final class Scent {
    public static final double DROP_INTERVAL = 0.25;
    private static final double DROP_SPACING = 48;
    private static final double LINGER_REFRESH = 3;
    private static final double TELEPORT = 512;
    private static final double HALF_LIFE = 45;
    private static final double MAX_AGE = 240;
    private static final double BLEED_TIME = 10;
    private static final double NPC_SLOW = 40, NPC_FAST = 240;
    private static final double FEAR = 1.5;
    private static final double FIGHTING = 0.4;
    private static final double CELL = 128;
    private static final int DEATH_SPOKES = 8;
    private static final double DEATH_STEP = 120;
    private static final double DEATH_REACH = 960;
    private static final double DEATH_LIFT = 16;
    public static final double FRESH = 3;

    public static final class Node {
        public Vec3 pos;
        public double time, strength;
        public Trail trail;
        public Node prev, next;
        public boolean npc, fear, dead;
        long cell;
        public Vec3 ground, normal;
    }

    public static final class Trail {
        public Entity owner;
        public boolean death;
        public List<Trail> cloud;
        public Node first, last;
    }

    private static final Map<ServerLevel, Scent> LEVELS = new WeakHashMap<>();

    public static Scent of(ServerLevel level) {
        return LEVELS.computeIfAbsent(level, l -> new Scent());
    }

    public static void clearAll() {
        LEVELS.clear();
    }

    final Map<Long, Set<Node>> cells = new HashMap<>();
    public final Set<Trail> trails = Collections.newSetFromMap(new IdentityHashMap<>());
    public final Map<Entity, Trail> active = new WeakHashMap<>();
    public final Map<Entity, List<Trail>> reeks = new WeakHashMap<>();
    /** Scent.npcs: the NPCs (mobs) in this dimension that crawlers look at. */
    public final Set<Mob> npcs = Collections.newSetFromMap(new WeakHashMap<>());
    private final Map<Entity, Vec3> lastPos = new WeakHashMap<>();
    private final Map<Entity, Double> speed = new WeakHashMap<>();
    private static final Map<Entity, Double> HURT_AT = new WeakHashMap<>();

    private static long key(long ix, long iy, long iz) {
        return ((ix + (1L << 20)) << 42) | ((iy + (1L << 20)) << 21) | (iz + (1L << 20));
    }

    private static long cellOf(Vec3 p) {
        return key((long) Math.floor(p.x / (CELL * M.U)), (long) Math.floor(p.y / (CELL * M.U)), (long) Math.floor(p.z / (CELL * M.U)));
    }

    private void insert(Node node) {
        long k = cellOf(node.pos);
        cells.computeIfAbsent(k, x -> Collections.newSetFromMap(new IdentityHashMap<>())).add(node);
        node.cell = k;
    }

    private void remove(Node node) {
        Set<Node> cell = cells.get(node.cell);
        if (cell != null) {
            cell.remove(node);
            if (cell.isEmpty()) cells.remove(node.cell);
        }
        node.dead = true;
    }

    private void air(List<Trail> cloud) {
        for (Trail trail : cloud) {
            Node node = trail.first;
            while (node != null) {
                remove(node);
                node = node.next;
            }
            trails.remove(trail);
        }
    }

    /** Scent.Reek(pos, owner, strength): spokes of scent leading in to a body. */
    public void reek(ServerLevel level, Vec3 pos, Entity owner, double strength, double now) {
        if (owner != null && reeks.containsKey(owner)) air(reeks.get(owner));
        Vec3 center = pos.add(0, DEATH_LIFT * M.U, 0);
        List<Trail> cloud = new ArrayList<>();
        double turn = M.rand(level.getRandom(), 0, Math.PI * 2);
        for (int i = 1; i <= DEATH_SPOKES; i++) {
            double a = turn + i / (double) DEATH_SPOKES * Math.PI * 2;
            Vec3 dir = new Vec3(Math.cos(a), 0, Math.sin(a));
            Trace.Hit tr = Trace.line(level, center, center.add(dir.scale(DEATH_REACH * M.U)));
            Trail trail = new Trail();
            trail.owner = owner;
            trail.death = true;
            trail.cloud = cloud;
            for (int k = (int) Math.floor(tr.fraction * DEATH_REACH / DEATH_STEP); k >= 0; k--) {
                Node node = new Node();
                node.pos = center.add(dir.scale(k * DEATH_STEP * M.U));
                node.time = now;
                node.trail = trail;
                node.prev = trail.last;
                node.strength = strength / (1 + k * DEATH_STEP / DEATH_REACH);
                if (trail.last != null) trail.last.next = node;
                else trail.first = node;
                trail.last = node;
                insert(node);
            }
            trails.add(trail);
            cloud.add(trail);
        }
        if (owner != null) reeks.put(owner, cloud);
    }

    public static double intensity(Node node, double now) {
        return node.strength * Math.pow(0.5, (now - node.time) / HALF_LIFE);
    }

    public static void hurt(Entity ent, double now) {
        HURT_AT.put(ent, now);
    }

    public static double hurtAt(Entity ent) {
        return HURT_AT.getOrDefault(ent, Double.NEGATIVE_INFINITY);
    }

    /** How fast an NPC moved over the last drop interval (EvilCrawlerSpeed), units per second. */
    public double speedOf(Entity ent) {
        return speed.getOrDefault(ent, 0.0);
    }

    private double strength(Entity ent, double now) {
        double s = 1;
        if (ent instanceof Mob mob) {
            s = M.lerp(M.clamp((speedOf(ent) - NPC_SLOW) / (NPC_FAST - NPC_SLOW), 0, 1), 0.6, 1.6);
            if (mob.getTarget() != null) s += FIGHTING;
            if (Presence.afraid(ent, now)) s += FEAR;
        } else if (ent instanceof Player ply) {
            if (ply.isCrouching()) s = 0.35;
            else if (ply.isSprinting()) s = 1.6;
        }
        if (now - hurtAt(ent) < BLEED_TIME) s += 1.5;
        return s;
    }

    private static boolean leavesScent(Entity ent) {
        if (ent instanceof Mob mob) {
            return mob.isAlive() && !Victims.isVictim(mob) && EvilCrawler.walks(mob);
        }
        if (ent instanceof Player ply) {
            return ply.isAlive() && !ply.isSpectator() && !Victims.isVictim(ply) && !EvilCrawler.ignoresPlayers();
        }
        return false;
    }

    private void drop(LivingEntity ent, double now) {
        Vec3 pos = ent.position();
        Trail trail = active.get(ent);
        Node last = trail != null ? trail.last : null;
        if (last != null) {
            double moved = pos.distanceTo(last.pos) / M.U;
            if (moved > TELEPORT) trail = null;
            else if (moved < DROP_SPACING && now - last.time < LINGER_REFRESH) return;
        }
        if (trail == null) {
            trail = new Trail();
            trail.owner = ent;
            active.put(ent, trail);
            trails.add(trail);
        }
        Node node = new Node();
        node.pos = pos;
        node.time = now;
        node.strength = strength(ent, now);
        node.trail = trail;
        node.prev = trail.last;
        node.npc = ent instanceof Mob;
        node.fear = Presence.afraid(ent, now);
        if (trail.last != null) trail.last.next = node;
        else trail.first = node;
        trail.last = node;
        insert(node);
    }

    private void prune(double now) {
        for (Trail trail : trails.toArray(new Trail[0])) {
            Node node = trail.first;
            while (node != null && now - node.time > MAX_AGE) {
                remove(node);
                node = node.next;
            }
            if (node != null) {
                node.prev = null;
                trail.first = node;
            } else {
                trails.remove(trail);
                if (trail.owner != null && active.get(trail.owner) == trail) active.remove(trail.owner);
            }
        }
    }

    /** Scent.Strongest(pos, radius, now, weigh, reach), radius in Hammer units. */
    public Node strongest(Vec3 pos, double radius, double now, BiFunction<Node, Double, Double> weigh, Predicate<Node> reach, double[] outIntensity) {
        Node best = null;
        double bestIntensity = 0;
        double r = radius * M.U, r2 = r * r, c = CELL * M.U;
        long x0 = (long) Math.floor((pos.x - r) / c), x1 = (long) Math.floor((pos.x + r) / c);
        long y0 = (long) Math.floor((pos.y - r) / c), y1 = (long) Math.floor((pos.y + r) / c);
        long z0 = (long) Math.floor((pos.z - r) / c), z1 = (long) Math.floor((pos.z + r) / c);
        for (long ix = x0; ix <= x1; ix++) {
            for (long iy = y0; iy <= y1; iy++) {
                for (long iz = z0; iz <= z1; iz++) {
                    Set<Node> cell = cells.get(key(ix, iy, iz));
                    if (cell == null) continue;
                    for (Node node : cell.toArray(new Node[0])) {
                        if (node.pos.distanceToSqr(pos) <= r2) {
                            double i = weigh != null ? weigh.apply(node, now) : intensity(node, now);
                            if (i > bestIntensity && (reach == null || reach.test(node))) {
                                best = node;
                                bestIntensity = i;
                            }
                        }
                    }
                }
            }
        }
        if (outIntensity != null) outIntensity[0] = bestIntensity;
        return best;
    }

    /** The EvilCrawlerScent timer, every DROP_INTERVAL. */
    public void tick(ServerLevel level, double now, boolean crawlersOut) {
        for (Player ply : level.players()) visit(ply, now);
        if (crawlersOut) {
            for (Mob npc : npcs.toArray(new Mob[0])) {
                if (npc == null || npc.isRemoved() || npc.level() != level) npcs.remove(npc);
                else visit(npc, now);
            }
        }
        prune(now);
    }

    private void visit(LivingEntity ent, double now) {
        if (ent instanceof Mob) {
            Vec3 pos = ent.position();
            Vec3 lp = lastPos.get(ent);
            speed.put(ent, lp != null ? pos.distanceTo(lp) / M.U / DROP_INTERVAL : 0.0);
            lastPos.put(ent, pos);
        }
        if (leavesScent(ent)) drop(ent, now);
        else active.remove(ent);
    }

    public void removed(Entity ent) {
        npcs.remove(ent);
        active.remove(ent);
        List<Trail> cloud = reeks.remove(ent);
        if (cloud != null) air(cloud);
    }

    /** Every trail node near a point, for the scent view and debug. */
    public List<Trail> trailList() {
        return new ArrayList<>(trails);
    }

    public static Set<ServerLevel> levels() {
        return new HashSet<>(LEVELS.keySet());
    }
}
