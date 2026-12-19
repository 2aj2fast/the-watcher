package com.watcher;

import java.util.*;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.client.gui.screen.GameMenuScreen;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.option.GameOptions;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

/** The brain of the mod: the Watcher, the trauma meter, the scare director and the Breaking Point. */
public final class Haunt {
    private Haunt() {}

    public static final Random R = new Random();

    public static class Watcher {
        public static final int LURK = 0, CHARGE = 1, HOVER = 2, LEAVE = 3;
        public Vec3d pos, prev;
        public int mode = LURK, age = 0, life, stare = 0, glitch = 0, chargeTicks = 0;
        public float alpha = 0f;
        public double yaw = 0, glitchYaw = 0;
        public Watcher(Vec3d p, int life) { this.pos = p; this.prev = p; this.life = life; }
    }

    public static class Ghost {
        public Vec3d pos;
        public int life, age, seen;
        public double yaw;
        public boolean peek, frantic;
    }

    private static class Task {
        int t; final Runnable r;
        Task(int t, Runnable r) { this.t = t; this.r = r; }
    }

    // ===== state read by HUD / renderer =====
    public static double trauma = 0;
    public static boolean enabled = true, safeMode = false;
    public static Watcher watcher;
    public static final List<Ghost> ghosts = new ArrayList<>();
    public static int bp = 0;                 // 0 normal | 1 charging | 2 possessed | 3 aftermath
    public static int bpTicks = 0;
    public static float shake = 0f;
    public static int faceTicks = 0;
    public static long faceSeed = 1;
    public static int flashRed = 0, flashWhite = 0, blackout = 0, staticTicks = 0, panic = 0;
    public static int time = 0;
    public static double wDist = 99;

    // ===== private state =====
    private static ClientWorld lastWorld;
    private static boolean wSeen = false;
    private static int cooldown = 1200, calm = 0, sinceScare = 0, scareTimer = 300;
    private static int possessLen = 480, nextFace = 40, nextNoise = 20, nextText = 60;
    private static int goalKind = 0, wanderTimer = 0, strafe = 0, attackCd = 0, hazardCd = 0;
    private static float wanderYaw = 0;
    private static Entity victim;
    private static Vec3d goal;
    private static final Deque<Integer> dropQueue = new ArrayDeque<>();
    private static Fx.Buzz buzz;
    private static final List<Task> tasks = new ArrayList<>();

    private static final String[] BP_SOUNDS = {
        "entity.enderman.scream", "entity.ghast.scream", "entity.zombie.ambient", "entity.creeper.primed",
        "entity.wither.ambient", "entity.elder_guardian.curse", "entity.warden.nearby_closest",
        "entity.skeleton.ambient", "entity.spider.ambient", "block.wooden_door.open", "entity.player.hurt",
        "entity.phantom.swoop", "ambient.cave", "entity.enderman.stare", "entity.polar_bear.warning"
    };
    private static final String[] BP_TEXT = {
        "\u00a74\u00a7kXXXXXX\u00a7r \u00a74LOOK AT ME", "\u00a74\u00a7lIT'S YOU", "\u00a7k####\u00a7r \u00a74\u00a7lDON'T WAKE UP",
        "\u00a74\u00a7lBEHIND YOU \u00a7k##", "\u00a74\u00a7lYOU CAN'T LEAVE", "\u00a74\u00a7lWHY ARE YOU RUNNING"
    };

    // ===================================================== main tick

    public static void tick(MinecraftClient mc) {
        ClientWorld w = mc.world;
        ClientPlayerEntity p = mc.player;
        if (w == null || p == null) {
            if (lastWorld != null) { hardReset(mc); lastWorld = null; }
            return;
        }
        if (mc.isPaused()) return;
        if (w != lastWorld) { softReset(mc); lastWorld = w; cooldown = 20 * (40 + R.nextInt(80)); }
        if (!enabled) return;
        time++;
        runTasks();
        if (flashRed > 0) flashRed--;
        if (flashWhite > 0) flashWhite--;
        if (blackout > 0) blackout--;
        if (staticTicks > 0) staticTicks--;
        if (faceTicks > 0) faceTicks--;
        if (panic > 0) panic--;
        shake *= 0.9f;
        if (shake < 0.02f) shake = 0f;
        if (!p.isAlive() || p.isSpectator()) { if (bp != 0) abortBreak(mc); return; }
        if (bp == 0) normalTick(mc, w, p);
        else if (bp == 1) chargeTick(mc, w, p);
        else if (bp == 2) possessTick(mc, w, p);
        else aftermathTick();
        ghostTick(w, p);
        buzzTick(p);
    }

