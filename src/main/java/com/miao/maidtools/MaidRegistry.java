package com.miao.maidtools;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import com.github.tartaricacid.touhoulittlemaid.api.event.MaidAndItemTransformEvent;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;

/**
 * Remembers where each maid IS, even after her chunk unloads.
 *
 * Vanilla gives no way to find an entity that is not loaded, and TLM keeps no registry either, so
 * before this class a maid who stayed at your base simply "did not exist" for the remote chat.
 * We record her position while she ticks and once more when she leaves the level, and persist it
 * in <world>/data/maid_ai_tools_maid_registry.dat.
 *
 * IMPORTANT distinction: leaving the level also happens when she is picked up as an ITEM (camera /
 * soul book). Absence alone is not evidence of capture; require an item conversion and removal.
 */
public final class MaidRegistry {

    private static final String DATA_NAME = "maid_ai_tools_maid_registry";
    private static final int SAVE_INTERVAL = 200;

    public record MaidInfo(UUID id, UUID ownerId, String name, ResourceKey<Level> dimension,
                           BlockPos pos, long gameTime, boolean loaded, boolean stored) {
        public String describeLocation() {
            String when = "，记录于 " + gameTime + " tick";
            if (stored) {
                return "已收为物品" + when;
            }
            return dimension.location() + " " + pos.toShortString()
                    + (loaded ? "（已加载，可以直接对话）" : "（女仆未加载，最后已知位置）") + when;
        }
    }

    private static final Map<UUID, MaidInfo> MAIDS = new ConcurrentHashMap<>();
    private static final java.util.Set<EntityMaid> CONVERTING = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
    private static Store store;
    private static int ticker;

    private MaidRegistry() {
    }

    public static void onServerStarted(MinecraftServer server) {
        MAIDS.clear();
        CONVERTING.clear();
        try {
            store = server.overworld().getDataStorage().computeIfAbsent(Store.factory(), DATA_NAME);
            MAIDS.putAll(store.entries);
            MaidAiToolsMod.LOGGER.info("maid registry loaded: {} maid(s)", MAIDS.size());
        } catch (Exception exception) {
            MaidAiToolsMod.LOGGER.warn("could not load maid registry: {}", exception.getMessage());
            store = null;
        }
    }

    public static void onServerStopping() {
        markDirty();
        MAIDS.clear();
        CONVERTING.clear();
        store = null;
    }

    public static void onToItem(MaidAndItemTransformEvent.ToItem event) {
        EntityMaid maid = event.getMaid();
        if (maid != null && maid.level() instanceof ServerLevel) CONVERTING.add(maid);
    }

    public static void onLeaveLevel(EntityLeaveLevelEvent event) {
        if (!(event.getEntity() instanceof EntityMaid maid) || !(maid.level() instanceof ServerLevel level)) {
            return;
        }
        if (store == null) return;
        boolean captured = CONVERTING.remove(maid) && maid.getRemovalReason() == Entity.RemovalReason.DISCARDED;
        MAIDS.put(maid.getUUID(), snapshot(maid, level, false, captured));
        markDirty();
    }

    public static void onServerTick(MinecraftServer server) {
        // Track loaded maids (this is what makes their position available later).
        for (ServerLevel level : server.getAllLevels()) {
            for (EntityMaid maid : level.getEntities(EntityTypeTest.forClass(EntityMaid.class), m -> true)) {
                if (maid.isAlive() && !maid.isRemoved()) {
                    MAIDS.put(maid.getUUID(), snapshot(maid, level, true, false));
                }
            }
        }
        CONVERTING.clear(); // A conversion that did not remove the entity is not a capture.
        if (++ticker >= SAVE_INTERVAL) {
            ticker = 0;
            markDirty();
        }
    }

