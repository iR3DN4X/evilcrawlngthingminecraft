package com.ir3dn4x.evilcrawler.client;

import com.ir3dn4x.evilcrawler.EvilCrawlerMod;
import com.ir3dn4x.evilcrawler.M;
import com.ir3dn4x.evilcrawler.Settings;
import com.ir3dn4x.evilcrawler.entity.Corpse;
import com.ir3dn4x.evilcrawler.entity.CrawlerBody;
import com.ir3dn4x.evilcrawler.entity.EvilCrawler;
import com.ir3dn4x.evilcrawler.net.Net;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import org.joml.Vector3f;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Client side of the port: renderers, cl_struggle.lua's HUD and views, cl_scent.lua, and the sounds and embers. */
public final class ClientSetup {
    private ClientSetup() {}

    public static void init(IEventBus modBus) {
        modBus.addListener(ClientSetup::onRenderers);
        modBus.addListener(ClientSetup::onGuiLayers);
        NeoForge.EVENT_BUS.addListener(ClientSetup::onClientTick);
        NeoForge.EVENT_BUS.addListener(ClientSetup::onMovement);
        NeoForge.EVENT_BUS.addListener(ClientSetup::onCameraAngles);
        NeoForge.EVENT_BUS.addListener(ClientSetup::onGuiLayer);
        NeoForge.EVENT_BUS.addListener(ClientSetup::onHand);
        NeoForge.EVENT_BUS.addListener(ClientSetup::onClientCommands);
        loadPrompt();
        Net.client = new Net.Client() {
            @Override
            public void settings(Map<String, Double> values) {
                Settings.receive(values);
            }

            @Override
            public void struggle(int holder, float free) {
                heldBy = holder;
                ClientSetup.free = free;
            }

            @Override
            public void punch(float pitch, float yaw, float roll, boolean shake) {
                if (shake) shakeAmp = Math.max(shakeAmp, pitch);
                else {
                    punchPitch += pitch;
                    punchYaw += yaw;
                    punchRoll += roll;
                }
            }

            @Override
            public void scent(List<Net.TrailView> trails) {
                ClientSetup.trails = trails;
                trailsAt = System.nanoTime() / 1e9;
            }
        };
        EvilCrawlerMod.clientTicker = ClientSetup::crawlerTick;
    }

    static void onRenderers(EntityRenderersEvent.RegisterRenderers e) {
        e.registerEntityRenderer(EvilCrawlerMod.CRAWLER.get(), CrawlerRenderer::new);
        e.registerEntityRenderer(EvilCrawlerMod.CORPSE.get(), CorpseRenderer::new);
        e.registerEntityRenderer(EvilCrawlerMod.EGG.get(), EggRenderer::new);
    }

    // ---- what the server tells us ----
    static int heldBy = -1;
    static float free, shownFree;
    static float punchPitch, punchYaw, punchRoll, shakeAmp;
    static List<Net.TrailView> trails = List.of();
    static double trailsAt;
    static double pressedAt = -10;
    static boolean jumpWas;

    static Minecraft mc() {
        return Minecraft.getInstance();
    }

    /** EvilCrawler.Holder(LocalPlayer()) */
    static EvilCrawler holder() {
        if (heldBy < 0 || mc().level == null) return null;
        Entity e = mc().level.getEntity(heldBy);
        return e instanceof EvilCrawler c ? c : null;
    }

    /** The body the local player is inside, if any. */
    static Corpse bodyOf(LocalPlayer p) {
        if (p == null || mc().level == null) return null;
        for (Entity e : mc().level.entitiesForRendering()) {
            if (e instanceof Corpse c && c.insideId() == p.getId()) return c;
        }
        return null;
    }

    /** The crawler the local player is driving. */
    static EvilCrawler piloting(LocalPlayer p) {
        if (p == null || mc().level == null) return null;
        for (Entity e : mc().level.entitiesForRendering()) {
            if (e instanceof EvilCrawler c && c.getPilot() == p) return c;
        }
        return null;
    }

