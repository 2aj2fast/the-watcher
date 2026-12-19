package com.watcher;

import java.util.*;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.Vec3d;

/**
 * ONE Watcher for the whole server. It picks a focus player, creeps up on them, and everybody sees it.
 * Each player keeps their own trauma (reported by their client) and gets their own scares.
 */
public final class ServerWatcher {
    private ServerWatcher() {}

    private static final Random R = new Random();
    private static final Map<UUID, float[]> rep = new HashMap<>();   // {trauma, bp}
    private static Watcher w;
    private static String dim = "";
    private static int cooldown = 20 * 90, scareTimer = 600, modeTimer = 999, hoverNoBp = 0;
    private static boolean lastActive = false, sentAbsent = true;

    public static void report(UUID id, float trauma, int bp) { rep.put(id, new float[]{trauma, bp}); }
    public static void forceModeBroadcast() { modeTimer = 999; }
    public static void drop(UUID id) { rep.remove(id); }
    public static void banish() {
        if (w != null) w.mode = Watcher.LEAVE;
        cooldown = Math.max(cooldown, 20 * 150);
    }

    private static double traumaOf(UUID id) { float[] r = rep.get(id); return r == null ? 0 : r[0]; }
    private static int bpOf(UUID id) { float[] r = rep.get(id); return r == null ? 0 : (int) r[1]; }

    public static void tick(MinecraftServer server) {
        List<ServerPlayerEntity> players = server.getPlayerManager().getPlayerList();
        boolean active = !players.isEmpty() && (server.isDedicated() || players.size() >= 2);
        if (active != lastActive || ++modeTimer >= 200) {
            modeTimer = 0;
            lastActive = active;
            for (ServerPlayerEntity pl : players) ServerPlayNetworking.send(pl, new Net.Mode(active));
        }
        if (!active) { w = null; return; }

        if (w == null) {
            if (!sentAbsent) {
                for (ServerPlayerEntity pl : players) ServerPlayNetworking.send(pl, absent());
                sentAbsent = true;
            }
            if (--cooldown <= 0) {
                List<ServerPlayerEntity> c = new ArrayList<>();
                for (ServerPlayerEntity pl : players)
                    if (pl.isAlive() && !pl.isSpectator() && bpOf(pl.getUuid()) == 0) c.add(pl);
                if (c.isEmpty()) cooldown = 200; else spawnFor(c.get(R.nextInt(c.size())));
            }
            return;
        }

        // somebody hit their Breaking Point: it turns on them
        if (w.mode == Watcher.LURK) {
            for (ServerPlayerEntity pl : players) {
                if (bpOf(pl.getUuid()) == 1) {
                    w.focus = pl.getUuid();
                    w.mode = Watcher.CHARGE;
                    w.chargeTicks = 0;
                    w.idleKind = 0;
                    w.still = false;
                    break;
                }
            }
        }

        ServerPlayerEntity fp = null;
        for (ServerPlayerEntity pl : players) if (pl.getUuid().equals(w.focus)) fp = pl;
        if (fp == null || !fp.isAlive() || fp.isSpectator()) { finish(players); return; }

        ServerWorld sw = fp.getServerWorld();
        String fdim = sw.getRegistryKey().getValue().toString();
        if (!fdim.equals(dim)) {
            Vec3d s = WatcherBrain.spot(sw, fp.getX(), fp.getY(), fp.getZ(), fp.getYaw() + 180, 28);
            if (s == null) { finish(players); return; }
            WatcherBrain.setPos(w, s);
            dim = fdim;
        }
        UUID fid = fp.getUuid();
        int fbp = bpOf(fid);

        switch (w.mode) {
            case Watcher.CHARGE:
                WatcherBrain.charge(w, sw, fp.getPos());
                if (fbp == 0 && w.chargeTicks > 60) w.mode = Watcher.LEAVE;
                break;
            case Watcher.HOVER:
                WatcherBrain.hover(w, sw, fp.getPos(), fp.getYaw(), R);
                if (fbp == 3 || (fbp == 0 && ++hoverNoBp > 100)) { w.mode = Watcher.LEAVE; hoverNoBp = 0; }
                break;
            default:
                WatcherBrain.lurk(w, sw, fp.getPos(), fp.getEyePos(), fp.getRotationVec(1f), traumaOf(fid), R);
                if (w.mode == Watcher.LURK && w.age > w.life) w.mode = Watcher.LEAVE;
        }
        if (w.mode == Watcher.LEAVE && w.alpha <= 0) { finish(players); return; }

        // individual scares: each player gets their own, at their own time
        if (--scareTimer <= 0) {
            scareTimer = 500 + R.nextInt(700);
            List<ServerPlayerEntity> c = new ArrayList<>();
            for (ServerPlayerEntity pl : players) if (bpOf(pl.getUuid()) == 0 && pl.isAlive()) c.add(pl);
            if (!c.isEmpty()) ServerPlayNetworking.send(c.get(R.nextInt(c.size())), new Net.Scare(0));
        }

        Net.State st = new Net.State(true, w.mode, w.pos.x, w.pos.y, w.pos.z, w.yaw, w.alpha, w.pose,
            w.event, w.eventKind, w.glitch, w.still, dim, w.focus);
        for (ServerPlayerEntity pl : players) ServerPlayNetworking.send(pl, st);
        sentAbsent = false;
    }

    private static Net.State absent() {
        return new Net.State(false, 0, 0, 0, 0, 0, 0f, 0, 0, 0, 0, false, "", null);
    }

    private static void finish(List<ServerPlayerEntity> players) {
        w = null;
        cooldown = 20 * (150 + R.nextInt(200));
        for (ServerPlayerEntity pl : players) ServerPlayNetworking.send(pl, absent());
        sentAbsent = true;
    }

    private static void spawnFor(ServerPlayerEntity pl) {
        ServerWorld sw = pl.getServerWorld();
        for (int i = 0; i < 12; i++) {
            double ang = pl.getYaw() + 180 + (R.nextDouble() - 0.5) * 80;
            Vec3d s = WatcherBrain.spot(sw, pl.getX(), pl.getY(), pl.getZ(), ang, 26 + R.nextInt(10));
            if (s != null) {
                w = new Watcher(s, 20 * (200 + R.nextInt(140)));
                w.focus = pl.getUuid();
                dim = sw.getRegistryKey().getValue().toString();
                return;
            }
        }
        cooldown = 200;
    }
}
