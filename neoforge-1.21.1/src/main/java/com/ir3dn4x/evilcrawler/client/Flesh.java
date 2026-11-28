package com.ir3dn4x.evilcrawler.client;

import com.ir3dn4x.evilcrawler.EvilCrawlerMod;
import com.ir3dn4x.evilcrawler.M;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

/**
 * cl_flesh.lua: everything the crawler is made of is drawn as tubes - a Catmull-Rom curve through the
 * points, ringed with a radius and a colour that change along it, wrapped in the original's flesh
 * texture (four times along the length, once around).
 */
public final class Flesh {
    private Flesh() {}

    public static final ResourceLocation TEXTURE = ResourceLocation.fromNamespaceAndPath(EvilCrawlerMod.ID, "textures/entity/flesh.png");
    public static final RenderType TYPE = RenderType.entityCutoutNoCull(TEXTURE);

    public interface Radius<T> {
        double at(double f, T data);
    }

    /** Fills rgb (0..255 each, may go over) for a point f along the tube. */
    public interface Colour<T> {
        void at(double f, T data, double[] rgb);
    }

    private static final double[][] TRIG = new double[16][];

    private static double[] trig(int sides) {
        double[] t = TRIG[sides];
        if (t == null) {
            t = new double[(sides + 1) * 2];
            for (int k = 0; k <= sides; k++) {
                double a = k / (double) sides * Math.PI * 2;
                t[k * 2] = Math.cos(a);
                t[k * 2 + 1] = Math.sin(a);
            }
            TRIG[sides] = t;
        }
        return t;
    }

    private static double[] px = new double[512], py = new double[512], pz = new double[512], pf = new double[512];
    private static float[] vx = new float[4096], vy = new float[4096], vz = new float[4096], vnx = new float[4096], vny = new float[4096], vnz = new float[4096];
    private static int[] vc = new int[4096];
    private static final double[] RGB = new double[3];

    private static void grow(int rings, int verts) {
        if (rings > px.length) {
            px = new double[rings * 2];
            py = new double[rings * 2];
            pz = new double[rings * 2];
            pf = new double[rings * 2];
        }
        if (verts > vx.length) {
            int n = verts * 2;
            vx = new float[n];
            vy = new float[n];
            vz = new float[n];
            vnx = new float[n];
            vny = new float[n];
            vnz = new float[n];
            vc = new int[n];
        }
    }

    /**
     * Flesh.Tube(pts, sides, sub, radiusAt, colorAt, data). Points are world positions; origin is the
     * render origin they are drawn relative to. Radii are in Hammer units.
     */
    public static <T> void tube(VertexConsumer out, PoseStack.Pose pose, Vec3 origin, Vec3[] pts, int n, int sides, int sub,
                                Radius<T> radiusAt, Colour<T> colorAt, T data, int light) {
        if (n < 2) return;
        int maxRings = (n - 1) * sub + 1;
        grow(maxRings, maxRings * sides);

        int count = 0;
        for (int i = 0; i < n - 1; i++) {
            Vec3 p0 = pts[Math.max(i - 1, 0)], p1 = pts[i], p2 = pts[i + 1], p3 = pts[Math.min(i + 2, n - 1)];
            for (int s = 0; s < sub; s++) {
                double t = s / (double) sub;
                Vec3 p = M.catmullRom(p0, p1, p2, p3, t);
                px[count] = p.x - origin.x;
                py[count] = p.y - origin.y;
                pz[count] = p.z - origin.z;
                pf[count] = (i + t) / (n - 1);
                count++;
            }
        }
        px[count] = pts[n - 1].x - origin.x;
        py[count] = pts[n - 1].y - origin.y;
        pz[count] = pts[n - 1].z - origin.z;
        pf[count] = 1;
        count++;

        double[] tr = trig(sides);
        boolean haveN = false;
        double nx = 0, ny = 0, nz = 0;
        for (int j = 0; j < count; j++) {
            int a = Math.max(j - 1, 0), b = Math.min(j + 1, count - 1);
            double tx = px[b] - px[a], ty = py[b] - py[a], tz = pz[b] - pz[a];
            double tl = Math.sqrt(tx * tx + ty * ty + tz * tz);
            if (tl < 1e-9) {
                tx = 0;
                ty = 1;
                tz = 0;
                tl = 1;
            }
            tx /= tl;
            ty /= tl;
            tz /= tl;
            if (!haveN) {
                haveN = true;
                if (Math.abs(ty) < 0.9) {
                    nx = 0;
                    ny = 1;
                    nz = 0;
                } else {
                    nx = 1;
                    ny = 0;
                    nz = 0;
                }
            }
            double d = nx * tx + ny * ty + nz * tz;
            nx -= tx * d;
            ny -= ty * d;
            nz -= tz * d;
            double nl = Math.sqrt(nx * nx + ny * ny + nz * nz);
            if (nl < 1e-9) {
                if (Math.abs(ty) < 0.9) {
                    nx = -tz;
                    ny = 0;
                    nz = tx;
                } else {
                    nx = 0;
                    ny = -tz;
                    nz = ty;
                }
                nl = Math.sqrt(nx * nx + ny * ny + nz * nz);
            }
            nx /= nl;
            ny /= nl;
            nz /= nl;
            double bx = ty * nz - tz * ny, by = tz * nx - tx * nz, bz = tx * ny - ty * nx;

            double f = pf[j];
            double r = radiusAt.at(f, data) * M.U;
            colorAt.at(f, data, RGB);
            int col = 0xFF000000 | (clampByte(RGB[0]) << 16) | (clampByte(RGB[1]) << 8) | clampByte(RGB[2]);
            for (int k = 0; k < sides; k++) {
                double c = tr[k * 2], s = tr[k * 2 + 1];
                double dx = nx * c + bx * s, dy = ny * c + by * s, dz = nz * c + bz * s;
                int i = j * sides + k;
                vx[i] = (float) (px[j] + dx * r);
                vy[i] = (float) (py[j] + dy * r);
                vz[i] = (float) (pz[j] + dz * r);
                vnx[i] = (float) dx;
                vny[i] = (float) dy;
                vnz[i] = (float) dz;
                vc[i] = col;
            }
        }

        for (int j = 0; j < count - 1; j++) {
            float v0 = (float) (pf[j] * 4), v1 = (float) (pf[j + 1] * 4);
            for (int k = 0; k < sides; k++) {
                int k2 = (k + 1) % sides;
                float u0 = k / (float) sides, u1 = (k + 1) / (float) sides;
                vert(out, pose, j * sides + k, u0, v0, light);
                vert(out, pose, j * sides + k2, u1, v0, light);
                vert(out, pose, (j + 1) * sides + k2, u1, v1, light);
                vert(out, pose, (j + 1) * sides + k, u0, v1, light);
            }
        }
    }

    private static int clampByte(double v) {
        return v <= 0 ? 0 : v >= 255 ? 255 : (int) v;
    }

    private static void vert(VertexConsumer out, PoseStack.Pose pose, int i, float u, float v, int light) {
        int c = vc[i];
        out.addVertex(pose, vx[i], vy[i], vz[i])
            .setColor((c >> 16) & 255, (c >> 8) & 255, c & 255, 255)
            .setUv(u, v)
            .setOverlay(OverlayTexture.NO_OVERLAY)
            .setLight(light)
            .setNormal(pose, vnx[i], vny[i], vnz[i]);
    }
}
