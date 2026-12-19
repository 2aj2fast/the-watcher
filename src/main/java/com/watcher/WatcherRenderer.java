package com.watcher;

import com.mojang.blaze3d.systems.RenderSystem;
import java.util.Random;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.ShaderProgramKeys;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.client.render.BufferRenderer;
import net.minecraft.client.render.Tessellator;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;

/**
 * Draws (1) blood pools and [REDACTED] bars on corpses, depth-tested like normal world objects, and
 * (2) the Watcher + hallucinated figures with the depth test OFF so they show through blocks.
 * The figure is built from tapered limb segments (jointed arms/legs, long fingers, hanging jaw) = a tall, janky human silhouette.
 */
public final class WatcherRenderer {
    private WatcherRenderer() {}

    // 5x7 glyphs for "[REDACTED]"
    private static final String[][] GLYPH = {
        {"###", "#..", "#..", "#..", "#..", "#..", "###"},                                   // [
        {"####.", "#...#", "#...#", "####.", "#.#..", "#..#.", "#...#"},                     // R
        {"#####", "#....", "#....", "####.", "#....", "#....", "#####"},                     // E
        {"####.", "#...#", "#...#", "#...#", "#...#", "#...#", "####."},                     // D
        {".###.", "#...#", "#...#", "#####", "#...#", "#...#", "#...#"},                     // A
        {".####", "#....", "#....", "#....", "#....", "#....", ".####"},                     // C
        {"#####", "..#..", "..#..", "..#..", "..#..", "..#..", "..#.."},                     // T
        {"###", "..#", "..#", "..#", "..#", "..#", "###"}                                    // ]
    };
    private static final int[] WORD = {0, 1, 2, 3, 4, 5, 6, 2, 3, 7};

    public static void render(WorldRenderContext ctx) {
        MatrixStack ms = ctx.matrixStack();
        if (ms == null) return;
        Vec3d cam = ctx.camera().getPos();
        float td = MinecraftClient.getInstance().getRenderTickCounter().getTickDelta(false);
        long now = System.currentTimeMillis();

        // ---------- corpses: blood + redaction (normal depth test)
        if (!Corpses.dead.isEmpty() || !Corpses.live.isEmpty()) {
            BufferBuilder b = Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_COLOR);
            Matrix4f m = ms.peek().getPositionMatrix();
            int count = 0;
            for (Corpses.Mark k : Corpses.dead) {
                Vec3d rel = k.pos.subtract(cam);
                if (rel.lengthSquared() > 64 * 64) continue;
                blood(b, m, rel, k);
                bar(b, m, rel, k, rel.lengthSquared() < 28 * 28);
                count++;
            }
            for (Corpses.Mark k : Corpses.live) {
                Vec3d rel = k.pos.subtract(cam);
                bar(b, m, rel, k, true);
                count++;
            }
            if (count > 0) {
                RenderSystem.setShader(ShaderProgramKeys.POSITION_COLOR);
                RenderSystem.enableDepthTest();
                RenderSystem.disableCull();
                RenderSystem.enableBlend();
                RenderSystem.defaultBlendFunc();
                BufferRenderer.drawWithGlobalProgram(b.end());
                RenderSystem.enableCull();
                RenderSystem.disableBlend();
            }
        }

