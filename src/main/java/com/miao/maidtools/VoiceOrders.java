package com.miao.maidtools;

import com.github.tartaricacid.touhoulittlemaid.config.subconfig.AIConfig;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.network.message.SendUserChatPackage;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import net.neoforged.neoforge.common.extensions.IEntityExtension;
import java.util.*;
import java.util.regex.Pattern;

/** Groups describe future rosters; an accepted order retains its own member and order IDs. */
final class VoiceOrders {
    private static final String NAME="[\\p{L}0-9]{1,16}组";
    private static final Pattern CREATE=Pattern.compile("(.+?)[，,、]?(?:以后)?(?:你们|你俩|你两个|你们两个|你们俩)?(?:就)?(?:组成|组建|叫做|叫|组个)("+NAME+")");
    private static final Pattern LEAVE=Pattern.compile("(.+?)[，,、]?(?:以后)?(?:不用跟|退出|离开)("+NAME+")(?:了)?(?:[，,]?(?:这次的活做完就行|这单做完|做完这单))?");
    private static final Pattern ITEM=Pattern.compile("(半组|一组|[零一二两三四五六七八九十百0-9]+)(组|[把个支根只])?(铁镐|火把)");
    private static final Pattern EDIT=Pattern.compile("(?:把)?(铁镐|火把)(?:数量)?(?:改成|改为|改到|只要|减到)(半组|一组|[零一二两三四五六七八九十百0-9]+)(组|[把根个支只])?");
    private static CompoundTag memory(ServerPlayer p){
        var data=((IEntityExtension)p).getPersistentData();
        String persist="PlayerPersisted"; // NeoForge copies this subtag when the player respawns.
        if(!data.contains(persist))data.put(persist,new CompoundTag());
        var saved=data.getCompound(persist);
        if(!saved.contains("maid_voice_groups"))saved.put("maid_voice_groups",new CompoundTag());
        return saved.getCompound("maid_voice_groups");
    }
    static void say(ServerPlayer owner,EntityMaid maid,String line){
        owner.sendSystemMessage(Component.literal("["+maid.getName().getString()+"] "+line));
        var manager=maid.getAiChatManager(); var site=manager.getTTSSite();
        if(AIConfig.TTS_ENABLED.get() && site!=null && site.enabled())try { manager.tts(site,line,line,-1L); }
        catch(RuntimeException ex){MaidAiToolsMod.LOGGER.debug("Voice receipt TTS unavailable",ex);}
    }
    static void hear(ServerPlayer p,SendUserChatPackage chat){
        if(!(p.level().getEntity(chat.maidId()) instanceof EntityMaid listener) || !listener.isAlive() || !listener.isOwnedBy(p))return;
        String text=chat.message().strip().replaceAll("[。！!？?]+$","");
        if(text.length()>2048)return;
        var owned=RemoteMaidChat.ownedMaids(p);
        if(!AIConfig.STT_ENABLED.get() || !AIConfig.LLM_ENABLED.get())return;
        if(MiningManager.control(p,listener,text,false) || PointOrders.handle(p,listener,text))return;
        String result=route(p,owned,text);
        if(result==null){com.miao.maidtools.promise.PromiseIntake.listen(p,listener,chat.message());listener.getAiChatManager().chat(chat.message(),chat.clientInfo(),p);}
        else if(!result.isEmpty())say(p,listener,result);
    }
    static int number(String n,String unit){
        if(n.equals("半组"))return 32;
        if(n.equals("一组"))return 64;
        int count=0,digit=0;
        if(n.matches("[0-9]+")){
            if(n.length()>4)return -2;
            count=Integer.parseInt(n);
        }else{
            for(char c:n.replace('两','二').toCharArray()){
                if(c=='十'||c=='百'){count+=(digit==0?1:digit)*(c=='十'?10:100);digit=0;}
                else {digit="零一二三四五六七八九".indexOf(c);if(digit<0)return -2;}
            }
            count+=digit;
        }
        return "组".equals(unit)?count*64:count;
    }
    static List<EntityMaid> group(ServerPlayer p,List<EntityMaid> owned,String name){
        var roster=memory(p).getCompound("groups").getCompound(name);
        return owned.stream().filter(m->roster.contains(m.getStringUUID())).toList();
    }
    static EntityMaid unique(List<EntityMaid> owned,String part){
        var hits=owned.stream().filter(m->m.getName().getString().equals(part)).toList();
        if(hits.isEmpty()&&!part.isBlank())hits=owned.stream().filter(m->m.getName().getString().contains(part)).toList();
        return hits.size()==1?hits.getFirst():null;
    }
    private static final Pattern PLURAL=Pattern.compile("^(你们两个|你们两位|你们俩|你俩|你们|大家|全组|全队)(?:[，,、])?(?:一起|共同|一块儿?)?[，,、]?|^(?:一起|共同)");
    private static final Pattern GATHER=Pattern.compile("(?:请|麻烦)?(?:先)?(?:帮我|给我|帮忙)?(?:去)?(?:收集|采集|采|砍伐|砍|挖掘|挖)(.+)");
    private static final Pattern RESOURCE=Pattern.compile("(半组|一组|[零一二两三四五六七八九十百0-9]+)(组|块|个|根)?(木头|木材|原木|铁矿石?|煤矿石?|圆石|橡木原木|白桦原木|丛林原木)");
    static String route(ServerPlayer p,List<EntityMaid> owned,String raw){
        String text=raw.replaceAll("\\s+","").replaceAll("[。！!？?]+$","");
        if (!owned.isEmpty() && MaidSocial.guideReply(p,owned,owned.getFirst(),raw)) return "";
        var mem=memory(p); var groups=mem.getCompound("groups");
        var join=Pattern.compile("(.+?)[，,、]?(?:重新)?加入("+NAME+")").matcher(text);
        if(join.matches()){
            var member=unique(owned,join.group(1));String group=join.group(2);
            if(member==null||!groups.contains(group))return "请说已加载女仆的唯一名字和已有组名。";
            groups.getCompound(group).putString(member.getStringUUID(),member.getName().getString());
            mem.putString("focus",group);return member.getName().getString()+"已加入"+group+"，从下张单开始参与。";
        }
        var leave=LEAVE.matcher(text);
        if(leave.matches()){
            String group=leave.group(2);var roster=groups.getCompound(group);
            String part=leave.group(1).replaceAll("[，,、]+$","");
            var hits=roster.getAllKeys().stream().filter(k->roster.getString(k).equals(part)).toList();
            if(hits.isEmpty())hits=roster.getAllKeys().stream().filter(k->roster.getString(k).contains(part)).toList();
            if(hits.size()!=1)return "组里没有唯一匹配的成员，请说组员全名。";
            roster.remove(hits.getFirst());return part+"已退出"+group+"，已接的订单继续做。";
        }
        var create=CREATE.matcher(text);
        if(create.matches()){
            var roster=new CompoundTag();
            String[] names=create.group(1).replaceAll("[，,、]+$","").split("[，,、和跟与]");
            if(names.length<2){
                // Some STT providers omit the pause between two names. Accept only one possible split.
                String joined=names[0];var splits=new ArrayList<String[]>();
                for(int i=1;i<joined.length();i++){
                    String a=joined.substring(0,i),b=joined.substring(i);
                    var first=unique(owned,a);var second=unique(owned,b);
                    if(first!=null && second!=null && first!=second)splits.add(new String[]{a,b});
                }
                if(splits.size()!=1)return "请用‘和’隔开成员名字，例如大正和新春，以后你俩叫后勤组。";
                names=splits.getFirst();
            }
            var sequence=new ArrayList<String>();
            for(String name:names){var m=unique(owned,name);if(m==null)return "没认准「"+name+"」，请说已加载女仆的全名。";roster.putString(m.getStringUUID(),m.getName().getString());sequence.add(m.getStringUUID());}
            if(roster.size()!=names.length)return "同一位成员不能算两次。";
            String group=create.group(2);
            if(groups.contains(group)){
                var existing=groups.getCompound(group);
                for(String k:roster.getAllKeys())existing.putString(k,roster.getString(k));
            }else groups.put(group,roster);
            var ranks=mem.getCompound("sequence");ranks.putString(group,String.join(",",sequence));mem.put("sequence",ranks);
            mem.put("groups",groups);mem.putString("focus",group);return "记住了，"+group+"现在有"+groups.getCompound(group).size()+"位成员。";
        }
        String group=mem.getString("focus");boolean addressed=false;
        for(String key:groups.getAllKeys().stream().sorted(Comparator.comparingInt(String::length).reversed()).toList())if(text.startsWith(key)){
            group=key;text=text.substring(key.length()).replaceFirst("^[，,、]","");addressed=true;break;
        }
        String permission=permission(p,owned,text);
        if(permission!=null)return permission;
        var alias=Pattern.compile("(?:把|将)?(?:共用的?|绑定的?)?成品箱(?:叫做|叫|命名为)([\\p{L}0-9]{1,20})").matcher(text);
        if(alias.matches()){
            var roster=groups.getCompound(group);var members=owned.stream().filter(m->roster.contains(m.getStringUUID())).toList();
            if(members.isEmpty()||members.size()!=roster.size())return "请先组队，并让全组成员都加载。";
            var binding=((IEntityExtension)members.getFirst()).getPersistentData().getCompound(TaskOutput.BOX);
            if(!binding.hasUUID("id")||TaskOutput.destination(members.getFirst())==null || members.stream().anyMatch(m->!binding.equals(((IEntityExtension)m).getPersistentData().getCompound(TaskOutput.BOX))))return "全组还没有同一个可用的绑定箱。";
            var labels=mem.getCompound("boxes");labels.putString(binding.getUUID("id").toString(),alias.group(1));mem.put("boxes",labels);
            return "记住了，这个成品箱叫"+alias.group(1)+"。";
        }
        var plural=PLURAL.matcher(text);
        boolean collective=plural.find();
        boolean pair=collective && Set.of("你们两个","你们两位","你们俩","你俩").contains(Objects.toString(plural.group(1),""));
        if(collective)text=text.substring(plural.end());
        var gather=GATHER.matcher(text);
        boolean gathering=gather.matches() && (addressed || collective || !group.isEmpty());
        var edit=EDIT.matcher(text);
        var order=Pattern.compile("(?:请|麻烦)?(?:先)?(?:帮我|给我|帮忙)?(?:准备|备货|备|制作|做)(.+)").matcher(text);
        boolean query=text.matches("(?:查一下|看看)?(?:订单|备货|全队|团队)(?:进度|怎么样了)");
        if(!gathering&&!edit.matches()&&!order.matches()&&!query){
            if(collective && text.matches("(?:请|先|帮我|给我|去)*(?:烧|种|收割|酿|合成|制作|采|挖|砍).*"))return "这是全组委托，请说‘一起准备’再加上成品和数量。";
            if(addressed || text.matches(".*(?:退组|组队|改成半组|以后你俩叫).*"))return "没听清团队操作，请说组员名字和组名，或说要备哪些物品。";
            return null;
        }
        if(group.isEmpty()&&!collective)return null;
        if(addressed)mem.putString("focus",group);
        var roster=groups.getCompound(group);
        var sequence=Arrays.asList(mem.getCompound("sequence").getString(group).split(","));
        var crew=owned.stream().filter(m->roster.contains(m.getStringUUID())).sorted(Comparator.comparingInt(m->{int rank=sequence.indexOf(m.getStringUUID());return rank<0?Integer.MAX_VALUE:rank;})).toList();
        if(group.isEmpty())crew=owned.stream().filter(m->m.level()==p.level() && m.distanceToSqr(p)<=144 && m.isAlive()).toList();
        var jobs=mem.getCompound("jobs");var ref=jobs.getCompound(group);
        if(edit.matches()||query){
            var worker=owned.stream().filter(m->ref.hasUUID("worker")&&m.getUUID().equals(ref.getUUID("worker"))).findFirst().orElse(null);
            if(worker==null)return "没有可联系的原单负责人。";
            if(ref.getBoolean("planned"))return TeamOrder.voiceStatus(worker,ref.getString("id"),query);
            var active=((IEntityExtension)worker).getPersistentData().getCompound(MiningSupplies.KEY);
            if(!active.hasUUID("orderId")||!active.getUUID("orderId").toString().equals(ref.getString("id")))return "这张备货单已结束。";
            if(query)return MiningSupplies.status(worker);
            int quantity=number(edit.group(2),edit.group(3));boolean torch=edit.group(1).equals("火把");
            return MiningSupplies.command(worker,"edit",torch?-1:quantity,torch?quantity:-1,"keep");
        }
        if((!group.isEmpty()&&crew.size()!=roster.size())||crew.size()<2)return "没找到完整的队伍，未派单。请让至少两名组员都在场。";
        if(pair && crew.size()!=2)return "‘你们两个’对应了多于两位成员，请说两人组的组名。未派单。";
        if(gathering){
            var resource=RESOURCE.matcher(gather.group(1));
            if(resource.matches()){
                String block=switch(resource.group(3)){
                    case "木头","木材","原木" -> "#minecraft:logs";
                    case "铁矿","铁矿石" -> "minecraft:iron_ore";
                    case "煤矿","煤矿石" -> "minecraft:coal_ore";
                    case "圆石" -> "minecraft:stone";
                    case "白桦原木" -> "minecraft:birch_log";
                    case "丛林原木" -> "minecraft:jungle_log";
                    default -> "minecraft:oak_log";
                };
                var args=new ArrayList<>(List.of("协作挖掘",block,String.valueOf(number(resource.group(1),resource.group(2)))));
                crew.forEach(m->args.add(m.getName().getString()));
                return MiningManager.startTogether(crew,args.toArray(String[]::new));
            }
            // A free-form request without a shared box cannot become a planned order: her model dispatches it through team_work.
            if(!TaskOutput.bound(crew.getFirst()))return null;
        }
        String goal=gathering?gather.group(1):order.group(1);var dest=Pattern.compile("[，,]?(?:放到|放进|放在|放)(.+?)(?:里|里面)?$").matcher(goal);
        if(dest.find()){
            String name=dest.group(1);var lead=crew.getFirst();
            if(!TaskOutput.bound(lead)||TaskOutput.destination(lead)==null)return "没有可用的绑定箱，未派单。";
            var box=((IEntityExtension)lead).getPersistentData().getCompound(TaskOutput.BOX);
            var level=lead.getServer().getAllLevels();boolean match=name.matches("(?:绑定的?|共用的?)?(?:成品箱|箱子)");
            String remembered=mem.getCompound("boxes").getString(box.getUUID("id").toString());
            if(!remembered.isEmpty())match|=name.equals(remembered)||name.equals(remembered+"的箱子");
            for(var l:level)if(!match && l.dimension().location().toString().equals(box.getString("dim")) && l.getBlockEntity(BlockPos.of(box.getLong("pos"))) instanceof BaseContainerBlockEntity chest && chest.hasCustomName()){
                String label=chest.getCustomName().getString();match=name.equals(label)||name.equals(label+"的箱子")||name.equals(label+"箱子");
            }
            if(!match)return "不能确认「"+name+"」就是绑定箱，未派单。若指当前的箱子，请说放成品箱。";
            goal=goal.substring(0,dest.start());
        }
        String[] clauses=goal.split("(?:以及|还有|[和及、，,])",-1);int picks=0,torches=0;boolean stock=crew.size()==2;
        for(String clause:clauses){var item=ITEM.matcher(clause);if(!item.matches()){stock=false;break;}int n=number(item.group(1),item.group(2));if(n<=0)return "没有听清数量，未派单。";if(item.group(3).equals("铁镐"))picks+=n;else torches+=n;}
        var args=new ArrayList<String>();args.add("协作备货");crew.forEach(m->args.add(m.getName().getString()));
        var next=new CompoundTag();String result;
        if(stock){
            if(picks>16||torches>256)return "一单最多16把铁镐、256支火把，未派单。";
            args.add(""+picks);args.add(""+torches);var worker=crew.getLast();
            if(MiningSupplies.active(worker))return "工匠已经有一张单了；要改数量请说改成多少。";
            result=TeamSupplies.start(crew,args.toArray(String[]::new));
            var active=((IEntityExtension)worker).getPersistentData().getCompound(MiningSupplies.KEY);
            if(!active.hasUUID("orderId"))return result;
            next.putUUID("worker",worker.getUUID());next.putString("id",active.getUUID("orderId").toString());
        }else{
            var lead=crew.getFirst();if(TeamOrder.active(lead))return "已有协作单，未重复派单。";
            args.add(String.join("，",clauses));result=TeamOrder.start(p,crew,args.toArray(String[]::new));
            String id=TeamOrder.voiceId(lead);if(id.isEmpty())return result;
            next.putUUID("worker",lead.getUUID());next.putBoolean("planned",true);next.putString("id",id);
        }
        jobs.put(group,next);mem.put("jobs",jobs);return result;
    }

