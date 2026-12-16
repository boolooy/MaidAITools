package com.miao.maidtools.tool;

import com.miao.maidtools.MaidInventory;
import com.miao.maidtools.MaidHealing;

import com.github.tartaricacid.touhoulittlemaid.ai.manager.entity.LLMCallback;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.IntegerParameter;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.ObjectParameter;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.Parameter;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.StringParameter;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.Comparator;
import java.util.Locale;
import net.minecraft.core.BlockPos;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;

/**
 * store_items: move backpack contents into the nearest chest / barrel so a full bag can free up.
 */
public class StoreItemsTool implements WorkTool<StoreItemsTool.Args> {

    public record Args(int radius, String filter) {
        public static final Codec<Args> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.INT.optionalFieldOf("radius", 8).forGetter(Args::radius),
                Codec.STRING.optionalFieldOf("filter", "").forGetter(Args::filter)
        ).apply(instance, Args::new));
    }

    @Override
    public String id() {
        return "store_items";
    }

    @Override
    public String summary(EntityMaid maid) {
        return "把背包里的东西放进附近的箱子/木桶（可用来腾空背包）。filter 可填物品 id 或名字关键词，留空表示全部。";
    }

    @Override
    public Parameter parameters(ObjectParameter root, EntityMaid maid) {
        IntegerParameter radius = IntegerParameter.create()
                .setDescription("搜索容器的半径（格），默认 8，范围 2-24")
                .setMinimum(2).setMaximum(24).setDefaultValue("8");
        StringParameter filter = StringParameter.create()
                .setDescription("只存这种物品（id 或名字关键词），留空表示全部");
        root.addProperties("radius", radius, false);
        root.addProperties("filter", filter, false);
        return root;
    }

    @Override
    public Codec<Args> codec() {
        return Args.CODEC;
    }

    @Override
    public LLMCallback perform(String toolCallId, Args args, LLMCallback callback) {
        EntityMaid maid = callback.getMaid();
        if (!(maid.level() instanceof net.minecraft.server.level.ServerLevel level)) {
            return callback.addToolResult("现在没法存放物品。", toolCallId);
        }
        int radius = Math.max(2, Math.min(24, args.radius()));
        String filter = args.filter() == null ? "" : args.filter().trim().toLowerCase(Locale.ROOT);
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        for (BlockPos pos : BlockPos.betweenClosed(
                maid.blockPosition().offset(-radius, -3, -radius),
                maid.blockPosition().offset(radius, 3, radius))) {
            if (!(level.getBlockEntity(pos) instanceof Container)) {
                continue;
            }
            double dist = maid.distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(pos));
            if (dist < bestDist) {
                bestDist = dist;
                best = pos.immutable();
            }
        }
        if (best == null || !(level.getBlockEntity(best) instanceof Container container)) {
            return callback.addToolResult("附近没有可以存放物品的箱子或木桶。", toolCallId);
        }
        var inv = MaidInventory.carried(maid);
        int moved = 0;
        for (int slot = 0; slot < inv.getSlots(); slot++) {
            ItemStack stack = inv.getStackInSlot(slot);
            if (stack.isEmpty()) {
                continue;
            }
            String name = stack.getHoverName().getString().toLowerCase(Locale.ROOT);
            String id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
            if (!filter.isEmpty() && !name.contains(filter) && !id.contains(filter)) {
                continue;
            }
            ItemStack remaining = insertInto(container, stack);
            int delta = stack.getCount() - remaining.getCount();
            if (delta > 0) {
                inv.extractItem(slot, delta, false);
                MaidHealing.worked(maid);
                moved += delta;
            }
        }
        container.setChanged();
        if (moved == 0) {
            return callback.addToolResult("箱子满了或者没有匹配的物品可存。", toolCallId);
        }
        org.apache.logging.log4j.LogManager.getLogger("maid_ai_tools").info(
                "store_items maid={} container={} moved={}", maid.getUUID(), best, moved);
        return callback.addToolResult("存好了 " + moved + " 个物品到 " + best.toShortString() + "。", toolCallId);
    }

    private static ItemStack insertInto(Container container, ItemStack stack) {
        ItemStack remaining = stack.copy();
        for (int i = 0; i < container.getContainerSize() && !remaining.isEmpty(); i++) {
            ItemStack existing = container.getItem(i);
            if (existing.isEmpty()) {
                container.setItem(i, remaining.copy());
                remaining = ItemStack.EMPTY;
            } else if (ItemStack.isSameItemSameComponents(existing, remaining)) {
                int room = existing.getMaxStackSize() - existing.getCount();
                if (room > 0) {
                    int moved = Math.min(room, remaining.getCount());
                    existing.grow(moved);
                    remaining.shrink(moved);
                    container.setItem(i, existing);
                }
            }
        }
        return remaining;
    }
}
