package com.miao.maidtools.tool;

import com.github.tartaricacid.touhoulittlemaid.ai.manager.entity.LLMCallback;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.IntegerParameter;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.ObjectParameter;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.Parameter;
import com.github.tartaricacid.touhoulittlemaid.ai.service.function.schema.parameter.StringParameter;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.miao.maidtools.BusyRegistry;
import com.miao.maidtools.SmeltManager;
import com.miao.maidtools.FurnaceChoice;
import com.github.tartaricacid.touhoulittlemaid.ai.manager.entity.UserPromptContexts;
import com.github.tartaricacid.touhoulittlemaid.ai.service.llm.Role;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.Locale;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

/** smelt_item: burn something in a nearby furnace / blast furnace / smoker. */
public class SmeltTool implements WorkTool<SmeltTool.Args> {

    public record Args(String item, int count, int radius, String furnace) {
        public static final Codec<Args> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.optionalFieldOf("item", "").forGetter(Args::item),
                Codec.INT.optionalFieldOf("count", 1).forGetter(Args::count),
                Codec.INT.optionalFieldOf("radius", 8).forGetter(Args::radius),
                Codec.STRING.optionalFieldOf("furnace", "auto").forGetter(Args::furnace)
        ).apply(instance, Args::new));
    }

    @Override
    public String id() {
        return "smelt_item";
    }

    @Override
    public String summary(EntityMaid maid) {
        return "用附近的熔炉/高炉/烟熏炉烧炼物品（会自动加燃料：煤、木炭、木柴等）。"
                + "item 填原料 id（烤鸡用 minecraft:chicken），count 填烧几个。主人指定炉子必须传 furnace，没指定用 auto。按实际返回炉型与进度回复，接单不代表已投料或完成。";
    }

    @Override
    public Parameter parameters(ObjectParameter root, EntityMaid maid) {
        StringParameter item = StringParameter.create()
                .setDescription("要烧炼的原料 id 或名字，例如 minecraft:raw_iron、生铁");
        IntegerParameter count = IntegerParameter.create()
                .setDescription("烧几个，默认 1，范围 1-64")
                .setMinimum(1).setMaximum(64).setDefaultValue("1");
        IntegerParameter radius = IntegerParameter.create()
                .setDescription("搜索炉子的半径（格），默认 8，范围 2-24")
                .setMinimum(2).setMaximum(24).setDefaultValue("8");
        root.addProperties("item", item, true);
        root.addProperties("count", count, false);
        root.addProperties("radius", radius, false);
        root.addProperties("furnace",StringParameter.create().setDescription("auto 自动按配方选择；smoker 烟熏炉；blast_furnace 高炉；furnace 普通熔炉。指定后只用该炉型。"),false);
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
        Item item = resolve(args.item());
        if (item == null) {
            return callback.addToolResult("找不到物品“" + args.item() + "”。", toolCallId);
        }
        int count = Math.max(1, Math.min(64, args.count()));
        int radius = Math.max(2, Math.min(24, args.radius()));
        String request="";
        var messages=callback.getMessages();
        for(int i=messages.size()-1;i>=0;i--){
            var msg=messages.get(i);
            if(msg.role()==Role.USER){request=UserPromptContexts.removeContext(msg.message());break;}
        }
        FurnaceChoice.Request choice;
        try{choice=FurnaceChoice.resolve(request,args.furnace());}
        catch(IllegalArgumentException ex){return callback.addToolResult(ex.getMessage(),toolCallId);}
        var bag=com.miao.maidtools.MaidInventory.carried(maid);int stock=0;
        for(int i=0;i<bag.getSlots();i++)if(bag.getStackInSlot(i).is(item))stock+=bag.getStackInSlot(i).getCount();
        String shortage=count>stock?"背包实际只有 "+stock+" 个，原计划 "+count+" 个，缺 "+(count-stock)+" 个。":"";
        String problem = SmeltManager.start(maid, item, Math.min(count,stock), radius,choice,FurnaceChoice.named(request));
        if (problem != null) {
            return callback.addToolResult(problem, toolCallId);
        }
        return callback.addToolResult(shortage+"已接单，逐个投料，尚未完成。"+SmeltManager.describe(maid.getUUID())+"。请按实际炉型回答，勿把计划数说成已放入。",toolCallId);
    }

    private static Item resolve(String query) {
        if (query == null || query.isBlank()) {
            return null;
        }
        String text = query.trim().toLowerCase(Locale.ROOT);
        if(text.matches("生鸡肉|鸡肉|生鸡|烤鸡|熟鸡肉|minecraft:cooked_chicken|cooked_chicken"))return Items.CHICKEN;
        ResourceLocation id = ResourceLocation.tryParse(text.contains(":") ? text : "minecraft:" + text);
        if (id != null) {
            Item item = BuiltInRegistries.ITEM.get(id);
            if (item != null && item != Items.AIR) {
                return item;
            }
        }
        for (Item item : BuiltInRegistries.ITEM) {
            if (item.getDescription().getString().toLowerCase(Locale.ROOT).contains(text)) {
                return item;
            }
        }
        return null;
    }
}
