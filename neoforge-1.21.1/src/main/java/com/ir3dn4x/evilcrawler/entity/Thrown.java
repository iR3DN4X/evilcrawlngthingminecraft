package com.ir3dn4x.evilcrawler.entity;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Props a crawler has flung (ENT:Hurl). In Garry's Mod a flung prop hurts whoever it hits through the
 * physics engine; Minecraft's loose things don't, so this watches each one for two seconds and lands
 * the blow when it reaches its target.
 */
public final class Thrown {
    private Thrown() {}

    record Flight(Entity prop, Entity target, EvilCrawler by, double mass, double until) {}

    private static final List<Flight> FLIGHTS = new ArrayList<>();

    static void track(Entity prop, Entity target, CrawlerBrain by, double mass, double now) {
        FLIGHTS.add(new Flight(prop, target, (EvilCrawler) by, mass, now + 2));
    }

    public static void tick(double now) {
        Iterator<Flight> it = FLIGHTS.iterator();
        while (it.hasNext()) {
            Flight f = it.next();
            if (now > f.until() || f.prop().isRemoved() || f.target().isRemoved()) {
                it.remove();
                continue;
            }
            if (f.prop().getBoundingBox().inflate(0.3).intersects(f.target().getBoundingBox())) {
                if (f.target() instanceof LivingEntity le) {
                    float dmg = (float) Math.max(1, Math.min(10, f.mass() / 15));
                    le.hurt(f.by().damageSources().mobProjectile(f.prop(), f.by()), dmg);
                }
                it.remove();
            }
        }
    }

    public static void clear() {
        FLIGHTS.clear();
    }
}