    /** All maids belonging to this player, whether loaded or not. */
    public static java.util.List<MaidInfo> ofOwner(MinecraftServer server, UUID ownerId) {
        java.util.List<MaidInfo> out = new java.util.ArrayList<>();
        for (MaidInfo info : MAIDS.values()) {
            if (ownerId.equals(info.ownerId())) {
                out.add(info);
            }
        }
        out.sort((a, b) -> a.name().compareToIgnoreCase(b.name()));
        return out;
    }

    public static MaidInfo get(UUID maidId) {
        return MAIDS.get(maidId);
    }

    /** Live entity lookup, only when her chunk is loaded. */
    public static EntityMaid liveEntity(MinecraftServer server, UUID maidId) {
        for (ServerLevel level : server.getAllLevels()) {
            if (level.getEntity(maidId) instanceof EntityMaid maid && maid.isAlive() && !maid.isRemoved()) {
                return maid;
            }
        }
        return null;
    }

    /** Forces a chunk load so she becomes reachable, then returns the live entity (or null). */
    public static EntityMaid loadAndGet(MinecraftServer server, MaidInfo info) {
        if (info == null || info.stored()) {
            return null;
        }
        EntityMaid existing = liveEntity(server, info.id());
        if (existing != null) {
            return existing;
        }
        try {
            ServerLevel level = server.getLevel(info.dimension());
            if (level == null) {
                return null;
            }
            net.minecraft.world.level.ChunkPos chunk = new net.minecraft.world.level.ChunkPos(info.pos());
            // Load the chunk synchronously; entities are loaded with it.
            level.getChunk(chunk.x, chunk.z);
            return liveEntity(server, info.id());
        } catch (Exception exception) {
            MaidAiToolsMod.LOGGER.warn("could not load maid chunk: {}", exception.getMessage());
            return null;
        }
    }

    private static MaidInfo snapshot(EntityMaid maid, ServerLevel level, boolean loaded, boolean stored) {
        UUID owner = maid.getOwnerUUID();
        return new MaidInfo(maid.getUUID(), owner, maid.getName().getString(), level.dimension(),
                maid.blockPosition(), level.getGameTime(), loaded, stored);
    }

    private static void markDirty() {
        if (store == null) {
            return;
        }
        try {
            store.entries.clear();
            store.entries.putAll(MAIDS);
            store.setDirty();
        } catch (Exception exception) {
            MaidAiToolsMod.LOGGER.warn("could not persist maid registry: {}", exception.getMessage());
        }
    }

    private static final class Store extends SavedData {
        private final Map<UUID, MaidInfo> entries = new ConcurrentHashMap<>();

        static SavedData.Factory<Store> factory() {
            return new SavedData.Factory<>(Store::new, Store::load, null);
        }

        private static Store load(CompoundTag tag, HolderLookup.Provider provider) {
            Store store = new Store();
            ListTag list = tag.getList("maids", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                CompoundTag entry = list.getCompound(i);
                try {
                    UUID id = entry.getUUID("id");
                    UUID owner = entry.hasUUID("owner") ? entry.getUUID("owner") : new UUID(0, 0);
                    ResourceKey<Level> dim = ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION,
                            ResourceLocation.parse(entry.getString("dim")));
                    store.entries.put(id, new MaidInfo(id, owner, entry.getString("name"), dim,
                            BlockPos.of(entry.getLong("pos")), entry.getLong("time"),
                            false, entry.getBoolean("confirmedItem")));
                } catch (Exception ignored) {
                }
            }
            return store;
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider provider) {
            ListTag list = new ListTag();
            for (MaidInfo info : entries.values()) {
                CompoundTag entry = new CompoundTag();
                entry.putUUID("id", info.id());
                entry.putUUID("owner", info.ownerId());
                entry.putString("name", info.name());
                entry.putString("dim", info.dimension().location().toString());
                entry.putLong("pos", info.pos().asLong());
                entry.putLong("time", info.gameTime());
                entry.putBoolean("confirmedItem", info.stored());
                list.add(entry);
            }
            tag.put("maids", list);
            return tag;
        }
    }
}
