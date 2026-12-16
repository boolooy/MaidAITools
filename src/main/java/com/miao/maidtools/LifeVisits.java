package com.miao.maidtools;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;

/** Short, preemptible visits. No home mode change, chunk tickets or inventory reservation. */
final class LifeVisits {
    enum Kind { PAT, COMFORT, CHECK, GIVE, SHARE, POINT, GREET, REUNION }
    private static final Map<UUID,LifeVisits> sessions=new HashMap<>();
    private final EntityMaid actor;
    private final LivingEntity target;
    private final UUID owner;
    private final Kind kind;
    private final Vec3 point;
    private final int deadline;
    private int retry,started=-1,failures;
    private boolean delivered;
    private Path path;
    private WalkTarget memory;
    private LifeVisits(ServerPlayer p,EntityMaid m,LivingEntity target,Kind kind,Vec3 point){
        actor=m;this.target=target;owner=p.getUUID();this.kind=kind;this.point=point;deadline=p.server.getTickCount()+200;
    }
    static boolean active(EntityMaid m){return sessions.containsKey(m.getUUID());}
    static LivingEntity partner(EntityMaid m){
        var s=sessions.get(m.getUUID());
        return s==null?null:s.actor==m?s.target:s.actor;
    }
    static boolean receiving(EntityMaid m,ServerPlayer p){
        var s=sessions.get(m.getUUID());
        return s!=null && s.kind==Kind.SHARE && s.target==m && !s.delivered && MaidCompanions.canReceive(p,m);
    }
    static void reset(){sessions.clear();}
    static String stop(ServerPlayer p){
        for(var s:sessions.values())if(s.owner.equals(p.getUUID())){s.end();return "已停止生活互动。";}
        return "没有正在进行的生活互动。";
    }
    static void cancel(UUID id){
        var s=sessions.get(id);
        if(s!=null)try{s.end();}catch(RuntimeException ex){MaidAiToolsMod.LOGGER.warn("visit cleanup failed",ex);}
    }
    private void release(){
        if(path!=null && actor.getNavigation().getPath()==path)actor.getNavigation().stop();
        if(memory!=null && actor.getBrain().getMemory(MemoryModuleType.WALK_TARGET).orElse(null)==memory)
            actor.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
        path=null;memory=null;
    }
    private void end(){
        LifeDirector.cancel(actor);
        sessions.remove(actor.getUUID(),this);sessions.remove(target.getUUID(),this);
        if(!actor.isRemoved()){release();MaidActionManager.endVisit(actor);}
        if(target instanceof EntityMaid b && !b.isRemoved())MaidActionManager.endVisit(b);
    }
    static boolean pet(ServerPlayer p,LivingEntity e){return !(e instanceof EntityMaid) && e instanceof OwnableEntity o && p.getUUID().equals(o.getOwnerUUID());}
    static boolean friendly(ServerPlayer p,LivingEntity e){
        if(e instanceof EntityMaid b)return b.isOwnedBy(p);
        if(!(e instanceof Mob mob) || mob.getTarget()!=null || e instanceof net.minecraft.world.entity.monster.Enemy
                || e instanceof NeutralMob n && n.isAngry())return false;
        if(e instanceof OwnableEntity o && o.getOwnerUUID()!=null)return pet(p,e);
        return e instanceof Animal && !(e instanceof NeutralMob);
    }
    private static boolean ready(ServerPlayer p,EntityMaid m){
        return m.isOwnedBy(p) && !m.isRemoved() && m.canBrainMoving() && m.getHunger()>=25 && !m.isInWaterOrBubble() && !m.isInLava()
                && !MaidCompanions.talking(m) && !MaidActionManager.visitBlocked(m) && MaidEnvironment.canGesture(m,p);
    }
    private boolean valid(ServerPlayer p){
        if(!MaidConfig.LIFE_VISITS.get() || p==null || !p.isAlive() || p.isSpectator() || !target.isAlive() || target.isRemoved()
                || target.level()!=actor.level() || target.distanceToSqr(actor)>144 || target.isOnFire() || target.isPassenger())return false;
        if(delivered && kind==Kind.SHARE)return actor.isAlive() && actor.isOwnedBy(p) && MaidCompanions.foodAllowed(p)
                && actor.hurtTime==0 && actor.getTarget()==null && actor.level()==p.level() && !BusyRegistry.isBusy(actor.getUUID())
                && target instanceof EntityMaid b && b.isOwnedBy(p) && !BusyRegistry.isBusy(b.getUUID());
        if(!ready(p,actor))return false;
        if(kind==Kind.PAT && (!friendly(p,target) || target.hurtTime>0 || target.isInWaterOrBubble()))return false;
        if(target instanceof EntityMaid b){
            if(kind==Kind.SHARE)return MaidCompanions.foodAllowed(p) && MaidCompanions.canReceive(p,b);
            if(kind==Kind.COMFORT && !MaidCompanions.socialAllowed(p))return false;
            if(!ready(p,b))return false;
        }
        return true;
    }
    static boolean begin(ServerPlayer p,EntityMaid m,LivingEntity target,Kind kind,Vec3 point){
        if(m==target || target.level()!=m.level() || sessions.containsKey(m.getUUID()) || sessions.containsKey(target.getUUID()) || !m.onGround()
                || sessions.values().stream().anyMatch(s->s.owner.equals(p.getUUID())))return false;
        var s=new LifeVisits(p,m,target,kind,point);
        if(!s.valid(p) || !m.hasLineOfSight(target))return false;
        LifeDirector.cancel(m);
        sessions.put(m.getUUID(),s);sessions.put(target.getUUID(),s);
        MaidAiToolsMod.LOGGER.debug("visit start maid={} kind={} target={}",m.getUUID(),kind,target.getUUID());
        return true;
    }
    static boolean share(ServerPlayer p,EntityMaid a,EntityMaid b){
        return !active(b) && MaidHealing.canShare(a,b) && begin(p,a,b,Kind.SHARE,null);
    }
    static void tick(MinecraftServer server){
        if(sessions.isEmpty())return;
        for(var s:new HashSet<>(sessions.values())) {
            try {
                var p=server.getPlayerList().getPlayer(s.owner);
                if(!s.valid(p) || !s.advance(p))s.end();
            }catch(RuntimeException ex){s.end();MaidAiToolsMod.LOGGER.warn("visit cancelled",ex);}
        }
    }
    private boolean close(Vec3 feet){
        if(kind==Kind.POINT)return true;
        Vec3 diff=feet.subtract(target.position());
        if(Math.abs(diff.y)>1.2)return false;
        if(target instanceof ServerPlayer){
            var dir=Vec3.directionFromRotation(0,target.getYRot());
            return LifeSense.front(diff.x,diff.z,dir.x,dir.z) && (kind!=Kind.GIVE || diff.horizontalDistance()<=1.24);
        }
        double gap=diff.horizontalDistance()-target.getBbWidth()*.5;
        return gap<=(kind==Kind.SHARE?.91:.62);
    }
    private void speak(ServerPlayer p,String scene,String fact,String fallback){
        if(!LifeDirector.ask(p,actor,scene,fact,fallback,List.of("说话"),
                ()->sessions.get(actor.getUUID())==this && target.isAlive() && actor.hasLineOfSight(target) && close(actor.position()),a->false))
            LifeEvents.bubble(actor,fallback);
    }
    private boolean advance(ServerPlayer p){
        int now=actor.tickCount;
        if(p.server.getTickCount()>=deadline || failures>=3){LifeEvents.bubble(actor,"这边不好靠近，先停一下。");return false;}
        Vec3 aim=point!=null?point:target.getEyePosition();
        actor.getLookControl().setLookAt(aim.x,aim.y,aim.z,40,30);
        if(!close(actor.position()) || !actor.hasLineOfSight(target)) {
            if(started>=0){
                if(kind==Kind.GIVE && !delivered)LifeEvents.bubble(actor,"刚才没递到，口粮还在我这里。");
                return false;
            }
            if(now<retry)return true;
            retry=now+12;
            var goals=new HashSet<BlockPos>();var center=target.blockPosition();var level=(ServerLevel)actor.level();
            for(var pos:BlockPos.betweenClosed(center.offset(-3,-1,-3),center.offset(3,1,3))) {
                Vec3 at=Vec3.atBottomCenterOf(pos);
                if(!WaterRoute.dry(level,pos) || actor.isHomeModeEnable() && !actor.isWithinRestriction(pos))continue;
                // Exact contact is often between grid centres. Allow an adjacent staging tile.
                if(!close(at)) {
                    Vec3 diff=at.subtract(target.position());
                    if(target instanceof ServerPlayer){
                        var dir=Vec3.directionFromRotation(0,target.getYRot());
                        if(!LifeSense.front(diff.x,diff.z,dir.x,dir.z) || Math.abs(diff.y)>.6)continue;
                    }else if(diff.length()>1.65+target.getBbWidth()*.5)continue;
                }
                var box=actor.getBoundingBox().move(at.subtract(actor.position()));
                if(!box.intersects(target.getBoundingBox()) && level.noCollision(actor,box))goals.add(pos.immutable());
            }
            var delta=actor.position().subtract(target.position());
            var look=Vec3.directionFromRotation(0,target.getYRot());
            if((!(target instanceof ServerPlayer) || LifeSense.front(delta.x,delta.z,look.x,look.z))
                    && actor.distanceToSqr(target)<5.6 && actor.hasLineOfSight(target)
                    && Math.abs(actor.getY()-target.getY())<.5) {
                var step=target.position().subtract(actor.position()).multiply(1,0,1).normalize().scale(.16);
                var at=actor.position().add(step);
                var box=actor.getBoundingBox().move(step);
                if(WaterRoute.dry(level,BlockPos.containing(at)) && (!actor.isHomeModeEnable() || actor.isWithinRestriction(BlockPos.containing(at)))
                        && !box.intersects(target.getBoundingBox()) && level.noCollision(actor,box)) {
                    release();actor.getMoveControl().setWantedPosition(at.x,at.y,at.z,.55);retry=now+3;return true;
                }
            }
            var route=WaterRoute.landPath(actor,goals);
            if(route==null || !actor.getNavigation().moveTo(route,1.05)){failures++;return true;}
            path=actor.getNavigation().getPath();memory=new WalkTarget(route.getTarget(),1.05f,0);
            actor.getBrain().setMemory(MemoryModuleType.WALK_TARGET,memory);return true;
        }
        release();
        float yaw=(float)Math.toDegrees(Math.atan2(actor.getZ()-aim.z,actor.getX()-aim.x))+90;
        actor.setYRot(net.minecraft.util.Mth.approachDegrees(actor.getYRot(),yaw,18));
        actor.setYBodyRot(actor.getYRot());
        if(started<0){
            if(Math.abs(net.minecraft.util.Mth.wrapDegrees(actor.yBodyRot-yaw))>30 || !actor.onGround())return true;
            started=now;
            var motion=switch(kind){
                case PAT,COMFORT -> target.getEyeY()<actor.getEyeY()-.22?MaidMotion.STROKE:MaidMotion.PAT;
                case CHECK -> MaidMotion.TILT;
                case POINT -> MaidMotion.POINT;
                case SHARE -> MaidMotion.OFFER;
                case GIVE -> MaidMotion.PRESENT;
                case GREET,REUNION -> MaidMotion.BECKON;
            };
            boolean shown=MaidActionManager.visit(actor,p,motion,kind==Kind.CHECK?MaidExpression.WORRIED:MaidExpression.forMotion(motion));
            if((kind==Kind.PAT || kind==Kind.POINT) && !shown){LifeEvents.bubble(actor,"现在不方便伸手，请检查手里物品和动作设置。");return false;}
            if(kind==Kind.PAT){
                boolean familiar=pet(p,target) && LifeJournal.remembers(actor,target);
                speak(p,"轻抚",target instanceof EntityMaid?"我在摸同伴的头":familiar?"我在轻抚以前见过的宠物":"我在轻抚身边的小动物",
                        familiar?"又见面啦，"+target.getName().getString()+"！":"轻轻摸一下，好啦。");
            }
            if(kind==Kind.COMFORT)speak(p,"安慰","我正在陪伴和安慰同伴","没关系，我陪你一会儿。");
            if(kind==Kind.CHECK)LifeEvents.bubble(actor,"主人，你还好吗？我在这里。 ");
            if(kind==Kind.GREET)speak(p,"招呼","我已经走到主人面前，向主人打招呼","主人，我在这儿！");
            if(kind==Kind.REUNION)speak(p,"重逢","主人平安回来了，我来到主人面前迎接","主人，你终于回来了！这回让我陪着你吧。");
            if(kind==Kind.POINT){
                var d=point.subtract(actor.position());
                String direction=Math.abs(d.x)>Math.abs(d.z)?(d.x>0?"东":"西"):(d.z>0?"南":"北");
                LifeEvents.bubble(actor,"看，"+direction+"边，在那边！");
            }
            if(target instanceof EntityMaid b && (kind==Kind.PAT || kind==Kind.COMFORT))MaidActionManager.visit(b,p,MaidMotion.NOD,MaidExpression.RELIEF);
            if(target instanceof EntityMaid b && kind==Kind.SHARE)MaidActionManager.visit(b,p,MaidMotion.ACCEPT,MaidExpression.SMILE);
        }
        int age=now-started;
        if(age==38)LifeDirector.fallback(actor);
        if(age==18 && kind==Kind.REUNION)LifeJournal.owner(actor,"重逢","");
        if(age==18 && kind==Kind.GREET)LifeJournal.episode(actor,"当面招呼");
        if(age>=18 && !delivered && (kind==Kind.PAT || kind==Kind.COMFORT)) {
            delivered=true;
            if(target instanceof EntityMaid b)LifeJournal.together(actor,b,kind==Kind.PAT?"摸头":"安慰","");
            else if(pet(p,target))LifeJournal.pet(actor,target,"轻抚");
            ((ServerLevel)actor.level()).sendParticles(net.minecraft.core.particles.ParticleTypes.HEART,
                    target.getX(),target.getY()+target.getBbHeight()+.18,target.getZ(),1,.06,.04,.06,0);
        }
        if(target instanceof EntityMaid b && !BusyRegistry.isBusy(b.getUUID()) && !b.isUsingItem()) {
            b.getLookControl().setLookAt(actor,35,25);
            b.setYRot(net.minecraft.util.Mth.approachDegrees(b.getYRot(),yaw+180,18));
            b.setYBodyRot(b.getYRot());
        }
        if(age>=16 && !delivered && (kind==Kind.GIVE || kind==Kind.SHARE)) {
            delivered=true;
            if(kind==Kind.GIVE){
                String food=MaidHealing.offerMeal(actor,p,true);
                if(food!=null)LifeJournal.owner(actor,"献上",food);
                LifeEvents.bubble(actor,food==null?"没能递过去，请看看背包有没有空位。":"给你一份"+food+"，记得吃哦。");
            }else if(target instanceof EntityMaid b){
                String food=MaidHealing.shareOne(actor,b);
                if(food!=null)MaidCompanions.delivered(p,actor,b,food);
                else return false;
            }
        }
        return age<46;
    }
}
