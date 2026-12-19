package com.watcher;

import java.util.UUID;
import net.minecraft.util.math.Vec3d;

/** Plain data for the Watcher. Used by both the client (singleplayer) and the server (multiplayer). */
public class Watcher {
    public static final int LURK = 0, CHARGE = 1, HOVER = 2, LEAVE = 3;
    public Vec3d pos, prev, home;
    public int mode = LURK, age = 0, life, stare = 0, glitch = 0, chargeTicks = 0;
    public int pose = 0, event = 0, eventKind = 0, idleKind = 0, idleTimer = 100, idleTicks = 0, circleDir = 1;
    public boolean still = false, seen = false;
    public float alpha = 0f;
    public double yaw = 0, glitchYaw = 0, dist = 99;
    public UUID focus;

    public Watcher(Vec3d p, int life) {
        this.pos = p;
        this.prev = p;
        this.life = life;
    }
}
