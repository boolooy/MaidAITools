package com.miao.maidtools;

import java.util.*;
import net.minecraft.nbt.*;

/** Personal significance and rehearsal are separate: talking never rewrites an event. */
final class MemoryWheel {
    record Pick(CompoundTag event,String fact,int tickets){}
    static void preserve(CompoundTag book,CompoundTag e){
        String kind=e.getString("kind");var traits=book.getCompound("traits");
        int score=switch(kind){
            case "应急进食","告别"->88;
            case "约定信物"->80;
            case "约定兑现"->72;
            case "重逢","大型委托","如愿获赠","心愿实现"->72;
            case "主人赠礼"->46;
            case "共同挖掘"->48+traits.getInt("细致")/4;
            case "安慰","被安慰","收到","分给"->46+traits.getInt("体贴")/4;
            case "初见","重访","带路到达"->40+traits.getInt("好奇")/4;
            default->24;
        };
        var first=book.getList("firsts",10);
        boolean landmark=first.stream().anyMatch(x->x.equals(e));
        if(landmark)score+=22;
        e.putInt("importance",Math.min(100,score));if(score<60)return;
        var archive=book.getList("treasured",10);
        if(archive.size()>=24){
            int lowest=0;
            for(int i=1;i<archive.size();i++)if(archive.getCompound(i).getInt("importance")<archive.getCompound(lowest).getInt("importance"))lowest=i;
            if(archive.getCompound(lowest).getInt("importance")>score)return;
            archive.remove(lowest);
        }
        archive.add(e.copy());book.put("treasured",archive);
        String detail=e.getString("detail");
        GrowthChanges.record(book,e.getLong("time"),"记忆",e.getString("kind")+(detail.isBlank()?"":" · "+detail),
                "珍藏 · 重要度"+Math.min(100,score),landmark?"首次经历，印象更深":"值得记住的重要经历","note");
    }
    static String key(CompoundTag e){return e.getLong("time")+":"+e.getString("kind")+":"+(e.hasUUID("who")?e.getUUID("who"):"");}
    static void highlight(CompoundTag b,long day,String kind){
        var list=b.getList("events",10);
        CompoundTag match=null;
        for(var tag:list){var e=(CompoundTag)tag;
            if(!e.contains("day") || e.getLong("day")!=day || !e.getString("kind").equals(kind))continue;
            if(match!=null)return; // A category alone cannot disambiguate two events.
            match=e;
        }
        if(match==null)return;
        int score=Math.min(100,match.getInt("importance")+25);match.putInt("importance",score);
        var archive=b.getList("treasured",10);
        for(var tag:archive){var e=(CompoundTag)tag;if(key(e).equals(key(match))){e.putInt("importance",score);return;}}
        if(score>=60){
            if(archive.size()>=24){int low=0;for(int i=1;i<archive.size();i++)if(archive.getCompound(i).getInt("importance")<archive.getCompound(low).getInt("importance"))low=i;
                if(archive.getCompound(low).getInt("importance")>=score)return;archive.remove(low);}
            archive.add(match.copy());b.put("treasured",archive);
        }
    }
    static int weight(CompoundTag book,CompoundTag event,int relation,long now,boolean direct){
        var traits=book.getCompound("traits");var seen=book.getCompound("retold").getCompound(key(event));
        long since=now-seen.getLong("at");if(!direct && !seen.isEmpty() && since<6000)return 0;
        String k=event.getString("kind");int interest=traits.getInt(k.equals("共同挖掘")?"细致":"体贴");
        if(!direct && book.contains("topic_"+theme(k)) && now-book.getLong("topic_"+theme(k))<2400)return 0;
        int value=event.contains("importance")?event.getInt("importance"):35;
        int base=10+value+interest/2+(now-event.getLong("time")<24000?18:0);
        int affinity=Math.clamp(relation,-40,80);
        int repeats=since<48000?seen.getInt("n"):0;
        return Math.max(1,(base+affinity*(k.equals("共同挖掘")?1:2)/3)/(1+Math.min(4,repeats)));
    }
    private static String theme(String k){return switch(k){case "分给","收到"->"meal";case "安慰","被安慰"->"care";case "摸头","被摸头"->"pat";default->"work";};}
    static Pick choose(CompoundTag book,UUID partner,int relation,long now,boolean direct,double draw){
        var unique=new LinkedHashMap<String,CompoundTag>();
        for(String list:List.of("firsts","treasured","events"))for(var tag:book.getList(list,10)){
            var e=(CompoundTag)tag;if(e.hasUUID("who") && partner.equals(e.getUUID("who")) && !JournalEntries.projection(e).isBlank())unique.put(key(e),e);
        }
        var options=new ArrayList<Pick>();int total=0;
        for(var e:unique.values()){
            int w=weight(book,e,relation,now,direct);if(w==0)continue;
            options.add(new Pick(e,JournalEntries.projection(e),w));total+=w;
        }
        int cursor=(int)(draw*total);
        for(var p:options)if((cursor-=p.tickets)<0)return p;
        return null;
    }
    static void discussed(CompoundTag book,CompoundTag e,long now){
        book.putLong("topic_"+theme(e.getString("kind")),now);
        var map=book.getCompound("retold");String key=key(e);
        if(!map.contains(key) && map.size()>=48)map.remove(map.getAllKeys().stream().min(Comparator.comparingLong(k->map.getCompound(k).getLong("at"))).orElseThrow());
        var v=map.getCompound(key);int n=now-v.getLong("at")<48000?v.getInt("n"):0;
        v.putInt("n",Math.min(4,n+1));v.putLong("at",now);map.put(key,v);book.put("retold",map);
    }
    static void listener(CompoundTag book,UUID speaker,CompoundTag event,long now){
        String reverse=switch(event.getString("kind")){
            case "分给"->"收到";case "收到"->"分给";case "安慰"->"被安慰";case "被安慰"->"安慰";
            case "摸头"->"被摸头";case "被摸头"->"摸头";default->"共同挖掘";
        };
        for(String list:List.of("events","treasured","firsts"))for(var tag:book.getList(list,10)){
            var e=(CompoundTag)tag;
            if(e.hasUUID("who") && speaker.equals(e.getUUID("who")) && reverse.equals(e.getString("kind")) && e.getLong("time")==event.getLong("time")){
                discussed(book,e,now);return;
            }
        }
    }
}
