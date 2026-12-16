package com.miao.maidtools;
import net.minecraft.nbt.*;
import static com.miao.maidtools.IntentScores.*;
import static com.miao.maidtools.IntentScores.Intent.*;
public class SystemLoopCheck {
    public static void main(String[] args){
        var book=new CompoundTag();
        for(int day=0;day<7;day++)LifeGrowth.event(book,"初见",day*24000,day);
        var page=book.getList("pages",10).getCompound(6);
        LifeGrowth.consolidate(book,page,"初见|好奇",168000);
        if(!LifeGrowth.period(book).contains("初见（7天）") || !book.getString("wish").equals("PET"))throw new AssertionError("reflection");
        var traits=new CompoundTag();
        for(int i=0;i<100;i++){
            var calm=new Situation(false,false,true,true,true,false,false,0,30,35,20,book.getString("wish"));
            if(rank(traits,calm,null,i).getFirst()!=PET)throw new AssertionError("wish influence");
            var quiet=new Situation(false,true,true,true,true,true,true,80,100,100,100,"PET");
            if(!rank(traits,quiet,null,i).equals(java.util.List.of(STILL)))throw new AssertionError("quiet");
            var tired=new Situation(true,false,false,false,true,false,false,-20,100,60,100,"PET");
            var choices=rank(traits,tired,null,i);
            if(choices.getFirst()!=REST || choices.contains(PET) || choices.contains(CHAT))throw new AssertionError("eligibility");
        }
        LifeGrowth.event(book,"轻抚",168020,7);LifeGrowth.consolidate(book,page,"初见|好奇",168030);
        if(book.contains("wish"))throw new AssertionError("wish triggered twice");
        String[] facts={"烟熏炉：计划31，收取15，入箱9","辛苦了"};
        if(WorkFacts.style(facts,"普通熔炉，完成31个")!=null || !WorkFacts.style(facts,"俏皮")[0].endsWith(facts[0]))throw new AssertionError("changed facts");
        String line=ContextLimit.limit("🌸".repeat(700),440);
        if(line.codePointCount(0,line.length())!=440 || line.indexOf('�')>=0)throw new AssertionError("budget");
        System.out.println("System loop: reflection -> wish -> decision -> fulfillment, silence, facts and context cap passed");
    }
}
