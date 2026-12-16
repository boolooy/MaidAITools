package com.miao.maidtools.tool;

import com.github.tartaricacid.touhoulittlemaid.ai.manager.entity.LLMCallback;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.IntegerParameter;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.ObjectParameter;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.Parameter;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.StringParameter;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.miao.maidtools.BusyRegistry;
import com.miao.maidtools.CollectManager;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.Locale;

/**
 * collect_fluid: start a collection job (highlight target, walk there, collect, repeat).
 */
public class CollectFluidTool implements WorkTool<CollectFluidTool.Args> {

    public record Args(String kind, int count, int radius) {
        public static final Codec<Args> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.optionalFieldOf("kind", "water_bottle").forGetter(Args::kind),
                Codec.INT.optionalFieldOf("count", 1).forGetter(Args::count),
                Codec.INT.optionalFieldOf("radius", 16).forGetter(Args::radius)
        ).apply(instance, Args::new));
    }

    @Override
    public String id() {
        return "collect_fluid";
    }

    @Override
    public String summary(EntityMaid maid) {
        return "去采集液体或生物，会自己走过去并把目标用光柱标出来。kind 可选："
                + "water_bottle（玻璃瓶装水）、dragon_breath（玻璃瓶收龙息）、honey_bottle（玻璃瓶收蜂蜜，需蜂箱满 5 级）、"
                + "water_bucket（水桶）、lava_bucket（岩浆桶）、powder_snow_bucket（细雪桶）、"
                + "fish_bucket（把鱼/蝾螈装进水桶）。容器会从背包自动取用。";
    }

    @Override
    public Parameter parameters(ObjectParameter root, EntityMaid maid) {
        StringParameter kind = StringParameter.create()
                .setDescription("water_bottle / dragon_breath / honey_bottle / water_bucket / lava_bucket / "
                        + "powder_snow_bucket / fish_bucket");
        IntegerParameter count = IntegerParameter.create()
                .setDescription("采集几个，默认 1，范围 1-16")
                .setMinimum(1).setMaximum(16).setDefaultValue("1");
        IntegerParameter radius = IntegerParameter.create()
                .setDescription("搜索半径（格），默认 16，范围 4-48")
                .setMinimum(4).setMaximum(48).setDefaultValue("16");
        root.addProperties("kind", kind, true);
        root.addProperties("count", count, false);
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
        if (BusyRegistry.isBusy(maid.getUUID())) {
            return callback.addToolResult("我正在" + BusyRegistry.current(maid.getUUID())
                    + "，做完再叫我。（也可以说“停下”）", toolCallId);
        }
        String kind = args.kind() == null ? "" : args.kind().trim().toLowerCase(Locale.ROOT);
        int radius = Math.max(4, Math.min(48, args.radius()));
        int count = Math.max(1, Math.min(16, args.count()));
        String problem = CollectManager.start(maid, kind, radius, count);
        if (problem != null) {
            return callback.addToolResult(problem, toolCallId);
        }
        return callback.addToolResult("好，我去采集 " + kind + "（" + count + " 个，半径 "
                + radius + " 格），目标已经标出来了。", toolCallId);
    }
}
