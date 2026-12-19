package com.watcher;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.util.math.MathHelper;

/** Everything drawn on your screen: trauma brain, vignette, static, flashes, pixel-art jumpscare faces, camera shake. */
public final class Hud {
    private Hud() {}

    private static final java.util.Random R = new java.util.Random();
    private static float offYaw = 0, offPitch = 0;

    // ---- pixel-art brain (left half; the right half is mirrored) ----
    private static final String[] LEFT = {
        "      ####",
        "    ##...#",
        "  ##.....#",
        " #..#.#..#",
        " #.#.....#",
        "#...#....#",
        "#.#....#.#",
        "#....#...#",
        "#.#...#..#",
        " #...#...#",
        " ##.....##",
        "  ##.#...#",
        "   ##....#",
        "    ###..#",
        "      ####"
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

        // vignette: closes in as trauma rises
        float v = (float) (tr / 100.0 * 0.6);
        int vigRgb = 0x000000;
        if (bp == 1 || bp == 2) { v = 0.8f + 0.1f * (float) Math.sin(t * 0.7); vigRgb = 0x400000; }
        if (bp == 3) {
            float fade = Math.max(0f, 1f - Haunt.bpTicks / 160f);
            v = (0.35f + 0.3f * (float) Math.sin(Haunt.bpTicks * 0.285)) * fade + 0.1f;
        }
        if (Haunt.panic > 0) v = Math.max(v, 0.5f + 0.2f * (float) Math.sin(t * 0.6));
        if (v > 0.02f) vignette(g, W, H, Math.min(v, 0.95f), vigRgb);

        // static + tearing
        if (Haunt.staticTicks > 0 || (bp == 2 && R.nextInt(3) == 0)) noise(g, W, H, bp == 2 ? 70 : 40);
        if (bp == 2 || (Haunt.staticTicks > 6)) {
            for (int i = 0; i < 3; i++) {
                int y = R.nextInt(H), h = 2 + R.nextInt(12);
                g.fill(0, y, W, Math.min(H, y + h), 0xFF000000);
            }
        }

        if (Haunt.flashRed > 0) g.fill(0, 0, W, H, (Math.min(130, Haunt.flashRed * 14) << 24) | 0xAA0000);
        if (Haunt.flashWhite > 0) g.fill(0, 0, W, H, (Math.min(255, Haunt.flashWhite * 45) << 24) | 0xFFFFFF);
        if (Haunt.blackout > 0) g.fill(0, 0, W, H, Math.min(255, Haunt.blackout * 40) << 24);

        if (Haunt.faceTicks > 0)
            drawFace(g, W, H, Haunt.faceSeed + Haunt.faceTicks / 2, R.nextInt(7) - 3, R.nextInt(7) - 3);

        drawBrain(g, H, tr, t);
    }

    // ---------------------------------------------------------------- camera shake

    private static void shakeCamera(ClientPlayerEntity p) {
        p.setYaw(p.getYaw() - offYaw);
        p.setPitch(p.getPitch() - offPitch);
        float s = Haunt.shake;
        offYaw = s > 0.01f ? (R.nextFloat() - .5f) * 2f * s * 1.5f : 0f;
        offPitch = s > 0.01f ? (R.nextFloat() - .5f) * 2f * s : 0f;
        p.setYaw(p.getYaw() + offYaw);
        p.setPitch(MathHelper.clamp(p.getPitch() + offPitch, -90f, 90f));
    }

    // ---------------------------------------------------------------- brain

    private static void drawBrain(DrawContext g, int H, double tr, long t) {
        int px = 3;
        int x0 = 6, y0 = H - GH * px - 6;
        int jx = 0, jy = 0;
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
        int steps = 12;
        int step = Math.max(2, Math.min(W, H) / 44);
        for (int i = 0; i < steps; i++) {
            float f = 1f - i / (float) steps;
            int al = (int) (a * 255 * f * f);
            if (al < 2) break;
            int c = (al << 24) | rgb;
            int in = i * step;
            g.fill(in, in, W - in, in + step, c);
            g.fill(in, H - in - step, W - in, H - in, c);
            g.fill(in, in + step, in + step, H - in - step, c);
            g.fill(W - in - step, in + step, W - in, H - in - step, c);
        }
    }

    private static void noise(DrawContext g, int W, int H, int n) {
        for (int i = 0; i < n; i++) {
            int x = R.nextInt(W), y = R.nextInt(H);
            int w = 10 + R.nextInt(110), h = 1 + R.nextInt(5);
            int gray = 60 + R.nextInt(180);
            int al = 50 + R.nextInt(110);
            g.fill(x, y, Math.min(W, x + w), Math.min(H, y + h), (al << 24) | (gray << 16) | (gray << 8) | gray);
        }
    }

    // ---------------------------------------------------------------- the face

    private static void set(int[][] px, int x, int y, int c) {
        if (x >= 0 && x < 32 && y >= 0 && y < 32) px[y][x] = c;
    }

