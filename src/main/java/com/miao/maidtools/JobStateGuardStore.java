package com.miao.maidtools;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * Crash-safe record of every maid whose state is currently overridden by a running job
 * (see {@link JobStateGuard}).
 *
 * If the server is killed hard mid-job, the guard object and its in-memory original values vanish
 * with it, leaving the maid stuck in Home mode with her schedule points pinned and task = idle.
 * By persisting a snapshot on acquire() we can detect and restore these orphans on the next start.
 */
public final class JobStateGuardStore {

    private static final String DATA_NAME = "maid_ai_tools_active_guards";

    public record Snapshot(String dimension, String taskUid, boolean homeMode, boolean sitting,
                           boolean hadRestriction, BlockPos restrictCenter, float restrictRadius,
                           BlockPos workPos, BlockPos idlePos, BlockPos sleepPos,
                           String scheduleDimension) {
    }

    private static final Map<UUID, Snapshot> ENTRIES = new ConcurrentHashMap<>();
    private static Store store;

    private JobStateGuardStore() {
    }

    public static void init(MinecraftServer server) {
        ENTRIES.clear();
        try {
            store = server.overworld().getDataStorage().computeIfAbsent(Store.factory(), DATA_NAME);
            ENTRIES.putAll(store.entries);
            MaidAiToolsMod.LOGGER.info("active job guards loaded: {} maid(s)", ENTRIES.size());
        } catch (Exception exception) {
            MaidAiToolsMod.LOGGER.warn("could not load active job guards: {}", exception.getMessage());
            store = null;
        }
    }

    public static void reset() {
        ENTRIES.clear();
        store = null;
    }

    public static void put(UUID maidId, Snapshot snapshot) {
        ENTRIES.put(maidId, snapshot);
        markDirty();
    }

    public static void remove(UUID maidId) {
        if (ENTRIES.remove(maidId) != null) {
            markDirty();
        }
    }

    public static Snapshot get(UUID maidId) {
        return ENTRIES.get(maidId);
    }

    public static boolean isEmpty() {
        return ENTRIES.isEmpty();
    }

    public static Map<UUID, Snapshot> entries() {
        return Map.copyOf(ENTRIES);
    }

    private static void markDirty() {
        if (store == null) {
            return;
        }
        try {
            store.entries.clear();
            store.entries.putAll(ENTRIES);
            store.setDirty();
        } catch (Exception exception) {
            MaidAiToolsMod.LOGGER.warn("could not persist active job guards: {}", exception.getMessage());
        }
    }

    private static final class Store extends SavedData {
        private final Map<UUID, Snapshot> entries = new ConcurrentHashMap<>();

        static SavedData.Factory<Store> factory() {
            return new SavedData.Factory<>(Store::new, Store::load, null);
        }

        private static Store load(CompoundTag tag, HolderLookup.Provider provider) {
            Store store = new Store();
            ListTag list = tag.getList("guards", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                CompoundTag entry = list.getCompound(i);
                try {
                    UUID id = entry.getUUID("id");
                    BlockPos restrictCenter = entry.contains("restrictCenter")
                            ? BlockPos.of(entry.getLong("restrictCenter")) : BlockPos.ZERO;
                    BlockPos work = entry.contains("work") ? BlockPos.of(entry.getLong("work")) : null;
                    BlockPos idle = entry.contains("idle") ? BlockPos.of(entry.getLong("idle")) : null;
                    BlockPos sleep = entry.contains("sleep") ? BlockPos.of(entry.getLong("sleep")) : null;
                    Snapshot snapshot = new Snapshot(
                            entry.getString("dim"),
                            entry.contains("taskUid") ? entry.getString("taskUid") : null,
                            entry.getBoolean("homeMode"),
                            entry.getBoolean("sitting"),
                            entry.getBoolean("hadRestriction"),
                            restrictCenter,
                            entry.getFloat("restrictRadius"),
                            work, idle, sleep,
                            entry.contains("scheduleDim") ? entry.getString("scheduleDim") : null);
                    store.entries.put(id, snapshot);
                } catch (Exception exception) {
                    MaidAiToolsMod.LOGGER.warn("dropped unreadable job guard snapshot {}: {}", entry, exception.toString());
                }
            }
            return store;
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider provider) {
            ListTag list = new ListTag();
            for (Map.Entry<UUID, Snapshot> mapEntry : entries.entrySet()) {
                Snapshot s = mapEntry.getValue();
                CompoundTag e = new CompoundTag();
                e.putUUID("id", mapEntry.getKey());
                e.putString("dim", s.dimension() == null ? "" : s.dimension());
                if (s.taskUid() != null) {
                    e.putString("taskUid", s.taskUid());
                }
                e.putBoolean("homeMode", s.homeMode());
                e.putBoolean("sitting", s.sitting());
                e.putBoolean("hadRestriction", s.hadRestriction());
                if (s.hadRestriction()) {
                    e.putLong("restrictCenter", s.restrictCenter().asLong());
                    e.putFloat("restrictRadius", s.restrictRadius());
                }
                if (s.workPos() != null) {
                    e.putLong("work", s.workPos().asLong());
                }
                if (s.idlePos() != null) {
                    e.putLong("idle", s.idlePos().asLong());
                }
                if (s.sleepPos() != null) {
                    e.putLong("sleep", s.sleepPos().asLong());
                }
                if (s.scheduleDimension() != null) {
                    e.putString("scheduleDim", s.scheduleDimension());
                }
                list.add(e);
            }
            tag.put("guards", list);
            return tag;
        }
    }
}
