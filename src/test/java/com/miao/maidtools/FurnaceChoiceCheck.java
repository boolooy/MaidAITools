package com.miao.maidtools;

import static com.miao.maidtools.FurnaceChoice.*;

public class FurnaceChoiceCheck {
    private static void only(String text,String arg,FurnaceChoice want){
        var q=resolve(text,arg);
        for(var kind:values())if(kind!=AUTO && q.accepts(kind)!=(kind==want))throw new AssertionError(text+" -> "+q);
    }
    public static void main(String[] args){
        only("用烟熏炉给我烤鸡","auto",SMOKER);
        only("用烟熏炉给我烤鸡","furnace",SMOKER);
        only("不要使用普通熔炉，用烟熏炉烤鸡肉","auto",SMOKER);
        only("用普通熔炉，不要用烟熏炉","smoker",FURNACE);
        only("用烟熏炉不要用普通熔炉","auto",SMOKER);
        only("用高炉烧16个粗铁","auto",BLAST_FURNACE);
        only("先做个熔炉，再用高炉烧铁","auto",BLAST_FURNACE);
        only("帮我烤肉","minecraft:smoker",SMOKER);
        only("use the blast furnace","auto",BLAST_FURNACE);
        var no=resolve("别用普通熔炉","furnace");
        if(no.accepts(FURNACE) || !no.accepts(SMOKER))throw new AssertionError("negation");
        if(resolve("熔炉或烟熏炉都可以","auto").accepts(BLAST_FURNACE))throw new AssertionError("allowed set");
        if(!SMOKER.betterThan(FURNACE,36,1) || FURNACE.betterThan(BLAST_FURNACE,1,16) || SMOKER.betterThan(SMOKER,25,4))throw new AssertionError("rank");
        try{resolve("用高炉和烟熏炉","auto");throw new AssertionError("ambiguous");}catch(IllegalArgumentException expected){}
        try{resolve("烤鸡肉","unknown");throw new AssertionError("unknown");}catch(IllegalArgumentException expected){}
        System.out.println("Furnace: exact owner order, tool override, exclusions, ambiguity, dedicated priority and distance passed");
    }
}