    private static void runTasks() {
        if (tasks.isEmpty()) return;
        List<Task> due = new ArrayList<>();
        for (Task k : tasks) if (--k.t <= 0) due.add(k);
        tasks.removeAll(due);
        for (Task k : due) k.r.run();
    }

    private static void later(int ticks, Runnable r) { tasks.add(new Task(ticks, r)); }

    // ===================================================== normal haunting

    private static void normalTick(MinecraftClient mc, ClientWorld w, ClientPlayerEntity p) {
        sinceScare++;
        if (calm > 0) calm--;

        if (watcher == null) {
            if (calm == 0 && --cooldown <= 0) {
                if (spawn(w, p, 0, false)) cooldown = 20 * (120 + R.nextInt(180));
                else cooldown = 200;
            }
        } else {
            watcherTick(w, p);
        }

        // trauma goes up while it is near, down while you are safe
        if (watcher != null && watcher.mode == Watcher.LURK) {
            double prox = Math.max(0, 1 - wDist / 40.0);
            trauma += (0.008 + 0.05 * prox * prox + (wSeen ? 0.02 : 0)) * watcher.alpha;
        } else if (watcher == null && sinceScare > 160) {
            trauma -= 0.045;
        }

        if (trauma > 50 && time % Math.max(14, (int) (40 - (trauma - 50) * 0.5)) == 0)
            Fx.head("entity.warden.heartbeat", 0.4f + (float) trauma / 200f, 1f);
        if (trauma > 70 && R.nextInt(220) == 0) { shake = Math.max(shake, 1.5f); staticTicks = 4; }

        if (calm == 0 && --scareTimer <= 0) {
            if (watcher != null || trauma > 40) doScare(mc, w, p, -1);
            scareTimer = (int) ((220 + R.nextInt(300)) * (1.0 - trauma / 150.0));
        }

        trauma = MathHelper.clamp(trauma, 0, 100);
        if (trauma >= 100 && calm == 0) startBreak(mc, w, p);
    }

    private static void watcherTick(ClientWorld w, ClientPlayerEntity p) {
        Watcher k = watcher;
        k.age++;
        double dx = p.getX() - k.pos.x, dz = p.getZ() - k.pos.z;
        double dist = Math.max(0.01, Math.sqrt(dx * dx + dz * dz));
        k.yaw = Math.toDegrees(Math.atan2(-dx, dz));
        wDist = dist;
        Vec3d to = new Vec3d(k.pos.x, k.pos.y + 1.2, k.pos.z).subtract(p.getEyePos()).normalize();
        double dot = p.getRotationVec(1f).dotProduct(to);
        wSeen = dot > 0.82 && dist < 70;

        if (k.mode == Watcher.LEAVE) {
            k.alpha -= 0.035f;
            if (k.alpha <= 0) removeWatcher();
            return;
        }
        k.alpha = Math.min(1f, k.alpha + 0.02f);

        // creeps closer over time and as trauma rises; moves slower while you are looking at it
        double progress = Math.max(trauma / 100.0, Math.min(1.0, k.age / 3000.0));
        double want = 36 - 30 * progress;
        double step = wSeen ? 0.012 : 0.04;
        double nx = k.pos.x, nz = k.pos.z;
        if (dist > want) {
            double s = Math.min(step, dist - want);
            nx += dx / dist * s;
            nz += dz / dist * s;
        }
        moveWatcher(w, p, nx, nz);

        if (dist > 85) {
            Vec3d s = spotBehind(w, p, 30, false);
            if (s != null) { k.pos = s; k.prev = s; }
        }

        // staring at it makes it snap closer
        if (dot > 0.93 && dist < 60) k.stare++; else k.stare = Math.max(0, k.stare - 2);
        if (k.stare > 90) {
            k.stare = 0;
            advanceWatcher(w, p, dist * 0.4);
            Fx.head("entity.enderman.stare", 0.7f, 0.7f);
            staticTicks = 8;
            addTrauma(6);
        }

        // random head-snap glitches
        if (k.glitch > 0) k.glitch--;
        else if (R.nextInt(100) == 0) {
            k.glitch = 5 + R.nextInt(8);
            k.glitchYaw = (R.nextBoolean() ? 1 : -1) * (70 + R.nextInt(40));
        }

        if (k.age > k.life) k.mode = Watcher.LEAVE;
    }

    // ===================================================== scare director

