package com.miao.maidtools.tool;

import com.miao.maidtools.TaskOutput;

import com.miao.maidtools.MaidHealing;

import com.github.tartaricacid.touhoulittlemaid.ai.manager.entity.LLMCallback;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.IntegerParameter;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.ObjectParameter;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.Parameter;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.miao.maidtools.PlacedBlockTracker;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.items.ItemStackHandler;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * reclaim_blocks: one-shot cleanup of every bridge / pillar block the maid placed herself.
 * The blocks are broken remotely and their drops go into her backpack.
 */
public class ReclaimBlocksTool implements WorkTool<ReclaimBlocksTool.Args> {

    private static final Logger LOGGER = LogManager.getLogger("maid_ai_tools");

    public record Args(int radius) {
        public static final Codec<Args> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.INT.optionalFieldOf("radius", 0).forGetter(Args::radius)
        ).apply(instance, Args::new));
    }

    @Override
    public String id() {
        return "reclaim_blocks";
    }

    @Override
    public String summary(EntityMaid maid) {
        return "一次性收回你自己搭路/垫高时放下的方块，有绑定就送进成品箱，否则收进背包。radius 留 0 表示收回所有你放过的方块；"
                + "填数字则只收回该半径内的。只收你自己放的（不会动玩家建筑和天然方块）。";
    }

    @Override
    public Parameter parameters(ObjectParameter root, EntityMaid maid) {
        IntegerParameter radius = IntegerParameter.create()
                .setDescription("只收回该半径内的方块；0 表示全部，最大 256")
                .setMinimum(0).setMaximum(256).setDefaultValue("0");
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
            return callback.addToolResult("现在没法操作方块。", toolCallId);
        }
        int radius = Math.max(0, Math.min(256, args.radius()));
        List<BlockPos> built = PlacedBlockTracker.maidBuilt(level.dimension());
        int reclaimed = 0;
        for (BlockPos pos : built) {
            if (radius > 0 && maid.blockPosition().distSqr(pos) > (double) radius * radius) {
                continue;
            }
            if (!level.isLoaded(pos)) {
                continue;   // unloaded chunk: getBlockState would report air and wrongly forget it
            }
            BlockState state = level.getBlockState(pos);
            if (state.isAir()) {
                PlacedBlockTracker.forgetMaid(level.dimension(), pos);
                continue;
            }
            List<ItemStack> drops = Block.getDrops(state, level, pos, level.getBlockEntity(pos), maid,
                    maid.getMainHandItem());
            if (!level.destroyBlock(pos, false)) {
                continue;
            }
            PlacedBlockTracker.forgetMaid(level.dimension(), pos);
            MaidHealing.worked(maid);
            reclaimed++;
            for (ItemStack drop : drops) {
                TaskOutput.give(maid, drop);
            }
        }
        LOGGER.info("reclaim_blocks maid={} radius={} reclaimed={}", maid.getUUID(), radius, reclaimed);
        if (reclaimed == 0) {
            return callback.addToolResult("没有找到我放过的方块。", toolCallId);
        }
        return callback.addToolResult("收回了 " + reclaimed + " 个方块。", toolCallId);
    }
}
