package com.ir3dn4x.evilcrawler.entity;

import com.ir3dn4x.evilcrawler.EvilCrawlerMod;
import com.ir3dn4x.evilcrawler.M;
import com.ir3dn4x.evilcrawler.Marks;
import com.ir3dn4x.evilcrawler.Presence;
import com.ir3dn4x.evilcrawler.Scent;
import com.ir3dn4x.evilcrawler.Settings;
import com.ir3dn4x.evilcrawler.Stomach;
import com.ir3dn4x.evilcrawler.Victims;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.monster.AbstractIllager;
import net.minecraft.world.entity.monster.AbstractSkeleton;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.entity.monster.Witch;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.monster.piglin.AbstractPiglin;
import net.minecraft.world.entity.npc.AbstractVillager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * The ragdoll. Garry's Mod swaps a grabbed NPC (or an overpowered player) for a physics ragdoll and
 * hides the real one; this is that ragdoll for Minecraft: a body that wears the victim's look, is held
 * and dragged by the crawler, thrashes while whoever is inside comes round or goes under, and is eaten
 * a part at a time (head, chest, belly, pelvis, thighs, calves). A living NPC is kept inside it until it
 * dies or gets up and runs; a player inside is hidden and carried along with it.
 */
public class Corpse extends Entity {
    static final EntityDataAccessor<String> KIND = SynchedEntityData.defineId(Corpse.class, EntityDataSerializers.STRING);
    static final EntityDataAccessor<CompoundTag> LOOK = SynchedEntityData.defineId(Corpse.class, EntityDataSerializers.COMPOUND_TAG);
    static final EntityDataAccessor<Integer> EATEN = SynchedEntityData.defineId(Corpse.class, EntityDataSerializers.INT);
    static final EntityDataAccessor<Integer> KEPT = SynchedEntityData.defineId(Corpse.class, EntityDataSerializers.INT);
    static final EntityDataAccessor<Boolean> WHOLE = SynchedEntityData.defineId(Corpse.class, EntityDataSerializers.BOOLEAN);
    static final EntityDataAccessor<Integer> TINT = SynchedEntityData.defineId(Corpse.class, EntityDataSerializers.INT);
    static final EntityDataAccessor<Vector3f> AXIS = SynchedEntityData.defineId(Corpse.class, EntityDataSerializers.VECTOR3);
    static final EntityDataAccessor<Float> THRASH = SynchedEntityData.defineId(Corpse.class, EntityDataSerializers.FLOAT);
    static final EntityDataAccessor<Boolean> HUMANOID = SynchedEntityData.defineId(Corpse.class, EntityDataSerializers.BOOLEAN);
    static final EntityDataAccessor<Vector3f> VDIM = SynchedEntityData.defineId(Corpse.class, EntityDataSerializers.VECTOR3);
    static final EntityDataAccessor<Integer> INSIDE = SynchedEntityData.defineId(Corpse.class, EntityDataSerializers.INT);
    static final EntityDataAccessor<Integer> EATER = SynchedEntityData.defineId(Corpse.class, EntityDataSerializers.INT);
    static final EntityDataAccessor<Float> GRIP = SynchedEntityData.defineId(Corpse.class, EntityDataSerializers.FLOAT);

    /** How long a body nobody is inside lies about before it is cleaned up (a ragdoll would stay forever). */
    public static final double LINGER = 600;
    /** EvilCrawlerReek: how often a rotting body gives off scent, and how far it must move to again. */
    static final double REEK_REFRESH = 40, REEK_MOVED = 150, FRESH_TIME = 60, REEK_FRESH = 3, REEK_STALE = 1.5;

    public Corpse(EntityType<? extends Corpse> type, Level level) {
        super(type, level);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder b) {
        b.define(KIND, "minecraft:zombie");
        b.define(LOOK, new CompoundTag());
        b.define(EATEN, 0);
        b.define(KEPT, 0);
        b.define(WHOLE, false);
        b.define(TINT, 0xFFFFFF);
        b.define(AXIS, new Vector3f(1, 0, 0));
        b.define(THRASH, 0f);
        b.define(HUMANOID, true);
        b.define(VDIM, new Vector3f(0.6f, 1.8f, 0));
        b.define(INSIDE, -1);
        b.define(EATER, -1);
        b.define(GRIP, 0.7f);
    }