    /** EvilCrawler.Devoured(ply): eaten, watching from inside. */
    static Entity devoured(LocalPlayer p) {
        Corpse body = bodyOf(p);
        if (body != null) {
            Entity eater = body.eaterId() >= 0 ? mc().level.getEntity(body.eaterId()) : null;
            return eater instanceof EvilCrawler ? eater : body;
        }
        return piloting(p);
    }

    // ---- client tick: struggle presses, pilot input, scent view ----
    static double letGoSince = Double.NaN;

    static void onClientTick(ClientTickEvent.Post e) {
        Minecraft mc = mc();
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) return;
        double rt = System.nanoTime() / 1e9;

        EvilCrawler holder = holder();
        boolean jump = mc.options.keyJump.isDown();
        if (holder != null && jump && !jumpWas) {
            PacketDistributor.sendToServer(new Net.PressMsg());
            pressedAt = rt;
        }
        jumpWas = jump;
        if (holder == null) shownFree = 0;

        EvilCrawler driving = piloting(p);
        if (driving != null) {
            var cam = mc.gameRenderer.getMainCamera();
            Vec3 aim = Vec3.directionFromRotation(cam.getXRot(), cam.getYRot());
            Vector3f u = cam.getUpVector(), l = cam.getLeftVector();
            int buttons = 0;
            if (mc.options.keyAttack.isDown()) buttons |= Net.ATTACK;
            if (jump) buttons |= Net.JUMP;
            if (mc.options.keySprint.isDown()) buttons |= Net.SPRINT;
            if (mc.options.keyShift.isDown()) {
                if (Double.isNaN(letGoSince)) letGoSince = rt;
                if (rt - letGoSince >= CrawlerBody.LET_GO_TIME) {
                    buttons |= Net.LET_GO;
                    letGoSince = Double.NaN;
                }
            } else {
                letGoSince = Double.NaN;
            }
            float fwd = (mc.options.keyUp.isDown() ? 1 : 0) - (mc.options.keyDown.isDown() ? 1 : 0);
            float side = (mc.options.keyRight.isDown() ? 1 : 0) - (mc.options.keyLeft.isDown() ? 1 : 0);
            PacketDistributor.sendToServer(new Net.DriveMsg(fwd, side, (float) aim.x, (float) aim.y, (float) aim.z, u.x, u.y, u.z, -l.x, -l.y, -l.z, buttons));
        } else {
            letGoSince = Double.NaN;
        }

        // decay the view punches
        punchPitch *= 0.6f;
        punchYaw *= 0.6f;
        punchRoll *= 0.6f;
        shakeAmp *= 0.75f;

