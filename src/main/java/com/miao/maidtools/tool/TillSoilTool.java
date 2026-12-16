package com.miao.maidtools.tool;

import com.github.tartaricacid.touhoulittlemaid.ai.manager.entity.LLMCallback;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.*;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.miao.maidtools.FarmPlots;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

public class TillSoilTool implements WorkTool<TillSoilTool.Args> {
    public record Args(int count,int radius){
        public static final Codec<Args> CODEC=RecordCodecBuilder.create(instance->instance.group(
                Codec.INT.optionalFieldOf("count",24).forGetter(Args::count),
                Codec.INT.optionalFieldOf("radius",8).forGetter(Args::radius)).apply(instance,Args::new));
    }
    public String id(){return "till_soil";}
    public String summary(EntityMaid maid){return "开垦农田时调用此工具预选并高亮地块，必须由主人亲自确认后才会放水和耕地。";}
    public Parameter parameters(ObjectParameter root,EntityMaid maid){
        root.addProperties("count",IntegerParameter.create().setDescription("预计耕地格数").setMinimum(1).setMaximum(252).setDefaultValue("24"),false);
        root.addProperties("radius",IntegerParameter.create().setDescription("选址搜索半径").setMinimum(2).setMaximum(24).setDefaultValue("8"),false);
        return root;
    }
    public Codec<Args> codec(){return Args.CODEC;}
    public LLMCallback perform(String id,Args args,LLMCallback callback){
        var maid=callback.getMaid();String answer=FarmPlots.request(maid,args.count(),args.radius());
        if(maid.getOwner() instanceof net.minecraft.server.level.ServerPlayer owner)
            owner.sendSystemMessage(net.minecraft.network.chat.Component.literal("["+maid.getName().getString()+"] "+answer));
        return callback.addToolResult(answer,id);
    }
}
