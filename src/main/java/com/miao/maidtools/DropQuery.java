package com.miao.maidtools;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Answers "which blocks can give me this item?" - needed for chance-based drops.
 *
 * Block.getDrops() ROLLS the loot table: calling it once on oak leaves usually returns only
 * saplings/sticks, and an apple appears roughly one call in 200. The old code decided both the
 * target item and whether a block "matches" from a single roll, so asking for an apple almost
 * never worked, and when it did the counter advanced even on rolls that yielded nothing.
 *
 * Here we roll the loot table repeatedly and remember which items showed up, which approximates
 * the loot table's item SET without hardcoding anything (works for modded blocks too).
 */
public final class DropQuery {

    private static final Logger LOGGER = LogManager.getLogger("maid_ai_tools");
    /** Rolls per block when looking for possible drops. Rare drops need many samples. */
    private static final int SAMPLE_ROLLS = 48;
    /** Common alternate drops of the vanilla leaves, used as a cheap pre-check. */
    private static final java.util.Set<Item> LEAF_BYPRODUCTS = java.util.Set.of(
            net.minecraft.world.item.Items.APPLE,
            net.minecraft.world.item.Items.STICK);

    private DropQuery() {
    }

    /** Vanilla leaves states, for the fruit-byproduct rule. */
    public static boolean isLeaves(BlockState state) {
        return state.is(net.minecraft.tags.BlockTags.LEAVES);
    }

    /**
     * Could this block possibly drop {@code item} with this tool?
     *
     * Fast paths first (exact block item, leaves byproducts), then repeated loot rolls. The result
     * is probabilistic by nature, so a false negative is still possible for extremely rare drops;
     * that only means she keeps looking instead of reporting a wrong "nothing here".
     */
    public static boolean canDrop(ServerLevel level, BlockState state, BlockPos samplePos,
            Entity breaker, ItemStack tool, Item item) {
        if (item == null) {
            return true;
        }
        // The block's own item form is always a candidate (stone -> cobblestone is handled by rolls).
        if (state.getBlock().asItem() == item) {
            return true;
        }
        if (isLeaves(state) && LEAF_BYPRODUCTS.contains(item)) {
            // Shears would harvest the leaf block itself, but that is a TOOL choice problem, not a
            // property of the block: with bare hands or a fortune tool these leaves DO drop fruit.
            // Saying "no" here would make her refuse to collect apples whenever she holds shears.
            return true;
        }
        // Sampling with shears / silk touch would report "only the block itself", so use a neutral
        // (empty) tool to learn what the block can drop at all.
        ItemStack probe = isSelfHarvestTool(tool) ? ItemStack.EMPTY : tool;
        return sampleDrops(level, state, samplePos, breaker, probe).contains(item);
    }

    /** Shears or a silk-touch tool: they replace drops with the block itself. */
    public static boolean isSelfHarvestTool(ItemStack tool) {
        if (tool == null || tool.isEmpty()) {
            return false;
        }
        if (tool.getItem() instanceof net.minecraft.world.item.ShearsItem) {
            return true;
        }
        return tool.getEnchantments().keySet().stream()
                .anyMatch(holder -> holder.is(net.minecraft.world.item.enchantment.Enchantments.SILK_TOUCH));
    }

    /**
     * Items observed over {@link #SAMPLE_ROLLS} loot rolls, so chance-based drops are included.
     * Never throws: an empty set means "unknown", not "definitely drops nothing".
     */
    public static java.util.Set<Item> sampleDrops(ServerLevel level, BlockState state, BlockPos samplePos,
            Entity breaker, ItemStack tool) {
        java.util.Set<Item> found = new java.util.HashSet<>();
        try {
            for (int i = 0; i < SAMPLE_ROLLS; i++) {
                List<ItemStack> drops = Block.getDrops(state, level, samplePos, null, breaker, tool);
                for (ItemStack stack : drops) {
                    if (!stack.isEmpty()) {
                        found.add(stack.getItem());
                    }
                }
            }
        } catch (Exception exception) {
            LOGGER.debug("drop sampling failed for {}: {}",
                    BuiltInRegistries.BLOCK.getKey(state.getBlock()), exception.getMessage());
        }
        return found;
    }

    /** True when this item is something she should COLLECT from blocks rather than MINE as a block. */
    public static boolean isCollectableItem(ResourceLocation id) {
        Item item = BuiltInRegistries.ITEM.get(id);
        if (item == null || item == net.minecraft.world.item.Items.AIR) {
            return false;
        }
        // A block item with the same id means the request really names a block (iron_ore, oak_log).
        Block asBlock = Block.byItem(item);
        return asBlock == Blocks.AIR;
    }
}
