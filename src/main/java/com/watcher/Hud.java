package com.watcher;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.util.math.MathHelper;

/**
 * Everything drawn on your screen: camcorder/VHS overlay, fuzz when it is close, the episode overlays
 * (tracking, EAS, no-signal, blood, fake crash...), pixel-art faces, the trauma brain, and camera shake.
 * The brain is always drawn last so nothing covers it.
 */
public final class Hud {
    private Hud() {}

    private static final java.util.Random R = new java.util.Random();
    private static float offYaw = 0, offPitch = 0;

    // ---- pixel-art brain (left half; the right half is mirrored) ----
    private static final String[] LEFT = {
        "      ####", "    ##...#", "  ##.....#", " #..#.#..#", " #.#.....#", "#...#....#", "#.#....#.#", "#....#...#",
        "#.#...#..#", " #...#...#", " ##.....##", "  ##.#...#", "   ##....#", "    ###..#", "      ####"
    };
    private static final int GH = LEFT.length, GW = 20;
    private static final char[][] BRAIN = new char[GH][GW];
    private static final boolean[][] OUT = new boolean[GH][GW];

    static {
        for (int y = 0; y < GH; y++)
            for (int x = 0; x < 10; x++) {
                char c = LEFT[y].charAt(x);
                BRAIN[y][x] = c;
                BRAIN[y][GW - 1 - x] = c;
            }
        for (int y = 0; y < GH; y++)
            for (int x = 0; x < GW; x++) {
                if (BRAIN[y][x] != '#') continue;
                OUT[y][x] = x == 0 || y == 0 || x == GW - 1 || y == GH - 1
                    || BRAIN[y][x - 1] == ' ' || BRAIN[y][x + 1] == ' ' || BRAIN[y - 1][x] == ' ' || BRAIN[y + 1][x] == ' ';
            }
    }

    public static void render(DrawContext g, RenderTickCounter tc) {
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity p = mc.player;
        if (p == null || mc.world == null || !Haunt.enabled) { offYaw = 0; offPitch = 0; return; }
        if (!mc.isPaused()) shakeCamera(p);

        int W = g.getScaledWindowWidth(), H = g.getScaledWindowHeight();
        long t = Haunt.time;
        double tr = Haunt.trauma;
        int bp = Haunt.bp;

        if (Haunt.camOverlay) cam(g, mc, W, H, t);

        // screen fuzz when it is close
        Watcher k = Haunt.watcher;
        float f = k == null ? 0f : (float) Math.max(0, 1 - Haunt.wDist / 24.0) * k.alpha;
        if (bp == 2) f = Math.max(f, 0.6f);
        if (f > 0.03f) {
            g.fill(0, 0, W, H, (((int) (f * 70)) << 24) | 0x7A8088);
            noise(g, W, H, (int) (f * 90));
            tracking(g, W, H, f);
        }

        // vignette
        float v = (float) (tr / 100.0 * 0.6);
        int vigRgb = 0x000000;
        if (bp == 1 || bp == 2) { v = 0.8f + 0.1f * (float) Math.sin(t * 0.7); vigRgb = 0x400000; }
        if (bp == 3) {
            float fade = Math.max(0f, 1f - Haunt.bpTicks / 160f);
            v = (0.35f + 0.3f * (float) Math.sin(Haunt.bpTicks * 0.285)) * fade + 0.1f;
        }
        if (Haunt.panic > 0) v = Math.max(v, 0.5f + 0.2f * (float) Math.sin(t * 0.6));
        if (Haunt.shrineNear) v *= 0.3f;
        if (v > 0.02f) vignette(g, W, H, Math.min(v, 0.95f), vigRgb);

        episode(g, mc, W, H, t);

        if (Haunt.staticTicks > 0 || (bp == 2 && R.nextInt(3) == 0)) noise(g, W, H, bp == 2 ? 70 : 40);
        if (bp == 2 || Haunt.staticTicks > 6)
            for (int i = 0; i < 3; i++) {
                int y = R.nextInt(H), h = 2 + R.nextInt(12);
                g.fill(0, y, W, Math.min(H, y + h), 0xFF000000);
            }
        if (Haunt.flashRed > 0) g.fill(0, 0, W, H, (Math.min(130, Haunt.flashRed * 14) << 24) | 0xAA0000);
        if (Haunt.flashWhite > 0) g.fill(0, 0, W, H, (Math.min(255, Haunt.flashWhite * 45) << 24) | 0xFFFFFF);
        if (Haunt.blackout > 0) g.fill(0, 0, W, H, Math.min(255, Haunt.blackout * 40) << 24);

        // subtitle-style caption
        if (Haunt.captionTicks > 0 && !Haunt.caption.isEmpty()) {
            int tw = mc.textRenderer.getWidth(Haunt.caption);
            int cx = W / 2, cy = H - 72;
            g.fill(cx - tw / 2 - 5, cy - 4, cx + tw / 2 + 5, cy + 12, 0xB0000000);
            g.drawText(mc.textRenderer, Haunt.caption, cx - tw / 2, cy, 0xFFFFFFFF, false);
        }

        if (Haunt.faceTicks > 0) drawFace(g, mc, Haunt.faceSeed + Haunt.faceTicks / 2, R.nextInt(7) - 3, R.nextInt(7) - 3);

        drawBrain(g, H, tr, t);
    }

