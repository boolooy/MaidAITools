package com.miao.maidtools.tool;

import com.miao.maidtools.MaidInventory;
import net.neoforged.neoforge.items.IItemHandlerModifiable;
import com.miao.maidtools.TaskOutput;

import com.miao.maidtools.MaidHealing;

import com.github.tartaricacid.touhoulittlemaid.ai.manager.entity.LLMCallback;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.IntegerParameter;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.ObjectParameter;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.Parameter;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.StringParameter;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeType;
import net.neoforged.neoforge.items.ItemStackHandler;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemHandlerHelper;
import net.neoforged.neoforge.items.wrapper.CombinedInvWrapper;

/**
 * craft_item: crafts the requested item, recursively crafting any missing intermediate items first
 * (planks -> sticks -> pickaxe in a single call).
 */
public class CraftItemTool implements WorkTool<CraftItemTool.Args> {

    private static final int MAX_DEPTH = 4;
    private static final int MAX_CRAFTS = 256;

    /** A recipe plus its id, so we can prefer the vanilla one over a modpack's extra recipe. */
    private record Named(ResourceLocation id, CraftingRecipe recipe) {
    }

    public record Args(String item, int count) {
        public static final Codec<Args> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.optionalFieldOf("item", "").forGetter(Args::item),
                Codec.INT.optionalFieldOf("count", 1).forGetter(Args::count)
        ).apply(instance, Args::new));
    }

    @Override
    public String id() {
        return "craft_item";
    }

    @Override
    public String summary(EntityMaid maid) {
        return "用背包材料合成物品（等效工作台 3x3）。缺中间材料时会自动先合成它们，例如做铁镐会先做木棍。"
                + "item 填物品 id 或中文名，count 填要几个（默认 1，最多 64）。";
    }

    @Override
    public Parameter parameters(ObjectParameter root, EntityMaid maid) {
        StringParameter item = StringParameter.create()
                .setDescription("要合成的物品 id 或中文名，例如 minecraft:iron_pickaxe、铁镐");
        IntegerParameter count = IntegerParameter.create()
                .setDescription("要几个，默认 1，范围 1-64")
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
    public LLMCallback perform(String toolCallId, Args args, LLMCallback callback) {
        EntityMaid maid = callback.getMaid();
        if (!(maid.level() instanceof ServerLevel level)) {
            return callback.addToolResult("现在没法合成。", toolCallId);
        }
        Item target = resolveItem(args.item());
        if (target == null) {
            return callback.addToolResult("找不到物品“" + args.item() + "”。", toolCallId);
        }
        int count = Math.max(1, Math.min(64, args.count()));
        var inv = MaidInventory.carried(maid);
        Context ctx = new Context(level, maid, inv);
        try {
            // Top-down recursive crafting: only make what the target's recipe chain actually needs.
            // The previous breadth-first "craft whatever in the recipe tree is satisfiable" loop
            // could burn materials on unrelated modpack recipes (observed: 3x "固化石头" instead
            // of a brewing stand), so the recursive path is now the ONLY path.
            ctx.ensure(target, count, 0, new HashSet<>());
            if (ctx.countItem(target) >= count) {
                if (ctx.crafted.isEmpty()) {
                    return callback.addToolResult("材料已经够了，不需要额外合成 "
                            + target.getDescription().getString() + "。", toolCallId);
                }
                return callback.addToolResult(ctx.summary(target), toolCallId);
            }
            return callback.addToolResult(ctx.failure(target, count), toolCallId);
        } catch (Exception exception) {
            return callback.addToolResult("合成失败：" + exception.getMessage(), toolCallId);
        } finally {
            ctx.deliverProducts();
        }
    }

    public record TeamResult(int made,String reason) {}
    public static TeamResult craftForTeam(EntityMaid maid, net.neoforged.neoforge.items.IItemHandlerModifiable box, Item target, int amount) {
        var output = new ItemStackHandler(MAX_CRAFTS);
        var ctx = new Context((ServerLevel) maid.level(), maid, new CombinedInvWrapper(MaidInventory.carried(maid), box), output);
        try {
            ctx.ensure(target, ctx.countItem(target) + amount, 0, new HashSet<>());
            int made = 0;
            for (int i = 0; i < output.getSlots(); i++) {
                var stack = output.getStackInSlot(i);
                if (stack.is(target)) made += stack.getCount();
            }
            return new TeamResult(made,made>=amount?null:ctx.failure(target,amount));
        } finally { ctx.deliverProducts(); }
    }

    /** Recursive crafting state: inventory, level, and the list of what was actually crafted. */
    private static final class Context {
        final ServerLevel level;
        final EntityMaid maid;
        final IItemHandler inv;
        final IItemHandlerModifiable products;
        final List<String> crafted = new ArrayList<>();
        final java.util.Map<Item, Integer> consumed = new java.util.LinkedHashMap<>();
        final java.util.Map<Item, Integer> deficits = new java.util.LinkedHashMap<>();
        boolean inventoryFull;
        int operations;

        Context(ServerLevel level, EntityMaid maid, IItemHandlerModifiable inv) {
            this(level, maid, inv, TaskOutput.bound(maid) ? new ItemStackHandler(MAX_CRAFTS) : inv);
        }

        Context(ServerLevel level, EntityMaid maid, net.neoforged.neoforge.items.IItemHandlerModifiable inv, IItemHandlerModifiable products) {
            this.level = level;
            this.maid = maid;
            this.products = products;
            this.inv = products == inv ? inv : new CombinedInvWrapper(products, inv);
        }

        void deliverProducts() {
            if (products == inv) return;
            for (int slot = 0; slot < products.getSlots(); slot++) {
                TaskOutput.give(maid, products.getStackInSlot(slot));
            }
        }

        /** Makes sure {@code count} of {@code item} exist in the inventory, crafting if needed. */
        boolean ensure(Item item, int count, int depth, Set<Item> path) {
            if (count <= 0) {
                return true;
            }
            int have = countItem(item);
            if (have >= count) {
                return true;
            }
            if (depth > MAX_DEPTH || path.contains(item) || operations > MAX_CRAFTS) {
                deficits.merge(item, count - have, Integer::sum);
                return false;
            }
            Named named = chooseRecipe(level, item, this::canCraftNow);
            if (named == null) {
                deficits.merge(item, count - have, Integer::sum);
                return false;
            }
            CraftingRecipe recipe = named.recipe();
            int perCraft = Math.max(1, recipe.getResultItem(level.registryAccess()).getCount());
            int times = (count - have + perCraft - 1) / perCraft;

            Set<Item> nextPath = new HashSet<>(path);
            nextPath.add(item);

            // Ensure every ingredient (times `times`) is available first. The same item can appear
            // in several recipe slots (a pickaxe uses three planks), so the needs are summed.
            // Tag alternatives are OR-ed: only the alternative we actually chose counts, never all
            // of them at once (that is what produced phantom demand in modpacks).
            java.util.Map<Item, Integer> required = new java.util.LinkedHashMap<>();
            boolean ready=canCraftBatch(recipe,times);
            for (Ingredient ingredient : recipe.getIngredients()) {
                if(ready)break;
                if (ingredient.isEmpty()) {
                    continue;
                }
                ItemStack[] options = ingredient.getItems();
                if (options.length == 0) {
                    continue;
                }
                required.merge(chooseIngredient(options), times, Integer::sum);
            }
            for (java.util.Map.Entry<Item, Integer> entry : required.entrySet()) {
                if (!ensure(entry.getKey(), entry.getValue(), depth + 1, nextPath)) {
                    return false;
                }
            }

            // Then craft, one operation at a time, stopping as soon as we have enough.
            int made = 0;
            for (int i = 0; i < times && countItem(item) < count; i++) {
                if (inventoryFull || operations>=MAX_CRAFTS || !canCraftNow(recipe)) {
                    break;
                }
                int produced = craftOnce(recipe);
                if (produced <= 0) {
                    break;
                }
                made += produced;
                MaidHealing.worked(maid);
                MaidHealing.crafted(maid);
                operations++;
            }
            if (made > 0) {
                crafted.add(item.getDescription().getString() + " ×" + made);
            }
            return countItem(item) >= count;
        }

        /**
         * One crafting operation. Ingredients are removed BEFORE the result is inserted, so the
         * freed slots can hold the output; if it still does not fit, the ingredients are put back
         * and nothing is crafted (the old code dropped the overflow on the ground and kept going).
         *
         * @return number of items produced, 0 when nothing happened.
         */
        private int craftOnce(CraftingRecipe recipe) {
            int[] planned=plan(recipe,1);if(planned==null)return 0;
            CraftingInput input = buildInput(recipe,planned);
            ItemStack output = assemble(recipe,input);
            if (output.isEmpty()) {
                return 0;
            }
            List<ItemStack> taken = new ArrayList<>();
            List<Integer> slots = new ArrayList<>();
            for (Ingredient ingredient : recipe.getIngredients()) {
                if (ingredient.isEmpty()) continue;
                int slot = planned[taken.size()];
                ItemStack stack = slot < 0 ? ItemStack.EMPTY : inv.extractItem(slot, 1, false);
                if (stack.isEmpty()) {
                    for (int i = 0; i < taken.size(); i++) inv.insertItem(slots.get(i), taken.get(i), false);
                    return 0;
                }
                slots.add(slot);
                taken.add(stack);
            }
            if (!ItemHandlerHelper.insertItemStacked(products, output.copy(), true).isEmpty()) {
                for (int i = 0; i < taken.size(); i++) inv.insertItem(slots.get(i), taken.get(i), false);
                inventoryFull = true;
                return 0;
            }
            ItemHandlerHelper.insertItemStacked(products, output.copy(), false);
            for (ItemStack stack : taken) {
                consumed.merge(stack.getItem(), stack.getCount(), Integer::sum);
            }
            for (ItemStack remaining : recipe.getRemainingItems(input)) {
                if (!remaining.isEmpty()) {
                    var rest = ItemHandlerHelper.insertItemStacked(products, remaining.copy(), false);
                    if (!rest.isEmpty()) TaskOutput.give(maid, rest);
                }
            }
            return output.getCount();
        }

        private int[] plan(CraftingRecipe recipe,int times){
            var cells=recipe.getIngredients().stream().filter(i->!i.isEmpty()).toList();
            if(cells.isEmpty() || cells.size()>9 || times<=0 || times>MAX_CRAFTS)return null;
            int[] counts=new int[inv.getSlots()];int available=0;
            for(int i=0;i<counts.length;i++){
                var stack=inv.getStackInSlot(i);if(stack.isEmpty())continue;
                counts[i]=inv.extractItem(i,Math.min(stack.getCount(),cells.size()*times),true).getCount();available+=counts[i];
            }
            if(available<cells.size()*times)return null;
            return com.miao.maidtools.IngredientPlan.match(cells.size()*times,counts,
                    (cell,slot)->cells.get(cell%cells.size()).test(inv.getStackInSlot(slot)));
        }
        private boolean canCraftBatch(CraftingRecipe recipe,int times){return plan(recipe,times)!=null;}

        /**
         * Ingredient tags list many alternatives (every modded plank type, for example). Pick one she
         * actually has, then one that can be crafted, instead of blindly taking the first entry.
         */
        private Item chooseIngredient(ItemStack[] options) {
            for (ItemStack option : options) {
                if (countItem(option.getItem()) > 0) {
                    return option.getItem();
                }
            }
            // Nothing owned directly: prefer the option whose own recipe she can satisfy RIGHT NOW
            // (spruce planks when she carries spruce logs, not oak planks just because oak comes first).
            for (ItemStack option : options) {
                CraftingRecipe recipe = findRecipe(option.getItem());
                if (recipe != null && canCraftNow(recipe)) {
                    return option.getItem();
                }
            }
            for (ItemStack option : options) {
                if (findRecipe(option.getItem()) != null) {
                    return option.getItem();
                }
            }
            return options[0].getItem();
        }

        /** Precise report of what was produced and consumed; the model must not embellish it. */
        String summary(Item target) {
            StringBuilder out = new StringBuilder("合成完成（请按以下内容汇报，不要编造其它材料）：");
            out.append("\n产出：").append(target.getDescription().getString());
            out.append("\n实际消耗：");
            if (consumed.isEmpty()) {
                out.append("无");
            } else {
                boolean first = true;
                for (java.util.Map.Entry<Item, Integer> entry : consumed.entrySet()) {
                    if (!first) {
                        out.append("、");
                    }
                    first = false;
                    out.append(entry.getKey().getDescription().getString())
                            .append("×").append(entry.getValue());
                }
            }
            out.append("\n中间产物：");
            if (crafted.isEmpty()) {
                out.append("无");
            } else {
                out.append(String.join("、", crafted));
            }
            return out.toString();
        }

        int countItem(Item item) {
            int total = 0;
            for (int slot = 0; slot < inv.getSlots(); slot++) {
                ItemStack stack = inv.getStackInSlot(slot);
                if (!stack.isEmpty() && stack.getItem() == item) {
                    total += stack.getCount();
                }
            }
            return total;
        }

        CraftingRecipe findRecipe(Item item) {
            Named named = chooseRecipe(level, item, this::canCraftNow);
            return named == null ? null : named.recipe();
        }

        /** Explains exactly what is missing (and how much), instead of a vague "做不了". */
        String failure(Item target, int count) {
            StringBuilder out = new StringBuilder("没能做够 " + target.getDescription().getString()
                    + "（现有 " + countItem(target) + "/" + count + "）。");
            if (inventoryFull) {
                out.append("背包满了，先让我 store_items 存一下东西。");
            }
            if (!deficits.isEmpty()) {
                out.append("缺少：");
                boolean first = true;
                for (java.util.Map.Entry<Item, Integer> entry : deficits.entrySet()) {
                    if (!first) {
                        out.append("、");
                    }
                    first = false;
                    out.append(entry.getKey().getDescription().getString())
                            .append("×").append(entry.getValue());
                }
                out.append("。");
            } else if (!inventoryFull) {
                out.append("配方里的材料对不上，可能是模组特殊配方。");
            }
            if (!crafted.isEmpty()) {
                out.append("（已经做出了：").append(String.join("、", crafted)).append("）");
            }
            return out.toString();
        }

        boolean canCraftNow(CraftingRecipe recipe) {
            return canCraftBatch(recipe,1);
        }

        ItemStack assemble(CraftingRecipe recipe,CraftingInput input) {
            ItemStack out = recipe.assemble(input, level.registryAccess());
            if (out.isEmpty()) {
                // Some (modded) recipes validate the exact grid layout and return empty for a
                // synthetic input; fall back to the recipe's declared result.
                out = recipe.getResultItem(level.registryAccess()).copy();
            }
            return out;
        }

        CraftingInput buildInput(CraftingRecipe recipe,int[] planned) {
            List<ItemStack> grid = new ArrayList<>();
            int cell=0;
            for (Ingredient ingredient : recipe.getIngredients()) {
                if (ingredient.isEmpty()) {
                    grid.add(ItemStack.EMPTY);
                    continue;
                }
                ItemStack match = inv.getStackInSlot(planned[cell++]);
                grid.add(match.isEmpty() ? ItemStack.EMPTY : match.copyWithCount(1));
            }
            while (grid.size() < 9) {
                grid.add(ItemStack.EMPTY);
            }
            return CraftingInput.of(3, 3, grid);
        }

    }

    private static Item resolveItem(String query) {
        if (query == null || query.isBlank()) {
            return null;
        }
        String text = query.trim().toLowerCase(Locale.ROOT);
        ResourceLocation id = ResourceLocation.tryParse(text.contains(":") ? text : "minecraft:" + text);
        if (id != null) {
            Item item = BuiltInRegistries.ITEM.get(id);
            if (item != null && item != net.minecraft.world.item.Items.AIR) {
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

    /** Every crafting recipe that produces {@code item}. */
    private static List<Named> recipesFor(ServerLevel level, Item item) {
        List<Named> out = new ArrayList<>();
        for (var holder : level.getRecipeManager().getAllRecipesFor(RecipeType.CRAFTING)) {
            CraftingRecipe recipe = holder.value();
            ItemStack result = recipe.getResultItem(level.registryAccess());
            if (!result.isEmpty() && result.getItem() == item) {
                out.add(new Named(holder.id(), recipe));
            }
        }
        return out;
    }

    /**
     * Picks the recipe to actually use.
     *
     * The old "first recipe whose result matches" rule broke in modpacks: an extra mod recipe
     * (e.g. any cobblestone -> "固化石头") could be picked instead of the vanilla one, and the
     * breadth-first loop then happily consumed her cobblestone on something she never asked for.
     * Prefer a currently feasible vanilla recipe, then retain vanilla recursion as the fallback.
     */
    private static Named chooseRecipe(ServerLevel level, Item item,
            java.util.function.Predicate<CraftingRecipe> canCraftNow) {
        List<Named> candidates = recipesFor(level, item);
        if (candidates.isEmpty()) {
            return null;
        }
        if(canCraftNow!=null)for(var named:candidates)
            if("minecraft".equals(named.id().getNamespace()) && canCraftNow.test(named.recipe()))return named;
        for (Named named : candidates) {
            if ("minecraft".equals(named.id().getNamespace())) {
                return named;
            }
        }
        if (canCraftNow != null) {
            for (Named named : candidates) {
                if (canCraftNow.test(named.recipe())) {
                    return named;
                }
            }
        }
        return candidates.get(0);
    }
}
