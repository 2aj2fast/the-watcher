package com.watcher;

import com.mojang.blaze3d.systems.RenderSystem;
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
 * Draws the Watcher (and the hallucinated figures) as real objects in the world, but with the depth test
 * switched off, so they show through blocks like a piece of the UI. They are still placed in world space:
 * they shrink with distance and stay where they are when you look away.
 */
public final class WatcherRenderer {
    private WatcherRenderer() {}

    public static void render(WorldRenderContext ctx) {
        Haunt.Watcher k = Haunt.watcher;
        if (k == null && Haunt.ghosts.isEmpty()) return;
        MatrixStack ms = ctx.matrixStack();
        if (ms == null) return;
        Vec3d cam = ctx.camera().getPos();
        float td = MinecraftClient.getInstance().getRenderTickCounter().getTickDelta(false);
        long now = System.currentTimeMillis();

        BufferBuilder b = Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_COLOR);
        int count = 0;

        if (k != null && k.alpha > 0.01f) {
            Vec3d pos = k.prev.lerp(k.pos, td);
            double inten = (k.mode == Haunt.Watcher.CHARGE || k.mode == Haunt.Watcher.HOVER)
                ? 1.0
                : Math.min(1.0, 0.15 + Haunt.trauma / 100.0 * 0.6 + Math.max(0, 1 - Haunt.wDist / 30.0) * 0.4);
            figure(b, ms, pos.subtract(cam), k.yaw, 1.15f, k.alpha, inten, now, 0, k);
            count++;
        }
        int i = 1;
        for (Haunt.Ghost g : Haunt.ghosts) {
            float a = Math.min(1f, Math.min(g.age / 5f, Math.max(0, g.life) / 5f));
            figure(b, ms, g.pos.subtract(cam), g.yaw, 1.05f, a, 0.8, now, i * 7, null);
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

    private static void figure(BufferBuilder b, MatrixStack ms, Vec3d rel, double yaw, float scale, float alpha,
                               double inten, long now, int seed, Haunt.Watcher k) {
        if (alpha <= 0.01f) return;
        long frame = now / 55;                       // ~18 twitches per second
        float j = (float) (0.003 + 0.05 * inten);    // how hard it shivers
        float t = now / 1000f;
        float sway = (float) Math.sin(t * 1.7 + seed) * 2.5f;
        float stretch = 1f + (float) (0.12 * inten * Math.sin(t * 9 + seed));
        boolean glitch = k != null && k.glitch > 0;
        float headYaw = glitch ? (float) k.glitchYaw : 0f;
        float arms = glitch ? 38f : 4f;

        for (int layer = 0; layer < 2; layer++) {
            float grow = layer == 0 ? 0.045f : 0f;                       // layer 0 = faint rim so it shows up in the dark
            int r = layer == 0 ? 70 : 0, g = layer == 0 ? 70 : 0, bl = layer == 0 ? 90 : 0;
            int a = (int) (255 * alpha * (layer == 0 ? 0.5f : 1f));
            java.util.Random rr = new java.util.Random(frame * 31L + seed);

            ms.push();
            ms.translate(rel.x, rel.y, rel.z);
            ms.multiply(RotationAxis.POSITIVE_Y.rotationDegrees((float) -yaw));
            ms.scale(scale, scale * stretch, scale);

            part(b, ms, -0.15f, 0.46f, 0f, 0.20f, 0.92f, 0.20f, 0, 0, 0, grow, r, g, bl, a, rr, j * 0.6f);              // legs
            part(b, ms, 0.15f, 0.46f, 0f, 0.20f, 0.92f, 0.20f, 0, 0, 0, grow, r, g, bl, a, rr, j * 0.6f);
            part(b, ms, 0f, 1.28f, 0.02f, 0.58f, 0.72f, 0.28f, 10 + sway, 0, 0, grow, r, g, bl, a, rr, j);                // torso
            part(b, ms, -0.40f, 1.05f, 0.05f, 0.14f, 1.0f, 0.14f, -6 + sway, 0, arms, grow, r, g, bl, a, rr, j * 1.4f);  // long arms
            part(b, ms, 0.40f, 1.05f, 0.05f, 0.14f, 1.0f, 0.14f, -6 - sway, 0, -arms, grow, r, g, bl, a, rr, j * 1.4f);
            part(b, ms, 0f, 1.70f, 0.08f, 0.14f, 0.14f, 0.14f, 0, 0, 0, grow, r, g, bl, a, rr, j);                        // neck
            part(b, ms, 0f, 1.93f, 0.12f, 0.30f, 0.42f, 0.32f, 12, headYaw, 10 * (float) Math.sin(t * 0.8 + seed), grow, r, g, bl, a, rr, j * 1.6f); // faceless head

            ms.pop();
        }
    }

    private static void part(BufferBuilder b, MatrixStack ms, float cx, float cy, float cz, float w, float h, float d,
                             float rx, float ry, float rz, float grow, int r, int g, int bl, int a,
                             java.util.Random rr, float j) {
        ms.push();
        ms.translate(cx + (rr.nextFloat() - .5f) * 2 * j, cy + (rr.nextFloat() - .5f) * 2 * j, cz + (rr.nextFloat() - .5f) * 2 * j);
        if (ry != 0) ms.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(ry + (rr.nextFloat() - .5f) * j * 300f));
        if (rx != 0) ms.multiply(RotationAxis.POSITIVE_X.rotationDegrees(rx + (rr.nextFloat() - .5f) * j * 300f));
        if (rz != 0) ms.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(rz + (rr.nextFloat() - .5f) * j * 300f));
        Matrix4f m = ms.peek().getPositionMatrix();
        box(b, m, -w / 2 - grow, -h / 2 - grow, -d / 2 - grow, w / 2 + grow, h / 2 + grow, d / 2 + grow, r, g, bl, a);
        ms.pop();
    }

    private static void v(BufferBuilder b, Matrix4f m, float x, float y, float z, int r, int g, int bl, int a) {
        b.vertex(m, x, y, z).color(r, g, bl, a);
    }

    private static void box(BufferBuilder b, Matrix4f m, float x0, float y0, float z0, float x1, float y1, float z1,
                            int r, int g, int bl, int a) {
        v(b, m, x0, y0, z0, r, g, bl, a); v(b, m, x1, y0, z0, r, g, bl, a); v(b, m, x1, y0, z1, r, g, bl, a); v(b, m, x0, y0, z1, r, g, bl, a);
        v(b, m, x0, y1, z0, r, g, bl, a); v(b, m, x1, y1, z0, r, g, bl, a); v(b, m, x1, y1, z1, r, g, bl, a); v(b, m, x0, y1, z1, r, g, bl, a);
        v(b, m, x0, y0, z0, r, g, bl, a); v(b, m, x1, y0, z0, r, g, bl, a); v(b, m, x1, y1, z0, r, g, bl, a); v(b, m, x0, y1, z0, r, g, bl, a);
        v(b, m, x0, y0, z1, r, g, bl, a); v(b, m, x1, y0, z1, r, g, bl, a); v(b, m, x1, y1, z1, r, g, bl, a); v(b, m, x0, y1, z1, r, g, bl, a);
        v(b, m, x0, y0, z0, r, g, bl, a); v(b, m, x0, y0, z1, r, g, bl, a); v(b, m, x0, y1, z1, r, g, bl, a); v(b, m, x0, y1, z0, r, g, bl, a);
        v(b, m, x1, y0, z0, r, g, bl, a); v(b, m, x1, y0, z1, r, g, bl, a); v(b, m, x1, y1, z1, r, g, bl, a); v(b, m, x1, y1, z0, r, g, bl, a);
    }
}
