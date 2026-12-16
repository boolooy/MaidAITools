package com.miao.maidtools;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.api.event.MaidPickupEvent;
import com.github.tartaricacid.touhoulittlemaid.entity.task.TaskManager;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import net.neoforged.neoforge.common.extensions.IBlockEntityExtension;
import net.neoforged.neoforge.common.extensions.IEntityExtension;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemHandlerHelper;
import net.neoforged.neoforge.items.wrapper.InvWrapper;
import java.util.UUID;

/** Only receives newly produced items. Undelivered stacks travel with the maid in her save. */
public final class TaskOutput {
    static final String BOX = "maid_ai_tools_product_box";
    private static final String PENDING = "maid_ai_tools_pending_products";
    private static final String BOX_FULL_WARNED = PENDING + "_box_full_warned";
    private static final String BOX_GONE_WARNED = PENDING + "_box_gone_warned";
    /** Entries that no longer parse (item removed from the pack). Kept for manual recovery, never retried. */
    private static final String UNREADABLE = PENDING + "_unreadable";
    private static final int MERGE_WINDOW = 8;

    private TaskOutput() {}

    private static CompoundTag data(EntityMaid maid) {
        return ((IEntityExtension) maid).getPersistentData();
    }

    public static boolean bound(EntityMaid maid) {
        return data(maid).contains(BOX, Tag.TAG_COMPOUND);
    }

    static boolean awaitingDelivery(EntityMaid maid) { return data(maid).contains(PENDING); }

    static net.neoforged.neoforge.items.IItemHandlerModifiable destination(EntityMaid maid) {
        if (!bound(maid)) return maid.getMaidInv();
        var target = data(maid).getCompound(BOX);
        var dim = ResourceLocation.tryParse(target.getString("dim"));
        if (dim == null || !target.hasUUID("id")) return null;
        ServerLevel level = maid.getServer().getLevel(ResourceKey.create(Registries.DIMENSION, dim));
        BlockPos pos = BlockPos.of(target.getLong("pos"));
        if (level == null || !level.hasChunkAt(pos) || !(level.getBlockEntity(pos) instanceof BaseContainerBlockEntity box)) return null;
        var marker = ((IBlockEntityExtension) box).getPersistentData();
        if (!marker.hasUUID(BOX) || !target.getUUID("id").equals(marker.getUUID(BOX))) return null;
        var state = box.getBlockState();
        Container container = state.getBlock() instanceof ChestBlock chest
                ? ChestBlock.getContainer(chest, state, level, pos, true) : box;
        return container == null ? null : new InvWrapper(container);
    }

    /**
     * True when the bound box can be inspected and is not there any more: broken, swapped for another
     * container, or its dimension no longer exists. A box in an unloaded chunk is merely out of reach.
     */
    private static boolean boxGone(EntityMaid maid) {
        if (!bound(maid)) return false;
        var target = data(maid).getCompound(BOX);
        var dim = ResourceLocation.tryParse(target.getString("dim"));
        if (dim == null || !target.hasUUID("id")) return true;
        ServerLevel level = maid.getServer().getLevel(ResourceKey.create(Registries.DIMENSION, dim));
        if (level == null) return true;
        BlockPos pos = BlockPos.of(target.getLong("pos"));
        if (!level.hasChunkAt(pos)) return false;
        if (!(level.getBlockEntity(pos) instanceof BaseContainerBlockEntity box)) return true;
        var marker = ((IBlockEntityExtension) box).getPersistentData();
        return !marker.hasUUID(BOX) || !target.getUUID("id").equals(marker.getUUID(BOX));
    }

    /** Queues a stack, topping up a recent entry of the same item first so a long run of one product stays short. */
    private static void enqueue(EntityMaid maid, ListTag pending, ItemStack rest) {
        var lookup = maid.registryAccess();
        int left = rest.getCount();
        for (int i = pending.size() - 1; i >= Math.max(0, pending.size() - MERGE_WINDOW) && left > 0; i--) {
            ItemStack queued = ItemStack.parseOptional(lookup, pending.getCompound(i));
            if (queued.isEmpty() || !ItemStack.isSameItemSameComponents(queued, rest)) continue;
            int moved = Math.min(queued.getMaxStackSize() - queued.getCount(), left);
            if (moved <= 0) continue;
            queued.grow(moved);
            pending.set(i, queued.save(lookup));
            left -= moved;
        }
        if (left > 0) pending.add(rest.copyWithCount(left).save(lookup));
    }

    /** Returns the number actually inserted now, excluding pending deliveries. */
    public static int give(EntityMaid maid, ItemStack stack) {
        if (stack.isEmpty()) return 0;
        var dest = destination(maid);
        ItemStack rest = dest == null ? stack : ItemHandlerHelper.insertItemStacked(dest, stack, false);
        int inserted = stack.getCount() - rest.getCount();
        if (rest.isEmpty()) return inserted;
        if (!bound(maid)) {
            Block.popResource(maid.level(), maid.blockPosition(), rest);
            return inserted;
        }
        var data = data(maid);
        ListTag pending = data.getList(PENDING, Tag.TAG_COMPOUND);
        if (dest != null) reportFullBox(maid,data);
        int entries = pending.size();
        enqueue(maid, pending, rest);
        data.put(PENDING, pending);
        if (pending.size() > entries && Integer.bitCount(pending.size()) == 1) {
            MaidAiToolsMod.LOGGER.info("pending products maid={} queue grew to {} entries (box {})", maid.getUUID(), pending.size(),
                    dest == null ? "out of reach" : "full");
        }
        return inserted;
    }

