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
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * analyze_recipe: before crafting something complex, work out whether it is actually possible.
 *
 * Order of checks (mirroring the owner's rule):
 *  1. what the recipe needs vs. what she carries,
 *  2. for every missing item: can it be gathered around her?
 *  3. if it can, does she own the tool needed to gather it?
 */
public class AnalyzeRecipeTool implements ITool<AnalyzeRecipeTool.Args> {

    private static final int SCAN_RADIUS = 16;
    private static final int MAX_NODES = 40;

    public record Args(String item, int count) {
        public static final Codec<Args> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.optionalFieldOf("item", "").forGetter(Args::item),
                Codec.INT.optionalFieldOf("count", 1).forGetter(Args::count)
        ).apply(instance, Args::new));
    }

    @Override
    public String id() {
        return "analyze_recipe";
    }

    @Override
    public String summary(EntityMaid maid) {
        return "做复杂物品前先做可行性分析：检查背包是否够、缺的东西周围能不能采集、采集所需的工具是否具备。"
                + "返回“可以开始 / 需要先采集 / 缺少工具无法执行”的结论与步骤。";
    }

    @Override
    public Parameter parameters(ObjectParameter root, EntityMaid maid) {
        StringParameter item = StringParameter.create()
                .setDescription("目标物品 id 或名字，例如 minecraft:iron_pickaxe、铁镐");
        IntegerParameter count = IntegerParameter.create()
                .setDescription("要几个，默认 1")
                .setMinimum(1).setMaximum(64).setDefaultValue("1");
        root.addProperties("item", item, true);
        root.addProperties("count", count, false);
        return root;
    }

    @Override
    public Codec<Args> codec() {
        return Args.CODEC;
    }

    @Override
    public LLMCallback onCall(String toolCallId, Args args, LLMCallback callback) {
        EntityMaid maid = callback.getMaid();
        if (!(maid.level() instanceof ServerLevel level)) {
            return callback.addToolResult("现在没法分析配方。", toolCallId);
        }
        Item target = resolve(args.item());
        if (target == null) {
            return callback.addToolResult("找不到物品“" + args.item() + "”。", toolCallId);
        }
        int count = Math.max(1, Math.min(64, args.count()));

        var inv = MaidInventory.carried(maid);
        Map<Item, Integer> have = new HashMap<>();
        for (int slot = 0; slot < inv.getSlots(); slot++) {
            ItemStack stack = inv.getStackInSlot(slot);
            if (!stack.isEmpty()) {
                have.merge(stack.getItem(), stack.getCount(), Integer::sum);
            }
        }

        Map<Item, Integer> need = new LinkedHashMap<>();
        Map<Item, String> how = new LinkedHashMap<>();
        boolean planned = expand(level, target, count, need, how, have, 0);
        if (need.isEmpty() && !planned) {
            // Not a crafting recipe at all: check smelting then give up with guidance.
            String smelt = smeltingSource(level, target);
            if (smelt != null) {
                return callback.addToolResult(target.getDescription().getString()
                        + " 不是工作台产物，需要用熔炉烧炼 " + smelt
                        + "（smelt_item）。当前背包：" + count(have, resolve(smelt)) + " 个。", toolCallId);
            }
            return callback.addToolResult(target.getDescription().getString()
                    + " 不是工作台合成品，也不是常见烧炼产物；请换用炼药/其它专用流程。", toolCallId);
        }

        StringBuilder report = new StringBuilder("做 ").append(count).append(" 个 ")
                .append(target.getDescription().getString()).append(" 需要：\n");
        List<String> gather = new ArrayList<>();
        List<String> missingTools = new ArrayList<>();
        boolean allOk = true;

        for (Map.Entry<Item, Integer> entry : need.entrySet()) {
            Item item = entry.getKey();
            int required = entry.getValue();
            int owned = have.getOrDefault(item, 0);
            if (owned >= required) {
                report.append("- ").append(item.getDescription().getString()).append(" ")
                        .append(owned).append("/").append(required).append("：够\n");
                continue;
            }
            int missing = required - owned;
            report.append("- ").append(item.getDescription().getString()).append(" ")
                    .append(owned).append("/").append(required).append("：缺 ").append(missing);
            boolean craftable = hasCraftingRecipe(level, item);
            if (craftable) {
                report.append("（可继续合成）\n");
                gather.add("先合成 " + missing + " 个 " + item.getDescription().getString());
                continue;
            }
            int found = countGatherable(level, maid, item);
            if (found <= 0) {
                report.append("（附近没有，无法采集）\n");
                missingTools.add(item.getDescription().getString());
            } else {
                boolean can = canHarvestType(level, maid, item);
                if (can) {
                    report.append("（附近有 ").append(found).append(" 处可采集）\n");
                    gather.add("采集 " + missing + " 个 " + item.getDescription().getString());
                } else {
                    report.append("（附近有 ").append(found).append(" 处，但缺少合适工具）\n");
                    missingTools.add(item.getDescription().getString());
                }
            }
            allOk = false;
        }

        String verdict;
        if (missingTools.isEmpty() && gather.isEmpty()) {
            verdict = "结论：材料齐全，可以立刻开始制作。";
        } else if (!missingTools.isEmpty()) {
            verdict = "结论：缺少工具或材料，无法执行：" + String.join("、", missingTools) + "。";
        } else {
            verdict = "结论：需要先采集/合成 " + String.join("、", gather) + "，然后再制作。";
        }
        String body = report + verdict;
        org.apache.logging.log4j.LogManager.getLogger("maid_ai_tools").info(
                "analyze_recipe maid={} target={} verdict={}", maid.getUUID(),
                BuiltInRegistries.ITEM.getKey(target), verdict);
        return callback.addToolResult(body, toolCallId);
    }

    /** Recursively pulls in crafting ingredients of missing items (depth limited). */
    private static boolean expand(ServerLevel level, Item item, int count, Map<Item, Integer> need,
            Map<Item, String> how, Map<Item, Integer> have, int depth) {
        if (need.size() > MAX_NODES) {
            return false;
        }
        if (how.containsKey(item)) {
            need.merge(item, count, Integer::sum);
            return true;
        }
        var recipe = findCraftingRecipe(level, item);
        if (recipe == null || depth >= 3) {
            if (recipe == null) {
                return false;
            }
            need.merge(item, count, Integer::sum);
            return true;
        }
        how.put(item, "craft");
        for (Ingredient ingredient : recipe.getIngredients()) {
            if (ingredient.isEmpty()) {
                continue;
            }
            ItemStack[] options = ingredient.getItems();
            if (options.length == 0) {
                continue;
            }
            // Pick the alternative she can ACTUALLY get: owned > recipe whose inputs she owns >
            // recipe that exists at all. (Tags list every wood type; blindly taking the first one
            // sent planning down a "bamboo block" path in a modded pack.)
            Item pick = options[0].getItem();
            boolean found = false;
            for (ItemStack option : options) {
                if (have.getOrDefault(option.getItem(), 0) > 0) {
                    pick = option.getItem();
                    found = true;
                    break;
                }
            }
            if (!found) {
                for (ItemStack option : options) {
                    CraftingRecipe optionRecipe = findCraftingRecipe(level, option.getItem());
                    if (optionRecipe == null) {
                        continue;
                    }
                    boolean allHave = true;
                    for (Ingredient inner : optionRecipe.getIngredients()) {
                        if (inner.isEmpty()) {
                            continue;
                        }
                        ItemStack[] innerOptions = inner.getItems();
                        if (innerOptions.length == 0) {
                            continue;
                        }
                        boolean any = false;
                        for (ItemStack candidate : innerOptions) {
                            if (have.getOrDefault(candidate.getItem(), 0) > 0) {
                                any = true;
                                break;
                            }
                        }
                        if (!any) {
                            allHave = false;
                            break;
                        }
                    }
                    if (allHave) {
                        pick = option.getItem();
                        found = true;
                        break;
                    }
                }
            }
            if (!found) {
                for (ItemStack option : options) {
                    if (findCraftingRecipe(level, option.getItem()) != null) {
                        pick = option.getItem();
                        break;
                    }
                }
            }
            expand(level, pick, count, need, how, have, depth + 1);
        }
        return true;
    }

    /** Quick in-world query: one actual recipe, without scanning terrain or changing inventory. */
    public static String describe(ServerLevel level,Item item) {
        String name=item.getDescription().getString();
        var recipe=findCraftingRecipe(level,item);
        if(recipe==null) {
            String input=smeltingSource(level,item);
            return input==null?"没有查到「"+name+"」的工作台或熔炉配方。":"「"+name+"」可用熔炉烧炼 "+input+" 获得。";
        }
        Map<String,Integer> parts=new LinkedHashMap<>();
        for(var ingredient:recipe.getIngredients()) {
            if(ingredient.isEmpty()) continue;
            var choices=ingredient.getItems();
            if(choices.length==0) return "「"+name+"」有特殊配方，无法直接列出全部材料。";
            parts.merge(choices[0].getHoverName().getString(),1,Integer::sum);
        }
        if(parts.isEmpty()) return "「"+name+"」的配方没有可直接列出的原料。";
        return "工作台配方示例："+String.join("、",parts.entrySet().stream().map(e->e.getKey()+"×"+e.getValue()).toList())
                +"，做出「"+name+"」×"+recipe.getResultItem(level.registryAccess()).getCount()+"。";
    }

    private static CraftingRecipe findCraftingRecipe(ServerLevel level, Item item) {
        for (var holder : level.getRecipeManager().getAllRecipesFor(RecipeType.CRAFTING)) {
            CraftingRecipe recipe = holder.value();
            if (recipe.getResultItem(level.registryAccess()).getItem() == item) {
                return recipe;
            }
        }
        return null;
    }

    private static boolean hasCraftingRecipe(ServerLevel level, Item item) {
        return findCraftingRecipe(level, item) != null;
    }

    /** How many blocks around her would drop this item. */
    private static int countGatherable(ServerLevel level, EntityMaid maid, Item item) {
        int found = 0;
        BlockPos center = maid.blockPosition();
        for (BlockPos pos : BlockPos.betweenClosed(center.offset(-SCAN_RADIUS, -12, -SCAN_RADIUS),
                center.offset(SCAN_RADIUS, 12, SCAN_RADIUS))) {
            if (!level.isLoaded(pos)) {
                continue;
            }
            BlockState state = level.getBlockState(pos);
            if (state.isAir()) {
                continue;
            }
            if (droppingItem(level, maid, state, item)) {
                if (++found >= 8) {
                    return found;
                }
            }
        }
        return found;
    }

    private static boolean droppingItem(ServerLevel level, EntityMaid maid, BlockState state, Item item) {
        try {
            if (state.getBlock().asItem() == item) {
                return true;
            }
            for (ItemStack stack : Block.getDrops(state, level, maid.blockPosition(), null, maid,
                    ItemStack.EMPTY)) {
                if (!stack.isEmpty() && stack.getItem() == item) {
                    return true;
                }
            }
        } catch (Exception ignored) {
            // ignore odd blocks
        }
        return false;
    }

    /** Whether any tool she carries (or bare hands) can actually obtain this item from the world. */
    private static boolean canHarvestType(ServerLevel level, EntityMaid maid, Item item) {
        var inv = MaidInventory.carried(maid);
        BlockPos center = maid.blockPosition();
        for (BlockPos pos : BlockPos.betweenClosed(center.offset(-SCAN_RADIUS, -12, -SCAN_RADIUS),
                center.offset(SCAN_RADIUS, 12, SCAN_RADIUS))) {
            if (!level.isLoaded(pos)) {
                continue;
            }
            BlockState state = level.getBlockState(pos);
            if (state.isAir() || !droppingItem(level, maid, state, item)) {
                continue;
            }
            if (state.getBlock().asItem() == item && state.getDestroySpeed(level, pos) >= 0.0F
                    && state.getDestroySpeed(level, pos) <= 3.0F) {
                return true;
            }
            for (int slot = 0; slot < inv.getSlots(); slot++) {
                ItemStack tool = inv.getStackInSlot(slot);
                if (tool.isEmpty()) {
                    continue;
                }
                try {
                    for (ItemStack drop : Block.getDrops(state, level, pos, null, maid, tool)) {
                        if (!drop.isEmpty() && drop.getItem() == item) {
                            return true;
                        }
                    }
                } catch (Exception ignored) {
                    // ignore
                }
            }
        }
        return false;
    }

    private static String smeltingSource(ServerLevel level, Item output) {
        for (var holder : level.getRecipeManager().getAllRecipesFor(RecipeType.SMELTING)) {
            var recipe = holder.value();
            if (recipe.getResultItem(level.registryAccess()).getItem() == output) {
                Ingredient ingredient = recipe.getIngredients().get(0);
                ItemStack[] options = ingredient.getItems();
                if (options.length > 0) {
                    return options[0].getItem().getDescription().getString();
                }
            }
        }
        return null;
    }

    private static int count(Map<Item, Integer> map, Item item) {
        return item == null ? 0 : map.getOrDefault(item, 0);
    }

    private static Item resolve(String query) {
        if (query == null || query.isBlank()) {
            return null;
        }
        String text = query.trim().toLowerCase(Locale.ROOT);
        ResourceLocation id = ResourceLocation.tryParse(text.contains(":") ? text : "minecraft:" + text);
        if (id != null) {
            Item item = BuiltInRegistries.ITEM.get(id);
            if (item != null && item != Items.AIR) {
                return item;
            }
        }
        for (Item item : BuiltInRegistries.ITEM) {
            if (item.getDescription().getString().toLowerCase(Locale.ROOT).contains(text)) {
                return item;
            }
        }
        return null;
    }
}
