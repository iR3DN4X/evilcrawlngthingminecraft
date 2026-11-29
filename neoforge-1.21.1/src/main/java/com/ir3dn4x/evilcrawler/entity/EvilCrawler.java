package com.ir3dn4x.evilcrawler.entity;

import com.ir3dn4x.evilcrawler.EvilCrawlerMod;
import com.ir3dn4x.evilcrawler.M;
import com.ir3dn4x.evilcrawler.Morph;
import com.ir3dn4x.evilcrawler.Presence;
import com.ir3dn4x.evilcrawler.Settings;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.DyeItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.fluids.FluidType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * evil_crawler: the Evil Crawling Thing. ENT:Initialize, ENT:Think, ENT:OnTakeDamage, ENT:Die and
 * ENT:OnRemove live here; everything else is in the classes it is built on.
 *
 * Differences from Garry's Mod, on purpose: it has a health pool (the "health" setting, 100), and runs
 * out of it like any Minecraft mob as well as through the original's knockout and finishing hits; when
 * it dies it curls up, rots away in a couple of seconds and is gone, dropping only experience.
 */
public class EvilCrawler extends CrawlerEggs {
    public static final TagKey<Block> TEARABLE = TagKey.create(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath(EvilCrawlerMod.ID, "tearable"));
    /** Server think steps per Minecraft tick: Garry's Mod's server thinks about 66 times a second. */
    public static final int SUBSTEPS = 3;
    static final double DT = 1.0 / (20 * SUBSTEPS);

    public EvilCrawler(EntityType<? extends EvilCrawler> type, Level level) {
        super(type, level);
        this.xpReward = 0;
    }

    public static AttributeSupplier.Builder createAttributes() {
        return net.minecraft.world.entity.Mob.createMobAttributes()
            .add(Attributes.MAX_HEALTH, 100)
            .add(Attributes.KNOCKBACK_RESISTANCE, 1)
            .add(Attributes.ARMOR, 0)
            .add(Attributes.FOLLOW_RANGE, 100);
    }

    // ---- every crawler in a dimension ----
    private static final Map<Level, Set<EvilCrawler>> ALL = new WeakHashMap<>();

    public static List<EvilCrawler> all(Level level) {
        Set<EvilCrawler> s = ALL.get(level);
        return s == null ? List.of() : new ArrayList<>(s);
    }

    public static boolean any() {
        for (Set<EvilCrawler> s : ALL.values()) if (!s.isEmpty()) return true;
        return false;
    }

    @Override
    public void onAddedToLevel() {
        super.onAddedToLevel();
        if (!level().isClientSide) ALL.computeIfAbsent(level(), l -> Collections.newSetFromMap(new WeakHashMap<>())).add(this);
    }

    @Override
    public void onRemovedFromLevel() {
        super.onRemovedFromLevel();
        Set<EvilCrawler> s = ALL.get(level());
        if (s != null) s.remove(this);
    }

    /** How many untamed crawlers are out in this dimension: the natural spawn cap counts these. */
    public static int wild(Level level) {
        int n = 0;
        for (EvilCrawler c : all(level)) if (!c.isTamed()) n++;
        return n;
    }

    // ---- spawning (ENT:SpawnFunction / ENT:Initialize) ----
    boolean inited;

    /**
     * Puts the body point at pos, clinging to the surface whose normal is up, facing yaw. Used by the
     * spawn items (which point it back at the player, as SpawnFunction does), eggs and commands.
     */
    public void placeAt(Vec3 at, Vec3 up, float yaw) {
        pos = at;
        spawnUp = up;
        setYRot(yaw);
        placeBox();
    }

    /** SpawnFunction: on the surface the player is pointing at, a body height off it, facing them. */
    public static EvilCrawler spawnAt(ServerLevel level, Vec3 hit, Vec3 normal, float playerYaw, Player by) {
        EvilCrawler c = EvilCrawlerMod.CRAWLER.get().create(level);
        if (c == null) return null;
        Vec3 at = hit.add(normal.scale(64 * Settings.get("size") * M.U));
        c.placeAt(at, normal, playerYaw + 180);
        if (by != null) c.master = by.getUUID();
        level.addFreshEntity(c);
        return c;
    }

