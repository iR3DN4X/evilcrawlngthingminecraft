package com.ir3dn4x.evilcrawler;

import com.ir3dn4x.evilcrawler.entity.CrawlerEgg;
import com.ir3dn4x.evilcrawler.entity.EvilCrawler;
import com.ir3dn4x.evilcrawler.net.Net;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

/**
 * Every setting of the original as a chat command (the original's evil_crawler_* convars and its
 * settings menu). Operators only, as the menu was superadmin-only.
 *
 *   /crawler list                      every setting and its value
 *   /crawler <setting>                 what it is, and what it is now
 *   /crawler <setting> <value>         change it (1/0 or on/off for switches, #RRGGBB for colours)
 *   /crawler reset                     everything back to the defaults ("Reset to defaults")
 *   /crawler changesize <0.25-10>      the size of the living crawlers and the next ones
 *   /crawler spawn [normal|black]      Evil Crawler where you look (random variant unless you name one)
 *   /crawler somewhere | egg | wildegg out of sight / an egg where you look / a wild egg hidden near you
 *   /crawler stomach                   what the nearest crawler has eaten
 *   /crawler paint <#RRGGBB|reset>     paints the nearest crawler (dyes do it too)
 *   /crawler info                      the nearest crawler's state and exact position
 *   /crawler highlight [on|off]        every crawler and egg glows yellow through walls; lists where they are
 *   /crawler kill                      removes every crawler
 */
public final class Commands {
    private Commands() {}

    static final SuggestionProvider<CommandSourceStack> SETTING_NAMES = (ctx, b) ->
        SharedSuggestionProvider.suggest(Settings.DEFS.stream().map(Settings.Def::name), b);

    public static void register(CommandDispatcher<CommandSourceStack> d) {
        var root = literal("crawler").requires(s -> s.hasPermission(2))
            .executes(Commands::help)
            .then(literal("help").executes(Commands::help))
            .then(literal("list").executes(Commands::list))
            .then(literal("reset").executes(Commands::reset))
            .then(literal("changesize").then(argument("size", DoubleArgumentType.doubleArg(0.25, 10)).executes(c -> changeSize(c, DoubleArgumentType.getDouble(c, "size")))))
            .then(literal("spawn").executes(c -> spawn(c, -1))
                .then(literal("normal").executes(c -> spawn(c, EvilCrawler.NORMAL)))
                .then(literal("black").executes(c -> spawn(c, EvilCrawler.BLACK))))
            .then(literal("somewhere").executes(Commands::somewhere))
            .then(literal("egg").executes(Commands::egg))
            .then(literal("wildegg").executes(Commands::wildEgg))
            .then(literal("stomach").executes(Commands::stomach))
            .then(literal("info").executes(Commands::info))
            .then(literal("highlight").executes(c -> highlight(c, true))
                .then(argument("state", StringArgumentType.word()).suggests((ctx, b) -> SharedSuggestionProvider.suggest(new String[] { "on", "off" }, b))
                    .executes(c -> highlightState(c, StringArgumentType.getString(c, "state")))))
            .then(literal("kill").executes(Commands::killAll))
            .then(literal("paint").then(argument("color", StringArgumentType.word()).executes(Commands::paint)))
            .then(argument("setting", StringArgumentType.word()).suggests(SETTING_NAMES)
                .executes(c -> show(c, StringArgumentType.getString(c, "setting")))
                .then(argument("value", StringArgumentType.greedyString())
                    .executes(c -> set(c, StringArgumentType.getString(c, "setting"), StringArgumentType.getString(c, "value")))));
        d.register(root);
    }

    static void say(CommandContext<CommandSourceStack> c, Component msg) {
        c.getSource().sendSuccess(() -> msg, false);
    }

    static MutableComponent t(String s, ChatFormatting f) {
        return Component.literal(s).withStyle(f);
    }

