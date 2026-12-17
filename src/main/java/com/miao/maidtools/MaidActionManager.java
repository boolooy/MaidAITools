package com.miao.maidtools;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.ModList;

/** Server-side cosmetic channel. Task owners always win; no motion ever writes to the brain. */
public final class MaidActionManager {
    private enum Source { ENVIRONMENT, COMPANION, THINKING, RESPONSE, VISIT, PREVIEW }
    private record Active(EntityMaid maid,UUID owner,int until,Source source,MaidMotion motion,boolean ritual) {}
    private record Conversation(Object token,int since,UUID owner) {}
    private static final Map<EntityMaid,Conversation> waiting=new java.util.WeakHashMap<>();
    private static final Map<UUID,Active> active=new HashMap<>();
    private static final java.util.Set<String> MODELS=java.util.Set.of("geckolib:winefox","geckolib:winefox_new_year");

    private static boolean supported(EntityMaid m){
        return !m.isYsmModel() && MODELS.contains(m.getModelId()) && !ModList.get().isLoaded("moreanimation");
    }
    private static boolean eligible(EntityMaid m,ServerPlayer p,Source source){
        return eligible(m,p,source,false);
    }
    private static boolean eligible(EntityMaid m,ServerPlayer p,Source source,boolean ritual){
        return MaidConfig.BODY_MOTIONS.get() && (source!=Source.ENVIRONMENT || MaidConfig.ENVIRONMENT_REACTIONS.get() && MaidConfig.ENVIRONMENT_GESTURES.get())
                && (source==Source.PREVIEW || source==Source.ENVIRONMENT || source==Source.VISIT || MaidConfig.DIALOGUE_MOTIONS.get())
                && supported(m) && m.isOwnedBy(p)
                && (ritual ? MaidEnvironment.canGesture(m,p) : MaidEnvironment.canGesture(m,p) || source==Source.VISIT && LifeVisits.receiving(m,p))
                && !m.swinging;
    }
    static boolean chosen(EntityMaid m,ServerPlayer p,String label){
        for(var motion:MaidMotion.values())if(motion.label.equals(label))
            return start(m,p,motion,MaidExpression.forMotion(motion),Source.ENVIRONMENT);
        return false;
    }
    static String environment(EntityMaid m,ServerPlayer p,EnvironmentSense.Event e){
        MaidMotion motion=switch(e){
            case RAIN,STORM -> MaidMotion.SHELTER;
            case SNOW -> java.util.concurrent.ThreadLocalRandom.current().nextBoolean()?MaidMotion.FOLD:MaidMotion.CHILL;
            case CLEAR,DAWN -> MaidMotion.STRETCH;
            case SHORE -> MaidMotion.SHAKE;
            case WADE -> MaidMotion.TILT;
            case JUMP -> MaidMotion.HIPS;
            case NIGHT -> MaidMotion.YAWN;
            case WALK -> MaidMotion.WIPE;
            case SWIM -> null;
        };
        if(motion!=null && !available(m,motion)) motion=e==EnvironmentSense.Event.WALK?MaidMotion.NOD:MaidMotion.TILT;
        return motion!=null && start(m,p,motion,e==EnvironmentSense.Event.STORM?MaidExpression.SURPRISE:MaidExpression.forMotion(motion),Source.ENVIRONMENT)?motion.label:"说话";
    }
    private static boolean available(EntityMaid m,MaidMotion motion){
        if(motion==null) return true;
        boolean rightMain=m.getMainArm()==net.minecraft.world.entity.HumanoidArm.RIGHT;
        boolean main=m.getMainHandItem().isEmpty(),off=m.getOffhandItem().isEmpty();
        return motion.handsFree(rightMain?main:off,rightMain?off:main);
    }
    private static boolean start(EntityMaid m,ServerPlayer p,MaidMotion motion,MaidExpression face,Source source){
        return start(m,p,motion,face,source,null);
    }
    private static boolean start(EntityMaid m,ServerPlayer p,MaidMotion motion,MaidExpression face,Source source,net.minecraft.world.entity.LivingEntity partner){
        return start(m,p,motion,face,source,partner,false);
    }
    private static boolean start(EntityMaid m,ServerPlayer p,MaidMotion motion,MaidExpression face,Source source,net.minecraft.world.entity.LivingEntity partner,boolean ritual){
        var old=active.get(m.getUUID());
        if(old!=null && old.source.ordinal()>source.ordinal() || !eligible(m,p,source,ritual) || !available(m,motion)) return false;
        if(!MaidConfig.FACE_EXPRESSIONS.get())face=null;
        if(motion==null && face==null)return false;
        try {
            MotionSignal.send(m,motion,face,partner!=null?partner:source==Source.VISIT?LifeVisits.partner(m):null);
            active.put(m.getUUID(),new Active(m,p.getUUID(),m.tickCount+(motion==null?54:motion.ticks),source,motion,ritual));
            MaidAiToolsMod.LOGGER.debug("motion start maid={} action={} face={} source={}",m.getUUID(),motion,face,source);
            return true;
        } catch(RuntimeException ex){MaidAiToolsMod.LOGGER.warn("motion send failed",ex);return false;}
    }
    static boolean visit(EntityMaid m,ServerPlayer p,MaidMotion motion,MaidExpression face){
        return start(m,p,motion,face,Source.VISIT);
    }
    /** Minimal T-M1-12 entry: ritual beats use VISIT priority and bind the partner to the owner. */
    static boolean ritual(EntityMaid m,ServerPlayer p,MaidMotion motion,MaidExpression face){
        if(m==null || p==null) return false;
        return start(m,p,motion,face,Source.VISIT,p,true);
    }
    static void endVisit(EntityMaid m){
        var a=active.get(m.getUUID());if(a!=null && a.source==Source.VISIT)cancel(m.getUUID());
    }
    static boolean visitBlocked(EntityMaid m){
        var a=active.get(m.getUUID());return waiting.containsKey(m) || a!=null && a.source==Source.PREVIEW;
    }
    static void cancel(UUID id){
        var a=active.remove(id);
        if(a!=null && !a.maid.isRemoved()) try {MotionSignal.send(a.maid,null,null,null);}
        catch(RuntimeException ex){MaidAiToolsMod.LOGGER.warn("motion cancel failed",ex);}
    }
    static void tick(MinecraftServer server){
        if(!waiting.isEmpty()) for(var m:java.util.List.copyOf(waiting.keySet())) {
            var c=waiting.get(m);
            if(c==null)continue;
            int age=m.tickCount-c.since;
            if(age>1200 || m.isRemoved() || !c.owner.equals(m.getOwnerUUID()) || BusyRegistry.isBusy(m.getUUID())) {
                waiting.remove(m);continue;
            }
            if(age==20) react(m,MaidMotion.THINK,MaidExpression.PUZZLED,Source.THINKING);
        }
        if(active.isEmpty())return;
        for(var id:java.util.List.copyOf(active.keySet())) {
            var a=active.get(id);var m=a.maid;
            if(m.isRemoved() || m.tickCount>=a.until){
                active.remove(id);
                if(!m.isRemoved() && a.motion!=null && a.owner.equals(m.getOwnerUUID())){
                    String key="动作:"+a.motion.label;
                    PersonalTaste.learn(m,key,a.motion.label,m.getHunger()<15?-45:30,"完成动作");
                    if(a.motion==MaidMotion.STRETCH && a.source==Source.ENVIRONMENT)LifeJournal.episode(m,"舒展休息");
                }
                continue;
            }
            var p=server.getPlayerList().getPlayer(a.owner);
            try {
                if(p==null || !eligible(m,p,a.source,a.ritual) || !available(m,a.motion)) cancel(id);
            } catch(RuntimeException ex) {
                cancel(id);
                MaidAiToolsMod.LOGGER.warn("motion interrupted maid={}",id,ex);
            }
        }
    }
    static void reset(){active.clear();waiting.clear();}
    private static void react(EntityMaid m,MaidMotion motion,MaidExpression face,Source source){
        try {
            if(m.getOwner() instanceof ServerPlayer p && !m.isRemoved()) {
                if(motion==MaidMotion.WAVE && !available(m,motion) || motion==MaidMotion.BOW && (!m.getMainHandItem().isEmpty() || !m.getOffhandItem().isEmpty())) motion=MaidMotion.NOD;
                start(m,p,available(m,motion)?motion:MaidMotion.TILT,face,source);
            }
        } catch(RuntimeException ex){MaidAiToolsMod.LOGGER.debug("Dialogue gesture skipped",ex);}
    }
    static boolean inConversation(EntityMaid m){
        var a=active.get(m.getUUID());return waiting.containsKey(m) || a!=null && a.source!=Source.COMPANION && a.source!=Source.VISIT;
    }
    static boolean performing(EntityMaid m){return waiting.containsKey(m) || active.containsKey(m.getUUID());}
    static void companion(EntityMaid m,boolean worried){
        react(m,worried?MaidMotion.TILT:MaidMotion.NOD,worried?MaidExpression.WORRIED:MaidExpression.SMILE,Source.COMPANION);
    }
    public static void conversation(EntityMaid m,Object token,boolean begin,String text){
        if(m==null || m.level().isClientSide())return;
        var server=m.getServer();
        if(server==null || server.isStopped()) return;
        server.execute(()->{
            if(m.isRemoved() || m.getOwnerUUID()==null) return;
              if(begin){
                LifeDirector.cancel(m);
                if(!BusyRegistry.isBusy(m.getUUID()))
                    waiting.put(m,new Conversation(token,m.tickCount,m.getOwnerUUID()));
                return;
            }
            var c=waiting.get(m);
            if(c==null || c.token!=token)return;
            waiting.remove(m);
            var a=active.get(m.getUUID());
            if(a!=null && a.source==Source.THINKING)cancel(m.getUUID());
            if(!c.owner.equals(m.getOwnerUUID()) || m.tickCount-c.since>1200)return;
            MaidCompanions.mood(m,text);
            LifeJournal.expression(m,"普通对话",text);
            var cue=MaidExpression.reply(text);
            if(cue!=null) react(m,cue.motion(),cue.face(),Source.RESPONSE);
        });
    }
    static void clarify(EntityMaid m){
        react(m,MaidMotion.TILT,MaidExpression.PUZZLED,Source.RESPONSE);
    }
    static boolean gestureRequest(ServerPlayer p,EntityMaid m,String raw){
        var cue=MaidExpression.request(raw);
        if(cue==null || !m.isOwnedBy(p) || !m.isAlive() || !p.isAlive() || p.isSpectator())return false;
        String reason=null;
        if(!MaidConfig.BODY_MOTIONS.get() || !MaidConfig.DIALOGUE_MOTIONS.get()
                || cue.motion()==null && !MaidConfig.FACE_EXPRESSIONS.get()) reason="相应的动作或表情开关已关闭。";
        else if(!supported(m))reason="当前模型或动画组合不支持这个动作。";
        else if(m.level()!=p.level() || m.distanceToSqr(p)>=144)reason="请靠近我再看吧。";
        else if(m.isUsingItem())reason="我正在使用物品，等我用完再试吧。";
        else if(!prepareHands(m,cue.motion()))reason=handReason(cue.motion());
        else if(!start(m,p,cue.motion(),cue.face(),Source.PREVIEW)) reason="我现在不方便做这个动作，等我空闲时再试吧。";
        if(reason!=null)p.sendSystemMessage(net.minecraft.network.chat.Component.literal("["+m.getName().getString()+"] "+reason));
        return true;
    }
    static void result(EntityMaid m,boolean success){
        MaidCompanions.outcome(m,success);
        waiting.remove(m);
        react(m,success?MaidMotion.NOD:MaidMotion.NO,success?MaidExpression.PROUD:MaidExpression.WORRIED,Source.RESPONSE);
    }
    private static boolean prepareHands(EntityMaid m,MaidMotion motion){
        if(available(m,motion))return true;
        MaidHealing.autoStow(m);return available(m,motion);
    }
    private static String handReason(MaidMotion motion){
        return "该动作需要空出"+(motion.handsFree(true,false)?"右手":"双手")+"。请检查背包空间和任务，或用 ---动作 收起物品 女仆名。";
    }
    static String preview(ServerPlayer p,String body){
        String[] words=body.split("\\s+",3);
        boolean faceOnly=words[0].equals("表情");
        if(faceOnly && words.length<2)return "---表情 开心 [女仆全名]；可选："+String.join("、",MaidExpression.COMMANDS)+"。";
        if(words.length<2) return "---动作 挥手 [女仆全名]；可选："+String.join("、",MaidMotion.COMMANDS)+"。";
        var nearby=RemoteMaidChat.ownedMaids(p).stream().filter(m->m.level()==p.level() && m.distanceToSqr(p)<144).toList();
        var m=words.length==3?VoiceOrders.unique(nearby,words[2]):nearby.isEmpty()?null:nearby.getFirst();
        if(m==null) return "请靠近自己的女仆，重名时请指定唯一名字。";
        if(words[1].equals("停止")){cancel(m.getUUID());return "已清除本模组的动作和表情。";}
        if(!faceOnly && (words[1].equals("收起食物") || words[1].equals("收起物品")))return MaidHealing.stowHands(m,words[1].equals("收起食物"));
        if(!MaidConfig.BODY_MOTIONS.get())return "骨骼动作开关 bodyMotions 已关闭。";
        if(!supported(m))return "此模型或动画组合暂不启用骨骼叠加："+m.getModelId()+"。";
        if(faceOnly){
            if(!MaidConfig.FACE_EXPRESSIONS.get())return "表情开关 faceExpressions 已关闭。";
            for(var f:MaidExpression.values()) if(words[1].equals(f.label))
                return start(m,p,null,f,Source.PREVIEW)?"已发送表情："+f.label:"请在女仆空闲时再试。";
            return "未知表情，请输入 ---表情 查看列表。";
        }
        String label=words[1].equals("托腮思考")?"托腮":words[1];
        for(var motion:MaidMotion.values()) if(label.equals(motion.label)) {
            if(m.isUsingItem())return "正在使用物品，请等她用完再试。";
            if(!prepareHands(m,motion))return handReason(motion);
            return start(m,p,motion,MaidExpression.forMotion(motion),Source.PREVIEW)?"已向附近客户端发送 "+m.getName().getString()+" 的动作："+motion.label:
                    "女仆正在忙碌、互动或无法做动作，请空闲时再试。";
        }
        return "未知动作，输入 ---动作 查看列表。";
    }
}
