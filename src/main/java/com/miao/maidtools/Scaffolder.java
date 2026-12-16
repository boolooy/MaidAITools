package com.miao.maidtools;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Minimal scaffolding: when pathing stalls on solid ground, place one block from the maid's
 * backpack in the direction of the target so she can bridge a gap or step up a block.
 *
 * Safety rules (learned from "she places blocks while airborne / climbing / swimming"):
 *  - only when standing on solid ground, not in water/lava, not on a ladder/vine, not moving up/down
 *  - her hitbox must not overlap the target cell
 *  - movement is frozen briefly around the placement (the mob equivalent of sneaking)
 */
public final class Scaffolder {

    private static final Logger LOGGER = LogManager.getLogger("maid_ai_tools");

    /** Why the last pillar attempt failed, for the caller's diagnostics. */
    public static String lastPillarReason = "";

    /** Rate limit for harvesting material, so a hopeless spot is not re-scanned every tick. */
    private static final java.util.Map<EntityMaid, Long> lastResupplyTick = new java.util.WeakHashMap<>();

    private Scaffolder() {
    }

    /**
     * Makes sure she has something to build with, harvesting from the surroundings if not.
     *
     * Previously an empty backpack simply meant "no-block" and she stayed stuck at the ledge.
     * The result is cached briefly: scanning the area every tick would be expensive and would also
     * spam the log when there is genuinely nothing to take.
     */
    private static boolean ensureMaterial(EntityMaid maid, ServerLevel level, boolean avoidFlammable) {
        if (!firstBuildingBlock(maid, avoidFlammable).isEmpty()) {
            return true;
        }
        long now = level.getGameTime();
        if (now - lastResupplyTick.getOrDefault(maid,-1000L) < 100) {
            return false;
        }
        lastResupplyTick.put(maid,now);
        int lastResupplyResult = ScaffoldSupply.resupply(maid, level, avoidFlammable);
        if (lastResupplyResult > 0) {
            lastPillarReason = "resupplied:" + lastResupplyResult;
        }
        return !firstBuildingBlock(maid, avoidFlammable).isEmpty();
    }

    /** @return true if a block was placed and the caller should re-path after a short pause. */
    public static boolean tryPlaceForward(EntityMaid maid, ServerLevel level, BlockPos target) {
        Direction direction = directionTo(maid, target);
        if (direction == null) {
            return false;
        }
        return tryPlaceForward(maid, level, direction);
    }

