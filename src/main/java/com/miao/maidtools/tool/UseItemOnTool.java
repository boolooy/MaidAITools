package com.miao.maidtools.tool;

import com.miao.maidtools.MaidInventory;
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
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Shearable;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * use_item_on: right-click an entity or a block with whatever is in her main hand
 * (shears on sheep, bucket on cow, glass bottle on a beehive, bonemeal on crops...).
 */
public class UseItemOnTool implements WorkTool<UseItemOnTool.Args> {

    public record Args(String target, int radius) {
        public static final Codec<Args> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.optionalFieldOf("target", "").forGetter(Args::target),
                Codec.INT.optionalFieldOf("radius", 8).forGetter(Args::radius)
        ).apply(instance, Args::new));
    }

    @Override
    public String id() {
        return "use_item_on";
    }

    @Override
    public String summary(EntityMaid maid) {
        return "用手上的物品右击附近的目标。实体目标写名字关键词（羊、牛、蜜蜂），方块目标写方块 id（minecraft:beehive）。"
                + "典型用法：剪刀剪羊毛、铁桶挤奶、玻璃瓶装蜂蜜、骨粉催熟、锄头耕地。";
    }

    @Override
    public Parameter parameters(ObjectParameter root, EntityMaid maid) {
        StringParameter target = StringParameter.create()
                .setDescription("实体名字关键词或方块 id，例如 羊、minecraft:beehive；留空表示最近的活体目标");
        IntegerParameter radius = IntegerParameter.create()
                .setDescription("搜索半径（格），默认 8，范围 2-32")
                .setMinimum(2).setMaximum(32).setDefaultValue("8");
        root.addProperties("target", target, false);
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
            return callback.addToolResult("现在没法使用物品。", toolCallId);
        }
        String query = args.target() == null ? "" : args.target().trim().toLowerCase(Locale.ROOT);
        int radius = Math.max(2, Math.min(32, args.radius()));
        ItemStack held = maid.getMainHandItem();

        // 1) entity first (shearing / interaction)
        List<LivingEntity> entities = level.getEntitiesOfClass(LivingEntity.class,
                        maid.getBoundingBox().inflate(radius)).stream()
                .filter(entity -> entity != maid && entity.isAlive())
                .filter(entity -> !(entity instanceof net.minecraft.world.entity.player.Player))
                .filter(entity -> matchesEntity(query, entity))
                .sorted(Comparator.comparingDouble(maid::distanceToSqr))
                .toList();
        if (!entities.isEmpty()) {
            LivingEntity target = entities.get(0);
            return callback.addToolResult(interactEntity(maid, level, target, held), toolCallId);
        }

        // 2) block (useOn) — accept a display name too ("工作台", "草方块"), not only an id. Player
        // placed blocks are allowed here: crafting tables, brewing stands, farmland and soil are
        // meant to be USED, not destroyed.
        if (!query.isEmpty()) {
            BlockPos best = null;
            double bestDist = Double.MAX_VALUE;
            for (BlockPos pos : BlockPos.betweenClosed(
                    maid.blockPosition().offset(-radius, -4, -radius),
                    maid.blockPosition().offset(radius, 4, radius))) {
                BlockState state = level.getBlockState(pos);
                ResourceLocation id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
                boolean idMatch = id != null && id.toString().toLowerCase(Locale.ROOT).contains(query);
                boolean nameMatch = state.getBlock().getName().getString().toLowerCase(Locale.ROOT)
                        .contains(query);
                if (!idMatch && !nameMatch) {
                    continue;
                }
                double dist = maid.distanceToSqr(Vec3.atCenterOf(pos));
                if (dist < bestDist) {
                    bestDist = dist;
                    best = pos.immutable();
                }
            }
            if (best != null) {
                // Make sure she actually holds a useful tool (hoe for soil, bone meal for crops...).
                ItemStack suitable = suitableFor(maid, level.getBlockState(best));
                if (!suitable.isEmpty() && suitable.getItem() != held.getItem()) {
                    equip(maid, suitable);
                    held = maid.getMainHandItem();
                }
                String result = useOnBlock(maid, level, best, held);
                org.apache.logging.log4j.LogManager.getLogger("maid_ai_tools").info(
                        "use_item_on maid={} block={} at={} item={} result={}", maid.getUUID(),
                        BuiltInRegistries.BLOCK.getKey(level.getBlockState(best).getBlock()), best,
                        held.getItem(), result);
                return callback.addToolResult(result, toolCallId);
            }
        }
        return callback.addToolResult("附近没有找到可使用的目标"
                + (query.isEmpty() ? "。" : "“" + args.target() + "”。"), toolCallId);
    }

    private static boolean matchesEntity(String query, LivingEntity entity) {
        if (query.isEmpty()) {
            return true;
        }
        ResourceLocation id = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
        String idText = id == null ? "" : id.toString().toLowerCase(Locale.ROOT);
        String name = entity.getDisplayName().getString().toLowerCase(Locale.ROOT);
        return idText.contains(query) || name.contains(query);
    }

    private static String interactEntity(EntityMaid maid, ServerLevel level, LivingEntity target,
            ItemStack held) {
        if (held.isEmpty()) {
            return "我手上没拿东西。";
        }
        try {
            if (held.getItem() instanceof net.minecraft.world.item.ShearsItem
                    && target instanceof Shearable shearable && shearable.readyForShearing()) {
                MaidHealing.worked(maid);
                var extension = (net.neoforged.neoforge.common.extensions.IEntityExtension) target;
                if (extension.captureDrops() != null) {
                    shearable.shear(SoundSource.PLAYERS);
                } else {
                    var drops = new java.util.ArrayList<net.minecraft.world.entity.item.ItemEntity>();
                    extension.captureDrops(drops);
                    try {
                        shearable.shear(SoundSource.PLAYERS);
                    } finally {
                        extension.captureDrops(null);
                        for (var drop : drops) TaskOutput.give(maid, drop.getItem());
                    }
                }
                return "给 " + target.getDisplayName().getString() + " 剪了毛。";
            }
            // A real player instance: many items (name tags, buckets, modded items) dereference the
            // player and would NPE or silently misbehave with the null we used to pass here. We hand
            // the fake player her REAL stack, run the interaction, then write the outcome (consumed /
            // filled stack) back to her hand so the item is actually spent and any product is hers.
            net.minecraft.world.entity.player.Player actor =
                    net.neoforged.neoforge.common.util.FakePlayerFactory.getMinecraft(level);
            actor.getInventory().clearContent();
            actor.setItemInHand(InteractionHand.MAIN_HAND, held);
            try {
                var input = held.getItem();
                InteractionResult result = held.interactLivingEntity(actor, target, InteractionHand.MAIN_HAND);
                ItemStack outcome = actor.getItemInHand(InteractionHand.MAIN_HAND);
                actor.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                takeBackFrom(maid, actor);
                finishInteraction(maid, input, outcome);
                if (result.consumesAction()) {
                    MaidHealing.worked(maid);
                    return "对 " + target.getDisplayName().getString() + " 使用了 "
                            + held.getHoverName().getString() + "。";
                }
                return "用 " + held.getHoverName().getString() + " 对 "
                        + target.getDisplayName().getString() + " 没有反应。";
            } finally {
                actor.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                actor.getInventory().clearContent();
            }
        } catch (Exception exception) {
            return "对实体使用物品失败：" + exception.getMessage();
        }
    }

    /** Best item in her backpack for interacting with this block (empty when nothing applies). */
    private static ItemStack suitableFor(EntityMaid maid, BlockState state) {
        java.util.function.Predicate<net.minecraft.world.item.Item> wanted = null;
        if (state.is(net.minecraft.tags.BlockTags.DIRT)
                || state.is(net.minecraft.world.level.block.Blocks.GRASS_BLOCK)
                || state.is(net.minecraft.world.level.block.Blocks.DIRT_PATH)
                || state.is(net.minecraft.world.level.block.Blocks.FARMLAND)) {
            wanted = item -> item instanceof net.minecraft.world.item.HoeItem;
        } else if (state.is(net.minecraft.tags.BlockTags.CROPS)
                || state.getBlock() instanceof net.minecraft.world.level.block.SaplingBlock) {
            wanted = item -> item == Items.BONE_MEAL;
        } else if (state.is(net.minecraft.tags.BlockTags.LEAVES)) {
            wanted = item -> item == Items.SHEARS;
        } else if (state.getBlock() instanceof net.minecraft.world.level.block.BeehiveBlock) {
            wanted = item -> item == Items.GLASS_BOTTLE;
        }
        if (wanted == null) {
            return ItemStack.EMPTY;
        }
        var inv = MaidInventory.carried(maid);
        for (int slot = 0; slot < inv.getSlots(); slot++) {
            ItemStack stack = inv.getStackInSlot(slot);
            if (!stack.isEmpty() && wanted.test(stack.getItem())) {
                return stack;
            }
        }
        return ItemStack.EMPTY;
    }

    /** Swaps the wanted item into the main hand, putting the old one back in the backpack. */
    private static void equip(EntityMaid maid, ItemStack wanted) {
        try {
            var inv = MaidInventory.carried(maid);
            for (int slot = 0; slot < inv.getSlots(); slot++) {
                if (inv.getStackInSlot(slot) == wanted) {
                    ItemStack previous = maid.getMainHandItem();
                    inv.setStackInSlot(slot, previous);
                    maid.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, wanted);
                    return;
                }
            }
        } catch (Exception ignored) {
            // keep whatever she holds
        }
    }

    private static String useOnBlock(EntityMaid maid, ServerLevel level, BlockPos pos, ItemStack held) {
        if (held.isEmpty()) {
            return "我手上没拿东西。";
        }
        try {
            BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(pos), net.minecraft.core.Direction.UP,
                    pos, false);
            net.minecraft.world.entity.player.Player actor =
                    net.neoforged.neoforge.common.util.FakePlayerFactory.getMinecraft(level);
            actor.getInventory().clearContent();
            actor.setItemInHand(InteractionHand.MAIN_HAND, held);
            try {
                var input = held.getItem();
                UseOnContext context = new UseOnContext(actor, InteractionHand.MAIN_HAND, hit);
                InteractionResult result = held.useOn(context);
                boolean acted = result.consumesAction() && result != InteractionResult.PASS;
                if (!acted) {
                    BlockState state = level.getBlockState(pos);
                    net.minecraft.world.ItemInteractionResult itemResult =
                            state.useItemOn(held, level, actor, InteractionHand.MAIN_HAND, hit);
                    acted = itemResult.consumesAction();
                }
                ItemStack outcome = actor.getItemInHand(InteractionHand.MAIN_HAND);
                actor.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                takeBackFrom(maid, actor);
                finishInteraction(maid, input, outcome);
                if (acted) {
                    MaidHealing.worked(maid);
                    return "对 " + BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock())
                            + " 使用了 " + held.getHoverName().getString() + "。";
                }
                return "在这个方块上没有反应。";
            } finally {
                actor.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                actor.getInventory().clearContent();
            }
        } catch (Exception exception) {
            return "对方块使用物品失败：" + exception.getMessage();
        }
    }

    private static void finishInteraction(EntityMaid maid, net.minecraft.world.item.Item input, ItemStack outcome) {
        if (!outcome.isEmpty() && !outcome.is(input)) {
            TaskOutput.give(maid, outcome);
            outcome = ItemStack.EMPTY;
        }
        maid.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, outcome);
    }

    /** Moves everything the fake player ended up with (offhand/inventory) into her backpack. */
    private static void takeBackFrom(EntityMaid maid, net.minecraft.world.entity.player.Player actor) {
        try {
            var inv = actor.getInventory();
            for (int i = 0; i < inv.getContainerSize(); i++) {
                ItemStack stack = inv.getItem(i);
                if (stack.isEmpty()) {
                    continue;
                }
                inv.setItem(i, ItemStack.EMPTY);
                try {
                    TaskOutput.give(maid, stack);
                } catch (Exception exception) {
                    // The caller wipes the fake player next, so a stack not handed over here would vanish.
                    com.miao.maidtools.MaidAiToolsMod.LOGGER.warn("use_item_on could not hand {} to maid={}, dropping it: {}",
                            stack, maid.getUUID(), exception.toString());
                    net.minecraft.world.level.block.Block.popResource(maid.level(), maid.blockPosition(), stack);
                }
            }
        } catch (Exception exception) {
            com.miao.maidtools.MaidAiToolsMod.LOGGER.warn("use_item_on could not collect results for maid={}: {}",
                    maid.getUUID(), exception.toString());
        }
    }
}
