package com.miao.maidtools;

import java.util.UUID;
import net.minecraft.nbt.CompoundTag;

/** Persistent, one-delivery receipt for a round trip. Only the first confirmed handover wins. */
final class TripReceipt {
    static final String KEY="maid_ai_tools_roundtrip";
    private TripReceipt(){}
    static CompoundTag create(CompoundTag data,UUID owner,UUID vehicle,long home,double homeY,String dim,String itemId,String itemName,long now){
        var r=new CompoundTag();r.putUUID("owner",owner);r.putUUID("vehicle",vehicle);r.putLong("home",home);
        r.putDouble("homeY",homeY);r.putString("dim",dim);r.putString("item",itemId);r.putString("name",ContextLimit.limit(itemName,28));
        r.putString("phase","去程");r.putBoolean("delivered",false);r.putLong("created",now);r.putString("note","尚未交付。");data.put(KEY,r);return r;
    }
    static CompoundTag get(CompoundTag data){var r=data.getCompound(KEY);return r.contains("owner")?r:null;}
    static boolean markDelivered(CompoundTag data,long now){
        var r=get(data);if(r==null || r.getBoolean("delivered") || !r.getString("phase").equals("去程"))return false;
        r.putBoolean("delivered",true);r.putLong("deliveredAt",now);r.putString("phase","返程");r.putString("note","已核实入箱，正在返程。");return true;
    }
    static void stop(CompoundTag data,String note,long now){
        var r=get(data);if(r==null || r.getString("phase").matches("完成|未交付"))return;
        r.putString("phase",r.getBoolean("delivered")?"返程中断":"去程中断");r.putString("note",ContextLimit.limit(note,72));r.putLong("updated",now);
    }
    static void markReturned(CompoundTag data,long now){
        var r=get(data);if(r==null || !r.getBoolean("delivered"))return;
        r.putString("phase","完成");r.putLong("returnedAt",now);r.putString("note","已返回出发处，往返完成。");r.putLong("updated",now);
    }
    static void markUndelivered(CompoundTag data,String note,long now){
        var r=get(data);if(r==null || r.getBoolean("delivered"))return;
        r.putString("phase","未交付");r.putString("note",ContextLimit.limit(note,72));r.putLong("updated",now);
    }
    static void clear(CompoundTag data){data.remove(KEY);}
    static String summary(CompoundTag data,UUID requester){
        var r=get(data);if(r==null || !r.hasUUID("owner") || !requester.equals(r.getUUID("owner")))return "";
        return "往返记录："+r.getString("name")+"×1，"+(r.getBoolean("delivered")?"已核实入箱，不会再次交付":"尚未交付")+
                "；"+r.getString("phase")+"；"+r.getString("note");
    }
}