    public static void retry(EntityMaid maid) {
        var data = data(maid);
        if (!data.contains(PENDING)) return;
        var dest = destination(maid);
        boolean gone = dest == null && boxGone(maid);
        if (gone) {
            // Nobody can see what she holds for a box that no longer exists: say so once per box and
            // hand it back through her backpack. Whatever does not fit stays queued.
            var binding = data.getCompound(BOX);
            UUID box = binding.hasUUID("id") ? binding.getUUID("id") : new UUID(0, 0);
            if (!(data.hasUUID(BOX_GONE_WARNED) && data.getUUID(BOX_GONE_WARNED).equals(box))
                    && TaskStatus.askOwner(maid, "绑定的成品箱不见了（被拆掉或换成了别的箱子）。替你保管的收获我先放回背包，请重新绑定成品箱。")) {
                data.putUUID(BOX_GONE_WARNED, box);
            }
            dest = maid.getMaidInv();
        }
        if (dest == null) return;
        ListTag pending = data.getList(PENDING, Tag.TAG_COMPOUND);
        int entries = pending.size(), delivered = 0;
        // Rotate non-fitting stacks so they don't block a later stack that would fit.
        int budget = Math.min(32, pending.size());
        for (int i = 0; i < budget && !pending.isEmpty(); i++) {
            var entry = pending.getCompound(0);
            var parsed = ItemStack.parse(maid.registryAccess(), entry);
            if (parsed.isEmpty()) {
                // Rotating it forever kept awaitingDelivery true and stalled team orders and supply runs.
                ListTag unreadable = data.getList(UNREADABLE, Tag.TAG_COMPOUND);
                unreadable.add(entry);
                data.put(UNREADABLE, unreadable);
                pending.remove(0);
                MaidAiToolsMod.LOGGER.warn("pending product of maid={} cannot be read; set aside under {}: {}", maid.getUUID(), UNREADABLE, entry);
                continue;
            }
            ItemStack rest = ItemHandlerHelper.insertItemStacked(dest, parsed.get(), false);
            pending.remove(0);
            delivered += parsed.get().getCount() - rest.getCount();
            if (!rest.isEmpty()) pending.add(rest.save(maid.registryAccess()));
        }
        if (delivered > 0 || pending.size() != entries) {
            MaidAiToolsMod.LOGGER.info("pending products maid={} delivered={} entries {} -> {}{}", maid.getUUID(), delivered, entries,
                    pending.size(), gone ? " (box gone, into backpack)" : "");
        }
        if (pending.isEmpty()) {
            data.remove(PENDING);
            data.remove(BOX_FULL_WARNED);
        } else if (!gone && bound(maid) && !data.getBoolean(BOX_FULL_WARNED)) {
            var next = ItemStack.parseOptional(maid.registryAccess(),pending.getCompound(0));
            if (!ItemHandlerHelper.insertItemStacked(dest,next,true).isEmpty()) reportFullBox(maid,data);
        }
    }

    private static void reportFullBox(EntityMaid maid,CompoundTag data) {
        if (!data.getBoolean(BOX_FULL_WARNED) && TaskStatus.askOwner(maid,"成品箱放不下了，请腾个位置。剩余收获我会保管。")) data.putBoolean(BOX_FULL_WARNED,true);
    }

    public static void onDrops(LivingDropsEvent event) {
        if (event.getEntity() instanceof EntityMaid maid && !maid.level().isClientSide && MiningSupplies.active(maid)) MiningSupplies.cancel(maid);
        if (event.getEntity() instanceof EntityMaid dead && data(dead).contains(PENDING)) {
            for (var entry : data(dead).getList(PENDING, Tag.TAG_COMPOUND)) {
                ItemStack.parse(dead.registryAccess(), entry).ifPresent(stack -> {
                    var item = new net.minecraft.world.entity.item.ItemEntity(dead.level(), dead.getX(), dead.getY(), dead.getZ(), stack);
                    // Another mod cancelled her drops: the list is discarded, so put these in the world directly.
                    if (event.isCanceled()) dead.level().addFreshEntity(item);
                    else event.getDrops().add(item);
                });
            }
            data(dead).remove(PENDING);
        }
        if (event.isCanceled()) return;
        if (event.getSource().getEntity() instanceof EntityMaid maid && !(event.getEntity() instanceof EntityMaid)
                && !(event.getEntity() instanceof net.minecraft.world.entity.player.Player)) {
            var drops = event.getDrops().iterator();
            while (drops.hasNext()) {
                give(maid, drops.next().getItem());
                drops.remove();
            }
        }
    }

    /** Native maid jobs often leave their harvest in the world for TLM's pickup AI. */
    public static void onWorkPickup(MaidPickupEvent.ItemResultPre event) {
        EntityMaid maid = event.getMaid();
        if(MountedTravel.active(maid))return;
        var item = event.getEntityItem();
        if (!(maid.level() instanceof ServerLevel) || !bound(maid) || !item.isAlive() || item.hasPickUpDelay()
                || item.getOwner() != null || !EntityMaid.canInsertItem(item.getItem())) return;
        if (!BusyRegistry.isBusy(maid.getUUID()) && maid.getTask().getUid().equals(TaskManager.getIdleTask().getUid())) return;
        event.setCanPickup(true);
        event.setCanceled(true);
        if (event.isSimulate()) return;
        var stack = item.getItem().copy();
        give(maid, stack);
        maid.take(item, stack.getCount());
        item.discard();
        maid.tryPlayMaidPickupSound();
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(new MaidPickupEvent.ItemResultPost(maid, stack));
    }
}
