package com.ir3dn4x.evilcrawler;

import com.ir3dn4x.evilcrawler.entity.CrawlerEgg;
import com.ir3dn4x.evilcrawler.entity.CrawlerEggs;
import com.ir3dn4x.evilcrawler.entity.EvilCrawler;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/** The spawn menu entries: Evil Crawler, Evil Crawler (somewhere), Evil Crawler Egg; and the Crawler Tamer. */
public final class CrawlerItems {
    private CrawlerItems() {}

    static Vec3 normal(UseOnContext ctx) {
        return Vec3.atLowerCornerOf(ctx.getClickedFace().getNormal());
    }

    /** Evil Crawler: goes where you point (ENT:SpawnFunction). Works on walls and ceilings too. */
    public static final class Spawner extends Item {
        public Spawner(Properties p) {
            super(p);
        }

        @Override
        public InteractionResult useOn(UseOnContext ctx) {
            if (!(ctx.getLevel() instanceof ServerLevel sl)) return InteractionResult.SUCCESS;
            Player ply = ctx.getPlayer();
            float yaw = ply != null ? ply.getYRot() : 0;
            EvilCrawler c = EvilCrawler.spawnAt(sl, ctx.getClickLocation(), normal(ctx), yaw, ply);
            if (c != null && ply != null && !ply.getAbilities().instabuild) ctx.getItemInHand().shrink(1);
            return InteractionResult.CONSUME;
        }

        @Override
        public void appendHoverText(ItemStack s, TooltipContext ctx, List<Component> tip, TooltipFlag f) {
            tip.add(Component.translatable("item.evilcrawler.evil_crawler.tip"));
        }
    }

    /** Evil Crawler (somewhere): turns up somewhere nobody can see (evil_crawler_loose.lua). */
    public static final class Loose extends Item {
        public Loose(Properties p) {
            super(p);
        }

        @Override
        public InteractionResultHolder<ItemStack> use(Level level, Player ply, InteractionHand hand) {
            ItemStack s = ply.getItemInHand(hand);
            if (level instanceof ServerLevel sl) {
                EvilCrawler c = letLoose(sl, ply, ply.getEyePosition());
                if (c == null) ply.displayClientMessage(Component.translatable("message.evilcrawler.nowhere"), true);
                else if (!ply.getAbilities().instabuild) s.shrink(1);
            }
            return InteractionResultHolder.sidedSuccess(s, level.isClientSide);
        }

        @Override
        public void appendHoverText(ItemStack s, TooltipContext ctx, List<Component> tip, TooltipFlag f) {
            tip.add(Component.translatable("item.evilcrawler.evil_crawler_loose.tip"));
        }
    }

    static final int TRIES = 60, HOPS = 6;
    static final double FAR = 1500, REACH = 600, HOP_LENGTH = 2560, LIFT = 24, BOUNDS = 12;

    static Vec3 hop(ServerLevel l, Vec3 at) {
        for (int i = 0; i < HOPS; i++) {
            Vec3 dir = M.norm(M.vectorRand(l.getRandom()));
            Vec3 to = at.add(dir.scale(HOP_LENGTH * M.U));
            if (!l.isLoaded(net.minecraft.core.BlockPos.containing(to))) continue;
            Trace.Hit tr = Trace.line(l, at, to);
            if (tr.hit && !tr.startSolid) at = tr.pos.add(tr.normal.scale(LIFT * M.U));
        }
        return at;
    }

    /** Cling(point, height): a surface near the point with room for it. */
    static Vec3[] cling(ServerLevel l, Vec3 point, double height) {
        for (Vec3 dir : new Vec3[] { M.norm(M.vectorRand(l.getRandom())), new Vec3(0, -1, 0) }) {
            Vec3 to = point.add(dir.scale(REACH * M.U));
            if (!l.isLoaded(net.minecraft.core.BlockPos.containing(to))) continue;
            Trace.Hit tr = Trace.line(l, point, to);
            if (tr.hit && !tr.startSolid) {
                Vec3 pos = tr.pos.add(tr.normal.scale(height * M.U));
                double b = BOUNDS * M.U;
                Vec3 from = tr.pos.add(tr.normal.scale((BOUNDS + 2) * M.U));
                boolean room = !Trace.line(l, from, pos).hit && l.noCollision(new AABB(pos.x - b, pos.y - b, pos.z - b, pos.x + b, pos.y + b, pos.z + b));
                if (room && l.isInWorldBounds(net.minecraft.core.BlockPos.containing(pos))) return new Vec3[] { pos, tr.normal };
            }
        }
        return null;
    }