        // ---------- the Watcher and the hallucinated figures (no depth test)
        Watcher k = Haunt.watcher;
        if (k == null && Haunt.ghosts.isEmpty()) return;
        BufferBuilder b = Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_COLOR);
        int count = 0;
        if (k != null && k.alpha > 0.01f) {
            Vec3d pos = k.prev.lerp(k.pos, td);
            double inten = (k.mode == Watcher.CHARGE || k.mode == Watcher.HOVER)
                ? 1.0
                : Math.min(1.0, 0.15 + Haunt.trauma / 100.0 * 0.6 + Math.max(0, 1 - Haunt.wDist / 30.0) * 0.4);
            figure(b, ms, pos.subtract(cam), k.yaw, 1.0f, k.alpha, inten, now, 0, k);
            count++;
        }
        int i = 1;
        for (Haunt.Ghost g : Haunt.ghosts) {
            float a = Math.min(1f, Math.min(g.age / 5f, Math.max(0, g.life) / 5f));
            figure(b, ms, g.pos.subtract(cam), g.yaw, 0.95f, a, 0.8, now, i * 7, null);
            i++;
            count++;
        }
        if (count == 0) return;
        RenderSystem.setShader(ShaderProgramKeys.POSITION_COLOR);
        RenderSystem.disableDepthTest();
        RenderSystem.disableCull();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        BufferRenderer.drawWithGlobalProgram(b.end());
        RenderSystem.enableDepthTest();
        RenderSystem.enableCull();
        RenderSystem.disableBlend();
    }

    // ================================================================ corpses

    private static void blood(BufferBuilder b, Matrix4f m, Vec3d rel, Corpses.Mark k) {
        Random r = new Random(k.seed);
        float y = (float) rel.y + 0.03f;
        float size = Math.max(0.5f, Math.max(k.w, k.h * 0.6f));
        int n = 9 + r.nextInt(6);
        for (int i = 0; i < n; i++) {
            double a = r.nextDouble() * Math.PI * 2, d = r.nextDouble() * size * 0.9;
            float cx = (float) (rel.x + Math.cos(a) * d), cz = (float) (rel.z + Math.sin(a) * d);
            float s = 0.08f + r.nextFloat() * 0.3f * size;
            int red = 85 + r.nextInt(45);
            flat(b, m, cx - s, y, cz - s * (0.6f + r.nextFloat() * 0.8f), cx + s, cz + s * (0.6f + r.nextFloat() * 0.8f), red, 0, 0, 225);
        }
        // a smear dragged away from the body
        double a = r.nextDouble() * Math.PI * 2;
        float len = 0.6f + r.nextFloat() * 1.4f * size;
        for (int i = 0; i < 6; i++) {
            float t = i / 6f;
            float cx = (float) (rel.x + Math.cos(a) * len * t), cz = (float) (rel.z + Math.sin(a) * len * t);
            float s = 0.12f * (1f - t * 0.7f);
            flat(b, m, cx - s, y + 0.001f, cz - s, cx + s, cz + s, 95, 0, 0, 215);
        }
    }

    private static void flat(BufferBuilder b, Matrix4f m, float x0, float y, float z0, float x1, float z1, int r, int g, int bl, int a) {
        v(b, m, x0, y, z0, r, g, bl, a);
        v(b, m, x1, y, z0, r, g, bl, a);
        v(b, m, x1, y, z1, r, g, bl, a);
        v(b, m, x0, y, z1, r, g, bl, a);
    }

    /** A black bar that always faces you, with [REDACTED] on it. */
    private static void bar(BufferBuilder b, Matrix4f m, Vec3d rel, Corpses.Mark k, boolean text) {
        double ang = Math.atan2(-rel.x, -rel.z);                 // direction from corpse to camera
        float nx = (float) Math.sin(ang), nz = (float) Math.cos(ang);
        float rx = nz, rz = -nx;                                  // "right" vector, perpendicular
        float hw = Math.max(0.55f, Math.max(k.w, k.h * 0.7f) * 0.6f + 0.15f);
        float hh = Math.max(0.35f, Math.min(k.h, 1.3f) * 0.5f + 0.1f);
        float cx = (float) rel.x, cy = (float) rel.y + hh, cz = (float) rel.z;
        quad(b, m, cx, cy, cz, rx, rz, hw, hh, 0f, 0f, 0f, 0, 0, 0, 255);
        if (!text) return;
        // text: 55 x 7 pixel grid
        float px = (hw * 1.7f) / 55f;
        float ox = -hw * 0.85f, oy = px * 3.5f;
        float off = 0.02f;
        float x = 0;
        for (int gi : WORD) {
            String[] gl = GLYPH[gi];
            int gw = gl[0].length();
            for (int row = 0; row < 7; row++)
                for (int col = 0; col < gw; col++)
                    if (gl[row].charAt(col) == '#') {
                        float lx = ox + (x + col) * px + px * 0.5f, ly = oy - row * px - px * 0.5f;
                        quad(b, m, cx + rx * lx + nx * off, cy + ly, cz + rz * lx + nz * off, rx, rz, px * 0.5f, px * 0.5f, 0f, 0f, 0f, 235, 235, 235, 255);
                    }
            x += gw + 1;
        }
    }

    private static void quad(BufferBuilder b, Matrix4f m, float cx, float cy, float cz, float rx, float rz, float hw, float hh,
                             float unused1, float unused2, float unused3, int r, int g, int bl, int a) {
        v(b, m, cx - rx * hw, cy - hh, cz - rz * hw, r, g, bl, a);
        v(b, m, cx + rx * hw, cy - hh, cz + rz * hw, r, g, bl, a);
        v(b, m, cx + rx * hw, cy + hh, cz + rz * hw, r, g, bl, a);
        v(b, m, cx - rx * hw, cy + hh, cz - rz * hw, r, g, bl, a);
    }

    // ================================================================ the figure

    private static void figure(BufferBuilder b, MatrixStack ms, Vec3d rel, double yaw, float scale, float alpha,
                               double inten, long now, int seed, Watcher k) {
        if (alpha <= 0.01f) return;
        int pose = k != null ? k.pose : Math.abs(seed / 7) % 5;
        boolean still = k != null && k.still;
        boolean glitch = k != null && k.glitch > 0;
        float gYaw = k != null ? (float) k.glitchYaw : 90f;
        float stretch = still ? 1f : 1f + (float) (0.08 * inten * Math.sin(now / 1000.0 * 9 + seed));
        float t = now / 1000f;
        for (int layer = 0; layer < 2; layer++) {
            float grow = layer == 0 ? 0.04f : 0f;                        // layer 0 = faint rim, so it shows against dark
            int r = layer == 0 ? 70 : 0, g = layer == 0 ? 70 : 0, bl = layer == 0 ? 90 : 0;
            int a = (int) (255 * alpha * (layer == 0 ? 0.5f : 1f));
            Random rc = new Random(now / 400 + seed * 13L);              // slow pose drift
            Random rf = new Random(now / 60 + seed * 7L);                // fast shiver (stop-motion)
            ms.push();
            ms.translate(rel.x, rel.y, rel.z);
            ms.multiply(RotationAxis.POSITIVE_Y.rotationDegrees((float) -yaw));
            ms.scale(scale, scale * stretch, scale);
            Matrix4f m = ms.peek().getPositionMatrix();
            skeleton(b, m, pose, rc, rf, (float) inten, still, glitch, gYaw, grow, r, g, bl, a, t);
            ms.pop();
        }
    }

    private static float jit(Random r, float amp) { return (r.nextFloat() - 0.5f) * 2f * amp; }
    private static float[] pt(float x, float y, float z) { return new float[]{x, y, z}; }
    private static float[] dir(float th, float ph) {
        float c = (float) Math.cos(th);
        return new float[]{c * (float) Math.sin(ph), -c * (float) Math.cos(ph), -(float) Math.sin(th)};
    }
    private static float[] add(float[] a, float[] d, float k) { return new float[]{a[0] + d[0] * k, a[1] + d[1] * k, a[2] + d[2] * k}; }
    private static float[] rx(float[] d, float L) {
        float c = (float) Math.cos(L), s = (float) Math.sin(L);
        return new float[]{d[0], d[1] * c - d[2] * s, d[1] * s + d[2] * c};
    }
    private static float[] up(float x, float y, float z, float L, float hipY) {
        float c = (float) Math.cos(L), s = (float) Math.sin(L), dy = y - hipY;
        return new float[]{x, hipY + dy * c - z * s, dy * s + z * c};
    }

    private static void skeleton(BufferBuilder b, Matrix4f m, int pose, Random rc, Random rf, float inten, boolean still,
                                 boolean glitch, float gYaw, float grow, int r, int g, int bl, int a, float t) {
        float ac = still ? 0.03f : 0.30f * inten + 0.04f;
        float af = still ? 0f : 0.07f * inten + 0.01f;
        float lean = 0.10f, headRoll = 0.25f, jaw = 0.35f, aTh = 0.05f, aPh = 0.12f, aEl = 0.2f, lTh = 0f, lPh = 0.05f, kn = 0.05f;
        switch (pose) {
            case 1: lean = 0.9f; aTh = -0.45f; aPh = 0.1f; aEl = 0.5f; lTh = -0.55f; kn = 1.1f; headRoll = -0.4f; jaw = 0.6f; break;   // hunched
            case 2: aTh = -1.5f; aPh = 0.18f; aEl = 0.1f; jaw = 0.85f; headRoll = 0f; break;                                          // reaching
            case 3: headRoll = 1.45f; aEl = 0.45f; lean = -0.05f; jaw = 0.5f; break;                                                  // head on shoulder
            case 4: aPh = 1.5f; aEl = 0.05f; lPh = 0.18f; jaw = 0.95f; headRoll = -0.1f; break;                                       // arms spread
            default:
        }
        if (glitch) { headRoll = gYaw > 0 ? 1.5f : -1.5f; jaw = 1f; aPh = 1.2f; }
        jaw += (float) Math.sin(t * 3) * 0.05f;

        final float hipY = 1.25f;
        float L = lean + jit(rc, ac * 0.3f) + jit(rf, af);

        // torso, shoulders, pelvis
        seg(b, m, up(0, 1.25f, 0, L, hipY), up(0, 1.62f, 0, L, hipY), 0.15f + grow, 0.17f + grow, 0.55f, r, g, bl, a);
        seg(b, m, up(0, 1.62f, 0, L, hipY), up(0, 1.95f, 0, L, hipY), 0.17f + grow, 0.20f + grow, 0.5f, r, g, bl, a);
        seg(b, m, up(-0.32f, 1.93f, 0, L, hipY), up(0.32f, 1.93f, 0, L, hipY), 0.055f + grow, 0.055f + grow, 1f, r, g, bl, a);
        seg(b, m, pt(-0.13f, 1.28f, 0), pt(0.13f, 1.28f, 0), 0.09f + grow, 0.09f + grow, 1f, r, g, bl, a);

        // thin, over-long neck; tilted skull; hanging jaw
        float[] n0 = up(0, 1.95f, 0, L, hipY), n1 = up(0, 2.30f, 0.04f, L, hipY);
        seg(b, m, n0, n1, 0.05f + grow, 0.045f + grow, 1f, r, g, bl, a);
        float hr = headRoll + jit(rc, ac * 0.6f) + jit(rf, af * 1.5f);
        float[] ax = rx(new float[]{(float) Math.sin(hr), (float) Math.cos(hr), 0.06f}, L);
        seg(b, m, n1, add(n1, ax, 0.48f), 0.105f + grow, 0.08f + grow, 0.9f, r, g, bl, a);
        float jo = jaw + jit(rf, af * 2f);
        float[] j0 = add(n1, ax, 0.05f);
        float[] jd = rx(new float[]{-(float) Math.sin(hr), -(float) Math.cos(hr) * (float) Math.cos(jo), (float) Math.sin(jo) * 0.6f + 0.05f}, L);
        seg(b, m, j0, add(j0, jd, 0.27f), 0.075f + grow, 0.045f + grow, 0.8f, r, g, bl, a);

        // arms: long, jointed, with clawed fingers
        for (int side = -1; side <= 1; side += 2) {
            float ph = side * (aPh + jit(rc, ac * 0.5f) + jit(rf, af));
            float th = aTh + jit(rc, ac) + jit(rf, af);
            float el = aEl + jit(rc, ac * 0.8f) + jit(rf, af * 1.5f);
            float[] s0 = up(side * 0.30f, 1.92f, 0, L, hipY);
            float[] d1 = rx(dir(th, ph), L);
            float[] e0 = add(s0, d1, 0.68f);
            float[] d2 = rx(dir(th - el, ph), L);
            float[] w0 = add(e0, d2, 0.80f);
            seg(b, m, s0, e0, 0.050f + grow, 0.038f + grow, 1f, r, g, bl, a);
            seg(b, m, e0, w0, 0.038f + grow, 0.028f + grow, 1f, r, g, bl, a);
            float[] p1 = add(w0, d2, 0.12f);
            seg(b, m, w0, p1, 0.032f + grow, 0.03f + grow, 0.4f, r, g, bl, a);
            for (int i = 0; i < 4; i++) {
                float spread = (i - 1.5f) * 0.13f;
                float fth = th - el - (0.2f + Math.abs(jit(rc, 0.5f))) - jit(rf, af * 2f);
                float[] fd = rx(dir(fth, ph + spread), L);
                seg(b, m, p1, add(p1, fd, 0.30f), 0.014f + grow, 0.005f + grow, 1f, r, g, bl, a);
            }
        }

        // legs: thigh, shin, foot
        for (int side = -1; side <= 1; side += 2) {
            float ph = side * (lPh + jit(rc, ac * 0.2f));
            float th = lTh + jit(rc, ac * 0.4f) + jit(rf, af * 0.5f);
            float bend = kn + jit(rc, ac * 0.4f);
            float[] h0 = pt(side * 0.13f, 1.25f, 0);
            float[] k0 = add(h0, dir(th, ph), 0.62f);
            float[] a0 = add(k0, dir(th + bend, ph * 0.5f), 0.64f);
            seg(b, m, h0, k0, 0.075f + grow, 0.052f + grow, 1f, r, g, bl, a);
            seg(b, m, k0, a0, 0.052f + grow, 0.034f + grow, 1f, r, g, bl, a);
            seg(b, m, a0, new float[]{a0[0], Math.max(0.02f, a0[1] - 0.05f), a0[2] + 0.25f}, 0.04f + grow, 0.03f + grow, 0.5f, r, g, bl, a);
        }
    }

    /** A tapered box from point A to point C (width wa -> wc, depth = width * dep). */
    private static void seg(BufferBuilder b, Matrix4f m, float[] a, float[] c, float wa, float wc, float dep, int r, int g, int bl, int al) {
        float dx = c[0] - a[0], dy = c[1] - a[1], dz = c[2] - a[2];
        float len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (len < 1e-4f) return;
        dx /= len; dy /= len; dz /= len;
        float ux = 0, uy = 0, uz = 1;
        if (Math.abs(dz) > 0.9f) { ux = 1; uz = 0; }
        float sx = dy * uz - dz * uy, sy = dz * ux - dx * uz, sz = dx * uy - dy * ux;
        float sl = (float) Math.sqrt(sx * sx + sy * sy + sz * sz);
        sx /= sl; sy /= sl; sz /= sl;
        float fx = sy * dz - sz * dy, fy = sz * dx - sx * dz, fz = sx * dy - sy * dx;
        float[][] A = corners(a, sx, sy, sz, fx, fy, fz, wa, wa * dep);
        float[][] C = corners(c, sx, sy, sz, fx, fy, fz, wc, wc * dep);
        for (int i = 0; i < 4; i++) {
            int j = (i + 1) & 3;
            v(b, m, A[i][0], A[i][1], A[i][2], r, g, bl, al);
            v(b, m, A[j][0], A[j][1], A[j][2], r, g, bl, al);
            v(b, m, C[j][0], C[j][1], C[j][2], r, g, bl, al);
            v(b, m, C[i][0], C[i][1], C[i][2], r, g, bl, al);
        }
        for (int i = 0; i < 4; i++) v(b, m, A[i][0], A[i][1], A[i][2], r, g, bl, al);
        for (int i = 0; i < 4; i++) v(b, m, C[i][0], C[i][1], C[i][2], r, g, bl, al);
    }

    private static float[][] corners(float[] p, float sx, float sy, float sz, float fx, float fy, float fz, float w, float d) {
        float[][] o = new float[4][3];
        float[] ss = {1, -1, -1, 1}, ff = {1, 1, -1, -1};
        for (int i = 0; i < 4; i++) {
            o[i][0] = p[0] + sx * w * ss[i] + fx * d * ff[i];
            o[i][1] = p[1] + sy * w * ss[i] + fy * d * ff[i];
            o[i][2] = p[2] + sz * w * ss[i] + fz * d * ff[i];
        }
        return o;
    }

    private static void v(BufferBuilder b, Matrix4f m, float x, float y, float z, int r, int g, int bl, int a) {
        b.vertex(m, x, y, z).color(r, g, bl, a);
    }
}
