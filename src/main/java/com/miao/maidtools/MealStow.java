package com.miao.maidtools;

/** Prefer merging before taking a free slot. Only commit if the entire held stack fits. */
final class MealStow {
    interface Bag {
        boolean occupied(int slot);
        int capacity(int slot,int wanted);
        boolean put(int slot,int count);
        void restore(int slot);
        boolean clearHand();
    }
    static boolean move(int count,int slots,Bag bag){
        if(count<=0)return false;
        int[] plan=new int[slots];int left=count;
        for(int pass=0;pass<2 && left>0;pass++)for(int i=0;i<slots && left>0;i++){
            if(bag.occupied(i)!=(pass==0))continue;
            int n=bag.capacity(i,left);
            if(n<0 || n>left)return false;
            plan[i]=n;left-=n;
        }
        if(left>0)return false;
        int last=-1;boolean done=false;
        try{
            for(int i=0;i<slots;i++)if(plan[i]>0){
                last=i;if(!bag.put(i,plan[i]))return false;
            }
            done=bag.clearHand();return done;
        }finally{
            if(!done)for(int i=last;i>=0;i--)if(plan[i]>0)bag.restore(i);
        }
    }
}
