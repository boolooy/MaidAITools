package com.miao.maidtools;

import java.util.*;
import net.minecraft.nbt.CompoundTag;

/** Practice is evidence of competence. Neither liking nor merely selecting a task gives XP. */
final class GrowthRecord {
    static void practice(CompoundTag b,String job,int amount,long now){
        if(job==null || amount<=0)return;
        var jobs=b.getCompound("practice");var rec=jobs.getCompound(job);
        if(rec.isEmpty() && jobs.size()>=32)return;
        if(!rec.contains("period") || now-rec.getLong("period")>=24000){rec.putLong("period",now);rec.putInt("daily",0);}
        int gain=Math.min(amount,64-rec.getInt("daily"));if(gain<=0)return;
        int before=skill(b,job);
        rec.putInt("daily",rec.getInt("daily")+gain);rec.putInt("units",Math.min(10000,rec.getInt("units")+gain));
        jobs.put(job,rec);b.put("practice",jobs);
        int after=skill(b,job);
        if(after>before)GrowthChanges.delta(b,now,"职业",job,after-before,before,after,false,"实际产出","good");
    }
    static int skill(CompoundTag b,String job){return (int)Math.sqrt(b.getCompound("practice").getCompound(job).getInt("units"));}
    static String careers(CompoundTag b,UUID maid){
        var jobs=b.getCompound("practice");var lines=new StringJoiner("；");
        jobs.getAllKeys().stream().sorted(Comparator.comparingInt((String k)->skill(b,k)).reversed()).limit(8)
                .forEach(k->lines.add(k+"：熟练"+skill(b,k)+"，喜好"+Interests.score(b,maid,"工作:"+k)));
        return lines.length()==0?"还没有可核实的工作成果。":lines.toString();
    }
    static boolean active(CompoundTag b,long now){return b.contains("desire") && b.getCompound("desire").getLong("expires")>now;}
    static void request(CompoundTag b,String type,String id,String name,long now){
        request(b,type,id,name,now,"根据个人喜恶自然想起");
    }
    static void request(CompoundTag b,String type,String id,String name,long now,String reason){
        if(active(b,now) || now<b.getLong("wishRest") || !type.matches("拥有|食物|使用"))return;
        var w=new CompoundTag();w.putString("type",type);w.putString("id",id);w.putString("name",ContextLimit.limit(name,24));
        w.putLong("expires",now+24000);w.putLong("formedAt",now);b.put("desire",w);
        String verb=switch(type){case "食物"->"想吃";case "使用"->"想用";default->"想拥有";};
        GrowthChanges.record(b,now,"心愿",w.getString("name"),verb,reason,"note");
    }
    static String describe(CompoundTag b,long now){
        if(!active(b,now))return "";
        var w=b.getCompound("desire");return switch(w.getString("type")){case "食物"->"想吃";case "使用"->"想用";default->"想拥有";}+w.getString("name");
    }
    static boolean fulfill(CompoundTag b,String type,String id,long now){
        var w=b.getCompound("desire");
        if(!active(b,now) || !type.equals(w.getString("type")) || !id.equals(w.getString("id")))return false;
        b.remove("desire");b.putLong("wishRest",now+6000);
        GrowthChanges.record(b,now,"心愿",w.getString("name"),"已实现","实际满足了这个愿望","good");
        return true;
    }
    static void dismiss(CompoundTag b,long now){
        var w=b.getCompound("desire");
        if(active(b,now))GrowthChanges.record(b,now,"心愿",w.getString("name"),"已放下","暂时不再提起","neutral");
        b.remove("desire");b.putLong("wishRest",now+24000);
    }
    static boolean praise(CompoundTag b,long now){
        if(now<b.getLong("giftReward"))return false;
        b.putLong("giftReward",now+2400);return true;
    }
}