    static int help(CommandContext<CommandSourceStack> c) {
        say(c, t("Evil Crawling Thing", ChatFormatting.DARK_RED).append(t(" - port of xandwrp's Garry's Mod addon", ChatFormatting.GRAY)));
        for (String line : new String[] {
            "/crawler list - every setting and its value",
            "/crawler <setting> [value] - show or change one (try tab)",
            "/crawler reset - everything back to the defaults",
            "/crawler changesize <0.25-10> - resize the living crawlers and the next ones",
            "/crawler spawn [normal|black] - spawn one where you look",
            "/crawler somewhere | egg | wildegg - out of sight / an egg where you look / a wild egg near you",
            "/crawler stomach | info | paint <#RRGGBB|reset> - the nearest crawler (info: its exact position)",
            "/crawler highlight [on|off] - every crawler and egg glows yellow through walls; lists where they are",
            "/crawler kill - remove every crawler",
            "/crawlerprompt on|off - your own mash prompt (client side)" }) {
            say(c, t(line, ChatFormatting.GRAY));
        }
        return 1;
    }

    static int list(CommandContext<CommandSourceStack> c) {
        for (Settings.Def d : Settings.DEFS) {
            double v = Settings.get(d.name());
            boolean changed = Math.abs(v - d.def()) > 1e-9;
            say(c, t(d.name(), changed ? ChatFormatting.GOLD : ChatFormatting.YELLOW).append(t(" = " + Settings.show(d, v), ChatFormatting.WHITE))
                .append(t("   (" + d.label() + ", default " + Settings.show(d, d.def()) + ")", ChatFormatting.DARK_GRAY)));
        }
        return Settings.DEFS.size();
    }

    static int show(CommandContext<CommandSourceStack> c, String name) {
        Settings.Def d = Settings.def(name);
        if (d == null) {
            c.getSource().sendFailure(Component.literal("No setting called " + name + ". /crawler list shows them all."));
            return 0;
        }
        say(c, t(d.label(), ChatFormatting.YELLOW).append(t(" (" + d.name() + ") = " + Settings.show(d, Settings.get(name)), ChatFormatting.WHITE)));
        say(c, t(d.help(), ChatFormatting.GRAY));
        say(c, t(d.color() ? "#RRGGBB, default " + Settings.show(d, d.def())
            : "range " + Settings.show(d, d.min()) + " to " + Settings.show(d, d.max()) + ", default " + Settings.show(d, d.def()), ChatFormatting.DARK_GRAY));
        return 1;
    }

    static double parse(Settings.Def d, String raw) {
        String s = raw.trim().toLowerCase();
        if (s.equals("on") || s.equals("true") || s.equals("yes")) return 1;
        if (s.equals("off") || s.equals("false") || s.equals("no")) return 0;
        if (d.color() || s.startsWith("#") || s.startsWith("0x")) {
            String hex = s.replace("#", "").replace("0x", "");
            if (hex.matches("[0-9a-f]{6}")) return Integer.parseInt(hex, 16);
            if (s.startsWith("#") || s.startsWith("0x")) throw new NumberFormatException(raw);
        }
        return Double.parseDouble(s);
    }

    static int set(CommandContext<CommandSourceStack> c, String name, String raw) {
        Settings.Def d = Settings.def(name);
        if (d == null) {
            c.getSource().sendFailure(Component.literal("No setting called " + name + ". /crawler list shows them all."));
            return 0;
        }
        double v;
        try {
            v = parse(d, raw);
        } catch (NumberFormatException e) {
            c.getSource().sendFailure(Component.literal("Not a value for " + name + ": " + raw));
            return 0;
        }
        double stored = Settings.set(name, v);
        Settings.save();
        Net.broadcastSettings();
        applied(c.getSource(), name);
        say(c, t(d.label(), ChatFormatting.YELLOW).append(t(" (" + name + ") is now " + Settings.show(d, stored), ChatFormatting.WHITE)));
        if (Math.abs(stored - v) > 1e-9 && !d.isToggle()) say(c, t("(kept inside " + Settings.show(d, d.min()) + " to " + Settings.show(d, d.max()) + ")", ChatFormatting.DARK_GRAY));
        return 1;
    }

    /** Settings that act on the crawlers already out. */
    static void applied(CommandSourceStack src, String name) {
        if (name.equals("health")) {
            for (ServerLevel l : src.getServer().getAllLevels()) for (EvilCrawler e : EvilCrawler.all(l)) e.refreshHealth();
        }
    }

