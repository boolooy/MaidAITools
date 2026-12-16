package com.miao.maidtools;

import java.util.*;
import static com.miao.maidtools.PairProgress.*;

public class BondCheck {
    public static void main(String[] args){
        UUID a=UUID.randomUUID(),b=UUID.randomUUID(),c=UUID.randomUUID();
        if(!key(a,b).equals(key(b,a)) || key(a,b).equals(key(a,c)))throw new AssertionError("pair identity");
        try {key(a,a);throw new AssertionError("self");}catch(IllegalArgumentException expected){}
        if(!Set.copyOf(contributors(Map.of(a,2,b,0,c,12))).equals(Set.of(a,c)))throw new AssertionError("credit");
        if(!spare(50,2,5,10)||spare(49,20,5,100)||spare(80,1,8,8)||spare(80,2,5,9)||spare(100,2,0,8))throw new AssertionError("rations");
        for(var e:Event.values()) {
            if(gain(e,0,1199,1200)!=0 || gain(e,0,1200,1200)!=e.points || gain(e,100,0,0)!=0
                    || gain(e,99,1,0)!=1)throw new AssertionError("cooldown or cap "+e);
        }
        var stages=new HashSet<String>();
        for(int n:new int[]{0,5,20,45,80})stages.add(stage(n));
        if(stages.size()!=5 || !stage(100).equals(stage(80)))throw new AssertionError("stages");
        System.out.println("Pair identity, contribution attribution, reserves, cooldowns, cap and stages passed");
    }
}
