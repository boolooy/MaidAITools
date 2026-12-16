package com.miao.maidtools;
import java.util.UUID;
import net.minecraft.nbt.*;
public class WorkFactsCheck {
    public static void main(String[] args){
        var b=new CompoundTag();var token=UUID.randomUUID();
        if(WorkFacts.allowed(65,64,63,false) || WorkFacts.allowed(65,65,64,true) || !WorkFacts.allowed(65,65,64,false))throw new AssertionError("quarry floor");
        for(int i=0;i<30;i++)WorkFacts.add(b,UUID.randomUUID(),i,"挖掘石头",64,i,-1,"","未达标");
        WorkFacts.add(b,token,40,"烧炼鸡肉",31,15,9,"烟熏炉","停止");
        if(WorkFacts.add(b,token,41,"烧炼鸡肉",31,31,31,"普通熔炉","完成") || b.getList("workFacts",10).size()!=24)throw new AssertionError("duplicate");
        if(!WorkFacts.report(b,1,"烧炼").equals("烟熏炉烧炼鸡肉：停止，目标31，收取15，直接入箱9") || !WorkFacts.report(b,1,"挖掘").contains("29块"))throw new AssertionError("report");
        System.out.println("Work facts: floor, deduplication, partial delivery, retention passed");
    }
}