    public static void doScare(MinecraftClient mc, ClientWorld w, ClientPlayerEntity p, int force) {
        int max = trauma < 25 ? 6 : trauma < 55 ? 12 : 20;
        int kind = force >= 0 ? force : R.nextInt(max);
        final float yaw = p.getYaw();
        switch (kind) {
            case 0: { // footsteps closing in from behind
                String[] steps = {"block.stone.step", "block.gravel.step", "block.grass.step"};
                final String s = steps[R.nextInt(3)];
                final double back = yaw + 180 + R.nextInt(40) - 20;
                for (int i = 0; i < 7; i++) {
                    final int n = i;
                    later(i * 9, () -> {
                        ClientPlayerEntity q = mc.player;
                        if (q != null) Fx.at(s, offset(q, back, 9 - n * 1.1), 1f, 0.85f + R.nextFloat() * 0.2f);
                    });
                }
                addTrauma(3);
                break;
            }
            case 1: { // a door opens and closes somewhere
                final Vec3d a = offset(p, yaw + R.nextInt(360), 7 + R.nextInt(6));
                Fx.at("block.wooden_door.open", a, 1f, 0.9f);
                later(24 + R.nextInt(20), () -> Fx.at("block.wooden_door.close", a, 1f, 0.9f));
                addTrauma(3);
                break;
            }
            case 2: // cave noise
                Fx.head("ambient.cave", 1f, 0.7f + R.nextFloat() * 0.3f);
                addTrauma(3);
                break;
            case 3: { // breathing right behind you
                final Vec3d b = offset(p, yaw + 180, 2.5);
                for (int i = 0; i < 3; i++) later(i * 30, () -> Fx.at("entity.player.breath", b, 1f, 0.55f));
                addTrauma(4);
                break;
            }
            case 4: // something at the edge of your vision
                addGhost(spot(w, p, yaw + (R.nextBoolean() ? 1 : -1) * (70 + R.nextInt(25)), 8 + R.nextInt(8)), 80, true, false);
                addTrauma(3);
                break;
            case 5: // far-off bell or groan
                if (R.nextBoolean()) Fx.at("block.bell.use", offset(p, yaw + R.nextInt(360), 16), 1f, 0.5f);
                else Fx.at("entity.zombie.ambient", offset(p, yaw + R.nextInt(360), 14), 1f, 0.5f);
                addTrauma(3);
                break;
            case 6: // creeper hiss behind you... then nothing
                Fx.at("entity.creeper.primed", offset(p, yaw + 180 + R.nextInt(30) - 15, 3), 1f, 1f);
                addTrauma(5);
                break;
            case 7: // static burst
                staticTicks = 12;
                Fx.head("entity.enderman.teleport", 0.8f, 0.5f);
                addTrauma(4);
                break;
            case 8: // lights out
                for (int i = 0; i < 3; i++) later(i * 8, () -> blackout = 3);
                Fx.head("block.redstone_torch.burnout", 1f, 0.6f);
                addTrauma(5);
                break;
            case 9: // lightning flash - it is closer in the light
                flashWhite = 6;
                Fx.head("entity.lightning_bolt.thunder", 0.5f, 0.7f);
                advanceWatcher(w, p, 6);
                addTrauma(6);
                break;
            case 10: // heartbeat swell
                panic = 160;
                for (int i = 0; i < 6; i++) later(i * 22, () -> Fx.head("entity.warden.heartbeat", 1f, 1f));
                addTrauma(5);
                break;
            case 11: { // glitched chat message
                String[] lines = {
                    "\u00a7k#####\u00a7r \u00a74do not turn around", "\u00a7k###\u00a7r \u00a7cit is behind you",
                    "\u00a7k####\u00a7r \u00a74i see you", "\u00a7k#####\u00a7r \u00a74stop looking at me",
                    "\u00a77" + p.getName().getString() + " \u00a74was not alone"
                };
                mc.inGameHud.getChatHud().addMessage(Text.literal(lines[R.nextInt(lines.length)]));
                addTrauma(4);
                break;
            }
            case 12: // fake damage
                flashRed = 10;
                shake = 2.5f;
                Fx.head("entity.player.hurt", 1f, 1f);
                addTrauma(6);
                break;
            case 13: // it stares back
                Fx.head("entity.enderman.stare", 1f, 0.6f);
                staticTicks = 10;
                advanceWatcher(w, p, 7);
                addTrauma(7);
                break;
            case 14: // rumble
                for (int i = 0; i < 30; i++) later(i, () -> shake = Math.max(shake, 2.2f));
                Fx.head("entity.warden.nearby_closest", 1f, 0.8f);
                Fx.head("entity.generic.explode", 0.3f, 0.5f);
                addTrauma(7);
                break;
            case 15: // mini jumpscare
                face(5 + R.nextInt(3));
                Fx.head("entity.ghast.scream", 0.8f, 0.5f);
                shake = 3f;
                addTrauma(9);
                break;
            case 16: // whispers all around
                for (int i = 0; i < 5; i++)
                    later(i * 6, () -> {
                        ClientPlayerEntity q = mc.player;
                        if (q != null) Fx.at("entity.enderman.ambient", offset(q, R.nextInt(360), 3 + R.nextInt(4)), 1f, 0.35f + R.nextFloat() * 0.3f);
                    });
                mc.inGameHud.setOverlayMessage(Text.literal("\u00a7k||||||||||||"), false);
                addTrauma(6);
                break;
            case 17: // ring of figures
                for (int i = 0; i < 5; i++) addGhost(spot(w, p, i * 72 + R.nextInt(30), 9), 70, false, false);
                Fx.head("entity.warden.nearby_closer", 1f, 0.8f);
                addTrauma(8);
                break;
            case 18: // it blinks closer
                if (watcher != null) {
                    advanceWatcher(w, p, 9);
                    staticTicks = 6;
                    Fx.head("entity.enderman.teleport", 0.7f, 0.4f);
                } else {
                    addGhost(spot(w, p, yaw + 90, 8), 60, true, false);
                }
                addTrauma(6);
                break;
            default: { // directly behind you - gone when you turn
                Vec3d b = spot(w, p, yaw + 180 + R.nextInt(30) - 15, 2.4);
                addGhost(b, 36, true, false);
                if (b != null) Fx.at("entity.player.breath", b, 1f, 0.5f);
                Fx.head("entity.warden.heartbeat", 1f, 1.2f);
                addTrauma(9);
            }
        }
    }

