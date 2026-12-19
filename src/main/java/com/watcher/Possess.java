package com.watcher;

import java.util.*;
import net.minecraft.block.AbstractFurnaceBlock;
import net.minecraft.block.BarrelBlock;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.block.ChestBlock;
import net.minecraft.block.ShulkerBoxBlock;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.client.gui.screen.GameMenuScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.option.GameOptions;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.decoration.ArmorStandEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

/**
 * Takes over your character during the Breaking Point. The possession is a chain of different "intents"
 * (frenzy, raiding chests, attacking players, attacking mobs) and always ends with trying to destroy yourself.
 */
public final class Possess {
    private Possess() {}

    private static final Random R = new Random();
    public static final int FRENZY = 0, LOOT = 1, PLAYERS = 2, MOBS = 3, SELF = 4;

    private static final Deque<int[]> plan = new ArrayDeque<>();
    private static final Deque<Integer> dropQueue = new ArrayDeque<>();
    private static final Set<BlockPos> looted = new HashSet<>();
    private static int intent = FRENZY, intentLeft = 0;
    private static Entity victim;
    private static Vec3d goal;
    private static boolean goalWater;
    private static BlockPos loot;
    private static int lootStage, lootWait, lootCursor, lootCount;
    private static int wanderTimer, strafe, attackCd, hazardCd;
    private static float wanderYaw;

    public static void start(MinecraftClient mc, ClientWorld w, ClientPlayerEntity p, int total) {
        plan.clear();
        dropQueue.clear();
        looted.clear();
        lootCount = 0;
        victim = null;
        goal = null;
        loot = null;
        intentLeft = 0;
        if (!Haunt.safeMode && !p.isCreative()) for (int s = 45; s >= 5; s--) dropQueue.add(s);
        if (Haunt.safeMode) {
            plan.add(new int[]{FRENZY, total});
        } else {
            List<Integer> mid = new ArrayList<>(List.of(FRENZY, LOOT, PLAYERS, MOBS, FRENZY, LOOT, MOBS));
            Collections.shuffle(mid, R);
            int n = 4 + R.nextInt(2);
            int share = total / (n + 1);
            for (int i = 0; i < n; i++) plan.add(new int[]{mid.get(i), Math.max(40, share - 10 + R.nextInt(30))});
            plan.add(new int[]{SELF, Math.max(120, total - share * n)});
        }
        nextIntent(w, p);
    }

    public static void stop(MinecraftClient mc) {
        GameOptions o = mc.options;
        o.forwardKey.setPressed(false);
        o.backKey.setPressed(false);
        o.leftKey.setPressed(false);
        o.rightKey.setPressed(false);
        o.jumpKey.setPressed(false);
        o.sprintKey.setPressed(false);
        o.sneakKey.setPressed(false);
        o.attackKey.setPressed(false);
        dropQueue.clear();
        plan.clear();
        victim = null;
        goal = null;
        loot = null;
    }

    private static void nextIntent(ClientWorld w, ClientPlayerEntity p) {
        int[] n = plan.poll();
        if (n == null) { intent = FRENZY; intentLeft = 40; return; }
        intent = n[0];
        intentLeft = n[1];
        victim = null;
        goal = null;
        loot = null;
        lootStage = 0;
        lootCursor = 0;
        wanderTimer = 0;
        switch (intent) {
            case LOOT:
                loot = findContainer(w, p);
                if (loot == null) intent = FRENZY;
                break;
            case PLAYERS:
                victim = nearestPlayer(w, p);
                if (victim == null) intent = FRENZY;
                break;
            case MOBS:
                victim = nearestMob(w, p);
                if (victim == null) intent = FRENZY;
                break;
            case SELF:
                findHazard(w, p);
                break;
            default:
        }
    }

