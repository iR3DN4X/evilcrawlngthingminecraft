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
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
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
 *   /crawler info                      the nearest crawler's state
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
            "/crawler stomach | info | paint <#RRGGBB|reset> - the nearest crawler",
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
        return 1;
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
