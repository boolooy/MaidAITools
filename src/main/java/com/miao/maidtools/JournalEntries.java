package com.miao.maidtools;

import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/** Storage and public topic projection, independent of live entity loading. */
final class JournalEntries {
    static void append(CompoundTag book,CompoundTag e){
        index(book);
        remember(book,e);
        MemoryWheel.preserve(book,e);
        var events=book.getList("events",Tag.TAG_COMPOUND);
        while(events.size()>=32)events.remove(0);
        events.add(e);book.put("events",events);
    }
    // Backfill only what still exists in old saves. Never label a missing event as known.
    static void index(CompoundTag book){
        if(book.getBoolean("indexed"))return;
        for(var tag:book.getList("events",Tag.TAG_COMPOUND))remember(book,(CompoundTag)tag);
        book.putBoolean("indexed",true);
    }
    private static void remember(CompoundTag book,CompoundTag e){
        String kind=e.getString("kind");
        if(kind.matches("初见|轻抚|告别") && e.hasUUID("who")){
            var pets=book.getList("pets",Tag.TAG_COMPOUND);
            var pet=new CompoundTag();UUID id=e.getUUID("who");
            for(int i=0;i<pets.size();i++){
                var old=pets.getCompound(i);
                if(old.hasUUID("who") && old.getUUID("who").equals(id)){pet=old;pets.remove(i);break;}
            }
            if(!pet.contains("first"))pet.putLong("first",e.getLong("time"));
            pet.putLong("time",e.getLong("time"));pet.putUUID("who",id);pet.putString("name",e.getString("name"));
            pet.putString("detail",e.getString("detail"));pet.putBoolean("gone",kind.equals("告别"));
            if(kind.equals("轻抚"))pet.putInt("touches",pet.getInt("touches")+1);
            while(pets.size()>=16)pets.remove(0);pets.add(pet);book.put("pets",pets);
        }
        if(kind.matches("分给|收到|安慰|被安慰|摸头|被摸头|初见|告别|重逢|献上|带路到达|共同挖掘|大型委托|重访")){
            var first=book.getList("firsts",Tag.TAG_COMPOUND);
            if(first.stream().map(x->(CompoundTag)x).noneMatch(x->kind.equals(x.getString("kind")))){
                first.add(e.copy());book.put("firsts",first);
            }
        }
        String field=switch(kind){
            case "发现建筑","带路到达","重访" -> "explore";
            case "分给","安慰","献上","轻抚" -> "care";
            case "共同挖掘","大型委托" -> "team";
            default -> "";
        };
        if(field.equals("team")){
            if(book.contains("lastTeam") && book.getLong("lastTeam")==e.getLong("time"))return;
            book.putLong("lastTeam",e.getLong("time"));
        }
        if(!field.isEmpty())book.putInt(field,Math.min(100000,book.getInt(field)+1));
    }
    static String tendency(CompoundTag book){
        int a=book.getInt("explore"),b=book.getInt("care"),c=book.getInt("team");
        if(Math.max(a,Math.max(b,c))<3)return "还在熟悉大家";
        if(a>b && a>c)return "常和主人探索";
        if(b>a && b>c)return "常照顾身边的伙伴";
        if(c>a && c>b)return "常参与合作和大委托";
        return "经历多样";
    }
    static String petStage(int n){return n>=10?"亲近":n>=3?"熟悉":n>0?"见过面":"初识";}
    static boolean revisit(CompoundTag loc,long now,double distance){
        if(distance>=32){loc.putBoolean("away",true);return false;}
        if(distance>9 || !loc.getBoolean("away") || now-loc.getLong("time")<1200)return false;
        loc.remove("away");loc.putLong("time",now);loc.putInt("visits",loc.getInt("visits")+1);return true;
    }
    static java.util.List<CompoundTag> select(CompoundTag book,UUID partner,String q,boolean general,boolean place,boolean work,boolean pet){
        boolean first=q.contains("第一次") || q.contains("纪念");
        boolean food=q.matches("(?s).*(送过|分享|分给|给我吃|口粮|分食).*" );
        boolean care=q.contains("安慰") || q.contains("摸头");
        var matches=new java.util.LinkedHashSet<CompoundTag>();
        var seen=new java.util.HashSet<String>();
        for(String key:first?new String[]{"firsts"}:new String[]{"events","treasured","firsts"}){
            var list=book.getList(key,Tag.TAG_COMPOUND);
            for(int i=list.size()-1;i>=0;i--){
                var e=list.getCompound(i);String k=e.getString("kind");
                if(partner!=null && (!e.hasUUID("who") || !partner.equals(e.getUUID("who"))))continue;
                if(place || work || food || care || pet){
                    if(!(place&&e.contains("pos") || work&&k.matches("共同挖掘|大型委托") || food&&k.matches("献上|分给|收到")
                            || care&&k.matches("安慰|被安慰|摸头|被摸头") || pet&&k.matches("初见|轻抚|告别")))continue;
                }else if(partner==null && !general)continue;
                if(seen.add(MemoryWheel.key(e)))matches.add(e);
            }
        }
        var result=new java.util.ArrayList<>(matches);
        result.sort(java.util.Comparator.comparingLong((CompoundTag e)->e.getLong("time")).reversed());
        if(!first && !q.contains("最近"))result.sort(java.util.Comparator.comparingInt((CompoundTag e)->switch(e.getString("kind")){
            case "应急进食","告别","重逢","共同挖掘","大型委托" -> 0;
            case "发现建筑","轻抚" -> 2;
            default -> 1;
        }));
        return result;
    }
    static String shared(CompoundTag book,UUID partner){
        var list=book.getList("events",Tag.TAG_COMPOUND);
        for(int i=list.size()-1;i>=0;i--){
            var e=list.getCompound(i);if(!e.hasUUID("who") || !e.getUUID("who").equals(partner))continue;
            return projection(e);
        }
        return "";
    }
    static String projection(CompoundTag e){
            return switch(e.getString("kind")){
                case "分给" -> "甲曾经分给乙一份口粮";
                case "收到" -> "乙曾经分给甲一份口粮";
                case "安慰" -> "甲曾经安慰过乙";
                case "被安慰" -> "乙曾经安慰过甲";
                case "摸头" -> "甲曾经摸过乙的头";
                case "被摸头" -> "乙曾经摸过甲的头";
                case "共同挖掘" -> "甲和乙曾共同完成一份挖掘委托";
                default -> "";
            };
    }
}
