package com.miao.maidtools.tool;

import com.miao.maidtools.MaidInventory;
import com.miao.maidtools.MaidHealing;

import com.github.tartaricacid.touhoulittlemaid.ai.manager.entity.LLMCallback;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.IntegerParameter;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.ObjectParameter;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.Parameter;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.Locale;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Shearable;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;

/** equip_armor: wear the best armour pieces from the backpack (one per slot). */
public class EquipArmorTool implements WorkTool<EquipArmorTool.Args> {

    public record Args(boolean onlyMissing) {
        public static final Codec<Args> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.BOOL.optionalFieldOf("only_missing", false).forGetter(Args::onlyMissing)
        ).apply(instance, Args::new));
    }

    @Override
    public String id() {
        return "equip_armor";
    }

    @Override
    public String summary(EntityMaid maid) {
        return "把背包里防御力最高的头盔/胸甲/护腿/靴子穿上。only_missing=true 时只补空着的部位，不替换已穿更好的。";
    }

    @Override
    public Parameter parameters(ObjectParameter root, EntityMaid maid) {
        root.addProperties("only_missing",
                com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.BoolParameter
                        .create().setDescription("只补空着的部位，不替换已有护甲，默认 false"),
                false);
        return root;
    }

    @Override
    public Codec<Args> codec() {
        return Args.CODEC;
    }

    @Override
    public LLMCallback perform(String toolCallId, Args args, LLMCallback callback) {
        EntityMaid maid = callback.getMaid();
        try {
            var inv = MaidInventory.carried(maid);
            EquipmentSlot[] slots = {
                    EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET
            };
            StringBuilder report = new StringBuilder();
            java.util.List<String> seen = new java.util.ArrayList<>();
            for (EquipmentSlot slot : slots) {
                ItemStack worn = maid.getItemBySlot(slot);
                double wornValue = armorValue(worn);
                int bestSlot = -1;
                double bestValue = wornValue;
                for (int i = 0; i < inv.getSlots(); i++) {
                    ItemStack stack = inv.getStackInSlot(i);
                    if (stack.isEmpty()) {
                        continue;
                    }
                    // Trust the game's own slot resolution instead of "instanceof ArmorItem": modded
                    // armour and anything with an equippable component resolve correctly here.
                    EquipmentSlot itemSlot;
                    try {
                        itemSlot = maid.getEquipmentSlotForItem(stack);
                    } catch (Exception exception) {
                        itemSlot = stack.getItem() instanceof ArmorItem armor
                                ? armor.getEquipmentSlot() : null;
                    }
                    if (itemSlot != slot) {
                        continue;
                    }
                    double value = armorValue(stack);
                    seen.add(stack.getHoverName().getString() + "(" + slotName(slot)
                            + ", " + String.format("%.1f", value) + ")");
                    if (value > bestValue + 0.5) {
                        bestValue = value;
                        bestSlot = i;
                    }
                }
                if (bestSlot < 0) {
                    continue;
                }
                if (args.onlyMissing() && !worn.isEmpty() && wornValue > 0) {
                    continue;   // only_missing: skip occupied slots
                }
                ItemStack picked = inv.extractItem(bestSlot,
                        inv.getStackInSlot(bestSlot).getCount(), false);
                if (picked.isEmpty()) {
                    continue;
                }
                MaidHealing.worked(maid);
                maid.setItemSlot(slot, picked);
                if (!worn.isEmpty()) {
                    ItemStack leftover = inv.insertItem(bestSlot, worn.copy(), false);
                    if (!leftover.isEmpty()) {
                        net.minecraft.world.level.block.Block.popResource(maid.level(),
                                maid.blockPosition(), leftover);
                    }
                }
                report.append(slotName(slot)).append("→").append(picked.getHoverName().getString())
                        .append("(").append(String.format("%.1f", bestValue)).append(") ");
            }
            org.apache.logging.log4j.LogManager.getLogger("maid_ai_tools").info(
                    "equip_armor maid={} seen={} changed={}", maid.getUUID(), seen, report);
            if (report.length() == 0) {
                if (seen.isEmpty()) {
                    return callback.addToolResult("背包里没有找到任何护甲。", toolCallId);
                }
                return callback.addToolResult("背包里的护甲都不比身上的好：" + String.join("、", seen),
                        toolCallId);
            }
            return callback.addToolResult("已换好护甲：" + report
                    + "（当前穿戴：头=" + maid.getItemBySlot(EquipmentSlot.HEAD).getHoverName().getString()
                    + "，胸=" + maid.getItemBySlot(EquipmentSlot.CHEST).getHoverName().getString()
                    + "，腿=" + maid.getItemBySlot(EquipmentSlot.LEGS).getHoverName().getString()
                    + "，脚=" + maid.getItemBySlot(EquipmentSlot.FEET).getHoverName().getString() + "）",
                    toolCallId);
        } catch (Exception exception) {
            return callback.addToolResult("换护甲时出错：" + exception.getMessage(), toolCallId);
        }
    }

    private static String slotName(EquipmentSlot slot) {
        return switch (slot) {
            case HEAD -> "头盔";
            case CHEST -> "胸甲";
            case LEGS -> "护腿";
            case FEET -> "靴子";
            default -> slot.getName();
        };
    }

    /**
     * Armour strength. In 1.21.1 the defence value lives on ArmorItem (getDefense/getToughness);
     * it is NOT stored in the stack's ATTRIBUTE_MODIFIERS component, which is why everything read
     * as 0.0 before. Modded armour that is not ArmorItem falls back to the item's default modifiers.
     */
    private static double armorValue(ItemStack stack) {
        if (stack.isEmpty()) {
            return 0.0;
        }
        try {
            if (stack.getItem() instanceof ArmorItem armor) {
                return armor.getDefense() + armor.getToughness() * 0.5;
            }
            var modifiers = stack.get(net.minecraft.core.component.DataComponents.ATTRIBUTE_MODIFIERS);
            if (modifiers == null) {
                modifiers = stack.getItem().getDefaultAttributeModifiers();
            }
            double value = 0.0;
            for (var entry : modifiers.modifiers()) {
                if (entry.attribute().equals(net.minecraft.world.entity.ai.attributes.Attributes.ARMOR)) {
                    value += entry.modifier().amount();
                } else if (entry.attribute().equals(
                        net.minecraft.world.entity.ai.attributes.Attributes.ARMOR_TOUGHNESS)) {
                    value += entry.modifier().amount() * 0.5;
                }
            }
            return value;
        } catch (Exception exception) {
            return 0.0;
        }
    }
}
