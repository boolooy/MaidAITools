package com.miao.maidtools;

import java.util.*;
import net.minecraft.nbt.CompoundTag;

/** Only validated categories and actual outcomes become habits, never model prose. */
final class LifeChoices {
    static final List<String> TONES=List.of("关心","好奇","俏皮","沉静","认真","温柔");
    static final List<String> GUIDES=List.of("自然","多说一点","少说一点","温柔一点","活泼一点","认真一点");
    record Choice(String action,String tone,String line){}
    static String tone(String line){
        if(line.matches("(?s).*(别着急|别担心|陪着你|慢慢来|辛苦了|我陪你).*"))return "温柔";
        if(line.matches("(?s).*(担心你|还好吗|小心脚下|累不累|疼不疼|记得休息).*"))return "关心";
        if(line.matches("(?s).*(好奇|想知道|为什么呢|真的吗|会是什么).*"))return "好奇";
        if(line.matches("(?s).*(嘻嘻|嘿嘿|好耶|猜猜看).*"))return "俏皮";
        if(line.matches("(?s).*(仔细检查|确认一下|核对一下|我会认真).*"))return "认真";
        if(line.matches("(?s).*(静静地|安静地|默默地).*"))return "沉静";
        return null;
    }
    static Choice parse(String raw,List<String> allowed){
        if(raw==null || raw.length()>120)return null;
        var fields=raw.strip().split("\\|",-1);if(fields.length!=3)return null;
        String a=fields[0].strip(),t=fields[1].strip(),line=fields[2].strip();
        if(!allowed.contains(a)||!TONES.contains(t))return null;
        if(a.equals("安静"))return line.equals("-")?new Choice(a,t,""):null;
        if(line.isBlank() || line.codePointCount(0,line.length())>32 || line.matches("(?s).*[\\p{Cntrl}§<>/`{}\\[\\]：:].*")
                || line.contains("--") || line.contains("调用工具") || line.contains("执行命令"))return null;
        return new Choice(a,t,line);
    }
    static void observe(CompoundTag h,String scene,String tone,String action){
        if(!TONES.contains(tone))return;
        var recent=h.getString("tones")+TONES.indexOf(tone);
        h.putString("tones",recent.substring(Math.max(0,recent.length()-24)));
        var situations=h.getCompound("scenes");var e=situations.getCompound(scene);
        var actions=e.getCompound("actions");
        actions.putInt(action,Math.min(9999,actions.getInt(action)+1));e.put("actions",actions);
        e.putInt("count",Math.min(9999,1+e.getInt("count")));
        e.putString("tone",tone);e.putString("action",action);
        situations.put(scene,e);h.put("scenes",situations);h.putString("latest",scene);
    }
    static String frequent(CompoundTag h,String scene){
        var counts=h.getCompound("scenes").getCompound(scene).getCompound("actions");
        String best="";int max=2;
        for(String key:counts.getAllKeys()){
            int n=counts.getInt(key);
            if(n>max){max=n;best=key;}else if(n==max)best="";
        }
        return best;
    }
    static String summary(CompoundTag h,String scene){
        String guide=h.getString("guide"),recent=h.getString("tones");
        var out=new StringBuilder();
        if(GUIDES.contains(guide) && !guide.equals("自然"))out.append("主人希望我").append(guide).append('。');
        if(!recent.isEmpty()){
            int[] counts=new int[TONES.size()];
            for(char c:recent.toCharArray())if(c>='0' && c<'0'+counts.length)counts[c-'0']++;
            int top=Arrays.stream(counts).max().orElse(0);
            out.append("近期").append(recent.length()).append("次表达");
            if(top<3 || Arrays.stream(counts).filter(n->n==top).count()!=1)out.append("，还没有固定风格");
            else for(int i=0;i<counts.length;i++)if(counts[i]==top)out.append("，较常").append(TONES.get(i)).append("（").append(top).append("次）");
            out.append('。');
        }
        if(scene.isEmpty())scene=h.getString("latest");
        var e=h.getCompound("scenes").getCompound(scene);
        if(!e.isEmpty())out.append(scene).append("时已回应").append(e.getInt("count")).append("次，上次：").append(e.getString("tone")).append("、").append(e.getString("action")).append('。');
        String action=frequent(h,scene);
        if(!action.isEmpty() && !action.equals("说话"))out.append("此时习惯").append(action).append('。');
        return out.toString();
    }
}
