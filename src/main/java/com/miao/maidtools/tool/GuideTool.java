package com.miao.maidtools.tool;

import com.github.tartaricacid.touhoulittlemaid.ai.agent.tool.ITool;
import com.github.tartaricacid.touhoulittlemaid.ai.manager.entity.LLMCallback;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.ObjectParameter;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.Parameter;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.StringParameter;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.miao.maidtools.MaidSocial;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

/** guide_owner: walk the owner to the building she (or a maid beside her) pointed out. */
public class GuideTool implements ITool<GuideTool.Args> {

    public record Args(String action) {
        public static final Codec<Args> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.optionalFieldOf("action", "start").forGetter(Args::action)
        ).apply(instance, Args::new));
    }

    @Override
    public String id() {
        return "guide_owner";
    }

    @Override
    public String summary(EntityMaid maid) {
        // The sighting itself is not in the chat history, so the description carries it.
        String seen = MaidSocial.offerHint(maid);
        return "带主人去你或同行女仆刚发现的建筑：你走在前面领路，主人落后时会停下等。"
                + "主人说带我过去、带路、去看看、领我去那边，或对刚才提到的建筑表示想去时调用；action=stop 结束带路。"
                + "不要只口头答应，也不要用 mine_block 等别的工具代替。"
                + (seen.isEmpty() ? "目前没有刚发现的建筑，调用后会先在附近找一找。" : "现场情况：" + seen);
    }

    @Override
    public Parameter parameters(ObjectParameter root, EntityMaid maid) {
        root.addProperties("action", StringParameter.create().setDescription("start（默认）开始带路，stop 结束带路"), false);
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
        if (server == null) return callback.addToolResult("现在无法带路。", toolCallId);
        if (!server.isSameThread()) return server.submit(() -> onCall(toolCallId, args, callback)).join();
        String action=args.action().strip();
        if (!action.equalsIgnoreCase("start") && !action.equalsIgnoreCase("stop"))
            return callback.addToolResult("带路操作只接受 start 或 stop，未改变当前任务。",toolCallId);
        return callback.addToolResult(MaidSocial.lead(maid, "stop".equalsIgnoreCase(action)), toolCallId);
    }
}