    // ---- server state (the ragdoll's EvilCrawler* fields and the Victim fields) ----
    public EvilCrawler holder;
    public double sedation, nextCry, nextNip, nextThrash, letGoAt = Double.NaN, bled;
    public boolean maimed, opened, charred;
    public Voice voice;
    public float pitch = 1;
    public double ownerHealth, ownerMaxHealth;
    CompoundTag storedMob;
    ServerPlayer ownerPlayer;
    /** EvilCrawlerPlayer: the player this body is (or was). */
    public UUID playerId;
    public Stomach.Victim who;
    public final Map<EvilCrawler, Stomach.Victim> meals = new HashMap<>();
    public int rips;
    public double diedAt = Double.NaN, reekAt;
    Vec3 reekPos;
    public boolean insideVoiced;
    public double bornAt = Double.NaN;
    /** The bones it's hung by while held (1.0 head .. 0 feet), for the hanging look. */
    double hangFrac = 0.7;

    // ---- every body in a dimension (the carrion table) ----
    private static final Map<Level, java.util.Set<Corpse>> ALL = new java.util.WeakHashMap<>();

    public static java.util.List<Corpse> all(Level level) {
        java.util.Set<Corpse> s = ALL.get(level);
        return s == null ? java.util.List.of() : new java.util.ArrayList<>(s);
    }