    // ---------------------------------------------------------------- camera shake / sway

    private static void shakeCamera(ClientPlayerEntity p) {
        p.setYaw(p.getYaw() - offYaw);
        p.setPitch(p.getPitch() - offPitch);
        float s = Haunt.shake;
        long t = Haunt.time;
        offYaw = s > 0.01f ? (R.nextFloat() - .5f) * 2f * s * 1.5f : 0f;
        offPitch = s > 0.01f ? (R.nextFloat() - .5f) * 2f * s : 0f;
        if (Haunt.swayAmp > 0.01f) {                       // drunk / "trip" sway
            offYaw += (float) Math.sin(t * 0.045) * 18f * Haunt.swayAmp;
            offPitch += (float) Math.sin(t * 0.031 + 1.3) * 9f * Haunt.swayAmp;
        }
        if (Haunt.camOverlay) {                             // very slight handheld drift
            offYaw += (float) Math.sin(t * 0.11) * 0.12f;
            offPitch += (float) Math.sin(t * 0.083) * 0.1f;
        }
        p.setYaw(p.getYaw() + offYaw);
        p.setPitch(MathHelper.clamp(p.getPitch() + offPitch, -90f, 90f));
    }

    // ---------------------------------------------------------------- camcorder / VHS

    private static String garble() {
        String s = "0123456789#?%";
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 11; i++) b.append(i == 3 || i == 6 ? ' ' : s.charAt(R.nextInt(s.length())));
        return b.toString();
    }

    private static void cam(DrawContext g, MinecraftClient mc, int W, int H, long t) {
        if (Haunt.vhs) {
            for (int y = 0; y < H; y += 3) g.fill(0, y, W, y + 1, 0x16000000);
            g.fill(0, 0, 2, H, 0x22FF2020);
            g.fill(W - 2, 0, W, H, 0x2220E0FF);
            int by = (int) ((t * 2) % (H + 40)) - 20;
            g.fill(0, by, W, by + 6, 0x0CFFFFFF);
            for (int i = 0; i < 40; i++) {
                int x = R.nextInt(W), y = R.nextInt(H);
                g.fill(x, y, x + 1, y + 1, ((20 + R.nextInt(40)) << 24) | 0xFFFFFF);
            }
        }
        int m = 8, L = 12, c = 0x99FFFFFF;
        g.fill(m, m, m + L, m + 1, c); g.fill(m, m, m + 1, m + L, c);
        g.fill(W - m - L, m, W - m, m + 1, c); g.fill(W - m - 1, m, W - m, m + L, c);
        g.fill(m, H - m - 1, m + L, H - m, c); g.fill(m, H - m - L, m + 1, H - m, c);
        g.fill(W - m - L, H - m - 1, W - m, H - m, c); g.fill(W - m - 1, H - m - L, W - m, H - m, c);

        if ((t / 10) % 2 == 0) g.fill(m + 6, m + 8, m + 12, m + 14, 0xFFE02020);
        g.drawText(mc.textRenderer, "REC", m + 16, m + 7, 0xFFFFFFFF, true);
        long sec = t / 20;
        g.drawText(mc.textRenderer, "SP  " + String.format("%d:%02d:%02d", sec / 3600, (sec / 60) % 60, sec % 60), m + 6, m + 20, 0xFFFFFFFF, true);

        String date = Haunt.bp == 2 && R.nextInt(2) == 0 ? garble() : "OCT 31 1998";
        long dt = mc.world.getTimeOfDay();
        long hh = ((dt / 1000) + 6) % 24, mm = (dt % 1000) * 60 / 1000;
        String clock = String.format("%02d:%02d %s", hh % 12 == 0 ? 12 : hh % 12, mm, hh < 12 ? "AM" : "PM");
        int tw = mc.textRenderer.getWidth(date), tw2 = mc.textRenderer.getWidth(clock);
        g.drawText(mc.textRenderer, date, W - m - 6 - tw, H - m - 30, 0xFFFFFFFF, true);
        g.drawText(mc.textRenderer, clock, W - m - 6 - tw2, H - m - 19, 0xFFFFFFFF, true);
    }

    private static void tracking(DrawContext g, int W, int H, float k) {
        for (int i = 0; i < 4; i++) {
            int y = R.nextInt(H), h = 4 + R.nextInt((int) (26 * k) + 1), sh = R.nextInt(30) - 15;
            g.fill(Math.max(0, sh), y, W, y + h, 0x50FF3030);
            g.fill(0, y, Math.min(W, W + sh), y + h, 0x5030FFFF);
            int gray = 120 + R.nextInt(130);
            g.fill(R.nextInt(W / 2), y, W - R.nextInt(W / 3), y + Math.max(1, h / 3), (0x70 << 24) | (gray << 16) | (gray << 8) | gray);
        }
        int ry = (int) ((Haunt.time * 7) % (H + 80)) - 40;
        g.fill(0, ry, W, ry + 34, ((int) (0x50 * k) << 24));
    }

    // ---------------------------------------------------------------- episodes

    private static void episode(DrawContext g, MinecraftClient mc, int W, int H, long t) {
        int e = Haunt.ep;
        if (e == 0) return;
        int et = Haunt.epTicks;
        float prog = et / (float) Math.max(1, Haunt.epLen);
        switch (e) {
            case Haunt.EP_TRACK:
                tracking(g, W, H, 1f);
                noise(g, W, H, 30);
                break;
            case Haunt.EP_EAS: {
                g.fill(0, 0, W, 22, 0xFFB00000);
                g.drawText(mc.textRenderer, "EMERGENCY ALERT SYSTEM", W / 2 - mc.textRenderer.getWidth("EMERGENCY ALERT SYSTEM") / 2, 7, 0xFFFFFFFF, false);
                g.fill(0, 22, W, 36, 0xFF000000);
                String crawl = "THE AREA YOU ARE IN IS UNDER A CONTAINMENT ORDER.   DO NOT LOOK AT THE FIGURE.   DO NOT RUN.   IT CAN SEE YOU.   THIS IS NOT A TEST.";
                int cw = mc.textRenderer.getWidth(crawl);
                g.drawText(mc.textRenderer, crawl, W - (int) ((et * 4L) % (W + cw)), 26, 0xFFFFFFFF, false);
                g.fill(0, 0, W, H, 0x18FF0000);
                break;
            }
            case Haunt.EP_NOSIG:
                g.fill(0, 0, W, H, 0xFF0A0AA8);
                g.drawText(mc.textRenderer, "NO SIGNAL", W / 2 - mc.textRenderer.getWidth("NO SIGNAL") / 2, H / 2 - 4, 0xFFFFFFFF, false);
                g.drawText(mc.textRenderer, "PLAY >", 20, 20, 0xFFFFFFFF, false);
                noise(g, W, H, 20);
                break;
            case Haunt.EP_BLOOD: {
                g.fill(0, 0, W, 8 + (int) (prog * 24), 0x88550000);
                for (int i = 0; i < Haunt.dripX.length; i++) {
                    int x = Haunt.dripX[i] * W / 1000, wd = Haunt.dripW[i] * Math.max(1, W / 480);
                    int len = Math.min(H, (int) (et * Haunt.dripV[i] * 1.6));
                    g.fill(x, 0, x + wd, len, 0xDD6B0000);
                    g.fill(x - 1, len, x + wd + 1, len + wd + 1, 0xEE8A0000);
                }
                g.fill(0, 0, W, H, 0x22AA0000);
                break;
            }
            case Haunt.EP_CRASH: {
                g.fill(0, 0, W, H, 0xAA000000);
                int bw = 220, bh = 84, x0 = W / 2 - bw / 2, y0 = H / 2 - bh / 2;
                g.fill(x0 - 1, y0 - 1, x0 + bw + 1, y0 + bh + 1, 0xFF000000);
                g.fill(x0, y0, x0 + bw, y0 + 14, 0xFF2B5797);
                g.drawText(mc.textRenderer, "javaw.exe", x0 + 4, y0 + 3, 0xFFFFFFFF, false);
                g.fill(x0 + bw - 14, y0 + 2, x0 + bw - 3, y0 + 12, 0xFFC42B1C);
                g.fill(x0, y0 + 14, x0 + bw, y0 + bh, 0xFFECECEC);
                boolean late = prog > 0.6f;
                g.drawText(mc.textRenderer, late ? "it is behind you" : "Minecraft has stopped responding.", x0 + 12, y0 + 28, late ? 0xFFB00000 : 0xFF000000, false);
                g.drawText(mc.textRenderer, late ? "it has always been behind you" : "Windows is checking for a solution...", x0 + 12, y0 + 42, late ? 0xFFB00000 : 0xFF404040, false);
                g.fill(x0 + bw / 2 - 20, y0 + bh - 20, x0 + bw / 2 + 20, y0 + bh - 6, 0xFFD0D0D0);
                g.drawText(mc.textRenderer, "OK", x0 + bw / 2 - 5, y0 + bh - 17, 0xFF000000, false);
                break;
            }
            case Haunt.EP_REW:
                tracking(g, W, H, 1.4f);
                g.drawText(mc.textRenderer, "<< REW", 20, 36, 0xFFFFFFFF, true);
                g.fill(0, 0, W, H, 0x28FFFFFF);
                break;
            case Haunt.EP_TUNNEL: {
                float k = Math.min(1f, prog * 3f);
                int bar = (int) (H * 0.2f * k);
                g.fill(0, 0, W, bar, 0xFF000000);
                g.fill(0, H - bar, W, H, 0xFF000000);
                vignette(g, W, H, 0.95f, 0x000000);
                vignette(g, W, H, 0.9f * k, 0x000000);
                break;
            }
            case Haunt.EP_CROWD:
                g.fill(0, 0, W, H, 0x18400000);
                break;
            case Haunt.EP_SWAY: {
                int r = (int) (127 + 127 * Math.sin(t * 0.05)), gr = (int) (127 + 127 * Math.sin(t * 0.05 + 2.1)), b = (int) (127 + 127 * Math.sin(t * 0.05 + 4.2));
                g.fill(0, 0, W, H, (0x34 << 24) | (r << 16) | (gr << 8) | b);
                break;
            }
            case Haunt.EP_STORM:
                g.fill(0, 0, W, H, 0x30000010);
                break;
            case Haunt.EP_CENSOR:
                g.fill(0, 0, W, H, 0x14000000);
                break;
            case Haunt.EP_WINDOW:
                noise(g, W, H, 25);
                break;
            case Haunt.EP_FILE: {
                int x0 = W - 178, y0 = 44;
                g.fill(x0, y0, x0 + 170, y0 + 38, 0xE0000000);
                g.fill(x0, y0, x0 + 170, y0 + 1, 0xFFFFFFFF);
                g.drawText(mc.textRenderer, "REC saved:", x0 + 6, y0 + 5, 0xFFFFFFFF, false);
                g.drawText(mc.textRenderer, mc.player.getName().getString() + "_last_tape.avi", x0 + 6, y0 + 16, 0xFFBBBBBB, false);
                if (prog > 0.45f) g.drawText(mc.textRenderer, "UPLOAD FAILED", x0 + 6, y0 + 27, 0xFFFF3030, false);
                break;
            }
            default:
        }
    }

    // ---------------------------------------------------------------- brain

    private static void drawBrain(DrawContext g, int H, double tr, long t) {
        int px = 3, x0 = 6, y0 = H - GH * px - 6, jx = 0, jy = 0;
        boolean invert = false;
        if (tr >= 80 && R.nextInt(5) == 0) { jx = R.nextInt(5) - 2; jy = R.nextInt(3) - 1; }
        if (tr >= 92 && R.nextInt(9) == 0) invert = true;
        g.fill(x0 - 3 + jx, y0 - 3 + jy, x0 + GW * px + 3 + jx, y0 + GH * px + 3 + jy, 0xAA000000);
        int rows = (int) Math.round(tr / 100.0 * GH);
        for (int y = 0; y < GH; y++) {
            for (int x = 0; x < GW; x++) {
                char c = BRAIN[y][x];
                if (c == ' ') continue;
                int col;
                if (OUT[y][x]) col = 0xFFFFFFFF;
                else {
                    boolean filled = y >= GH - rows;
                    if (c == '#') col = filled ? 0xFF000000 : 0xFFC8C8C8;
                    else col = filled ? 0xFFFFFFFF : 0xFF101010;
                }
                if (invert) col ^= 0x00FFFFFF;
                g.fill(x0 + jx + x * px, y0 + jy + y * px, x0 + jx + (x + 1) * px, y0 + jy + (y + 1) * px, col);
            }
        }
    }

    // ---------------------------------------------------------------- overlays

    private static void vignette(DrawContext g, int W, int H, float a, int rgb) {
        int steps = 12, step = Math.max(2, Math.min(W, H) / 44);
        for (int i = 0; i < steps; i++) {
            float f = 1f - i / (float) steps;
            int al = (int) (a * 255 * f * f);
            if (al < 2) break;
            int c = (al << 24) | rgb, in = i * step;
            g.fill(in, in, W - in, in + step, c);
            g.fill(in, H - in - step, W - in, H - in, c);
            g.fill(in, in + step, in + step, H - in - step, c);
            g.fill(W - in - step, in + step, W - in, H - in - step, c);
        }
    }

    private static void noise(DrawContext g, int W, int H, int n) {
        for (int i = 0; i < n; i++) {
            int x = R.nextInt(W), y = R.nextInt(H), w = 10 + R.nextInt(110), h = 1 + R.nextInt(5);
            int gray = 60 + R.nextInt(180), al = 50 + R.nextInt(110);
            g.fill(x, y, Math.min(W, x + w), Math.min(H, y + h), (al << 24) | (gray << 16) | (gray << 8) | gray);
        }
    }

    // ---------------------------------------------------------------- the face (128x128, drawn in real pixels)

    private static void drawFace(DrawContext g, MinecraftClient mc, long seed, int jx, int jy) {
        int[] f = Faces.get(seed);
        double sf = mc.getWindow().getScaleFactor();
        int RW = mc.getWindow().getFramebufferWidth(), RH = mc.getWindow().getFramebufferHeight();
        g.getMatrices().push();
        g.getMatrices().scale((float) (1.0 / sf), (float) (1.0 / sf), 1f);
        int N = Faces.N;
        int cell = Math.max(2, (int) (RH * 0.94 / N));
        int ox = (RW - N * cell) / 2 + jx * 3, oy = (RH - N * cell) / 2 + jy * 3;
        g.fill(0, 0, RW, RH, 0xEE000000);
        for (int y = 0; y < N; y++) {
            int x = 0;
            while (x < N) {
                int c = f[y * N + x];
                if (c < 0) { x++; continue; }
                int s = x;
                while (x < N && f[y * N + x] == c) x++;
                g.fill(ox + s * cell, oy + y * cell, ox + x * cell, oy + (y + 1) * cell, 0xFF000000 | c);
            }
        }
        g.getMatrices().pop();
    }
}
