package com.watcher;

import java.util.*;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.lwjgl.glfw.GLFW;

/** Client brain: trauma, the scare director, episodes (VHS / EAS / blood / crash...), Breaking Point, multiplayer glue. */
public final class Haunt {
    private Haunt() {}

    public static final Random R = new Random();

    public static class Ghost {
        public Vec3d pos;
        public int life, age, seen;
        public double yaw;
        public boolean peek, frantic;
        public UUID follow;
    }

    private static class Task {
        int t; final Runnable r;
        Task(int t, Runnable r) { this.t = t; this.r = r; }
    }

    // ===== episodes: self-contained audio/visual "programs" =====
    public static final int EP_NONE = 0, EP_TRACK = 1, EP_EAS = 2, EP_NOSIG = 3, EP_BLOOD = 4, EP_CRASH = 5, EP_REW = 6,
        EP_TUNNEL = 7, EP_CAPTION = 8, EP_CROWD = 9, EP_SWAY = 10, EP_STORM = 11, EP_CENSOR = 12, EP_FLICK = 13,
        EP_WINDOW = 14, EP_FILE = 15;
    public static int ep = 0, epTicks = 0, epLen = 0;
    public static final int[] dripX = new int[48], dripV = new int[48], dripW = new int[48];
    public static String caption = "";
    public static int captionTicks = 0;
    public static float swayAmp = 0f;

    // ===== state read by HUD / renderer =====
    public static double trauma = 0;
    public static boolean enabled = true, safeMode = false, camOverlay = true, vhs = true, windowFx = true;
    public static Watcher watcher;
    public static boolean netActive = false, netDriven = false, shrineNear = false;
    public static final List<Ghost> ghosts = new ArrayList<>();
    public static int bp = 0;                  // 0 normal | 1 charging | 2 possessed | 3 aftermath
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
    private static int cooldown = 1200, calm = 0, sinceScare = 0, scareTimer = 300, lastEvent = 0;
    private static int possessLen = 480, nextFace = 40, nextNoise = 20, nextText = 60;
    private static double pending = 0;                       // trauma waiting to be applied (rate limited)
    private static long stormSaved = 0;
    private static int[] winOrigin;
    private static final Deque<int[]> epQueue = new ArrayDeque<>();
    private static Fx.Buzz buzz;
    private static final List<Task> tasks = new ArrayList<>();

    /** Max trauma that can be applied per tick, from ALL sources. 0.02/tick = 0.4/s, so filling the bar takes 4+ minutes. */
    private static final double DRAIN = 0.02;

    private static final int[] LOW = {0, 1, 2, 3, 4, 5, 25, 26, 30, 31};
    private static final int[] MID = {0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 25, 26, 28, 29, 30, 31, 32, 33, 36};
    private static final int[] HIGH = {6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20, 21, 22, 23, 24, 27, 28, 29, 30, 32, 33, 34, 35, 36, 37};