    private record Question(EntityMaid maid,String kind){}
    private static String permission(ServerPlayer p,List<EntityMaid> owned,String text){
        var reply=Pattern.compile("(?:([^，,、]+?)[，,、]?)??(不可以|不同意|不行|拒绝|木板留着|可以|同意|好的)(?:用)?(燃料|补粮|补工具|召唤|耕地)?(?:[，,]?先做能做的)?").matcher(text);
        if(!reply.matches())return null;
        boolean allow=Set.of("可以","同意","好的").contains(reply.group(2));
        String kind=reply.group(2).equals("木板留着")?"燃料":reply.group(3);
        var questions=new ArrayList<Question>();
        for(var m:owned){
            if(SmeltManager.askingFuel(m))questions.add(new Question(m,"燃料"));
            String supply = FoodVisit.pendingKind(m);
            if(supply != null)questions.add(new Question(m,supply));
            if(MaidSummon.awaiting(p,m))questions.add(new Question(m,"召唤"));
            if(FarmPlots.awaiting(p,m))questions.add(new Question(m,"耕地"));
        }
        var hits=questions.stream().filter(q->(kind==null||q.kind.equals(kind))&&(reply.group(1)==null||q.maid.getName().getString().contains(reply.group(1)))).toList();
        if(hits.isEmpty())return kind==null && questions.isEmpty()?null:"没有匹配的待答许可。";
        if(hits.size()>1)return "请说清要答哪一件："+String.join("，",hits.stream().map(q->q.maid.getName().getString()+"，"+(allow?"同意":"拒绝")+q.kind).toList());
        var q=hits.getFirst();var m=q.maid;
        switch(q.kind){
            case "燃料" -> {if(!SmeltManager.fuelReply(p,m,allow))return "燃料请求已失效。";}
            case "补粮","补工具" -> {FoodVisit.handle(p,(allow?"同意":"拒绝")+q.kind+" "+m.getUUID());return "";}
            case "召唤" -> {if(allow)MaidSummon.confirm(p);else MaidSummon.cancel(p);return "";}
            case "耕地" -> {FarmPlots.reply(p,allow?"同意耕地":"取消耕地");return "";}
        }
        return "已"+(allow?"同意":"拒绝")+m.getName().getString()+"的"+q.kind+"请求。";
    }
}