    private static void addTrauma(double a) {
        trauma = Math.min(100, trauma + a);
        sinceScare = 0;
    }

    public static void face(int ticks) {
        faceTicks = ticks;
        faceSeed = R.nextLong();
    }

    // ===================================================== breaking point

    public static void startBreak(MinecraftClient mc, ClientWorld w, ClientPlayerEntity p) {
        if (bp != 0) return;
        trauma = 100;
        bp = 1;
        bpTicks = 0;
        calm = 0;
        tasks.clear();
        if (watcher == null) {
            if (!spawn(w, p, 26, false)) {
                watcher = new Watcher(offset(p, p.getYaw() + 180, 20), Integer.MAX_VALUE);
                startBuzz();
            }
        }
        Watcher k = watcher;
        k.mode = Watcher.CHARGE;
        k.life = Integer.MAX_VALUE;
        k.chargeTicks = 0;
        k.alpha = Math.max(k.alpha, 0.7f);
        Fx.head("entity.warden.nearby_closest", 1f, 0.7f);
        Fx.head("entity.warden.roar", 0.6f, 0.6f);
        shake = 3f;
        staticTicks = 20;
        flashRed = 10;
        mc.inGameHud.setOverlayMessage(Text.literal("\u00a74\u00a7l\u00a7kXX\u00a7r \u00a74\u00a7lBREAKING POINT \u00a7r\u00a74\u00a7kXX"), false);
    }

    private static void chargeTick(MinecraftClient mc, ClientWorld w, ClientPlayerEntity p) {
        Watcher k = watcher;
        if (k == null) { startPossession(mc, w, p); return; }
        bpTicks++;
        k.chargeTicks++;
        k.age++;
        k.alpha = Math.min(1f, k.alpha + 0.05f);
        double dx = p.getX() - k.pos.x, dz = p.getZ() - k.pos.z;
        double dist = Math.max(0.01, Math.sqrt(dx * dx + dz * dz));
        k.yaw = Math.toDegrees(Math.atan2(-dx, dz));
        wDist = dist;
        wSeen = true;
        trauma = 100;

        double speed = 0.30 + 0.45 * Math.min(1.0, k.chargeTicks / 70.0);
        if (dist > 1.9) {
            double s = Math.min(speed, dist - 1.5);
            moveWatcher(w, p, k.pos.x + dx / dist * s, k.pos.z + dz / dist * s);
        }
        shake = Math.max(shake, (float) Math.min(3.5, 0.5 + k.chargeTicks * 0.04));
        if (R.nextInt(5) == 0) addGhost(spot(w, p, R.nextInt(360), 5 + R.nextInt(8)), 30, false, true);
        if (k.chargeTicks % 14 == 0) Fx.head("entity.vex.charge", 0.9f, 0.5f + Math.min(1f, k.chargeTicks / 90f) * 0.8f);
        if (k.chargeTicks % 8 == 0) Fx.head("entity.warden.heartbeat", 1f, 1.2f);
        if (k.chargeTicks % 30 == 0) staticTicks = 6;

        // you cannot look away from it
        if (dist < 20) {
            float diff = MathHelper.wrapDegrees((float) k.yaw + 180f - p.getYaw());
            p.setYaw(p.getYaw() + MathHelper.clamp(diff, -4f, 4f));
        }
        if (dist <= 2.0 || k.chargeTicks > 240) startPossession(mc, w, p);
    }

