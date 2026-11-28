package com.ir3dn4x.evilcrawler.client;

import com.ir3dn4x.evilcrawler.M;
import com.ir3dn4x.evilcrawler.entity.CrawlerEgg;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

/**
 * The egg: the Garry's Mod one is the HL2 watermelon scaled up and tinted (Valve's model, which can't
 * ship here), so this draws an ellipsoid the same size (31 x 36 x 31 units) in the crawler's own
 * flesh, tinted the fixed egg colour (180, 35, 30), lying flat on the face it was laid on.
 */
public final class EggRenderer extends EntityRenderer<CrawlerEgg> {
    static final int[] EGG_COLOR = { 180, 35, 30 };
    static final int RINGS = 10, SEGMENTS = 14;

    public EggRenderer(EntityRendererProvider.Context ctx) {
        super(ctx);
        this.shadowRadius = 0.35f;
    }

    @Override
    public ResourceLocation getTextureLocation(CrawlerEgg e) {
        return Flesh.TEXTURE;
    }

    @Override
    public void render(CrawlerEgg egg, float yaw, float partial, PoseStack ps, MultiBufferSource buffers, int light) {
        Vec3 n = egg.glued() ? egg.laidNormal() : M.UP;
        Vec3 l = egg.longAxis();
        l = M.norm(l.subtract(n.scale(l.dot(n))));
        if (l.lengthSqr() < 0.5) l = M.anyRight(n);
        Vec3 w = n.cross(l);
        if (!egg.glued()) {
            double roll = egg.roll();
            Vec3 n2 = M.rotate(n, l, roll), w2 = M.rotate(w, l, roll);
            n = n2;
            w = w2;
        }
        double ax = CrawlerEgg.HALF_Y * M.U, an = CrawlerEgg.HALF_Z * M.U, aw = CrawlerEgg.HALF_X * M.U;
        float cy = egg.getBbHeight() / 2;
        VertexConsumer vc = buffers.getBuffer(Flesh.TYPE);
        PoseStack.Pose pose = ps.last();
        double hatch = egg.hatchIn();
        double throb = hatch < 10 ? 1 + 0.04 * Math.sin((egg.tickCount + partial) * (0.4 + (10 - hatch) * 0.08)) : 1;
        for (int i = 0; i < RINGS; i++) {
            double t0 = Math.PI * i / RINGS, t1 = Math.PI * (i + 1) / RINGS;
            for (int j = 0; j < SEGMENTS; j++) {
                double p0 = 2 * Math.PI * j / SEGMENTS, p1 = 2 * Math.PI * (j + 1) / SEGMENTS;
                vert(vc, pose, l, n, w, ax, an, aw, cy, t0, p0, i, j, light, throb);
                vert(vc, pose, l, n, w, ax, an, aw, cy, t0, p1, i, j + 1, light, throb);
                vert(vc, pose, l, n, w, ax, an, aw, cy, t1, p1, i + 1, j + 1, light, throb);
                vert(vc, pose, l, n, w, ax, an, aw, cy, t1, p0, i + 1, j, light, throb);
            }
        }
        super.render(egg, yaw, partial, ps, buffers, light);
    }

    static void vert(VertexConsumer vc, PoseStack.Pose pose, Vec3 l, Vec3 n, Vec3 w, double ax, double an, double aw, float cy,
                     double theta, double phi, int i, int j, int light, double throb) {
        double cl = Math.cos(theta), st = Math.sin(theta);
        double cn = st * Math.cos(phi), cw = st * Math.sin(phi);
        Vec3 p = l.scale(cl * ax * throb).add(n.scale(cn * an * throb)).add(w.scale(cw * aw * throb));
        Vec3 normal = M.norm(l.scale(cl / ax).add(n.scale(cn / an)).add(w.scale(cw / aw)));
        double shade = 0.85 + 0.3 * Math.max(0, cn);
        vc.addVertex(pose, (float) p.x, (float) (p.y + cy), (float) p.z)
            .setColor((int) Math.min(255, EGG_COLOR[0] * 1.35 * shade), (int) Math.min(255, EGG_COLOR[1] * 1.6 * shade), (int) Math.min(255, EGG_COLOR[2] * 1.6 * shade), 255)
            .setUv(j / (float) SEGMENTS, i / (float) RINGS * 2)
            .setOverlay(OverlayTexture.NO_OVERLAY)
            .setLight(light)
            .setNormal(pose, (float) normal.x, (float) normal.y, (float) normal.z);
    }
}
