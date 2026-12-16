package com.miao.maidtools.tool;

import com.github.tartaricacid.touhoulittlemaid.ai.agent.tool.ITool;
import com.github.tartaricacid.touhoulittlemaid.ai.manager.entity.LLMCallback;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.IntegerParameter;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.ObjectParameter;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.Parameter;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.StringParameter;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.miao.maidtools.TeamDispatch;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

/** team_work: the maid being spoken to starts or manages a job for several of her owner's maids. */
public class TeamWorkTool implements ITool<TeamWorkTool.Args> {

    public record Args(String action, String members, String blockId, int count, String goal) {
        public static final Codec<Args> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.fieldOf("action").forGetter(Args::action),
                Codec.STRING.optionalFieldOf("members", "").forGetter(Args::members),
                Codec.STRING.optionalFieldOf("block_id", "").forGetter(Args::blockId),
                Codec.INT.optionalFieldOf("count", 1).forGetter(Args::count),
                Codec.STRING.optionalFieldOf("goal", "").forGetter(Args::goal)
        ).apply(instance, Args::new));
    }

    @Override
    public String id() {
        return "team_work";
    }

    @Override
    public String summary(EntityMaid maid) {
        return "多人协作。主人同时叫两位以上女仆做事（你们、你俩、大家、和某某一起、某某组）时用它替全员开工，"
                + "不要只给自己调用 mine_block。action=mine：成员共同挖同一种方块，全队合计 count 块；"
                + "action=order：按 goal 安排多工序协作订单（挖、烧、合成、种收、炼药），全员须绑定同一成品箱；"
                + "action=status：查全队进度；action=stop：让 members 里的人退出协作挖掘，其余人带着已挖数量继续，"
                + "members 留空则全队停止并取消协作订单。只有本次工具返回已共同开工或正在安排，才能说已派单；"
                + "被拒绝时把原因如实告诉主人，不要改成自己一个人做。";
    }

    @Override
    public Parameter parameters(ObjectParameter root, EntityMaid maid) {
        String roster = TeamDispatch.roster(maid);
        root.addProperties("action", StringParameter.create().setDescription("mine、order、status、stop 之一"));
        root.addProperties("members", StringParameter.create().setDescription(
                "参加者名字，用逗号分隔；你自己也参加时要写上自己。留空表示主人身边 16 格内的全部女仆。也可以填已建的组名。"
                        + (roster.isEmpty() ? "" : "当前已加载的女仆：" + roster)), false);
        root.addProperties("block_id", StringParameter.create().setDescription(
                "action=mine 时必填：方块 id，如 minecraft:iron_ore；不限树种的木头填 #minecraft:logs"), false);
        root.addProperties("count", IntegerParameter.create().setDescription("action=mine 时全队合计要挖的块数，1-256，一组为 64")
                .setMinimum(1).setMaximum(256).setDefaultValue("1"), false);
        root.addProperties("goal", StringParameter.create().setDescription(
                "action=order 时必填：逐项写成品和数量，用逗号分隔，如 16个煤炭，32根火把"), false);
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
        if (server == null) return callback.addToolResult("现在无法安排协作。", toolCallId);
        if (!server.isSameThread()) return server.submit(() -> onCall(toolCallId, args, callback)).join();
        return callback.addToolResult(
                TeamDispatch.run(maid, args.action(), args.members(), args.blockId(), args.count(), args.goal()),
                toolCallId);
    }
}