    private static void startPossession(MinecraftClient mc, ClientWorld w, ClientPlayerEntity p) {
        bp = 2;
        bpTicks = 0;
        possessLen = 20 * (20 + R.nextInt(9));
        if (watcher != null) watcher.mode = Watcher.HOVER;
        face(16);
        flashWhite = 6;
        shake = 7f;
        staticTicks = 12;
        Fx.head("entity.enderman.scream", 1f, 0.55f);
        Fx.head("entity.ghast.scream", 1f, 0.5f);
        nextFace = 30; nextNoise = 10; nextText = 40; wanderTimer = 0; attackCd = 0; hazardCd = 0;
        dropQueue.clear();
        if (!safeMode && !p.isCreative()) for (int s = 45; s >= 5; s--) dropQueue.add(s);
        pickTarget(w, p);
        mc.inGameHud.setOverlayMessage(Text.literal("\u00a74\u00a7k#####"), false);
    }

    private static void possessTick(MinecraftClient mc, ClientWorld w, ClientPlayerEntity p) {
        bpTicks++;
        trauma = 100;
        if (mc.currentScreen != null && !(mc.currentScreen instanceof ChatScreen) && !(mc.currentScreen instanceof GameMenuScreen))
            mc.setScreen(null);
        GameOptions o = mc.options;
        o.backKey.setPressed(false);
        o.sneakKey.setPressed(false);

        // throw everything on the floor, a couple of slots per tick
        for (int i = 0; i < 2 && !dropQueue.isEmpty(); i++) {
            int s = dropQueue.poll();
            if (mc.interactionManager != null && !p.playerScreenHandler.getSlot(s).getStack().isEmpty())
                mc.interactionManager.clickSlot(p.playerScreenHandler.syncId, s, 1, SlotActionType.THROW, p);
        }

        if (goalKind == 1 && (victim == null || !victim.isAlive() || victim.isRemoved())) pickTarget(w, p);
        if (goalKind == 0 && !safeMode && --hazardCd <= 0) { pickTarget(w, p); hazardCd = 100; }

        float wantYaw, wantPitch = 6f;
        boolean fwd = true, jump = false;
        strafe = (goalKind == 0) ? strafe : 0;

        if (goalKind == 1 && victim != null) {
            double dx = victim.getX() - p.getX(), dz = victim.getZ() - p.getZ();
            double hd = Math.sqrt(dx * dx + dz * dz);
            wantYaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
            wantPitch = (float) -Math.toDegrees(Math.atan2(victim.getEyeY() - p.getEyeY(), hd));
            double d3 = p.distanceTo(victim);
            if (d3 < 2.6) fwd = false;
            if (d3 < 3.3 && --attackCd <= 0 && mc.interactionManager != null) {
                mc.interactionManager.attackEntity(p, victim);
                p.swingHand(Hand.MAIN_HAND);
                attackCd = 8;
            }
            jump = p.horizontalCollision;
        } else if (goalKind == 2 && goal != null) {
            double dx = goal.x - p.getX(), dz = goal.z - p.getZ();
            double hd = Math.sqrt(dx * dx + dz * dz);
            wantYaw = hd < 0.8 ? p.getYaw() : (float) Math.toDegrees(Math.atan2(-dx, dz));
            jump = p.horizontalCollision && !p.isInLava();
            if (hd < 1.0 && p.isOnGround() && !p.isInLava() && --hazardCd <= 0) { pickTarget(w, p); hazardCd = 60; }
        } else {
            if (--wanderTimer <= 0) {
                wanderYaw = p.getYaw() + R.nextInt(240) - 120;
                wanderTimer = 10 + R.nextInt(30);
                strafe = R.nextInt(3) - 1;
            }
            wantYaw = wanderYaw;
            wantPitch = R.nextInt(40) - 10;
            jump = R.nextInt(3) == 0 || p.horizontalCollision;
        }

        float dyaw = MathHelper.wrapDegrees(wantYaw - p.getYaw());
        p.setYaw(p.getYaw() + MathHelper.clamp(dyaw, -30f, 30f));
        float dpit = wantPitch - p.getPitch();
        p.setPitch(MathHelper.clamp(p.getPitch() + MathHelper.clamp(dpit, -10f, 10f), -90f, 90f));
        o.forwardKey.setPressed(fwd);
        o.sprintKey.setPressed(fwd);
        o.jumpKey.setPressed(jump);
        o.leftKey.setPressed(strafe < 0);
        o.rightKey.setPressed(strafe > 0);

        // ---- hallucinations ----
        shake = Math.max(shake, 1.2f);
        if (--nextFace <= 0) {
            face(5 + R.nextInt(5));
            Fx.head(R.nextBoolean() ? "entity.enderman.scream" : "entity.ghast.scream", 0.8f, 0.5f + R.nextFloat() * 0.7f);
            shake = 5f;
            nextFace = 25 + R.nextInt(45);
        }
        if (--nextNoise <= 0) {
            Fx.at(BP_SOUNDS[R.nextInt(BP_SOUNDS.length)], offset(p, R.nextInt(360), 3 + R.nextInt(8)), 1f, 0.5f + R.nextFloat() * 0.8f);
            if (R.nextInt(3) == 0) flashRed = 5;
            staticTicks = Math.max(staticTicks, 6);
            nextNoise = 8 + R.nextInt(18);
        }
        if (--nextText <= 0) {
            mc.inGameHud.setOverlayMessage(Text.literal(BP_TEXT[R.nextInt(BP_TEXT.length)]), false);
            if (R.nextInt(3) == 0) mc.inGameHud.getChatHud().addMessage(Text.literal(BP_TEXT[R.nextInt(BP_TEXT.length)]));
            nextText = 60 + R.nextInt(60);
        }
        if (ghosts.size() < 9 && R.nextInt(5) == 0) addGhost(spot(w, p, R.nextInt(360), 4 + R.nextInt(9)), 30 + R.nextInt(60), false, true);
        if (R.nextInt(40) == 0) blackout = 2;
        if (R.nextInt(25) == 0) flashWhite = 2;

        Watcher k = watcher;
        if (k != null) {
            double dx = p.getX() - k.pos.x, dz = p.getZ() - k.pos.z;
            k.yaw = Math.toDegrees(Math.atan2(-dx, dz));
            wDist = Math.sqrt(dx * dx + dz * dz);
            Vec3d t = offset(p, p.getYaw() + 180, 3.2);
            k.prev = k.pos;
            k.pos = k.pos.lerp(t, 0.35);
            k.alpha = 1f;
            k.glitch = R.nextInt(4) == 0 ? 3 : k.glitch;
            k.glitchYaw = R.nextBoolean() ? 90 : -90;
        }

        if (bpTicks >= possessLen) endBreak(mc);
    }

