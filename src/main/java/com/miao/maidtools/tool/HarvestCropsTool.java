package com.miao.maidtools.tool;

import com.miao.maidtools.CropHarvester;

import com.github.tartaricacid.touhoulittlemaid.ai.manager.entity.LLMCallback;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.BoolParameter;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.IntegerParameter;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.ObjectParameter;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.Parameter;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.server.level.ServerLevel;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/** harvest_crops: gather mature wheat / carrots / potatoes / beetroots and optionally replant. */
public class HarvestCropsTool implements WorkTool<HarvestCropsTool.Args> {

    private static final Logger LOGGER = LogManager.getLogger("maid_ai_tools");

    public record Args(int count, int radius, boolean replant) {
        public static final Codec<Args> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.INT.optionalFieldOf("count", 16).forGetter(Args::count),
                Codec.INT.optionalFieldOf("radius", 12).forGetter(Args::radius),
                Codec.BOOL.optionalFieldOf("replant", true).forGetter(Args::replant)
        ).apply(instance, Args::new));
    }

    @Override
    public String id() {
        return "harvest_crops";
    }

    @Override
    public String summary(EntityMaid maid) {
        return "收割成熟的作物（小麦、胡萝卜、土豆、甜菜根），可自动补种。玩家种的农田也可以收。";
    }

    @Override
    public Parameter parameters(ObjectParameter root, EntityMaid maid) {
        IntegerParameter count = IntegerParameter.create()
                .setDescription("收几株，默认 16，范围 1-64")
                .setMinimum(1).setMaximum(64).setDefaultValue("16");
        IntegerParameter radius = IntegerParameter.create()
                .setDescription("搜索半径（格），默认 12，范围 2-32")
                .setMinimum(2).setMaximum(32).setDefaultValue("12");
        Parameter replant = BoolParameter.create()
                .setDescription("收完是否自动补种（默认是）");
        root.addProperties("count", count, false);
        root.addProperties("radius", radius, false);
        root.addProperties("replant", replant, false);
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
            return callback.addToolResult("现在没法收割。", toolCallId);
        }
        int want = Math.max(1, Math.min(64, args.count()));
        int radius = Math.max(2, Math.min(32, args.radius()));
        int harvested = CropHarvester.harvest(level, maid, radius, want, args.replant());
        LOGGER.info("harvest_crops maid={} harvested={} radius={}", maid.getUUID(), harvested, radius);
        if (harvested == 0) {
            return callback.addToolResult("没有收成（作物可能还没熟）。", toolCallId);
        }
        return callback.addToolResult("收了 " + harvested + " 株作物" + (args.replant() ? "，并补种了有空余种子的部分。" : "。"),
                toolCallId);
    }

}