    void init() {
        inited = true;
        if (getSeed() == 0) setSeed(1 + random.nextInt(1 << 30));
        if (getVariant() < 0) setVariant(random.nextDouble() * 100 < Settings.get("black_chance") ? BLACK : NORMAL);
        if (getBorn() <= 0) setBorn(Settings.get("size"));
        if (entityData.get(EPOCH) == 0L) entityData.set(EPOCH, level().getGameTime());
        morph = Morph.grow(getSeed(), legShare());
        baseHeight = morph.height;
        scale = -1;
        if (pos.equals(Vec3.ZERO)) pos = position().add(0, baseHeight * birth() * 0.9 * M.U, 0);
        resize();
        double hp = Settings.get("health");
        var maxHealth = getAttribute(Attributes.MAX_HEALTH);
        if (maxHealth != null && maxHealth.getBaseValue() != hp) {
            maxHealth.setBaseValue(hp);
            setHealth((float) hp);
        }

        Vec3 up = spawnUp != null ? M.norm(spawnUp) : bodyUp;
        if (up.lengthSqr() < 0.5) up = M.UP;
        double yaw = Math.toRadians(getYRot());
        Vec3 f = new Vec3(-Math.sin(yaw), 0, Math.cos(yaw));
        f = f.subtract(up.scale(f.dot(up)));
        if (f.lengthSqr() < 1e-4) f = M.anyUp(up);
        bodyUp = up;
        facing = M.norm(f);
        vel = Vec3.ZERO;
        falling = false;
        room = bodyHeight;
        if (state == null) setState("roam");
        Presence.presence(this, PRESENCE_REACH);
        syncFrame();
    }

    /** The "health" setting changed: every living crawler gets it, full. */
    public void refreshHealth() {
        double hp = Settings.get("health");
        var maxHealth = getAttribute(Attributes.MAX_HEALTH);
        if (maxHealth != null && maxHealth.getBaseValue() != hp && isAlive()) {
            maxHealth.setBaseValue(hp);
            setHealth((float) hp);
        }
    }

    // ---- ENT:Think ----
    @Override
    public void aiStep() {
        if (level().isClientSide) {
            if (lerpSteps > 0) {
                lerpPositionAndRotationStep(lerpSteps, lerpX, lerpY, lerpZ, lerpYRot, lerpXRot);
                lerpSteps--;
            }
            clientTick();
            return;
        }
        if (!inited) init();
        setDeltaMovement(Vec3.ZERO);
        double base = EvilCrawlerMod.now();
        for (int i = 0; i < SUBSTEPS && !isRemoved(); i++) {
            now = base + i * DT;
            frameTime = DT;
            off = switched();
            resize();
            crawl(DT);
            updateAct(now);
            eggCheck(now);
        }
        if (isRemoved()) return;
        syncFrame();
        if (tickCount % 20 == 0) refreshHealth();
        if (isTamed() && tickCount % 20 == 0 && level() instanceof ServerLevel sl) calmFoes(sl);
        // like a monster: idle long enough far from everyone and a natural one may despawn
        if (getAct() != ACT_NONE || chasing(state)) noActionTime = 0;
        else noActionTime++;
    }

    /** One position step per server update on the client, so the frame below stays in step with it. */
    @Override
    public void lerpTo(double x, double y, double z, float yRot, float xRot, int steps) {
        super.lerpTo(x, y, z, yRot, xRot, 1);
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (key == BORN || key == SEED || key == GORGED || key == TAKEN || key == RUNT) {
            if (level().isClientSide) {
                Morph m = Morph.grow(getSeed(), legShare());
                baseHeight = m.height;
            }
            refreshDimensions();
        }
    }

    @Override
    protected EntityDimensions getDefaultDimensions(Pose pose) {
        double r = Math.max(0.3, baseHeight * size() * 0.9 * M.U);
        return EntityDimensions.scalable((float) (2 * r), (float) (2 * r)).withEyeHeight((float) r);
    }

