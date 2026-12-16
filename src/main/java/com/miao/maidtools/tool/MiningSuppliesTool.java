package com.miao.maidtools.tool;

import com.github.tartaricacid.touhoulittlemaid.ai.agent.tool.ITool;
import com.github.tartaricacid.touhoulittlemaid.ai.manager.entity.LLMCallback;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.*;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.miao.maidtools.MiningSupplies;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

public class MiningSuppliesTool implements ITool<MiningSuppliesTool.Args> {
    public record Args(String action,int picks,int torches,String wood) {
        static final Codec<Args> CODEC=RecordCodecBuilder.create(i->i.group(
                Codec.STRING.fieldOf("action").forGetter(Args::action),
                Codec.INT.optionalFieldOf("picks",-1).forGetter(Args::picks),
                Codec.INT.optionalFieldOf("torches",-1).forGetter(Args::torches),
                Codec.STRING.optionalFieldOf("wood","keep").forGetter(Args::wood)
        ).apply(i,Args::new));
    }
    public String id() { return "mining_supplies"; }
    public String summary(EntityMaid maid) {
        return "下矿备货委托：箱内备齐或额外制作铁镐和火把，可由主人供木料。只在主人实际要求时接单。"
                + "委托会自行挖矿、烧炼、制作、等待交货，不要另开子任务；改需求先查 status，按原委托目标计算。只按工具结果汇报。";
    }
    public Parameter parameters(ObjectParameter root,EntityMaid maid) {
        root.addProperties("action",StringParameter.create().setDescription("stock=箱内备齐；extra=在接单时的库存上新增；edit=改原委托数量/分工；status=进度；resume=重试；cancel=取消"));
        root.addProperties("picks",IntegerParameter.create().setDescription("要求的铁镐数量 0~16；省略表示不改"),false);
        root.addProperties("torches",IntegerParameter.create().setDescription("要求的火把数量 0~256，一组为64；省略表示不改"),false);
        root.addProperties("wood",StringParameter.create().setDescription("owner=主人供木，maid=女仆采木，keep=保留原分工"),false);
        return root;
    }
    public Codec<Args> codec() { return Args.CODEC; }
    public LLMCallback onCall(String id,Args a,LLMCallback cb) {
        var m=cb.getMaid(); var server=m.getServer();
        if(server==null) return cb.addToolResult("当前无法盘点。",id);
        if(!server.isSameThread()) return server.submit(()->onCall(id,a,cb)).join();
        return cb.addToolResult(MiningSupplies.command(m,a.action,a.picks,a.torches,a.wood),id);
    }
}
