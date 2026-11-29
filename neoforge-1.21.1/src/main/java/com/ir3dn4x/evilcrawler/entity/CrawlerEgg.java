package com.ir3dn4x.evilcrawler.entity;

import com.ir3dn4x.evilcrawler.EvilCrawlerMod;
import com.ir3dn4x.evilcrawler.M;
import com.ir3dn4x.evilcrawler.Settings;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.UUID;

/**
 * evil_crawler_egg: the Garry's Mod egg is a physics prop (the HL2 watermelon at twice its size).
 * Laid on a floor it settles like any other object; laid on a wall or ceiling it is glued in place
 * until something knocks it loose - a hit, or anything bumping it. After that it is loose: it rolls,
 * can be picked up (right click) and put down again, and breaks if it is slammed hard enough or runs
 * out of health. When its time is up it hatches into a crawler; broken before then, it spills a few
 * bones and a stillborn crawler that rots away. A bone touching it feeds it, 30 seconds closer.
 */
public class CrawlerEgg extends Entity {
    static final EntityDataAccessor<Vector3f> NORMAL = SynchedEntityData.defineId(CrawlerEgg.class, EntityDataSerializers.VECTOR3);
    static final EntityDataAccessor<Vector3f> LONG = SynchedEntityData.defineId(CrawlerEgg.class, EntityDataSerializers.VECTOR3);
    static final EntityDataAccessor<Boolean> GLUED = SynchedEntityData.defineId(CrawlerEgg.class, EntityDataSerializers.BOOLEAN);
    static final EntityDataAccessor<Float> HATCH_IN = SynchedEntityData.defineId(CrawlerEgg.class, EntityDataSerializers.FLOAT);
    static final EntityDataAccessor<Float> ROLL = SynchedEntityData.defineId(CrawlerEgg.class, EntityDataSerializers.FLOAT);

    static final double EGG_HEALTH = 10;
    public static final double HALF_X = 15.4, HALF_Y = 17.9, HALF_Z = 15.7;
    static final double GLUE_DOT = 0.7, BREAK_SPEED = 450, HURT_SPEED = 220, HATCH_RETRY = 2, DROP_PUSH = 40;
    static final int HATCH_FORCE = 5;
    static final double STILLBORN_SIZE = 0.35, BONE_LIFE = 120, FEED = 30, SWALLOW = 0.3;
    /** Minecraft blows are a fifth of Garry's Mod ones (a player has 20 health, not 100). */
    static final double DAMAGE_SCALE = 5;

    public CrawlerEgg(EntityType<? extends CrawlerEgg> type, Level level) {
        super(type, level);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder b) {
        b.define(NORMAL, new Vector3f(0, 1, 0));
        b.define(LONG, new Vector3f(1, 0, 0));
        b.define(GLUED, false);
        b.define(HATCH_IN, 60f);
        b.define(ROLL, 0f);
    }

    double health = EGG_HEALTH;
    double hatchAt = Double.NaN;
    int hatchTries;
    boolean broken, hatched;
    /** Turned up on its own (WildEggs): what hatches from it despawns like a natural spawn. */
    public boolean wild;
    UUID master;
    Vec3 lastVel = Vec3.ZERO;

    public Vec3 laidNormal() {
        Vector3f v = entityData.get(NORMAL);
        return new Vec3(v.x, v.y, v.z);
    }

    public Vec3 longAxis() {
        Vector3f v = entityData.get(LONG);
        return new Vec3(v.x, v.y, v.z);
    }

    public boolean glued() {
        return entityData.get(GLUED);
    }

    public float roll() {
        return entityData.get(ROLL);
    }

    public float hatchIn() {
        return entityData.get(HATCH_IN);
    }

    /** Still whole and waiting to hatch (not broken open, not hatched). */
    public boolean intact() {
        return !broken && !hatched;
    }

    // ---- /crawler highlight: it glows yellow through walls, like the crawlers ----
    @Override
    public boolean isCurrentlyGlowing() {
        return super.isCurrentlyGlowing() || (level().isClientSide && Settings.on("highlight"));
    }

    @Override
    public int getTeamColor() {
        return level().isClientSide && Settings.on("highlight") ? EvilCrawler.HIGHLIGHT : super.getTeamColor();
    }