    private static void endBreak(MinecraftClient mc) {
        releaseKeys(mc);
        dropQueue.clear();
        victim = null;
        goal = null;
        face(10);
        Fx.head("entity.ghast.scream", 1f, 0.4f);
        flashWhite = 10;
        blackout = 45;
        shake = 6f;
        removeWatcher();
        ghosts.clear();
        bp = 3;
        bpTicks = 0;
        calm = 20 * (150 + R.nextInt(120));
        cooldown = 20 * 60;
    }

    private static void aftermathTick() {
        bpTicks++;
        trauma = Math.max(0, trauma - 100.0 / 130.0);
        if (bpTicks < 120 && bpTicks % 22 == 3) Fx.head("entity.player.breath", 1f, 0.6f + 0.1f * R.nextFloat());
        if (bpTicks % 34 == 10) Fx.head("entity.warden.heartbeat", Math.max(0.2f, 1f - bpTicks / 140f), 0.9f);
        if (bpTicks > 150) { bp = 0; trauma = 0; }
    }

    private static void abortBreak(MinecraftClient mc) {
        releaseKeys(mc);
        bp = 0;
        trauma = 0;
        dropQueue.clear();
        removeWatcher();
        ghosts.clear();
        calm = 20 * 60;
    }

    private static void releaseKeys(MinecraftClient mc) {
        GameOptions o = mc.options;
        o.forwardKey.setPressed(false);
        o.backKey.setPressed(false);
        o.leftKey.setPressed(false);
        o.rightKey.setPressed(false);
        o.jumpKey.setPressed(false);
        o.sprintKey.setPressed(false);
        o.sneakKey.setPressed(false);
    }

    // ===================================================== possession targets

    private static void pickTarget(ClientWorld w, ClientPlayerEntity p) {
        victim = null;
        goal = null;
        goalKind = 0;
        if (safeMode) return;
        double best = 64 * 64;
        for (AbstractClientPlayerEntity o : w.getPlayers()) {
            if (o == p || !o.isAlive() || o.isSpectator()) continue;
            double d = o.squaredDistanceTo(p);
            if (d < best) { best = d; victim = o; }
        }
        if (victim != null) { goalKind = 1; return; }
        Vec3d h = findHazard(w, p);
        if (h != null) { goal = h; goalKind = 2; }
    }