    private static final String[] BP_SOUNDS = {
        "entity.enderman.scream", "entity.ghast.scream", "entity.zombie.ambient", "entity.creeper.primed",
        "entity.wither.ambient", "entity.elder_guardian.curse", "entity.warden.nearby_closest", "entity.skeleton.ambient",
        "entity.spider.ambient", "block.wooden_door.open", "entity.player.hurt", "entity.phantom.swoop", "ambient.cave",
        "entity.enderman.stare", "entity.polar_bear.warning", "entity.fox.screech", "entity.goat.screaming.ambient",
        "entity.player.death", "entity.villager.death", "entity.ghast.death", "entity.wolf.death", "entity.cat.death",
        "entity.generic.eat", "entity.slime.squish", "block.honey_block.slide", "entity.player.burp", "block.bone_block.break",
        "entity.cow.death", "entity.pig.death", "entity.rabbit.death", "entity.horse.death"
    };
    private static final String[] BP_TEXT = {
        "\u00a74\u00a7kXXXXXX\u00a7r \u00a74LOOK AT ME", "\u00a74\u00a7lIT'S YOU", "\u00a7k####\u00a7r \u00a74\u00a7lDON'T WAKE UP",
        "\u00a74\u00a7lBEHIND YOU \u00a7k##", "\u00a74\u00a7lYOU CAN'T LEAVE", "\u00a74\u00a7lWHY ARE YOU RUNNING",
        "\u00a74\u00a7lTHE TAPE WON'T STOP", "\u00a74\u00a7lSOMEONE ELSE IS WEARING YOU"
    };
    private static final String[] CAPS = {
        "SOMETHING BREATHING", "SCRATCHING FROM INSIDE THE WALL", "WET CHEWING", "A CHILD HUMMING", "BONES CRACKING",
        "SOMEONE SAYS YOUR NAME", "STATIC", "DRAGGING", "GURGLING", "TAPE HISS"
    };
    private static final String[] CAP_SND = {
        "entity.player.breath", "block.gravel.break", "entity.generic.eat", "entity.villager.ambient", "block.bone_block.break",
        "entity.enderman.ambient", "block.beacon.ambient", "item.armor.equip_chain", "entity.slime.squish", "block.beacon.ambient"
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
        if (w != lastWorld) { softReset(mc); lastWorld = w; cooldown = 20 * (40 + R.nextInt(80)); Corpses.reset(); }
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
        Corpses.tick(mc, w);
        if (netActive && time % 10 == 0) sendReport();
        if (time % 20 == 0) shrineScan(w, p);
        if (!p.isAlive() || p.isSpectator()) { if (bp != 0) abortBreak(mc); return; }

        // all trauma goes through one rate limiter
        double d = Math.min(pending, DRAIN);
        pending -= d;
        if (bp == 0) trauma = Math.min(100, trauma + d);

        if (bp == 0) normalTick(mc, w, p);
        else if (bp == 1) chargeTick(mc, w, p);
        else if (bp == 2) possessTick(mc, w, p);
        else aftermathTick();
        episodeTick(mc, w, p);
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

    private static void sendReport() {
        try { ClientPlayNetworking.send(new Net.Report((float) trauma, bp)); } catch (Exception ignored) {}
    }

    // ===================================================== normal haunting

    private static void normalTick(MinecraftClient mc, ClientWorld w, ClientPlayerEntity p) {
        sinceScare++;
        if (calm > 0) calm--;
        Watcher k = watcher;

        if (k == null) {
            wDist = 99;
            wSeen = false;
            if (!netActive && calm == 0 && --cooldown <= 0) {
                if (spawn(w, p, 0, false)) cooldown = 20 * (120 + R.nextInt(180)); else cooldown = 200;
            }
        } else if (netDriven) {
            double dx = p.getX() - k.pos.x, dz = p.getZ() - k.pos.z;
            wDist = Math.max(0.01, Math.sqrt(dx * dx + dz * dz));
            Vec3d to = new Vec3d(k.pos.x, k.pos.y + 1.4, k.pos.z).subtract(p.getEyePos()).normalize();
            wSeen = p.getRotationVec(1f).dotProduct(to) > 0.82 && wDist < 70;
        } else {
            WatcherBrain.lurk(k, w, p.getPos(), p.getEyePos(), p.getRotationVec(1f), trauma, R);
            wDist = k.dist;
            wSeen = k.seen;
            if (k.event != lastEvent) { lastEvent = k.event; onWatcherEvent(k.eventKind); }
            if (k.mode == Watcher.LURK && k.age > k.life) k.mode = Watcher.LEAVE;
            if (k.mode == Watcher.LEAVE && k.alpha <= 0) removeWatcher();
        }

        // trauma in
        k = watcher;
        if (shrineNear) {
            trauma -= 0.06;                              // the shrine calms you
            pending = 0;
        } else if (k != null && k.mode != Watcher.LEAVE) {
            double wt = (netDriven && k.focus != null && !k.focus.equals(p.getUuid())) ? 0.4 : 1.0;
            double prox = Math.max(0, 1 - wDist / 40.0);
            pending = Math.min(40, pending + (0.006 + 0.03 * prox * prox + (wSeen ? 0.012 : 0)) * k.alpha * wt);
        } else if (k == null && sinceScare > 160) {
            trauma -= 0.03;                              // slow natural recovery
        }

        if (trauma > 50 && time % Math.max(14, (int) (40 - (trauma - 50) * 0.5)) == 0)
            Fx.head("entity.warden.heartbeat", 0.4f + (float) trauma / 200f, 1f);
        if (trauma > 70 && R.nextInt(220) == 0) { shake = Math.max(shake, 1.5f); staticTicks = 4; }

        // scare director (the server drives it in multiplayer)
        if (!netActive && calm == 0 && !shrineNear && --scareTimer <= 0) {
            if (watcher != null || trauma > 40) doScare(mc, w, p, -1);
            scareTimer = (int) ((130 + R.nextInt(200)) * (1.0 - trauma / 200.0));
        }

        trauma = MathHelper.clamp(trauma, 0, 100);
        if (trauma >= 100 && calm == 0 && !shrineNear) startBreak(mc, w, p);
    }

    private static void onWatcherEvent(int kind) {
        Watcher k = watcher;
        if (k == null) return;
        switch (kind) {
            case 1:
                staticTicks = Math.max(staticTicks, 5);
                Fx.at("entity.enderman.teleport", k.pos, 0.6f, 0.4f);
                break;
            case 2: // appeared in your face
                staticTicks = 10;
                flashWhite = 2;
                shake = Math.max(shake, 3f);
                Fx.head("entity.enderman.stare", 1f, 0.55f);
                Fx.head("entity.warden.heartbeat", 1f, 1.2f);
                addTrauma(9);
                break;
            case 3: // gone again
                staticTicks = 8;
                Fx.head("entity.enderman.teleport", 0.8f, 0.3f);
                break;
            default: // 4: stared at it too long
                Fx.head("entity.enderman.stare", 0.7f, 0.7f);
                staticTicks = 8;
                addTrauma(6);
        }
    }

    private static void shrineScan(ClientWorld w, ClientPlayerEntity p) {
        if (ModBlocks.BASIN == null) return;
        BlockPos c = p.getBlockPos();
        BlockPos.Mutable m = new BlockPos.Mutable();
        boolean found = false;
        outer:
        for (int dx = -9; dx <= 9; dx++)
            for (int dz = -9; dz <= 9; dz++)
                for (int dy = -5; dy <= 5; dy++) {
                    m.set(c.getX() + dx, c.getY() + dy, c.getZ() + dz);
                    if (w.getBlockState(m).getBlock() == ModBlocks.BASIN) { found = true; break outer; }
                }
        if (found && !shrineNear) caption("[ THE AIR IS STILL HERE ]", 90);
        shrineNear = found;
    }

    // ===================================================== scares

    private static void addTrauma(double a) {
        pending = Math.min(40, pending + a * 0.6);
        sinceScare = 0;
    }

    public static void caption(String s, int ticks) {
        caption = s;
        captionTicks = ticks;
    }

    private static void chat(MinecraftClient mc, String s) { mc.inGameHud.getChatHud().addMessage(Text.literal(s)); }

    public static void face(int ticks) {
        faceTicks = ticks;
        faceSeed = R.nextLong();
    }

    private static boolean isEpisodeScare(int k) {
        return k == 23 || k == 24 || k == 25 || k == 26 || k == 27 || k == 28 || k == 29 || k == 34 || k == 35 || k == 36 || k == 37;
    }

    private static PlayerEntity otherPlayer(ClientWorld w, ClientPlayerEntity p) {
        List<PlayerEntity> c = new ArrayList<>();
        for (PlayerEntity o : w.getPlayers()) if (o != p && !o.isSpectator() && o.squaredDistanceTo(p) < 80 * 80) c.add(o);
        return c.isEmpty() ? null : c.get(R.nextInt(c.size()));
    }

    public static void doScare(MinecraftClient mc, ClientWorld w, ClientPlayerEntity p, int force) {
        int[] tier = trauma < 25 ? LOW : trauma < 55 ? MID : HIGH;
        int kind = force >= 0 ? force : tier[R.nextInt(tier.length)];
        if (isEpisodeScare(kind) && ep != EP_NONE) kind = 3;
        final float yaw = p.getYaw();
        final PlayerEntity other = (kind >= 20 && kind <= 22) ? otherPlayer(w, p) : null;
        if (kind >= 20 && kind <= 22 && other == null) kind = 19;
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
            case 2:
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
            case 5:
                if (R.nextBoolean()) Fx.at("block.bell.use", offset(p, yaw + R.nextInt(360), 16), 1f, 0.5f);
                else Fx.at("entity.zombie.ambient", offset(p, yaw + R.nextInt(360), 14), 1f, 0.5f);
                addTrauma(3);
                break;
            case 6:
                Fx.at("entity.creeper.primed", offset(p, yaw + 180 + R.nextInt(30) - 15, 3), 1f, 1f);
                addTrauma(5);
                break;
            case 7:
                staticTicks = 12;
                Fx.head("entity.enderman.teleport", 0.8f, 0.5f);
                addTrauma(4);
                break;
            case 8:
                for (int i = 0; i < 3; i++) later(i * 8, () -> blackout = 3);
                Fx.head("block.redstone_torch.burnout", 1f, 0.6f);
                addTrauma(5);
                break;
            case 9: // lightning: it is closer in the light
                flashWhite = 6;
                Fx.head("entity.lightning_bolt.thunder", 0.5f, 0.7f);
                if (watcher != null && !netDriven && watcher.mode == Watcher.LURK) WatcherBrain.advance(watcher, w, p.getPos(), 6);
                addTrauma(6);
                break;
            case 10:
                panic = 160;
                for (int i = 0; i < 6; i++) later(i * 22, () -> Fx.head("entity.warden.heartbeat", 1f, 1f));
                addTrauma(5);
                break;
            case 11: {
                String[] lines = {
                    "\u00a7k#####\u00a7r \u00a74do not turn around", "\u00a7k###\u00a7r \u00a7cit is behind you",
                    "\u00a7k####\u00a7r \u00a74i see you", "\u00a7k#####\u00a7r \u00a74stop looking at me",
                    "\u00a77" + p.getName().getString() + " \u00a74was not alone"
                };
                chat(mc, lines[R.nextInt(lines.length)]);
                addTrauma(4);
                break;
            }
            case 12:
                flashRed = 10;
                shake = 2.5f;
                Fx.head("entity.player.hurt", 1f, 1f);
                addTrauma(6);
                break;
            case 13:
                Fx.head("entity.enderman.stare", 1f, 0.6f);
                staticTicks = 10;
                if (watcher != null && !netDriven && watcher.mode == Watcher.LURK) WatcherBrain.advance(watcher, w, p.getPos(), 7);
                addTrauma(7);
                break;
            case 14:
                for (int i = 0; i < 30; i++) later(i, () -> shake = Math.max(shake, 2.2f));
                Fx.head("entity.warden.nearby_closest", 1f, 0.8f);
                Fx.head("entity.generic.explode", 0.3f, 0.5f);
                addTrauma(7);
                break;
            case 15:
                face(5 + R.nextInt(3));
                Fx.head("entity.ghast.scream", 0.8f, 0.5f);
                shake = 3f;
                addTrauma(9);
                break;
            case 16:
                for (int i = 0; i < 5; i++)
                    later(i * 6, () -> {
                        ClientPlayerEntity q = mc.player;
                        if (q != null) Fx.at("entity.enderman.ambient", offset(q, R.nextInt(360), 3 + R.nextInt(4)), 1f, 0.35f + R.nextFloat() * 0.3f);
                    });
                mc.inGameHud.setOverlayMessage(Text.literal("\u00a7k||||||||||||"), false);
                addTrauma(6);
                break;
            case 17:
                for (int i = 0; i < 5; i++) addGhost(spot(w, p, i * 72 + R.nextInt(30), 9), 70, false, false);
                Fx.head("entity.warden.nearby_closer", 1f, 0.8f);
                addTrauma(8);
                break;
            case 18:
                if (watcher != null && !netDriven) {
                    WatcherBrain.advance(watcher, w, p.getPos(), 9);
                    staticTicks = 6;
                    Fx.head("entity.enderman.teleport", 0.7f, 0.4f);
                } else {
                    addGhost(spot(w, p, yaw + 90, 8), 60, true, false);
                }
                addTrauma(6);
                break;
            case 20: { // a friend turns black
                Ghost g = new Ghost();
                g.follow = other.getUuid();
                g.pos = other.getPos();
                g.life = 90 + R.nextInt(100);
                ghosts.add(g);
                Fx.at("entity.player.breath", other.getPos(), 1f, 0.5f);
                addTrauma(7);
                break;
            }
            case 21: { // you hit them (you didn't)
                Vec3d at = other.getPos();
                Fx.at("entity.player.attack.crit", at, 1f, 1f);
                Fx.at("entity.player.hurt", at, 1f, 1f);
                flashRed = 3;
                chat(mc, "<" + other.getName().getString() + "> why did you hit me");
                addTrauma(7);
                break;
            }
            case 22: { // a very quiet argument
                final String nm = other.getName().getString();
                chat(mc, "<" + nm + "> who are you talking to");
                later(50, () -> chat(mc, "<" + nm + "> stop looking at me like that"));
                later(110, () -> chat(mc, "<" + nm + "> your eyes are wrong"));
                Fx.at("entity.villager.no", other.getPos(), 1f, 0.4f);
                addTrauma(7);
                break;
            }
            case 23: startEpisode(EP_CRASH, 90); addTrauma(6); break;
            case 24: startEpisode(EP_EAS, 90); addTrauma(7); break;
            case 25: startEpisode(EP_CAPTION, 120); addTrauma(4); break;
            case 26: startEpisode(EP_TRACK, 40 + R.nextInt(30)); addTrauma(3); break;
            case 27: startEpisode(EP_REW, 50); addTrauma(5); break;
            case 28: startEpisode(EP_NOSIG, 36); addTrauma(5); break;
            case 29: startEpisode(EP_BLOOD, 120); addTrauma(6); break;
            case 30: { // wet chewing behind you
                final Vec3d b = offset(p, yaw + 180 + R.nextInt(40) - 20, 3);
                for (int i = 0; i < 4; i++) later(i * 8, () -> Fx.at("entity.generic.eat", b, 1f, 0.5f));
                later(34, () -> Fx.at("entity.slime.squish", b, 1f, 0.5f));
                caption("[ WET CHEWING ]", 60);
                addTrauma(4);
                break;
            }
            case 31: { // something being dragged closer
                for (int i = 0; i < 6; i++) {
                    final int n = i;
                    later(i * 12, () -> {
                        ClientPlayerEntity q = mc.player;
                        if (q != null) Fx.at("item.armor.equip_chain", offset(q, yaw + 150, 10 - n * 1.4), 1f, 0.6f);
                    });
                }
                caption("[ SOMETHING DRAGGING ]", 80);
                addTrauma(4);
                break;
            }
            case 32:
                caption("[ WHISPERING: \"" + p.getName().getString().toUpperCase() + "\" ]", 90);
                Fx.at("entity.enderman.ambient", offset(p, yaw + 180, 1.5), 1f, 0.3f);
                addTrauma(5);
                break;
            case 33:
                chat(mc, "\u00a7e\u2588\u2588\u2588\u2588\u2588 joined the game");
                addTrauma(3);
                break;
            case 34: startEpisode(EP_TUNNEL, 100); addTrauma(5); break;
            case 35: startEpisode(EP_CENSOR, 160); addTrauma(6); break;
            case 36: startEpisode(EP_STORM, 60); addTrauma(4); break;
            case 37: startEpisode(EP_FLICK, 100); addTrauma(8); break;
            default: { // 19: directly behind you - gone when you turn
                Vec3d b = spot(w, p, yaw + 180 + R.nextInt(30) - 15, 2.4);
                addGhost(b, 36, true, false);
                if (b != null) Fx.at("entity.player.breath", b, 1f, 0.5f);
                Fx.head("entity.warden.heartbeat", 1f, 1.2f);
                addTrauma(9);
            }
        }
    }

