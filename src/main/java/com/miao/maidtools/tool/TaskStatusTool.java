package com.miao.maidtools.tool;

import com.github.tartaricacid.touhoulittlemaid.ai.agent.tool.ITool;
import com.github.tartaricacid.touhoulittlemaid.ai.manager.entity.LLMCallback;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.ObjectParameter;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.Parameter;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.miao.maidtools.TaskStatus;
import com.miao.maidtools.SmeltManager;
import com.mojang.serialization.Codec;

/**
 * task_status: ask what she is doing right now.
 *
 * Long jobs report on completion, but until then the model had no way to answer "挖得怎么样了？"
 * without guessing. This returns the real counters from the job managers.
 */
public class TaskStatusTool implements ITool<TaskStatusTool.Args> {

    public record Args() {
        // No parameters: a unit MapCodec decodes the empty "{}" object the model sends.
        public static final Codec<Args> CODEC = com.mojang.serialization.MapCodec.unit(new Args()).codec();
    }

    @Override
    public String id() {
        return "task_status";
    }

    @Override
    public String summary(EntityMaid maid) {
        return "查询自己当前的任务进度：在做什么、做了多少、还剩多少、进行了多久。"
                 + "还可以查询最近五笔烧炼的实收数量和去向。主人问进度、上批成品放哪时用这个，不要凭印象回答。";
    }

    @Override
    public Parameter parameters(ObjectParameter root, EntityMaid maid) {
        return root;
    }

    @Override
    public Codec<Args> codec() {
        return Args.CODEC;
    }

    @Override
    public LLMCallback onCall(String toolCallId, Args args, LLMCallback callback) {
        EntityMaid maid = callback.getMaid();
        String status = TaskStatus.describe(maid.getUUID());
        String current = status == null ? "我现在没有正在执行的长任务。" : status + "。";
        var server = maid.getServer();
        if (server == null) return callback.addToolResult(current, toolCallId);
        if (!server.isSameThread()) return server.submit(() -> onCall(toolCallId,args,callback)).join();
        return callback.addToolResult((com.miao.maidtools.MiningSupplies.active(maid)
                ? com.miao.maidtools.MiningSupplies.status(maid) : current)
                + "\n烧炼委托记录：" + SmeltManager.receipts(maid,true,false), toolCallId);
    }
}