    /** Highlighted, it is drawn as far off as it is sent to the client (8 chunks), not just the ~50 blocks a thing its size gets. */
    @Override
    public boolean shouldRenderAtSqrDistance(double d) {
        return (level().isClientSide && Settings.on("highlight")) || super.shouldRenderAtSqrDistance(d);
    }

    /** Planted by a crawler (LayAt) or placed by a player: resting on the face, glued if it's a wall or ceiling. */
    public void lay(Vec3 at, Vec3 normal, Vec3 longAxis, UUID master) {
        Vec3 n = M.norm(normal);
        if (n.lengthSqr() < 0.5) n = M.UP;
        Vec3 l = longAxis != null ? M.norm(longAxis) : CrawlerEggs.frame(n)[0];
        entityData.set(NORMAL, new Vector3f((float) n.x, (float) n.y, (float) n.z));
        entityData.set(LONG, new Vector3f((float) l.x, (float) l.y, (float) l.z));
        double hy = getBbHeight() / 2;
        setPos(at.x, at.y - hy, at.z);
        this.master = master;
        entityData.set(GLUED, n.y < GLUE_DOT);
        double time = Math.max(1, Settings.get("egg_time"));
        hatchAt = EvilCrawlerMod.now() + time;
        entityData.set(HATCH_IN, (float) time);
    }

    /** Off the wall and into the world as a loose egg. */
    void unglue() {
        if (!glued()) return;
        entityData.set(GLUED, false);
        setDeltaMovement(laidNormal().scale(DROP_PUSH * M.U / 20));
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide) return;
        double now = EvilCrawlerMod.now();
        if (Double.isNaN(hatchAt)) hatchAt = now + Math.max(1, Settings.get("egg_time"));
        if (broken || hatched) return;

