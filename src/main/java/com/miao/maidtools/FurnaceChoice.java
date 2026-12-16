package com.miao.maidtools;

import java.util.*;
import java.util.regex.Pattern;

/** The current user turn takes precedence over tool arguments. Never infer from old chat. */
public enum FurnaceChoice {
    AUTO("自动"), FURNACE("普通熔炉"), SMOKER("烟熏炉"), BLAST_FURNACE("高炉");
    public final String label;
    FurnaceChoice(String label){this.label=label;}
    private static final Pattern NAME=Pattern.compile("烟熏炉|烟薰炉|煙燻爐|高炉|高爐|普通熔炉|普通炉子|普通炉|熔炉|熔爐|blast_furnace|smoker|furnace");
    static FurnaceChoice parse(String arg){
        return switch(arg.strip().toLowerCase(Locale.ROOT).replaceFirst("^minecraft:","")){
            case "","auto","自动" -> AUTO;
            case "烟熏炉","烟薰炉","煙燻爐","smoker","smoking" -> SMOKER;
            case "高炉","高爐","blast_furnace","blasting" -> BLAST_FURNACE;
            case "普通熔炉","普通炉子","普通炉","熔炉","熔爐","furnace","smelting" -> FURNACE;
            default -> throw new IllegalArgumentException("炉型无法识别，请指定烟熏炉、高炉或普通熔炉。");
        };
    }
    public record Request(FurnaceChoice required,Set<FurnaceChoice> excluded,FurnaceChoice preferred){
        Request(FurnaceChoice required,Set<FurnaceChoice> excluded){this(required,excluded,AUTO);}
        public Request {excluded=Set.copyOf(excluded);}
        boolean accepts(FurnaceChoice type){return !excluded.contains(type) && (required==AUTO || required==type);}
    }
    public static boolean named(String text){return NAME.matcher(text.toLowerCase(Locale.ROOT).replaceAll("\\s+","")).find();}
    public static Request resolve(String text,String arg){
        String q=text.toLowerCase(Locale.ROOT).replaceAll("blast\\s+furnace","blast_furnace").replaceAll("\\s+","");
        var yes=EnumSet.noneOf(FurnaceChoice.class);var no=EnumSet.noneOf(FurnaceChoice.class);
        var matcher=NAME.matcher(q);
        while(matcher.find()){
            String prefix=q.substring(Math.max(0,matcher.start()-16),matcher.start());
            var kind=parse(matcher.group());
            if(prefix.matches(".*(?:不要|别|不用|禁止|不许|不想|不准|不能|避免|不|不要再|换掉)(?:再|去|给我|继续|使用|用|选|拿|那个|这个|旁边的|minecraft:)*$")
                    || q.substring(matcher.end()).matches("^(?:别用|不要用|不能用|不用了)(?:[，,。！!]|$).*"))no.add(kind);
            else if(!prefix.matches(".*(?:制作|合成|做|造|放置|放下|造出)(?:一个|个|一台|台|了)?$"))yes.add(kind);
        }
        if(!Collections.disjoint(yes,no))throw new IllegalArgumentException("炉型要求有冲突，请明确要用哪种炉子。");
        if(yes.size()>1 && !q.matches(".*(?:都行|都可以|任选|随便|均可).*"))throw new IllegalArgumentException("同一批指定了多种炉子，请分别指定每批使用的炉型。");
        if(yes.size()>1){for(var k:values())if(k!=AUTO && !yes.contains(k))no.add(k);}
        var required=yes.size()==1?yes.iterator().next():no.isEmpty()?parse(arg):AUTO;
        return new Request(required,no);
    }
    /** Prefer a dedicated compatible station within the current search range; then nearest. */
    int rank(){return this==FURNACE?1:0;}
    boolean betterThan(FurnaceChoice best,double distance,double bestDistance){
        return best==null || rank()<best.rank() || rank()==best.rank() && distance<bestDistance;
    }
}
