package com.miao.maidtools;

import java.util.Arrays;
import java.util.function.BiPredicate;

/** Match recipe cells to real slot capacities, including overlapping ingredient tags. */
public final class IngredientPlan {
    private IngredientPlan(){}
    public static int[] match(int cells,int[] counts,BiPredicate<Integer,Integer> fits){
        int[] slots=new int[cells];Arrays.fill(slots,-1);
        int[] used=new int[counts.length];
        for(int i=0;i<cells;i++)if(!assign(i,slots,counts,used,new boolean[counts.length],fits))return null;
        return slots;
    }
    private static boolean assign(int cell,int[] slots,int[] counts,int[] used,boolean[] visited,BiPredicate<Integer,Integer> fits){
        for(int i=0;i<counts.length;i++){
            if(counts[i]<=0 || visited[i] || !fits.test(cell,i))continue;
            visited[i]=true;
            if(used[i]<counts[i]){used[i]++;slots[cell]=i;return true;}
            for(int other=0;other<slots.length;other++)if(slots[other]==i && assign(other,slots,counts,used,visited,fits)){
                slots[cell]=i;return true;
            }
        }
        return false;
    }
}
