package com.miao.maidtools;

import java.util.*;
import net.minecraft.nbt.*;
import static com.miao.maidtools.PairProgress.Event;

/** Sparse, directional appraisals. Shared counters are the only evidence migrated from old saves. */
final class SocialLedger {
    private static String key(UUID a,UUID b){return a.compareTo(b)<0?"lo":"hi";}
    static CompoundTag view(CompoundTag pair,UUID a,UUID b){return pair.getCompound(key(a,b));}
    private static int transientValue(CompoundTag v,String field,long now){
        long elapsed=Math.max(0,now-v.getLong(field+"At"));return (int)Math.max(0,v.getInt(field)-elapsed/2400);
    }
    private static void adjust(CompoundTag v,String field,int delta,long now){
        boolean fading=field.equals("感激")||field.equals("介意");
        int before=fading?transientValue(v,field,now):v.getInt(field);
        int floor=field.equals("亲近") || field.equals("信任")?-100:0;
        v.putInt(field,Math.clamp(before+delta,floor,100));if(fading)v.putLong(field+"At",now);
    }
    private static void log(CompoundTag v,String reason,long now){
        var events=v.getList("why",Tag.TAG_STRING);while(events.size()>=4)events.remove(0);
        events.add(StringTag.valueOf(reason));v.put("why",events);v.putLong("last",now);
        int affinity=v.getInt("亲近");v.putBoolean("close",affinity>=(v.getBoolean("close")?35:45));
    }
    static void apply(CompoundTag pair,UUID a,UUID b,Event event,long now){
        var actor=view(pair,a,b);var other=view(pair,b,a);
        boolean returning=event==Event.MEAL && wishes(actor,now);
        if(returning){actor.remove("returnBy");adjust(actor,"感激",-6,now);log(actor,"已回赠口粮",now);}
        if(now>=pair.getLong("social_"+event.name())){
            pair.putLong("social_"+event.name(),now+1200);
            if(!pair.contains("period") || now-pair.getLong("period")>=24000){pair.putLong("period",now);pair.putInt("changes",0);}
            if(pair.getInt("changes")<12){
                pair.putInt("changes",pair.getInt("changes")+1);
                switch(event){
                    case CHAT->{
                        for(var v:List.of(actor,other)){adjust(v,"亲近",1,now);adjust(v,"介意",-2,now);log(v,"聊完一次，增进了解",now);}
                    }
                    case WORK->{
                        for(var v:List.of(actor,other)){adjust(v,"默契",2,now);adjust(v,"信任",1,now);log(v,"共同挖掘达标",now);}
                    }
                    case MEAL,CARE->{
                        boolean meal=event==Event.MEAL;
                        adjust(actor,"关怀",2,now);adjust(actor,"亲近",1,now);
                        adjust(other,"信任",2,now);adjust(other,"依赖",1,now);adjust(other,"亲近",2,now);
                        adjust(other,"感激",meal?12:6,now);adjust(other,"介意",-4,now);
                        if(meal && !returning)other.putLong("returnBy",now+72000);
                        log(actor,meal?"送出食物":"关心对方",now);log(other,meal?"收到食物":"得到关心",now);
                    }
                }
            }
        }
        pair.put(key(a,b),actor);pair.put(key(b,a),other);
    }
    static void friction(CompoundTag pair,UUID hurt,UUID source,long now){
        var v=view(pair,hurt,source);if(now<v.getLong("nextHurt"))return;
        v.putLong("nextHurt",now+2400);boolean repeated=transientValue(v,"介意",now)>0;
        adjust(v,"介意",6,now);
        if(repeated){adjust(v,"信任",-1,now);adjust(v,"亲近",-1,now);}
        log(v,repeated?"短期内再次被对方直接伤到":"被对方直接伤到，暂时介意",now);pair.put(key(hurt,source),v);
    }
    static boolean wishes(CompoundTag v,long now){return v.getLong("returnBy")>now;}
    static int desire(CompoundTag v,long now){
        return v.getInt("亲近")/3+v.getInt("信任")/4+v.getInt("依赖")/3+v.getInt("关怀")/4
                +transientValue(v,"感激",now)-3*transientValue(v,"介意",now)+(v.getBoolean("close")?6:0);
    }
    static String describe(CompoundTag v,long now){
        if(v.isEmpty())return "尚无单向记录";
        var reasons=v.getList("why",Tag.TAG_STRING);
        return "亲近"+v.getInt("亲近")+" 信任"+v.getInt("信任")+" 默契"+v.getInt("默契")+" 依赖"+v.getInt("依赖")+" 关怀"+v.getInt("关怀")
                +" 感激"+transientValue(v,"感激",now)+" 介意"+transientValue(v,"介意",now)+(wishes(v,now)?"，想找机会回赠":"")
                +(reasons.isEmpty()?"":"；最近："+reasons.getString(reasons.size()-1));
    }
    private static final String[] FIELDS={"亲近","信任","默契","依赖","关怀","感激","介意"};
    /** Raw stored score changes caused by one interaction. Used for the growth ledger, not display of transient values. */
    static String diff(CompoundTag before,CompoundTag after){
        var out=new StringJoiner("、");
        for(String field:FIELDS){
            int d=after.getInt(field)-before.getInt(field);
            if(d!=0)out.add(field+(d>0?"+":"")+d);
        }
        return out.toString();
    }
    static boolean negative(CompoundTag before,CompoundTag after){
        int net=0;
        for(String field:FIELDS)net+=after.getInt(field)-before.getInt(field);
        return net<0 || after.getInt("介意")>before.getInt("介意");
    }
}
