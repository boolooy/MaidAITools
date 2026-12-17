package com.miao.maidtools;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.LivingEntity;
import java.util.*;
import static com.miao.maidtools.IntentScores.Intent;

/** One decision slot per nearby household. Visits, conversations and task guards own execution. */
final class IdleMind {
    private static final Map<ServerPlayer,Long> next=new WeakHashMap<>();
    private static final Map<EntityMaid,State> states=new WeakHashMap<>();
    private static final class State {
        UUID owner;int social=30,curiosity=35,company=20;long last,until;
        Intent previous;String reason="尚未决定";
    }
    static void reset(){next.clear();states.clear();}
    private static State state(EntityMaid m){
        var s=states.get(m);if(s==null || !Objects.equals(m.getOwnerUUID(),s.owner)){
            s=new State();s.owner=m.getOwnerUUID();states.put(m,s);
        }return s;
    }
    static String status(EntityMaid m){
        var s=state(m);var b=LifeJournal.root(m,false);
        String wish=b!=null && b.getLong("wishUntil")>m.level().getGameTime()?b.getString("wishText"):"暂无";
        String want=PersonalTaste.wish(m);
        return "上次选择："+s.reason+"。社交需求"+s.social+"，好奇需求"+s.curiosity+"，陪伴需求"+s.company+"。反思愿望："+wish+"。"+(want.isBlank()?"":want+"。");
    }
    private static boolean ready(ServerPlayer p,EntityMaid m){
        return p.isAlive() && !p.isSpectator() && m.isAlive() && !m.isRemoved() && m.isOwnedBy(p) && m.level()==p.level()
                && m.distanceToSqr(p)<144 && m.onGround() && !m.isInWaterOrBubble() && !m.isInLava() && m.getHunger()>=25
                && !LifeVisits.active(m) && !MaidActionManager.performing(m) && !MaidCompanions.talking(m)
                && MaidEnvironment.canGesture(m,p) && m.getChatBubbleManager().getChatBubbleDataCollection().isEmpty() && !PromiseRitualRunner.active(m);
    }
    static void tick(MinecraftServer server){
        if(server.getTickCount()%80!=0 || !MaidConfig.AUTONOMY.get() || !MaidConfig.ENVIRONMENT_REACTIONS.get())return;
        long now=server.overworld().getGameTime();
        for(var p:server.getPlayerList().getPlayers())try{
            if(!p.isAlive() || p.isSpectator() || now<next.getOrDefault(p,0L))continue;
            var all=new ArrayList<>(p.serverLevel().getEntitiesOfClass(EntityMaid.class,p.getBoundingBox().inflate(12),m->m.isOwnedBy(p)));
            Collections.shuffle(all,java.util.concurrent.ThreadLocalRandom.current());
            var list=all.stream().filter(m->!LifeDirector.waiting(m) && ready(p,m)).limit(12).toList();
            for(var m:list){
                var s=state(m);if(now<s.until)continue;
                if(s.last==0){s.last=now;s.until=now+160+m.getRandom().nextInt(320);continue;}
                int gain=(int)Math.clamp((now-s.last)/50,1L,32L);s.last=now;
                s.social=Math.min(100,s.social+gain);s.curiosity=Math.min(100,s.curiosity+gain);s.company=Math.min(100,s.company+gain);
                s.until=now+700+m.getRandom().nextInt(600);
                if(LifeJournal.silent(m)){s.reason="按主人偏好保持安静";continue;}
                HouseholdBudget.of(p).decision();decide(p,m,s,list,now);next.put(p,now+400);break;
            }
        }catch(RuntimeException e){MaidAiToolsMod.LOGGER.warn("idle decision skipped",e);}
    }
    private static void decide(ServerPlayer p,EntityMaid m,State s,List<EntityMaid> list,long now){
        var b=LifeJournal.root(m,false);if(b==null)b=new net.minecraft.nbt.CompoundTag();
        boolean gestures=MaidConfig.ENVIRONMENT_GESTURES.get();
        boolean visits=gestures && MaidConfig.LIFE_VISITS.get() && MaidConfig.BODY_MOTIONS.get();
        LivingEntity pet=visits && m.getMainHandItem().isEmpty() && !LifeJournal.quiet(m,"遇见宠物")?LifeEvents.animal(p,m,true):null;
        EntityMaid friend=null;int mutual=Integer.MIN_VALUE;
        if(MaidConfig.COMPANION_RANDOM.get() && MaidCompanions.socialAllowed(p))for(var other:list){
            if(other==m || other.distanceToSqr(m)>64 || !m.hasLineOfSight(other) || LifeJournal.silent(other))continue;
            int score=Math.min(SocialLedger.desire(CompanionBonds.view(p,m,other),now),SocialLedger.desire(CompanionBonds.view(p,other,m),now));
            if(score>mutual){mutual=score;friend=other;}
        }
        var partner=friend;
        boolean tired=b.getLong("until_疲惫")>now;
        String wish=b.getLong("wishUntil")>now?b.getString("wish"):"";
        var bond=b.getCompound("ownerBond");
        int company=Math.clamp(s.company+bond.getInt("亲近")/3+bond.getInt("信任")/4,0,100);
        var situation=new IntentScores.Situation(tired,b.getLong("until_开心")>now,pet!=null,
                visits && m.distanceToSqr(p)>6 && m.distanceToSqr(p)<49 && m.hasLineOfSight(p) && p.containerMenu==p.inventoryMenu,
                friend!=null,false,LifeJournal.note(m,"互动").equals("摇尾巴") || PersonalTaste.score(m,"动作:摇尾巴")>=18,mutual,s.social,s.curiosity,company,wish);
        var ranked=IntentScores.rank(b.getCompound("traits"),situation,s.previous,m.getRandom().nextInt(),k->PersonalTaste.score(m,k));
        Intent first=ranked.getFirst();
        if(first==Intent.STILL){s.previous=Intent.STILL;s.reason="安静休息";return;}
        if(first==Intent.CHAT && MaidCompanions.invite(p,m,partner,now)){
            s.previous=first;s.social=0;s.reason="主动邀请"+partner.getName().getString()+"聊天";return;
        }
        if(!gestures || !MaidConfig.BODY_MOTIONS.get())return;
        var options=new ArrayList<>(List.of("安静"));
        for(var intent:ranked.stream().limit(3).toList())switch(intent){
            case PET->options.add("轻抚");case GREET->options.add("迎接");case WAG->options.add("摇尾巴");
            case REST->options.add("伸懒腰");case OBSERVE->options.add("观察");default->{}
        }
        if(options.size()==1)return;
        var view=options.contains("观察")?Curiosity.find(m):null;
        String scene="空闲时，我最想"+options.get(1)+"。"+(pet!=null?"附近能看到主人的宠物。":"")
                +(view==null || !MaidConfig.MEMORY_CHAT.get()?"":view.fact())
                +(wish.isEmpty()?"":"此前愿望："+b.getString("wishText"))+"只表达意图，不声称已经完成。";
        java.util.function.Predicate<String> act=label->{
            if(!readyToAct(m,p,s) || state(m)!=s)return false;
            boolean started=switch(label){
                case "轻抚"->pet!=null && pet.isAlive() && LifeVisits.pet(p,pet) && m.distanceToSqr(pet)<49 && LifeVisits.begin(p,m,pet,LifeVisits.Kind.PAT,null);
                case "迎接"->p.containerMenu==p.inventoryMenu && m.distanceToSqr(p)<49 && LifeVisits.begin(p,m,p,LifeVisits.Kind.GREET,null);
                case "观察"->{if(view!=null)yield view.observe(m,p);m.getLookControl().setLookAt(p,25,20);yield MaidActionManager.chosen(m,p,"歪头");}
                default->MaidActionManager.chosen(m,p,label);
            };
            if(started){
                s.reason=label+(label.equals("观察") && view!=null?view.name():"")+"（"+(tired?"有些疲惫":wish.isEmpty()?"空闲选择":"有待实现的愿望")+"）";
                s.previous=switch(label){case "轻抚"->Intent.PET;case "迎接"->Intent.GREET;case "摇尾巴"->Intent.WAG;case "观察"->Intent.OBSERVE;default->Intent.REST;};
                if(s.previous==Intent.GREET)s.company=0;
                if(s.previous==Intent.PET || s.previous==Intent.OBSERVE)s.curiosity=0;
            }
            return started;
        };
        s.reason="安静观察";
        if(!LifeDirector.ask(p,m,"自主生活",scene,"",options,()->readyToAct(m,p,s) && ready(p,m) && (view==null || view.visible(m))
                && (pet==null || pet.isAlive() && pet.level()==m.level() && m.distanceToSqr(pet)<49 && m.hasLineOfSight(pet)),act)
                && act.test(options.get(1)))HouseholdBudget.of(p).local();
    }
    private static boolean readyToAct(EntityMaid m,ServerPlayer p,State s){
        return MaidConfig.AUTONOMY.get() && MaidConfig.ENVIRONMENT_REACTIONS.get() && MaidConfig.ENVIRONMENT_GESTURES.get()
                && m.isOwnedBy(p) && s.owner.equals(p.getUUID()) && !LifeJournal.silent(m) && !LifeVisits.active(m) && MaidEnvironment.canGesture(m,p);
    }
}
