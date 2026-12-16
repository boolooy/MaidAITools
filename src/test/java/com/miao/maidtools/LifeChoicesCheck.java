package com.miao.maidtools;

import java.io.*;
import java.util.List;
import net.minecraft.nbt.*;

public class LifeChoicesCheck {
    public static void main(String[] args)throws Exception{
        var busy=List.of("说话","安静");var idle=List.of("说话","安静","遮雨","抱臂");
        String rain="遮雨|温柔|主人，雨落在肩上了。";
        if(LifeChoices.parse(rain,idle)==null || LifeChoices.parse(rain,busy)!=null)throw new AssertionError("work restriction");
        if(!LifeChoices.parse("安静|沉静|-",busy).line().isEmpty())throw new AssertionError("silence");
        for(String bad:List.of("说话|温柔|/test","轻抚|关心|你好","说话|温柔|a\nb","说话|俏皮|","说话|关心|a|b","说话|温柔|"+"字".repeat(33),"安静|温柔|不想说"))
            if(LifeChoices.parse(bad,idle)!=null)throw new AssertionError(bad);
        var a=new CompoundTag();var b=new CompoundTag();a.putString("guide","认真一点");
        for(int i=0;i<3;i++)LifeChoices.observe(a,"下雨","温柔","遮雨");
        if(!LifeChoices.frequent(a,"下雨").equals("遮雨") || !LifeChoices.frequent(a,"天黑").isEmpty() || !LifeChoices.summary(b,"").isEmpty())throw new AssertionError("scene isolation");
        for(int i=0;i<3;i++)LifeChoices.observe(a,"下雨","好奇","抱臂");
        if(!LifeChoices.frequent(a,"下雨").isEmpty() || LifeChoices.summary(a,"").contains("较常"))throw new AssertionError("tie");
        for(int i=0;i<30;i++)LifeChoices.observe(a,"普通对话","俏皮","说话");
        var bytes=new ByteArrayOutputStream();NbtIo.write(a,new DataOutputStream(bytes));
        var copy=NbtIo.read(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())));
        String summary=LifeChoices.summary(copy,"");
        if(!summary.contains("认真一点") || !summary.contains("俏皮（24次）") || summary.contains("温柔"))throw new AssertionError(summary);
        if(LifeChoices.tone("石头有三块")!=null || !"温柔".equals(LifeChoices.tone("别着急，我陪你。")))throw new AssertionError("neutral observation");
        System.out.println("Life decisions: idle/work, silence, invalid output, ties, scene isolation, NBT, style drift passed");
    }
}