    private static void ellipse(int[][] px, int cx, int cy, int rx, int ry, int c) {
        for (int dy = -ry; dy <= ry; dy++)
            for (int dx = -rx; dx <= rx; dx++)
                if ((dx * dx) / (double) (rx * rx) + (dy * dy) / (double) (ry * ry) <= 1.0) set(px, cx + dx, cy + dy, c);
    }

    /** A randomly generated, distorted pixel-art face. Same seed = same face; the seed changes every other tick so it crawls. */
    private static void drawFace(DrawContext g, int W, int H, long seed, int jx, int jy) {
        final int N = 32;
        int[][] px = new int[N][N];
        java.util.Random r = new java.util.Random(seed);
        int[] skins = {0xCFC8B4, 0xB9B5A9, 0xD9D2C3, 0x9C9C94, 0xC8B9B0};
        int skin = skins[r.nextInt(skins.length)];
        final int dark = 0x111111, white = 0xFFFFFF;
        int cx = 16 + r.nextInt(3) - 1;

        // lopsided, jagged head
        for (int y = 1; y < 31; y++) {
            double t = (y - 1) / 29.0;
            double hw = 12.5 * Math.sin(Math.PI * Math.pow(t, 0.65));
            int l = (int) Math.round(hw) + r.nextInt(5) - 2 + (r.nextInt(12) == 0 ? 4 : 0);
            int rt = (int) Math.round(hw) + r.nextInt(5) - 2 + (r.nextInt(12) == 0 ? 4 : 0);
            for (int x = cx - l; x <= cx + rt; x++) set(px, x, y, skin);
        }
        for (int i = 0; i < 40; i++) {                       // blotches
            int x = cx - 10 + r.nextInt(21), y = 3 + r.nextInt(26);
            if (x >= 0 && x < N && px[y][x] == skin) px[y][x] = 0x8A857A;
        }

        // eyes: mismatched sizes and heights
        int ey = 9 + r.nextInt(4);
        for (int side = -1; side <= 1; side += 2) {
            int ew = 2 + r.nextInt(3), eh = 2 + r.nextInt(4);
            int ex = cx + side * (5 + r.nextInt(3));
            int ey2 = ey + r.nextInt(5) - 2;
            ellipse(px, ex, ey2, ew, eh, dark);
            if (r.nextInt(3) > 0) set(px, ex + r.nextInt(3) - 1, ey2 + r.nextInt(3) - 1, white);
            if (r.nextBoolean()) for (int dy = eh; dy <= eh + 4 + r.nextInt(8); dy++) set(px, ex, ey2 + dy, dark);   // tears
        }
        if (r.nextInt(4) == 0) ellipse(px, cx + r.nextInt(5) - 2, 5 + r.nextInt(3), 2, 1, dark);                       // extra eye

        set(px, cx, 15, dark);
        set(px, cx + (r.nextBoolean() ? 1 : 0), 16, dark);

        // wide mouth full of teeth
        int my = 20 + r.nextInt(3), mw = 4 + r.nextInt(5), mh = 3 + r.nextInt(6);
        int mx = cx + r.nextInt(5) - 2;
        for (int x = mx - mw; x <= mx + mw; x++) {
            int top = my + r.nextInt(2), bot = my + mh + r.nextInt(3);
            for (int y = top; y <= bot; y++) set(px, x, y, dark);
            if ((x & 1) == 0 && r.nextInt(5) > 0) for (int y = top; y <= top + 1 + r.nextInt(3); y++) set(px, x, y, white);
            if ((x & 1) == 1 && r.nextInt(3) == 0) for (int y = bot - r.nextInt(3); y <= bot; y++) set(px, x, y, white);
        }

        // glitch: shift a few rows sideways, sprinkle noise
        for (int i = 0; i < 4; i++) {
            int row = 1 + r.nextInt(30), sh = r.nextInt(7) - 3;
            int[] old = px[row].clone();
            for (int x = 0; x < N; x++) {
                int sx = x - sh;
                px[row][x] = (sx >= 0 && sx < N) ? old[sx] : 0;
            }
        }
        for (int i = 0; i < 25; i++) set(px, r.nextInt(N), r.nextInt(N), r.nextBoolean() ? white : 0x300000);

        int cell = Math.max(2, (int) (H * 0.92f / N));
        int ox = (W - N * cell) / 2 + jx, oy = (H - N * cell) / 2 + jy;
        g.fill(0, 0, W, H, 0xE6000000);
        for (int y = 0; y < N; y++) {
            int x = 0;
            while (x < N) {
                int c = px[y][x];
                if (c == 0) { x++; continue; }
                int s = x;
                while (x < N && px[y][x] == c) x++;
                g.fill(ox + s * cell, oy + y * cell, ox + x * cell, oy + (y + 1) * cell, 0xFF000000 | c);
            }
        }
    }
}
