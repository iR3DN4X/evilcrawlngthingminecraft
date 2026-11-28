package com.ir3dn4x.evilcrawler.client;

import com.ir3dn4x.evilcrawler.M;
import com.ir3dn4x.evilcrawler.entity.Corpse;
import com.mojang.authlib.GameProfile;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * Draws a body: the victim's own model (any mob, or the player with their skin), hanging from what the
 * crawler holds it by or lying where it fell, kicking while there's fight left in it, darkening as it
 * is drained and shrinking away as its parts are eaten.
 */
public final class CorpseRenderer extends EntityRenderer<Corpse> {
    public CorpseRenderer(EntityRendererProvider.Context ctx) {
        super(ctx);
        this.shadowRadius = 0.3f;
    }

    @Override
    public ResourceLocation getTextureLocation(Corpse e) {
        return Flesh.TEXTURE;
    }

    static final class Look {
        Entity dummy;
        String kind;
        CompoundTag tag;
        Vec3 axis;
    }

    private final Map<Corpse, Look> looks = new WeakHashMap<>();

    Look look(Corpse c) {
        Look l = looks.get(c);
        CompoundTag tag = c.look();
        if (l != null && c.kind().equals(l.kind) && tag.equals(l.tag)) return l;
        l = new Look();
        l.kind = c.kind();
        l.tag = tag.copy();
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) return l;
        try {
            if ("minecraft:player".equals(l.kind)) {
                UUID id = tag.hasUUID("PlayerId") ? tag.getUUID("PlayerId") : UUID.randomUUID();
                String name = tag.getString("PlayerName");
                l.dummy = new RemotePlayer(level, new GameProfile(id, name.isEmpty() ? "?" : name));
            } else {
                EntityType<?> t = EntityType.byString(l.kind).orElse(null);
                if (t != null) {
                    Entity e = t.create(level);
                    if (e != null) {
                        try {
                            e.load(tag);
                        } catch (RuntimeException ignored) {
                        }
                        l.dummy = e;
                    }
                }
            }
        } catch (RuntimeException ex) {
            l.dummy = null;
        }
        looks.put(c, l);
        return l;
    }

    @Override
    public void render(Corpse c, float yaw, float partial, PoseStack ps, MultiBufferSource buffers, int light) {
        Look l = look(c);
        if (l.dummy == null) return;
        Entity dummy = l.dummy;
        Vec3 dims = c.victimDims();
        double h = Math.max(0.3, dims.y);

        Vec3 want = c.axis();
        l.axis = l.axis == null ? want : M.norm(M.lerp(Math.min(1, Minecraft.getInstance().getTimer().getRealtimeDeltaTicks() * 0.4 + 0.05), l.axis, want));
        Vec3 axis = l.axis;
        int eaten = Integer.bitCount(c.eatenMask() & 63);
        double scale = c.isHumanoid() ? 1 - 0.75 * eaten / 6.0 : 1 - 0.75 * (eaten > 0 ? 1 : 0);
        if (c.whole()) scale = Math.max(0.05, scale);

        ps.pushPose();
        ps.translate(0, 0.15, 0);
        Quaternionf q = new Quaternionf().rotationTo(new Vector3f(0, 1, 0), new Vector3f((float) axis.x, (float) axis.y, (float) axis.z));
        ps.mulPose(q);
        // a body lying down lies on its back
        ps.mulPose(new Quaternionf().rotationY((float) Math.PI));
        float th = c.thrashLevel();
        double t = (c.tickCount + partial) / 20.0;
        if (th > 0) {
            ps.mulPose(new Quaternionf().rotationXYZ((float) (Math.sin(t * 31) * 0.25 * th), (float) (Math.sin(t * 23) * 0.3 * th), (float) (Math.sin(t * 27) * 0.25 * th)));
        }
        // the middle of the model on the body's middle, as the server places its bones
        float s = (float) scale;
        ps.scale(s, s, s);
        ps.translate(0, -h * 0.5, 0);

        dummy.setYRot(0);
        dummy.setXRot(0);
        dummy.tickCount = c.tickCount;
        if (dummy instanceof LivingEntity le) {
            le.yBodyRot = le.yBodyRotO = 0;
            le.yHeadRot = le.yHeadRotO = 0;
            le.walkAnimation.update(th * 1.6f, 0.5f);
            le.hurtTime = 0;
            le.deathTime = 0;
        }
        dummy.setRemainingFireTicks(c.isOnFire() ? 20 : 0);

        int tint = c.tint();
        @SuppressWarnings("unchecked")
        EntityRenderer<Entity> r = (EntityRenderer<Entity>) Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(dummy);
        MultiBufferSource tinted = tint == 0xFFFFFF ? buffers : new Tinted(buffers, (tint >> 16) & 255, (tint >> 8) & 255, tint & 255);
        try {
            r.render(dummy, 0, partial, ps, tinted, light);
        } catch (RuntimeException ignored) {
            // a mod's renderer that can't draw a stand-in: skip it rather than crash
        }
        ps.popPose();
        super.render(c, yaw, partial, ps, buffers, light);
    }

    @Override
    protected boolean shouldShowName(Corpse c) {
        return false;
    }

    /** Multiplies every vertex colour: the body going pale and red as it's drained (rag:SetColor). */
    record Tinted(MultiBufferSource inner, int r, int g, int b) implements MultiBufferSource {
        @Override
        public VertexConsumer getBuffer(RenderType type) {
            return new Tint(inner.getBuffer(type), r, g, b);
        }
    }

    record Tint(VertexConsumer inner, int r, int g, int b) implements VertexConsumer {
        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            inner.addVertex(x, y, z);
            return this;
        }

        @Override
        public VertexConsumer setColor(int cr, int cg, int cb, int ca) {
            inner.setColor(cr * r / 255, cg * g / 255, cb * b / 255, ca);
            return this;
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            inner.setUv(u, v);
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            inner.setUv1(u, v);
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            inner.setUv2(u, v);
            return this;
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            inner.setNormal(x, y, z);
            return this;
        }
    }
}