    public static void tick(MinecraftClient mc, ClientWorld w, ClientPlayerEntity p) {
        Screen sc = mc.currentScreen;
        boolean lootScreen = intent == LOOT && lootStage >= 1 && sc instanceof HandledScreen;
        if (sc != null && !(sc instanceof ChatScreen) && !(sc instanceof GameMenuScreen) && !lootScreen) mc.setScreen(null);
        GameOptions o = mc.options;
        o.backKey.setPressed(false);

        // throw everything on the floor, a couple of slots per tick
        for (int i = 0; i < 2 && !dropQueue.isEmpty(); i++) {
            int s = dropQueue.poll();
            if (mc.interactionManager != null && !p.playerScreenHandler.getSlot(s).getStack().isEmpty())
                mc.interactionManager.clickSlot(p.playerScreenHandler.syncId, s, 1, SlotActionType.THROW, p);
        }

        if (--intentLeft <= 0) nextIntent(w, p);

        float wantYaw = p.getYaw(), wantPitch = 6f;
        boolean fwd = true, jump = false, sneak = false;
        int str = 0;

        switch (intent) {
            case LOOT: {
                if (loot == null) { intentLeft = 0; break; }
                Vec3d c = Vec3d.ofCenter(loot);
                double dx = c.x - p.getX(), dz = c.z - p.getZ(), hd = Math.sqrt(dx * dx + dz * dz);
                double d3 = p.getEyePos().distanceTo(c);
                wantYaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
                wantPitch = (float) -Math.toDegrees(Math.atan2(c.y - p.getEyeY(), hd));
                if (lootStage == 0) {
                    fwd = d3 > 2.4;
                    jump = p.horizontalCollision;
                    if (d3 < 3.8 && mc.interactionManager != null) {
                        mc.interactionManager.interactBlock(p, Hand.MAIN_HAND, new BlockHitResult(c, Direction.UP, loot, false));
                        lootStage = 1;
                        lootWait = 0;
                    }
                } else if (lootStage == 1) {
                    fwd = false;
                    if (mc.currentScreen instanceof HandledScreen && p.currentScreenHandler != p.playerScreenHandler) lootStage = 2;
                    else if (++lootWait > 25) { looted.add(loot); loot = null; intentLeft = Math.min(intentLeft, 5); }
                } else {
                    fwd = false;
                    ScreenHandler h = p.currentScreenHandler;
                    int n = Math.max(0, h.slots.size() - 36);
                    for (int i = 0; i < 4 && lootCursor < n; i++, lootCursor++) {
                        if (mc.interactionManager != null && !h.getSlot(lootCursor).getStack().isEmpty())
                            mc.interactionManager.clickSlot(h.syncId, lootCursor, 1, SlotActionType.THROW, p);
                    }
                    if (lootCursor >= n) {
                        p.closeHandledScreen();
                        looted.add(loot);
                        lootCount++;
                        lootStage = 0;
                        lootCursor = 0;
                        loot = lootCount < 3 ? findContainer(w, p) : null;
                        if (loot == null) intentLeft = 0;
                    }
                }
                break;
            }
            case PLAYERS:
            case MOBS: {
                if (victim == null || !victim.isAlive() || victim.isRemoved()) {
                    victim = intent == PLAYERS ? nearestPlayer(w, p) : nearestMob(w, p);
                    if (victim == null) { intentLeft = 0; break; }
                }
                double dx = victim.getX() - p.getX(), dz = victim.getZ() - p.getZ(), hd = Math.sqrt(dx * dx + dz * dz);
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
                break;
            }
            case SELF: {
                if (goal == null) {
                    if (--hazardCd <= 0) { findHazard(w, p); hazardCd = 60; }
                    if (goal == null) { frenzy(p); wantYaw = wanderYaw; wantPitch = R.nextInt(40) - 10; jump = R.nextInt(3) == 0 || p.horizontalCollision; str = strafe; break; }
                }
                double dx = goal.x - p.getX(), dz = goal.z - p.getZ(), hd = Math.sqrt(dx * dx + dz * dz);
                wantYaw = hd < 0.8 ? p.getYaw() : (float) Math.toDegrees(Math.atan2(-dx, dz));
                jump = p.horizontalCollision && !p.isInLava() && !goalWater;
                sneak = goalWater && p.isTouchingWater();
                if (hd < 1.0 && p.isOnGround() && !p.isInLava() && --hazardCd <= 0) { findHazard(w, p); hazardCd = 60; }
                break;
            }
            default: {
                frenzy(p);
                wantYaw = wanderYaw;
                wantPitch = R.nextInt(60) - 20;
                jump = R.nextInt(3) == 0 || p.horizontalCollision;
                str = strafe;
                if (R.nextInt(4) == 0) p.swingHand(Hand.MAIN_HAND);
            }
        }

        float dyaw = MathHelper.wrapDegrees(wantYaw - p.getYaw());
        p.setYaw(p.getYaw() + MathHelper.clamp(dyaw, -30f, 30f));
        float dpit = wantPitch - p.getPitch();
        p.setPitch(MathHelper.clamp(p.getPitch() + MathHelper.clamp(dpit, -10f, 10f), -90f, 90f));
        o.forwardKey.setPressed(fwd);
        o.sprintKey.setPressed(fwd);
        o.jumpKey.setPressed(jump);
        o.sneakKey.setPressed(sneak);
        o.leftKey.setPressed(str < 0);
        o.rightKey.setPressed(str > 0);
    }

