package com.watcher;

import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.minecraft.block.AbstractBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.ShapeContext;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemGroups;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.sound.BlockSoundGroup;
import net.minecraft.util.Identifier;
import net.minecraft.util.Rarity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.BlockView;
import net.minecraft.world.World;
import com.mojang.serialization.MapCodec;

/** The Offering Basin: drop items into it and everyone's trauma goes down. */
public final class ModBlocks {
    private ModBlocks() {}

    public static Block BASIN;

    public static class OfferingBasin extends Block {
        public static final MapCodec<OfferingBasin> CODEC = createCodec(OfferingBasin::new);
        private static final VoxelShape OUTLINE = Block.createCuboidShape(0, 0, 0, 16, 8, 16);
        private static final VoxelShape COLLISION = Block.createCuboidShape(0, 0, 0, 16, 4, 16);

        public OfferingBasin(AbstractBlock.Settings settings) { super(settings); }

        @Override
        protected MapCodec<? extends Block> getCodec() { return CODEC; }

        @Override
        protected VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext ctx) { return OUTLINE; }

        @Override
        protected VoxelShape getCollisionShape(BlockState state, BlockView world, BlockPos pos, ShapeContext ctx) { return COLLISION; }

        /** Items that land inside the bowl are swallowed. */
        @Override
        protected void onEntityCollision(BlockState state, World world, BlockPos pos, Entity entity) {
            if (world.isClient() || !(entity instanceof ItemEntity item) || item.isRemoved()) return;
            ItemStack st = item.getStack();
            if (st.isEmpty()) return;
            int per = st.getRarity() == Rarity.COMMON ? 2 : st.getRarity() == Rarity.UNCOMMON ? 4 : st.getRarity() == Rarity.RARE ? 8 : 14;
            int value = st.getCount() * per;
            item.discard();
            ShrineGen.accept((net.minecraft.server.world.ServerWorld) world, pos, value);
        }
    }

    public static void register() {
        Identifier id = Identifier.of("thewatcher", "offering_basin");
        RegistryKey<Block> bk = RegistryKey.of(RegistryKeys.BLOCK, id);
        BASIN = Registry.register(Registries.BLOCK, bk,
            new OfferingBasin(AbstractBlock.Settings.create().registryKey(bk).strength(3.0f, 6.0f).sounds(BlockSoundGroup.STONE).luminance(s -> 5)));
        RegistryKey<Item> ik = RegistryKey.of(RegistryKeys.ITEM, id);
        Item item = Registry.register(Registries.ITEM, ik, new BlockItem(BASIN, new Item.Settings().registryKey(ik).useBlockPrefixedTranslationKey()));
        ItemGroupEvents.modifyEntriesEvent(ItemGroups.FUNCTIONAL).register(entries -> entries.add(item));
    }
}
