package com.miao.maidtools;

import java.util.*;
import net.minecraft.nbt.*;

/** Stable initial taste plus bounded learning from actual outcomes. No generated text as evidence. */
final class Interests {
    static int initial(UUID id,String key){
        long mix=id.getLeastSignificantBits()^Long.rotateLeft(id.getMostSignificantBits(),23)^key.hashCode();
        return new SplittableRandom(mix).nextInt(-24,25);
    }
    static int score(CompoundTag b,UUID id,String key){
        var t=b.getCompound("interests").getCompound(key);return t.contains("value")?t.getInt("value"):initial(id,key);
    }
    static int learn(CompoundTag b,UUID id,String key,String label,int outcome,String reason,long now){
        var map=b.getCompound("interests");var t=map.getCompound(key);int old=score(b,id,key);
        boolean intense=Math.abs(outcome)>=80;
        String stamp=outcome<0?"bad":intense?"rescue":"good";
        if(t.contains(stamp) && now-t.getLong(stamp)<(intense?200:600))return old;
        if(!intense && outcome>=0 && t.contains("bad") && now-t.getLong("bad")<600)return old;
        if(t.isEmpty() && map.size()>=96){
            String victim=map.getAllKeys().stream().min(Comparator.comparingLong(k->{var v=map.getCompound(k);return v.getLong("at")+Math.abs(v.getInt("value"))*1200L;})).orElseThrow();
            map.remove(victim);
        }
        int value=(int)Math.round(old+(Math.clamp(outcome,-100,100)-old)*(intense?.38:.12));
        t.putInt("value",value);t.putLong(stamp,now);t.putLong("at",now);t.putString("reason",reason);
        String cleanLabel=ContextLimit.limit(label.replaceAll("[<>§\\p{Cntrl}]",""),24);
        t.putString("label",cleanLabel);
        map.put(key,t);b.put("interests",map);
        if(value!=old){
            String kind=key.contains(":")?key.substring(0,key.indexOf(':')):key;
            GrowthChanges.delta(b,now,"喜恶",kind+" · "+cleanLabel,value-old,old,value,true,reason,value>old?"good":"bad");
        }
        return value;
    }
    static double multiplier(int value,boolean crisis){return 1+Math.clamp(value,crisis?0:-100,100)*.0015;}
    static int monotony(CompoundTag b,String key,long now){
        if(!key.equals(b.getString("lastDish")))return 0;
        long age=now-b.getLong("dishAt");if(age<0 || age>=6000)return 0;
        return (int)(Math.min(3,b.getInt("runDish"))*12*(6000-age)/6000);
    }
    static void meal(CompoundTag b,UUID id,String key,String name,boolean crisis,long now){
        int run=monotony(b,key,now)>0?Math.min(4,b.getInt("runDish")+1):1;
        b.putString("lastDish",key);b.putLong("dishAt",now);b.putInt("runDish",run);
        int ordinary=initial(id,key)+12;
        learn(b,id,key,name,crisis?100:ordinary,crisis?"危急时补充体力":"进食恢复",now);
    }
    static String report(CompoundTag b,int limit){
        var map=b.getCompound("interests");if(map.isEmpty())return "还没有记录过具体喜恶。";
        var result=new StringJoiner("；");
        map.getAllKeys().stream().sorted(Comparator.comparingInt((String k)->Math.abs(map.getCompound(k).getInt("value"))).reversed().thenComparing(k->k))
                .limit(limit).forEach(k->{var v=map.getCompound(k);int n=v.getInt("value");
                    result.add(k.split(":",2)[0]+"·"+v.getString("label")+" "+(n>0?"+":"")+n+"（"+v.getString("reason")+"）");});
        return result.toString();
    }
    private static final String[] OWNER_FIELDS={"亲近","信任","默契","关怀"};
    static void bond(CompoundTag b,String cause,long now){
        var v=b.getCompound("ownerBond");if(v.contains(cause) && now-v.getLong(cause)<1200)return;
        int[] before=new int[OWNER_FIELDS.length];
        for(int i=0;i<OWNER_FIELDS.length;i++)before[i]=v.getInt(OWNER_FIELDS[i]);
        v.putLong(cause,now);v.putString("last",cause);
        switch(cause){
            case "主人表扬"->{change(v,"亲近",2);change(v,"信任",1);}
            case "主人赠礼","如愿获赠"->{change(v,"亲近",cause.equals("如愿获赠")?3:1);change(v,"信任",1);}
            case "带路到达"->{change(v,"默契",2);change(v,"信任",1);}
            case "重逢"->change(v,"亲近",2);
            case "献上"->change(v,"关怀",2);
            case "安静陪伴"->{change(v,"亲近",1);change(v,"默契",1);}
            case "约定兑现"->{change(v,"信任",2);change(v,"亲近",1);}
            case "被主人直接伤到"->{if(v.contains("hurt") && now-v.getLong("hurt")<6000)change(v,"信任",-1);v.putLong("hurt",now);}
        }
        b.put("ownerBond",v);
        var parts=new StringJoiner("、");int net=0;boolean negative=false;
        for(int i=0;i<OWNER_FIELDS.length;i++){
            int delta=v.getInt(OWNER_FIELDS[i])-before[i];
            if(delta==0)continue;
            parts.add(OWNER_FIELDS[i]+(delta>0?"+":"")+delta);net+=delta;if(delta<0)negative=true;
        }
        if(parts.length()>0)GrowthChanges.record(b,now,"主人关系","主人",parts.toString(),cause,negative&&net<=0?"bad":"good");
    }
    private static void change(CompoundTag v,String field,int delta){v.putInt(field,Math.clamp(v.getInt(field)+delta,-100,100));}
    static String owner(CompoundTag b){
        var v=b.getCompound("ownerBond");if(v.isEmpty())return "还没有记录到相关互动。";
        return "我对主人：亲近"+v.getInt("亲近")+"，信任"+v.getInt("信任")+"，默契"+v.getInt("默契")+"，关怀"+v.getInt("关怀")+"。最近："+v.getString("last");
    }
}
