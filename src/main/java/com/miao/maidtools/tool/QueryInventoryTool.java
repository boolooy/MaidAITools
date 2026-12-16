package com.miao.maidtools.tool;

import com.miao.maidtools.MaidInventory;
import com.github.tartaricacid.touhoulittlemaid.ai.agent.tool.ITool;
import com.github.tartaricacid.touhoulittlemaid.ai.manager.entity.LLMCallback;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.IntegerParameter;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.ObjectParameter;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.Parameter;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.StringParameter;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/** query_inventory: what is in the maid's backpack right now. */
public class QueryInventoryTool implements ITool<QueryInventoryTool.Args> {

    public record Args(String filter, int limit) {
        public static final Codec<Args> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.optionalFieldOf("filter", "").forGetter(Args::filter),
                Codec.INT.optionalFieldOf("limit", 20).forGetter(Args::limit)
        ).apply(instance, Args::new));
    }

    @Override
    public String id() {
        return "query_inventory";
    }

    @Override
    public String summary(EntityMaid maid) {
        return "查看自己背包里的物品与数量。filter 可填物品 id 或名字关键词（留空表示全部），limit 控制最多列多少种。";
    }

    @Override
    public Parameter parameters(ObjectParameter root, EntityMaid maid) {
        StringParameter filter = StringParameter.create()
                .setDescription("物品 id 或名字关键词，例如 minecraft:cobblestone、圆石；留空表示全部");
        IntegerParameter limit = IntegerParameter.create()
                .setDescription("最多列出多少种物品，默认 20，范围 1-40")
                .setMinimum(1).setMaximum(40).setDefaultValue("20");
        root.addProperties("filter", filter, false);
        root.addProperties("limit", limit, false);
        return root;
    }

    @Override
    public Codec<Args> codec() {
        return Args.CODEC;
    }

    @Override
    public LLMCallback onCall(String toolCallId, Args args, LLMCallback callback) {
        EntityMaid maid = callback.getMaid();
        String filter = args.filter() == null ? "" : args.filter().trim().toLowerCase(Locale.ROOT);
        int limit = Math.max(1, Math.min(40, args.limit()));
        Map<String, Integer> counts = new LinkedHashMap<>();
        try {
            var inv = MaidInventory.carried(maid);
            for (int slot = 0; slot < inv.getSlots(); slot++) {
                ItemStack stack = inv.getStackInSlot(slot);
                if (stack.isEmpty()) {
                    continue;
                }
                ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
                String key = id == null ? stack.getHoverName().getString() : id.toString();
                if (!filter.isEmpty()
                        && !key.toLowerCase(Locale.ROOT).contains(filter)
                        && !stack.getHoverName().getString().toLowerCase(Locale.ROOT).contains(filter)) {
                    continue;
                }
                counts.merge(key + "|" + stack.getHoverName().getString(), stack.getCount(), Integer::sum);
            }
        } catch (Exception exception) {
            return callback.addToolResult("读取背包失败：" + exception.getMessage(), toolCallId);
        }
        if (counts.isEmpty()) {
            return callback.addToolResult(filter.isEmpty() ? "我的背包是空的。"
                    : "背包里没有与“" + args.filter() + "”匹配的物品。", toolCallId);
        }
        List<Map.Entry<String, Integer>> sorted = new ArrayList<>(counts.entrySet());
        sorted.sort(Comparator.<Map.Entry<String, Integer>>comparingInt(Map.Entry::getValue).reversed());
        StringBuilder out = new StringBuilder("背包里共有 ").append(sorted.size()).append(" 种物品：");
        int shown = 0;
        for (Map.Entry<String, Integer> entry : sorted) {
            if (shown++ >= limit) {
                out.append("……（还有 ").append(sorted.size() - limit).append(" 种）");
                break;
            }
            String[] parts = entry.getKey().split("\\|", 2);
            out.append("\n- ").append(parts.length > 1 ? parts[1] : parts[0])
                    .append(" ×").append(entry.getValue())
                    .append(parts.length > 1 ? "（" + parts[0] + "）" : "");
        }
        return callback.addToolResult(out.toString(), toolCallId);
    }
}
