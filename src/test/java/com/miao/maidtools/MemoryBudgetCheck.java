package com.miao.maidtools;
import java.io.*;
import java.util.UUID;
import net.minecraft.nbt.*;
public class MemoryBudgetCheck {
    public static void main(String[] args)throws Exception{
        var b=new CompoundTag();var id=UUID.randomUUID();b.putUUID("owner",id);
        String[] kinds={"共同挖掘","安慰","收到","轻抚","分给","初见","重逢","发现建筑","重访","连续工作","同伴闲聊"};
        var habits=new CompoundTag();b.put("habits",habits);
        for(int day=0;day<100;day++)for(int i=0;i<kinds.length;i++){
            long now=day*24000L+i*900;var e=new CompoundTag();e.putLong("time",now);e.putUUID("who",UUID.randomUUID());
            e.putString("name","测试名字".repeat(6));e.putString("detail","真实记录样本".repeat(4));e.putString("kind",kinds[i]);
            JournalEntries.append(b,e);LifeGrowth.event(b,kinds[i],now,day);
            WorkFacts.add(b,UUID.randomUUID(),now,"烧炼生鸡肉",31,15,9,"烟熏炉","停止");
            LifeChoices.observe(habits,kinds[i],"温柔","说话");
            Interests.learn(b,id,"拥有:minecraft:example_"+(day*11+i),"模拟物品",30,"随身携带",now);
            MemoryWheel.discussed(b,e,now);
        }
        if(b.getList("events",10).size()!=32 || b.getList("pages",10).size()!=30 || b.getList("pets",10).size()!=16 || b.getList("workFacts",10).size()!=24)throw new AssertionError("bounds");
        if(b.getCompound("interests").size()!=96 || b.getCompound("retold").size()!=48 || b.getList("treasured",10).size()!=24)throw new AssertionError("interest bounds");
        var out=new ByteArrayOutputStream();NbtIo.write(b,new DataOutputStream(out));
        if(out.size()>131072)throw new AssertionError("budget exceeded");
        System.out.println("100 days / 1100 events synthetic personal journal bytes (raw NBT): "+out.size());
    }
}
