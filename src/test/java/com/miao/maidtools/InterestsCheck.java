package com.miao.maidtools;
import java.util.*;
import net.minecraft.nbt.*;
import static com.miao.maidtools.Interests.*;

public class InterestsCheck {
    static CompoundTag event(String kind,UUID partner,long time){
        var e=new CompoundTag();e.putString("kind",kind);e.putLong("time",time);e.putUUID("who",partner);return e;
    }
    public static void main(String[] args){
        UUID a=new UUID(1,1),b=new UUID(2,2);var book=new CompoundTag();String food="食物:bread";
        for(int i=0;i<500;i++){
            var id=new UUID(0,i);var t=new CompoundTag();int old=initial(id,food);
            int value=learn(t,id,food,"面包",100,"危急时补充体力",1000);
            if(value<=0 || value<=old || learn(t,id,food,"面包",100,"重复",1001)!=value)throw new AssertionError("crisis");
            if(multiplier(-100,true)<1 || multiplier(100,false)>1.151)throw new AssertionError("bounds");
        }
        meal(book,a,food,"面包",false,1);meal(book,a,food,"面包",false,100);
        if(monotony(book,food,101)<20 || monotony(book,food,6101)!=0 || monotony(book,"食物:apple",120)!=0)throw new AssertionError("temporary monotony");
        int old=score(book,a,food);meal(book,a,food,"面包",true,200);if(score(book,a,food)<=old)throw new AssertionError("emergency after snack");
        learn(book,a,"工作:挖掘","挖掘",60,"达标",100);
        for(int i=1;i<=4;i++)learn(book,a,"工作:挖掘","挖掘",-85,"工作时受伤",100+i*300);
        if(score(book,a,"工作:挖掘")>=-40)throw new AssertionError("negative evidence");
        bond(book,"主人表扬",0);bond(book,"主人表扬",1);bond(book,"被主人直接伤到",30);
        if(book.getCompound("ownerBond").getInt("信任")!=1)throw new AssertionError("single accident");
        bond(book,"被主人直接伤到",1300);if(book.getCompound("ownerBond").getInt("信任")!=0)throw new AssertionError("repeated");
        var first=event("收到",b,100);var second=event("收到",b,200);JournalEntries.append(book,first);JournalEntries.append(book,second);
        int n=0;
        for(int i=0;i<1000;i++)if(MemoryWheel.choose(book,b,30,400,false,(i+.5)/1000).event().getLong("time")==100)n++;
        if(n<=500 || n>=900 || MemoryWheel.choose(book,a,0,400,false,.5)!=null)throw new AssertionError("weight or identity");
        MemoryWheel.discussed(book,first,500);
        var other=new CompoundTag();JournalEntries.append(other,event("分给",a,100));MemoryWheel.listener(other,a,first,500);
        if(MemoryWheel.choose(other,a,0,550,false,.5)!=null || MemoryWheel.choose(other,a,0,550,true,.5)==null)throw new AssertionError("listener cooldown");
        if(MemoryWheel.weight(book,first,30,550,false)!=0 || MemoryWheel.weight(book,first,30,8000,false)<=0)throw new AssertionError("cooldown");
        for(int i=0;i<200;i++)learn(book,a,"物品:"+i,"物品",25,"携带",i*1000);
        if(book.getCompound("interests").size()!=96)throw new AssertionError("capacity");
        System.out.println("Interests: 500 initial tastes, crisis reversal, aversion, bond, archive and cooldown passed; important event selected "+n+"/1000");
    }
}
