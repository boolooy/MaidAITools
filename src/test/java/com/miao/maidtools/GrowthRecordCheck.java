package com.miao.maidtools;
import net.minecraft.nbt.*;
import java.util.UUID;
import static com.miao.maidtools.GrowthRecord.*;
public class GrowthRecordCheck {
    public static void main(String[] args){
        var b=new CompoundTag();practice(b,"农耕",80,1);practice(b,"农耕",64,2);
        if(skill(b,"农耕")!=8 || skill(b,"挖掘")!=0)throw new AssertionError("daily cap");
        practice(b,"农耕",36,24001);if(skill(b,"农耕")!=10)throw new AssertionError();
        request(b,"食物","minecraft:bread","面包",100);
        if(fulfill(b,"拥有","minecraft:bread",120) || fulfill(b,"食物","minecraft:apple",120))throw new AssertionError("false wish credit");
        if(!fulfill(b,"食物","minecraft:bread",130) || fulfill(b,"食物","minecraft:bread",130))throw new AssertionError("duplicate");
        request(b,"使用","x","x",150);if(active(b,160))throw new AssertionError("cooldown");
        request(b,"拥有","x","x",6400);if(!active(b,6401) || active(b,30400))throw new AssertionError("expiry");
        if(!praise(b,100) || praise(b,101))throw new AssertionError("gift farming");
        var partner=UUID.randomUUID();var e=new CompoundTag();e.putUUID("who",partner);e.putString("kind","收到");e.putLong("time",1);
        MemoryWheel.discussed(b,e,100);e.putLong("time",2);e.putString("kind","分给");
        if(MemoryWheel.weight(b,e,50,140,false)!=0 || MemoryWheel.weight(b,e,50,140,true)==0)throw new AssertionError("theme");
        e.putLong("day",8);JournalEntries.append(b,e);int before=e.getInt("importance");MemoryWheel.highlight(b,8,"分给");
        if(e.getInt("importance")<=before)throw new AssertionError("reflection importance");
        var second=e.copy();second.putLong("time",5);JournalEntries.append(b,second);before=e.getInt("importance");MemoryWheel.highlight(b,8,"分给");
        if(before!=e.getInt("importance"))throw new AssertionError("ambiguous reflection");
        System.out.println("Careers, typed wish fulfillment, expiry, gift cooldown and topic suppression passed");
    }
}
