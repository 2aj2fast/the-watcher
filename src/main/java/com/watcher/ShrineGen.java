package com.watcher;

import java.util.*;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.CandleBlock;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.Heightmap;
import net.minecraft.world.World;
import net.minecraft.world.chunk.WorldChunk;

/**
 * Shrines: one candidate site per 300x300 block cell (about 85% of cells get one), built when the chunk around it
 * first loads near a player. Also handles what happens when something is dropped into the Offering Basin.
 */
public final class ShrineGen {
    private ShrineGen() {}

    private static final int CELL = 300;
    private static final Set<Long> built = new HashSet<>();

    public static void init() {
        ServerTickEvents.END_WORLD_TICK.register(ShrineGen::tick);
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
            dispatcher.register(CommandManager.literal("shrine").executes(ctx -> {
                ServerPlayerEntity pl = ctx.getSource().getPlayer();
                if (pl == null) return 0;
                long seed = ctx.getSource().getWorld().getSeed();
                int gx0 = Math.floorDiv((int) pl.getX(), CELL), gz0 = Math.floorDiv((int) pl.getZ(), CELL);
                List<int[]> sites = new ArrayList<>();
                for (int dx = -2; dx <= 2; dx++)
                    for (int dz = -2; dz <= 2; dz++) {
                        int[] s = site(seed, gx0 + dx, gz0 + dz);
                        if (s != null) sites.add(s);
                    }
                sites.sort(Comparator.comparingDouble(s -> Math.hypot(s[0] - pl.getX(), s[1] - pl.getZ())));
                StringBuilder sb = new StringBuilder("Nearest shrine sites:");
                for (int i = 0; i < Math.min(3, sites.size()); i++) {
                    int[] s = sites.get(i);
                    sb.append("  x=").append(s[0]).append(" z=").append(s[1]).append(" (").append((int) Math.hypot(s[0] - pl.getX(), s[1] - pl.getZ())).append(" blocks)");
                }
                sb.append("  - sites on water or steep ground are skipped");
                final String msg = sb.toString();
                ctx.getSource().sendFeedback(() -> Text.literal(msg), false);
                return 1;
            })));
    }

    /** Where (x,z) the shrine for grid cell (gx,gz) would be, or null if that cell has none. */
    private static int[] site(long seed, int gx, int gz) {
        Random r = new Random(seed ^ (gx * 341873128712L) ^ (gz * 132897987541L) ^ 0x5DEECE66DL);
        if (r.nextInt(100) >= 85) return null;
        int x = gx * CELL + 24 + r.nextInt(CELL - 48), z = gz * CELL + 24 + r.nextInt(CELL - 48);
        // keep the 9x9 footprint inside a single chunk
        int cx = Math.floorDiv(x, 16), cz = Math.floorDiv(z, 16);
        return new int[]{cx * 16 + 4 + r.nextInt(8), cz * 16 + 4 + r.nextInt(8)};
    }

    private static void tick(ServerWorld world) {
        if (world.getRegistryKey() != World.OVERWORLD || world.getTime() % 5 != 0) return;
        long seed = world.getSeed();
        for (ServerPlayerEntity pl : world.getPlayers()) {
            int gx0 = Math.floorDiv((int) pl.getX(), CELL), gz0 = Math.floorDiv((int) pl.getZ(), CELL);
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    int gx = gx0 + dx, gz = gz0 + dz;
                    long key = (long) gx * 1000003L + gz;
                    if (built.contains(key)) continue;
                    int[] s = site(seed, gx, gz);
                    if (s == null) { built.add(key); continue; }
                    int cx = Math.floorDiv(s[0], 16), cz = Math.floorDiv(s[1], 16);
                    if (!world.isChunkLoaded(cx, cz)) continue;
                    WorldChunk chunk = world.getChunk(cx, cz);
                    if (chunk.getInhabitedTime() > 200) { built.add(key); continue; }   // already lived in: leave it alone
                    built.add(key);
                    build(world, s[0], s[1]);
                }
            }
        }
    }

    private static void put(ServerWorld w, int x, int y, int z, BlockState s) {
        w.setBlockState(new BlockPos(x, y, z), s, Block.NOTIFY_LISTENERS);
    }

    private static void build(ServerWorld w, int ox, int oz) {
        // sample the ground over the footprint
        int[] ys = new int[9];
        int n = 0, min = 1000, max = -1000;
        for (int dx = -4; dx <= 4; dx += 4)
            for (int dz = -4; dz <= 4; dz += 4) {
                int gy = w.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, ox + dx, oz + dz);
                BlockState below = w.getBlockState(new BlockPos(ox + dx, gy - 1, oz + dz));
                if (!below.getFluidState().isEmpty() || gy < 40 || gy > 200) return;   // water / lava / odd heights: skip
                ys[n++] = gy;
                min = Math.min(min, gy);
                max = Math.max(max, gy);
            }
        if (max - min > 5) return;
        Arrays.sort(ys);
        int floorY = ys[4] - 1;
        Random r = new Random(((long) ox << 32) ^ oz);

        BlockState bricks = Blocks.POLISHED_BLACKSTONE_BRICKS.getDefaultState();
        BlockState cracked = Blocks.CRACKED_POLISHED_BLACKSTONE_BRICKS.getDefaultState();
        BlockState polished = Blocks.POLISHED_BLACKSTONE.getDefaultState();
        BlockState air = Blocks.AIR.getDefaultState();

        for (int dx = -4; dx <= 4; dx++) {
            for (int dz = -4; dz <= 4; dz++) {
                int x = ox + dx, z = oz + dz, ring = Math.max(Math.abs(dx), Math.abs(dz));
                // clear everything above the floor
                for (int y = floorY + 1; y <= floorY + 8; y++)
                    if (!w.getBlockState(new BlockPos(x, y, z)).isAir()) put(w, x, y, z, air);
                // foundation down to solid ground
                for (int y = floorY - 1; y >= floorY - 12; y--) {
                    BlockPos bp = new BlockPos(x, y, z);
                    BlockState bs = w.getBlockState(bp);
                    if (!bs.isAir() && bs.getFluidState().isEmpty() && !bs.isReplaceable()) break;
                    put(w, x, y, z, Blocks.COBBLED_DEEPSLATE.getDefaultState());
                }
                BlockState floor = ring == 4 ? Blocks.BLACKSTONE.getDefaultState()
                    : ring >= 3 ? (r.nextInt(4) == 0 ? cracked : bricks)
                    : (r.nextInt(5) == 0 ? cracked : polished);
                put(w, x, floorY, z, floor);
            }
        }
        // centre: marker plinth + the basin
        put(w, ox, floorY, oz, Blocks.CRYING_OBSIDIAN.getDefaultState());
        put(w, ox, floorY + 1, oz, ModBlocks.BASIN.getDefaultState());
        // four pillars topped with soul lanterns
        for (int sx = -1; sx <= 1; sx += 2)
            for (int sz = -1; sz <= 1; sz += 2) {
                int px = ox + sx * 3, pz = oz + sz * 3;
                put(w, px, floorY + 1, pz, bricks);
                put(w, px, floorY + 2, pz, Blocks.CHISELED_POLISHED_BLACKSTONE.getDefaultState());
                put(w, px, floorY + 3, pz, bricks);
                put(w, px, floorY + 4, pz, Blocks.CHISELED_POLISHED_BLACKSTONE.getDefaultState());
                put(w, px, floorY + 5, pz, Blocks.SOUL_LANTERN.getDefaultState());
                // candles around the basin
                put(w, ox + sx, floorY + 1, oz + sz, Blocks.BLACK_CANDLE.getDefaultState().with(CandleBlock.CANDLES, 3).with(CandleBlock.LIT, true));
            }
        // skulls at the cardinal points
        put(w, ox + 2, floorY + 1, oz, Blocks.SKELETON_SKULL.getDefaultState());
        put(w, ox - 2, floorY + 1, oz, Blocks.SKELETON_SKULL.getDefaultState());
        put(w, ox, floorY + 1, oz + 2, Blocks.WITHER_SKELETON_SKULL.getDefaultState());
        put(w, ox, floorY + 1, oz - 2, Blocks.SKELETON_SKULL.getDefaultState());
    }

    /** Something was dropped into the Offering Basin: calm everyone down. */
    public static void accept(ServerWorld w, BlockPos pos, int value) {
        float amount = Math.min(70f, value);
        boolean banish = amount >= 30f;
        w.playSound(null, pos, SoundEvents.BLOCK_BEACON_POWER_SELECT, SoundCategory.BLOCKS, 1.0f, 1.0f);
        w.playSound(null, pos, SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.BLOCKS, 1.0f, 0.6f);
        w.spawnParticles(ParticleTypes.END_ROD, pos.getX() + 0.5, pos.getY() + 0.7, pos.getZ() + 0.5, 30, 0.3, 0.3, 0.3, 0.03);
        for (ServerPlayerEntity pl : w.getServer().getPlayerManager().getPlayerList())
            ServerPlayNetworking.send(pl, new Net.Cleanse(amount, banish));
        if (banish) ServerWatcher.banish();
    }
}
