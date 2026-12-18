package com.miao.maidtools.client;

import com.mojang.brigadier.context.StringRange;
import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.brigadier.suggestion.Suggestions;
import java.util.*;
import java.util.function.Supplier;
import java.util.stream.Stream;

/** Grammar for the maid chat channel. Replacement ranges are offsets in the original edit box. */
public final class MaidCompletions {
    private MaidCompletions() {}
    private static final List<String> COMMON = List.of("带路","过来","位置","耕地","协作备货","动作","表情","同伴","互动","回忆","习惯","手账","关于","AI统计","赠礼","出行","约定","约定+","约定-","@");
    private static final List<String> SYMBOL = List.of("!带路","!停止带路","!召唤","!别跑太远","!可以跑前面","!继续协作","!取消协作","!继续备货","!取消备货","!取消挖掘","?位置","?协作","?个人协作","?备货","#召唤+","#召唤-","#燃料+","#燃料-","#补粮+","#补粮-","#补工具+","#补工具-","#耕地+","#耕地-","#耕地取消");
    private static final List<String> GLOBAL = List.of("@","help","list","where","在哪","位置","协作备货","协作挖掘","取消挖掘","!协作备货|","!协作挖掘|","确认","确定","是","好的","好","可以","继续","confirm","yes","y","ok","取消","算了","不用了","先别来","cancel","no","n");
    private static final List<String> LOCAL = List.of("带路","停止带路","带我去看看","带我看看","给我带路","别跑太远","可以跑前面","过来","到我这","来我这","来我身边","回到我身边","传送到我","tp到我","t到我","召唤","come here","come to me","tp to me","teleport to me","再挖点","再挖一点","再挖一些","再挖一次","继续挖","继续挖矿","接着挖","取消挖掘","耕地","锄地","翻地","开垦农田","备货进度","全队进度","你的进度","继续协作","取消协作","下矿备货","继续备货","取消备货","火把减半","绑定成品箱","这是成品箱","解除成品箱","烧炼记录","上次烧了多少","上次烧的放哪了","昨天烧了多少","昨天烧了多少放哪了");
    private static final List<String> REPLIES = List.of("同意补粮","拒绝补粮","同意补工具","拒绝补工具","同意耕地","确认耕地","取消圈地","取消耕地","可以","可以了","可以开始","行","行吧","好的","好","是","yes","同意","没问题","就这里","就这块","不行","不可以","不能","no","否","不同意","不要","换一块","换个地方","换一片","往东3格","往西3格","向南2格","向北2格");
    private static String normalized(String s){return s.replace('＠','@').replace('：',':').replace('！','!').replace('？','?').replace('＃','#').replace('＋','+').replace('－','-').replace('　',' ');}

