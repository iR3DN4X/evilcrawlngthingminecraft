package com.ir3dn4x.evilcrawler;

import com.ir3dn4x.evilcrawler.entity.Corpse;
import com.ir3dn4x.evilcrawler.entity.CrawlerEgg;
import com.ir3dn4x.evilcrawler.entity.EvilCrawler;
import com.ir3dn4x.evilcrawler.entity.Thrown;
import com.ir3dn4x.evilcrawler.net.Net;
import com.mojang.logging.LogUtils;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.animal.AbstractGolem;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.PlayLevelSoundEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.PriorityQueue;
import java.util.function.Consumer;

/**
 * Evil Crawling Thing by iR3DN4X: a port of the Garry's Mod addon by Xander P. (xandwrp), with the parts of
 * its Evil API it needs (iR3DN4X's Evil API here), to NeoForge 1.21.1. See LICENSE.md for the credits.
 */
@Mod(EvilCrawlerMod.ID)
public final class EvilCrawlerMod {
    public static final String ID = "evilcrawler";
    public static final Logger LOGGER = LogUtils.getLogger();

    public static final DeferredRegister<EntityType<?>> ENTITIES = DeferredRegister.create(Registries.ENTITY_TYPE, ID);
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(ID);
    public static final DeferredRegister<CreativeModeTab> TABS = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, ID);

    public static final DeferredHolder<EntityType<?>, EntityType<EvilCrawler>> CRAWLER = ENTITIES.register("evil_crawler",
        () -> EntityType.Builder.<EvilCrawler>of(EvilCrawler::new, MobCategory.MONSTER).sized(0.9f, 0.9f).clientTrackingRange(10).updateInterval(1)
            .build(ID + ":evil_crawler"));
    public static final DeferredHolder<EntityType<?>, EntityType<Corpse>> CORPSE = ENTITIES.register("body",
        () -> EntityType.Builder.<Corpse>of(Corpse::new, MobCategory.MISC).sized(0.5f, 0.35f).clientTrackingRange(8).updateInterval(1)
            .build(ID + ":body"));
    public static final DeferredHolder<EntityType<?>, EntityType<CrawlerEgg>> EGG = ENTITIES.register("evil_crawler_egg",
        () -> EntityType.Builder.<CrawlerEgg>of(CrawlerEgg::new, MobCategory.MISC).sized(0.8f, 0.8f).clientTrackingRange(8).updateInterval(2)
            .build(ID + ":evil_crawler_egg"));

    public static final DeferredItem<Item> SPAWN_ITEM = ITEMS.register("evil_crawler", () -> new CrawlerItems.Spawner(new Item.Properties()));
    public static final DeferredItem<Item> LOOSE_ITEM = ITEMS.register("evil_crawler_loose", () -> new CrawlerItems.Loose(new Item.Properties()));
    public static final DeferredItem<Item> EGG_ITEM = ITEMS.register("evil_crawler_egg", () -> new CrawlerItems.Egg(new Item.Properties()));

    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> TAB = TABS.register("evil_entities", () -> CreativeModeTab.builder()
        .title(Component.translatable("itemGroup.evilcrawler"))
        .icon(() -> new ItemStack(SPAWN_ITEM.get()))
        .displayItems((params, out) -> {
            out.accept(SPAWN_ITEM.get());
            out.accept(LOOSE_ITEM.get());
            out.accept(EGG_ITEM.get());
        }).build());

    public static final ResourceKey<DamageType> EATEN = ResourceKey.create(Registries.DAMAGE_TYPE, ResourceLocation.fromNamespaceAndPath(ID, "eaten"));

    /** Hooks the client side fills in (this class never touches client classes). */
    public static Consumer<EvilCrawler> clientTicker = c -> {};

    public EvilCrawlerMod(IEventBus modBus) {
        ENTITIES.register(modBus);
        ITEMS.register(modBus);
        TABS.register(modBus);
        modBus.addListener(EvilCrawlerMod::onAttributes);
        modBus.addListener(EvilCrawlerMod::onSpawnPlacements);
        modBus.addListener(Net::register);
        NeoForge.EVENT_BUS.register(EvilCrawlerMod.class);
        if (FMLEnvironment.dist.isClient()) {
            try {
                Class.forName("com.ir3dn4x.evilcrawler.client.ClientSetup").getMethod("init", IEventBus.class).invoke(null, modBus);
            } catch (ReflectiveOperationException e) {
                throw new RuntimeException("Evil Crawling Thing: client setup failed", e);
            }
        }
    }

    static void onAttributes(EntityAttributeCreationEvent e) {
        e.put(CRAWLER.get(), EvilCrawler.createAttributes().build());
    }

    /** It spawns on the ground in the dark like any hostile mob (the biome modifier puts it in every biome). */
    static void onSpawnPlacements(net.neoforged.neoforge.event.entity.RegisterSpawnPlacementsEvent e) {
        e.register(CRAWLER.get(), net.minecraft.world.entity.SpawnPlacementTypes.ON_GROUND, net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
            EvilCrawler::checkSpawnRules, net.neoforged.neoforge.event.entity.RegisterSpawnPlacementsEvent.Operation.REPLACE);
    }

    // ---- the clock: CurTime() ----
    private static MinecraftServer server;
    private static double base;

    /** Server time in seconds (CurTime()). */
    public static double now() {
        return base;
    }

    public static MinecraftServer server() {
        return server;
    }

    // ---- timer.Simple ----
    record Task(double at, long order, Runnable run) {}

    private static final PriorityQueue<Task> TIMERS = new PriorityQueue<>((a, b) -> a.at != b.at ? Double.compare(a.at, b.at) : Long.compare(a.order, b.order));
    private static final List<Runnable> LATER = new ArrayList<>();
    private static long order;

    /** timer.Simple(0, fn): after everything else this tick. */
    public static void later(Runnable r) {
        LATER.add(r);
    }

    /** timer.Simple(seconds, fn) */
    public static void after(double seconds, Runnable r) {
        TIMERS.add(new Task(now() + seconds, order++, r));
    }

    /** The "eaten" damage: armour doesn't help once it's eating you. */
    public static DamageSource eaten(Level level, Entity by) {
        var types = level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE);
        var holder = types.getHolder(EATEN);
        if (holder.isEmpty()) return level.damageSources().genericKill();
        return by != null ? new DamageSource(holder.get(), by) : new DamageSource(holder.get());
    }

    public static void clientTick(EvilCrawler c) {
        clientTicker.accept(c);
    }

    // ---- server lifecycle ----
    @SubscribeEvent
    static void onServerStarting(ServerStartingEvent e) {
        server = e.getServer();
        base = server.overworld().getGameTime() / 20.0;
        Settings.load();
    }

    @SubscribeEvent
    static void onServerStopped(ServerStoppedEvent e) {
        server = null;
        TIMERS.clear();
        LATER.clear();
        Scent.clearAll();
        Hearing.clear();
        Presence.clear();
        Thrown.clear();
        Marks.clear();
    }

    @SubscribeEvent
    static void onCommands(RegisterCommandsEvent e) {
        Commands.register(e.getDispatcher());
    }

    @SubscribeEvent
    static void onLogin(PlayerEvent.PlayerLoggedInEvent e) {
        if (e.getEntity() instanceof ServerPlayer p) Net.sendSettings(p);
    }

    private static double nextScent;

    @SubscribeEvent
    static void onServerTickPre(ServerTickEvent.Pre e) {
        if (server == null) server = e.getServer();
        base = server.overworld().getGameTime() / 20.0;
        while (!TIMERS.isEmpty() && TIMERS.peek().at <= base) {
            Task t = TIMERS.poll();
            try {
                t.run.run();
            } catch (RuntimeException ex) {
                LOGGER.error("Evil Crawling Thing timer failed", ex);
            }
        }
        // players' velocity, measured here because the server doesn't simulate their movement
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            Marks.Mark m = Marks.of(p);
            Vec3 at = p.position();
            Entity mover = p.getVehicle() != null ? p.getVehicle() : p;
            Vec3 mp = mover.position();
            if (m.lastPos != null) m.velocity = mp.subtract(m.lastPos).scale(20);
            m.lastPos = mp;
            footstep(p, at, m);
            keepGhost(p, m);
        }
    }

    @SubscribeEvent
    static void onServerTickPost(ServerTickEvent.Post e) {
        double now = base;
        if (now >= nextScent) {
            nextScent = now + Scent.DROP_INTERVAL;
            for (ServerLevel level : server.getAllLevels()) {
                boolean out = !EvilCrawler.all(level).isEmpty();
                if (out || !level.players().isEmpty()) Scent.of(level).tick(level, now, out);
            }
            Net.showScent(server, now);
        }
        Presence.tick(now);
        Thrown.tick(now);
        com.ir3dn4x.evilcrawler.entity.WildEggs.tick(server, now);
        while (!LATER.isEmpty()) {
            List<Runnable> run = new ArrayList<>(LATER);
            LATER.clear();
            for (Runnable r : run) {
                try {
                    r.run();
                } catch (RuntimeException ex) {
                    LOGGER.error("Evil Crawling Thing deferred task failed", ex);
                }
            }
        }
    }

    /** PlayerFootstep: walking and running are heard, sneaking isn't. */
    static void footstep(ServerPlayer p, Vec3 at, Marks.Mark m) {
        if (!(p.level() instanceof ServerLevel sl) || !p.onGround() || p.isCrouching() || p.isSpectator() || m.velocity == null) return;
        double speed = Math.hypot(m.velocity.x, m.velocity.z) / M.U;
        if (speed < Hearing.SNEAK || base < m.nextStep) return;
        m.nextStep = base + (p.isSprinting() ? 0.3 : 0.4);
        Hearing.make(sl, at, p.isSprinting() ? Hearing.SPRINT : Hearing.STEP, p, base);
    }

    /** A pilot (or a player kept inside it) rides along hidden in the crawler. */
    static void keepGhost(ServerPlayer p, Marks.Mark m) {
        EvilCrawler c = m.inside;
        if (c == null) return;
        if (c.isRemoved() || !c.isAlive()) {
            m.inside = null;
            p.setInvisible(false);
            if (p.isAlive() && !p.isCreative()) {
                Corpse.letThrough = true;
                try {
                    p.hurt(eaten(p.level(), c), Float.MAX_VALUE);
                } finally {
                    Corpse.letThrough = false;
                }
            }
            return;
        }
        Vec3 at = c.bodyPos();
        p.connection.teleport(at.x, at.y - 0.5, at.z, 0, 0, java.util.EnumSet.of(net.minecraft.world.entity.RelativeMovement.X_ROT, net.minecraft.world.entity.RelativeMovement.Y_ROT));
        p.setDeltaMovement(Vec3.ZERO);
        p.fallDistance = 0;
        p.setInvisible(true);
    }

    // ---- what the scent, hearing and victims hooks listen to ----

    @SubscribeEvent
    static void onJoin(EntityJoinLevelEvent e) {
        if (e.getLevel().isClientSide() || !(e.getLevel() instanceof ServerLevel sl)) return;
        Entity ent = e.getEntity();
        if (ent instanceof Mob mob && !(ent instanceof EvilCrawler)) {
            Scent.of(sl).npcs.add(mob);
            if (mob instanceof PathfinderMob pm && (mob instanceof Enemy || mob instanceof AbstractGolem)) {
                pm.targetSelector.addGoal(3, new NearestAttackableTargetGoal<>(pm, EvilCrawler.class, 10, true, false,
                    t -> Settings.on("npcs_fight") && t instanceof EvilCrawler c && c.awake() && c.getAct() != EvilCrawler.ACT_DEAD));
            }
        }
        if (ent instanceof Projectile pr && pr.getOwner() instanceof LivingEntity shooter && !(shooter instanceof EvilCrawler)) {
            Marks.of(shooter).firedAt = base;
            Hearing.make(sl, shooter.getEyePosition(), Hearing.GUNFIRE, shooter, base);
        }
    }

    @SubscribeEvent
    static void onLeave(EntityLeaveLevelEvent e) {
        if (e.getLevel() instanceof ServerLevel sl) Scent.of(sl).removed(e.getEntity());
    }

    /** EntityEmitSound: loud sounds carry to a crawler. */
    @SubscribeEvent
    static void onSound(PlayLevelSoundEvent e) {
        if (!(e.getLevel() instanceof ServerLevel sl) || e.getSound() == null || !EvilCrawler.any()) return;
        SoundSource src = e.getSource();
        if (src != SoundSource.BLOCKS && src != SoundSource.HOSTILE && src != SoundSource.NEUTRAL && src != SoundSource.PLAYERS) return;
        float vol = e.getOriginalVolume();
        if (vol < 0.9f) return;
        String path = e.getSound().value().getLocation().getPath();
        if (path.endsWith(".step") || path.contains(".ambient") && src == SoundSource.BLOCKS) return;
        Vec3 at;
        Entity source = null;
        if (e instanceof PlayLevelSoundEvent.AtEntity ae) {
            source = ae.getEntity();
            at = source.position();
            if (source instanceof EvilCrawler || source instanceof Corpse || Victims.isVictim(source)) return;
        } else if (e instanceof PlayLevelSoundEvent.AtPosition ap) {
            at = ap.getPosition();
        } else {
            return;
        }
        Hearing.make(sl, at, Math.min(Hearing.LOUDEST, 1000 * vol), source, base);
    }

    @SubscribeEvent
    static void onExplosion(ExplosionEvent.Detonate e) {
        if (!(e.getLevel() instanceof ServerLevel sl)) return;
        Vec3 c = e.getExplosion().center();
        Hearing.make(sl, c, Hearing.BLAST, e.getExplosion().getIndirectSourceEntity(), base);
    }

    @SubscribeEvent
    static void onDeath(LivingDeathEvent e) {
        LivingEntity dead = e.getEntity();
        if (!(dead.level() instanceof ServerLevel sl)) return;
        Entity by = e.getSource().getEntity();
        if (by instanceof EvilCrawler || Victims.isVictim(dead) || dead instanceof EvilCrawler) return;
        if (dead instanceof Player p) {
            Marks.Mark m = Marks.peek(p);
            if (m != null && m.body != null) return;
        }
        if (dead instanceof Mob || dead instanceof Player) Scent.of(sl).reek(sl, dead.position(), null, Scent.FRESH, base);
    }

    @SubscribeEvent
    static void onDamage(LivingDamageEvent.Post e) {
        LivingEntity ent = e.getEntity();
        if (ent instanceof Player || Presence.creature(ent)) Scent.hurt(ent, base);
    }

    /** Whoever is inside a body (or a pilot) takes no blows of their own: those land on the body. */
    @SubscribeEvent
    static void onIncoming(LivingIncomingDamageEvent e) {
        LivingEntity ent = e.getEntity();
        if (Corpse.letThrough) return;
        Marks.Mark m = Marks.peek(ent);
        if (m == null) return;
        if ((m.body != null && !m.body.isRemoved()) || (m.inside != null && !m.inside.isRemoved())) {
            e.setCanceled(true);
            return;
        }
        // held in the coil: it isn't crushed against walls or hurt by the fall
        if (m.holder != null && !m.holder.isRemoved()
            && (e.getSource().is(DamageTypes.IN_WALL) || e.getSource().is(DamageTypes.FALL) || e.getSource().is(DamageTypes.CRAMMING))) {
            e.setCanceled(true);
        }
    }

    @SubscribeEvent
    static void onRespawn(PlayerEvent.PlayerRespawnEvent e) {
        Player p = e.getEntity();
        Presence.forget(p);
        Marks.Mark m = Marks.peek(p);
        if (m != null) {
            m.body = null;
            m.holder = null;
            m.inside = null;
            m.victimOf = null;
            m.free = 0;
        }
        p.setInvisible(false);
    }

    /** Someone held or inside a body can't use or hit anything. */
    @SubscribeEvent
    static void onInteract(PlayerInteractEvent.RightClickItem e) {
        if (busy(e.getEntity())) e.setCanceled(true);
    }

    @SubscribeEvent
    static void onInteractBlock(PlayerInteractEvent.RightClickBlock e) {
        if (busy(e.getEntity())) e.setCanceled(true);
    }

    @SubscribeEvent
    static void onBreak(PlayerInteractEvent.LeftClickBlock e) {
        if (busy(e.getEntity())) e.setCanceled(true);
    }

    @SubscribeEvent
    static void onAttack(AttackEntityEvent e) {
        if (busy(e.getEntity())) e.setCanceled(true);
    }

    static boolean busy(Player p) {
        Marks.Mark m = Marks.peek(p);
        return m != null && ((m.holder != null && !m.holder.isRemoved()) || (m.body != null && !m.body.isRemoved())
            || (m.inside != null && !m.inside.isRemoved()));
    }
}
