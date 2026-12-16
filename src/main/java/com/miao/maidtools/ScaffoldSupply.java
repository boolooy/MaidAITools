package com.miao.maidtools;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.items.ItemStackHandler;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Gets building material from the surroundings when her backpack is empty.
 *
 * Scaffolding used to just give up with "no-block" whenever she ran out, leaving her stuck at a
 * ledge even though she was standing in a stone cave. Now, before refusing to pillar/bridge, she
 * harvests a few nearby solid blocks (dirt, stone, gravel...) and uses those.
 *
 * Safety rules:
 *  - never touches player-built blocks (PlacedBlockTracker) - she will not dismantle your base,
 *  - only FULL, SOLID, easily replaceable-as-scaffold blocks (no chests, no ores, no farmland),
 *  - only within reach, so she does not wander off the mining route,
 *  - lava-adjacent jobs skip flammable material.
 */
public final class ScaffoldSupply {

    private static final Logger LOGGER = LogManager.getLogger("maid_ai_tools");
    /** How far she looks for material. Kept small so she stays near the job site. */
    private static final int SEARCH_RADIUS = 6;
    private static final int SEARCH_HEIGHT = 4;
    /** Blocks taken per supply run; enough for a few pillars without clearing the hillside. */
    private static final int HARVEST_LIMIT = 8;

    private ScaffoldSupply() {
    }

    /**
     * Tries to put some building blocks into her backpack from the environment.
     *
     * @return how many blocks were obtained (0 = nothing usable nearby).
     */
    public static int resupply(EntityMaid maid, ServerLevel level, boolean avoidFlammable) {
        try {
            if (!Scaffolder.firstBuildingBlock(maid,avoidFlammable).isEmpty()) {
                return 0;   // already has material, nothing to do
            }
            BlockPos origin = maid.blockPosition();
            int obtained = 0;
            // Closest-first so she does not zig-zag across the area.
            List<BlockPos> candidates = BlockPos.betweenClosedStream(
                            origin.offset(-SEARCH_RADIUS, -SEARCH_HEIGHT, -SEARCH_RADIUS),
                            origin.offset(SEARCH_RADIUS, SEARCH_HEIGHT, SEARCH_RADIUS))
                    .map(BlockPos::immutable)
                    .filter(pos -> level.isLoaded(pos))
                    .sorted((a, b) -> Double.compare(a.distSqr(origin), b.distSqr(origin)))
                    .toList();
            for (BlockPos pos : candidates) {
                if (obtained >= HARVEST_LIMIT) {
                    break;
                }
                BlockState state = level.getBlockState(pos);
                if (!isUsableMaterial(state, avoidFlammable) || MiningManager.reservedForMining(maid,state)) {
                    continue;
                }
                if (PlacedBlockTracker.isPlayerPlaced(level.dimension(), pos)) {
                    continue;   // never dismantle the player's builds for scaffolding
                }
                if (!hasSolidNeighbour(level, pos)) {
                    continue;   // avoid shaving off floating/unsupported decorative blocks
                }
                List<ItemStack> drops = Block.getDrops(state, level, pos, level.getBlockEntity(pos),
                        maid, maid.getMainHandItem());
                ItemStack material = null;
                for (ItemStack drop : drops) {
                    if (!drop.isEmpty() && drop.getItem() instanceof BlockItem
                            && Scaffolder.isBuildingBlock(maid,drop)) {
                        material = drop;
                        break;
                    }
                }
                if (material == null) {
                    continue;
                }
                if (!level.destroyBlock(pos, false, maid, 512)) {
                    continue;
                }
                MaidHealing.worked(maid);
                PlacedBlockTracker.forget(level.dimension(), pos);
                ItemStack rest = material.copy();
                ItemStackHandler inv = maid.getMaidInv();
                for (int slot = 0; slot < inv.getSlots() && !rest.isEmpty(); slot++) {
                    rest = inv.insertItem(slot, rest, false);
                }
                if (!rest.isEmpty()) {
                    Block.popResource(level, pos, rest);
                }
                obtained += material.getCount();
            }
            if (obtained > 0) {
                LOGGER.info("scaffold resupply maid={} obtained={} at={}", maid.getUUID(), obtained, origin);
            } else {
                LOGGER.info("scaffold resupply maid={} found nothing at={}", maid.getUUID(), origin);
            }
            return obtained;
        } catch (Exception exception) {
            LOGGER.warn("scaffold resupply failed: {}", exception.getMessage());
            return 0;
        }
    }

    /** Solid, common, full-cube blocks that make a safe pillar/bridge. */
    private static boolean isUsableMaterial(BlockState state, boolean avoidFlammable) {
        Block block = state.getBlock();
        if (state.isAir() || block == Blocks.BEDROCK) {
            return false;
        }
        if (state.getDestroySpeed(null, BlockPos.ZERO) < 0.0F) {
            return false;   // unbreakable
        }
        if (state.hasBlockEntity()) {
            return false;   // chests, furnaces, spawners... never harvest these
        }
        // canOcclude() == full opaque cube: torches/plants/slabs are not usable as pillars, and it
        // needs no level/pos argument (unlike isSolidRender, which NPEs on a null level).
        if (!state.canOcclude()) {
            return false;
        }
        if (block == Blocks.FARMLAND || block == Blocks.DIRT_PATH) {
            return false;   // do not ruin fields
        }
        // Ores are more valuable as items than as scaffolding; skip them.
        if (state.is(net.minecraft.tags.BlockTags.COAL_ORES)
                || state.is(net.minecraft.tags.BlockTags.IRON_ORES)
                || state.is(net.minecraft.tags.BlockTags.GOLD_ORES)
                || state.is(net.minecraft.tags.BlockTags.DIAMOND_ORES)
                || state.is(net.minecraft.tags.BlockTags.EMERALD_ORES)
                || state.is(net.minecraft.tags.BlockTags.LAPIS_ORES)
                || state.is(net.minecraft.tags.BlockTags.REDSTONE_ORES)
                || state.is(net.minecraft.tags.BlockTags.COPPER_ORES)) {
            return false;
        }
        if (avoidFlammable && state.ignitedByLava()) {
            return false;
        }
        // Must yield a block item we can actually place (stone -> cobblestone is fine).
        return block.asItem() instanceof BlockItem || block == Blocks.STONE;
    }

    private static boolean hasSolidNeighbour(ServerLevel level, BlockPos pos) {
        for (var direction : net.minecraft.core.Direction.values()) {
            if (level.getBlockState(pos.relative(direction)).canOcclude()) {
                return true;
            }
        }
        return false;
    }
}