    private static Vec3d findHazard(ClientWorld w, ClientPlayerEntity p) {
        BlockPos c = p.getBlockPos();
        BlockPos.Mutable m = new BlockPos.Mutable();
        double best = 1e18;
        Vec3d bestV = null;
        final int rad = 22;
        for (int dx = -rad; dx <= rad; dx++) {
            for (int dz = -rad; dz <= rad; dz++) {
                int d2 = dx * dx + dz * dz;
                if (d2 > rad * rad) continue;
                for (int dy = -10; dy <= 6; dy++) {
                    m.set(c.getX() + dx, c.getY() + dy, c.getZ() + dz);
                    Block b = w.getBlockState(m).getBlock();
                    if (b == Blocks.LAVA || b == Blocks.FIRE || b == Blocks.SOUL_FIRE || b == Blocks.CAMPFIRE
                        || b == Blocks.SOUL_CAMPFIRE || b == Blocks.MAGMA_BLOCK || b == Blocks.CACTUS) {
                        double d = d2 + dy * dy;
                        if (b != Blocks.LAVA) d *= 1.3;
                        if (d < best) { best = d; bestV = new Vec3d(m.getX() + 0.5, m.getY(), m.getZ() + 0.5); }
                    }
                }
            }
        }
        // cliffs: a column whose ground is far below you and does not end in water
        final int cr = 16;
        for (int dx = -cr; dx <= cr; dx++) {
            for (int dz = -cr; dz <= cr; dz++) {
                int d2 = dx * dx + dz * dz;
                if (d2 > cr * cr || d2 < 9) continue;
                double x = c.getX() + dx + 0.5, z = c.getZ() + dz + 0.5;
                double gy = groundY(w, x, z, p.getY());
                if (Double.isNaN(gy) || gy > p.getY() - 7) continue;
                BlockPos land = new BlockPos(MathHelper.floor(x), (int) gy, MathHelper.floor(z));
                if (!w.getFluidState(land).isEmpty() || w.getFluidState(land.down()).isIn(FluidTags.WATER)) continue;
                double d = d2 * 1.8;
                if (d < best) { best = d; bestV = new Vec3d(x, gy, z); }
            }
        }
        return bestV;
    }

    // ===================================================== world helpers