    public static Suggestions complete(String text,int cursor,List<String> names,Supplier<Stream<String>> blocks){
        String line=normalized(text), before=line.substring(0,cursor);
        boolean channel=before.startsWith("---");
        if(!channel){
            if(before.startsWith("--@") && before.indexOf(':')<0){
                int colon=line.indexOf(':',cursor);
                return matches(line,3,cursor,colon<0?line.length():colon,names.stream().map(n->colon<0?n+":":n).toList(),true);
            }
            return matches(line,cursor,cursor,cursor,List.of(),false);
        }
        int start=3;
        while(start<cursor && line.charAt(start)==' ')start++;
        String body=before.substring(start);
        var options=new LinkedHashSet<String>();
        int end=line.length();
        if(channel && body.isEmpty()){
            // Keep the explicit name picker (-- followed by a space).
            if(start>3)return matches(line,start,cursor,end,names.stream().filter(n->!n.contains(" ")).toList(),false);
            return matches(line,start,cursor,tokenEnd(line,cursor,' '),COMMON,false);
        }
        if(channel && body.startsWith("@")){
            int colon=body.indexOf(':');
            if(colon<0){
                int existing=line.indexOf(':',cursor);
                for(String n:names)options.add(existing<0?n+":":n);
                return matches(line,start+1,cursor,existing<0?end:existing,options,true);
            }
            start+=colon+1;
            while(start<cursor && line.charAt(start)==' ')start++;
            if(!before.substring(start).isEmpty() && "!?#".indexOf(line.charAt(start))<0)return matches(line,start,cursor,end,List.of(),false);
            return matches(line,start,cursor,tokenEnd(line,cursor,' '),start==cursor?List.of("!带路","!召唤","?位置"):SYMBOL,false);
        }
        boolean pipes=channel && (body.startsWith("!协作备货|")||body.startsWith("!协作挖掘|"));
        String del=pipes?"\\|":" +";
        String[] words=body.split(del,-1);
        String command=words[0];
        int field=words.length-1;
        String partial=words[field];
        int fieldStart=cursor-partial.length();
        if(command.equals("赠礼") && field>=1)return matches(line,start+3,cursor,end,names,true);
        if(command.equals("约定") && field==1){
            if(partial.isEmpty())options.addAll(List.of("取消","历史"));options.addAll(names);return matches(line,fieldStart,cursor,tokenEnd(line,cursor,' '),options,true);
        }
        if(command.equals("约定") && field==2 && words[1].equals("取消"))return matches(line,fieldStart,cursor,end,names,true);
        if(command.equals("约定") && field==2 && words[1].equals("历史"))return matches(line,fieldStart,cursor,end,names,true);
        if((command.equals("约定+") || command.equals("约定-")) && field==1)return matches(line,fieldStart,cursor,end,names,true);
        if(command.equals("手账") && field>=1)return matches(line,fieldStart,cursor,end,names,true);
        if(command.equals("出行") && field==1)return matches(line,fieldStart,cursor,end,List.of("船跟随","马跟随","船到点","马到点","沿视线","靠岸","记下码头","返航","船送货","马送货","船往返","马往返","状态","停止","下乘","清除往返记录"),false);
        char separator=pipes?'|':' ';
        if(command.equals("互动") && field==1)return matches(line,fieldStart,cursor,end,List.of("摸摸宠物","摸摸小动物","摸摸头","到我面前来","指给我看","递给我一份口粮","停止互动"),false);
        if(command.equals("互动") && field==2 && words[1].equals("摸摸头"))return matches(line,fieldStart,cursor,end,names,true);
        if(command.equals("回忆") && field==1)return matches(line,fieldStart,cursor,end,List.of("全部","地点","宠物","同伴","纪念","偏好","工作","珍藏"),false);
        if(command.equals("习惯") && field==1)return matches(line,fieldStart,cursor,end,List.of("查看","意愿","看物品","职业","放下心愿","喜恶","主人关系","主人偏好","撤销偏好","近况","性格","心情","日记","反馈","喜欢","少一点","撤销","工作少提醒","恢复工作提醒","自然","多说一点","少说一点","温柔一点","活泼一点","认真一点"),false);
        if((command.equals("回忆") || command.equals("习惯") || command.equals("出行")) && field>=2)return matches(line,start+body.indexOf(words[1],3)+words[1].length()+1,cursor,end,names,true);
        if(command.equals("同伴") && field==1)return matches(line,fieldStart,cursor,end,List.of("关系","停止分食","恢复分食","随机","背包","任务","回忆","对话","允许聊对话","关闭聊对话","安静","恢复"),false);
        if(command.equals("同伴") && field==2 && words[1].equals("关系"))return matches(line,fieldStart,cursor,end,names,true);
        if((command.equals("动作") || command.equals("表情")) && field>0){
            if(field==1)return matches(line,fieldStart,cursor,tokenEnd(line,cursor,' '),command.equals("动作")?com.miao.maidtools.MaidMotion.COMMANDS:com.miao.maidtools.MaidExpression.COMMANDS,false);
            int nameStart=start+body.indexOf(words[1],command.length())+words[1].length();
            while(nameStart<cursor && line.charAt(nameStart)==' ')nameStart++;
            return matches(line,nameStart,cursor,end,names,true);
        }
        if(field>0 && channel && (command.equals("协作备货")||command.equals("!协作备货")||command.equals("协作挖掘")||command.equals("!协作挖掘"))){
            boolean mining=command.endsWith("挖掘");
            if(mining && field==1){
                String needle=partial.toLowerCase(Locale.ROOT);
                blocks.get().filter(s->s.startsWith(needle)||s.substring(s.indexOf(':')+1).startsWith(needle)).sorted().limit(100).forEach(options::add);
                return matches(line,fieldStart,cursor,tokenEnd(line,cursor,separator),options,true);
            }
            if(mining && field==2)options.addAll(List.of("8","16","24","32","64","128","256"));
            else {
                var selected=Arrays.asList(words).subList(mining?3:1,field);
                if(names.containsAll(selected)){
                    for(String n:names)if(!selected.contains(n)&&(pipes||!n.contains(" ")))options.add(n);
                    if(!mining && selected.size()>=2){
                        options.addAll(List.of("16个煤炭，32根火把","种收8个小麦","酿3瓶夜视药水"));
                        if(selected.size()==2)options.addAll(List.of("1","2","4"));
                    }
                }else if(!mining && field==4 && names.containsAll(selected.subList(0,2)) && selected.get(2).matches("[0-9]+"))options.addAll(List.of("16","32","64"));
            }
            return matches(line,fieldStart,cursor,tokenEnd(line,cursor,separator),options,true);
        }
        if(field>0 && (command.matches("(?:同意|拒绝)(?:补粮|补工具)")||channel && command.matches("where|在哪|位置|\\?位置|取消挖掘")))return matches(line,start+command.length()+1,cursor,end,names,true);
        boolean named=channel && field>0 && names.contains(command);
        if(named){start+=command.length()+1;while(start<cursor && line.charAt(start)==' ')start++;body=before.substring(start);}
        if(channel && body.matches("(?:耕地|锄地|翻地|开垦农田) +[0-9]*"))return matches(line,fieldStart,cursor,tokenEnd(line,cursor,' '),List.of("8","16","24","48","64","128","252"),false);
        if(named)options.addAll(body.isEmpty()?List.of("带路","过来","耕地","备货进度"):LOCAL);
        else {options.add("手账");options.add("习惯");options.add("回忆");options.add("互动");options.add("同伴");options.add("动作");options.add("表情");options.add("约定");options.add("约定+");options.add("约定-");options.addAll(SYMBOL);options.addAll(GLOBAL);options.addAll(LOCAL);options.addAll(REPLIES);for(String n:names)if(!n.contains(" "))options.add(n);}
        // Preserve arguments already to the right when editing the verb.
        if(cursor<end && line.charAt(cursor)==' ' && !body.contains(" "))end=cursor;
        else if(!body.contains(" "))end=tokenEnd(line,cursor,' ');
        return matches(line,start,cursor,end,options,false);
    }
    private static int tokenEnd(String line,int cursor,char separator){int end=line.indexOf(separator,cursor);return end<0?line.length():end;}
    private static Suggestions matches(String line,int start,int cursor,int end,Collection<String> values,boolean contains){
        String needle=line.substring(start,cursor).toLowerCase(Locale.ROOT);
        StringRange range=StringRange.between(start,end);
        var list=values.stream().filter(v->{String s=v.toLowerCase(Locale.ROOT);return contains?s.contains(needle):s.startsWith(needle);}).map(v->new Suggestion(range,v)).toList();
        return new Suggestions(range,list);
    }
}
