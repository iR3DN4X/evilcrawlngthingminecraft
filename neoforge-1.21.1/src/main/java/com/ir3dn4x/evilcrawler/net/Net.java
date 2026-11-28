package com.ir3dn4x.evilcrawler.net;

import com.ir3dn4x.evilcrawler.EvilCrawlerMod;
import com.ir3dn4x.evilcrawler.M;
import com.ir3dn4x.evilcrawler.Marks;
import com.ir3dn4x.evilcrawler.Scent;
import com.ir3dn4x.evilcrawler.Settings;
import com.ir3dn4x.evilcrawler.Trace;
import com.ir3dn4x.evilcrawler.Victims;
import com.ir3dn4x.evilcrawler.entity.CrawlerBrain;
import com.ir3dn4x.evilcrawler.entity.EvilCrawler;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The networking the Lua does with NW2 vars and net messages: replicated settings, the struggle bar,
 * view punches, the scent trail view, and the player's input while held or driving.
 */
public final class Net {
    private Net() {}

    static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(EvilCrawlerMod.ID, path);
    }

    /** What the client does with what arrives (set by the client setup). */
    public interface Client {
        void settings(Map<String, Double> values);

        void struggle(int holder, float free);

        void punch(float pitch, float yaw, float roll, boolean shake);

        void scent(List<TrailView> trails);
    }

    public static Client client;

    public record NodeView(double x, double y, double z, float nx, float ny, float nz, float strength, boolean fear, boolean head, boolean linked) {}

    public record TrailView(boolean npc, boolean followed, List<NodeView> nodes) {}

    // ---- server -> client ----
    public record SettingsMsg(Map<String, Double> values) implements CustomPacketPayload {
        public static final Type<SettingsMsg> TYPE = new Type<>(id("settings"));
        public static final StreamCodec<FriendlyByteBuf, SettingsMsg> CODEC = StreamCodec.of((buf, m) -> {
            buf.writeVarInt(m.values.size());
            m.values.forEach((k, v) -> {
                buf.writeUtf(k);
                buf.writeDouble(v);
            });
        }, buf -> {
            int n = buf.readVarInt();
            Map<String, Double> values = new LinkedHashMap<>();
            for (int i = 0; i < n; i++) values.put(buf.readUtf(), buf.readDouble());
            return new SettingsMsg(values);
        });

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record StruggleMsg(int holder, float free) implements CustomPacketPayload {
        public static final Type<StruggleMsg> TYPE = new Type<>(id("struggle"));
        public static final StreamCodec<FriendlyByteBuf, StruggleMsg> CODEC = StreamCodec.of((buf, m) -> {
            buf.writeInt(m.holder);
            buf.writeFloat(m.free);
        }, buf -> new StruggleMsg(buf.readInt(), buf.readFloat()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record PunchMsg(float pitch, float yaw, float roll, boolean shake) implements CustomPacketPayload {
        public static final Type<PunchMsg> TYPE = new Type<>(id("punch"));
        public static final StreamCodec<FriendlyByteBuf, PunchMsg> CODEC = StreamCodec.of((buf, m) -> {
            buf.writeFloat(m.pitch);
            buf.writeFloat(m.yaw);
            buf.writeFloat(m.roll);
            buf.writeBoolean(m.shake);
        }, buf -> new PunchMsg(buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readBoolean()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record ScentMsg(List<TrailView> trails) implements CustomPacketPayload {
        public static final Type<ScentMsg> TYPE = new Type<>(id("scent"));
        public static final StreamCodec<FriendlyByteBuf, ScentMsg> CODEC = StreamCodec.of((buf, m) -> {
            buf.writeVarInt(m.trails.size());
            for (TrailView t : m.trails) {
                buf.writeBoolean(t.npc());
                buf.writeBoolean(t.followed());
                buf.writeVarInt(t.nodes().size());
                for (NodeView n : t.nodes()) {
                    buf.writeDouble(n.x());
                    buf.writeDouble(n.y());
                    buf.writeDouble(n.z());
                    buf.writeByte((int) (n.nx() * 127));
                    buf.writeByte((int) (n.ny() * 127));
                    buf.writeByte((int) (n.nz() * 127));
                    buf.writeByte((int) M.clamp(n.strength() * 255, 0, 255));
                    buf.writeByte((n.fear() ? 1 : 0) | (n.head() ? 2 : 0) | (n.linked() ? 4 : 0));
                }
            }
        }, buf -> {
            int count = buf.readVarInt();
            List<TrailView> trails = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                boolean npc = buf.readBoolean(), followed = buf.readBoolean();
                int n = buf.readVarInt();
                List<NodeView> nodes = new ArrayList<>();
                for (int k = 0; k < n; k++) {
                    double x = buf.readDouble(), y = buf.readDouble(), z = buf.readDouble();
                    float nx = buf.readByte() / 127f, ny = buf.readByte() / 127f, nz = buf.readByte() / 127f;
                    float s = (buf.readByte() & 255) / 255f;
                    int flags = buf.readByte();
                    nodes.add(new NodeView(x, y, z, nx, ny, nz, s, (flags & 1) != 0, (flags & 2) != 0, (flags & 4) != 0));
                }
                trails.add(new TrailView(npc, followed, nodes));
            }
            return new ScentMsg(trails);
        });

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    // ---- client -> server ----
    public record PressMsg() implements CustomPacketPayload {
        public static final Type<PressMsg> TYPE = new Type<>(id("press"));
        public static final StreamCodec<FriendlyByteBuf, PressMsg> CODEC = StreamCodec.of((buf, m) -> {}, buf -> new PressMsg());

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record DriveMsg(float fwd, float side, float ax, float ay, float az, float ux, float uy, float uz, float rx, float ry, float rz,
                           int buttons) implements CustomPacketPayload {
        public static final Type<DriveMsg> TYPE = new Type<>(id("drive"));
        public static final StreamCodec<FriendlyByteBuf, DriveMsg> CODEC = StreamCodec.of((buf, m) -> {
            buf.writeFloat(m.fwd);
            buf.writeFloat(m.side);
            buf.writeFloat(m.ax);
            buf.writeFloat(m.ay);
            buf.writeFloat(m.az);
            buf.writeFloat(m.ux);
            buf.writeFloat(m.uy);
            buf.writeFloat(m.uz);
            buf.writeFloat(m.rx);
            buf.writeFloat(m.ry);
            buf.writeFloat(m.rz);
            buf.writeVarInt(m.buttons);
        }, buf -> new DriveMsg(buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat(),
            buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readVarInt()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static final int ATTACK = 1, JUMP = 2, SPRINT = 4, LET_GO = 8;

    public static void register(RegisterPayloadHandlersEvent e) {
        PayloadRegistrar r = e.registrar("1");
        r.playToClient(SettingsMsg.TYPE, SettingsMsg.CODEC, (m, ctx) -> ctx.enqueueWork(() -> {
            if (client != null) client.settings(m.values());
        }));
        r.playToClient(StruggleMsg.TYPE, StruggleMsg.CODEC, (m, ctx) -> ctx.enqueueWork(() -> {
            if (client != null) client.struggle(m.holder(), m.free());
        }));
        r.playToClient(PunchMsg.TYPE, PunchMsg.CODEC, (m, ctx) -> ctx.enqueueWork(() -> {
            if (client != null) client.punch(m.pitch(), m.yaw(), m.roll(), m.shake());
        }));
        r.playToClient(ScentMsg.TYPE, ScentMsg.CODEC, (m, ctx) -> ctx.enqueueWork(() -> {
            if (client != null) client.scent(m.trails());
        }));
        r.playToServer(PressMsg.TYPE, PressMsg.CODEC, (m, ctx) -> ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer p) {
                EvilCrawler holder = Victims.holder(p);
                if (holder != null) holder.struggled(p);
            }
        }));
        r.playToServer(DriveMsg.TYPE, DriveMsg.CODEC, (m, ctx) -> ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer p)) return;
            Marks.Mark mark = Marks.of(p);
            if (mark.inside == null || mark.inside.isRemoved()) return;
            if ((m.buttons() & LET_GO) != 0) {
                mark.inside.letOut(p);
                return;
            }
            CrawlerBrain.DriveInput in = new CrawlerBrain.DriveInput();
            in.fwd = m.fwd();
            in.side = m.side();
            in.aim = M.norm(new Vec3(m.ax(), m.ay(), m.az()));
            in.up = M.norm(new Vec3(m.ux(), m.uy(), m.uz()));
            in.right = M.norm(new Vec3(m.rx(), m.ry(), m.rz()));
            in.attack = (m.buttons() & ATTACK) != 0;
            in.jump = (m.buttons() & JUMP) != 0;
            in.sprint = (m.buttons() & SPRINT) != 0;
            mark.drive = in;
        }));
    }

    public static void sendSettings(ServerPlayer p) {
        PacketDistributor.sendToPlayer(p, new SettingsMsg(Settings.snapshot()));
    }

    public static void broadcastSettings() {
        MinecraftServer s = EvilCrawlerMod.server();
        if (s != null) PacketDistributor.sendToAllPlayers(new SettingsMsg(Settings.snapshot()));
    }

    public static void struggle(ServerPlayer p, int holder, float free) {
        PacketDistributor.sendToPlayer(p, new StruggleMsg(holder, free));
    }

    public static void punch(ServerPlayer p, float pitch, float yaw, float roll, boolean shake) {
        PacketDistributor.sendToPlayer(p, new PunchMsg(pitch, yaw, roll, shake));
    }

    // ---- ShowScent: the scent trails, drawn for everyone when show_scent is on ----
    static final double SHOW_INTERVAL = 0.5, SHOW_RANGE = 2500;
    static final int SHOW_MAX = 600;
    private static double nextShow;

    public static void showScent(MinecraftServer server, double now) {
        if (now < nextShow) return;
        nextShow = now + SHOW_INTERVAL;
        if (Settings.get("show_scent") == 0 && Settings.get("debug_scent") == 0) return;
        for (ServerLevel level : server.getAllLevels()) {
            if (level.players().isEmpty()) continue;
            Scent scent = Scent.of(level);
            Set<Scent.Node> heads = new HashSet<>();
            Set<Scent.Trail> followed = new HashSet<>();
            for (EvilCrawler c : EvilCrawler.all(level)) {
                Scent.Node node = c.followedNode();
                if (node != null && !node.dead) {
                    heads.add(node);
                    followed.add(node.trail);
                }
            }
            double r = SHOW_RANGE * M.U, r2 = r * r;
            for (ServerPlayer ply : level.players()) {
                Vec3 eye = ply.getEyePosition();
                int budget = SHOW_MAX;
                List<TrailView> out = new ArrayList<>();
                for (Scent.Trail trail : scent.trailList()) {
                    List<NodeView> near = new ArrayList<>();
                    Scent.Node last = null;
                    Scent.Node node = trail.first;
                    while (node != null && budget > 0) {
                        if (!node.dead && node.pos.distanceToSqr(eye) < r2) {
                            if (node.ground == null) {
                                Trace.Hit tr = Trace.line(level, node.pos.add(0, 8 * M.U, 0), node.pos.subtract(0, 72 * M.U, 0));
                                node.ground = tr.hit ? tr.pos : node.pos;
                                node.normal = tr.hit ? tr.normal : M.UP;
                            }
                            near.add(new NodeView(node.ground.x, node.ground.y, node.ground.z, (float) node.normal.x, (float) node.normal.y,
                                (float) node.normal.z, (float) Math.min(1, Scent.intensity(node, now)), node.fear, heads.contains(node),
                                last != null && node.prev == last));
                            last = node;
                            budget--;
                        }
                        node = node.next;
                    }
                    if (!near.isEmpty()) out.add(new TrailView(trail.first != null && trail.first.npc, followed.contains(trail), near));
                }
                PacketDistributor.sendToPlayer(ply, new ScentMsg(out));
            }
        }
    }
}