    /** Same, but with a caller-locked direction so the bridge stays a straight line. */
    public static boolean tryPlaceForward(EntityMaid maid, ServerLevel level, Direction direction) {
        lastPillarReason = "";
        try {
            if (!maid.onGround()) {
                lastPillarReason = "airborne";
                return false;                       // airborne (slow falling / jumping / falling)
            }
            if (maid.isInWater() || maid.isInLava()) {
                lastPillarReason = "in-fluid";
                return false;
            }
            if (maid.onClimbable()) {
                lastPillarReason = "climbing";
                return false;                       // ladders and vines
            }
            Vec3 motion = maid.getDeltaMovement();
            if (Math.abs(motion.y) > 0.15 || motion.horizontalDistanceSqr() > 0.25) {
                lastPillarReason = "moving:" + String.format("%.2f", motion.length());
                return false;                       // moving too fast to place safely
            }
            BlockPos feet = maid.blockPosition();
            // canOcclude() is far too strict (slabs, stairs, mossy/waterlogged blocks all fail), which
            // made her refuse to bridge on perfectly solid underground floors.
            if (footingDepth(level, feet) < 0) {
                lastPillarReason = "no-footing";
                return false;
            }

            if (direction == null || direction.getAxis().isVertical()) {
                return false;
            }
            // Place at FLOOR level (one block below her feet) so the bridge stays level instead of
            // stacking a staircase under her.
            BlockPos cell = feet.below().relative(direction);
            BlockState cellState = level.getBlockState(cell);
            if (!cellState.canBeReplaced()) {
                lastPillarReason = "cell-occupied:" + BuiltInRegistries.BLOCK.getKey(cellState.getBlock());
                return false;
            }
            if (!level.getBlockState(cell.above()).canBeReplaced()) {
                lastPillarReason = "no-headroom";
                return false;   // she must be able to stand in the cell above
            }
            // Sneak-like guarantee: never place a block inside her own hitbox. We only test the inner
            // half of the target cell, because standing at a ledge always grazes the cell edge with a
            // 0.6 wide hitbox, which used to block every placement.
            AABB innerCell = new AABB(cell).contract(0.25, 0.05, 0.25);
            if (maid.getBoundingBox().intersects(innerCell)) {
                lastPillarReason = "hitbox";
                return false;
            }

            var inv = MaidInventory.carried(maid);
            boolean avoidFlammable = lavaNear(level, cell, 3);
            // Out of blocks? Gather some from the surroundings BEFORE refusing to bridge.
            ensureMaterial(maid, level, avoidFlammable);
            int slot = -1;
            for (int i = 0; i < inv.getSlots(); i++) {
                ItemStack stack = inv.getStackInSlot(i);
                if (!isBuildingBlock(maid,stack)) {
                    continue;
                }
                if (avoidFlammable && stack.getItem() instanceof BlockItem blockItem
                        && blockItem.getBlock().defaultBlockState().ignitedByLava()) {
                    continue;   // lava would burn this bridge down
                }
                slot = i;
                break;
            }
            if (slot < 0) {
                lastPillarReason = avoidFlammable ? "no-fireproof-block" : "no-block";
                return false;
            }

            // Freeze her for the placement so she cannot walk into the new block.
            maid.getNavigation().stop();
            maid.setDeltaMovement(0.0, 0.0, 0.0);

            ItemStack stack = inv.getStackInSlot(slot);
            BlockItem blockItem = (BlockItem) stack.getItem();
            if (!level.setBlockAndUpdate(cell, blockItem.getBlock().defaultBlockState())) {
                return false;
            }
            // [Max-favour bonus] 70% chance the scaffolding block is NOT consumed.
            if (!FavorabilityBonus.isMaxLevel(maid)
                    || maid.getRandom().nextFloat() >= FavorabilityBonus.SCAFFOLD_NO_CONSUME_CHANCE) {
                inv.extractItem(slot, 1, false);
            }
            MaidHealing.worked(maid);
            PlacedBlockTracker.recordMaid(level.dimension(), cell);
            LOGGER.info("scaffold maid={} placed={} at={} onGround={} inWater={} climbing={}",
                    maid.getUUID(), BuiltInRegistries.BLOCK.getKey(blockItem.getBlock()), cell,
                    maid.onGround(), maid.isInWater(), maid.onClimbable());
            return true;
        } catch (Exception exception) {
            LOGGER.warn("scaffold failed: {}", exception.getMessage());
            return false;
        }
    }

    /** True when the block directly in front of the maid (toward the target) has no floor under it. */
    public static boolean isGapAhead(ServerLevel level, EntityMaid maid, BlockPos target) {
        Direction direction = directionTo(maid, target);
        if (direction == null) {
            return false;
        }
        BlockPos front = maid.blockPosition().relative(direction);
        if (!level.getBlockState(front).canBeReplaced()) {
            return false;   // solid wall, not a gap
        }
        if (!level.getBlockState(front.below()).canBeReplaced()) {
            return false;   // there is a floor right below: just a step
        }
        // A shallow drop (2-3 blocks) is harmless: slow falling covers it and normal steering can
        // simply walk down. Only a deadly drop counts as a gap worth stopping for.
        return gapDepth(level, maid, target) > 3 || lavaBetween(level, maid, target);
    }

