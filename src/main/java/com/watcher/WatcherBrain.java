package com.watcher;

import java.util.Random;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.BlockView;

/** The Watcher's behaviour. No client-only classes in here, so the server can run it too. */
public final class WatcherBrain {
    private WatcherBrain() {}

    public static double groundY(BlockView w, double x, double z, double near) {
        int bx = MathHelper.floor(x), bz = MathHelper.floor(z);
        BlockPos.Mutable m = new BlockPos.Mutable();
        for (int y = (int) near + 6; y > near - 14; y--) {
            m.set(bx, y, bz);
            if (w.getBlockState(m).getCollisionShape(w, m).isEmpty()) continue;
            m.set(bx, y + 1, bz);
            if (w.getBlockState(m).getCollisionShape(w, m).isEmpty()) return y + 1.0;
        }
        return Double.NaN;
    }

    /** A standable spot d blocks away from (cx,cz) in direction yawDeg (Minecraft yaw), or null. */
    public static Vec3d spot(BlockView w, double cx, double cy, double cz, double yawDeg, double d) {
        double r = Math.toRadians(yawDeg);
        double x = cx - Math.sin(r) * d, z = cz + Math.cos(r) * d;
        double y = groundY(w, x, z, cy);
        return Double.isNaN(y) ? null : new Vec3d(x, y, z);
    }

    public static void setPos(Watcher k, Vec3d v) {
        k.prev = v;
        k.pos = v;
    }

    public static void move(Watcher k, BlockView w, double nearY, double x, double z) {
        double gy = groundY(w, x, z, nearY);
        double ty = Double.isNaN(gy) ? nearY : gy;
        double ny = k.pos.y + MathHelper.clamp(ty - k.pos.y, -0.6, 0.6);
        k.prev = k.pos;
        k.pos = new Vec3d(x, ny, z);
    }

    public static void advance(Watcher k, BlockView w, Vec3d pp, double by) {
        double dx = k.pos.x - pp.x, dz = k.pos.z - pp.z;
        double d = Math.max(0.01, Math.sqrt(dx * dx + dz * dz));
        double nd = Math.max(5, d - by);
        double x = pp.x + dx / d * nd, z = pp.z + dz / d * nd;
        double gy = groundY(w, x, z, pp.y);
        setPos(k, new Vec3d(x, Double.isNaN(gy) ? pp.y : gy, z));
        k.glitch = 10;
    }

    /** One tick of normal behaviour (also fades it out when mode == LEAVE). */
    public static void lurk(Watcher k, BlockView w, Vec3d pp, Vec3d eye, Vec3d look, double trauma, Random R) {
        k.age++;
        double dx = pp.x - k.pos.x, dz = pp.z - k.pos.z;
        double dist = Math.max(0.01, Math.sqrt(dx * dx + dz * dz));
        k.yaw = Math.toDegrees(Math.atan2(-dx, dz));
        k.dist = dist;
        Vec3d to = new Vec3d(k.pos.x, k.pos.y + 1.4, k.pos.z).subtract(eye).normalize();
        double dot = look.dotProduct(to);
        k.seen = dot > 0.82 && dist < 70;

        if (k.mode == Watcher.LEAVE) { k.alpha -= 0.035f; return; }
        k.alpha = Math.min(1f, k.alpha + 0.02f);

        double lookYaw = Math.toDegrees(Math.atan2(-look.x, look.z));
        double nx = k.pos.x, nz = k.pos.z;
        boolean creep = true;

        switch (k.idleKind) {
            case 0:
                if (--k.idleTimer <= 0) pickIdle(k, w, pp, trauma, dist, R);
                break;
            case 2: { // in your face
                creep = false;
                Vec3d f = spot(w, pp.x, pp.y, pp.z, lookYaw, 1.9);
                if (f != null) setPos(k, f);
                if (--k.idleTicks <= 0 || f == null) {
                    if (k.home != null) setPos(k, k.home);
                    k.idleKind = 0;
                    k.idleTimer = 120 + R.nextInt(160);
                    k.still = false;
                    k.event++;
                    k.eventKind = 3;
                }
                nx = k.pos.x;
                nz = k.pos.z;
                break;
            }
            case 3: // standing perfectly still
                creep = false;
                k.still = true;
                if (--k.idleTicks <= 0) { k.idleKind = 0; k.still = false; k.idleTimer = 40 + R.nextInt(100); }
                break;
            case 4: { // circling you
                creep = false;
                double ang = Math.atan2(k.pos.z - pp.z, k.pos.x - pp.x) + k.circleDir * 0.003;
                nx = pp.x + Math.cos(ang) * dist;
                nz = pp.z + Math.sin(ang) * dist;
                if (--k.idleTicks <= 0) { k.idleKind = 0; k.idleTimer = 60 + R.nextInt(120); }
                break;
            }
            default:
                k.idleKind = 0;
        }

        if (creep) {
            double progress = Math.max(trauma / 100.0, Math.min(1.0, k.age / 6000.0));
            double want = 36 - 30 * progress;
            double step = k.seen ? 0.012 : 0.04;
            if (dist > want) {
                double s = Math.min(step, dist - want);
                nx += dx / dist * s;
                nz += dz / dist * s;
            }
        }
        if (k.idleKind != 2) move(k, w, pp.y, nx, nz);

        if (dist > 85) {
            Vec3d s = spot(w, pp.x, pp.y, pp.z, lookYaw + 180, 30);
            if (s != null) setPos(k, s);
        }

        // staring at it makes it snap closer
        if (dot > 0.93 && dist < 60) k.stare++; else k.stare = Math.max(0, k.stare - 2);
        if (k.stare > 90) {
            k.stare = 0;
            advance(k, w, pp, dist * 0.4);
            k.event++;
            k.eventKind = 4;
        }

        if (k.glitch > 0) k.glitch--;
        else if (R.nextInt(100) == 0) {
            k.glitch = 5 + R.nextInt(8);
            k.glitchYaw = (R.nextBoolean() ? 1 : -1) * (70 + R.nextInt(40));
        }
    }

