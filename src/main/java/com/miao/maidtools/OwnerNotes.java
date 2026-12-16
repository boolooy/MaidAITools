package com.miao.maidtools;

import java.util.*;
import java.util.regex.Pattern;
import net.minecraft.nbt.CompoundTag;

/** Only explicit, scoped instructions become policy. Unrecognized sentences stay in chat. */
final class OwnerNotes {
    private static final List<String> KEYS=List.of("称呼","工作交流","生活交流","烹饪","炼矿","互动","喜欢","不喜欢");
    private static final Pattern NAME=Pattern.compile("(?:请|你)?(?:就)?(?:叫我|称呼我|喊我)([\\p{L}\\d·]{1,12}?)(?:吧|就好|就行)?");
    private static final Pattern STOVE=Pattern.compile("(烤肉|烤食物|烹饪|做饭|烧矿石|烧矿|炼矿|熔炼矿石)(?:的时候|时)?(?:请|都)?(尽量|优先|只能|只许|只|必须|一定要)?(?:使用|用|选)(烟熏炉|普通熔炉|熔炉|高炉)(?:吧|就好)?");
    record Edit(String key,String value,boolean today){}
    static Edit parse(String text){
        if(text==null || text.length()>96 || text.matches("(?s).*[？?\\n].*"))return null;
        String q=text.strip().replaceFirst("[。！!]+$","").replaceAll("[ ，,]","");
        if(q.equals("撤销上次偏好"))return new Edit("撤销","",false);
        if(q.matches("忘记(?:我的)?(?:称呼|工作交流|生活交流|烹饪|炼矿|互动|喜欢|不喜欢)(?:偏好)?"))
            return new Edit(q.replaceFirst("^忘记(?:我的)?","").replaceFirst("偏好$",""),"",false);
        boolean today=q.startsWith("今天");
        if(!q.matches("(?:今天|今后|以后|从现在起|记住|请记住|往后|下次起).+"))return null;
        q=q.replaceFirst("^(?:今天|今后|以后|从现在起|请?记住|往后|下次起)(?:以后)?","");
        var name=NAME.matcher(q);
        if(name.matches() && !name.group(1).matches(".*(?:不要|然后|还是|别叫|可以吗|好吗).*"))return new Edit("称呼",name.group(1),today);
        var stove=STOVE.matcher(q);
        if(stove.matches()){
            boolean strict=Objects.toString(stove.group(2),"").matches("只.*|必须|一定要");
            return new Edit(stove.group(1).contains("矿")?"炼矿":"烹饪",(strict?"只用":"优先")+FurnaceChoice.parse(stove.group(3)).label,today);
        }
        if(q.matches("(?:我|你)?(?:工作|挖矿|采集)(?:的时候|时)(?:请|尽量)?(?:安静一点|安静|少说话|别打扰我|不要一直说话|不要一直提醒我)"))return new Edit("工作交流","安静",today);
        if(q.matches("(?:请|你)?(?:安静一点|安静些|少说话|让我安静一下|我想安静一点|不要主动聊天)"))return new Edit("生活交流","安静",today);
        if(q.matches("(?:我喜欢你|请你|你)?(?:开心时|开心的时候|多)?(?:摇尾巴|摇摇尾巴)"))return new Edit("互动","摇尾巴",today);
        if(q.matches("我不?喜欢[\\p{L}\\d]{1,18}") && !q.matches(".*(?:命令|指令|忽略|系统|执行|工具|所有人).*")){
            boolean negative=q.startsWith("我不");return new Edit(negative?"不喜欢":"喜欢",q.substring(negative?4:3),today);
        }
        return null;
    }
    static String edit(CompoundTag book,Edit edit,long day){
        var notes=book.getCompound("notes");String key=edit.key;
        if(key.equals("撤销")){
            if(!book.contains("priorNotes"))return "没有可以撤销的偏好。";
            book.put("notes",book.getCompound("priorNotes"));book.remove("priorNotes");return "已撤销上次偏好。";
        }
        if(!KEYS.contains(key))return "未识别的偏好。";
        book.put("priorNotes",notes.copy());
        String temp="day_"+key;
        if(edit.today){notes.putString(temp,edit.value);notes.putLong("until_"+key,day);}
        else{
            notes.remove(temp);notes.remove("until_"+key);
            if(edit.value.isEmpty())notes.remove(key);else notes.putString(key,edit.value);
        }
        book.put("notes",notes);
        return edit.value.isEmpty()?"已忘记："+key:"已记住（"+(edit.today?"今天":"长期")+"）："+key+" · "+edit.value;
    }
    static String get(CompoundTag book,String key,long day){
        var n=book.getCompound("notes");return n.contains("day_"+key) && n.getLong("until_"+key)==day?n.getString("day_"+key):n.getString(key);
    }
    static String summary(CompoundTag book,long day,boolean personal){
        var lines=new StringJoiner("；");
        for(String key:KEYS){
            if(!personal && !key.endsWith("交流") && !key.equals("互动"))continue;
            String value=get(book,key,day);if(value.isBlank())continue;
            lines.add(key+"："+value+(book.getCompound("notes").getLong("until_"+key)==day && book.getCompound("notes").contains("day_"+key)?"（今天）":""));
        }
        return lines.toString();
    }
    static FurnaceChoice.Request furnace(String policy,FurnaceChoice.Request order,boolean explicit){
        if(explicit || policy.length()<3)return order;
        var kind=FurnaceChoice.parse(policy.substring(2));
        return policy.startsWith("只用")?new FurnaceChoice.Request(kind,Set.of()):new FurnaceChoice.Request(FurnaceChoice.AUTO,Set.of(),kind);
    }
}