    static int reset(CommandContext<CommandSourceStack> c) {
        Settings.resetAll();
        Settings.save();
        Net.broadcastSettings();
        applied(c.getSource(), "health");
        say(c, t("Every Evil Crawling Thing setting is back to its default.", ChatFormatting.YELLOW));
        return 1;
    }

    static int changeSize(CommandContext<CommandSourceStack> c, double size) {
        double stored = Settings.set("size", size);
        Settings.save();
        Net.broadcastSettings();
        int n = 0;
        for (ServerLevel l : c.getSource().getServer().getAllLevels()) {
            for (EvilCrawler e : EvilCrawler.all(l)) {
                if (e.isAlive() && !e.getRunt()) {
                    e.setBorn(stored);
                    n++;
                }
            }
        }
        int resized = n;
        say(c, t("Crawler size is now " + Settings.show(Settings.def("size"), stored) + " (" + resized + " living one" + (resized == 1 ? "" : "s") + " resized).", ChatFormatting.YELLOW));
        return 1;
    }

    static Object[] aim(CommandContext<CommandSourceStack> c) {
        ServerPlayer p = c.getSource().getPlayer();
        if (p == null) return null;
        Vec3 eye = p.getEyePosition();
        Trace.Hit tr = Trace.line(p.level(), eye, eye.add(p.getLookAngle().scale(64)));
        if (!tr.hit) return null;
        return new Object[] { p, tr };
    }

    static int spawn(CommandContext<CommandSourceStack> c, int variant) {
        Object[] a = aim(c);
        if (a == null) {
            c.getSource().sendFailure(Component.literal("Look at a block (within 64) to spawn it there."));
            return 0;
        }
        ServerPlayer p = (ServerPlayer) a[0];
        Trace.Hit tr = (Trace.Hit) a[1];
        EvilCrawler e = EvilCrawler.spawnAt(p.serverLevel(), tr.pos, tr.normal, p.getYRot(), p);
        if (e != null && variant >= 0) e.setVariant(variant);
        return e != null ? 1 : 0;
    }

    static int wildEgg(CommandContext<CommandSourceStack> c) {
        ServerPlayer p = c.getSource().getPlayer();
        if (p == null) return 0;
        var egg = com.ir3dn4x.evilcrawler.entity.WildEggs.tryLay(p.serverLevel(), p);
        if (egg == null) {
            c.getSource().sendFailure(Component.literal("No dark, hidden, sheltered spot within 20-56 blocks for a wild egg (try underground)."));
            return 0;
        }
        say(c, t(String.format("A wild egg is hidden %.0f blocks away.", egg.position().distanceTo(p.position())), ChatFormatting.DARK_RED));
        return 1;
    }

    static int somewhere(CommandContext<CommandSourceStack> c) {
        ServerPlayer p = c.getSource().getPlayer();
        ServerLevel l = c.getSource().getLevel();
        EvilCrawler e = CrawlerItems.letLoose(l, p, p != null ? p.getEyePosition() : c.getSource().getPosition());
        if (e == null) {
            c.getSource().sendFailure(Component.translatable("message.evilcrawler.nowhere"));
            return 0;
        }
        say(c, t("An Evil Crawler is out there somewhere.", ChatFormatting.DARK_RED));
        return 1;
    }

    static int egg(CommandContext<CommandSourceStack> c) {
        Object[] a = aim(c);
        if (a == null) {
            c.getSource().sendFailure(Component.literal("Look at a block (within 64) to put the egg there."));
            return 0;
        }
        ServerPlayer p = (ServerPlayer) a[0];
        Trace.Hit tr = (Trace.Hit) a[1];
        CrawlerEgg egg = EvilCrawlerMod.EGG.get().create(p.serverLevel());
        if (egg == null) return 0;
        Vec3 fwd = p.getLookAngle();
        fwd = fwd.subtract(tr.normal.scale(fwd.dot(tr.normal)));
        egg.lay(tr.pos.add(tr.normal.scale((CrawlerEgg.HALF_Z + 1) * M.U)), tr.normal, fwd.lengthSqr() > 1e-4 ? fwd.cross(tr.normal) : null, p.getUUID());
        p.serverLevel().addFreshEntity(egg);
        return 1;
    }