    /** Somewhere(from, height): not seen by anyone, and far from everyone if it can. */
    public static EvilCrawler letLoose(ServerLevel l, Player by, Vec3 from) {
        Vec3 best = null, bestUp = null;
        double bestScore = Double.NEGATIVE_INFINITY;
        Vec3 at = from;
        for (int i = 0; i < TRIES; i++) {
            at = hop(l, at);
            Vec3[] c = cling(l, at, 64);
            if (c == null) continue;
            boolean seen = false;
            double nearest = Double.POSITIVE_INFINITY;
            for (Player p : l.players()) {
                if (!p.isAlive() || p.isSpectator()) continue;
                Vec3 eye = p.getEyePosition();
                nearest = Math.min(nearest, eye.distanceTo(c[0]) / M.U);
                if (!Trace.line(l, eye, c[0], Trace.Mask.OPAQUE).hit) seen = true;
            }
            if (!seen && nearest >= FAR) {
                best = c[0];
                bestUp = c[1];
                break;
            }
            double score = nearest - (seen ? 1e6 : 0);
            if (score > bestScore) {
                best = c[0];
                bestUp = c[1];
                bestScore = score;
            }
        }
        if (best == null) return null;
        EvilCrawler c = EvilCrawlerMod.CRAWLER.get().create(l);
        if (c == null) return null;
        c.placeAt(best, bestUp, l.getRandom().nextFloat() * 360);
        if (by != null) c.setMaster(by);
        l.addFreshEntity(c);
        return c;
    }

    /** Evil Crawler Egg: placed lying flat on what you aim at; glued on a wall or ceiling. */
    public static final class Egg extends Item {
        public Egg(Properties p) {
            super(p);
        }

        @Override
        public InteractionResult useOn(UseOnContext ctx) {
            if (!(ctx.getLevel() instanceof ServerLevel sl)) return InteractionResult.SUCCESS;
            Vec3 n = normal(ctx);
            Player ply = ctx.getPlayer();
            Vec3 fwd = ply != null ? ply.getLookAngle() : new Vec3(1, 0, 0);
            fwd = fwd.subtract(n.scale(fwd.dot(n)));
            if (fwd.lengthSqr() < 1e-4) fwd = CrawlerEggs.frameOf(n);
            CrawlerEgg egg = EvilCrawlerMod.EGG.get().create(sl);
            if (egg == null) return InteractionResult.FAIL;
            Vec3 at = ctx.getClickLocation().add(n.scale((CrawlerEgg.HALF_Z + 1) * M.U));
            egg.lay(at, n, fwd.cross(n), ply != null ? ply.getUUID() : null);
            CustomData data = ctx.getItemInHand().get(DataComponents.CUSTOM_DATA);
            if (data != null && data.copyTag().contains("HatchIn")) egg.setHatchIn(data.copyTag().getDouble("HatchIn"));
            sl.addFreshEntity(egg);
            if (ply == null || !ply.getAbilities().instabuild) ctx.getItemInHand().shrink(1);
            return InteractionResult.CONSUME;
        }

        @Override
        public void appendHoverText(ItemStack s, TooltipContext ctx, List<Component> tip, TooltipFlag f) {
            tip.add(Component.translatable("item.evilcrawler.evil_crawler_egg.tip"));
            CustomData data = s.get(DataComponents.CUSTOM_DATA);
            if (data != null && data.copyTag().contains("HatchIn")) {
                tip.add(Component.translatable("item.evilcrawler.evil_crawler_egg.left", (int) data.copyTag().getDouble("HatchIn")));
            }
        }
    }

    /**
     * Crawler Tamer: a scrap of pale flesh, creative-only like the netherite spider's Spider Tamer. The
     * crawler does the work when it's right-clicked with it (EvilCrawler.mobInteract): it is tamed, follows
     * whoever tamed it, and an empty hand then climbs on to ride it.
     */
    public static final class Tamer extends Item {
        public Tamer(Properties p) {
            super(p);
        }

        @Override
        public void appendHoverText(ItemStack s, TooltipContext ctx, List<Component> tip, TooltipFlag f) {
            tip.add(Component.translatable("item.evilcrawler.crawler_tamer.tip"));
            tip.add(Component.translatable("item.evilcrawler.crawler_tamer.tip2"));
        }
    }
}
