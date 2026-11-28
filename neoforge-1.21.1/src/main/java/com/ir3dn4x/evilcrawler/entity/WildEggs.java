package com.ir3dn4x.evilcrawler.entity;

import com.ir3dn4x.evilcrawler.EvilCrawlerMod;
import com.ir3dn4x.evilcrawler.M;
import com.ir3dn4x.evilcrawler.Settings;
import com.ir3dn4x.evilcrawler.Trace;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Wild eggs (a Minecraft addition): now and then an egg turns up on its own near a player - somewhere
 * dark enough for a monster to spawn, out of everyone's sight, and as secluded as a crawler would want
 * for its own (the nest check from sv_eggs.lua). Left alone, it hatches; found first, it can be broken.
 * Works in every dimension; never in Peaceful; keeps to the population cap; a crawler hatched from a
 * wild egg despawns like a naturally spawned one.
 */
public final class WildEggs {
    private WildEggs() {}

    static final double MIN = 20, MAX = 56;      // blocks from the player
    static final double SEEN_RANGE = 64;         // anyone this close with a line to it sees it
    static final int TRIES = 32;
    static final int WILD_CAP = 2;               // wild eggs waiting at once, per dimension

    private static final Map<UUID, Double> NEXT = new HashMap<>();

    public static void tick(MinecraftServer server, double now) {
        if (!Settings.on("wild_eggs") || server.getTickCount() % 20 != 0) return;
        double avg = Settings.get("wild_egg_minutes") * 60;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (p.isSpectator()) continue;
            RandomSource r = p.getRandom();
            Double at = NEXT.get(p.getUUID());
            if (at == null || at > now + avg * 1.5) {
                NEXT.put(p.getUUID(), now + avg * M.rand(r, 0.5, 1.5));
                continue;
            }
            if (now < at) continue;
            NEXT.put(p.getUUID(), now + avg * M.rand(r, 0.5, 1.5));
            ServerLevel level = p.serverLevel();
            if (level.getDifficulty() == Difficulty.PEACEFUL || CrawlerEgg.eggsFull(level) || wildCount(level) >= WILD_CAP) continue;
            tryLay(level, p);
        }
    }

    static int wildCount(ServerLevel level) {
        int n = 0;
        for (Entity e : level.getAllEntities()) if (e instanceof CrawlerEgg egg && egg.wild && !egg.broken && !egg.hatched) n++;
        return n;
    }

    static boolean seen(ServerLevel level, Vec3 at) {
        for (Player p : level.players()) {
            if (!p.isAlive() || p.isSpectator()) continue;
            Vec3 eye = p.getEyePosition();
            if (eye.distanceToSqr(at) < SEEN_RANGE * SEEN_RANGE && !Trace.line(level, eye, at, Trace.Mask.OPAQUE).hit) return true;
        }
        return false;
    }

    /** Looks around the player for a spot an egg could be laid in, and lays one there. */
    public static CrawlerEgg tryLay(ServerLevel level, Player near) {
        EvilCrawler probe = EvilCrawlerMod.CRAWLER.get().create(level); // only its nest check is used; never added
        if (probe == null) return null;
        RandomSource r = level.getRandom();
        for (int i = 0; i < TRIES; i++) {
            double ang = r.nextDouble() * Math.PI * 2, dist = M.rand(r, MIN, MAX);
            Vec3 c = near.position().add(Math.cos(ang) * dist, M.rand(r, -12, 12), Math.sin(ang) * dist);
            BlockPos bp = BlockPos.containing(c);
            if (!level.isLoaded(bp) || !level.getWorldBorder().isWithinBounds(bp) || !level.getBlockState(bp).isAir()) continue;
            Trace.Hit tr = Trace.line(level, c, c.add(M.norm(M.vectorRand(r)).scale(8)));
            if (!tr.hit || tr.startSolid || tr.noDraw) continue;
            Vec3 normal = tr.normal;
            Vec3 at = tr.pos.add(normal.scale(CrawlerEggs.EGG_REST * M.U));
            if (!Monster.isDarkEnoughToSpawn(level, BlockPos.containing(at), r) || seen(level, at)) continue;
            CrawlerEggs.Measure m = probe.measure(at, normal);
            if (!CrawlerEggs.verdict(m)) continue;
            CrawlerEgg egg = EvilCrawlerMod.EGG.get().create(level);
            if (egg == null) return null;
            egg.lay(m.at, normal, m.fit, null);
            egg.wild = true;
            level.addFreshEntity(egg);
            return egg;
        }
        return null;
    }
}
