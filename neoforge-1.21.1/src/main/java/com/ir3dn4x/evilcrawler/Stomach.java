package com.ir3dn4x.evilcrawler;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * iR3DN4X's Evil API (ported from the Garry's Mod Evil API's sv_stomach.lua): a record of everything a creature has eaten, for the stomach view
 * (/crawler stomach).
 */
public final class Stomach {
    public final List<Victim> victims = new ArrayList<>();

    /** Evil.Describe(ent) plus what the stomach adds. */
    public static final class Victim {
        public int n;
        public String name, kind, type, weapon;
        public boolean player;
        public double health, at;
        public double digested = -1; // -1 = still going down
        public int parts;
        public Map<String, Double> tricks;

        public Victim copy() {
            Victim v = new Victim();
            v.name = name;
            v.kind = kind;
            v.type = type;
            v.weapon = weapon;
            v.player = player;
            v.health = health;
            return v;
        }
    }

    public static Victim describe(Entity ent) {
        Victim v = new Victim();
        v.player = ent instanceof Player;
        v.name = ent.getName().getString();
        v.type = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(ent.getType()).toString();
        v.kind = v.player ? "player" : (ent instanceof Mob ? "npc" : "thing");
        if (ent instanceof LivingEntity le) {
            v.health = le.getMaxHealth();
            if (!le.getMainHandItem().isEmpty()) v.weapon = le.getMainHandItem().getHoverName().getString();
        }
        return v;
    }

    public Victim add(Victim v, double now) {
        v.n = victims.size() + 1;
        v.at = now;
        victims.add(v);
        return v;
    }

    public Victim eat(Entity ent, String kind, double now) {
        Victim v = describe(ent);
        if (kind != null) v.kind = kind;
        return add(v, now);
    }

    public void settle(Victim v, double now) {
        if (v.digested >= 0) return;
        v.digested = now;
    }
}