    private static void frenzy(ClientPlayerEntity p) {
        if (--wanderTimer <= 0) {
            wanderYaw = p.getYaw() + R.nextInt(300) - 150;
            wanderTimer = 6 + R.nextInt(24);
            strafe = R.nextInt(3) - 1;
        }
    }

    // ------------------------------------------------------------ finding things

    private static Entity nearestPlayer(ClientWorld w, ClientPlayerEntity p) {
        Entity best = null;
        double bd = 64 * 64;
        for (PlayerEntity o : w.getPlayers()) {
            if (o == p || !o.isAlive() || o.isSpectator()) continue;
            double d = o.squaredDistanceTo(p);
            if (d < bd) { bd = d; best = o; }
        }
        return best;
    }

    private static Entity nearestMob(ClientWorld w, ClientPlayerEntity p) {
        Entity best = null;
        double bd = 24 * 24;
        for (Entity e : w.getEntities()) {
            if (!(e instanceof LivingEntity le) || e == p || e instanceof PlayerEntity || e instanceof ArmorStandEntity || !le.isAlive()) continue;
            double d = e.squaredDistanceTo(p);
            if (d < bd) { bd = d; best = e; }
        }
        return best;
    }

    private static BlockPos findContainer(ClientWorld w, ClientPlayerEntity p) {
        BlockPos c = p.getBlockPos();
        BlockPos.Mutable m = new BlockPos.Mutable();
        BlockPos best = null;
        double bd = 1e18;
        for (int dx = -10; dx <= 10; dx++)
            for (int dz = -10; dz <= 10; dz++)
                for (int dy = -4; dy <= 5; dy++) {
                    m.set(c.getX() + dx, c.getY() + dy, c.getZ() + dz);
                    Block b = w.getBlockState(m).getBlock();
                    if (!(b instanceof ChestBlock || b instanceof BarrelBlock || b instanceof AbstractFurnaceBlock || b instanceof ShulkerBoxBlock)) continue;
                    if (looted.contains(m)) continue;
                    double d = dx * dx + dz * dz + dy * dy;
                    if (d < bd) { bd = d; best = m.toImmutable(); }
                }
        return best;
    }

    /** Lava, fire, magma, cactus, a long drop, or deep water to drown in. Sets goal (or leaves it null). */
    private static void findHazard(ClientWorld w, ClientPlayerEntity p) {
        goal = null;
        goalWater = false;
        BlockPos c = p.getBlockPos();
        BlockPos.Mutable m = new BlockPos.Mutable();
        double best = 1e18;
        final int rad = 22;
        for (int dx = -rad; dx <= rad; dx++) {
            for (int dz = -rad; dz <= rad; dz++) {
                int d2 = dx * dx + dz * dz;
                if (d2 > rad * rad) continue;
                for (int dy = -10; dy <= 6; dy++) {
                    m.set(c.getX() + dx, c.getY() + dy, c.getZ() + dz);
                    Block b = w.getBlockState(m).getBlock();
                    boolean hot = b == Blocks.LAVA || b == Blocks.FIRE || b == Blocks.SOUL_FIRE || b == Blocks.CAMPFIRE
                        || b == Blocks.SOUL_CAMPFIRE || b == Blocks.MAGMA_BLOCK || b == Blocks.CACTUS;
                    boolean wet = false;
                    if (!hot && b == Blocks.WATER) {
                        BlockPos below = m.down(), above = m.up();
                        wet = w.getFluidState(below).isIn(FluidTags.WATER) && w.getFluidState(above).isIn(FluidTags.WATER);
                    }
                    if (!hot && !wet) continue;
                    double d = d2 + dy * dy;
                    if (b != Blocks.LAVA) d *= wet ? 2.5 : 1.3;
                    if (d < best) { best = d; goal = new Vec3d(m.getX() + 0.5, m.getY(), m.getZ() + 0.5); goalWater = wet; }
                }
            }
        }
        final int cr = 16;
        for (int dx = -cr; dx <= cr; dx++) {
            for (int dz = -cr; dz <= cr; dz++) {
                int d2 = dx * dx + dz * dz;
                if (d2 > cr * cr || d2 < 9) continue;
                double x = c.getX() + dx + 0.5, z = c.getZ() + dz + 0.5;
                double gy = WatcherBrain.groundY(w, x, z, p.getY());
                if (Double.isNaN(gy) || gy > p.getY() - 7) continue;
                BlockPos land = new BlockPos(MathHelper.floor(x), (int) gy, MathHelper.floor(z));
                if (!w.getFluidState(land).isEmpty() || w.getFluidState(land.down()).isIn(FluidTags.WATER)) continue;
                double d = d2 * 1.8;
                if (d < best) { best = d; goal = new Vec3d(x, gy, z); goalWater = false; }
            }
        }
    }
}
