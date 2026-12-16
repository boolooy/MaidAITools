package com.miao.maidtools.tool;

import com.github.tartaricacid.touhoulittlemaid.ai.agent.tool.ITool;
import com.github.tartaricacid.touhoulittlemaid.ai.manager.entity.LLMCallback;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.ObjectParameter;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.Parameter;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.miao.maidtools.CollectManager;
import com.miao.maidtools.CombatManager;
import com.miao.maidtools.MiningManager;
import com.miao.maidtools.SmeltManager;
import com.miao.maidtools.StationManager;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

/**
 * stop_task: cancel whatever job she is currently running.
 *
 * Mining / collecting / smelting / brewing / combat all register a job; the owner saying "停" in
 * chat should end it immediately and restore her normal state.
 */
public class StopTaskTool implements ITool<StopTaskTool.Args> {

    public record Args(String ignored) {
        public static final Codec<Args> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.optionalFieldOf("reason", "").forGetter(Args::ignored)
        ).apply(instance, Args::new));
    }

    @Override
    public String id() {
        return "stop_task";
    }

    @Override
    public String summary(EntityMaid maid) {
        return "立即停止当前正在进行的作业（挖掘、采集、烧炼、炼药、战斗）。主人说“停下/别挖了/取消”时调用。";
    }

    @Override
    public Parameter parameters(ObjectParameter root, EntityMaid maid) {
        root.addProperties("reason",
                com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.StringParameter
                        .create().setDescription("停止原因（可选）"),
                false);
        return root;
    }

    @Override
    public Codec<Args> codec() {
        return Args.CODEC;
    }

    @Override
    public LLMCallback onCall(String toolCallId, Args args, LLMCallback callback) {
        EntityMaid maid = callback.getMaid();
        var server = maid.getServer();
        if (server != null && !server.isSameThread()) return server.submit(() -> onCall(toolCallId,args,callback)).join();
        StringBuilder stopped = new StringBuilder();
        if(com.miao.maidtools.MountedTravel.stop(maid))stopped.append("出行 ");
        if (com.miao.maidtools.MaidSocial.stopGuide(maid)) stopped.append("带路 ");
        if (com.miao.maidtools.FarmPlots.stop(maid)) stopped.append("耕地 ");
        if (com.miao.maidtools.MiningSupplies.cancel(maid)) stopped.append("备货 ");
        if (MiningManager.stop(maid)) {
            stopped.append("挖掘 ");
        }
        if (CollectManager.stop(maid)) {
            stopped.append("采集 ");
        }
        if (SmeltManager.stop(maid)) {
            stopped.append("烧炼 ");
        }
        if (StationManager.stop(maid)) {
            stopped.append("炼药 ");
        }
        if (CombatManager.stop(maid)) {
            stopped.append("战斗 ");
        }
        if (stopped.length() == 0) {
            return callback.addToolResult("我刚好没在做什么。", toolCallId);
        }
        org.apache.logging.log4j.LogManager.getLogger("maid_ai_tools").info(
                "stop_task maid={} stopped={}", maid.getUUID(), stopped.toString().trim());
        return callback.addToolResult("已经停下（原任务：" + stopped.toString().trim() + "）。", toolCallId);
    }
}
