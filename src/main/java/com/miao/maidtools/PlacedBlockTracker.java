package com.miao.maidtools;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.event.level.BlockEvent;

/**
 * "Player built this" memory, persisted with the world.
 *
 * Before 1.2.0 this was a plain in-memory map: after a restart the maid no longer knew which blocks
 * the owner had placed and would happily tear down his house while mining. The sets are now stored
 * in <world>/data/maid_ai_tools_placed_blocks.dat, so protection survives restarts.
 *
 * Minecraft itself does not record who placed a block, so anything placed before this mod was
 * installed is unknown and still treated as natural.
 */
public final class PlacedBlockTracker {

    private static final String DATA_NAME = "maid_ai_tools_placed_blocks";
    /** Trim the oldest half instead of wiping ALL protection when a dimension grows too large. */
    private static final int MAX_ENTRIES_PER_LEVEL = 200_000;

    private static final Map<ResourceKey<Level>, Set<Long>> PLACED = new ConcurrentHashMap<>();
    /** Subset of PLACED that the maid herself put down (bridges / pillars). */
    private static final Map<ResourceKey<Level>, Set<Long>> MAID_BUILT = new ConcurrentHashMap<>();
    private static Store store;

    private PlacedBlockTracker() {
    }

    public static void onEntityPlace(BlockEvent.EntityPlaceEvent event) {
        Entity entity = event.getEntity();
        if (!(entity instanceof Player)) {
            return;
        }
        if (!(event.getLevel() instanceof Level level)) {
            return;
        }
        record(level.dimension(), event.getPos());
        if (level instanceof ServerLevel serverLevel) {
            init(serverLevel.getServer());
        }
    }

    public static void onBreak(BlockEvent.BreakEvent event) {
        if (!(event.getLevel() instanceof Level level)) {
            return;
        }
        forget(level.dimension(), event.getPos());
    }

    /** Loads the persisted sets once per server. Safe to call repeatedly. */
    public static void init(MinecraftServer server) {
        if (store != null || server == null) {
            return;
        }
        try {
            store = server.overworld().getDataStorage().computeIfAbsent(Store.factory(), DATA_NAME);
            for (Map.Entry<ResourceKey<Level>, long[]> entry : store.placed.entrySet()) {
                Set<Long> set = ConcurrentHashMap.newKeySet();
                for (long packed : entry.getValue()) {
                    set.add(packed);
                }
                PLACED.put(entry.getKey(), set);
            }
            for (Map.Entry<ResourceKey<Level>, long[]> entry : store.maidBuilt.entrySet()) {
                Set<Long> set = ConcurrentHashMap.newKeySet();
                for (long packed : entry.getValue()) {
                    set.add(packed);
                }
                MAID_BUILT.put(entry.getKey(), set);
            }
            MaidAiToolsMod.LOGGER.info("loaded placed-block memory: {} dimension(s)", PLACED.size());
        } catch (Exception exception) {
            MaidAiToolsMod.LOGGER.warn("could not load placed-block memory: {}", exception.getMessage());
        }
    }

    /** Drops everything when the server stops, so the next world reloads from disk. */
    public static void reset() {
        PLACED.clear();
        MAID_BUILT.clear();
        store = null;
    }

    public static void record(ResourceKey<Level> dimension, BlockPos pos) {
        Set<Long> positions = PLACED.computeIfAbsent(dimension, key -> ConcurrentHashMap.newKeySet());
        trim(positions);
        positions.add(pos.asLong());
        markDirty(dimension);
    }

    public static void forget(ResourceKey<Level> dimension, BlockPos pos) {
        Set<Long> positions = PLACED.get(dimension);
        if (positions != null && positions.remove(pos.asLong())) {
            markDirty(dimension);
        }
    }

    /** Records a block the maid placed; it counts both as "placed" and as reclaimable. */
    public static void recordMaid(ResourceKey<Level> dimension, BlockPos pos) {
        record(dimension, pos);
        Set<Long> built = MAID_BUILT.computeIfAbsent(dimension, key -> ConcurrentHashMap.newKeySet());
        trim(built);
        built.add(pos.asLong());
        markDirty(dimension);
    }

