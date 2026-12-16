package com.miao.maidtools;

import java.util.UUID;
import net.minecraft.nbt.CompoundTag;

public class TripReceiptCheck {
    public static void main(String[] args){
        var data=new CompoundTag();UUID owner=UUID.randomUUID(),vehicle=UUID.randomUUID();
        TripReceipt.create(data,owner,vehicle,1,65.5,"minecraft:overworld","minecraft:bread","面包",10);
        if(!TripReceipt.markDelivered(data,15) || TripReceipt.markDelivered(data,16))throw new AssertionError("repeat");
        if(!TripReceipt.get(data).getBoolean("delivered") || !TripReceipt.get(data).getString("phase").equals("返程"))throw new AssertionError("state");
        TripReceipt.stop(data,"停下来了",20);
        if(!TripReceipt.summary(data,owner).contains("已核实入箱") || !TripReceipt.summary(data,UUID.randomUUID()).isEmpty())throw new AssertionError("leak");
        TripReceipt.markReturned(data,30);
        if(!TripReceipt.get(data).getString("phase").equals("完成") || TripReceipt.markDelivered(data,31))throw new AssertionError("returned");
        TripReceipt.stop(data,"迟到停止",32);if(!TripReceipt.get(data).getString("phase").equals("完成"))throw new AssertionError("overwritten");
        var fail=new CompoundTag();TripReceipt.create(fail,owner,vehicle,1,65.5,"d","id","name",1);TripReceipt.markUndelivered(fail,"箱满",2);
        if(TripReceipt.markDelivered(fail,3) || TripReceipt.get(fail).getBoolean("delivered"))throw new AssertionError("failed claimed as delivered");
        System.out.println("Round trip receipt: one handover, interruption, identity, return and failure passed");
    }
}
