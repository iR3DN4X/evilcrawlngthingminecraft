package com.ir3dn4x.evilcrawler.entity;

import com.ir3dn4x.evilcrawler.EvilCrawlerMod;
import com.ir3dn4x.evilcrawler.M;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.Map;

/**
 * debugoverlay, as particles: the surface probes (debug_probes), the line to its goal with the state
 * over it (debug_scent / debug), and the egg reports (debug, to the server log like MsgN).
 */
public final class Debug {
    private Debug() {}

    static final DustParticleOptions PROBE = new DustParticleOptions(new Vector3f(0, 0.78f, 1), 0.5f);
    static final Map<String, Vector3f> STATE_COLOR = new HashMap<>();

    static {
        STATE_COLOR.put("roam", new Vector3f(0.47f, 0.47f, 0.47f));
        STATE_COLOR.put("search", new Vector3f(1, 0.78f, 0));
        STATE_COLOR.put("listen", new Vector3f(0.7f, 1, 0));
        STATE_COLOR.put("scavenge", new Vector3f(0.55f, 0, 0));
        STATE_COLOR.put("track", new Vector3f(1, 0.47f, 0));
        STATE_COLOR.put("hunt", new Vector3f(1, 0, 0));
        STATE_COLOR.put("chase", new Vector3f(1, 0.24f, 0.24f));
        STATE_COLOR.put("flee", new Vector3f(0, 0.78f, 1));
        STATE_COLOR.put("hide", new Vector3f(0, 0.31f, 0.63f));
        STATE_COLOR.put("watch", new Vector3f(1, 0, 1));
        STATE_COLOR.put("rage", new Vector3f(1, 0.24f, 0));
    }

    static int lastProbeTick = -1;

    static void probe(CrawlerBody c, Vec3 from, Vec3 to) {
        if (!(c.level() instanceof ServerLevel l) || l.getGameTime() % 2 != 0) return;
        l.sendParticles(PROBE, to.x, to.y, to.z, 1, 0, 0, 0, 0);
    }

    static void goal(CrawlerBrain c) {
        if (!(c.level() instanceof ServerLevel l) || c.goal == null) return;
        Vector3f col = STATE_COLOR.getOrDefault(c.state, new Vector3f(1, 1, 1));
        DustParticleOptions dust = new DustParticleOptions(col, 0.8f);
        Vec3 a = c.bodyPos(), b = c.goal;
        int n = (int) Math.min(40, Math.max(2, a.distanceTo(b) / 0.5));
        for (int i = 0; i <= n; i++) {
            Vec3 p = M.lerp(i / (double) n, a, b);
            l.sendParticles(dust, p.x, p.y, p.z, 1, 0, 0, 0, 0);
        }
        String text = (c.state == null ? "puppet" : c.state) + " " + (c.hits == null ? 0 : c.hits.size());
        for (ServerPlayer p : l.players()) {
            if (p.distanceToSqr(a) < 64 * 64) p.displayClientMessage(Component.literal("[crawler] " + text), true);
        }
    }

    /** MsgN(string.format("[egg #%d] %s", ...)) */
    static void say(CrawlerBody c, String msg) {
        EvilCrawlerMod.LOGGER.info("[egg #{}] {}", c.getId(), msg);
    }
}