    private static void pickIdle(Watcher k, BlockView w, Vec3d pp, double trauma, double dist, Random R) {
        int r = R.nextInt(100);
        k.still = false;
        if (r < 28) {
            k.idleTimer = 60 + R.nextInt(100);
        } else if (r < 46) { // teleport somewhere else around you
            for (int i = 0; i < 6; i++) {
                double d = MathHelper.clamp(dist * (0.75 + R.nextDouble() * 0.4), 9, 60);
                Vec3d s = spot(w, pp.x, pp.y, pp.z, R.nextInt(360), d);
                if (s != null) { setPos(k, s); k.event++; k.eventKind = 1; break; }
            }
            k.idleTimer = 90 + R.nextInt(160);
        } else if (r < 60 && k.age > 400 && trauma >= 20) { // appears in your face, then is gone
            k.home = k.pos;
            k.idleKind = 2;
            k.idleTicks = 14 + R.nextInt(12);
            k.event++;
            k.eventKind = 2;
        } else if (r < 72) {
            k.idleKind = 3;
            k.idleTicks = 60 + R.nextInt(100);
            k.still = true;
            k.pose = R.nextInt(5);
        } else if (r < 84) {
            k.idleKind = 4;
            k.idleTicks = 80 + R.nextInt(100);
            k.circleDir = R.nextBoolean() ? 1 : -1;
        } else if (r < 94) {
            k.pose = R.nextInt(5);
            k.idleTimer = 40 + R.nextInt(80);
        } else { // far away, standing completely still
            Vec3d s = spot(w, pp.x, pp.y, pp.z, R.nextInt(360), 45 + R.nextInt(15));
            if (s != null) { setPos(k, s); k.event++; k.eventKind = 1; }
            k.idleKind = 3;
            k.idleTicks = 120 + R.nextInt(120);
            k.still = true;
        }
    }

    /** One tick of charging at the player. Switches to HOVER on contact. */
    public static void charge(Watcher k, BlockView w, Vec3d pp) {
        k.age++;
        k.chargeTicks++;
        k.alpha = Math.min(1f, k.alpha + 0.05f);
        double dx = pp.x - k.pos.x, dz = pp.z - k.pos.z;
        double dist = Math.max(0.01, Math.sqrt(dx * dx + dz * dz));
        k.yaw = Math.toDegrees(Math.atan2(-dx, dz));
        k.dist = dist;
        k.seen = true;
        double speed = 0.30 + 0.45 * Math.min(1.0, k.chargeTicks / 70.0);
        if (dist > 1.9) {
            double s = Math.min(speed, dist - 1.5);
            move(k, w, pp.y, k.pos.x + dx / dist * s, k.pos.z + dz / dist * s);
        } else {
            k.prev = k.pos;
        }
        if (dist <= 2.0 || k.chargeTicks > 240) k.mode = Watcher.HOVER;
    }

    /** Stays a few blocks behind the possessed player. */
    public static void hover(Watcher k, BlockView w, Vec3d pp, float playerYaw, Random R) {
        double dx = pp.x - k.pos.x, dz = pp.z - k.pos.z;
        k.yaw = Math.toDegrees(Math.atan2(-dx, dz));
        k.dist = Math.sqrt(dx * dx + dz * dz);
        double r = Math.toRadians(playerYaw + 180);
        Vec3d t = new Vec3d(pp.x - Math.sin(r) * 3.2, pp.y, pp.z + Math.cos(r) * 3.2);
        k.prev = k.pos;
        k.pos = k.pos.lerp(t, 0.35);
        k.alpha = 1f;
        k.age++;
        k.seen = true;
        if (k.glitch > 0) k.glitch--;
        else if (R.nextInt(4) == 0) { k.glitch = 3; k.glitchYaw = R.nextBoolean() ? 90 : -90; }
    }
}
