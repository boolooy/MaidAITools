package com.miao.maidtools;

import java.util.*;
import net.minecraft.nbt.CompoundTag;

/** Eligibility is decided by the world, then utility and repetition costs rank the remaining options. */
final class IntentScores {
    enum Intent { REST, OBSERVE, PET, CHAT, GREET, WAG, STILL }
    record Situation(boolean tired,boolean happy,boolean pet,boolean owner,boolean friend,boolean quiet,
                     boolean wag,int mutual,int social,int curiosity,int company,String wish){}
    static List<Intent> rank(CompoundTag traits,Situation s,Intent previous,int seed){
        return rank(traits,s,previous,seed,key->0);
    }
    static List<Intent> rank(CompoundTag traits,Situation s,Intent previous,int seed,java.util.function.ToIntFunction<String> taste){
        var scores=new EnumMap<Intent,Integer>(Intent.class);
        scores.put(Intent.STILL,27+traits.getInt("沉静")/4);
        if(!s.quiet){
            scores.put(Intent.REST,(s.tired?94:19)+traits.getInt("沉静")/5);
            scores.put(Intent.OBSERVE,18+s.curiosity/3+traits.getInt("好奇")/3);
            if(s.pet)scores.put(Intent.PET,32+s.curiosity/4+traits.getInt("体贴")/4);
            if(s.friend && s.mutual>=-8)scores.put(Intent.CHAT,20+s.social/3+traits.getInt("合群")/4+Math.min(30,s.mutual));
            if(s.owner)scores.put(Intent.GREET,17+s.company/3+traits.getInt("体贴")/5);
            if(s.happy || s.wag)scores.put(Intent.WAG,24+(s.wag?28:0)+traits.getInt("活泼")/3);
        }
        var random=new Random(seed);
        scores.replaceAll((k,v)->v+random.nextInt(11)-(previous==k?29:0)+(s.wish.equals(k.name())?28:0)+switch(k){
            case PET->taste.applyAsInt("行为:轻抚")/3;case REST->taste.applyAsInt("动作:伸懒腰")/3;
            case WAG->taste.applyAsInt("动作:摇尾巴")/3;case GREET->taste.applyAsInt("动作:招手")/3;
            case CHAT->taste.applyAsInt("行为:同伴闲聊")/3;case OBSERVE->taste.applyAsInt("动作:歪头")/3;default->0;
        });
        return scores.keySet().stream().sorted(Comparator.comparingInt((Intent k)->scores.get(k)).reversed()).toList();
    }
}
