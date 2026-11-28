package com.ir3dn4x.evilcrawler.entity;

import com.ir3dn4x.evilcrawler.M;
import com.ir3dn4x.evilcrawler.net.Net;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/**
 * The original's sound.Play / EmitSound / util.Effect / ScreenShake / ViewPunch, with Minecraft's own
 * sounds and particles standing in for Half-Life 2's (which are Valve's and can't ship with this mod).
 * Sound levels are the Lua's dB numbers (75 = an ordinary sound); pitches are the Lua's 100-based ones.
 */
public final class Effects {
    private Effects() {}

    static final DustParticleOptions YELLOW_BLOOD = new DustParticleOptions(new Vector3f(0.85f, 0.75f, 0.1f), 1.2f);
    static final DustParticleOptions RED_BLOOD = new DustParticleOptions(new Vector3f(0.55f, 0.02f, 0.03f), 1.3f);

    public static float volume(double level) {
        return (float) Math.max(0.15, Math.pow(2, (level - 75) / 10.0));
    }

    public static float pitch(double p) {
        return (float) M.clamp(p / 100.0, 0.5, 2.0);
    }

    /** EmitSound on the crawler: follows its body. */
    public static void sound(CrawlerBody c, SoundEvent s, double level, double pitch) {
        Vec3 p = c.bodyPos();
        c.level().playSound(null, p.x, p.y, p.z, s, SoundSource.HOSTILE, volume(level), pitch(pitch));
    }

    /** sound.Play(path, pos, level, pitch, volume) */
    public static void at(ServerLevel l, Vec3 p, SoundEvent s, double level, double pitch, double vol) {
        l.playSound(null, p.x, p.y, p.z, s, SoundSource.HOSTILE, (float) (volume(level) * vol), pitch(pitch));
    }

    /** BloodImpact (yellow for the crawler's own blood). */
    public static void blood(ServerLevel l, Vec3 p, boolean yellow, int count) {
        l.sendParticles(yellow ? YELLOW_BLOOD : RED_BLOOD, p.x, p.y, p.z, count, 0.12, 0.12, 0.12, 0.02);
    }

    /** bloodspray: a fountain of red in a direction. */
    public static void spray(ServerLevel l, Vec3 p, Vec3 dir, int count) {
        for (int i = 0; i < count; i++) {
            Vec3 d = M.norm(dir.add(M.vectorRand(l.getRandom()).scale(0.6))).scale(0.15 + l.getRandom().nextDouble() * 0.25);
            l.sendParticles(RED_BLOOD, p.x, p.y, p.z, 0, d.x, d.y, d.z, 1);
        }
        l.sendParticles(ParticleTypes.DAMAGE_INDICATOR, p.x, p.y, p.z, 2, 0.1, 0.1, 0.1, 0.05);
    }

    public static void sparks(ServerLevel l, Vec3 p, Vec3 n) {
        l.sendParticles(ParticleTypes.ELECTRIC_SPARK, p.x, p.y, p.z, 8, 0.15, 0.15, 0.15, 0.2);
        l.sendParticles(ParticleTypes.CRIT, p.x, p.y, p.z, 6, 0.1, 0.1, 0.1, 0.3);
    }

    /** cball_explode: the sear's flash. */
    public static void flash(ServerLevel l, Vec3 p) {
        l.sendParticles(ParticleTypes.FLASH, p.x, p.y, p.z, 1, 0, 0, 0, 0);
        l.sendParticles(ParticleTypes.FLAME, p.x, p.y, p.z, 30, 0.3, 0.5, 0.3, 0.08);
        l.sendParticles(ParticleTypes.LAVA, p.x, p.y, p.z, 6, 0.2, 0.3, 0.2, 0);
    }

    /** util.ScreenShake(at, amplitude, ..., radius): every player within radius (units) feels it. */
    public static void shake(ServerLevel l, Vec3 at, double amplitude, double radius) {
        double r = radius * M.U;
        for (ServerPlayer p : l.players()) {
            double d = p.position().distanceTo(at);
            if (d < r) Net.punch(p, (float) (amplitude * (1 - d / r)), 0, 0, true);
        }
    }

    /** ply:ViewPunch(Angle(p, y, r)) */
    public static void punch(Entity e, double pitch, double yaw, double roll) {
        if (e instanceof ServerPlayer p) Net.punch(p, (float) pitch, (float) yaw, (float) roll, false);
    }

    /** Nip(rag): a little bite while it's held. */
    public static void nip(Corpse rag) {
        if (rag.level() instanceof ServerLevel l) {
            Vec3 p = rag.middle();
            at(l, p, SoundEvents.PLAYER_ATTACK_WEAK, 55, M.randInt(l.getRandom(), 130, 160), 0.4);
        }
    }
}
