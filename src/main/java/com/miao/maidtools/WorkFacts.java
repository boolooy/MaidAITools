package com.miao.maidtools;

import net.minecraft.nbt.*;
import java.util.*;

/** Terminal facts, never model text. IDs make callbacks idempotent within the retained history. */
final class WorkFacts {
    static String[] style(String[] original,String answer){
        if(answer==null)return null;
        return switch(answer.strip()){
            case "温柔"->new String[]{"嗯，"+original[0],original[1]};
            case "俏皮"->new String[]{"嘿，"+original[0],original[1]};
            case "沉静"->original.clone();
            default->null;
        };
    }
    static boolean allowed(int origin,int feet,int y,boolean sameColumn){
        return y>=origin-1 && !(sameColumn && y<feet);
    }
    static boolean add(CompoundTag book,UUID token,long now,String kind,int goal,int done,int boxed,String equipment,String status){
        if(goal<=0 || done<0 || boxed>done || boxed< -1)return false;
        var list=book.getList("workFacts",Tag.TAG_COMPOUND);
        for(var tag:list)if(token.equals(((CompoundTag)tag).getUUID("token")))return false;
        var e=new CompoundTag();e.putUUID("token",token);e.putLong("time",now);
        e.putString("kind",kind);e.putInt("goal",goal);e.putInt("done",done);e.putInt("boxed",boxed);
        e.putString("station",equipment);e.putString("status",status);
        while(list.size()>=24)list.remove(0);list.add(e);book.put("workFacts",list);return true;
    }
    static String report(CompoundTag b,int limit,String filter){
        var list=b.getList("workFacts",Tag.TAG_COMPOUND);var out=new StringJoiner("；");
        for(int i=list.size()-1;i>=0 && limit>0;i--){
            var e=list.getCompound(i);if(!e.getString("kind").contains(filter))continue;
            boolean smelt=e.getInt("boxed")>=0;
            out.add(e.getString("station")+e.getString("kind")+"："+e.getString("status")+"，目标"+e.getInt("goal")
                    +(smelt?"，收取"+e.getInt("done")+"，直接入箱"+e.getInt("boxed"):"，实际挖掘"+e.getInt("done")+"块"));limit--;
        }
        return out.toString();
    }
}