    static EvilCrawler nearest(CommandContext<CommandSourceStack> c) {
        Vec3 at = c.getSource().getPosition();
        EvilCrawler best = null;
        double bestD = Double.POSITIVE_INFINITY;
        for (EvilCrawler e : EvilCrawler.all(c.getSource().getLevel())) {
            double d = e.bodyPos().distanceTo(at);
            if (d < bestD) {
                best = e;
                bestD = d;
            }
        }
        if (best == null) c.getSource().sendFailure(Component.literal("There's no crawler in this dimension."));
        return best;
    }

    static int stomach(CommandContext<CommandSourceStack> c) {
        EvilCrawler e = nearest(c);
        if (e == null) return 0;
        Stomach st = e.stomach();
        int digested = 0;
        for (Stomach.Victim v : st.victims) if (v.digested >= 0) digested++;
        say(c, t("Evil Crawling Thing stomach", ChatFormatting.DARK_RED).append(t("  " + st.victims.size() + " eaten, " + digested + " digested, "
            + (st.victims.size() - digested) + " going down", ChatFormatting.GRAY)));
        Map<String, Double> know = e.knowledge();
        List<String> knows = new ArrayList<>();
        if (know != null) know.forEach((k, v) -> knows.add(k + " " + String.format("%.2f", v)));
        say(c, t(e.getGorged() + " parts eaten    Knows " + (knows.isEmpty() ? "nothing" : String.join(", ", knows)), ChatFormatting.GRAY));
        int shown = 0;
        double now = EvilCrawlerMod.now();
        for (int i = st.victims.size() - 1; i >= 0 && shown < 12; i--, shown++) {
            Stomach.Victim v = st.victims.get(i);
            String status = v.digested >= 0 ? "digested after " + String.format("%.1fs", v.digested - v.at) : (v.parts * 100 / CrawlerPartsCount.N) + "%";
            say(c, t("#" + v.n + " " + v.name + " (" + v.kind + ")  parts " + v.parts + "/" + CrawlerPartsCount.N + "  " + status
                + (v.weapon != null ? "  holding " + v.weapon : "") + "  " + (int) (now - v.at) + "s ago", ChatFormatting.WHITE));
        }
        return 1;
    }

    static int info(CommandContext<CommandSourceStack> c) {
        EvilCrawler e = nearest(c);
        if (e == null) return 0;
        say(c, t(e.describe(), ChatFormatting.WHITE));
        say(c, t("Position: ", ChatFormatting.GRAY).append(where(e, c.getSource().getPosition())));
        return 1;
    }