    /** True when she stands on a 1-wide line (at most one neighbour has a floor below). */
    public static boolean isNarrowFooting(ServerLevel level, EntityMaid maid) {
        BlockPos feet = maid.blockPosition();
        int supported = 0;
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            BlockPos side = feet.relative(direction);
            if (!level.getBlockState(side.below()).canBeReplaced()) {
                supported++;
            }
        }
        return supported <= 1;
    }

    /** True when a deadly drop starts within {@code steps} blocks ahead (her own bridge counts). */
    public static boolean gapWithin(ServerLevel level, EntityMaid maid, BlockPos target, int steps) {
        Direction direction = directionTo(maid, target);
        if (direction == null) {
            return false;
        }
        BlockPos base = maid.blockPosition();
        for (int i = 1; i <= steps; i++) {
            BlockPos cell = base.relative(direction, i);
            if (!level.getBlockState(cell).canBeReplaced()) {
                continue;                       // her own bridge / a wall, keep looking further
            }
            if (!level.getBlockState(cell.below()).canBeReplaced()) {
                continue;                       // floor exists here
            }
            BlockPos probe = cell.below();
            int depth = 0;
            while (depth < 8 && level.getBlockState(probe).canBeReplaced()) {
                depth++;
                probe = probe.below();
            }
            if (depth > 3) {
                return true;
            }
        }
        return false;
    }

    /** How many blocks she would fall in front of her (capped at 8). */
    public static int gapDepth(ServerLevel level, EntityMaid maid, BlockPos target) {
        Direction direction = directionTo(maid, target);
        if (direction == null) {
            return 0;
        }
        BlockPos probe = maid.blockPosition().relative(direction).below();
        for (int depth = 1; depth <= 8; depth++) {
            if (level.getBlockState(probe).canOcclude()) {
                return depth;
            }
            probe = probe.below();
        }
        return 8;
    }

    /**
     * Bridging is only justified when the gap is deadly (drop deeper than 3 blocks) or the target
     * itself is far above/below — otherwise normal pathing should handle it.
     */
    /** True when the gap ahead is filled with water — she can swim instead of bridging. */
    public static boolean waterInGap(ServerLevel level, EntityMaid maid, BlockPos target) {
        Direction direction = directionTo(maid, target);
        if (direction == null) {
            return false;
        }
        BlockPos base = maid.blockPosition();
        for (int step = 1; step <= 3; step++) {
            BlockPos cell = base.relative(direction, step);
            for (int down = 1; down <= 6; down++) {
                BlockPos probe = cell.below(down);
                if (level.getBlockState(probe).getFluidState()
                        .is(net.minecraft.tags.FluidTags.WATER)) {
                    return true;
                }
            }
        }
        return false;
    }

    public static boolean shouldBridge(ServerLevel level, EntityMaid maid, BlockPos target) {
        if (waterInGap(level, maid, target)) {
            return false;   // swimming is faster and safer than paving a bridge over the ocean
        }
        if (gapDepth(level, maid, target) > 3) {
            return true;
        }
        if (Math.abs(target.getY() - maid.getY()) > 3.0) {
            return true;
        }
        return lavaBetween(level, maid, target);
    }

    /** Public wrapper: dominant cardinal direction from the maid to the target. */
    public static Direction directionToPublic(EntityMaid maid, BlockPos target) {
        return directionTo(maid, target);
    }

    private static Direction directionTo(EntityMaid maid, BlockPos target) {
        double dx = target.getX() - maid.getX();
        double dz = target.getZ() - maid.getZ();
        if (Math.abs(dx) < 0.01 && Math.abs(dz) < 0.01) {
            return null;
        }
        Direction direction = Direction.getNearest(dx, 0.0, dz);
        return direction.getAxis().isVertical() ? null : direction;
    }

    private static boolean lavaBetween(ServerLevel level, EntityMaid maid, BlockPos target) {
        double dx = target.getX() - maid.getX();
        double dz = target.getZ() - maid.getZ();
        int steps = (int) Math.min(12, Math.ceil(Math.sqrt(dx * dx + dz * dz)));
        if (steps < 1) {
            return false;
        }
        int baseY = (int) Math.floor(maid.getY());
        for (int i = 1; i <= steps; i++) {
            double t = (double) i / steps;
            int x = (int) Math.floor(maid.getX() + dx * t);
            int z = (int) Math.floor(maid.getZ() + dz * t);
            for (int offsetY = -3; offsetY <= 0; offsetY++) {
                BlockPos sample = new BlockPos(x, baseY + offsetY, z);
                if (level.getBlockState(sample).getFluidState()
                        .is(net.minecraft.tags.FluidTags.LAVA)) {
                    return true;
                }
            }
        }
        return false;
    }
    /** True when a ladder, vine or water lies within {@code radius} — pillar-up is then unnecessary. */
    public static boolean hasClimbableOrWaterNearby(ServerLevel level, EntityMaid maid, int radius) {
        BlockPos center = maid.blockPosition();
        for (BlockPos pos : BlockPos.betweenClosed(
                center.offset(-radius, -2, -radius), center.offset(radius, 3, radius))) {
            BlockState state = level.getBlockState(pos);
            if (state.is(net.minecraft.tags.BlockTags.CLIMBABLE)) {
                return true;
            }
            if (!state.getFluidState().isEmpty()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Pillar up one block: lift her first so the cell she stood in becomes free, then fill it.
     * Returns true when she gained one block of height.
     */
    public static boolean tryPillarUp(EntityMaid maid, ServerLevel level, BlockPos target) {
        lastPillarReason = "";
        try {
            if (maid.isInWater() || maid.isInLava() || maid.onClimbable()) {
                return false;
            }
            BlockPos feet = maid.blockPosition();
            // Footing check by collision shape: leaves/slabs/fences do not "occlude" but do support.
            int footingDepth = footingDepth(level, feet);
            if (footingDepth < 0) {
                lastPillarReason = "no-footing:" + BuiltInRegistries.BLOCK.getKey(
                        level.getBlockState(feet.below()).getBlock());
                return false;
            }
            if (footingDepth > 0) {
                // She stands one or more blocks above the ground: fill the gap below her feet first.
                boolean avoidFlammable = lavaNear(level,feet,3);
                ItemStack fill = firstBuildingBlock(maid,avoidFlammable);
                if (fill.isEmpty()) {
                    // No material for the footing either: try the environment before giving up.
                    ensureMaterial(maid, level, lavaNear(level, feet, 3));
                    fill = firstBuildingBlock(maid,avoidFlammable);
                }
                if (fill.isEmpty()) {
                    lastPillarReason = "no-block-for-footing";
                    return false;
                }
                BlockPos target2 = feet.below();
                if (!level.setBlockAndUpdate(target2, ((BlockItem) fill.getItem()).getBlock()
                        .defaultBlockState())) {
                    lastPillarReason = "footing-place-failed";
                    return false;
                }
                consumeOne(maid, fill);
                MaidHealing.worked(maid);
                PlacedBlockTracker.recordMaid(level.dimension(), target2);
                lastPillarReason = "footing-filled";
                LOGGER.info("pillar footing maid={} at={} depth={}", maid.getUUID(), target2, footingDepth);
                return true;
            }
            // A maid standing on a ledge/slab often reports onGround=false for a tick; accept any
            // near-zero vertical motion while a solid block is right under her feet.
            boolean standing = maid.onGround() || Math.abs(maid.getDeltaMovement().y) < 0.12;
            if (!standing) {
                return false;
            }
            if (target.getY() <= maid.getY() + 0.5) {
                return false;                                  // only when the goal is above
            }
            // She needs TWO free cells above her feet after rising one block (feet + head), otherwise
            // the pillar leaves her wedged in a 1-high hole.
            for (int up = 1; up <= 2; up++) {
                BlockPos space = feet.above(up);
                if (level.getBlockState(space).canBeReplaced()
                        && level.getBlockState(space).getFluidState().isEmpty()) {
                    continue;
                }
                if (!clearOverhead(maid, level, space)) {
                    lastPillarReason = "ceiling:" + BuiltInRegistries.BLOCK.getKey(
                            level.getBlockState(space).getBlock());
                    return false;
                }
            }
            var inv = MaidInventory.carried(maid);
            boolean avoidFlammable = lavaNear(level, feet, 3);
            // Out of blocks? Gather some from the surroundings BEFORE refusing to pillar up.
            ensureMaterial(maid, level, avoidFlammable);
            int slot = -1;
            for (int i = 0; i < inv.getSlots(); i++) {
                ItemStack stack = inv.getStackInSlot(i);
                if (!isBuildingBlock(maid,stack)) {
                    continue;
                }
                if (avoidFlammable && stack.getItem() instanceof BlockItem blockItem
                        && blockItem.getBlock().defaultBlockState().ignitedByLava()) {
                    continue;   // lava would burn this pillar down
                }
                slot = i;
                break;
            }
            if (slot < 0) {
                lastPillarReason = avoidFlammable ? "no-fireproof-block" : "no-block";
                return false;
            }
            BlockItem blockItem = (BlockItem) inv.getStackInSlot(slot).getItem();
            // Move up first, then fill the cell she just left.
            maid.getNavigation().stop();
            maid.setPos(maid.getX(), feet.getY() + 1.0, maid.getZ());
            maid.setDeltaMovement(0.0, 0.0, 0.0);
            if (!level.setBlockAndUpdate(feet, blockItem.getBlock().defaultBlockState())) {
                return false;
            }
            inv.extractItem(slot, 1, false);
            MaidHealing.worked(maid);
            PlacedBlockTracker.recordMaid(level.dimension(), feet);
            LOGGER.info("pillar maid={} placed={} at={} newY={}", maid.getUUID(),
                    BuiltInRegistries.BLOCK.getKey(blockItem.getBlock()), feet, maid.blockPosition());
            return true;
        } catch (Exception exception) {
            LOGGER.warn("pillar failed: {}", exception.getMessage());
            return false;
        }
    }
    /** True when the maid has at least one usable building block in her backpack. */
    public static boolean hasBuildingBlock(EntityMaid maid) {
        try {
            var inv = MaidInventory.carried(maid);
            for (int i = 0; i < inv.getSlots(); i++) {
                if (isBuildingBlock(maid,inv.getStackInSlot(i))) {
                    return true;
                }
            }
            return false;
        } catch (Exception exception) {
            return false;
        }
    }

    /** Removes the block directly above her so pillar-up has room; refuses player builds. */
    private static boolean clearOverhead(EntityMaid maid, ServerLevel level, BlockPos pos) {
        try {
            BlockState state = level.getBlockState(pos);
            if (state.isAir()) {
                return true;
            }
            if (PlacedBlockTracker.isPlayerPlaced(level.dimension(), pos)) {
                return false;
            }
            if (state.getDestroySpeed(level, pos) < 0.0F) {
                return false;                                  // unbreakable
            }
            java.util.List<ItemStack> drops = new java.util.ArrayList<>(
                    Block.getDrops(state, level, pos, level.getBlockEntity(pos), maid,
                            maid.getMainHandItem()));
            if (!level.destroyBlock(pos, false)) return false;
            MaidHealing.worked(maid);
            for (ItemStack drop : drops) TaskOutput.give(maid, drop);
            return level.getBlockState(pos).canBeReplaced();
        } catch (Exception exception) {
            LOGGER.warn("clear overhead failed: {}", exception.getMessage());
            return false;
        }
    }

    /** 0 = solid block right below; >0 = air gap of that many blocks; -1 = nothing solid within 4. */
    private static int footingDepth(ServerLevel level, BlockPos feet) {
        if (!level.getBlockState(feet.below()).canBeReplaced()) {
            return 0;
        }
        // She often straddles two columns while standing on a ledge block, so scan a 3x3 area:
        // the single column under blockPosition() may be the empty neighbour.
        for (int depth = 1; depth <= 4; depth++) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    BlockPos probe = feet.offset(dx, -depth, dz);
                    BlockState state = level.getBlockState(probe);
                    if (!state.getCollisionShape(level, probe).isEmpty() && state.blocksMotion()) {
                        return depth;
                    }
                }
            }
        }
        return -1;
    }

    /** True when lava sits close enough to ignite a flammable bridge block. */
    public static boolean lavaNear(ServerLevel level, BlockPos pos, int radius) {
        for (BlockPos probe : BlockPos.betweenClosed(
                pos.offset(-radius, -radius, -radius), pos.offset(radius, radius, radius))) {
            if (level.getBlockState(probe).getFluidState()
                    .is(net.minecraft.tags.FluidTags.LAVA)) {
                return true;
            }
        }
        return false;
    }

    /** First usable building block; when {@code avoidFlammable} only fire-proof blocks qualify. */
    static ItemStack firstBuildingBlock(EntityMaid maid, boolean avoidFlammable) {
        try {
            var inv = MaidInventory.carried(maid);
            for (int i = 0; i < inv.getSlots(); i++) {
                ItemStack stack = inv.getStackInSlot(i);
                if (!isBuildingBlock(maid,stack)) {
                    continue;
                }
                if (avoidFlammable && stack.getItem() instanceof BlockItem blockItem
                        && blockItem.getBlock().defaultBlockState().ignitedByLava()) {
                    continue;
                }
                return stack;
            }
        } catch (Exception ignored) {
            // fall through
        }
        return ItemStack.EMPTY;
    }

    static boolean isBuildingBlock(EntityMaid maid, ItemStack stack) {
        return isBuildingBlock(stack) && !MiningManager.reservedForMining(maid,((BlockItem)stack.getItem()).getBlock().defaultBlockState());
    }

    private static void consumeOne(EntityMaid maid, ItemStack stack) {
        try {
            var inv = MaidInventory.carried(maid);
            for (int i = 0; i < inv.getSlots(); i++) {
                if (inv.getStackInSlot(i) == stack) {
                    inv.extractItem(i, 1, false);
                    return;
                }
            }
        } catch (Exception ignored) {
            // ignore
        }
    }

    /** Usable as a pillar/bridge block: a full cube without a block entity. Also used by the supply. */
    public static boolean isBuildingBlock(ItemStack stack) {
        if (stack.isEmpty() || !(stack.getItem() instanceof BlockItem blockItem)) {
            return false;
        }
        BlockState state = blockItem.getBlock().defaultBlockState();
        return state.canOcclude() && !state.hasBlockEntity();
    }
}
