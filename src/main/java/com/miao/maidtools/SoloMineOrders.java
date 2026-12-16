package com.miao.maidtools;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.miao.maidtools.tool.MineBlockTool;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.saveddata.SavedData;

/** Only direct block-count commissions live here; team managers own their own orders. */
final class SoloMineOrders extends SavedData {
    private static SoloMineOrders current;
    private final CompoundTag orders;
    private CompoundTag last = new CompoundTag();
    private static final net.minecraft.server.level.TicketType<UUID> WAKE = net.minecraft.server.level.TicketType.create("maid_solo_resume", UUID::compareTo, 90);
    /** Owner-online ticks a parked order waits while she is idle or missing before it is dropped. */
    private static final int PENDING_LIMIT_TICKS = 12000;
    private static final int WAKE_INTERVAL_TICKS = 60;

    SoloMineOrders(CompoundTag orders) { this.orders = orders; }

    static void open(MinecraftServer server) {
        current = server.overworld().getDataStorage().computeIfAbsent(new Factory<>(
                () -> new SoloMineOrders(new CompoundTag()),
                (tag, provider) -> {
                    var db=new SoloMineOrders(tag.getCompound("orders"));
                    db.last=tag.getCompound("lastDig");
                    return db;
                }, null), "maid_ai_tools_solo_mining");
        MaidAiToolsMod.LOGGER.info("solo mining recovery ready: {} saved orders",current.orders.size());
    }