    public static double groundY(ClientWorld w, double x, double z, double near) {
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

    private static Vec3d offset(ClientPlayerEntity p, double yawDeg, double d) {
        double r = Math.toRadians(yawDeg);
        return new Vec3d(p.getX() - Math.sin(r) * d, p.getY(), p.getZ() + Math.cos(r) * d);
    }

    private static Vec3d spot(ClientWorld w, ClientPlayerEntity p, double yawDeg, double d) {
        Vec3d o = offset(p, yawDeg, d);
        double y = groundY(w, o.x, o.z, p.getY());
        return Double.isNaN(y) ? null : new Vec3d(o.x, y, o.z);
    }

    private static Vec3d spotBehind(ClientWorld w, ClientPlayerEntity p, double dist, boolean ahead) {
        for (int i = 0; i < 12; i++) {
            double d = dist > 0 ? dist : 26 + R.nextInt(10);
            double spread = R.nextInt(10) == 0 ? 200 : 80;
            double ang = p.getYaw() + (ahead ? 0 : 180) + (R.nextDouble() - 0.5) * spread;
            Vec3d s = spot(w, p, ang, d);
            if (s != null) return s;
        }
        return null;
    }

    private static void moveWatcher(ClientWorld w, ClientPlayerEntity p, double x, double z) {
        Watcher k = watcher;
        double gy = groundY(w, x, z, p.getY());
        double ty = Double.isNaN(gy) ? p.getY() : gy;
        double ny = k.pos.y + MathHelper.clamp(ty - k.pos.y, -0.6, 0.6);
        k.prev = k.pos;
        k.pos = new Vec3d(x, ny, z);
    }

    private static void advanceWatcher(ClientWorld w, ClientPlayerEntity p, double by) {
        Watcher k = watcher;
        if (k == null || k.mode != Watcher.LURK) return;
        double dx = k.pos.x - p.getX(), dz = k.pos.z - p.getZ();
        double d = Math.max(0.01, Math.sqrt(dx * dx + dz * dz));
        double nd = Math.max(5, d - by);
        double x = p.getX() + dx / d * nd, z = p.getZ() + dz / d * nd;
        double gy = groundY(w, x, z, p.getY());
        Vec3d v = new Vec3d(x, Double.isNaN(gy) ? p.getY() : gy, z);
        k.pos = v;
        k.prev = v;
        k.glitch = 10;
    }

    private static void addGhost(Vec3d pos, int life, boolean peek, boolean frantic) {
        if (pos == null) return;
        Ghost g = new Ghost();
        g.pos = pos;
        g.life = life;
        g.peek = peek;
        g.frantic = frantic;
        ghosts.add(g);
    }

    private static void ghostTick(ClientWorld w, ClientPlayerEntity p) {
        Iterator<Ghost> it = ghosts.iterator();
        while (it.hasNext()) {
            Ghost g = it.next();
            g.age++;
            double dx = p.getX() - g.pos.x, dz = p.getZ() - g.pos.z;
            g.yaw = Math.toDegrees(Math.atan2(-dx, dz));
            Vec3d to = new Vec3d(g.pos.x, g.pos.y + 1.2, g.pos.z).subtract(p.getEyePos()).normalize();
            double dot = p.getRotationVec(1f).dotProduct(to);
            if (g.peek && dot > 0.9) g.seen++; else g.seen = 0;
            if (--g.life <= 0) { it.remove(); continue; }
            if (g.peek && g.seen >= 3) { it.remove(); addTrauma(2); continue; }
            if (g.frantic && R.nextInt(14) == 0) {
                Vec3d s = spot(w, p, R.nextInt(360), 4 + R.nextDouble() * 9);
                if (s != null) g.pos = s;
            }
        }
    }

    // ===================================================== spawning / buzz

    public static boolean spawn(ClientWorld w, ClientPlayerEntity p, double dist, boolean ahead) {
        if (watcher != null) return true;
        Vec3d s = spotBehind(w, p, dist, ahead);
        if (s == null) return false;
        watcher = new Watcher(s, 20 * (110 + R.nextInt(100)));
        startBuzz();
        return true;
    }

    private static void startBuzz() {
        if (buzz != null) return;
        buzz = new Fx.Buzz();
        MinecraftClient.getInstance().getSoundManager().play(buzz);
    }

    private static void endBuzz() {
        if (buzz != null) { buzz.end(); buzz = null; }
    }

    private static void removeWatcher() {
        watcher = null;
        endBuzz();
    }

    private static void buzzTick(ClientPlayerEntity p) {
        if (buzz == null) return;
        Watcher k = watcher;
        if (k == null) { endBuzz(); return; }
        double d = k.pos.distanceTo(p.getPos());
        float close = (float) MathHelper.clamp(1 - d / 50.0, 0, 1);
        float vol = (float) MathHelper.clamp(d / 16.0 + 0.3, 1.0, 3.0) * k.alpha;
        float pitch = 0.5f + 0.5f * close + (float) trauma / 250f;
        if (bp == 1) pitch = 1.0f + Math.min(1f, k.chargeTicks / 80f);
        if (bp == 2) pitch = 1.6f;
        pitch += (R.nextFloat() - 0.5f) * 0.08f * (1f + (float) trauma / 50f);
        buzz.set(k.pos, vol, MathHelper.clamp(pitch, 0.5f, 2.0f));
    }

    // ===================================================== resets + commands

    private static void softReset(MinecraftClient mc) {
        if (bp != 0 && mc != null) releaseKeys(mc);
        removeWatcher();
        ghosts.clear();
        tasks.clear();
        dropQueue.clear();
        victim = null;
        goal = null;
        bp = 0;
        bpTicks = 0;
        shake = 0;
        faceTicks = 0;
        flashRed = 0; flashWhite = 0; blackout = 0; staticTicks = 0; panic = 0;
        calm = 0;
        sinceScare = 0;
        scareTimer = 300;
    }

    public static void hardReset(MinecraftClient mc) {
        softReset(mc);
        trauma = 0;
    }

    public static boolean forceSpawn(MinecraftClient mc) {
        if (mc.world == null || mc.player == null) return false;
        calm = 0;
        return spawn(mc.world, mc.player, 0, false);
    }

    public static void forceScare(MinecraftClient mc) {
        if (mc.world != null && mc.player != null) doScare(mc, mc.world, mc.player, R.nextInt(20));
    }

    public static void forceBreak(MinecraftClient mc) {
        if (mc.world != null && mc.player != null) startBreak(mc, mc.world, mc.player);
    }

    public static void calmDown(MinecraftClient mc) {
        if (bp != 0 && mc != null) releaseKeys(mc);
        bp = 0;
        trauma = 0;
        removeWatcher();
        ghosts.clear();
        tasks.clear();
        dropQueue.clear();
        calm = 20 * 60;
    }
}