        showScent(mc, rt);
    }

    /** The scent trails (cl_scent.lua), as glowing motes on the ground. */
    static void showScent(Minecraft mc, double rt) {
        if (rt - trailsAt > 1.5 || trails.isEmpty() || mc.level.getGameTime() % 4 != 0) return;
        double pulse = 0.75 + 0.25 * Math.sin(rt * 6);
        for (Net.TrailView t : trails) {
            float[] base = t.followed() ? new float[] { 40, 220, 255 } : t.npc() ? new float[] { 90, 220, 90 } : new float[] { 255, 170, 40 };
            Net.NodeView prev = null;
            for (Net.NodeView n : t.nodes()) {
                float a = (float) M.lerp(n.strength(), 0.2, 1);
                float[] c = n.fear() ? new float[] { 230, 60, 200 } : base;
                DustParticleOptions dust = new DustParticleOptions(new Vector3f(c[0] / 255 * a, c[1] / 255 * a, c[2] / 255 * a), (float) M.lerp(n.strength(), 0.5, 1.4));
                double lift = 1.5 * M.U;
                mc.level.addParticle(dust, n.x() + n.nx() * lift, n.y() + n.ny() * lift, n.z() + n.nz() * lift, 0, 0, 0);
                if (n.linked() && prev != null) {
                    double mx = (n.x() + prev.x()) / 2, my = (n.y() + prev.y()) / 2, mz = (n.z() + prev.z()) / 2;
                    mc.level.addParticle(new DustParticleOptions(new Vector3f(c[0] / 255 * a, c[1] / 255 * a, c[2] / 255 * a), 0.4f), mx, my + lift, mz, 0, 0, 0);
                }
                if (n.head()) {
                    for (int i = 0; i < 8; i++) {
                        double ang = i / 8.0 * Math.PI * 2 + rt * 1.5;
                        double r = 0.55 * pulse;
                        mc.level.addParticle(new DustParticleOptions(new Vector3f(0.16f, 0.86f, 1), 1f), n.x() + Math.cos(ang) * r, n.y() + lift, n.z() + Math.sin(ang) * r, 0, 0, 0);
                    }
                    for (int i = 0; i < 6; i++) mc.level.addParticle(new DustParticleOptions(new Vector3f(0.16f, 0.86f, 1), 0.7f), n.x(), n.y() + i * 0.27, n.z(), 0, 0, 0);
                }
                prev = n;
            }
        }
    }

    /** Held or eaten: no walking off. */
    static void onMovement(MovementInputUpdateEvent e) {
        LocalPlayer p = mc().player;
        if (p == null) return;
        if (holder() != null || bodyOf(p) != null || piloting(p) != null) {
            var in = e.getInput();
            in.forwardImpulse = 0;
            in.leftImpulse = 0;
            in.up = in.down = in.left = in.right = false;
            in.jumping = false;
            in.shiftKeyDown = false;
        }
    }

    /** ViewPunch and ScreenShake. */
    static void onCameraAngles(ViewportEvent.ComputeCameraAngles e) {
        if (Math.abs(punchPitch) + Math.abs(punchYaw) + Math.abs(punchRoll) + shakeAmp < 0.01) return;
        double t = System.nanoTime() / 1e9;
        float sx = (float) (Math.sin(t * 61) * shakeAmp), sy = (float) (Math.sin(t * 47) * shakeAmp);
        e.setPitch(e.getPitch() + punchPitch + sx);
        e.setYaw(e.getYaw() + punchYaw + sy);
        e.setRoll(e.getRoll() + punchRoll);
    }

    static void onHand(RenderHandEvent e) {
        LocalPlayer p = mc().player;
        if (p != null && devoured(p) != null) e.setCanceled(true);
    }

    /** HUDShouldDraw: no crosshair while it has you. */
    static void onGuiLayer(RenderGuiLayerEvent.Pre e) {
        if (!e.getName().equals(VanillaGuiLayers.CROSSHAIR)) return;
        LocalPlayer p = mc().player;
        if (p != null && (holder() != null || bodyOf(p) != null)) e.setCanceled(true);
    }

    static void onGuiLayers(RegisterGuiLayersEvent e) {
        e.registerAboveAll(ResourceLocation.fromNamespaceAndPath(EvilCrawlerMod.ID, "struggle"), (g, delta) -> hud(g));
    }

    static final int BONE = 0xFFAAA091, KEY_BG = 0xC80A0809, BAR_BG = 0x19FFFFFF;
    static final double WATCHING = 0.55, PILOTING = 0.2;

    /** Pressure(): how hard the screen closes in. */
    static double pressure(LocalPlayer p) {
        EvilCrawler h = holder();
        if (h != null) {
            if (h.getAct() != CrawlerBody.ACT_GRAPPLE) return 0;
            double now = h.clientNow(mc().getTimer().getGameTimeDeltaPartialTick(true));
            return M.clamp((now - h.getActStart()) / Math.max(0.5, Settings.get("struggle_time")), 0, 1);
        }
        if (piloting(p) != null) return PILOTING;
        if (bodyOf(p) != null) return WATCHING;
        return 0;
    }

    static void vignette(GuiGraphics g, double k) {
        int w = g.guiWidth(), h = g.guiHeight();
        int steps = 24;
        double step = h * 0.45 * k / steps;
        if (step < 0.5) return;
        for (int i = 0; i < steps; i++) {
            int a = (int) (235 * k * Math.pow(1 - i / (double) steps, 1.5));
            int col = a << 24;
            int inset = (int) (i * step), st = Math.max(1, (int) Math.ceil(step));
            g.fill(inset, inset, w - inset, inset + st, col);
            g.fill(inset, h - inset - st, w - inset, h - inset, col);
            g.fill(inset, inset + st, inset + st, h - inset - st, col);
            g.fill(w - inset - st, inset + st, w - inset, h - inset - st, col);
        }
        // DrawColorModify: drained of colour, dark and reddened
        g.fill(0, 0, w, h, ((int) (70 * k) << 24) | 0x1A0002);
    }

    static void box(GuiGraphics g, int x, int y, int w, int h, int border) {
        g.fill(x, y, x + w, y + h, KEY_BG);
        g.fill(x, y, x + w, y + 2, border);
        g.fill(x, y + h - 2, x + w, y + h, border);
        g.fill(x, y, x + 2, y + h, border);
        g.fill(x + w - 2, y, x + w, y + h, border);
    }

    static void hud(GuiGraphics g) {
        Minecraft mc = mc();
        LocalPlayer p = mc.player;
        if (p == null || mc.options.hideGui) return;
        double k = pressure(p);
        if (k > 0) vignette(g, k);

        int w = g.guiWidth(), h = g.guiHeight();
        double rt = System.nanoTime() / 1e9;
        EvilCrawler driving = piloting(p);
        if (driving != null) {
            // the pilot's dot, and the let-go box (hold sneak)
            g.fill(w / 2 - 1, h / 2 - 1, w / 2 + 1, h / 2 + 1, 0xA0AAA091);
            if (prompt) {
                int kw = 64, kh = 22, cx = w / 2, cy = (int) (h * 0.88);
                double held = Double.isNaN(letGoSince) ? 0 : M.clamp((rt - letGoSince) / CrawlerBody.LET_GO_TIME, 0, 1);
                box(g, cx - kw / 2, cy - kh / 2, kw, kh, BONE);
                g.fill(cx - kw / 2 + 2, cy - kh / 2 + 2, cx - kw / 2 + 2 + (int) ((kw - 4) * held), cy + kh / 2 - 2, 0x5AAAA091);
                String key = mc.options.keyShift.getTranslatedKeyMessage().getString().toUpperCase();
                g.drawCenteredString(mc.font, key, cx, cy - 4, BONE);
            }
        }
        EvilCrawler holder = holder();
        if (holder == null || !prompt) return;
        shownFree = (float) M.lerp(Math.min(1, mc.getTimer().getRealtimeDeltaTicks() / 20f * 15), shownFree, free);
        double pulse = M.clamp(1 - (rt - pressedAt) / 0.12, 0, 1);
        double shake = 1 + 3 * k;
        int cx = (int) (w * 0.5 + M.rand(net.minecraft.util.RandomSource.create(), -shake, shake));
        int cy = (int) (h * 0.7 + M.rand(net.minecraft.util.RandomSource.create(), -shake, shake) + 3 * pulse);
        int kw = 110, kh = 30;
        int lit = (int) M.lerp(pulse, 0, 85);
        int col = 0xFF000000 | (Math.min(255, 170 + lit) << 16) | (Math.min(255, 160 + lit) << 8) | Math.min(255, 145 + lit);
        box(g, cx - kw / 2, cy - kh / 2, kw, kh, col);
        String key = mc.options.keyJump.getTranslatedKeyMessage().getString().toUpperCase();
        g.pose().pushPose();
        g.pose().translate(cx, cy - 6, 0);
        g.pose().scale(1.6f, 1.6f, 1);
        g.drawCenteredString(mc.font, key, 0, 0, col);
        g.pose().popPose();
        int bw = 160, bh = 4, bx = cx - bw / 2, by = cy + kh / 2 + 10;
        g.fill(bx, by, bx + bw, by + bh, BAR_BG);
        g.fill(bx, by, bx + (int) (bw * M.clamp(shownFree, 0, 1)), by + bh, BONE);
    }

    // ---- per crawler, every client tick: the rage's heat, embers and sounds ----
    static final double HEAT_RISE = 4, HEAT_FADE = 1.5;

    static void crawlerTick(EvilCrawler c) {
        Minecraft mc = mc();
        double now = c.clientNow(0);
        double left = c.getRageUntil() - now;
        double want = left > 0 ? Math.min(1, left / HEAT_FADE) : 0;
        c.heat = M.approach(c.heat, want, 0.05 * HEAT_RISE);
        double heat = c.heat;
        if (heat > 0 && Math.random() < heat * 0.05 * 40) {
            Vec3 p = CrawlerRenderer.randomLegPoint(c);
            if (p != null) {
                Vec3 v = M.vectorRand(net.minecraft.util.RandomSource.create()).scale(30 * M.U / 20).add(0, 50 * M.U / 20, 0);
                c.level().addParticle(Math.random() < 0.5 ? ParticleTypes.FLAME : ParticleTypes.SMALL_FLAME, p.x, p.y, p.z, v.x, v.y, v.z);
            }
        }
        // RAGE_LOOP (fire) and BREATH_LOOP (knocked out): looping sounds that follow it
        boolean raging = left > 0 && c.getAct() != CrawlerBody.ACT_DEAD;
        boolean out = c.getAct() == CrawlerBody.ACT_OUT;
        if (raging && !(c.fireLoop instanceof Loop l && !l.isStopped())) {
            Loop l = new Loop(c, SoundEvents.BLAZE_BURN, 1f, 1.2f, () -> c.getRageUntil() > c.clientNow(0) && !c.isRemoved());
            c.fireLoop = l;
            mc.getSoundManager().play(l);
        }
        if (out && !(c.breathLoop instanceof Loop l && !l.isStopped())) {
            Loop l = new Loop(c, SoundEvents.FOX_SLEEP, 0.6f, 1.5f, () -> c.getAct() == CrawlerBody.ACT_OUT && !c.isRemoved());
            c.breathLoop = l;
            mc.getSoundManager().play(l);
        }
    }

    /** CreateSound(...):PlayEx: a looping sound on the crawler that fades when its condition ends. */
    static final class Loop extends AbstractTickableSoundInstance {
        final EvilCrawler c;
        final java.util.function.BooleanSupplier keep;
        final float full;
        int fade = -1;

        Loop(EvilCrawler c, SoundEvent s, float vol, float pitch, java.util.function.BooleanSupplier keep) {
            super(s, SoundSource.HOSTILE, SoundInstance.createUnseededRandom());
            this.c = c;
            this.keep = keep;
            this.looping = true;
            this.delay = 0;
            this.volume = vol;
            this.full = vol;
            this.pitch = pitch;
            Vec3 p = c.renderBody(0);
            this.x = p.x;
            this.y = p.y;
            this.z = p.z;
        }

        @Override
        public void tick() {
            Vec3 p = c.renderBody(0);
            x = p.x;
            y = p.y;
            z = p.z;
            if (fade < 0 && !keep.getAsBoolean()) fade = 20;
            if (fade >= 0) {
                volume = full * fade / 20f;
                if (fade-- <= 0) stop();
            }
        }
    }

    // ---- /crawlerprompt: evil_crawler_struggle_prompt ----
    static boolean prompt = true;

    static Path promptFile() {
        return FMLPaths.CONFIGDIR.get().resolve("evilcrawler-client.txt");
    }

    static void loadPrompt() {
        try {
            if (Files.exists(promptFile())) prompt = !Files.readString(promptFile()).trim().startsWith("struggle_prompt=0");
        } catch (Exception ignored) {
        }
    }

    static void onClientCommands(RegisterClientCommandsEvent e) {
        e.getDispatcher().register(net.minecraft.commands.Commands.literal("crawlerprompt")
            .executes(c -> {
                c.getSource().sendSystemMessage(Component.literal("Mash prompt is " + (prompt ? "on" : "off") + ". /crawlerprompt on|off"));
                return 1;
            })
            .then(net.minecraft.commands.Commands.argument("on", StringArgumentType.word()).executes(c -> {
                String v = StringArgumentType.getString(c, "on").toLowerCase();
                prompt = v.equals("on") || v.equals("1") || v.equals("true");
                try {
                    Files.writeString(promptFile(), "struggle_prompt=" + (prompt ? 1 : 0) + "\n");
                } catch (Exception ignored) {
                }
                c.getSource().sendSystemMessage(Component.literal("Mash prompt " + (prompt ? "on" : "off") + "."));
                return 1;
            })));
    }

    // ---- the views (cl_struggle.lua): watching from inside, and driving ----
    static Vec3 focus, orbitUp, pilotFocus, pilotUp;

    /** Called from the camera mixin after Minecraft sets the camera up. Returns {pos, yaw, pitch} or null. */
    public static Object[] view(float partial) {
        Minecraft mc = mc();
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) return null;
        Entity target = devoured(p);
        if (target == null) {
            focus = orbitUp = pilotFocus = pilotUp = null;
            return null;
        }
        double dt = mc.getTimer().getRealtimeDeltaTicks() / 20.0;
        if (target instanceof EvilCrawler c && c.getPilot() == p) {
            Vec3 want = c.renderBody(partial), wantUp = M.norm(M.lerp(partial, c.prevUp, c.curUp));
            pilotFocus = pilotFocus == null ? want : M.lerp(Math.min(1, dt * 14), pilotFocus, want);
            pilotUp = pilotUp == null ? wantUp : M.norm(M.lerp(Math.min(1, dt * 4), pilotUp, wantUp));
            double h = c.bodyHeight() > 0 ? c.bodyHeight() : 40;
            float yaw = p.getViewYRot(partial), pitch = M.clamp(p.getViewXRot(partial), -80, 80) == p.getViewXRot(partial) ? p.getViewXRot(partial) : (float) M.clamp(p.getViewXRot(partial), -80, 80);
            Vec3 look = Vec3.directionFromRotation(pitch, yaw);
            Vec3 from = pilotFocus.add(pilotUp.scale(h * 0.5 * M.U));
            Vec3 to = pilotFocus.add(pilotUp.scale(h * 1.3 * M.U)).subtract(look.scale(h * 3.4 * M.U));
            var tr = com.ir3dn4x.evilcrawler.Trace.line(mc.level, from, to);
            Vec3 eye = tr.hit ? tr.pos.add(tr.normal.scale(4 * M.U)) : to;
            return new Object[] { eye, yaw, pitch };
        }
        boolean crawler = target instanceof EvilCrawler;
        Vec3 want = crawler ? ((EvilCrawler) target).renderBody(partial) : target.getPosition(partial).add(0, 0.3, 0);
        Vec3 wantUp = crawler ? M.norm(M.lerp(partial, ((EvilCrawler) target).prevUp, ((EvilCrawler) target).curUp)) : M.UP;
        focus = focus == null ? want : M.lerp(Math.min(1, dt * 6), focus, want);
        orbitUp = orbitUp == null ? wantUp : M.norm(M.lerp(Math.min(1, dt * 3), orbitUp, wantUp));
        double rt = System.nanoTime() / 1e9;
        double yaw = Math.toRadians(p.getViewYRot(partial) + 180 + rt * 7);
        Vec3 around = new Vec3(-Math.sin(yaw), 0, Math.cos(yaw));
        around = around.subtract(orbitUp.scale(around.dot(orbitUp)));
        if (around.lengthSqr() < 1e-4) around = M.anyRight(orbitUp);
        around = M.norm(around);
        double pitch = Math.toRadians(M.clamp(-p.getViewXRot(partial) + 25, 5, 75));
        Vec3 outDir = around.scale(Math.cos(pitch)).add(orbitUp.scale(Math.sin(pitch)));
        double reach = (crawler ? ((EvilCrawler) target).bodyHeight() : 40) * 3.6 * M.U;
        var tr = com.ir3dn4x.evilcrawler.Trace.line(mc.level, focus, focus.add(outDir.scale(reach)));
        Vec3 eye = tr.hit ? tr.pos.add(tr.normal.scale(6 * M.U)) : focus.add(outDir.scale(reach));
        Vec3 d = focus.subtract(eye);
        float vy = (float) Math.toDegrees(Math.atan2(-d.x, d.z));
        float vp = (float) Math.toDegrees(-Math.atan2(d.y, Math.hypot(d.x, d.z)));
        return new Object[] { eye, vy, vp };
    }
}
