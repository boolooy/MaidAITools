package com.miao.maidtools.tool;

import com.github.tartaricacid.touhoulittlemaid.ai.manager.entity.LLMCallback;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.IntegerParameter;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.ObjectParameter;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.Parameter;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.StringParameter;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.miao.maidtools.BusyRegistry;
import com.miao.maidtools.CombatManager;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * attack_target: pick a specific nearby entity (modded mobs included) and fight it directly.
 */
public class AttackTargetTool implements WorkTool<AttackTargetTool.Args> {

    private static final Logger LOGGER = LogManager.getLogger("maid_ai_tools");
    private static final int LIMIT = 6;

    public record Args(String target, int radius) {
        public static final Codec<Args> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.optionalFieldOf("target", "").forGetter(Args::target),
                Codec.INT.optionalFieldOf("radius", 48).forGetter(Args::radius)
        ).apply(instance, Args::new));
    }

    @Override
    public String id() {
        return "attack_target";
    }

    @Override
    public String summary(EntityMaid maid) {
        return "主动攻击指定的活体目标（整合包里的模组生物也可以）。target 填实体 id 或名字关键词，"
                + "留空表示攻击最近的活体目标。会自己追过去攻击。"
                + "永远不能攻击玩家；其他女仆也会被跳过。";
    }

    @Override
    public Parameter parameters(ObjectParameter root, EntityMaid maid) {
        StringParameter target = StringParameter.create()
                .setDescription("实体 id 或名字关键词，例如 minecraft:zombie、僵尸、create:… ；留空为最近的活体");
        IntegerParameter radius = IntegerParameter.create()
                .setDescription("搜索半径（格），默认 48，范围 8-96")
                .setMinimum(8).setMaximum(96).setDefaultValue("48");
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
        if (BusyRegistry.isBusy(maid.getUUID())) {
            return callback.addToolResult("我正在" + BusyRegistry.current(maid.getUUID())
                    + "，做完再叫我。（也可以说“停下”）", toolCallId);
        }
        int radius = Mth.clamp(args.radius(), 8, 96);
        String query = args.target() == null ? "" : args.target().trim().toLowerCase(Locale.ROOT);

        AABB box = maid.getBoundingBox().inflate(radius);
        List<LivingEntity> candidates = maid.level().getEntitiesOfClass(LivingEntity.class, box).stream()
                .filter(entity -> entity != maid && entity.isAlive())
                .filter(entity -> !(entity instanceof Player))
                .filter(entity -> !(entity instanceof EntityMaid))
                .filter(entity -> matches(query, entity))
                .sorted(Comparator.comparingDouble(maid::distanceToSqr))
                .toList();

        if (candidates.isEmpty()) {
            return callback.addToolResult("半径 " + radius + " 格内没有找到"
                    + (query.isEmpty() ? "可攻击目标" : "“" + args.target() + "”") + "。", toolCallId);
        }

        LivingEntity target = candidates.get(0);
        String busy = CombatManager.start(maid, target);
        if (busy != null) {
            return callback.addToolResult(busy, toolCallId);
        }
        ResourceLocation id = BuiltInRegistries.ENTITY_TYPE.getKey(target.getType());
        LOGGER.info("attack_target maid={} target={} dist={}", maid.getUUID(), id,
                String.format("%.1f", Math.sqrt(maid.distanceToSqr(target))));
        return callback.addToolResult("开始攻击 " + target.getDisplayName().getString() + "（" + id
                + "，" + String.format("%.1f", Math.sqrt(maid.distanceToSqr(target))) + " 格外）。", toolCallId);
    }

    private static boolean matches(String query, LivingEntity entity) {
        if (query.isEmpty()) {
            return true;
        }
        ResourceLocation id = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
        String idText = id == null ? "" : id.toString().toLowerCase(Locale.ROOT);
        String name = entity.getDisplayName().getString().toLowerCase(Locale.ROOT);
        return idText.contains(query) || name.contains(query);
    }
}