    /** Exact x, y, z (click it to put a /tp there in your chat), then its block, how far away and which dimension. */
    static MutableComponent where(Entity e, Vec3 from) {
        String xyz = String.format(Locale.ROOT, "%.2f %.2f %.2f", e.getX(), e.getY(), e.getZ());
        BlockPos b = e.blockPosition();
        MutableComponent exact = Component.literal(String.format(Locale.ROOT, "x=%.2f, y=%.2f, z=%.2f", e.getX(), e.getY(), e.getZ()))
            .withStyle(s -> s.withColor(ChatFormatting.AQUA)
                .withClickEvent(new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND, "/tp @s " + xyz))
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal("Click to put /tp @s " + xyz + " in your chat"))));
        return exact.append(t(String.format(Locale.ROOT, "  (block %d %d %d, %.0f blocks away, %s)", b.getX(), b.getY(), b.getZ(),
            e.position().distanceTo(from), e.level().dimension().location()), ChatFormatting.GRAY));
    }

    static int highlightState(CommandContext<CommandSourceStack> c, String raw) {
        String s = raw.trim().toLowerCase(Locale.ROOT);
        boolean on;
        if (s.equals("on") || s.equals("1") || s.equals("true") || s.equals("yes")) on = true;
        else if (s.equals("off") || s.equals("0") || s.equals("false") || s.equals("no")) on = false;
        else {
            c.getSource().sendFailure(Component.literal("Use /crawler highlight on or /crawler highlight off."));
            return 0;
        }
        return highlight(c, on);
    }

    /**
     * Debug: every crawler and egg glows yellow through walls (the "highlight" setting, drawn by each client, so
     * everyone sees it), and here is exactly where they all are: those in your dimension one by one, nearest
     * first, and a count for each other dimension. Only what's loaded can be found.
     */
    static int highlight(CommandContext<CommandSourceStack> c, boolean on) {
        Settings.set("highlight", on ? 1 : 0);
        Settings.save();
        Net.broadcastSettings();
        if (!on) {
            say(c, t("Highlight off.", ChatFormatting.YELLOW));
            return 1;
        }
        ServerLevel here = c.getSource().getLevel();
        Vec3 from = c.getSource().getPosition();
        List<Entity> found = new ArrayList<>(EvilCrawler.all(here));
        int crawlers = found.size();
        for (Entity e : here.getAllEntities()) if (e instanceof CrawlerEgg egg && egg.intact()) found.add(e);
        int eggs = found.size() - crawlers;
        found.sort(Comparator.comparingDouble(e -> e.position().distanceTo(from)));
        say(c, t("Highlight on: ", ChatFormatting.YELLOW).append(t(crawlers + " crawler" + (crawlers == 1 ? "" : "s") + " and " + eggs + " egg" + (eggs == 1 ? "" : "s")
            + " here glow yellow through walls (for everyone, as far as you can see them). /crawler highlight off to stop.", ChatFormatting.GRAY)));
        int shown = 0;
        for (Entity e : found) {
            if (shown++ >= MAX_LISTED) {
                say(c, t("... and " + (found.size() - MAX_LISTED) + " more further away.", ChatFormatting.GRAY));
                break;
            }
            say(c, entry(e, from));
        }
        for (ServerLevel l : c.getSource().getServer().getAllLevels()) {
            if (l == here) continue;
            int n = EvilCrawler.all(l).size(), m = 0;
            for (Entity e : l.getAllEntities()) if (e instanceof CrawlerEgg egg && egg.intact()) m++;
            if (n + m > 0) say(c, t("Also in " + l.dimension().location() + ": " + n + " crawler" + (n == 1 ? "" : "s") + ", " + m + " egg" + (m == 1 ? "" : "s")
                + " (run it there to list them).", ChatFormatting.GRAY));
        }
        return found.size();
    }

    static final int MAX_LISTED = 20;

    /** One line of the highlight list: what it is, then where. */
    static MutableComponent entry(Entity e, Vec3 from) {
        MutableComponent what;
        if (e instanceof EvilCrawler cr) {
            List<String> tags = new ArrayList<>();
            if (cr.getVariant() == EvilCrawler.BLACK) tags.add("black");
            if (cr.isTamed()) tags.add("tamed");
            if (cr.natural) tags.add("natural");
            if (cr.rider() != null) tags.add("ridden by " + cr.rider().getName().getString());
            what = t("Crawler" + (tags.isEmpty() ? "" : " (" + String.join(", ", tags) + ")"), ChatFormatting.DARK_RED);
        } else {
            CrawlerEgg egg = (CrawlerEgg) e;
            what = t((egg.wild ? "Wild egg" : "Egg") + String.format(Locale.ROOT, ", hatches in %.0f s", egg.hatchIn()), ChatFormatting.GOLD);
        }
        return what.append(t(" at ", ChatFormatting.GRAY)).append(where(e, from));
    }

    static int paint(CommandContext<CommandSourceStack> c) {
        EvilCrawler e = nearest(c);
        if (e == null) return 0;
        String raw = StringArgumentType.getString(c, "color");
        if (raw.equalsIgnoreCase("reset")) {
            e.setColorOverride(-1);
        } else {
            String hex = raw.replace("#", "").replace("0x", "");
            if (!hex.matches("[0-9a-fA-F]{6}")) {
                c.getSource().sendFailure(Component.literal("Use #RRGGBB, e.g. #5A282C"));
                return 0;
            }
            e.setColorOverride(Integer.parseInt(hex, 16));
        }
        return 1;
    }

    static int killAll(CommandContext<CommandSourceStack> c) {
        int n = 0;
        for (ServerLevel l : c.getSource().getServer().getAllLevels()) {
            for (Entity e : EvilCrawler.all(l)) {
                e.discard();
                n++;
            }
        }
        int k = n;
        say(c, t("Removed " + k + " crawler" + (k == 1 ? "" : "s") + ".", ChatFormatting.YELLOW));
        return k;
    }

    /** #PARTS, for the stomach view. */
    static final class CrawlerPartsCount {
        static final int N = 6;
    }
}
