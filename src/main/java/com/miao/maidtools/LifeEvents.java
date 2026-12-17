package com.miao.maidtools;

import com.github.tartaricacid.touhoulittlemaid.entity.chatbubble.IChatBubbleData;
import com.github.tartaricacid.touhoulittlemaid.entity.chatbubble.implement.TextChatBubbleData;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.npc.AbstractVillager;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.living.AnimalTameEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

/** Event observations are transient: no forced chunks, replayed deaths or persistent entity references. */
final class LifeEvents {
    private static final Map<EntityMaid,Watch> watches=new WeakHashMap<>();
    private static final Map<UUID,Owner> owners=new HashMap<>();
    private static final ArrayDeque<Notice> notices=new ArrayDeque<>();
    private record Notice(LivingEntity entity,UUID tamer,int when) {}
    private static final class Owner {
        int lostUntil,reunionUntil,health,food,pet,death,next,newPet,ground;
        boolean hurt,hungry;
        UUID offer;int expires;
    }
    private static final class Watch {
        final LifeSense sense=new LifeSense();
        final Map<String,Long> due=new HashMap<>();
        long next;String work;long workUntil;
    }
    static void reset(){watches.clear();owners.clear();notices.clear();LifeVisits.reset();LifeDirector.reset();}
    static void tame(AnimalTameEvent e){
        if(!e.isCanceled() && e.getTamer() instanceof ServerPlayer p && !(e.getAnimal() instanceof EntityMaid) && notices.size()<128)
            notices.add(new Notice(e.getAnimal(),p.getUUID(),p.server.getTickCount()+2));
    }
    static void death(LivingDeathEvent e){
        var v=e.getEntity();
        if(e.isCanceled() || !(v.level() instanceof ServerLevel level) || v instanceof EntityMaid || !MaidConfig.ENVIRONMENT_REACTIONS.get())return;
        if(v instanceof ServerPlayer || v instanceof Animal || v instanceof AbstractVillager || v instanceof NeutralMob || v instanceof OwnableEntity){
            if(v instanceof ServerPlayer) {
                if(notices.size()>=128)notices.pollFirst();
            }else if(notices.size()>=128)return;
            notices.add(new Notice(v,null,level.getServer().getTickCount()+1));
        }
    }
    static void respawn(PlayerEvent.PlayerRespawnEvent e){
        if(!(e.getEntity() instanceof ServerPlayer p)||e.isEndConquered())return;
        var o=owners.get(p.getUUID());
        if(o!=null && o.lostUntil>p.server.getTickCount()) {o.reunionUntil=p.server.getTickCount()+6000;o.lostUntil=0;}
    }
    static void worked(EntityMaid m){
        if(m.level().isClientSide() || !MaidConfig.ENVIRONMENT_REACTIONS.get() && !MaidConfig.LIFE_MEMORY.get())return;
        var w=watches.computeIfAbsent(m,k->new Watch());String kind=BusyRegistry.current(m.getUUID());
        long now=m.level().getGameTime();
        if(w.sense.work(now,kind)){
            LifeJournal.episode(m,"连续工作");
            w.work=kind;w.workUntil=now+160;
        }
    }
    static boolean bubble(EntityMaid m,String text){
        if(!m.isAlive() || m.isRemoved() || m.isSleeping() || !m.getChatBubbleManager().getChatBubbleDataCollection().isEmpty())return false;
        m.getChatBubbleManager().addChatBubble(TextChatBubbleData.create(82,Component.literal(text.strip()),IChatBubbleData.TYPE_2,0));
        return true;
    }
    private static boolean available(EntityMaid m){
        return m.isAlive() && !m.isSleeping() && !m.isRemoved() && !m.isPassenger() && !LifeVisits.active(m)
                && !MaidCompanions.talking(m) && !MaidActionManager.inConversation(m) && m.getChatBubbleManager().getChatBubbleDataCollection().isEmpty() && !PromiseRitualRunner.active(m);
    }
    private static boolean gesture(EntityMaid m,ServerPlayer p){
        return MaidConfig.ENVIRONMENT_GESTURES.get() && MaidEnvironment.canGesture(m,p) && !LifeVisits.active(m) && !PromiseRitualRunner.active(m);
    }
    private static List<EntityMaid> witnesses(ServerLevel level,LivingEntity entity,UUID owner){
        var list=new ArrayList<>(level.getEntitiesOfClass(EntityMaid.class,entity.getBoundingBox().inflate(12),
                m->m.getOwnerUUID()!=null && (owner==null || owner.equals(m.getOwnerUUID())) && m.distanceToSqr(entity)<=144
                        && available(m) && m.hasLineOfSight(entity)));
        list.sort(Comparator.comparing((EntityMaid m)->BusyRegistry.isBusy(m.getUUID())).thenComparingDouble(m->m.distanceToSqr(entity)));
        return list;
    }
    private static void observe(MinecraftServer server,Notice n,int now){
        var e=n.entity;if(!(e.level() instanceof ServerLevel level))return;
        if(n.tamer!=null){
            var p=server.getPlayerList().getPlayer(n.tamer);
            if(p==null || !e.isAlive() || !LifeVisits.pet(p,e) || p.level()!=level)return;
            var list=witnesses(level,e,n.tamer);if(list.isEmpty())return;
            for(var witness:list)LifeJournal.pet(witness,e,"初见");
            var m=list.getFirst();var o=owners.computeIfAbsent(n.tamer,k->new Owner());
            if(o.newPet>now)return;
            o.newPet=now+200;o.pet=now+1200;
            String hello="新伙伴来啦！你好呀，"+e.getName().getString()+"。";
            boolean pat=gesture(m,p) && MaidConfig.LIFE_VISITS.get() && LifeVisits.friendly(p,e) && m.getMainHandItem().isEmpty();
            if(LifeDirector.ask(p,m,"初见宠物","亲眼看见主人驯服了一只"+e.getType().getDescription().getString(),hello,
                    pat?List.of("说话","安静","挥手","招手","摇尾巴","轻抚"):List.of("说话","安静"),
                    ()->MaidConfig.ENVIRONMENT_REACTIONS.get() && !LifeVisits.active(m) && e.isAlive() && e.level()==m.level() && LifeVisits.pet(p,e) && m.distanceToSqr(e)<144 && m.hasLineOfSight(e),
                    a->a.equals("轻抚")?gesture(m,p) && LifeVisits.begin(p,m,e,LifeVisits.Kind.PAT,null):MaidActionManager.chosen(m,p,a)))return;
            bubble(m,hello);
            if(gesture(m,p) && LifeVisits.friendly(p,e) && m.getMainHandItem().isEmpty()) LifeVisits.begin(p,m,e,LifeVisits.Kind.PAT,null);
            return;
        }
        if(!e.isDeadOrDying())return;
        if(e instanceof ServerPlayer p){
            var o=owners.computeIfAbsent(p.getUUID(),k->new Owner());o.lostUntil=now+12000;o.offer=null;
            var current=server.getPlayerList().getPlayer(p.getUUID());
            if(current!=null && current!=p && current.isAlive())o.reunionUntil=now+6000;
            var list=witnesses(level,e,p.getUUID());
            if(!list.isEmpty())bubble(list.getFirst(),"主人？！我会等你回来的……");
            return;
        }
        for(var m:witnesses(level,e,null)) {
            if(!(m.getOwner() instanceof ServerPlayer p) || m.distanceToSqr(p)>256)continue;
            var o=owners.computeIfAbsent(p.getUUID(),k->new Owner());if(now<o.death)continue;
            o.death=now+900;
            boolean pet=LifeVisits.pet(p,e);
            if(pet)LifeJournal.pet(m,e,"告别");
            String farewell=pet?"我们的小伙伴……我会记得你的。":"刚刚那只"+e.getType().getDescription().getString()+"……唉。";
            if(LifeDirector.ambient(p,m,"告别",pet?"亲眼看到主人的宠物离世":"亲眼看到一只动物离世",farewell,()->true,"摇头"))continue;
            bubble(m,farewell);
            if(gesture(m,p)){
                m.getLookControl().setLookAt(e,35,25);
                MaidActionManager.visit(m,p,MaidMotion.NO,MaidExpression.WORRIED);
            }
        }
    }
    static void tick(MinecraftServer server){
        int now=server.getTickCount();
        LifeVisits.tick(server);
        LifeDirector.tick(server);
        if(!MaidConfig.ENVIRONMENT_REACTIONS.get()){notices.clear();owners.clear();return;}
        while(!notices.isEmpty() && notices.peek().when<=now) {
            try{observe(server,notices.remove(),now);}catch(RuntimeException ex){MaidAiToolsMod.LOGGER.warn("life event skipped",ex);}
        }
        if(now%20!=0)return;
        if(now%1200==0)owners.keySet().removeIf(id->server.getPlayerList().getPlayer(id)==null);
        for(var p:server.getPlayerList().getPlayers()) if(p.isAlive() && !p.isSpectator())try {
            var o=owners.computeIfAbsent(p.getUUID(),k->new Owner());
            if(p.getHealth()>=p.getMaxHealth()*.6)o.hurt=false;
            if(p.getFoodData().getFoodLevel()>=12){o.hungry=false;o.offer=null;}
            if(now<o.next)continue;
            boolean danger=p.getHealth()<=p.getMaxHealth()*.35 && (!o.hurt||now>=o.health);
            boolean hungry=p.getFoodData().getFoodLevel()<=6 && (!o.hungry||now>=o.food);
            if(!danger&&!hungry&&o.reunionUntil<=now&&(MaidConfig.AUTONOMY.get() || now<o.pet))continue;
            var list=witnesses(p.serverLevel(),p,p.getUUID());if(list.isEmpty())continue;
            var m=list.getFirst();
            if(o.reunionUntil>now){
                o.reunionUntil=0;
                if(!gesture(m,p)||!LifeVisits.begin(p,m,p,LifeVisits.Kind.REUNION,null))bubble(m,"主人，终于又见到你了！");
            }else if(danger){
                o.hurt=true;o.health=now+1200;
                bubble(m,"主人，你伤得不轻，先找个地方休息吧！");
                if(gesture(m,p))LifeVisits.begin(p,m,p,LifeVisits.Kind.CHECK,null);
            }else if(hungry){
                o.hungry=true;o.food=now+1500;
                var donor=list.stream().filter(a->gesture(a,p)&&MaidConfig.LIFE_VISITS.get() && MaidHealing.offerMeal(a,p,false)!=null).findFirst().orElse(null);
                if(donor==null)bubble(m,"主人，肚子饿了吧？记得吃点东西。");
                else {o.offer=donor.getUUID();o.expires=now+600;bubble(donor,"主人，我有多的口粮。要一份就说‘给我一份’吧。");}
            }else {
                o.pet=now+1200+java.util.concurrent.ThreadLocalRandom.current().nextInt(1201);
                if(LifeJournal.preferenceFor(m,"遇见宠物").equals("鼓励轻抚"))o.pet=now+900;
                if(!gesture(m,p)||!MaidConfig.LIFE_VISITS.get())continue;
                var pet=animal(p,m,true);
                if(pet==null || !m.getMainHandItem().isEmpty() || LifeDirector.waiting(m) || LifeJournal.quiet(m,"遇见宠物"))continue;
                String fact="身边有主人的"+pet.getType().getDescription().getString()+(LifeJournal.remembers(m,pet)?"，以前也见过它":"")+"。还没接触，想走近摸它可选轻抚。";
                if(!LifeDirector.ask(p,m,"遇见宠物",fact,"小家伙，你也在这里呀。",List.of("安静","说话","挥手","歪头","轻抚"),
                        ()->MaidConfig.ENVIRONMENT_REACTIONS.get() && gesture(m,p) && pet.isAlive() && pet.level()==m.level()
                            && m.distanceToSqr(pet)<49 && m.hasLineOfSight(pet) && LifeVisits.pet(p,pet),
                        a->a.equals("轻抚")?LifeVisits.begin(p,m,pet,LifeVisits.Kind.PAT,null):MaidActionManager.chosen(m,p,a))
                        && !LifeVisits.begin(p,m,pet,LifeVisits.Kind.PAT,null))continue;
            }
            o.next=now+140;
        }catch(RuntimeException ex){MaidAiToolsMod.LOGGER.warn("owner reaction skipped",ex);}
    }
    static LivingEntity animal(ServerPlayer p,EntityMaid m,boolean pets){
        return p.serverLevel().getEntitiesOfClass(Mob.class,m.getBoundingBox().inflate(7),e->!(e instanceof EntityMaid)
                && e.isAlive() && e.distanceToSqr(m)<49 && LifeVisits.friendly(p,e) && (!pets || LifeVisits.pet(p,e)) && m.hasLineOfSight(e))
                .stream().min(Comparator.comparingDouble(e->m.distanceToSqr(e))).orElse(null);
    }
    static void terrain(EntityMaid m,ServerPlayer p,ServerLevel level){
        var w=watches.computeIfAbsent(m,k->new Watch());long now=level.getGameTime();
        var pos=m.getOnPos();Block ground=level.getBlockState(pos).getBlock();
        var inside=level.getBlockState(m.blockPosition()).getBlock();
        if(inside==Blocks.POWDER_SNOW || inside==Blocks.COBWEB || inside==Blocks.SWEET_BERRY_BUSH)ground=inside;
        boolean walking=m.onGround() && !m.isInWaterOrBubble() && !m.isMaidInSittingPose();
        String id=walking?net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(ground).toString():null;
        boolean longWalk=w.sense.step(now,id,m.getX(),m.getY(),m.getZ());
        var owner=owners.computeIfAbsent(p.getUUID(),k->new Owner());
        if(now<w.next || p.server.getTickCount()<owner.ground || !available(m))return;
        String key,line;
        if(w.work!=null && now<w.workUntil && w.work.equals(BusyRegistry.current(m.getUUID()))){
            key="work";line="这阵子一直在"+w.work+"，都快记住节奏了。";w.work=null;
        }else if(longWalk){key="road";line="一路都是"+ground.getName().getString()+"，脚步声都听熟啦。";}
        else if(walking && m.getDeltaMovement().horizontalDistanceSqr()>.0001 || ground==Blocks.POWDER_SNOW || ground==Blocks.COBWEB || ground==Blocks.SWEET_BERRY_BUSH){
            key=net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(ground).toString();
            if(ground==Blocks.SOUL_SAND)line="灵魂沙踩起来好费劲……";
            else if(ground==Blocks.COBWEB)line="蛛丝缠住衣角了……";
            else if(ground==Blocks.POWDER_SNOW)line="脚陷进雪里了，小心！";
            else if(ground==Blocks.SWEET_BERRY_BUSH)line="这里有刺，别被划到了。";
            else if(ground==Blocks.HONEY_BLOCK)line="脚底黏糊糊的！";
            else if(ground==Blocks.SLIME_BLOCK)line="这地面软软的，落地会弹呢。";
            else if(ground==Blocks.MAGMA_BLOCK)line="脚下好烫，快离开这里！";
            else if(ground.getFriction()>.8f)line="这地面好滑，小心脚下。";
            else if(ground.getSpeedFactor()<.95f)line="这段路走起来有点慢。";
            else if(ground.getJumpFactor()>1.05f)line="脚底好有弹性！";
            else return;
        }else return;
        if(now<w.due.getOrDefault(key,0L))return;
        boolean urgent=ground==Blocks.POWDER_SNOW || ground==Blocks.SWEET_BERRY_BUSH || ground==Blocks.MAGMA_BLOCK;
        String scene=key.equals("work")?"连续工作":"特殊地形";
        if(!urgent && LifeJournal.quiet(m,scene)){w.due.put(key,now+1800);return;}
        if(LifeDirector.waiting(m)){
            if(!urgent)return;
            LifeDirector.cancel(m);
        }
        var source=ground;var task=BusyRegistry.current(m.getUUID());
        if(urgent && !key.equals("work"))PersonalTaste.learn(m,"方块:"+net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(source),source.getName().getString(),-65,"接触危险地形");
        String object=key.equals("work")?"工作:"+task:"方块:"+net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(source);
        int liking=PersonalTaste.score(m,object);
        String attitude=!MaidConfig.MEMORY_CHAT.get()?"":liking>=15?"。我比较喜欢它":liking<=-15?"。我不太喜欢它":"";
        boolean ai=!urgent && LifeDirector.ambient(p,m,key.equals("work")?"连续工作":"特殊地形",
                (key.equals("work")?"我最近重复在做："+task:"刚刚经过的地面或方块："+source.getName().getString())+attitude,line,
                ()->key.equals("work")?java.util.Objects.equals(task,BusyRegistry.current(m.getUUID())):
                    level.getBlockState(m.getOnPos()).is(source) || level.getBlockState(m.blockPosition()).is(source),"托腮");
        if(!ai && !bubble(m,line))return;
        if(!ai && !urgent)LifeJournal.target(m,scene,"说话");
        owner.ground=p.server.getTickCount()+100;
        w.next=now+300;w.due.put(key,now+1800);
        if(!ai && !key.equals("work")&&gesture(m,p)){
            var forward=Vec3.directionFromRotation(0,m.getYRot());
            m.getLookControl().setLookAt(m.getX()+forward.x,m.getY(),m.getZ()+forward.z,30,30);
            MaidActionManager.visit(m,p,MaidMotion.TILT,MaidExpression.CURIOUS);
        }
    }
    static String request(ServerPlayer p,EntityMaid m,String raw){
        String s=raw.strip().replaceFirst("[。！？!?]+$","");
        var o=owners.get(p.getUUID());
        if(s.equals("停止互动")||s.equals("取消互动"))return LifeVisits.stop(p);
        if(!m.isOwnedBy(p) || m.level()!=p.level() || p.isSpectator() || !p.isAlive())return null;
        String travel=switch(s){
            case "开船跟着我","你自己开一艘船跟着我","开船跟我走"->"船跟随";
            case "骑马跟着我","骑马跟我走"->"马跟随";
            case "开船去我指的地方"->"船到点";case "骑马去我指的地方"->"马到点";
            case "往我看的方向开","沿视线开船","向前开船"->"沿视线";
            case "靠岸","找个地方靠岸"->"靠岸";case "记下码头"->"记下码头";case "返航","开船回去"->"返航";
            case "开船送货再回来","开船往返送货"->"船往返";case "骑马送货再回来","骑马往返送货"->"马往返";
            case "清除往返记录","忘记上次往返"->"清除往返记录";
            case "停止出行","停船","停马"->"停止";case "下船","下马"->"下乘";case "出行状态"->"状态";default->null;
        };
        if(travel!=null)return MountedTravel.command(p,m,travel);
        if(s.matches("最近发生了什么|你还记得什么|说说最近的事|生活记忆"))return LifeJournal.recall(p,m,"");
        if(s.matches("你还记得哪些宠物|宠物记忆|还记得我的宠物吗"))return LifeJournal.recall(p,m,"宠物");
        if(s.matches("我们去过哪里|地点记忆|上次去了哪里"))return LifeJournal.recall(p,m,"地点");
        if(s.matches("同伴记忆|谁给你送过吃的|你和同伴有什么回忆"))return LifeJournal.recall(p,m,"同伴");
        if(s.equals("不用给我了")){if(o==null||o.offer==null)return null;o.offer=null;return "好，我先留着。";}
        LifeVisits.Kind kind;LivingEntity target=p;Vec3 point=null;
        if(s.equals("给我一份")){
            if(o==null||o.offer==null||p.server.getTickCount()>o.expires)return "现在没有待领取的口粮。";
            m=MaidRegistry.liveEntity(p.server,o.offer);o.offer=null;
            if(m==null || !m.isOwnedBy(p) || m.level()!=p.level())return "刚才的女仆不在附近。";
            kind=LifeVisits.Kind.GIVE;
        } else if(s.equals("递给我一份口粮")||s.equals("给我一份食物"))kind=LifeVisits.Kind.GIVE;
        else if(s.equals("摸摸宠物")||s.equals("摸摸小动物")){target=animal(p,m,s.endsWith("宠物"));kind=LifeVisits.Kind.PAT;}
        else if(s.startsWith("摸摸头 ")||s.matches("摸摸.{1,16}的头")){
            String name=s.startsWith("摸摸头 ")?s.substring(4).strip():s.substring(2,s.length()-2);
            target=VoiceOrders.unique(RemoteMaidChat.ownedMaids(p),name);kind=LifeVisits.Kind.PAT;
        }else if(s.matches("指(?:一下|向)?[东南西北](?:边|方)?")){
            var dir=s.contains("东")?net.minecraft.core.Direction.EAST:s.contains("西")?net.minecraft.core.Direction.WEST:
                    s.contains("北")?net.minecraft.core.Direction.NORTH:net.minecraft.core.Direction.SOUTH;
            point=m.getEyePosition().add(Vec3.atLowerCornerOf(dir.getNormal()).scale(12));kind=LifeVisits.Kind.POINT;
        }else if(s.equals("指给我看")||s.equals("指一下那个建筑")){
            point=MaidSocial.landmark(m,p);if(point==null)return "还没有记住附近的建筑。";kind=LifeVisits.Kind.POINT;
        }else if(s.equals("到我面前来"))kind=LifeVisits.Kind.GREET;
        else return null;
        if(!m.isOwnedBy(p) || m.level()!=p.level() || p.isSpectator() || !p.isAlive())return "请在同一维度靠近自己的女仆。";
        if(target==null || target==m)return "没有找到唯一、合适的互动对象。请用 --@发起者全名:摸摸另一位的头 指定双方。";
        if(kind==LifeVisits.Kind.GIVE && o!=null)o.offer=null;
        if(kind==LifeVisits.Kind.GIVE && MaidHealing.offerMeal(m,p,false)==null)return "没有可分享的余粮，或你的背包没有空位。";
        return LifeVisits.begin(p,m,target,kind,point)?m.getName().getString()+"开始互动。":"现在不方便互动，请检查距离、空闲状态和视线。";
    }
}
