package com.miao.maidtools;

import java.util.*;
import net.minecraft.nbt.*;

/** Per-owner journal state. Daylight selects pages; monotonic game time expires feelings and feedback. */
final class LifeGrowth {
    private static final List<String> TRAITS=List.of("体贴","好奇","活泼","沉静","细致","合群");
    static final List<String> FEELINGS=List.of("安心","欣喜","感激","好奇","不舍","疲倦","惦念","满足","平静");
    static void learn(CompoundTag b,String trait,long now){learn(b,trait,"实际经历",now);}
    static void learn(CompoundTag b,String trait,String reason,long now){
        if(!TRAITS.contains(trait))return;
        var traits=b.getCompound("traits");String stamp="at_"+trait;
        if(traits.contains(stamp) && now-traits.getLong(stamp)<200)return;
        traits.putLong(stamp,now);int before=traits.getInt(trait),gain=0;
        // Keep long-term tendencies responsive even after many hours of play.
        for(String key:TRAITS){
            int value=traits.getInt(key);
            if(key.equals(trait)){
                int next=Math.min(100,value+Math.max(1,(100-value)/12));gain=next-value;traits.putInt(key,next);
            }else if(value>0)traits.putInt(key,Math.max(0,value-Math.max(1,value/32)));
        }
        b.put("traits",traits);
        if(gain>0)GrowthChanges.delta(b,now,"性格",trait,gain,before,before+gain,false,reason,"good");
    }
    static String traits(CompoundTag b){
        var t=b.getCompound("traits");var out=new StringJoiner("、");
        for(String key:TRAITS)if(t.getInt(key)>0)out.add(key+" "+t.getInt(key));
        return out.length()==0?"还在积累经历":out.toString();
    }
    static void feel(CompoundTag b,String mood,long now,int ticks){
        b.putLong("until_"+mood,now+ticks);
    }
    static String mood(CompoundTag b,long now){
        var out=new StringJoiner("、");
        int n=0;
        for(String key:List.of("担心","低落","疲惫","开心","安心","好奇")){
            long left=b.getLong("until_"+key)-now;
            if(left<=0)continue;
            out.add(left<=300?"有点"+key:key);
            if(++n==2)break;
        }
        return out.length()==0?"平静":out.toString();
    }
    static void target(CompoundTag b,String scene,String action,long now){
        b.putString("lastScene",scene);b.putString("lastAction",action);b.putLong("lastAt",now);b.remove("rated");
    }
    static String preference(CompoundTag b,String scene){return b.getCompound("feedback").getString(scene);}
    static String topic(CompoundTag b,long now){
        var traits=b.getCompound("traits");
        if(b.getLong("until_低落")>now || b.getLong("until_疲惫")>now)return "日常";
        if(b.getLong("until_开心")>now && b.getInt("team")>0)return "回忆";
        int curious=traits.getInt("好奇"),social=traits.getInt("合群"),care=traits.getInt("体贴");
        if(curious>=15 && curious>Math.max(care,social))return "日常";
        if(Math.max(social,care)>=15 && Math.max(social,care)>curious)return "回忆";
        return "";
    }
    static String report(CompoundTag b,long now){
        var out=new StringJoiner("；");long age=now-b.getLong("lastAt");
        if(b.contains("lastScene") && age>=0 && age<=1200)out.add("最近："+b.getString("lastScene")+" / "+b.getString("lastAction")+(b.getBoolean("rated")?"（已反馈）":""));
        for(String key:new TreeSet<>(b.getCompound("feedback").getAllKeys()))out.add(key+"："+preference(b,key));
        return out.length()==0?"暂无近期互动或反馈。":out.toString();
    }
    static String feedback(CompoundTag b,String cmd,long now){
        var feedback=b.getCompound("feedback");
        if(cmd.equals("撤销")){
            String key=b.getString("undoScene");if(key.isEmpty())return "没有可撤销的反馈。";
            if(b.getString("undoValue").isEmpty())feedback.remove(key);else feedback.putString(key,b.getString("undoValue"));
            b.remove("undoScene");b.remove("undoValue");if(!b.getBoolean("undoExplicit"))b.remove("rated");return "已撤销对「"+key+"」的上次引导。";
        }
        boolean explicit=cmd.equals("工作少提醒") || cmd.equals("恢复工作提醒");
        String scene=explicit?"连续工作":b.getString("lastScene");
        long age=now-b.getLong("lastAt");
        if(!explicit && (scene.isEmpty() || age<0 || age>1200))return "这一分钟没有可确认的互动，等我下次行动后再告诉我吧。";
        if(cmd.startsWith("宠物") && (!scene.equals("遇见宠物") || !b.getString("lastAction").equals("轻抚")))return "最近一次可反馈的动作不是实际轻抚宠物，暂不调整。";
        if(!explicit && b.getBoolean("rated"))return "这次互动已经反馈过了，可以先撤销。";
        String action=explicit?"提醒":b.getString("lastAction");
        boolean positive=cmd.equals("喜欢") || cmd.equals("宠物喜欢");
        b.putString("undoScene",scene);b.putString("undoValue",feedback.getString(scene));
        b.putBoolean("undoExplicit",explicit);
        if(cmd.equals("恢复工作提醒"))feedback.remove(scene);
        else feedback.putString(scene,(positive?"鼓励":"减少")+action);
        b.put("feedback",feedback);
        if(!explicit)b.putBoolean("rated",true);
        if(positive){feel(b,"开心",now,1800);Interests.bond(b,"主人表扬",now);}
        return "已记住："+scene+"时，"+(feedback.contains(scene)?feedback.getString(scene):"恢复自然提醒")+"。";
    }
    static void event(CompoundTag b,String kind,long now,long day){
        String fulfilled=switch(kind){
            case "轻抚"->"PET";case "同伴闲聊"->"CHAT";case "舒展休息"->"REST";case "重逢","当面招呼"->"GREET";default->"";
        };
        if(!fulfilled.isEmpty() && fulfilled.equals(b.getString("wish"))){b.remove("wish");b.remove("wishText");b.remove("wishUntil");}
        if(kind.equals("舒展休息"))b.remove("until_疲惫");
        if(kind.equals("共同挖掘")){
            if(b.contains("lastCoop") && b.getLong("lastCoop")==now)return;
            b.putLong("lastCoop",now);
        }
        switch(kind){
            case "分给","安慰","轻抚","献上","摸头" -> learn(b,"体贴",kind,now);
            case "发现建筑","带路到达","重访","初见" -> {learn(b,"好奇",kind,now);feel(b,"好奇",now,900);}
            case "共同挖掘","同伴闲聊" -> learn(b,"合群",kind,now);
            case "大型委托","连续工作" -> learn(b,"细致",kind,now);
        }
        switch(kind){
            case "重逢","大型委托","共同挖掘" -> feel(b,"开心",now,1800);
            case "告别" -> feel(b,"低落",now,2400);
            case "连续工作" -> feel(b,"疲惫",now,1400);
            case "被安慰","被摸头","收到" -> {b.remove("until_低落");feel(b,"安心",now,1600);}
            case "安静陪伴" -> feel(b,"安心",now,1600);
        }
        if(kind.equals("轻抚"))target(b,"遇见宠物","轻抚",now);
        var pages=b.getList("pages",Tag.TAG_COMPOUND);
        var page=pages.isEmpty()?new CompoundTag():pages.getCompound(pages.size()-1);
        if(page.isEmpty() || page.getLong("day")!=day){
            page=new CompoundTag();page.putLong("day",day);
            while(pages.size()>=30)pages.remove(0);pages.add(page);b.put("pages",pages);
        }
        var facts=page.getCompound("facts");facts.putInt(kind,Math.min(9999,facts.getInt(kind)+1));page.put("facts",facts);
        page.putString("mood",mood(b,now));
    }
    static String facts(CompoundTag page){
        var facts=page.getCompound("facts");var out=new StringJoiner("、");
        for(String key:new TreeSet<>(facts.getAllKeys()))out.add(key+"×"+facts.getInt(key));
        return out.toString();
    }
    static boolean reflect(CompoundTag page,String answer){
        if(answer==null || answer.length()>48)return false;
        String[] parts=answer.strip().split("\\|",-1);
        if(parts.length!=2 || !page.getCompound("facts").contains(parts[0]) || !FEELINGS.contains(parts[1]))return false;
        page.putString("focus",parts[0]);page.putString("feeling",parts[1]);return true;
    }
    static void consolidate(CompoundTag book,CompoundTag page,String answer,long now){
        if(page.getBoolean("processed"))return;
        page.putBoolean("processed",true);
        if(!reflect(page,answer))return;
        String focus=page.getString("focus");
        if(page.getCompound("facts").getInt(focus)==1)MemoryWheel.highlight(book,page.getLong("day"),focus);
        String intent=switch(focus){
            case "轻抚","初见"->"PET";
            case "分给","收到","共同挖掘","被安慰","同伴闲聊","安慰"->"CHAT";
            case "连续工作","大型委托","长途步行"->"REST";
            case "重逢","带路到达","重访","献上"->"GREET";
            default->"";
        };
        if(intent.isEmpty() || book.getLong("wishUntil")>now)return;
        String text=switch(intent){case "PET"->"想再看看宠物";case "CHAT"->"想找同伴聊聊";case "REST"->"想伸展一下";default->"想向主人打招呼";};
        book.putString("wish",intent);book.putString("wishText",text);book.putLong("wishUntil",now+24000);
        page.putString("wishText",text);
        GrowthChanges.record(book,now,"心愿",text,"反思后形成","回想「"+focus+"」时感到"+page.getString("feeling"),"note");
    }
    static String period(CompoundTag book){
        var pages=book.getList("pages",Tag.TAG_COMPOUND);var days=new TreeMap<String,Integer>();
        for(int i=Math.max(0,pages.size()-7);i<pages.size();i++)for(String name:pages.getCompound(i).getCompound("facts").getAllKeys())days.merge(name,1,Integer::sum);
        var lines=days.entrySet().stream().filter(e->e.getValue()>=2).sorted(Map.Entry.<String,Integer>comparingByValue().reversed())
                .limit(3).map(e->e.getKey()+"（"+e.getValue()+"天）").toList();
        return lines.isEmpty()?"暂无跨日重复经历。":"最近"+Math.min(7,pages.size())+"个有记录的日子里，多次经历："+String.join("、",lines)+"。";
    }
    static String diary(CompoundTag b,long today,int limit){
        var pages=b.getList("pages",Tag.TAG_COMPOUND);var out=new StringJoiner("\n");
        for(int i=pages.size()-1;i>=0 && limit-->0;i--){
            var page=pages.getCompound(i);long day=page.getLong("day");
            String line=(day==today?"今天":"世界第"+(day+1)+"天")+" · "+facts(page);
            if(page.contains("focus"))line+="。回想「"+page.getString("focus")+"」时，我感到"+page.getString("feeling");
            else line+="。当时心情："+page.getString("mood");
            if(page.contains("wishText"))line+="。那时的心愿："+page.getString("wishText");
            out.add(line+"。");
        }
        return out.length()==0?"还没有日记。":out.toString();
    }
}
