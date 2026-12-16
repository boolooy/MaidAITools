package com.miao.maidtools.tool;

import com.miao.maidtools.MaidInventory;
import com.miao.maidtools.MaidHealing;

import com.github.tartaricacid.touhoulittlemaid.ai.manager.entity.LLMCallback;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.IntegerParameter;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.ObjectParameter;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.Parameter;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.StringParameter;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.miao.maidtools.PlacedBlockTracker;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * place_block: place a block from the maid's own inventory at an absolute position.
 */
public class PlaceBlockTool implements WorkTool<PlaceBlockTool.Args> {

    private static final double REACH = 4.5;

    public record Args(String blockId, int x, int y, int z) {
        public static final Codec<Args> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.fieldOf("block_id").forGetter(Args::blockId),
                Codec.INT.fieldOf("x").forGetter(Args::x),
                Codec.INT.fieldOf("y").forGetter(Args::y),
                Codec.INT.fieldOf("z").forGetter(Args::z)
        ).apply(instance, Args::new));
    }

    @Override
    public String id() {
        return "place_block";
    }

    @Override
    public String summary(EntityMaid maid) {
        return "在指定的绝对坐标放置一个方块。方块必须已经在女仆自己的背包里，目标位置必须是空气或可替换方块，"
                + "且与女仆的距离不超过 4.5 格。坐标格式是整数 x/y/z。";
    }

    @Override
    public Parameter parameters(ObjectParameter root, EntityMaid maid) {
        StringParameter blockId = StringParameter.create()
                .setDescription("要放置的方块 id，例如 minecraft:oak_planks、minecraft:stone、minecraft:torch");
        IntegerParameter x = IntegerParameter.create().setDescription("目标坐标 X（整数）");
        IntegerParameter y = IntegerParameter.create().setDescription("目标坐标 Y（整数）");
        IntegerParameter z = IntegerParameter.create().setDescription("目标坐标 Z（整数）");
        // addProperties(name, param) already marks the field as required.
        root.addProperties("block_id", blockId);
        root.addProperties("x", x);
        root.addProperties("y", y);
        root.addProperties("z", z);
        return root;
    }

    @Override
    public Codec<Args> codec() {
        return Args.CODEC;
    }

    @Override
    public LLMCallback perform(String toolCallId, Args args, LLMCallback callback) {
        return ToolSupport.runOnServer(callback, toolCallId, () -> place(callback.getMaid(), args));
    }

    private String place(EntityMaid maid, Args args) {
        Level level = maid.level();
        ResourceLocation id = ResourceLocation.tryParse(args.blockId());
        if (id == null) {
            return "方块 id 不合法：" + args.blockId();
        }
        Block block = BuiltInRegistries.BLOCK.get(id);
        if (block == Blocks.AIR) {
            return "找不到这个方块：" + args.blockId();
        }

        BlockPos pos = new BlockPos(args.x(), args.y(), args.z());
        if (!level.isLoaded(pos)) {
            return "目标位置还没有加载：" + args.x() + "," + args.y() + "," + args.z();
        }
        double dist = Math.sqrt(maid.distanceToSqr(Vec3.atCenterOf(pos)));
        if (dist > REACH) {
            return String.format("目标位置离我 %.1f 格，太远了，我得先走过去才能放。", dist);
        }

        BlockState existing = level.getBlockState(pos);
        if (!existing.canBeReplaced()) {
            return "那个位置已经有方块了：" + BuiltInRegistries.BLOCK.getKey(existing.getBlock());
        }

        var inv = MaidInventory.carried(maid);
        int slot = -1;
        for (int i = 0; i < inv.getSlots(); i++) {
            ItemStack stack = inv.getStackInSlot(i);
            if (!stack.isEmpty() && stack.getItem() instanceof BlockItem blockItem && blockItem.getBlock() == block) {
                slot = i;
                break;
            }
        }
        if (slot < 0) {
            return "我的背包里没有 " + id + " 这个方块，主人先给我一个吧。";
        }

        inv.extractItem(slot, 1, false);
        if (!level.setBlockAndUpdate(pos, block.defaultBlockState())) {
            inv.insertItem(slot, new ItemStack(block), false);
            return "放置失败，方块已退回背包。";
        }
        // Remember it so mine_block never tears down a block the maid built on request.
        MaidHealing.worked(maid);
        PlacedBlockTracker.record(level.dimension(), pos);
        return "在 " + args.x() + "," + args.y() + "," + args.z() + " 放好了 " + id + "。";
    }
}
