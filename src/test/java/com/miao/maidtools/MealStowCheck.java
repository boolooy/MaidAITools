package com.miao.maidtools;

import java.util.Arrays;

public class MealStowCheck {
    private static class TestBag implements MealStow.Bag {
        int[] before={63,64,60},slots=before.clone();
        int fail=-1,writes;boolean held=true,changed;
        public boolean occupied(int i){return slots[i]>0;}
        public int capacity(int i,int n){return Math.min(n,64-slots[i]);}
        public boolean put(int i,int n){writes++;slots[i]+=n;return i!=fail;}
        public void restore(int i){slots[i]=before[i];}
        public boolean clearHand(){if(changed)return false;held=false;return true;}
        void unchanged(){if(!held || !Arrays.equals(slots,before))throw new AssertionError("lost or copied food");}
    }
    public static void main(String[] args){
        var bag=new TestBag();
        if(MealStow.move(6,3,bag) || bag.writes!=0)throw new AssertionError("full");bag.unchanged();
        bag.fail=2;if(MealStow.move(5,3,bag))throw new AssertionError("failed insert");bag.unchanged();
        bag.fail=-1;bag.changed=true;if(MealStow.move(5,3,bag))throw new AssertionError("replacement hand");bag.unchanged();
        bag.changed=false;
        if(!MealStow.move(5,3,bag) || bag.held || Arrays.stream(bag.slots).sum()!=192)throw new AssertionError("split across slots");
        var merge=new TestBag();merge.slots=new int[]{0,63,64};
        if(!MealStow.move(1,3,merge) || merge.slots[0]!=0 || merge.slots[1]!=64)throw new AssertionError("save empty slot for other hand");
        var single=new TestBag();single.slots=new int[]{64,0,64};
        if(!MealStow.move(1,3,single) || single.held || single.slots[1]!=1)throw new AssertionError("single item");
        if(MaidMotion.CURTSY.handsFree(true,false) || MaidMotion.BECKON.handsFree(false,true)
                || !MaidMotion.BECKON.handsFree(true,false) || !MaidMotion.WAG.handsFree(false,false))throw new AssertionError("hand rules");
        System.out.println("Meal stow: capacity, partial writes, hand change, retry, hand rules passed");
    }
}
