package com.watcher;

import java.util.*;

/**
 * Procedural 128x128 pixel-art faces. Eight different "kinds" of wrong face, each with randomised
 * palette, proportions, eyes, mouths, cracks, veins, drips, hair, then run through a VHS pass
 * (torn rows, red/cyan colour bleed, scanlines, colour crush). Same seed = same face.
 */
public final class Faces {
    private Faces() {}

    public static final int N = 128;
    private static final Map<Long, int[]> CACHE = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, int[]> e) { return size() > 10; }
    };

    /** N*N array of 0xRRGGBB, or -1 for transparent. */
    public static int[] get(long seed) {
        int[] f = CACHE.get(seed);
        if (f == null) { f = gen(seed); CACHE.put(seed, f); }
        return f;
    }

    // ---------------------------------------------------------------- pixel helpers

    private static int clamp(int v) { return v < 0 ? 0 : Math.min(v, 255); }
    private static int rgb(int r, int g, int b) { return (clamp(r) << 16) | (clamp(g) << 8) | clamp(b); }

    private static void set(int[] px, int x, int y, int c) {
        if (x >= 0 && x < N && y >= 0 && y < N) px[y * N + x] = c;
    }

    /** Paint over existing face pixels only. */
    private static void blend(int[] px, int x, int y, int c, double a) {
        if (x < 0 || x >= N || y < 0 || y >= N) return;
        int o = px[y * N + x];
        if (o < 0) return;
        if (a >= 1) { px[y * N + x] = c; return; }
        px[y * N + x] = rgb(
            (int) (((o >> 16) & 255) * (1 - a) + ((c >> 16) & 255) * a),
            (int) (((o >> 8) & 255) * (1 - a) + ((c >> 8) & 255) * a),
            (int) ((o & 255) * (1 - a) + (c & 255) * a));
    }

    private static void ell(int[] px, int cx, int cy, int rx, int ry, int c, double a) {
        if (rx < 1 || ry < 1) return;
        for (int dy = -ry; dy <= ry; dy++)
            for (int dx = -rx; dx <= rx; dx++)
                if ((dx * dx) / (double) (rx * rx) + (dy * dy) / (double) (ry * ry) <= 1.0) {
                    if (a >= 1) set(px, cx + dx, cy + dy, c); else blend(px, cx + dx, cy + dy, c, a);
                }
    }

    private static void line(int[] px, int x0, int y0, int x1, int y1, int c, int thick) {
        int steps = Math.max(Math.abs(x1 - x0), Math.abs(y1 - y0));
        if (steps == 0) { set(px, x0, y0, c); return; }
        for (int i = 0; i <= steps; i++) {
            int x = x0 + (x1 - x0) * i / steps, y = y0 + (y1 - y0) * i / steps;
            for (int t = 0; t < thick; t++) set(px, x + t, y, c);
        }
    }

    // ---------------------------------------------------------------- features

    /** kind: 0 void, 1 human gone wrong, 2 blank white, 3 bleeding void */
    private static void eye(int[] px, Random r, int ex, int ey, int rx, int ry, int kind) {
        ell(px, ex, ey, rx + 5, ry + 5, rgb(55, 30, 42), 0.55);          // sunken socket
        switch (kind) {
            case 0:
                ell(px, ex, ey, rx, ry, rgb(8, 6, 8), 1);
                ell(px, ex - rx / 3, ey - ry / 3, 2, 2, rgb(235, 235, 235), 1);
                break;
            case 1: {
                ell(px, ex, ey, rx, ry, rgb(225, 218, 195), 1);
                for (int i = 0; i < 10; i++) {
                    double a = r.nextDouble() * Math.PI * 2;
                    line(px, ex + (int) (Math.cos(a) * rx), ey + (int) (Math.sin(a) * ry),
                        ex + (int) (Math.cos(a) * rx * 0.35), ey + (int) (Math.sin(a) * ry * 0.35), rgb(165, 28, 38), 1);
                }
                int ir = Math.max(3, ry * 2 / 3);
                int ix = ex + r.nextInt(5) - 2, iy = ey + r.nextInt(5) - 2;
                ell(px, ix, iy, ir, ir, rgb(70, 42, 30), 1);
                ell(px, ix, iy, r.nextInt(3) == 0 ? 2 : Math.max(2, ir / 2), r.nextInt(3) == 0 ? 2 : Math.max(2, ir / 2), rgb(5, 5, 5), 1);
                break;
            }
            case 2:
                ell(px, ex, ey, rx, ry, rgb(236, 236, 232), 1);
                break;
            default:
                ell(px, ex, ey, rx, ry, rgb(8, 6, 8), 1);
                drips(px, r, ex, ey + ry, 2 + r.nextInt(3));
        }
        for (int x = -rx; x <= rx; x++) set(px, ex + x, ey - ry - (int) (Math.sqrt(Math.max(0, 1 - (x * x) / (double) (rx * rx))) * 3), rgb(40, 22, 28));   // heavy lid
        ell(px, ex, ey + ry + 4, rx + 2, 3, rgb(95, 70, 95), 0.45);       // bags
    }

    private static void drips(int[] px, Random r, int x, int y, int n) {
        for (int i = 0; i < n; i++) {
            int dx = x + r.nextInt(15) - 7, len = 14 + r.nextInt(50);
            for (int s = 0; s < len; s++) { set(px, dx, y + s, rgb(105, 5, 12)); set(px, dx + 1, y + s, rgb(120, 8, 14)); }
            ell(px, dx, y + len, 2, 2, rgb(125, 8, 15), 1);
        }
    }

    /** kind: 0 wide grin, 1 agape with rim teeth, 2 stitched slit, 3 bare teeth */
    private static void mouth(int[] px, Random r, int mx, int my, int w, int h, int kind) {
        final int dark = rgb(18, 4, 8), gum = rgb(130, 25, 35), tooth = rgb(216, 206, 170), tooth2 = rgb(160, 150, 120);
        if (kind == 0) {
            for (int x = -w; x <= w; x++) {
                double u = x / (double) w;
                int top = my - (int) (u * u * h * 0.9);
                int bot = top + (int) (h * (1 - u * u)) + 3;
                for (int y = top; y <= bot; y++) set(px, mx + x, y, dark);
                for (int y = top; y < top + 3; y++) set(px, mx + x, y, gum);
                if (((x + 100) % 5) != 0) {
                    int tl = 5 + (int) (7 * (1 - Math.abs(u))) + r.nextInt(3);
                    for (int y = top + 3; y < Math.min(bot, top + 3 + tl); y++) set(px, mx + x, y, tooth);
                    int bl = 4 + (int) (6 * (1 - Math.abs(u))) + r.nextInt(3);
                    for (int y = Math.max(top + 3, bot - bl); y <= bot; y++) set(px, mx + x, y, tooth);
                    for (int y = top + 3 + tl; y < Math.min(bot - bl, top + 3 + tl + 5); y++) set(px, mx + x, y, tooth2);
                }
            }
        } else if (kind == 1) {
            ell(px, mx, my + h / 2, w, h, dark, 1);
            for (int i = 0; i < 36; i++) {
                double a = i / 36.0 * Math.PI * 2;
                int bx = mx + (int) (Math.cos(a) * w), by = my + h / 2 + (int) (Math.sin(a) * h);
                int len = 3 + r.nextInt(8);
                line(px, bx, by, bx - (int) (Math.cos(a) * len), by - (int) (Math.sin(a) * len), tooth, 2);
            }
            ell(px, mx, my + h, Math.max(2, w / 2), Math.max(2, h / 3), rgb(120, 30, 40), 1);
        } else if (kind == 2) {
            for (int x = -w; x <= w; x++) {
                int y = my + (int) (Math.sin(x * 0.18) * 2);
                set(px, mx + x, y, dark);
                set(px, mx + x, y + 1, dark);
                if (x % 6 == 0) {
                    line(px, mx + x, y - 5, mx + x, y + 6, rgb(40, 12, 14), 1);
                    set(px, mx + x, y + 7, rgb(150, 10, 20));
                }
            }
        } else {
            for (int x = -w; x <= w; x++) {
                for (int y = my; y < my + h; y++) set(px, mx + x, y, dark);
                if (((x + 100) % 6) != 0) {
                    for (int y = my; y < my + h / 2 + r.nextInt(3); y++) set(px, mx + x, y, tooth);
                    for (int y = my + h - h / 2 - r.nextInt(3); y < my + h; y++) set(px, mx + x, y, tooth);
                }
            }
        }
    }

    private static void cracks(int[] px, Random r, int cx, int top, int bot, int n) {
        for (int i = 0; i < n; i++) {
            double x = cx + r.nextInt(61) - 30, y = top + r.nextInt(Math.max(1, bot - top)), a = r.nextDouble() * Math.PI * 2;
            int len = 20 + r.nextInt(60);
            for (int s = 0; s < len; s++) {
                a += (r.nextDouble() - .5) * 0.7;
                x += Math.cos(a);
                y += Math.sin(a);
                int ix = (int) x, iy = (int) y;
                if (ix >= 0 && ix < N && iy >= 0 && iy < N && px[iy * N + ix] >= 0) set(px, ix, iy, rgb(35, 18, 20));
            }
        }
    }

    private static void hair(int[] px, Random r, int cx, int top) {
        int n = 10 + r.nextInt(25);
        for (int i = 0; i < n; i++) {
            double x = cx + r.nextInt(65) - 32, ph = r.nextDouble() * 6;
            int len = 20 + r.nextInt(90);
            for (int s = 0; s < len; s++) set(px, (int) (x + Math.sin(s * 0.12 + ph) * 3), top + 3 + s, rgb(22, 20, 20));
        }
    }

    private static void shiftRows(int[] px, int y0, int h, int sh) {
        for (int y = y0; y < Math.min(N, y0 + h); y++) {
            int[] old = Arrays.copyOfRange(px, y * N, y * N + N);
            for (int x = 0; x < N; x++) {
                int sx = x - sh;
                px[y * N + x] = (sx >= 0 && sx < N) ? old[sx] : -1;
            }
        }
    }

    // ---------------------------------------------------------------- generator

    private static int[] gen(long seed) {
        Random r = new Random(seed);
        int[] px = new int[N * N];
        Arrays.fill(px, -1);
        int type = r.nextInt(8);
        int[][] pal = {{200, 195, 180}, {150, 168, 142}, {135, 112, 128}, {205, 152, 140}, {115, 115, 118}, {214, 203, 152}, {170, 190, 200}};
        int[] sk = pal[r.nextInt(pal.length)].clone();
        if (type == 4) sk = new int[]{170, 48, 58};

        int cx = 64 + r.nextInt(9) - 4;
        int top = 6 + r.nextInt(6);
        int bot = type == 5 ? 126 : 112 + r.nextInt(12);
        double maxHW = type == 5 ? 30 : 38 + r.nextInt(10);
        double pw = 0.5 + r.nextDouble() * 0.4;
        double wl = 0, wr = 0;
        int mid = (top + bot) / 2, half = Math.max(1, (bot - top) / 2);

        // lopsided, shaded skull
        for (int y = top; y <= bot; y++) {
            double t = (y - top) / (double) (bot - top);
            double hw = maxHW * Math.sin(Math.PI * Math.pow(t, pw));
            wl = (wl + (r.nextDouble() - .5) * 2.4) * 0.93;
            wr = (wr + (r.nextDouble() - .5) * 2.4) * 0.93;
            int l = (int) Math.round(hw + wl), rt = (int) Math.round(hw + wr);
            for (int x = cx - l; x <= cx + rt; x++) {
                double nx = (x - cx) / maxHW, ny = (y - mid) / (double) half;
                double f = 1.08 - 0.5 * (nx * nx + ny * ny) + (r.nextDouble() - .5) * 0.1;
                f = Math.max(0.3, Math.min(1.1, f));
                int n = r.nextInt(17) - 8;
                set(px, x, y, rgb((int) (sk[0] * f) + n, (int) (sk[1] * f) + n, (int) (sk[2] * f) + n));
            }
        }
        if (type == 4) for (int i = 0; i < 70; i++) {
            int x0 = cx - 30 + r.nextInt(61), y0 = top + r.nextInt(bot - top);
            int x1 = x0 + r.nextInt(25) - 12, y1 = y0 + r.nextInt(25) - 12;
            if (px[Math.max(0, Math.min(N - 1, y0)) * N + Math.max(0, Math.min(N - 1, x0))] >= 0) line(px, x0, y0, x1, y1, rgb(236, 205, 205), 1);
        }
        for (int i = 0; i < 10; i++)                                   // bruises
            ell(px, cx - 30 + r.nextInt(61), top + r.nextInt(bot - top), 4 + r.nextInt(10), 3 + r.nextInt(8), rgb(80, 50, 70), 0.35);

        int ey = top + (int) ((bot - top) * (type == 5 ? 0.62 : 0.36));
        int exo = type == 5 ? 12 + r.nextInt(5) : 17 + r.nextInt(8);
        int my = top + (int) ((bot - top) * (type == 5 ? 0.86 : 0.72));

        switch (type) {
            case 0: // hollow
                eye(px, r, cx - exo, ey + r.nextInt(5) - 2, 12 + r.nextInt(5), 17 + r.nextInt(6), 0);
                eye(px, r, cx + exo, ey + r.nextInt(5) - 2, 12 + r.nextInt(5), 17 + r.nextInt(6), 0);
                mouth(px, r, cx, my - 6, 16 + r.nextInt(6), 22 + r.nextInt(12), 1);
                cracks(px, r, cx, top, bot, 6);
                break;
            case 1: // smiler
                eye(px, r, cx - exo, ey - 6, 4, 3, 1);
                eye(px, r, cx + exo, ey - 6, 4, 3, 1);
                mouth(px, r, cx, my - 4, 40 + r.nextInt(6), 16, 0);
                break;
            case 2: // melted
                eye(px, r, cx - exo, ey - 8, 7 + r.nextInt(6), 6 + r.nextInt(6), 1);
                eye(px, r, cx + exo, ey + 10, 5 + r.nextInt(4), 4 + r.nextInt(5), 1);
                mouth(px, r, cx + 6, my + 3, 24, 4, 2);
                drips(px, r, cx - exo, ey + 14, 4);
                drips(px, r, cx + 6, my + 8, 3);
                break;
            case 3: { // too many eyes
                int ne = 5 + r.nextInt(5);
                for (int i = 0; i < ne; i++)
                    eye(px, r, cx - 28 + r.nextInt(57), top + 12 + r.nextInt(Math.max(1, bot - top - 40)), 4 + r.nextInt(7), 3 + r.nextInt(6), r.nextInt(3));
                mouth(px, r, cx, my + 4, 26, 5, 2);
                break;
            }
            case 4: // skinless
                eye(px, r, cx - exo, ey, 10, 10, 2);
                eye(px, r, cx + exo, ey, 10, 10, 2);
                ell(px, cx - exo, ey, 4, 4, rgb(30, 10, 10), 1);
                ell(px, cx + exo, ey, 4, 4, rgb(30, 10, 10), 1);
                mouth(px, r, cx, my, 26, 14, 3);
                break;
            case 5: // elongated
                eye(px, r, cx - exo, ey, 5, 8, 3);
                eye(px, r, cx + exo, ey, 5, 8, 3);
                mouth(px, r, cx, my - 10, 7, 20, 1);
                break;
            case 6: // screamer
                eye(px, r, cx - exo, ey, 14, 16, 1);
                eye(px, r, cx + exo, ey, 14, 16, 1);
                drips(px, r, cx - exo, ey + 16, 3);
                drips(px, r, cx + exo, ey + 16, 3);
                mouth(px, r, cx, my - 6, 26, 34, 1);
                cracks(px, r, cx, top, bot, 3);
                break;
            default: // mouths where the eyes should be
                mouth(px, r, cx - exo, ey - 6, 6, 12, 1);
                mouth(px, r, cx + exo, ey - 6, 6, 12, 1);
                eye(px, r, cx, my + 8, 5, 4, 1);
        }
        if (r.nextInt(3) == 0) hair(px, r, cx, top);
        if (r.nextInt(2) == 0) cracks(px, r, cx, top, bot, 2 + r.nextInt(4));

        // VHS: slanting shear, torn bands
        double amp = r.nextInt(7), ph = r.nextDouble() * 6;
        if (type == 2) amp += 6;
        for (int y = 0; y < N; y++) shiftRows(px, y, 1, (int) Math.round(Math.sin(y * 0.05 + ph) * amp));
        for (int i = 0; i < 6; i++) shiftRows(px, r.nextInt(N - 8), 2 + r.nextInt(5), r.nextInt(33) - 16);

        // colour bleed (red left, blue right), scanlines, colour crush
        int[] out = new int[N * N];
        for (int y = 0; y < N; y++) {
            for (int x = 0; x < N; x++) {
                int c = px[y * N + x];
                int a = x >= 3 ? px[y * N + x - 3] : -1;
                int b = x < N - 3 ? px[y * N + x + 3] : -1;
                if (c < 0 && a < 0 && b < 0) { out[y * N + x] = -1; continue; }
                int cr = a >= 0 ? (a >> 16) & 255 : 0;
                int cg = c >= 0 ? (c >> 8) & 255 : 0;
                int cb = b >= 0 ? b & 255 : 0;
                double dim = (y % 3 == 0) ? 0.78 : 1.0;
                out[y * N + x] = rgb((int) (cr * dim) & 0xF8, (int) (cg * dim) & 0xF8, (int) (cb * dim) & 0xF8);
            }
        }
        return out;
    }
}
