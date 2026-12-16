package com.miao.maidtools;
import net.minecraft.nbt.*;
public class ProductionGraphCheck {
    static CompoundTag step(int phase,int... needs){
        var s=new CompoundTag();s.putInt("phase",phase);s.putInt("count",4);s.putIntArray("needs",needs);return s;
    }
    public static void main(String[] args){
        if(IngredientPlan.match(3,new int[]{2},(i,j)->true)!=null)throw new AssertionError("double counted stack");
        var mixed=IngredientPlan.match(3,new int[]{1,2},(i,j)->i!=2||j==0);
        if(mixed==null || mixed[2]!=0 || mixed[0]!=1 || mixed[1]!=1)throw new AssertionError("overlapping tags");
        var list=new ListTag();var a=step(1);var b=step(2,1);var c=step(3);var cyclic=step(4,4);
        list.add(a);list.add(b);list.add(c);list.add(cyclic);ProductionGraph.validate(list);
        if(ProductionGraph.ready(list,b,1) || !ProductionGraph.ready(list,c,1) || !cyclic.contains("blocked"))throw new AssertionError("independent branch");
        a.putInt("done",4);a.putBoolean("running",true);
        if(ProductionGraph.ready(list,b,1))throw new AssertionError("not settled");
        a.remove("running");if(!ProductionGraph.ready(list,b,1))throw new AssertionError("ready");
        a.putInt("done",1);a.putString("blocked","材料不足");if(!ProductionGraph.ready(list,b,2))throw new AssertionError("box fallback");
        for(int i=0;i<3;i++)if(ProductionGraph.retry(a,10)<=0)throw new AssertionError();
        if(ProductionGraph.retry(a,20)!=0)throw new AssertionError("unbounded retry");
        a.remove("blocked");a.putString("wait","等空位");a.putLong("retry",150);
        if(ProductionGraph.phase(list,50)!=2 || ProductionGraph.phase(list,170)!=1)throw new AssertionError("waiting phase");
        System.out.println("Production DAG: invalid references, independent progress, settlement, blocked producer and bounded retries passed");
    }
}