    static void close() { current = null; }

    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider provider) {
        tag.put("orders", orders.copy());
        tag.put("lastDig", last.copy());
        return tag;
    }

    static void begin(EntityMaid maid, Block block, int radius, int total, boolean underwater, boolean intact) {
        CompoundTag entry = new CompoundTag();
        entry.putUUID("owner", maid.getOwnerUUID());
        entry.putString("dim", maid.level().dimension().location().toString());
        entry.putLong("site", maid.blockPosition().asLong());
        entry.putInt("originY",maid.blockPosition().getY());
        entry.putString("block", BuiltInRegistries.BLOCK.getKey(block).toString());
        entry.putInt("total", total);
        entry.putInt("radius", radius);
        entry.putBoolean("underwater", underwater);
        entry.putBoolean("intact", intact);
        current.orders.put(maid.getStringUUID(), entry);
        current.setDirty();
        MaidAiToolsMod.LOGGER.info("solo mining recorded maid={} total={} site={}",maid.getUUID(),total,maid.blockPosition());
    }

    static CompoundTag snapshot(UUID id){return current==null?new CompoundTag():current.orders.getCompound(id.toString());}
    static void checkpoint(UUID id,long ticks,int originY,java.util.Map<net.minecraft.world.item.Item,Integer> loot){
        var e=snapshot(id);if(e.isEmpty())return;
        e.putLong("elapsed",ticks);e.putInt("originY",originY);
        var totals=new CompoundTag();loot.forEach((item,count)->totals.putInt(BuiltInRegistries.ITEM.getKey(item).toString(),count));
        e.put("loot",totals);current.setDirty();
    }
    static void progress(EntityMaid maid, int mined) {
        CompoundTag entry = current.orders.getCompound(maid.getStringUUID());
        if (mined >= entry.getInt("total")) { forget(maid.getUUID()); return; }
        entry.putInt("mined", mined);
        entry.putLong("site", maid.blockPosition().asLong());
        entry.remove("waited");
        current.setDirty();
    }

    static void receipt(UUID owner,String line) {
        if(current==null || owner==null) return;
        current.last.putString(owner.toString(),line);
        current.setDirty();
    }

    static String last(UUID owner) {
        return current==null?"":current.last.getString(owner.toString());
    }

    static void edit(UUID id,int total,boolean paused) {
        if(current==null || !current.orders.contains(id.toString())) return;
        var e=current.orders.getCompound(id.toString());
        e.putInt("total",total);
        e.putBoolean("paused",paused);
        current.setDirty();
    }

    static boolean paused(EntityMaid m) {
        return holdsGuard(m) && current.orders.getCompound(m.getStringUUID()).getBoolean("paused");
    }

    static String unpark(EntityMaid m) {
        var e=current.orders.getCompound(m.getStringUUID());
        edit(m.getUUID(),e.getInt("total"),false);
        resume(m);
        String result=pending(m.getUUID());
        return MiningManager.isBusy(m.getUUID())?"已继续。"+MiningManager.describe(m.getUUID()):
                result==null?"无法继续，原委托已经结束。":"已解除暂停，正在等待续作条件。"+result;
    }

    static boolean forget(UUID maid) {
        if (current == null || !current.orders.contains(maid.toString())) return false;
        current.orders.remove(maid.toString());
        current.setDirty();
        return true;
    }

    static String pending(UUID maid) {
        if (current == null || !current.orders.contains(maid.toString())) return null;
        var e = current.orders.getCompound(maid.toString());
        return (e.getBoolean("paused")?"已暂停挖 ":"待续挖 ") + e.getString("block") + "：" + e.getInt("mined") + "/" + e.getInt("total")
                + " 块；工地 " + e.getString("dim") + " " + BlockPos.of(e.getLong("site")).toShortString();
    }

    static boolean holdsGuard(EntityMaid maid) {
        if (current==null) return false;
        var e=current.orders.getCompound(maid.getStringUUID());
        return e.hasUUID("owner") && e.getUUID("owner").equals(maid.getOwnerUUID());
    }

    /** Runs every {@link #WAKE_INTERVAL_TICKS}: ages parked orders and loads the chunk she was last seen in. */
    static void wakeWorksites(MinecraftServer server) {
        if(current==null) return;
        for(String key:java.util.List.copyOf(current.orders.getAllKeys())) {
            var e=current.orders.getCompound(key);
            if(e.getBoolean("paused")) continue;
            var owner=e.hasUUID("owner") ? server.getPlayerList().getPlayer(e.getUUID("owner")) : null;
            if(owner==null) continue;
            UUID maid;
            try { maid=UUID.fromString(key); } catch(IllegalArgumentException invalid) { continue; }
            if(BusyRegistry.isBusy(maid)) continue; // digging this order right now, or on another job
            var info=MaidRegistry.get(maid);
            int waited=e.getInt("waited")+WAKE_INTERVAL_TICKS;
            if(waited>=PENDING_LIMIT_TICKS) {
                // Her saved job state is put back by the tick recovery once the order no longer holds it.
                current.orders.remove(key);
                current.setDirty();
                owner.sendSystemMessage(net.minecraft.network.chat.Component.literal("["+(info==null?"女仆":info.name())+"] 挖 "+e.getString("block")
                        +" 的委托停在 "+e.getInt("mined")+"/"+e.getInt("total")+" 块，等了十分钟还接不上，我先放下了；需要的话再吩咐一次。"));
                MaidAiToolsMod.LOGGER.info("solo mining abandoned maid={} progress={}/{} loaded={}",maid,e.getInt("mined"),e.getInt("total"),MaidRegistry.liveEntity(server,maid)!=null);
                continue;
            }
            e.putInt("waited",waited);
            current.setDirty();
            if(MaidRegistry.liveEntity(server,maid)!=null) continue;
            if(info!=null && info.stored()) continue; // held as an item: loading chunks cannot bring her back
            // Wake her where she was last seen; that is not the worksite if she left it for supplies.
            var level=info!=null ? server.getLevel(info.dimension()) : null;
            BlockPos at=info!=null ? info.pos() : BlockPos.of(e.getLong("site"));
            if(info==null) for(var candidate:server.getAllLevels()) if(candidate.dimension().location().toString().equals(e.getString("dim"))) level=candidate;
            if(level!=null) level.getChunkSource().addRegionTicket(WAKE,new net.minecraft.world.level.ChunkPos(at),2,maid);
        }
    }

    /** Cancels a running or parked solo dig by maid name; works for maids that are not loaded. */
    static String cancel(net.minecraft.server.level.ServerPlayer player, String name) {
        String needle = name == null ? "" : name.strip();
        var exact = new java.util.ArrayList<UUID>();
        var partial = new java.util.ArrayList<UUID>();
        if (current != null) for (String key : current.orders.getAllKeys()) {
            var e = current.orders.getCompound(key);
            if (!e.hasUUID("owner") || !e.getUUID("owner").equals(player.getUUID())) continue;
            UUID id;
            try { id = UUID.fromString(key); } catch (IllegalArgumentException invalid) { continue; }
            String known = label(id);
            if (known.equalsIgnoreCase(needle)) exact.add(id);
            if (needle.isEmpty() || known.contains(needle)) partial.add(id);
        }
        var hits = exact.isEmpty() ? partial : exact;
        if (hits.isEmpty()) return needle.isEmpty() ? "你名下没有进行中或待续的挖掘委托。" : "没有找到「" + needle + "」的挖掘委托。";
        if (hits.size() > 1) return "有多份挖掘委托，请写上女仆名：" + String.join("、", hits.stream().map(SoloMineOrders::label).toList());
        UUID id = hits.getFirst();
        String what = pending(id);
        EntityMaid live = MaidRegistry.liveEntity(player.getServer(), id);
        if (live != null && MiningManager.runningSolo(id)) MiningManager.stop(live);
        forget(id);
        MaidAiToolsMod.LOGGER.info("solo mining cancelled by owner maid={} loaded={} order={}", id, live != null, what);
        return label(id) + "的挖掘委托已取消（" + what + "）。" + (live == null ? "她现在不在加载范围内，回来后会恢复原来的模式。" : "");
    }

    private static String label(UUID maid) {
        var info = MaidRegistry.get(maid);
        return info == null ? maid.toString() : info.name();
    }

    static void resume(EntityMaid maid) {
        if (current == null || !current.orders.contains(maid.getStringUUID()) || MiningManager.isBusy(maid.getUUID())) return;
        var entry = current.orders.getCompound(maid.getStringUUID());
        if(entry.getBoolean("paused")) return;
        var id = ResourceLocation.tryParse(entry.getString("block"));
        int mined = entry.getInt("mined"), total = entry.getInt("total"), radius = entry.getInt("radius");
        if (!entry.hasUUID("owner") || !entry.getUUID("owner").equals(maid.getOwnerUUID()) || !maid.isAlive()
                || id == null || !BuiltInRegistries.BLOCK.containsKey(id) || MineBlockTool.forbidden(BuiltInRegistries.BLOCK.get(id))
                || mined < 0 || mined >= total || total > 256 || radius < 8 || radius > 96) {
            forget(maid.getUUID()); return;
        }
        boolean elsewhere = !maid.level().dimension().location().toString().equals(entry.getString("dim"));
        if (elsewhere && !entry.getBoolean("told") && !BusyRegistry.isBusy(maid.getUUID())
                && TaskStatus.askOwner(maid, "挖掘委托的工地在 " + entry.getString("dim") + "，带我回那个维度我就接着挖；不挖了可以让我停止任务。")) {
            entry.putBoolean("told", true);
            current.setDirty();
        }
        if (BusyRegistry.isBusy(maid.getUUID())
                || maid.getServer().getPlayerList().getPlayer(maid.getOwnerUUID()) == null
                || elsewhere
                || MiningSupplies.active(maid) || TeamSupplies.assignedMiner(maid) || MaidHealing.shortage(maid) != null || MaidHealing.refuseReason(maid)!=null) return;
        if (MiningManager.checkHarvestTool(maid,BuiltInRegistries.BLOCK.get(id),entry.getBoolean("intact"))!=null) {
            forget(maid.getUUID());
            return;
        }
        var site=BlockPos.of(entry.getLong("site"));
        if(!maid.blockPosition().closerThan(site,5) && FoodVisit.move(maid,(net.minecraft.server.level.ServerLevel)maid.level(),net.minecraft.world.phys.Vec3.atBottomCenterOf(site),false)==null) return;
        var snapshot=JobStateGuardStore.get(maid.getUUID());
        if(snapshot!=null) {
            MaidAiToolsMod.restoreGuard(maid,snapshot);
            if(JobStateGuardStore.get(maid.getUUID())!=null) return;
        }
        String error=MiningManager.resumeSolo(maid, BuiltInRegistries.BLOCK.get(id), radius, total, entry.getBoolean("underwater"), mined,entry.getBoolean("intact"));
        if(error==null) {
            entry.remove("waited");
            entry.remove("told");
            current.setDirty();
            MaidAiToolsMod.LOGGER.info("solo mining resumed maid={} progress={}/{} site={}",maid.getUUID(),mined,total,site);
        }
    }
}