    public static void forgetMaid(ResourceKey<Level> dimension, BlockPos pos) {
        forget(dimension, pos);
        Set<Long> built = MAID_BUILT.get(dimension);
        if (built != null && built.remove(pos.asLong())) {
            markDirty(dimension);
        }
    }

    public static boolean isMaidBuilt(ResourceKey<Level> dimension, BlockPos pos) {
        Set<Long> built = MAID_BUILT.get(dimension);
        return built != null && built.contains(pos.asLong());
    }

    /** Snapshot of every block the maid is known to have built in this dimension. */
    public static java.util.List<BlockPos> maidBuilt(ResourceKey<Level> dimension) {
        Set<Long> built = MAID_BUILT.get(dimension);
        if (built == null || built.isEmpty()) {
            return java.util.List.of();
        }
        java.util.List<BlockPos> out = new java.util.ArrayList<>(built.size());
        for (Long packed : built) {
            out.add(BlockPos.of(packed));
        }
        return out;
    }

    public static boolean isPlayerPlaced(ResourceKey<Level> dimension, BlockPos pos) {
        Set<Long> positions = PLACED.get(dimension);
        return positions != null && positions.contains(pos.asLong());
    }

    private static void trim(Set<Long> positions) {
        if (positions.size() < MAX_ENTRIES_PER_LEVEL) {
            return;
        }
        // Removing half keeps recent memory intact; clearing everything removed ALL protection.
        int removed = 0;
        for (java.util.Iterator<Long> it = positions.iterator(); it.hasNext() && removed < MAX_ENTRIES_PER_LEVEL / 2; ) {
            it.next();
            it.remove();
            removed++;
        }
        MaidAiToolsMod.LOGGER.warn("placed-block memory trimmed by {} entries", removed);
    }

    private static void markDirty(ResourceKey<Level> dimension) {
        if (store == null) {
            return;
        }
        try {
            Set<Long> placed = PLACED.get(dimension);
            store.placed.put(dimension, placed == null ? new long[0] : toArray(placed));
            Set<Long> built = MAID_BUILT.get(dimension);
            store.maidBuilt.put(dimension, built == null ? new long[0] : toArray(built));
            store.setDirty();
        } catch (Exception exception) {
            MaidAiToolsMod.LOGGER.warn("could not persist placed-block memory: {}", exception.getMessage());
        }
    }

    private static long[] toArray(Set<Long> set) {
        long[] out = new long[set.size()];
        int i = 0;
        for (Long packed : set) {
            out[i++] = packed;
        }
        return out;
    }

    /** NBT-backed storage: two maps of dimension key -> packed block positions. */
    private static final class Store extends SavedData {
        private final Map<ResourceKey<Level>, long[]> placed = new ConcurrentHashMap<>();
        private final Map<ResourceKey<Level>, long[]> maidBuilt = new ConcurrentHashMap<>();

        static SavedData.Factory<Store> factory() {
            return new SavedData.Factory<>(Store::new, Store::load, null);
        }

        private static Store load(CompoundTag tag, HolderLookup.Provider provider) {
            Store store = new Store();
            readMap(tag.getCompound("placed"), store.placed);
            readMap(tag.getCompound("maidBuilt"), store.maidBuilt);
            return store;
        }

        private static void readMap(CompoundTag tag, Map<ResourceKey<Level>, long[]> out) {
            for (String key : tag.getAllKeys()) {
                ResourceLocation id = ResourceLocation.tryParse(key);
                if (id == null) {
                    continue;
                }
                ResourceKey<Level> dimension = ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION, id);
                out.put(dimension, tag.getLongArray(key));
            }
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider provider) {
            tag.put("placed", writeMap(placed));
            tag.put("maidBuilt", writeMap(maidBuilt));
            return tag;
        }

        private static CompoundTag writeMap(Map<ResourceKey<Level>, long[]> map) {
            CompoundTag tag = new CompoundTag();
            for (Map.Entry<ResourceKey<Level>, long[]> entry : map.entrySet()) {
                tag.putLongArray(entry.getKey().location().toString(), entry.getValue());
            }
            return tag;
        }
    }
}