    @Override
    public void onAddedToLevel() {
        super.onAddedToLevel();
        if (!level().isClientSide) ALL.computeIfAbsent(level(), l -> java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>())).add(this);
    }

    @Override
    public void onRemovedFromLevel() {
        super.onRemovedFromLevel();
        java.util.Set<Corpse> s = ALL.get(level());
        if (s != null) s.remove(this);
    }

    public static boolean humanoid(Entity e) {
        return e instanceof Player || e instanceof AbstractVillager || e instanceof Zombie || e instanceof AbstractSkeleton
            || e instanceof AbstractIllager || e instanceof Witch || e instanceof AbstractPiglin || e instanceof EnderMan;
    }

    /** Victim.Body(ent): a body that looks like ent, where ent is. */
    public static Corpse of(LivingEntity ent, boolean living) {
        if (!(ent.level() instanceof ServerLevel sl)) return null;
        Corpse rag = EvilCrawlerMod.CORPSE.get().create(sl);
        if (rag == null) return null;
        ResourceLocation id = BuiltInRegistries.ENTITY_TYPE.getKey(ent.getType());
        rag.entityData.set(KIND, id.toString());
        CompoundTag look = new CompoundTag();
        if (ent instanceof Player p) {
            look.putUUID("PlayerId", p.getUUID());
            look.putString("PlayerName", p.getGameProfile().getName());
            rag.playerId = p.getUUID();
        } else {
            CompoundTag all = new CompoundTag();
            ent.saveWithoutId(all);
            for (String k : new String[] { "Brain", "Offers", "Gossips", "Inventory", "Attributes", "active_effects", "ActiveEffects",
                "Passengers", "leash", "Leash", "Pos", "Motion", "UUID", "Xp", "LastRestock", "RestocksToday" }) all.remove(k);
            look = all;
        }
        rag.entityData.set(LOOK, look);
        rag.entityData.set(HUMANOID, humanoid(ent));
        rag.entityData.set(VDIM, new Vector3f(ent.getBbWidth(), ent.getBbHeight(), 0));
        rag.moveTo(ent.getX(), ent.getY() + Math.min(0.3, ent.getBbHeight() * 0.3), ent.getZ(), ent.getYRot(), 0);
        double yaw = Math.toRadians(ent.getYRot());
        Vec3 axis = living ? M.UP : new Vec3(-Math.sin(yaw), 0, Math.cos(yaw));
        rag.setAxis(axis);
        rag.who = Stomach.describe(ent);
        rag.voice = Voice.of(ent);
        rag.bornAt = EvilCrawlerMod.now();
        rag.diedAt = living ? Double.NaN : EvilCrawlerMod.now();
        if (ent.isOnFire()) rag.setRemainingFireTicks(ent.getRemainingFireTicks());
        sl.addFreshEntity(rag);
        return rag;
    }

    // ---- what's inside ----

    /** Hold(rag, ent, holder, sedation) */
    public void hold(LivingEntity owner, EvilCrawler by, double sed, double now) {
        holder = by;
        if (owner instanceof Player p) playerId = p.getUUID();
        sedation = sed;
        pitch = M.randInt(random, 94, 106) / 100f;
        nextCry = now + M.rand(random, 0.8, 1.4);
        ownerHealth = owner.getHealth();
        ownerMaxHealth = owner.getMaxHealth();
        Presence.frighten((ServerLevel) level(), position(), Victims.STRIKE_FEAR_RADIUS, Victims.STRIKE_FEAR_TIME, false, now);
    }

    /** Hide(npc): the NPC goes into the body, out of the world, until it dies or gets up. */
    public void storeInside(Mob npc) {
        CompoundTag tag = new CompoundTag();
        if (!npc.save(tag)) return;
        storedMob = tag;
        ownerHealth = npc.getHealth();
        ownerMaxHealth = npc.getMaxHealth();
        Marks.Mark m = Marks.of(npc);
        m.victimOf = null;
        m.body = this;
        npc.discard();
    }

    /** A player overpowered by it: hidden, carried along inside the body. */
    public void keepPlayer(ServerPlayer ply) {
        ownerPlayer = ply;
        playerId = ply.getUUID();
        ownerHealth = ply.getHealth();
        ownerMaxHealth = ply.getMaxHealth();
        Marks.of(ply).body = this;
        ply.stopRiding();
        ply.setInvisible(true);
        entityData.set(INSIDE, ply.getId());
    }

    public ServerPlayer playerInside() {
        if (ownerPlayer == null) return null;
        if (ownerPlayer.isRemoved() || !ownerPlayer.isAlive() || Victims.bodyOf(ownerPlayer) != this) {
            ownerPlayer = null;
            entityData.set(INSIDE, -1);
            return null;
        }
        return ownerPlayer;
    }

    /** The player id inside, for the client. */
    public int insideId() {
        return entityData.get(INSIDE);
    }

    public boolean ownerAlive() {
        if (storedMob != null) return ownerHealth > 0;
        return playerInside() != null;
    }

    public boolean ownerGodly() {
        ServerPlayer p = playerInside();
        return p != null && (p.isCreative() || p.getAbilities().invulnerable);
    }

    /** Let our own damage through to a player kept inside (everything else is stopped). */
    public static boolean letThrough;

    public void hurtOwner(double amount, Entity attacker) {
        if (storedMob != null) {
            ownerHealth -= amount;
            return;
        }
        ServerPlayer p = playerInside();
        if (p == null) return;
        DamageSource src = attacker instanceof LivingEntity le ? (le instanceof Player pl ? damageSources().playerAttack(pl) : damageSources().mobAttack(le))
            : damageSources().generic();
        letThrough = true;
        try {
            p.invulnerableTime = 0;
            p.hurt(src, (float) amount);
        } finally {
            letThrough = false;
        }
        ownerHealth = p.isAlive() ? p.getHealth() : 0;
    }

    /** A rip on a player inside: an ordinary mob bite, armour and all. */
    public void bitePlayer(EvilCrawler crawler, double amount) {
        ServerPlayer p = playerInside();
        if (p == null) return;
        letThrough = true;
        try {
            p.invulnerableTime = 0;
            p.hurt(crawler.damageSources().mobAttack(crawler), (float) amount);
        } finally {
            letThrough = false;
        }
        ownerHealth = p.isAlive() ? p.getHealth() : 0;
    }

    /** Victim.Kill's ending: whoever was inside is dead; the body stays to be eaten. */
    public void killOwner(Entity attacker) {
        if (storedMob != null) {
            storedMob = null;
            ownerHealth = 0;
            diedAt = EvilCrawlerMod.now();
            return;
        }
        ServerPlayer p = playerInside();
        if (p != null) {
            letThrough = true;
            try {
                p.invulnerableTime = 0;
                p.hurt(EvilCrawlerMod.eaten(level(), attacker), Float.MAX_VALUE);
            } finally {
                letThrough = false;
            }
            if (p.isAlive()) return; // a totem saved them
            released(p);
        }
        ownerHealth = 0;
        diedAt = EvilCrawlerMod.now();
    }

    /** Called when a player inside dies or gets out. */
    void released(ServerPlayer p) {
        Marks.Mark m = Marks.peek(p);
        if (m != null && m.body == this) m.body = null;
        p.setInvisible(false);
        if (ownerPlayer == p) ownerPlayer = null;
        entityData.set(INSIDE, -1);
    }

    /** GetUp(rag, npc): it comes round and runs for it. */
    public void getUp(double now) {
        ServerLevel sl = (ServerLevel) level();
        Vec3 dims = new Vec3(entityData.get(VDIM));
        if (storedMob != null) {
            CompoundTag tag = storedMob;
            storedMob = null;
            Entity e = EntityType.loadEntityRecursive(tag, sl, x -> x);
            if (e instanceof LivingEntity le) {
                Vec3 spot = standingSpot(dims);
                le.moveTo(spot.x, spot.y, spot.z, random.nextFloat() * 360, 0);
                le.setHealth((float) Math.max(1, ownerHealth));
                le.setDeltaMovement(Vec3.ZERO);
                if (!sl.addFreshEntity(le)) sl.addWithUUID(le);
                Marks.Mark m = Marks.of(le);
                m.body = null;
                m.victimOf = null;
                Presence.scare(le, Victims.ESCAPE_FEAR, now);
                if (le instanceof PathfinderMob pm) {
                    Vec3 r = M.vectorRand(random);
                    Vec3 to = spot.add(r.x * 12, 0, r.z * 12);
                    pm.getNavigation().moveTo(to.x, to.y, to.z, 1.6);
                }
            }
        } else {
            ServerPlayer p = playerInside();
            if (p != null) {
                released(p);
                Vec3 spot = standingSpot(new Vec3(p.getBbWidth(), p.getBbHeight(), 0));
                p.teleportTo(spot.x, spot.y, spot.z);
                Presence.scare(p, Victims.ESCAPE_FEAR, now);
            }
        }
        discard();
    }

    static final double[][] STANDING_OFFSETS = { { 0, 0 }, { 24, 0 }, { -24, 0 }, { 0, 24 }, { 0, -24 } };

    /** StandingSpot(npc, rag) */
    Vec3 standingSpot(Vec3 dims) {
        double w = Math.max(0.2, dims.x) / 2, h = Math.max(0.2, dims.y);
        for (double[] off : STANDING_OFFSETS) {
            Vec3 from = position().add(off[0] * M.U, 8 * M.U, off[1] * M.U);
            for (int i = 0; i <= 24; i++) {
                Vec3 at = from.subtract(0, i * 4 * M.U, 0);
                AABB box = new AABB(at.x - w, at.y, at.z - w, at.x + w, at.y + h, at.z + w);
                if (!level().noCollision(box)) {
                    if (i == 0) break;
                    Vec3 up = at.add(0, 4 * M.U, 0);
                    return up;
                }
                if (i == 24) return at;
            }
        }
        return position();
    }

    // ---- the body's parts ----
    public int eatenMask() { return entityData.get(EATEN); }
    public void setEatenMask(int v) { entityData.set(EATEN, v); }
    public int keptMask() { return entityData.get(KEPT); }
    public void setKeptMask(int v) { entityData.set(KEPT, v); }
    public boolean whole() { return entityData.get(WHOLE); }
    public void setWhole(boolean v) { entityData.set(WHOLE, v); }
    public boolean isHumanoid() { return entityData.get(HUMANOID); }
    public String kind() { return entityData.get(KIND); }
    public CompoundTag look() { return entityData.get(LOOK); }
    public Vec3 victimDims() { return new Vec3(entityData.get(VDIM)); }
    public int tint() { return entityData.get(TINT); }
    public void setTint(int rgb) { entityData.set(TINT, rgb); }
    public float thrashLevel() { return entityData.get(THRASH); }
    public float gripFrac() { return entityData.get(GRIP); }
    public int eaterId() { return entityData.get(EATER); }
    public void setEater(Entity e) { entityData.set(EATER, e == null ? -1 : e.getId()); }

    public Vec3 axis() {
        Vector3f v = entityData.get(AXIS);
        return new Vec3(v.x, v.y, v.z);
    }

    void setAxis(Vec3 a) {
        Vec3 n = M.norm(a);
        if (n.lengthSqr() < 0.5) n = new Vec3(1, 0, 0);
        entityData.set(AXIS, new Vector3f((float) n.x, (float) n.y, (float) n.z));
    }

    /** EvilCrawler.Eaten(corpse, part), part 1..6 */
    public boolean eaten(int part) {
        return (eatenMask() & (1 << (part - 1))) != 0;
    }

    public boolean kept(int part) {
        return (keptMask() & (1 << (part - 1))) != 0;
    }

    /** EvilCrawler.Shared(corpse) */
    public boolean shared() {
        return keptMask() != 0;
    }

    /** EvilCrawler.CurrentPart(corpse): the next part to eat, 0 when there's none (or it isn't built like a person). */
    public int currentPart() {
        if (!isHumanoid()) return 0;
        for (int part = 1; part <= CrawlerBody.PARTS.length; part++) {
            if (!eaten(part) && !kept(part)) return part;
        }
        return 0;
    }

    /** Partless(corpse): a body with no parts to eat one by one, eaten whole instead. */
    public boolean partless() {
        return currentPart() == 0 && eatenMask() == 0 && !shared();
    }

    /** How far up the body a bone is, 0 the feet, 1 the top of the head. */
    static double boneFrac(String bone) {
        return switch (bone) {
            case "Head1" -> 0.93;
            case "Neck1" -> 0.85;
            case "L_Clavicle", "R_Clavicle" -> 0.8;
            case "Spine4" -> 0.78;
            case "Spine2" -> 0.7;
            case "Spine1" -> 0.62;
            case "Spine" -> 0.56;
            case "Pelvis" -> 0.5;
            case "L_Thigh", "R_Thigh" -> 0.42;
            case "L_Hand", "R_Hand" -> 0.48;
            case "L_Forearm", "R_Forearm" -> 0.6;
            case "L_Calf", "R_Calf" -> 0.22;
            case "L_Foot", "R_Foot" -> 0.04;
            default -> 0.6;
        };
    }

    static double boneSide(String bone) {
        if (bone.startsWith("L_")) return bone.contains("Hand") || bone.contains("Forearm") ? 0.55 : 0.25;
        if (bone.startsWith("R_")) return bone.contains("Hand") || bone.contains("Forearm") ? -0.55 : -0.25;
        return 0;
    }

    /** The middle of the body in the world. */
    public Vec3 middle() {
        return position().add(0, 0.15, 0);
    }

    /**
     * Where a bone is (GetBonePosition): along the body's axis from the feet to the head, with the
     * eaten parts gone so what's left draws in toward the next part.
     */
    public Vec3 bone(String name) {
        return bone(name, middle(), axis());
    }

    public Vec3 bone(String name, Vec3 middle, Vec3 axis) {
        Vec3 dims = victimDims();
        double h = Math.max(0.3, dims.y), w = Math.max(0.2, dims.x);
        Vec3 side = axis.cross(M.UP);
        if (side.lengthSqr() < 1e-4) side = new Vec3(1, 0, 0);
        side = M.norm(side);
        double f = boneFrac(name);
        return middle.add(axis.scale((f - 0.5) * h)).add(side.scale(boneSide(name) * w));
    }

    /** Chest(corpse): Spine2, or the middle of a body that has none. */
    public Vec3 chest() {
        return isHumanoid() ? bone("Spine2") : middle();
    }

    // ---- moving about ----
    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide) return;
        double now = EvilCrawlerMod.now();
        if (holder != null && holder.isRemoved()) holder = null;
        boolean isHeld = holder != null && holder.getVictim() == this;
        setEater(isHeld ? holder : null);

        Vec3 v = getDeltaMovement();
        if (!isHeld) {
            if (!isNoGravity()) v = v.add(0, -0.04, 0);
        }
        move(MoverType.SELF, v);
        v = getDeltaMovement();
        if (onGround()) v = v.multiply(0.6, 1, 0.6);
        setDeltaMovement(v.scale(isHeld ? 1 : 0.98));

        // the body's attitude: hanging from what it's held by, or lying flat
        Vec3 axis = axis();
        Vec3 want;
        if (isHeld) {
            // Hung by a bone near the head it hangs head up, the rest trailing behind as it's dragged;
            // hung by the legs it hangs head down, the head trailing.
            Vec3 motion = getDeltaMovement().scale(20 * 0.15);
            double sign = hangFrac >= 0.45 ? 1 : -1;
            want = M.norm(new Vec3(motion.x, 1, motion.z).scale(sign));
        } else {
            Vec3 flat = new Vec3(axis.x, 0, axis.z);
            want = flat.lengthSqr() < 1e-3 ? new Vec3(1, 0, 0) : M.norm(flat);
        }
        setAxis(M.lerp(isHeld ? 0.25 : 0.12, axis, want));
        entityData.set(GRIP, (float) hangFrac);

        float th = entityData.get(THRASH);
        if (th > 0) entityData.set(THRASH, Math.max(0, th - 0.08f));

        ServerPlayer p = playerInside();
        if (p != null) {
            Vec3 at = middle();
            p.connection.teleport(at.x, at.y, at.z, 0, 0, java.util.EnumSet.of(net.minecraft.world.entity.RelativeMovement.X_ROT, net.minecraft.world.entity.RelativeMovement.Y_ROT));
            p.setDeltaMovement(Vec3.ZERO);
            p.fallDistance = 0;
            p.setInvisible(true);
        }

        Victims.update(this, now);
        if (isRemoved()) return;
        reek(now);

        boolean someone = ownerAlive() || isHeld;
        if (!someone && !Double.isNaN(bornAt) && now - Math.max(bornAt, Double.isNaN(diedAt) ? bornAt : diedAt) > LINGER) discard();
    }

    /** The EvilCrawlerReek timer: a rotting body gives off scent while crawlers are about. */
    void reek(double now) {
        if (tickCount % 20 != 0 || Settings.get("eat_corpses") == 0) return;
        ServerLevel sl = (ServerLevel) level();
        if (EvilCrawler.all(sl).isEmpty() || !rotting()) return;
        Vec3 p = position();
        if (now >= reekAt || reekPos == null || p.distanceTo(reekPos) / M.U > REEK_MOVED) {
            reekAt = now + REEK_REFRESH;
            reekPos = p;
            double since = Double.isNaN(diedAt) ? 0 : now - diedAt;
            Scent.of(sl).reek(sl, p, this, since < FRESH_TIME ? REEK_FRESH : REEK_STALE, now);
        }
    }

    /** Rotting(rag): a body nobody's alive in or holding, with something left to eat. */
    public boolean rotting() {
        if (isRemoved() || ownerAlive()) return false;
        if (Victims.victimOf(this) != null) return false;
        if (holder != null && !holder.isRemoved() && holder.getVictim() == this) return false;
        if (currentPart() == 0 && !partless()) return false;
        return true;
    }

    /** Thrash(rag, strength, kicks): random kicks of its limbs. */
    public void thrash(double strength, int kicks) {
        Vec3 v = getDeltaMovement();
        for (int i = 0; i < kicks; i++) {
            Vec3 r = M.vectorRand(random).scale(Victims.THRASH_FORCE * M.U * strength / 20 * 0.05);
            v = v.add(r);
        }
        setDeltaMovement(v);
        entityData.set(THRASH, (float) Math.min(1, entityData.get(THRASH) + strength * 0.5));
    }

    /** Pushes the held bone toward a point: HoldCorpse's phys:SetVelocity. vel in blocks/s. */
    public void pullTo(Vec3 gripAt, Vec3 at, double stiffness, double grip, Vec3 crawlerVel, double frac) {
        hangFrac = frac;
        Vec3 cur = getDeltaMovement().scale(20);
        Vec3 want = at.subtract(gripAt).scale(stiffness).add(crawlerVel);
        Vec3 v = M.lerp(0.5 * grip, cur, want);
        if (v.lengthSqr() > 60 * 60) v = M.norm(v).scale(60);
        setDeltaMovement(v.scale(1 / 20.0));
    }

    /** An impulse on the body, blocks/s. */
    public void push(Vec3 dv) {
        setDeltaMovement(getDeltaMovement().add(dv.scale(1 / 20.0)));
    }

    // ---- damage: blows to the body hurt whoever is inside ----
    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (level().isClientSide || isInvulnerableTo(source)) return false;
        Entity attacker = source.getEntity();
        if (ownerAlive() && (attacker instanceof Player || Presence.creature(attacker) || attacker instanceof EvilCrawler)) {
            double now = EvilCrawlerMod.now();
            EvilCrawlerMod.later(() -> {
                if (!isRemoved()) Victims.hurt(this, amount, attacker, now);
            });
        }
        if (attacker != null) {
            Vec3 d = position().subtract(attacker.position());
            push(M.norm(new Vec3(d.x, 0.3, d.z)).scale(3));
        }
        return true;
    }

    @Override
    public boolean isPickable() {
        return !isRemoved();
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public boolean shouldBeSaved() {
        return playerInside() == null && super.shouldBeSaved();
    }

    @Override
    public void remove(RemovalReason reason) {
        if (!level().isClientSide) {
            ServerPlayer p = playerInside();
            if (p != null) {
                // EntityRemoved: a player still inside a body that's gone is dead.
                released(p);
                if (!p.isCreative() && !p.getAbilities().invulnerable) {
                    letThrough = true;
                    try {
                        p.hurt(EvilCrawlerMod.eaten(level(), holder), Float.MAX_VALUE);
                    } finally {
                        letThrough = false;
                    }
                }
            }
            if (level() instanceof ServerLevel sl) Scent.of(sl).removed(this);
        }
        super.remove(reason);
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        entityData.set(KIND, tag.getString("Kind"));
        entityData.set(LOOK, tag.getCompound("Look"));
        entityData.set(EATEN, tag.getInt("Eaten"));
        entityData.set(KEPT, tag.getInt("Kept"));
        entityData.set(WHOLE, tag.getBoolean("Whole"));
        entityData.set(TINT, tag.contains("Tint") ? tag.getInt("Tint") : 0xFFFFFF);
        entityData.set(HUMANOID, tag.getBoolean("Humanoid"));
        entityData.set(VDIM, new Vector3f(tag.getFloat("VW"), tag.getFloat("VH"), 0));
        if (tag.contains("Stored")) storedMob = tag.getCompound("Stored");
        ownerHealth = tag.getDouble("OwnerHealth");
        ownerMaxHealth = tag.getDouble("OwnerMax");
        rips = tag.getInt("Rips");
        if (tag.hasUUID("PlayerId")) playerId = tag.getUUID("PlayerId");
        double now = EvilCrawlerMod.now();
        bornAt = now - tag.getDouble("Age");
        diedAt = tag.contains("DiedAgo") ? now - tag.getDouble("DiedAgo") : Double.NaN;
        sedation = tag.getDouble("Sedation");
        maimed = tag.getBoolean("Maimed");
        setAxis(new Vec3(tag.getFloat("AX"), tag.getFloat("AY"), tag.getFloat("AZ")));
        CompoundTag look = look();
        voice = Voice.of(kind(), look, level());
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        tag.putString("Kind", kind());
        tag.put("Look", look());
        tag.putInt("Eaten", eatenMask());
        tag.putInt("Kept", keptMask());
        tag.putBoolean("Whole", whole());
        tag.putInt("Tint", tint());
        tag.putBoolean("Humanoid", isHumanoid());
        Vec3 d = victimDims();
        tag.putFloat("VW", (float) d.x);
        tag.putFloat("VH", (float) d.y);
        if (storedMob != null) tag.put("Stored", storedMob);
        tag.putDouble("OwnerHealth", ownerHealth);
        tag.putDouble("OwnerMax", ownerMaxHealth);
        tag.putInt("Rips", rips);
        if (playerId != null) tag.putUUID("PlayerId", playerId);
        double now = EvilCrawlerMod.now();
        tag.putDouble("Age", Double.isNaN(bornAt) ? 0 : now - bornAt);
        if (!Double.isNaN(diedAt)) tag.putDouble("DiedAgo", now - diedAt);
        tag.putDouble("Sedation", sedation);
        tag.putBoolean("Maimed", maimed);
        Vec3 a = axis();
        tag.putFloat("AX", (float) a.x);
        tag.putFloat("AY", (float) a.y);
        tag.putFloat("AZ", (float) a.z);
    }

    /** The victim's voice (VoiceOf): its own wake, help, pain and dying sounds. */
    public static final class Voice {
        final SoundEvent wake, help, pain, die;
        final float base;

        Voice(SoundEvent wake, SoundEvent help, SoundEvent pain, SoundEvent die, float base) {
            this.wake = wake;
            this.help = help;
            this.pain = pain;
            this.die = die;
            this.base = base;
        }

        static Voice of(LivingEntity e) {
            if (e instanceof Player) return new Voice(SoundEvents.PLAYER_HURT, SoundEvents.PLAYER_HURT, SoundEvents.PLAYER_HURT, SoundEvents.PLAYER_HURT, 1);
            SoundEvent hurt = (SoundEvent) call(LivingEntity.class, e, "getHurtSound", new Class<?>[] { DamageSource.class }, e.damageSources().generic());
            SoundEvent death = (SoundEvent) call(LivingEntity.class, e, "getDeathSound", new Class<?>[0]);
            SoundEvent ambient = e instanceof Mob ? (SoundEvent) call(Mob.class, e, "getAmbientSound", new Class<?>[0]) : null;
            SoundEvent help = e instanceof AbstractVillager ? SoundEvents.VILLAGER_NO : ambient != null ? ambient : hurt;
            if (hurt == null && death == null) return null;
            return new Voice(hurt != null ? hurt : death, help != null ? help : hurt, hurt != null ? hurt : death,
                death != null ? death : hurt, e.getVoicePitch());
        }

        static Voice of(String kind, CompoundTag look, Level level) {
            if ("minecraft:player".equals(kind)) return player();
            EntityType<?> t = EntityType.byString(kind).orElse(null);
            if (t == null) return null;
            Entity e = t.create(level);
            if (!(e instanceof LivingEntity le)) return null;
            try {
                le.load(look);
            } catch (RuntimeException ignored) {
            }
            return of(le);
        }

        /** The mob's own sound methods are protected; Minecraft runs on Mojang's names, so ask for them by name. */
        static Object call(Class<?> owner, Object target, String name, Class<?>[] types, Object... args) {
            try {
                java.lang.reflect.Method m = net.neoforged.fml.util.ObfuscationReflectionHelper.findMethod(owner, name, types);
                return m.invoke(target, args);
            } catch (ReflectiveOperationException | RuntimeException ex) {
                return null;
            }
        }

        static Voice player() {
            return new Voice(SoundEvents.PLAYER_HURT, SoundEvents.PLAYER_HURT, SoundEvents.PLAYER_HURT, SoundEvents.PLAYER_HURT, 1);
        }

        public boolean play(Corpse rag, String kind, double level) {
            SoundEvent s = switch (kind) {
                case "wake" -> wake;
                case "help" -> help;
                case "pain" -> pain;
                default -> die;
            };
            if (s == null) return false;
            float vol = (float) Math.pow(2, (level - 75) / 10.0);
            rag.level().playSound(null, rag.getX(), rag.getY(), rag.getZ(), s, SoundSource.NEUTRAL, vol, rag.pitch * base);
            return true;
        }
    }
}