    // ---- ENT:OnTakeDamage -> ENT:Hurt ----
    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (level().isClientSide || getAct() == ACT_DEAD || isInvulnerableTo(source) || amount <= 0) return false;
        // its rider's own blows (a sword's sweep right beside it) don't land on their mount
        if (source.getEntity() != null && hasPassenger(source.getEntity())) return false;
        if (!Settings.on("killable") && amount >= getHealth()) amount = Math.max(0, getHealth() - 1);
        boolean took = super.hurt(source, amount);
        if (took) {
            Entity attacker = source.getEntity();
            Vec3 from = source.getSourcePosition() != null ? source.getSourcePosition() : pos;
            EvilCrawlerMod.later(() -> {
                if (!isRemoved() && isAlive()) hurtBy(attacker, from);
            });
            if (level() instanceof ServerLevel sl) Effects.blood(sl, pos, true, 3);
        }
        return took;
    }

    @Override
    public void knockback(double strength, double x, double z) {
    }

    @Override
    public boolean isInWall() {
        return false;
    }

    @Override
    public boolean canDrownInFluidType(FluidType type) {
        return false;
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public boolean isPickable() {
        // Its own rider sits inside its hit box, and Minecraft always picks a box the eye is inside: without
        // this, their crosshair could only ever land on their mount. Everyone else still hits it as usual.
        if (level().isClientSide && hasPassenger(e -> e instanceof Player p && p.isLocalPlayer())) return false;
        return !isRemoved() && getAct() != ACT_DEAD;
    }

    @Override
    public boolean canBeLeashed() {
        return false;
    }

    // ---- natural spawning: like any hostile mob, in the dark, in every dimension ----
    /** Spawned by the world (or hatched from a wild egg): it despawns like a monster when nobody's near. */
    public boolean natural;

    /** The spawn placement rule: dark enough for a monster, not Peaceful, room for it, and under the caps. */
    public static boolean checkSpawnRules(EntityType<EvilCrawler> type, net.minecraft.world.level.ServerLevelAccessor level,
                                          net.minecraft.world.entity.MobSpawnType spawnType, net.minecraft.core.BlockPos pos, net.minecraft.util.RandomSource random) {
        if (spawnType == net.minecraft.world.entity.MobSpawnType.NATURAL || spawnType == net.minecraft.world.entity.MobSpawnType.CHUNK_GENERATION) {
            if (!Settings.on("natural_spawns") || random.nextDouble() * 100 >= Settings.get("spawn_chance")) return false;
            double cap = Settings.get("spawn_cap");
            if (cap > 0 && wild(level.getLevel()) >= cap) return false;
        }
        return level.getDifficulty() != net.minecraft.world.Difficulty.PEACEFUL
            && net.minecraft.world.entity.monster.Monster.isDarkEnoughToSpawn(level, pos, random)
            && net.minecraft.world.entity.Mob.checkMobSpawnRules(type, level, spawnType, pos, random);
    }

    @Override
    public net.minecraft.world.entity.SpawnGroupData finalizeSpawn(net.minecraft.world.level.ServerLevelAccessor level, net.minecraft.world.DifficultyInstance difficulty,
                                                                  net.minecraft.world.entity.MobSpawnType spawnType, net.minecraft.world.entity.SpawnGroupData data) {
        if (spawnType == net.minecraft.world.entity.MobSpawnType.NATURAL || spawnType == net.minecraft.world.entity.MobSpawnType.CHUNK_GENERATION) natural = true;
        return super.finalizeSpawn(level, difficulty, spawnType, data);
    }

    @Override
    public boolean removeWhenFarAway(double dist) {
        return natural && !hasCustomName();
    }

    @Override
    public boolean requiresCustomPersistence() {
        return !natural || hasCustomName();
    }

    @Override
    protected boolean shouldDespawnInPeaceful() {
        return true;
    }

    @Override
    protected int getBaseExperienceReward() {
        return stillborn ? 0 : (int) Settings.get("xp");
    }

    @Override
    public boolean causeFallDamage(float d, float m, DamageSource s) {
        return false;
    }

    // ---- ENT:Die ----

    /** Killed by its finishing hits, or a stillborn: dies the Minecraft way too (experience, credit). */
    @Override
    void die() {
        if (getAct() == ACT_DEAD || isRemoved()) return;
        setHealth(0);
        Player killer = getLastHurtByMob() instanceof Player p ? p : null;
        die(killer != null ? damageSources().playerAttack(killer) : damageSources().generic());
    }

    @Override
    public void die(DamageSource source) {
        if (getAct() != ACT_DEAD) dieNow();
        super.die(source);
    }

    /** ENT:Die(): it curls up and rots; here it then vanishes. */
    void dieNow() {
        double now = EvilCrawlerMod.now();
        this.now = now;
        if (getAct() != ACT_NONE && getAct() != ACT_OUT) release();
        setAct(ACT_DEAD);
        setActStart(now);
        setState("dead");
        letGoUntil = Double.POSITIVE_INFINITY;
        regroup();
        Presence.absent(this);
        ejectPassengers();
        if (level() instanceof ServerLevel sl) {
            for (int i = 0; i < 4; i++) Effects.blood(sl, pos.add(M.vectorRand(random).scale(12 * M.U)), true, 6);
            Effects.sound(this, SoundEvents.SLIME_DEATH, 80, M.randInt(random, 80, 95));
            Effects.sound(this, PAIN_SOUNDS[random.nextInt(PAIN_SOUNDS.length)], 90, M.randInt(random, 55, 65));
        }
    }

    @Override
    protected void tickDeath() {
        deathTime++;
        if (!level().isClientSide && !isRemoved() && deathTime >= VANISH_TIME * 20) {
            level().broadcastEntityEvent(this, (byte) 60);
            remove(RemovalReason.KILLED);
        }
    }

    // ---- ENT:OnRemove ----
    @Override
    public void remove(RemovalReason reason) {
        if (!level().isClientSide) {
            if (getAct() != ACT_NONE && getAct() != ACT_DEAD && getAct() != ACT_OUT) release();
            Presence.absent(this);
        }
        super.remove(reason);
    }

    // ---- right-clicking it: a dye paints it, the Crawler Tamer tames it, and tamed, an empty hand climbs on ----
    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        ItemStack s = player.getItemInHand(hand);
        if (s.getItem() instanceof DyeItem dye) {
            if (!level().isClientSide) {
                setColorOverride(dye.getDyeColor().getTextureDiffuseColor() & 0xFFFFFF);
                if (!player.getAbilities().instabuild) s.shrink(1);
            }
            return InteractionResult.sidedSuccess(level().isClientSide);
        }
        if (s.is(EvilCrawlerMod.TAMER_ITEM.get())) {
            if (!level().isClientSide && !isTamed()) tame(player);
            return InteractionResult.sidedSuccess(level().isClientSide);
        }
        if (isTamed() && s.isEmpty() && !isVehicle() && getAct() != ACT_DEAD) {
            if (!level().isClientSide) player.startRiding(this);
            return InteractionResult.sidedSuccess(level().isClientSide);
        }
        return super.mobInteract(player, hand);
    }

    // ---- tamed (the Crawler Tamer), the way the netherite spider is tamed ----

    /**
     * Tamed for good (it is saved that way): it drops whatever it had hold of, calms down, never goes for
     * anyone again, follows whoever tamed it, can be ridden, and stays put when nobody is near.
     */
    public void tame(Player by) {
        if (!(level() instanceof ServerLevel sl) || isTamed() || getAct() == ACT_DEAD) return;
        now = EvilCrawlerMod.now();
        setTamed(true);
        owner = by.getUUID();
        natural = false;
        setPersistenceRequired();
        if (getAct() != ACT_NONE && getAct() != ACT_OUT) release();
        setPrey(null);
        grudge = null;
        hunted = null;
        anger = 0;
        if (getRageUntil() > now) setRageUntil(now);
        trail = null;
        goal = null;
        way = null;
        detourUntil = Double.NaN;
        breachUntil = 0;
        if (getAct() == ACT_NONE) setState("roam");
        calmFoes(sl);
        sl.sendParticles(net.minecraft.core.particles.ParticleTypes.HEART, pos.x, pos.y + 0.5, pos.z, 9, 1.2, 1.2, 1.2, 0.02);
        sl.playSound(null, pos.x, pos.y, pos.z, SoundEvents.PLAYER_LEVELUP, net.minecraft.sounds.SoundSource.NEUTRAL, 1.0f, 1.2f);
        by.displayClientMessage(net.minecraft.network.chat.Component.translatable("message.evilcrawler.tamed"), true);
    }

    /** Mobs that had a tamed crawler as their target leave it be (and the "mobs fight back" goal skips tamed ones). */
    void calmFoes(ServerLevel sl) {
        for (net.minecraft.world.entity.Mob m : sl.getEntitiesOfClass(net.minecraft.world.entity.Mob.class, getBoundingBox().inflate(48), m -> m.getTarget() == this)) {
            m.setTarget(null);
        }
    }

    // ---- the rider's seat ----
    static final double SEAT_LIFT = 0.15, SEAT_LIFT_PER_SIZE = 0.15, SEAT_HANG = 1.2;

    /**
     * Where the rider sits (Minecraft puts the rider's hips here): on its back, just off the body along its
     * up. On a wall that is at its side, lowered so the rider's middle is level with the body.
     */
    @Override
    public Vec3 getPassengerRidingPosition(Entity passenger) {
        Vec3 up = level().isClientSide ? curUp : bodyUp;
        if (up == null || up.lengthSqr() < 0.5) up = M.UP;
        Vec3 body = level().isClientSide ? renderBody(1) : pos;
        double lift = SEAT_LIFT + SEAT_LIFT_PER_SIZE * size();
        return body.add(M.norm(up).scale(lift)).subtract(0, SEAT_HANG * (1 - up.y) * 0.5, 0);
    }

    // ---- saving ----
    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putInt("Seed", getSeed());
        tag.putFloat("Born", (float) getBorn());
        tag.putBoolean("Runt", getRunt());
        tag.putInt("Gorged", getGorged());
        tag.putInt("Taken", getTaken());
        tag.putInt("Color", getColorOverride());
        tag.putBoolean("Stillborn", stillborn);
        tag.putDouble("BX", pos.x);
        tag.putDouble("BY", pos.y);
        tag.putDouble("BZ", pos.z);
        tag.putFloat("UX", (float) bodyUp.x);
        tag.putFloat("UY", (float) bodyUp.y);
        tag.putFloat("UZ", (float) bodyUp.z);
        tag.putFloat("FX", (float) facing.x);
        tag.putFloat("FY", (float) facing.y);
        tag.putFloat("FZ", (float) facing.z);
        tag.putBoolean("EggReady", eggReady);
        if (master != null) tag.putUUID("Master", master);
        tag.putInt("Variant", getVariant());
        tag.putBoolean("Natural", natural);
        tag.putBoolean("Tamed", isTamed());
        if (owner != null) tag.putUUID("Owner", owner);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.contains("Seed")) setSeed(tag.getInt("Seed"));
        if (tag.contains("Born")) setBorn(tag.getFloat("Born"));
        setRunt(tag.getBoolean("Runt"));
        setGorged(tag.getInt("Gorged"));
        setTaken(tag.getInt("Taken"));
        if (tag.contains("Color")) setColorOverride(tag.getInt("Color"));
        stillborn = tag.getBoolean("Stillborn");
        if (tag.contains("BX")) pos = new Vec3(tag.getDouble("BX"), tag.getDouble("BY"), tag.getDouble("BZ"));
        if (tag.contains("UX")) {
            Vec3 u = new Vec3(tag.getFloat("UX"), tag.getFloat("UY"), tag.getFloat("UZ"));
            if (u.lengthSqr() > 0.5) {
                bodyUp = M.norm(u);
                spawnUp = bodyUp;
            }
        }
        if (tag.contains("FX")) {
            Vec3 f = new Vec3(tag.getFloat("FX"), tag.getFloat("FY"), tag.getFloat("FZ"));
            if (f.lengthSqr() > 0.5) facing = M.norm(f);
        }
        eggReady = tag.getBoolean("EggReady");
        if (tag.hasUUID("Master")) master = tag.getUUID("Master");
        if (tag.contains("Variant")) setVariant(tag.getInt("Variant"));
        natural = tag.getBoolean("Natural");
        setTamed(tag.getBoolean("Tamed"));
        if (tag.hasUUID("Owner")) owner = tag.getUUID("Owner");
    }

    // ---- client ----
    /** The client's own leg state (cl_init.lua's LimbState and friends), owned by the renderer. */
    public Object limbs;
    public Vec3 prevUp = M.UP, curUp = M.UP, prevFacing = new Vec3(1, 0, 0), curFacing = new Vec3(1, 0, 0);
    public double heat;
    public Object fireLoop, breathLoop;

    void clientTick() {
        prevUp = curUp;
        prevFacing = curFacing;
        curUp = syncedUp();
        curFacing = syncedFacing();
        EvilCrawlerMod.clientTick(this);
    }

    /** Body point on the client, between ticks. */
    public Vec3 renderBody(float partial) {
        double r = Math.max(0.3, baseHeight * size() * 0.9 * M.U);
        double x = net.minecraft.util.Mth.lerp(partial, xo, getX());
        double y = net.minecraft.util.Mth.lerp(partial, yo, getY());
        double z = net.minecraft.util.Mth.lerp(partial, zo, getZ());
        return new Vec3(x, y + r, z);
    }

    public double clientNow(float partial) {
        return (level().getGameTime() + partial) / 20.0;
    }

    @Override
    public AABB getBoundingBoxForCulling() {
        return getBoundingBox().inflate(10 * Math.max(1, size()));
    }

    // ---- /crawler highlight: it glows yellow through walls (Minecraft's own glowing outline, drawn by each client) ----
    public static final int HIGHLIGHT = 0xFFFF55;

    @Override
    public boolean isCurrentlyGlowing() {
        return super.isCurrentlyGlowing() || (level().isClientSide && Settings.on("highlight"));
    }

    @Override
    public int getTeamColor() {
        return level().isClientSide && Settings.on("highlight") ? HIGHLIGHT : super.getTeamColor();
    }

    @Override
    public boolean shouldRenderAtSqrDistance(double d) {
        double r = 160 * Math.max(1, size());
        return d < r * r;
    }

    public double baseHeightUnits() {
        return baseHeight;
    }

    public com.ir3dn4x.evilcrawler.Stomach stomach() {
        return stomach;
    }

    /** ENT:EvilStomachSummary().know: the tricks it has learned from who it ate. */
    public java.util.Map<String, Double> knowledge() {
        return know;
    }

    /** For /crawler info and the debug line. */
    public String describe() {
        double now = EvilCrawlerMod.now();
        String[] acts = { "none", "strike", "drag", "feed", "grapple", "stun", "sear", "out", "dead" };
        Player r = rider();
        return (getVariant() == BLACK ? "[black] " : "") + (natural ? "[natural] " : "") + (isTamed() ? "[tamed] " : "")
            + (r != null ? "[ridden by " + r.getName().getString() + "] " : "") + String.format("state=%s act=%s pace=%.2f hp=%.0f/%.0f size=%.2f hungry=%s anger=%.0f tired=%.2f hits=%d blows=%.1f stings=%.1f fled=%.0f%s%s",
            state, acts[Math.max(0, Math.min(8, getAct()))], pace, getHealth(), getMaxHealth(), size(), isHungry(), anger, tired,
            hits == null ? 0 : hits.size(), blows, stings, fled, raging(now) ? String.format(" RAGING %.0fs", getRageUntil() - now) : "",
            goal != null ? String.format(" goal %.1f blocks away", goal.distanceTo(pos)) : "");
    }
}
