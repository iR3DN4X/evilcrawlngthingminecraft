package com.ir3dn4x.evilcrawler;

import net.minecraft.world.entity.player.Player;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * iR3DN4X's Evil API (ported from the Garry's Mod Evil API's sv_soul.lua): watches players pull tricks on it (slip out of a grab, dodge a strike,
 * outrun it) and hands the crawler that eats them what they knew. The crawler's store has
 * tricks = { slip = 3, dodge = 5, outrun = 2 } (times to do it for the full skill).
 */
public final class Souls {
    public static final Souls CRAWLER = new Souls(Map.of("slip", 3.0, "dodge", 5.0, "outrun", 2.0));

    private final Map<String, Double> tricks;
    private final Map<UUID, Profile> profiles = new HashMap<>();

    public static final class Profile {
        final Map<String, Double> did = new HashMap<>();
        final Map<String, Double> at = new HashMap<>();
    }

    private Souls(Map<String, Double> tricks) {
        this.tricks = tricks;
    }

    public Profile profile(UUID id) {
        return profiles.computeIfAbsent(id, k -> new Profile());
    }

    public boolean watch(Player ply, String trick, double now) {
        return watch(ply, trick, 1, now);
    }

    public boolean watch(Player ply, String trick, double amount, double now) {
        if (!tricks.containsKey(trick) || ply == null) return false;
        Profile p = profile(ply.getUUID());
        Double last = p.at.get(trick);
        if (last != null && last == now) return false;
        p.at.put(trick, now);
        p.did.merge(trick, amount, Double::sum);
        return true;
    }

    public double did(UUID who, String trick) {
        Profile p = profiles.get(who);
        return p == null ? 0 : p.did.getOrDefault(trick, 0.0);
    }

    public double skill(UUID who, String trick) {
        Double full = tricks.get(trick);
        if (full == null) return 0;
        return Math.min(1, did(who, trick) / full);
    }

    /** Souls:Skills(who): the tricks it has any skill in, or null. */
    public Map<String, Double> skills(UUID who) {
        Map<String, Double> out = null;
        for (String trick : tricks.keySet()) {
            double k = skill(who, trick);
            if (k > 0) {
                if (out == null) out = new LinkedHashMap<>();
                out.put(trick, k);
            }
        }
        return out;
    }

    /** Souls:Digest(who): what they knew, then they forget it. */
    public Map<String, Double> digest(UUID who) {
        if (who == null) return null;
        Map<String, Double> skills = skills(who);
        Profile p = profiles.get(who);
        if (p != null) {
            p.did.clear();
            p.at.clear();
        }
        return skills;
    }
}
