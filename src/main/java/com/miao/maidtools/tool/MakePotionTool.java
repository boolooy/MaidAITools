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
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;

/**
 * make_potion: brew a whole potion in ONE call by knowing its full ingredient chain
 * (night vision = nether wart -> golden carrot, etc.).
 */
public class MakePotionTool implements WorkTool<MakePotionTool.Args> {

    public record Args(String potion, int count) {
        public static final Codec<Args> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.optionalFieldOf("potion", "").forGetter(Args::potion),
                Codec.INT.optionalFieldOf("count", 3).forGetter(Args::count)
        ).apply(instance, Args::new));
    }

    @Override
    public String id() {
        return "make_potion";
    }

    @Override
    public String summary(EntityMaid maid) {
        return "一次做出完整药水（自动完成全部炼药阶段，不需要分次）。potion 填药水名："
                + "夜视/隐身/力量/治疗/再生/迅捷/水下呼吸/抗火/跳跃提升/中毒/缓慢/伤害/虚弱/"
                + "缓降/海龟壳，也可加“喷溅”。count 默认 3。";
    }

    @Override
    public Parameter parameters(ObjectParameter root, EntityMaid maid) {
        StringParameter potion = StringParameter.create()
                .setDescription("药水名，例如 夜视、night_vision、喷溅力量");
        IntegerParameter count = IntegerParameter.create()
                .setDescription("做几瓶，默认 3，范围 1-3（炼药台一次最多 3 瓶）")
                .setMinimum(1).setMaximum(3).setDefaultValue("3");
        root.addProperties("potion", potion, true);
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
        return callback.addToolResult(start(maid,args,null),toolCallId);
    }

    public static String start(EntityMaid maid, Args args, java.util.UUID teamStep) {
        if (!(maid.level() instanceof ServerLevel level)) {
            return "现在没法炼药。";
        }
        if (BusyRegistry.isBusy(maid.getUUID())) {
            return "我正在" + BusyRegistry.current(maid.getUUID());
        }
        String key = args.potion() == null ? "" : args.potion().trim().toLowerCase(Locale.ROOT);
        List<Item> chain = chainFor(key);
        if (chain == null) {
            return "不认识的药水：" + args.potion();
        }
        boolean splash = key.contains("喷溅") || key.contains("splash");
        if (splash) {
            chain = new ArrayList<>(chain);
            chain.add(Items.GUNPOWDER);
        }
        int count = Math.max(1, Math.min(3, args.count()));
        var inv = MaidInventory.carried(maid);

        // Report EVERYTHING missing up front instead of failing one requirement at a time.
        List<String> missing = new ArrayList<>();
        List<String> hints = new ArrayList<>();
        for (Item item : chain) {
            if (countOf(inv, item) <= 0) {
                missing.add(item.getDescription().getString());
            }
        }
        int waterBottles = countWaterBottles(inv);
        if (waterBottles < count) {
            int glass = countOf(inv, Items.GLASS_BOTTLE);
            if (glass + waterBottles < count) {
                missing.add((count - waterBottles - glass) + " 个玻璃瓶");
            } else {
                hints.add("先装 " + (count - waterBottles) + " 瓶水（我可以自己去装）");
            }
        }
        BlockPos standPos = findStand(level, maid, 8);
        boolean hasStand = standPos != null
                && level.getBlockEntity(standPos) instanceof BrewingStandBlockEntity;
        if (!hasStand) {
            if(teamStep!=null && StationManager.nearbyStandBusy(maid)) return "等待空闲酿造台";
            missing.add("附近的炼药台");
        }
        if (!missing.isEmpty() || !hints.isEmpty()) {
            StringBuilder out = new StringBuilder("现在还不能做 ");
            out.append(args.potion()).append("。");
            if (!missing.isEmpty()) {
                out.append("\n缺少：").append(String.join("、", missing));
            }
            if (!hints.isEmpty()) {
                out.append("\n可以先做：").append(String.join("；", hints));
            }
            out.append("\n准备好材料后再让我做。");
            return out.toString();
        }
        BrewingStandBlockEntity stand = (BrewingStandBlockEntity) level.getBlockEntity(standPos);
        boolean needsFuel=stand.getItem(4).isEmpty() && stand.saveWithoutMetadata(level.registryAccess()).getByte("Fuel") < chain.size();
        if(teamStep!=null && needsFuel && countOf(inv,Items.BLAZE_POWDER)<(chain.contains(Items.BLAZE_POWDER)?2:1)) return "缺少酿造用的烈焰粉燃料。";
        int slots = 0;
        int filled = 0;
        for (int slot = 0; slot < 3 && filled < count; slot++) {
            if (!stand.getItem(slot).isEmpty()) {
                continue;
            }
            int bottleSlot = findPotion(inv);
            if (bottleSlot < 0) {
                break;
            }
            stand.setItem(slot, inv.extractItem(bottleSlot, 1, false));
            slots |= 1 << slot;
            filled++;
        }
        if (filled == 0) {
            return "炼药台没有空位或没有水瓶可放。";
        }
        int ingredientSlot = find(inv, chain.get(0));
        if (ingredientSlot < 0) {
            return "背包里没有 " + chain.get(0).getDescription().getString() + "。";
        }
        stand.setItem(3, inv.extractItem(ingredientSlot, 1, false));
        if (needsFuel) {
            int fuel = find(inv, Items.BLAZE_POWDER);
            if (fuel >= 0) {
                stand.setItem(4, inv.extractItem(fuel, 1, false));
            }
        }
        String busy = StationManager.watch(maid, standPos, chain, slots);
        if (busy != null) {
            return busy;
        }
        if (teamStep!=null) { StationManager.linkTeamStep(maid,teamStep,key); return null; }
        StringBuilder steps = new StringBuilder();
        for (Item item : chain) {
            if (steps.length() > 0) {
                steps.append(" → ");
            }
            steps.append(item.getDescription().getString());
        }
        return "开始炼 " + args.potion() + " ×" + filled + "：水瓶 → " + steps
                + "。每一步约 20 秒，全部完成后我会收好药水。";
    }

    /** Full brewing chain for a potion; null when unknown. */
    public static List<Item> chainFor(String key) {
        if (key.contains("夜视") || key.contains("night")) {
            return key.contains("隐身") || key.contains("invisi")
                    ? List.of(Items.NETHER_WART, Items.GOLDEN_CARROT, Items.FERMENTED_SPIDER_EYE)
                    : List.of(Items.NETHER_WART, Items.GOLDEN_CARROT);
        }
        if (key.contains("隐身") || key.contains("invisi")) {
            return List.of(Items.NETHER_WART, Items.GOLDEN_CARROT, Items.FERMENTED_SPIDER_EYE);
        }
        if (key.contains("力量") || key.contains("strength")) {
            return List.of(Items.NETHER_WART, Items.BLAZE_POWDER);
        }
        if (key.contains("治疗") || key.contains("healing")) {
            return List.of(Items.NETHER_WART, Items.GLISTERING_MELON_SLICE);
        }
        if (key.contains("伤害") || key.contains("harming")) {
            return List.of(Items.NETHER_WART, Items.GLISTERING_MELON_SLICE, Items.FERMENTED_SPIDER_EYE);
        }
        if (key.contains("再生") || key.contains("regenerat")) {
            return List.of(Items.NETHER_WART, Items.GHAST_TEAR);
        }
        if (key.contains("迅捷") || key.contains("swift")) {
            return List.of(Items.NETHER_WART, Items.SUGAR);
        }
        if (key.contains("缓慢") || key.contains("slowness")) {
            return List.of(Items.NETHER_WART, Items.SUGAR, Items.FERMENTED_SPIDER_EYE);
        }
        if (key.contains("水下呼吸") || key.contains("water_breathing") || key.contains("breathing")) {
            return List.of(Items.NETHER_WART, Items.PUFFERFISH);
        }
        if (key.contains("抗火") || key.contains("fire_resist")) {
            return List.of(Items.NETHER_WART, Items.MAGMA_CREAM);
        }
        if (key.contains("跳跃") || key.contains("leap")) {
            return List.of(Items.NETHER_WART, Items.RABBIT_FOOT);
        }
        if (key.contains("中毒") || key.contains("poison")) {
            return List.of(Items.NETHER_WART, Items.SPIDER_EYE);
        }
        if (key.contains("缓降") || key.contains("slow_fall")) {
            return List.of(Items.NETHER_WART, Items.PHANTOM_MEMBRANE);
        }
        if (key.contains("海龟") || key.contains("turtle")) {
            return List.of(Items.NETHER_WART, Items.TURTLE_HELMET);
        }
        if (key.contains("虚弱") || key.contains("weakness")) {
            return List.of(Items.FERMENTED_SPIDER_EYE);
        }
        return null;
    }

    private static BlockPos findStand(ServerLevel level, EntityMaid maid, int radius) {
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        for (BlockPos pos : BlockPos.betweenClosed(
                maid.blockPosition().offset(-radius, -4, -radius),
                maid.blockPosition().offset(radius, 4, radius))) {
            if (!(level.getBlockEntity(pos) instanceof BrewingStandBlockEntity stand) || StationManager.inUse(level,pos)
                    || !stand.getItem(0).isEmpty() || !stand.getItem(1).isEmpty() || !stand.getItem(2).isEmpty() || !stand.getItem(3).isEmpty()) {
                continue;
            }
            double dist = maid.blockPosition().distSqr(pos);
            if (dist < bestDist) {
                bestDist = dist;
                best = pos.immutable();
            }
        }
        return best;
    }

    private static int findPotion(IItemHandlerModifiable inv) {
        for (int slot = 0; slot < inv.getSlots(); slot++) {
            ItemStack stack = inv.getStackInSlot(slot);
            if (!stack.isEmpty() && isWaterBottle(stack)) {
                return slot;
            }
        }
        return -1;
    }

    public static boolean isWaterBottle(ItemStack stack) {
        if (!stack.is(Items.POTION)) {
            return false;
        }
        net.minecraft.world.item.alchemy.PotionContents contents =
                stack.get(net.minecraft.core.component.DataComponents.POTION_CONTENTS);
        return contents != null && contents.potion().isPresent()
                && contents.potion().get().value() == net.minecraft.world.item.alchemy.Potions.WATER.value();
    }

    private static int countWaterBottles(IItemHandlerModifiable inv) {
        int total = 0;
        for (int slot = 0; slot < inv.getSlots(); slot++) {
            ItemStack stack = inv.getStackInSlot(slot);
            if (isWaterBottle(stack)) {
                total += stack.getCount();
            }
        }
        return total;
    }

    private static int find(IItemHandlerModifiable inv, Item item) {
        for (int slot = 0; slot < inv.getSlots(); slot++) {
            if (inv.getStackInSlot(slot).getItem() == item) {
                return slot;
            }
        }
        return -1;
    }

    private static int countOf(IItemHandlerModifiable inv, Item item) {
        int total = 0;
        for (int slot = 0; slot < inv.getSlots(); slot++) {
            if (inv.getStackInSlot(slot).getItem() == item) {
                total += inv.getStackInSlot(slot).getCount();
            }
        }
        return total;
    }
}
