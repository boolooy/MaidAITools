package com.miao.maidtools.tool;

import com.miao.maidtools.MaidInventory;
import net.neoforged.neoforge.items.IItemHandlerModifiable;
import com.github.tartaricacid.touhoulittlemaid.ai.manager.entity.LLMCallback;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.IntegerParameter;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.ObjectParameter;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.Parameter;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.StringParameter;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.miao.maidtools.BusyRegistry;
import com.miao.maidtools.StationManager;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import java.util.Locale;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;

/**
 * brew_potion: fill a nearby brewing stand with the maid's water bottles and ingredient, then let
 * StationManager collect the finished potions when brewing completes.
 */
public class BrewPotionTool implements WorkTool<BrewPotionTool.Args> {

    public record Args(String ingredient, int radius) {
        public static final Codec<Args> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.optionalFieldOf("ingredient", "").forGetter(Args::ingredient),
                Codec.INT.optionalFieldOf("radius", 8).forGetter(Args::radius)
        ).apply(instance, Args::new));
    }

    @Override
    public String id() {
        return "brew_potion";
    }

    @Override
    public String summary(EntityMaid maid) {
        return "用附近的炼药台炼药：把背包里的水瓶和材料放进炼药台，等它炼好后自动把药水收回背包。"
                + "ingredient 填材料（如 minecraft:nether_wart、minecraft:blaze_powder），需要台子附近有炼药台。";
    }

    @Override
    public Parameter parameters(ObjectParameter root, EntityMaid maid) {
        StringParameter ingredient = StringParameter.create()
                .setDescription("炼药材料 id 或中文名，例如 minecraft:nether_wart、下界疣");
        IntegerParameter radius = IntegerParameter.create()
                .setDescription("搜索炼药台的半径，默认 8，范围 2-24")
                .setMinimum(2).setMaximum(24).setDefaultValue("8");
        root.addProperties("ingredient", ingredient, true);
        root.addProperties("radius", radius, false);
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
            return callback.addToolResult("现在没法炼药。", toolCallId);
        }
        if (BusyRegistry.isBusy(maid.getUUID())) {
            return callback.addToolResult("我正在" + BusyRegistry.current(maid.getUUID())
                    + "，做完再叫我。（也可以说“停下”）", toolCallId);
        }
        Item ingredient = resolveItem(args.ingredient());
        if (ingredient == null) {
            return callback.addToolResult("找不到材料“" + args.ingredient() + "”。", toolCallId);
        }
        int radius = Math.max(2, Math.min(24, args.radius()));
        BlockPos standPos = null;
        for (BlockPos pos : BlockPos.betweenClosed(
                maid.blockPosition().offset(-radius, -4, -radius),
                maid.blockPosition().offset(radius, 4, radius))) {
            if (level.getBlockEntity(pos) instanceof BrewingStandBlockEntity && !StationManager.inUse(level,pos)) {
                standPos = pos.immutable();
                break;
            }
        }
        if (standPos == null || !(level.getBlockEntity(standPos) instanceof BrewingStandBlockEntity stand)) {
            return callback.addToolResult("附近没有炼药台（半径 " + radius + " 格内）。", toolCallId);
        }
        var inv = MaidInventory.carried(maid);

        // Work out the whole chain. Some ingredients only work on an awkward potion, so the nether
        // wart stage has to happen first - within this same job, not as a second request.
        List<Item> stages = new java.util.ArrayList<>();
        ItemStack ingredientStack = new ItemStack(ingredient);
        var brewing = level.potionBrewing();
        ItemStack waterBottle = net.minecraft.world.item.alchemy.PotionContents.createItemStack(
                Items.POTION, net.minecraft.world.item.alchemy.Potions.WATER);
        ItemStack awkwardPotion = net.minecraft.world.item.alchemy.PotionContents.createItemStack(
                Items.POTION, net.minecraft.world.item.alchemy.Potions.AWKWARD);
        boolean direct = brewing.hasMix(waterBottle, ingredientStack);
        boolean needsAwkward = brewing.hasMix(awkwardPotion, ingredientStack);
        boolean hasAwkward = false;
        for (int slot = 0; slot < inv.getSlots(); slot++) {
            ItemStack stack = inv.getStackInSlot(slot);
            if (!stack.is(Items.POTION)) {
                continue;
            }
            var contents = stack.get(net.minecraft.core.component.DataComponents.POTION_CONTENTS);
            if (contents != null && contents.potion().isPresent()
                    && contents.potion().get().value() == net.minecraft.world.item.alchemy.Potions.AWKWARD.value()) {
                hasAwkward = true;
                break;
            }
        }
        if (!direct && needsAwkward && !hasAwkward) {
            if (findItem(inv, Items.NETHER_WART) < 0) {
                return callback.addToolResult("这个材料需要先炼“粗制的药水”，但背包里没有下界疣。", toolCallId);
            }
            stages.add(Items.NETHER_WART);
        }
        stages.add(ingredient);
        int slots = 0;
        int bottles = 0;
        for (int slot = 0; slot < 3; slot++) {
            if (!stand.getItem(slot).isEmpty()) {
                continue;
            }
            int invSlot = findBrewableBase(level, inv, stages.get(0));
            if (invSlot < 0) {
                break;
            }
            ItemStack bottle = inv.extractItem(invSlot, 1, false);
            stand.setItem(slot, bottle);
            slots |= 1 << slot;
            bottles++;
        }
        if (bottles == 0) {
            if (findItem(inv, Items.GLASS_BOTTLE) >= 0) {
                return callback.addToolResult("背包里没有可以被 " + ingredient.getDescription().getString()
                        + " 转化的药水。先用 collect_fluid(kind=water_bottle) 装 3 瓶水，再来炼药。", toolCallId);
            }
            return callback.addToolResult("没有可用药水，也没有玻璃瓶。", toolCallId);
        }
        if (stand.getItem(3).isEmpty()) {
            // The FIRST stage's ingredient (nether wart for a two-stage recipe), not the final one.
            int slot = findItem(inv, stages.get(0));
            if (slot < 0) {
                return callback.addToolResult("背包里没有 " + ingredient.getDescription().getString() + "。", toolCallId);
            }
            stand.setItem(3, inv.extractItem(slot, 1, false));
        }
        if (stand.getItem(4).isEmpty()) {
            int slot = findItem(inv, Items.BLAZE_POWDER);
            if (slot >= 0) {
                stand.setItem(4, inv.extractItem(slot, 1, false));
            }
        }
        String busy = StationManager.watch(maid, standPos, stages, slots);
        if (busy != null) {
            return callback.addToolResult(busy, toolCallId);
        }
        return callback.addToolResult("已放好 " + bottles + " 瓶水和 "
                + ingredient.getDescription().getString() + "，炼好后我会收好药水。", toolCallId);
    }

    /**
     * Picks a potion in her bag that the ingredient can actually transform (water + nether wart,
     * awkward + golden carrot, ...). Falls back to any water bottle.
     */
    private static int findBrewableBase(ServerLevel level, IItemHandlerModifiable inv, Item ingredient) {
        var brewing = level.potionBrewing();
        ItemStack ingredientStack = new ItemStack(ingredient);
        for (int slot = 0; slot < inv.getSlots(); slot++) {
            ItemStack stack = inv.getStackInSlot(slot);
            if (stack.isEmpty() || !stack.is(Items.POTION)) {
                continue;
            }
            if (brewing.hasMix(stack, ingredientStack)) {
                return slot;
            }
        }
        return findWaterBottle(inv);
    }

    private static int findWaterBottle(IItemHandlerModifiable inv) {
        for (int slot = 0; slot < inv.getSlots(); slot++) {
            ItemStack stack = inv.getStackInSlot(slot);
            if (!stack.is(Items.POTION)) {
                continue;
            }
            PotionContents contents = stack.get(net.minecraft.core.component.DataComponents.POTION_CONTENTS);
            if (contents != null && contents.potion().isPresent()
                    && contents.potion().get().value() == net.minecraft.world.item.alchemy.Potions.WATER.value()) {
                return slot;
            }
        }
        return -1;
    }

    private static int findItem(IItemHandlerModifiable inv, Item item) {
        for (int slot = 0; slot < inv.getSlots(); slot++) {
            if (inv.getStackInSlot(slot).getItem() == item) {
                return slot;
            }
        }
        return -1;
    }

    private static Item resolveItem(String query) {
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