    // ===================================================== episodes

    private static int defLen(int id) {
        switch (id) {
            case EP_EAS: return 90;
            case EP_CRASH: return 100;
            case EP_NOSIG: return 40;
            case EP_BLOOD: return 140;
            case EP_REW: return 60;
            case EP_TUNNEL: return 110;
            case EP_CAPTION: return 130;
            case EP_CROWD: return 140;
            case EP_SWAY: return 140;
            case EP_STORM: return 110;
            case EP_CENSOR: return 140;
            case EP_FLICK: return 100;
            case EP_WINDOW: return 90;
            case EP_FILE: return 90;
            default: return 70;
        }
    }

    public static void startEpisode(int id, int len) {
        endEpisode();
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity p = mc.player;
        ClientWorld w = mc.world;
        if (p == null || w == null) return;
        ep = id;
        epTicks = 0;
        epLen = len;
        switch (id) {
            case EP_BLOOD:
                for (int i = 0; i < dripX.length; i++) { dripX[i] = R.nextInt(1000); dripV[i] = 1 + R.nextInt(4); dripW[i] = 2 + R.nextInt(6); }
                break;
            case EP_CROWD:
                for (int i = 0; i < 8; i++) addGhost(spot(w, p, i * 45 + R.nextInt(20), 11), len + 20, false, false);
                break;
            case EP_STORM:
                stormSaved = w.getTimeOfDay();
                break;
            case EP_CAPTION:
                caption("[ " + CAPS[R.nextInt(CAPS.length)] + " ]", 70);
                break;
            default:
        }
    }

