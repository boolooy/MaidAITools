package com.miao.maidtools;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import java.util.*;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.saveddata.SavedData;
import static com.miao.maidtools.PairProgress.Event;

/** Per-world companion facts, never mixed with TLM's owner favourability. */
final class CompanionBonds extends SavedData {
    private final CompoundTag owners;
    private CompanionBonds(CompoundTag owners){this.owners=owners;}
    private static CompanionBonds db(MinecraftServer server){
        return server.overworld().getDataStorage().computeIfAbsent(new Factory<>(
                ()->new CompanionBonds(new CompoundTag()),(tag,lookup)->new CompanionBonds(tag.getCompound("owners")),null),
                "maid_ai_tools_companion_bonds");
    }
    @Override public CompoundTag save(CompoundTag out,HolderLookup.Provider lookup){out.put("owners",owners.copy());return out;}

    static String stage(ServerPlayer owner,EntityMaid a,EntityMaid b){
        var pairs=db(owner.server).owners.getCompound(owner.getStringUUID());
        return PairProgress.stage(pairs.getCompound(PairProgress.key(a.getUUID(),b.getUUID())).getInt("points"));
    }
    static String summary(ServerPlayer owner,UUID a,UUID b){
        if(a.equals(b))return "";
        var pair=db(owner.server).owners.getCompound(owner.getStringUUID()).getCompound(PairProgress.key(a,b));
        if(pair.isEmpty())return "";
        return PairProgress.stage(pair.getInt("points"))+"，熟悉度"+pair.getInt("points")+"/100；共同挖掘达标"+pair.getLong("WORK")+"次，分食"+pair.getLong("MEAL")+"次，关心"+pair.getLong("CARE")+"次。我对她："+SocialLedger.describe(SocialLedger.view(pair,a,b),owner.level().getGameTime());
    }
    static CompoundTag view(ServerPlayer p,EntityMaid a,EntityMaid b){
        if(a==b || !a.isOwnedBy(p) || !b.isOwnedBy(p))return new CompoundTag();
        var pair=db(p.server).owners.getCompound(p.getStringUUID()).getCompound(PairProgress.key(a.getUUID(),b.getUUID()));
        return SocialLedger.view(pair,a.getUUID(),b.getUUID());
    }
    static void friction(EntityMaid a,EntityMaid b){
        if(a==b || a.getServer()==null || a.getOwnerUUID()==null || !a.getOwnerUUID().equals(b.getOwnerUUID()) || !MaidConfig.COMPANIONS.get())return;
        var db=db(a.getServer());String owner=a.getOwnerUUID().toString();var pairs=db.owners.getCompound(owner);
        UUID left=a.getUUID(),right=b.getUUID();String key=PairProgress.key(left,right);var pair=pairs.getCompound(key);
        pair.putUUID("a",left);pair.putUUID("b",right);
        long now=a.level().getGameTime();var before=SocialLedger.view(pair,left,right).copy();
        SocialLedger.friction(pair,left,right,now);
        pairs.put(key,pair);db.owners.put(owner,pairs);db.setDirty();
        logDirection(a.getServer(),left,name(a.getServer(),right),before,SocialLedger.view(pair,left,right),"被对方直接伤到",now,true);
    }
    static void record(ServerPlayer owner,EntityMaid a,EntityMaid b,Event event){
        if(!a.isOwnedBy(owner)||!b.isOwnedBy(owner))return;
        db(owner.server).add(owner.server,owner.getUUID(),a.getUUID(),b.getUUID(),event);
    }
    private void add(MinecraftServer server,UUID owner,UUID a,UUID b,Event event){
        if(a.equals(b))return;
        var pairs=owners.getCompound(owner.toString());String key=PairProgress.key(a,b);
        var pair=pairs.getCompound(key);
        pair.putUUID("a",a);pair.putUUID("b",b);
        long now=server.overworld().getGameTime();
        var beforeA=SocialLedger.view(pair,a,b).copy();var beforeB=SocialLedger.view(pair,b,a).copy();
        SocialLedger.apply(pair,a,b,event,now);
        String next="next_"+event.name();int score=pair.getInt("points");
        int gain=PairProgress.gain(event,score,now,pair.getLong(next));
        if(gain>0){pair.putInt("points",score+gain);pair.putLong(next,now+1200);}
        pair.putLong(event.name(),pair.getLong(event.name())+1L);
        pair.putString("last",event.label);
        if(event==Event.MEAL)pair.putUUID("donor",a);
        pairs.put(key,pair);owners.put(owner.toString(),pairs);setDirty();
        String reasonA=switch(event){case MEAL->"送出食物";case CARE->"关心对方";default->event.label;};
        String reasonB=switch(event){case MEAL->"收到食物";case CARE->"得到关心";default->event.label;};
        logDirection(server,a,name(server,b),beforeA,SocialLedger.view(pair,a,b),reasonA,now,false);
        logDirection(server,b,name(server,a),beforeB,SocialLedger.view(pair,b,a),reasonB,now,false);
    }
    private static String name(MinecraftServer server,UUID id){
        var live=MaidRegistry.liveEntity(server,id);if(live!=null)return live.getName().getString();
        var info=MaidRegistry.get(id);return info==null?"同伴":info.name();
    }
    private static void logDirection(MinecraftServer server,UUID maid,String peerName,CompoundTag before,CompoundTag after,String reason,long now,boolean forceBad){
        if(server==null)return;
        var live=MaidRegistry.liveEntity(server,maid);if(live==null)return;
        var book=LifeJournal.root(live,true);if(book==null)return;
        String diff=SocialLedger.diff(before,after);if(diff.isEmpty())return;
        GrowthChanges.record(book,now,"同伴","对"+peerName,diff,reason,forceBad || SocialLedger.negative(before,after)?"bad":"good");
    }
    /** One companion's view of every recorded pair, including both directions, for the growth handbook. */
    static List<CompoundTag> related(MinecraftServer server,UUID owner,UUID maid,Map<UUID,String> names){
        var out=new ArrayList<CompoundTag>();
        if(server==null)return out;
        var pairs=db(server).owners.getCompound(owner.toString());
        for(var key:pairs.getAllKeys()){
            var pair=pairs.getCompound(key);
            if(!pair.hasUUID("a")||!pair.hasUUID("b"))continue;
            UUID a=pair.getUUID("a"),b=pair.getUUID("b");
            if(!a.equals(maid)&&!b.equals(maid))continue;
            UUID peer=a.equals(maid)?b:a;
            var v=new CompoundTag();
            v.putUUID("peer",peer);v.putString("peerName",names.getOrDefault(peer,name(server,peer)));
            v.putInt("points",pair.getInt("points"));
            v.putString("stage",PairProgress.stage(pair.getInt("points")));
            v.putLong("CHAT",pair.getLong("CHAT"));v.putLong("CARE",pair.getLong("CARE"));
            v.putLong("MEAL",pair.getLong("MEAL"));v.putLong("WORK",pair.getLong("WORK"));
            v.put("self",SocialLedger.view(pair,maid,peer).copy());v.put("other",SocialLedger.view(pair,peer,maid).copy());
            out.add(v);
        }
        out.sort(Comparator.comparingInt((CompoundTag t)->t.getInt("points")).reversed());
        return out;
    }
    static void worked(MinecraftServer server,UUID owner,Map<UUID,Integer> contributions){
        if(server==null || owner==null || contributions.size()<2)return;
        var workers=PairProgress.contributors(contributions);
        var data=db(server);
        for(int i=0;i<workers.size();i++)for(int j=0;j<i;j++)data.add(server,owner,workers.get(i),workers.get(j),Event.WORK);
    }
    static String report(ServerPlayer p,String filter){
        var pairs=db(p.server).owners.getCompound(p.getStringUUID());
        var names=new HashMap<UUID,String>();
        for(var info:MaidRegistry.ofOwner(p.server,p.getUUID()))names.put(info.id(),info.name());
        var lines=new ArrayList<String>();
        for(var key:pairs.getAllKeys()){
            var entry=pairs.getCompound(key);
            if(!entry.hasUUID("a")||!entry.hasUUID("b"))continue;
            String a=names.get(entry.getUUID("a")),b=names.get(entry.getUUID("b"));
            if(a==null || b==null || !a.contains(filter)&&!b.contains(filter))continue;
            int points=entry.getInt("points");
            String food=entry.hasUUID("donor")?"；最近分食："+names.getOrDefault(entry.getUUID("donor"),"同伴")+"送出":"";
            lines.add(a+" × "+b+"："+PairProgress.stage(points)+" "+points+"/100\n闲聊 "+entry.getLong("CHAT")
                    +"，关心 "+entry.getLong("CARE")+"，分食 "+entry.getLong("MEAL")+"，共同挖掘达标 "+entry.getLong("WORK")+food
                    +"\n"+a+" → "+b+"："+SocialLedger.describe(SocialLedger.view(entry,entry.getUUID("a"),entry.getUUID("b")),p.level().getGameTime())
                    +"\n"+b+" → "+a+"："+SocialLedger.describe(SocialLedger.view(entry,entry.getUUID("b"),entry.getUUID("a")),p.level().getGameTime()));
        }
        if(lines.isEmpty())return "还没有匹配的同伴关系记录。两人聊完一次就会留下记录。";
        Collections.sort(lines);
        return String.join("\n",lines.subList(0,Math.min(8,lines.size())))+(lines.size()>8?"\n请用 ---同伴 关系 女仆名 筛选。":"");
    }
}
