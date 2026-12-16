package com.miao.maidtools;

import java.io.*;
import net.minecraft.nbt.*;
import static com.miao.maidtools.LifeGrowth.*;

public class GrowthCheck {
    public static void main(String[] args)throws Exception{
        var a=new CompoundTag();var b=new CompoundTag();
        event(a,"发现建筑",0,0);event(a,"发现建筑",1,0);event(a,"重访",250,0);
        if(!topic(a,250).equals("日常") || !traits(a).contains("好奇 15") || !traits(b).equals("还在积累经历"))throw new AssertionError("growth cooldown or isolation");
        event(a,"告别",1500,0);
        if(!mood(a,1501).equals("低落") || !mood(a,3800).equals("有点低落") || !mood(a,3900).equals("平静"))throw new AssertionError("decay");
        event(a,"被安慰",1800,0);if(!mood(a,1810).equals("安心"))throw new AssertionError("comfort");
        target(a,"遇见宠物","尝试靠近",1900);feedback(a,"宠物喜欢",1910);
        if(!preference(a,"遇见宠物").isEmpty())throw new AssertionError("unconfirmed contact");
        event(a,"轻抚",1920,0);feedback(a,"宠物喜欢",1930);feedback(a,"少一点",1940);
        if(!preference(a,"遇见宠物").equals("鼓励轻抚"))throw new AssertionError("duplicate feedback");
        feedback(a,"工作少提醒",2000);feedback(a,"撤销",2010);
        if(!preference(a,"连续工作").isEmpty() || !preference(a,"遇见宠物").equals("鼓励轻抚"))throw new AssertionError("undo scope");
        target(a,"下雨","遮雨",2100);feedback(a,"喜欢",3301);
        if(!preference(a,"下雨").isEmpty())throw new AssertionError("stale feedback");
        event(a,"共同挖掘",4000,1);event(a,"共同挖掘",4000,1);
        var page=a.getList("pages",Tag.TAG_COMPOUND).getCompound(1);
        if(!facts(page).equals("共同挖掘×1") || reflect(page,"轻抚|安心") || reflect(page,"共同挖掘|虚构") || !reflect(page,"共同挖掘|满足"))throw new AssertionError("grounded reflection");
        var bytes=new ByteArrayOutputStream();NbtIo.write(a,new DataOutputStream(bytes));
        var copy=NbtIo.read(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())));
        if(!diary(copy,2,1).contains("满足") || !preference(copy,"遇见宠物").equals("鼓励轻抚") || !mood(copy,4100).contains("开心"))throw new AssertionError("reload");
        for(int i=2;i<41;i++)event(copy,"同伴闲聊",i*24000L,i);
        if(copy.getList("pages",Tag.TAG_COMPOUND).size()!=30 || diary(copy,40,5).lines().count()!=5 || !topic(copy,1000000).equals("回忆"))throw new AssertionError("retention or drift");
        System.out.println("Growth, decay, feedback, isolation, day rollover, factual reflections and save reload passed");
    }
}