    private static void endEpisode() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (ep == EP_STORM && mc.world != null) mc.world.setTime(mc.world.getTime(), stormSaved + epTicks, true);
        if (ep == EP_WINDOW) windowShake(mc, false);
        ep = EP_NONE;
        epTicks = 0;
        epLen = 0;
    }

    private static void episodeTick(MinecraftClient mc, ClientWorld w, ClientPlayerEntity p) {
        if (captionTicks > 0) captionTicks--;
        if (swayAmp > 0 && ep != EP_SWAY) swayAmp = Math.max(0, swayAmp - 0.05f);
        if (ep == EP_NONE) {
            if (bp == 2 && !epQueue.isEmpty()) { int[] n = epQueue.poll(); startEpisode(n[0], n[1]); }
            return;
        }
        epTicks++;
        switch (ep) {
            case EP_TRACK:
                if (epTicks % 25 == 1) Fx.head("block.beacon.ambient", 0.8f, 0.5f);
                if (epTicks % 12 == 0) staticTicks = Math.max(staticTicks, 3);
                break;
            case EP_EAS:
                if (epTicks % 2 == 0) Fx.head("block.note_block.bit", 0.9f, (epTicks / 2) % 2 == 0 ? 1.78f : 2.0f);
                break;
            case EP_NOSIG:
                if (epTicks % 20 == 1) Fx.head("block.beacon.ambient", 1f, 0.6f);
                break;
            case EP_BLOOD:
                if (epTicks % 22 == 3) Fx.head("entity.slime.squish", 1f, 0.5f + R.nextFloat() * 0.3f);
                if (epTicks % 30 == 5) Fx.head("entity.warden.heartbeat", 1f, 1f);
                shake = Math.max(shake, 0.5f);
                break;
            case EP_CRASH:
                if (epTicks == 1) Fx.head("block.note_block.bell", 1f, 0.7f);
                if (epTicks == epLen - 20) Fx.head("entity.enderman.scream", 0.6f, 0.5f);
                break;
            case EP_REW:
                if (epTicks % 2 == 0) Fx.head("block.note_block.hat", 0.6f, 1.6f + R.nextFloat() * 0.4f);
                break;
            case EP_TUNNEL:
                if (epTicks % 12 == 0) Fx.head("entity.warden.heartbeat", 1f, 1.3f);
                break;
            case EP_CAPTION:
                if (epTicks % 36 == 20) captionScare(p);
                break;
            case EP_CROWD:
                if (epTicks % 25 == 0) {
                    blackout = 2;
                    Fx.at("entity.enderman.ambient", offset(p, R.nextInt(360), 4), 1f, 0.35f);
                    for (Ghost g : ghosts) {
                        Vec3d d = p.getPos().subtract(g.pos);
                        double L = Math.hypot(d.x, d.z);
                        if (L > 3.5) {
                            double nx = g.pos.x + d.x / L * 1.5, nz = g.pos.z + d.z / L * 1.5;
                            double gy = WatcherBrain.groundY(w, nx, nz, p.getY());
                            g.pos = new Vec3d(nx, Double.isNaN(gy) ? g.pos.y : gy, nz);
                        }
                    }
                }
                break;
            case EP_SWAY:
                swayAmp = 1f;
                break;
            case EP_STORM:
                w.setTime(w.getTime(), 18000L, false);
                w.setRainGradient(1f);
                w.setThunderGradient(1f);
                if (epTicks % 45 == 10) { flashWhite = 5; Fx.head("entity.lightning_bolt.thunder", 0.8f, 0.6f); }
                break;
            case EP_FLICK:
                if (epTicks % 11 == 0) { faceTicks = 2; faceSeed = R.nextLong(); }
                break;
            case EP_WINDOW:
                windowShake(mc, true);
                break;
            case EP_FILE:
                if (epTicks == 1) Fx.head("block.note_block.chime", 1f, 0.6f);
                break;
            default:
        }
        if (epTicks >= epLen) endEpisode();
    }

    private static void captionScare(ClientPlayerEntity p) {
        int i = R.nextInt(CAPS.length);
        caption("[ " + CAPS[i] + " ]", 70);
        Fx.at(CAP_SND[i], offset(p, R.nextInt(360), 4 + R.nextInt(5)), 1f, 0.5f);
    }

    public static boolean censorLive() { return ep == EP_CENSOR || bp == 2; }

    private static void windowShake(MinecraftClient mc, boolean on) {
        long h = mc.getWindow().getHandle();
        if (on) {
            if (!windowFx || mc.getWindow().isFullscreen()) return;
            if (winOrigin == null) {
                int[] x = new int[1], y = new int[1];
                GLFW.glfwGetWindowPos(h, x, y);
                winOrigin = new int[]{x[0], y[0]};
            }
            GLFW.glfwSetWindowPos(h, winOrigin[0] + R.nextInt(41) - 20, winOrigin[1] + R.nextInt(41) - 20);
        } else if (winOrigin != null) {
            GLFW.glfwSetWindowPos(h, winOrigin[0], winOrigin[1]);
            winOrigin = null;
        }
    }

    // ===================================================== breaking point

    public static void startBreak(MinecraftClient mc, ClientWorld w, ClientPlayerEntity p) {
        if (bp != 0) return;
        trauma = 100;
        pending = 0;
        bp = 1;
        bpTicks = 0;
        calm = 0;
        tasks.clear();
        endEpisode();
        if (watcher != null && netDriven) { removeWatcher(); netDriven = false; }    // a private phantom takes over for you
        if (watcher == null && !spawn(w, p, 26, false)) {
            watcher = new Watcher(offset(p, p.getYaw() + 180, 20), Integer.MAX_VALUE);
            netDriven = false;
            startBuzz();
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
        startEpisode(EP_TRACK, 200);
        mc.inGameHud.setOverlayMessage(Text.literal("\u00a74\u00a7l\u00a7kXX\u00a7r \u00a74\u00a7lBREAKING POINT \u00a7r\u00a74\u00a7kXX"), false);
        if (netActive) sendReport();
    }

    private static void chargeTick(MinecraftClient mc, ClientWorld w, ClientPlayerEntity p) {
        Watcher k = watcher;
        if (k == null) { startPossession(mc, w, p); return; }
        bpTicks++;
        WatcherBrain.charge(k, w, p.getPos());
        wDist = k.dist;
        wSeen = true;
        trauma = 100;
        shake = Math.max(shake, (float) Math.min(3.5, 0.5 + k.chargeTicks * 0.04));
        if (R.nextInt(5) == 0) addGhost(spot(w, p, R.nextInt(360), 5 + R.nextInt(8)), 30, false, true);
        if (k.chargeTicks % 14 == 0) Fx.head("entity.vex.charge", 0.9f, 0.5f + Math.min(1f, k.chargeTicks / 90f) * 0.8f);
        if (k.chargeTicks % 8 == 0) Fx.head("entity.warden.heartbeat", 1f, 1.2f);
        if (k.dist < 20) {      // you cannot look away from it
            float diff = MathHelper.wrapDegrees((float) k.yaw + 180f - p.getYaw());
            p.setYaw(p.getYaw() + MathHelper.clamp(diff, -4f, 4f));
        }
        if (k.mode == Watcher.HOVER) startPossession(mc, w, p);
    }

    private static void startPossession(MinecraftClient mc, ClientWorld w, ClientPlayerEntity p) {
        endEpisode();
        bp = 2;
        bpTicks = 0;
        possessLen = 20 * (24 + R.nextInt(7));
        if (watcher != null) watcher.mode = Watcher.HOVER;
        face(16);
        flashWhite = 6;
        shake = 7f;
        staticTicks = 12;
        Fx.head("entity.enderman.scream", 1f, 0.55f);
        Fx.head("entity.ghast.scream", 1f, 0.5f);
        nextFace = 30;
        nextNoise = 10;
        nextText = 40;

        // a shuffled playlist of different episodes so it never repeats the same thing
        epQueue.clear();
        List<Integer> pool = new ArrayList<>(List.of(EP_TRACK, EP_EAS, EP_NOSIG, EP_BLOOD, EP_CRASH, EP_REW, EP_TUNNEL, EP_CAPTION,
            EP_CROWD, EP_SWAY, EP_STORM, EP_CENSOR, EP_FLICK, EP_WINDOW, EP_FILE));
        Collections.shuffle(pool, R);
        int sum = 0;
        for (int id : pool) {
            if (sum >= possessLen) break;
            int len = defLen(id);
            epQueue.add(new int[]{id, len});
            sum += len;
        }
        Possess.start(mc, w, p, possessLen);
        mc.inGameHud.setOverlayMessage(Text.literal("\u00a74\u00a7k#####"), false);
        if (netActive) sendReport();
    }

    private static void possessTick(MinecraftClient mc, ClientWorld w, ClientPlayerEntity p) {
        bpTicks++;
        trauma = 100;
        Possess.tick(mc, w, p);

        shake = Math.max(shake, 1.2f);
        if (--nextFace <= 0) {
            face(R.nextInt(3) == 0 ? 2 : 5 + R.nextInt(5));
            Fx.head(R.nextBoolean() ? "entity.enderman.scream" : "entity.ghast.scream", 0.8f, 0.5f + R.nextFloat() * 0.7f);
            shake = 5f;
            nextFace = 25 + R.nextInt(60);
        }
        if (--nextNoise <= 0) {
            Fx.at(BP_SOUNDS[R.nextInt(BP_SOUNDS.length)], offset(p, R.nextInt(360), 3 + R.nextInt(8)), 1f, 0.4f + R.nextFloat() * 0.9f);
            if (R.nextInt(3) == 0) flashRed = 5;
            staticTicks = Math.max(staticTicks, 6);
            nextNoise = 8 + R.nextInt(18);
        }
        if (--nextText <= 0) {
            mc.inGameHud.setOverlayMessage(Text.literal(BP_TEXT[R.nextInt(BP_TEXT.length)]), false);
            if (R.nextInt(3) == 0) chat(mc, BP_TEXT[R.nextInt(BP_TEXT.length)]);
            nextText = 60 + R.nextInt(60);
        }
        if (ghosts.size() < 9 && R.nextInt(5) == 0) addGhost(spot(w, p, R.nextInt(360), 4 + R.nextInt(9)), 30 + R.nextInt(60), false, true);
        if (R.nextInt(40) == 0) blackout = 2;
        if (R.nextInt(25) == 0) flashWhite = 2;

        Watcher k = watcher;
        if (k != null) WatcherBrain.hover(k, w, p.getPos(), p.getYaw(), R);
        if (bpTicks >= possessLen) endBreak(mc);
    }

    private static void endBreak(MinecraftClient mc) {
        Possess.stop(mc);
        endEpisode();
        windowShake(mc, false);
        face(10);
        Fx.head("entity.ghast.scream", 1f, 0.4f);
        flashWhite = 10;
        blackout = 45;
        shake = 6f;
        removeWatcher();
        netDriven = false;
        ghosts.clear();
        bp = 3;
        bpTicks = 0;
        calm = 20 * (150 + R.nextInt(120));
        cooldown = 20 * 60;
        if (netActive) sendReport();
    }

    private static void aftermathTick() {
        bpTicks++;
        trauma = Math.max(0, trauma - 100.0 / 130.0);
        if (bpTicks < 120 && bpTicks % 22 == 3) Fx.head("entity.player.breath", 1f, 0.6f + 0.1f * R.nextFloat());
        if (bpTicks % 34 == 10) Fx.head("entity.warden.heartbeat", Math.max(0.2f, 1f - bpTicks / 140f), 0.9f);
        if (bpTicks > 150) { bp = 0; trauma = 0; if (netActive) sendReport(); }
    }

    private static void abortBreak(MinecraftClient mc) {
        Possess.stop(mc);
        endEpisode();
        windowShake(mc, false);
        bp = 0;
        trauma = 0;
        pending = 0;
        removeWatcher();
        netDriven = false;
        ghosts.clear();
        calm = 20 * 60;
        if (netActive) sendReport();
    }

    // ===================================================== world helpers

    private static Vec3d offset(ClientPlayerEntity p, double yawDeg, double d) {
        double r = Math.toRadians(yawDeg);
        return new Vec3d(p.getX() - Math.sin(r) * d, p.getY(), p.getZ() + Math.cos(r) * d);
    }

    private static Vec3d spot(ClientWorld w, ClientPlayerEntity p, double yawDeg, double d) {
        return WatcherBrain.spot(w, p.getX(), p.getY(), p.getZ(), yawDeg, d);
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
            if (g.follow != null) {
                PlayerEntity o = w.getPlayerByUuid(g.follow);
                if (o == null) { it.remove(); continue; }
                g.pos = o.getPos();
            }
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
        Vec3d s = null;
        for (int i = 0; i < 12 && s == null; i++) {
            double d = dist > 0 ? dist : 26 + R.nextInt(10);
            double spread = R.nextInt(10) == 0 ? 200 : 80;
            s = spot(w, p, p.getYaw() + (ahead ? 0 : 180) + (R.nextDouble() - 0.5) * spread, d);
        }
        if (s == null) return false;
        watcher = new Watcher(s, 20 * (200 + R.nextInt(140)));
        netDriven = false;
        lastEvent = 0;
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

    // ===================================================== multiplayer glue

    public static void onMode(boolean active) {
        if (active == netActive) return;
        netActive = active;
        if (bp == 0) { removeWatcher(); netDriven = false; ghosts.clear(); }
        if (!active) cooldown = 20 * 60;
    }

    public static void onState(Net.State s) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (!netActive || bp != 0 || mc.world == null || mc.player == null || !enabled) return;
        String dim = mc.world.getRegistryKey().getValue().toString();
        if (!s.present() || !dim.equals(s.dim())) {
            if (netDriven) { removeWatcher(); netDriven = false; }
            return;
        }
        if (watcher == null || !netDriven) {
            removeWatcher();
            watcher = new Watcher(new Vec3d(s.x(), s.y(), s.z()), Integer.MAX_VALUE);
            netDriven = true;
            lastEvent = s.event();
            startBuzz();
        }
        Watcher k = watcher;
        k.prev = k.pos;
        k.pos = new Vec3d(s.x(), s.y(), s.z());
        k.yaw = s.yaw();
        k.alpha = s.alpha();
        k.mode = s.mode();
        k.pose = s.pose();
        k.glitch = s.glitch();
        k.still = s.still();
        k.focus = s.focus();
        if (s.event() != lastEvent) { lastEvent = s.event(); onWatcherEvent(s.eventKind()); }
    }

    public static void onScare() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.world == null || mc.player == null || !enabled || bp != 0 || calm > 0 || shrineNear) return;
        doScare(mc, mc.world, mc.player, -1);
    }

    /** An offering was made at a shrine somewhere on the server. */
    public static void cleanse(float amount, boolean banish) {
        if (!enabled) return;
        MinecraftClient mc = MinecraftClient.getInstance();
        Fx.head("block.beacon.power_select", 1f, 0.8f);
        Fx.head("block.amethyst_block.chime", 1f, 0.6f);
        if (bp != 0) return;
        trauma = Math.max(0, trauma - amount);
        pending = 0;
        caption("[ THE TENSION LEAVES YOUR BODY ]", 90);
        if (banish) {
            calm = Math.max(calm, 20 * 90);
            if (watcher != null && !netDriven) watcher.mode = Watcher.LEAVE;
            if (watcher != null && netDriven) { removeWatcher(); netDriven = false; }
            for (Ghost g : ghosts) g.life = Math.min(g.life, 10);
        }
    }

    public static void onDisconnect() {
        netActive = false;
    }

    // ===================================================== resets + commands

    private static void softReset(MinecraftClient mc) {
        if (bp != 0 && mc != null) Possess.stop(mc);
        endEpisode();
        if (mc != null) windowShake(mc, false);
        removeWatcher();
        netDriven = false;
        ghosts.clear();
        tasks.clear();
        epQueue.clear();
        bp = 0;
        bpTicks = 0;
        shake = 0;
        faceTicks = 0;
        flashRed = 0; flashWhite = 0; blackout = 0; staticTicks = 0; panic = 0;
        calm = 0;
        sinceScare = 0;
        scareTimer = 300;
        pending = 0;
        shrineNear = false;
        caption = "";
        captionTicks = 0;
    }

    public static void hardReset(MinecraftClient mc) {
        softReset(mc);
        trauma = 0;
    }

    public static boolean forceSpawn(MinecraftClient mc) {
        if (mc.world == null || mc.player == null || netActive) return false;
        calm = 0;
        return spawn(mc.world, mc.player, 0, false);
    }

    public static void forceScare(MinecraftClient mc) {
        if (mc.world != null && mc.player != null) doScare(mc, mc.world, mc.player, R.nextInt(38));
    }

    public static void forceBreak(MinecraftClient mc) {
        if (mc.world != null && mc.player != null) startBreak(mc, mc.world, mc.player);
    }

    public static void calmDown(MinecraftClient mc) {
        if (bp != 0 && mc != null) Possess.stop(mc);
        endEpisode();
        if (mc != null) windowShake(mc, false);
        bp = 0;
        trauma = 0;
        pending = 0;
        removeWatcher();
        netDriven = false;
        ghosts.clear();
        tasks.clear();
        epQueue.clear();
        calm = 20 * 60;
    }
}
