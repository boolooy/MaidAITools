package com.miao.maidtools;

import com.github.tartaricacid.touhoulittlemaid.ai.manager.entity.LLMCallback;
import com.github.tartaricacid.touhoulittlemaid.ai.manager.response.ResponseChat;
import com.github.tartaricacid.touhoulittlemaid.ai.service.llm.LLMClient;
import com.github.tartaricacid.touhoulittlemaid.ai.service.llm.LLMMessage;
import com.github.tartaricacid.touhoulittlemaid.ai.service.llm.openai.response.Message;
import com.github.tartaricacid.touhoulittlemaid.config.subconfig.AIConfig;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.init.InitDataAttachment;
import java.net.http.HttpRequest;
import java.util.*;
import java.util.function.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.attachment.IAttachmentHolder;

/** One short-lived, tool-free decision per owner. All world access stays on the server thread. */
final class LifeDirector {
    private record Pending(EntityMaid maid,ServerPlayer player,int deadline,boolean review,BooleanSupplier valid,Consumer<String> deliver){}
    private static final Map<UUID,Pending> pending=new HashMap<>();
    static void reset(){pending.clear();HouseholdBudget.reset();}
    static void cancel(EntityMaid m){pending.values().removeIf(x->x.maid==m);}
    static boolean waiting(EntityMaid m){var x=pending.get(m.getOwnerUUID());return x!=null && !x.review && x.maid==m;}
    static void fallback(EntityMaid m){var x=pending.get(m.getOwnerUUID());if(x!=null && x.maid==m)finish(x,null);}
    static void tick(MinecraftServer server){
        if(pending.isEmpty())return;
        for(var x:List.copyOf(pending.values()))if(server.getTickCount()>=x.deadline)finish(x,null);
    }
    private static void finish(Pending x,String text){
        var p=x.player;var m=x.maid;
        if(!pending.remove(p.getUUID(),x))return;
        try{
            if(p.server.getPlayerList().getPlayer(p.getUUID())!=p || !p.isAlive() || p.isSpectator() || m.isRemoved() || !m.isAlive()
                    || !m.isOwnedBy(p) || m.level()!=p.level() || !MaidConfig.LIFE_AI.get() || !x.valid.getAsBoolean())return;
            if(!x.review && (LifeJournal.silent(m) || m.distanceToSqr(p)>1024 || m.isSleeping() || m.hurtTime>0
                    || m.getTarget()!=null || m.isUsingItem() || m.isOnFire() || m.isInLava() || MaidActionManager.inConversation(m)
                    || MaidCompanions.talking(m) || !m.getChatBubbleManager().getChatBubbleDataCollection().isEmpty()))return;
            x.deliver.accept(p.server.getTickCount()>=x.deadline?null:text);
        }catch(RuntimeException ex){MaidAiToolsMod.LOGGER.debug("Life decision discarded",ex);}
    }
    static String persona(EntityMaid m,String scene){
        var manager=m.getAiChatManager();
        String role=manager.getSetting().map(s->s.getSetting(m,manager.getChatLanguage())).orElse(m.getName().getString());
        return role.substring(0,Math.min(600,role.length()))+"。"+LifeJournal.profile(m,scene);
    }
    static boolean reflect(ServerPlayer p,EntityMaid m,String facts,String mood,Consumer<String> done){
        return submit(p,m,true,()->true,()->"以这位女仆的视角回顾已经结束的一天。"+persona(m,"日记")
                +"当天统计："+facts+"。当天记录的心情："+mood+"。从当天统计选一项最难忘的事件。只输出事件名|感受，"
                +"事件名用乘号前的原文，不含次数。感受只选："+String.join("、",LifeGrowth.FEELINGS),done);
    }
    private static boolean submit(ServerPlayer p,EntityMaid m,boolean review,BooleanSupplier valid,Supplier<String> prompt,Consumer<String> done){
        var server=p.server;int now=server.getTickCount();
        if(!MaidConfig.LIFE_AI.get() || !AIConfig.LLM_ENABLED.get() || pending.containsKey(p.getUUID()) || !HouseholdBudget.of(p).ready(now)
                || !m.isOwnedBy(p) || p.level()!=m.level() || !review && m.distanceToSqr(p)>1024 || MaidActionManager.inConversation(m)
                || !m.getChatBubbleManager().getChatBubbleDataCollection().isEmpty())return false;
        try{
            var manager=m.getAiChatManager();var site=manager.getLLMSite();
            if(site==null || !site.enabled() || ((IAttachmentHolder)p).getData(InitDataAttachment.CHAT_TOKENS).get()>=AIConfig.MAX_TOKENS_PER_PLAYER.get())return false;
            var level=m.level();
            var x=new Pending(m,p,now+(review?240:100),review,()->m.level()==level && valid.getAsBoolean(),done);
            var cb=new LLMCallback(manager,List.of(LLMMessage.userChat(m,prompt.get())),true){
                void reply(String text){if(!server.isStopped())server.execute(()->finish(x,text));}
                @Override public void onSuccess(ResponseChat r){reply(r.getChatText());}
                @Override public void onFailure(HttpRequest req,Throwable error,int status){reply(null);}
                @Override public void onFunctionCall(Message msg,LLMClient client){reply(null);}
            };
            cb.needAddTools=false;pending.put(p.getUUID(),x);HouseholdBudget.of(p).sent(now,review?"反思":"生活");
            site.client().chat(cb);return true;
        }catch(RuntimeException ex){cancel(m);MaidAiToolsMod.LOGGER.debug("Life AI unavailable",ex);return false;}
    }
    static boolean ask(ServerPlayer p,EntityMaid m,String scene,String fact,String fallback,List<String> actions,
                       BooleanSupplier valid,Predicate<String> perform){
        if(LifeJournal.silent(m))return true;
        return submit(p,m,false,valid,()->"扮演女仆本人。角色与习惯仅是背景："+persona(m,scene)+"。眼前事实："+fact+"。"
                +"根据性格选择自然反应，习惯可以变化，避免照搬。不虚构经历、物品或任务，不发命令，不代主人说话。"
                +"只输出一行：动作|语气|中文台词。动作只选"+String.join("、",actions)+"；语气只选"+String.join("、",LifeChoices.TONES)
                +"。台词不超过32字，无名字前缀及旁白。若可选安静且想沉默，台词写-。主人希望少说时优先安静，希望多说时主动开口。",text->{
            var choice=LifeChoices.parse(text,actions);
            MaidAiToolsMod.LOGGER.debug("Life AI scene={} outcome={}",scene,choice==null?"fallback":choice.action());
            if(choice==null){
                HouseholdBudget.of(p).fallback();
                if(fallback.isEmpty()){perform.test(actions.get(1));return;}
                if(LifeEvents.bubble(m,fallback) && !scene.equals("轻抚"))LifeJournal.target(m,scene,"说话");return;
            }
            if(choice.line().isEmpty() || !LifeEvents.bubble(m,choice.line()))return;
            String action=choice.action();
            if(!action.equals("说话") && !perform.test(action))action="说话";
            LifeJournal.observed(m,scene,choice.tone(),action);
        });
    }
    static boolean ambient(ServerPlayer p,EntityMaid m,String scene,String fact,String fallback,BooleanSupplier valid,String... extra){
        boolean idle=MaidConfig.ENVIRONMENT_GESTURES.get() && MaidEnvironment.canGesture(m,p);
        var actions=new ArrayList<>(List.of("说话","安静"));
        if(idle){actions.addAll(List.of("点头","歪头"));actions.addAll(List.of(extra));}
        return ask(p,m,scene,fact+(idle?"。目前空闲":"。此刻只能说话或安静"),fallback,actions,
                ()->MaidConfig.ENVIRONMENT_REACTIONS.get() && !LifeVisits.active(m) && !PromiseRitualRunner.active(m) && valid.getAsBoolean(),
                action->MaidActionManager.chosen(m,p,action));
    }
}
