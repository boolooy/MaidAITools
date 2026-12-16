package com.miao.maidtools;

import java.util.UUID;

/** Unordered pair, scoped to the owner. Counts record facts even during the points cooldown. */
final class PairProgress {
    enum Event {
        CHAT(1,"闲聊"), CARE(2,"关心"), MEAL(3,"分食"), WORK(4,"共同完成挖掘");
        final int points;
        final String label;
        Event(int points,String label){this.points=points;this.label=label;}
    }
    static String key(UUID a, UUID b){
        if(a.equals(b))throw new IllegalArgumentException("identical companions");
        return a.compareTo(b)<0?a+"_"+b:b+"_"+a;
    }
    static String stage(int score){
        if(score>=80)return "知心好友";
        if(score>=45)return "默契搭档";
        if(score>=20)return "好朋友";
        if(score>=5)return "熟人";
        return "初识";
    }
    static int gain(Event event,int points,long now,long next){
        return now<next?0:Math.min(event.points,Math.max(0,100-points));
    }
    static boolean spare(int hunger,int count,int nutrition,long supply){
        return hunger>=50 && count>=2 && nutrition>0 && supply-nutrition>=5;
    }
    static java.util.List<UUID> contributors(java.util.Map<UUID,Integer> contributions){
        return contributions.entrySet().stream().filter(e->e.getValue()>0).map(java.util.Map.Entry::getKey).toList();
    }
}
