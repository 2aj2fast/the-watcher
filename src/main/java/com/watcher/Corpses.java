package com.watcher;

import java.util.*;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.decoration.ArmorStandEntity;
import net.minecraft.util.math.Vec3d;

/** Tracks every dead mob/player so they can be covered with a [REDACTED] bar and left in a pool of blood. */
public final class Corpses {
    private Corpses() {}

    public static class Mark {
        public Vec3d pos;
        public float w, h;
        public long born;
        public int seed;
    }

    public static final List<Mark> dead = new ArrayList<>();
    public static final List<Mark> live = new ArrayList<>();
    private static final Set<Integer> seen = new HashSet<>();
    private static final Random R = new Random();

    public static void reset() {
        dead.clear();
        live.clear();
        seen.clear();
    }

    private static Mark mark(Entity e) {
        Mark m = new Mark();
        m.pos = e.getPos();
        m.w = e.getWidth();
        m.h = e.getHeight();
        m.seed = R.nextInt();
        return m;
    }

    public static void tick(MinecraftClient mc, ClientWorld w) {
        long now = Haunt.time;
        for (Entity e : w.getEntities()) {
            if (!(e instanceof LivingEntity le) || e instanceof ArmorStandEntity) continue;
            if (le.isDead() && seen.add(e.getId())) {
                Mark m = mark(e);
                m.born = now;
                dead.add(m);
                Fx.at("entity.slime.squish", e.getPos(), 0.7f, 0.6f);
            }
        }
        if (seen.size() > 3000) seen.clear();
        while (dead.size() > 150) dead.remove(0);
        dead.removeIf(m -> now - m.born > 20000);

        live.clear();
        if (mc.player != null && Haunt.censorLive()) {
            for (Entity e : w.getEntities()) {
                if (e instanceof LivingEntity le && e != mc.player && !le.isDead() && !(e instanceof ArmorStandEntity)
                    && e.squaredDistanceTo(mc.player) < 24 * 24) live.add(mark(e));
            }
        }
    }
}