        if (glued()) {
            setDeltaMovement(Vec3.ZERO);
            AABB box = getBoundingBox().inflate(0.05);
            for (Entity e : level().getEntities(this, box, x -> x instanceof LivingEntity && !(x instanceof EvilCrawler))) {
                unglue();
                break;
            }
        } else {
            Vec3 v = getDeltaMovement().add(0, -0.04, 0);
            setDeltaMovement(v);
            move(MoverType.SELF, v);
            Vec3 after = getDeltaMovement();
            double speed = 0;
            if (verticalCollision && v.y < 0) {
                speed = -v.y * 20 / M.U;
                after = new Vec3(after.x * 0.8, -v.y * 0.25, after.z * 0.8);
                if (Math.abs(after.y) < 0.03) after = new Vec3(after.x, 0, after.z);
            }
            if (horizontalCollision) {
                speed = Math.max(speed, Math.hypot(v.x, v.z) * 20 / M.U);
                after = new Vec3(-v.x * 0.35, after.y, -v.z * 0.35);
            }
            if (onGround()) after = after.multiply(0.82, 1, 0.82);
            setDeltaMovement(after.scale(0.98));
            double rolled = Math.hypot(after.x, after.z);
            if (rolled > 1e-3) entityData.set(ROLL, entityData.get(ROLL) + (float) (rolled / 0.4));
            if (speed >= BREAK_SPEED) {
                brk();
                return;
            } else if (speed >= HURT_SPEED) {
                health -= (speed - HURT_SPEED) / (BREAK_SPEED - HURT_SPEED) * EGG_HEALTH;
                if (health <= 0) {
                    brk();
                    return;
                }
                level().playSound(null, getX(), getY(), getZ(), SoundEvents.TURTLE_EGG_CRACK, SoundSource.NEUTRAL, 0.6f, M.randInt(random, 110, 130) / 100f);
            }
        }
        feedOnBones();
        if (tickCount % 5 == 0) entityData.set(HATCH_IN, (float) Math.max(0, hatchAt - now));
        if (now >= hatchAt) hatch(now);
    }

    /** ENT:Feed(bone): a bone that touches it is drawn in. */
    void feedOnBones() {
        for (ItemEntity item : level().getEntitiesOfClass(ItemEntity.class, getBoundingBox().inflate(0.15), i -> i.getItem().is(Items.BONE) && i.isAlive())) {
            ItemStack s = item.getItem();
            s.shrink(1);
            if (s.isEmpty()) item.discard();
            else item.setItem(s);
            hatchAt -= FEED;
            level().playSound(null, getX(), getY(), getZ(), SoundEvents.SLIME_SQUISH, SoundSource.NEUTRAL, 0.7f, M.randInt(random, 90, 110) / 100f);
            if (level() instanceof ServerLevel sl) sl.sendParticles(Effects.RED_BLOOD, getX(), getY() + getBbHeight() / 2, getZ(), 6, 0.2, 0.2, 0.2, 0);
            break;
        }
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (level().isClientSide || broken || hatched || isInvulnerableTo(source)) return false;
        unglue();
        Entity by = source.getEntity();
        if (by != null) {
            Vec3 d = position().subtract(by.position());
            setDeltaMovement(getDeltaMovement().add(M.norm(new Vec3(d.x, 0.4, d.z)).scale(0.25)));
        }
        health -= amount * DAMAGE_SCALE;
        if (health <= 0) brk();
        else level().playSound(null, getX(), getY(), getZ(), SoundEvents.TURTLE_EGG_CRACK, SoundSource.NEUTRAL, 0.6f, 1.2f);
        return true;
    }

    /** Right click: take the egg (it keeps its time). */
    @Override
    public InteractionResult interact(Player player, InteractionHand hand) {
        if (level().isClientSide) return InteractionResult.SUCCESS;
        if (broken || hatched) return InteractionResult.PASS;
        ItemStack stack = new ItemStack(EvilCrawlerMod.EGG_ITEM.get());
        CompoundTag t = new CompoundTag();
        t.putDouble("HatchIn", Math.max(0, hatchAt - EvilCrawlerMod.now()));
        stack.set(net.minecraft.core.component.DataComponents.CUSTOM_DATA, net.minecraft.world.item.component.CustomData.of(t));
        if (!player.getInventory().add(stack)) player.drop(stack, false);
        broken = true;
        discard();
        return InteractionResult.CONSUME;
    }

    @Override
    public boolean isPickable() {
        return !isRemoved();
    }

    @Override
    public boolean canBeCollidedWith() {
        return false;
    }

    /** ENT:Break(): it splits, spilling bones and what was growing inside. */
    void brk() {
        if (broken || hatched) return;
        broken = true;
        ServerLevel sl = (ServerLevel) level();
        Vec3 c = position().add(0, getBbHeight() / 2, 0);
        Vec3 up = glued() ? laidNormal() : M.UP;
        Effects.blood(sl, c, true, 14);
        sl.playSound(null, c.x, c.y, c.z, SoundEvents.TURTLE_EGG_BREAK, SoundSource.NEUTRAL, 1, M.randInt(random, 90, 110) / 100f);
        sl.playSound(null, c.x, c.y, c.z, SoundEvents.SLIME_DEATH, SoundSource.NEUTRAL, 0.8f, 0.8f);
        int count = 3 + M.randInt(random, 1, 2);
        for (int i = 0; i < count; i++) {
            Vec3 out = M.norm(M.vectorRand(random).add(up));
            Vec3 at = c.add(out.scale(CrawlerEggs.EGG_THICK * 0.3 * M.U));
            ItemEntity bone = new ItemEntity(sl, at.x, at.y, at.z, new ItemStack(Items.BONE));
            bone.setDeltaMovement(out.scale(M.rand(random, 80, 180) * M.U / 20));
            bone.lifespan = (int) (BONE_LIFE * 20);
            bone.setPickUpDelay(10);
            sl.addFreshEntity(bone);
        }
        stillborn(c, up);
        discard();
    }

    /** ENT:Stillborn(pos, up): a small crawler with a quarter of its legs, already dead. */
    void stillborn(Vec3 c, Vec3 up) {
        EvilCrawler dead = EvilCrawlerMod.CRAWLER.get().create(level());
        if (dead == null) return;
        dead.setBorn(Math.max(0.05, Settings.get("size") * STILLBORN_SIZE));
        dead.setRunt(true);
        dead.stillborn = true;
        dead.master = master;
        dead.placeAt(c.add(up.scale(4 * M.U)), up, random.nextFloat() * 360);
        level().addFreshEntity(dead);
        EvilCrawlerMod.later(() -> {
            if (!dead.isRemoved() && dead.getAct() != CrawlerBody.ACT_DEAD) dead.die();
        });
    }

    /** ENT:Hatch() */
    void hatch(double now) {
        if (broken || hatched) return;
        ServerLevel sl = (ServerLevel) level();
        if (atCap(sl)) {
            hatchAt = now + HATCH_RETRY;
            return;
        }
        Vec3 normal = glued() ? laidNormal() : M.UP;
        Vec3 at = position().add(0, getBbHeight() / 2, 0).add(normal.scale((CrawlerEggs.EGG_THICK * 0.5 + 12) * M.U));
        double r = 12 * M.U;
        if (!sl.noCollision(new AABB(at.x - r, at.y - r, at.z - r, at.x + r, at.y + r, at.z + r))) {
            hatchTries++;
            if (hatchTries < HATCH_FORCE) {
                hatchAt = now + HATCH_RETRY;
                return;
            }
            at = position().add(0, getBbHeight() / 2, 0);
        }
        EvilCrawler crawler = EvilCrawlerMod.CRAWLER.get().create(sl);
        if (crawler == null) {
            hatchAt = now + HATCH_RETRY;
            return;
        }
        hatched = true;
        crawler.master = master;
        crawler.natural = wild;
        crawler.placeAt(at, normal, random.nextFloat() * 360);
        sl.addFreshEntity(crawler);
        sl.playSound(null, at.x, at.y, at.z, SoundEvents.TURTLE_EGG_HATCH, SoundSource.HOSTILE, 1, 0.85f);
        sl.playSound(null, at.x, at.y, at.z, SoundEvents.SPIDER_AMBIENT, SoundSource.HOSTILE, 1, 0.85f);
        discard();
    }

    // ---- the population cap (sh_settings.lua) ----

    /** EvilCrawler.Population(): living crawlers, not counting corpses. */
    public static int population(ServerLevel l) {
        int n = 0;
        for (EvilCrawler c : EvilCrawler.all(l)) if (c.getAct() != CrawlerBody.ACT_DEAD && !c.stillborn) n++;
        return n;
    }

    public static boolean atCap(ServerLevel l) {
        double cap = Settings.get("crawler_cap");
        return cap > 0 && population(l) >= cap;
    }

    public static int eggCount(ServerLevel l) {
        int n = 0;
        for (Entity e : l.getAllEntities()) if (e instanceof CrawlerEgg egg && !egg.broken && !egg.hatched) n++;
        return n;
    }

    /** EvilCrawler.EggsFull(): the eggs still waiting count against the cap too. */
    public static boolean eggsFull(ServerLevel l) {
        double cap = Settings.get("crawler_cap");
        return cap > 0 && population(l) + eggCount(l) >= cap;
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        entityData.set(NORMAL, new Vector3f(tag.getFloat("NX"), tag.getFloat("NY"), tag.getFloat("NZ")));
        entityData.set(LONG, new Vector3f(tag.getFloat("LX"), tag.getFloat("LY"), tag.getFloat("LZ")));
        entityData.set(GLUED, tag.getBoolean("Glued"));
        health = tag.contains("Health") ? tag.getDouble("Health") : EGG_HEALTH;
        hatchAt = EvilCrawlerMod.now() + tag.getDouble("HatchIn");
        hatchTries = tag.getInt("Tries");
        if (tag.hasUUID("Master")) master = tag.getUUID("Master");
        wild = tag.getBoolean("Wild");
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        Vec3 n = laidNormal(), l = longAxis();
        tag.putFloat("NX", (float) n.x);
        tag.putFloat("NY", (float) n.y);
        tag.putFloat("NZ", (float) n.z);
        tag.putFloat("LX", (float) l.x);
        tag.putFloat("LY", (float) l.y);
        tag.putFloat("LZ", (float) l.z);
        tag.putBoolean("Glued", glued());
        tag.putDouble("Health", health);
        tag.putDouble("HatchIn", Double.isNaN(hatchAt) ? Settings.get("egg_time") : Math.max(0, hatchAt - EvilCrawlerMod.now()));
        tag.putInt("Tries", hatchTries);
        if (master != null) tag.putUUID("Master", master);
        tag.putBoolean("Wild", wild);
    }

    /** Placed from the egg item: keeps the time it had left. */
    public void setHatchIn(double seconds) {
        hatchAt = EvilCrawlerMod.now() + seconds;
        entityData.set(HATCH_IN, (float) seconds);
    }
}
