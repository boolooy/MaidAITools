package com.miao.maidtools.tool;

import com.github.tartaricacid.touhoulittlemaid.ai.agent.tool.ITool;
import com.github.tartaricacid.touhoulittlemaid.ai.manager.entity.LLMCallback;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.BoolParameter;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.IntegerParameter;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.ObjectParameter;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.Parameter;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * list_attack_targets: shows nearby living entities and whether the maid is allowed to attack them.
 *
 * The result is decided by TLM itself (EntityMaid#canAttack), so it already accounts for
 * "maids never attack players", the attack-ignore config list and team rules.
 */
public class AttackTargetsTool implements ITool<AttackTargetsTool.Args> {

    private static final Logger LOGGER = LogManager.getLogger("maid_ai_tools");
    private static final int LIMIT = 12;

    public record Args(int radius, boolean onlyAttackable) {
        public static final Codec<Args> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.INT.optionalFieldOf("radius", 16).forGetter(Args::radius),
                Codec.BOOL.optionalFieldOf("only_attackable", true).forGetter(Args::onlyAttackable)
        ).apply(instance, Args::new));
    }

    @Override
    public String id() {
        return "list_attack_targets";
    }

    @Override
    public String summary(EntityMaid maid) {
        return "列出附近的活体实体，并告诉你按当前攻击规则哪些是你能够攻击的。"
                + "判定由你自己身上的规则决定（玩家、主人、友方女仆、配置里的忽略名单都会被排除）。"
                + "主人让你打怪、或你不确定某个模组生物能不能打时，先用它确认，再切换攻击类工作模式。";
    }

    @Override
    public Parameter parameters(ObjectParameter root, EntityMaid maid) {
        IntegerParameter radius = IntegerParameter.create()
                .setDescription("搜索半径（格），默认 16，范围 4-32")
                .setMinimum(4).setMaximum(32).setDefaultValue("16");
        BoolParameter onlyAttackable = BoolParameter.create();
        onlyAttackable.setDescription("true 只列出你能攻击的（默认），false 列出附近全部实体并标注能否攻击");
        root.addProperties("radius", radius, false);
        root.addProperties("only_attackable", onlyAttackable, false);
        return root;
    }

    @Override
    public Codec<Args> codec() {
        return Args.CODEC;
    }

    @Override
    public LLMCallback onCall(String toolCallId, Args args, LLMCallback callback) {
        EntityMaid maid = callback.getMaid();
        int radius = Mth.clamp(args.radius(), 4, 32);
        boolean onlyAttackable = args.onlyAttackable();

        AABB box = maid.getBoundingBox().inflate(radius);
        List<LivingEntity> entities = maid.level().getEntitiesOfClass(LivingEntity.class, box);
        List<Row> rows = new ArrayList<>();
        for (LivingEntity entity : entities) {
            if (entity == maid || !entity.isAlive()) {
                continue;
            }
            boolean attackable;
            try {
                attackable = maid.canAttack(entity);
            } catch (Exception exception) {
                attackable = false;
            }
            if (onlyAttackable && !attackable) {
                continue;
            }
            rows.add(new Row(entity, attackable, maid.distanceTo(entity)));
        }
        rows.sort(Comparator.comparingDouble(Row::distance));

        if (rows.isEmpty()) {
            return callback.addToolResult("半径 " + radius + " 格内没有" + (onlyAttackable ? "我能攻击的" : "") + "实体。", toolCallId);
        }

        List<String> parts = new ArrayList<>();
        for (Row row : rows.subList(0, Math.min(LIMIT, rows.size()))) {
            parts.add(row.describe());
        }
        String result = "半径 " + radius + " 格内共 " + rows.size() + " 个："
                + String.join("；", parts)
                + "。要我打哪个就用 switch_work_task 切到对应的攻击模式。";
        LOGGER.info("list_attack_targets maid={} radius={} total={}", maid.getUUID(), radius, rows.size());
        return callback.addToolResult(result, toolCallId);
    }

    private record Row(LivingEntity entity, boolean attackable, double distance) {

        String describe() {
            ResourceLocation id = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
            String name = entity.getDisplayName().getString();
            String health = String.format("%.1f/%.1f", entity.getHealth(), entity.getMaxHealth());
            return id + "（" + name + "，" + String.format("%.1f", distance) + " 格，血量 " + health
                    + "，" + (attackable ? "可攻击" : "不可攻击") + "）";
        }
    }
}
