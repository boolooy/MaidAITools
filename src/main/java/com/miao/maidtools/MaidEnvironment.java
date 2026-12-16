package com.miao.maidtools;

import com.github.tartaricacid.touhoulittlemaid.entity.chatbubble.IChatBubbleData;
import com.github.tartaricacid.touhoulittlemaid.entity.chatbubble.implement.TextChatBubbleData;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.miao.maidtools.EnvironmentSense.Event;
import com.miao.maidtools.EnvironmentSense.Sky;
import java.util.EnumMap;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.neoforge.event.entity.living.LivingEvent;

/** Cosmetic reactions only. The director may select a line and an in-place gesture. */
final class MaidEnvironment {
    private static final Map<EntityMaid,Watch> watches=new WeakHashMap<>();
    private static final Map<ServerPlayer,Long> nextBubble=new WeakHashMap<>();
    private static final class Watch {
        final EnvironmentSense sense=new EnvironmentSense();
        final EnumMap<Event,Integer> previous=new EnumMap<>(Event.class);
        final UUID owner;
        Event gesture;
        long until;
        Watch(UUID owner){this.owner=owner;}
    }

    static void reset(){watches.clear();nextBubble.clear();}

    static void jump(LivingEvent.LivingJumpEvent e) {
        if(!(e.getEntity() instanceof EntityMaid m) || !(m.level() instanceof ServerLevel level)
                || m.isPassenger() || m.isInWaterOrBubble() || m.isInLava()) return;
        var w=watches.get(m);
        if(w!=null) w.sense.jump(level.getGameTime());
    }

    static void tick(EntityMaid m) {
        if(m.tickCount%5!=0 || !(m.level() instanceof ServerLevel level)) return;
        try {
            if(!MaidConfig.ENVIRONMENT_REACTIONS.get() || !m.isAlive() || m.isRemoved() || m.isSleeping()
                    || m.isPassenger() || m.isInLava() || m.isOnFire() || !(m.getOwner() instanceof ServerPlayer p)
                    || !p.isAlive() || p.isSpectator() || p.level()!=level || p.distanceToSqr(m)>32*32) {
                watches.remove(m);return;
            }
            var w=watches.get(m);
            if(w==null || !p.getUUID().equals(w.owner)) {w=new Watch(p.getUUID()); watches.put(m,w);}
            long now=level.getGameTime();
            if(LifeVisits.active(m) || MaidActionManager.inConversation(m)){w.gesture=null;return;}
            if(m.tickCount%40==0 && !LifeDirector.waiting(m) && now>=nextBubble.getOrDefault(p,0L) && m.distanceToSqr(p)<100 && canGesture(m,p)
                    && !MaidCompanions.talking(m) && m.getChatBubbleManager().getChatBubbleDataCollection().isEmpty()){
                String revisit=LifeJournal.revisit(m,p);
                if(revisit!=null && !LifeJournal.quiet(m,"重访") && (LifeDirector.ambient(p,m,"重访",revisit,revisit,()->m.distanceToSqr(p)<100,"挥手","托腮") || LifeEvents.bubble(m,revisit))){
                    nextBubble.put(p,now+160);return;
                }
            }
            LifeEvents.terrain(m,p,level);
            boolean submerged=m.isUnderWater();
            w.sense.sample(now,m.getX(),m.getY(),m.getZ(),m.onGround(),m.isInWaterOrBubble(),submerged,
                    sky(level,m),level.getDayTime()%24000>=13000 && level.getDayTime()%24000<23000);
            if(w.gesture!=null) {
                if(now>=w.until || !MaidConfig.ENVIRONMENT_GESTURES.get() || !canGesture(m,p) || !relevant(m,w.gesture)) w.gesture=null;
                else gesture(level,m,p,w.gesture,(int)(w.until-now));
            }
            if(LifeDirector.waiting(m) || now<nextBubble.getOrDefault(p,0L) || m.isBegging() || m.isUsingItem() || m.hurtTime>0 || MaidCompanions.talking(m)
                    || !m.getChatBubbleManager().getChatBubbleDataCollection().isEmpty()) return;
            var event=w.sense.take(now);
            if(event==null || !relevant(m,event)) return;
            boolean idle=MaidConfig.ENVIRONMENT_GESTURES.get() && canGesture(m,p);
            var random=java.util.concurrent.ThreadLocalRandom.current();
            int index=w.previous.containsKey(event)?(w.previous.get(event)+1+random.nextInt(2))%3:random.nextInt(3);
            w.previous.put(event,index);
            String line=phrase(event,idle,index);
            String scene=switch(event){
                case RAIN->"下雨";case SNOW->"下雪";case STORM->"雷雨";case CLEAR->"放晴";
                case WALK->"长途步行";case JUMP->"连续跳跃";case WADE->"涉水";case SWIM->"潜水";
                case SHORE->"刚上岸";case NIGHT->"天黑";case DAWN->"天亮";
            };
            if(event==Event.RAIN || event==Event.STORM || event==Event.SNOW || event==Event.WALK)LifeJournal.episode(m,scene);
            if(LifeJournal.quiet(m,scene))return;
            String fact="我遇到的情况："+scene;
            if(idle && m.distanceToSqr(p)<100 && p.hasLineOfSight(m)){
                String memory=LifeJournal.weather(m,event.name());
                if(memory!=null){line=memory;fact+="。此前也有一次相同天气，主人就在身边";}
            }
            String[] extra=switch(event){
                case RAIN,STORM->new String[]{"遮雨","抱臂"};case SNOW->new String[]{"搓手","抱臂"};
                case CLEAR,DAWN->new String[]{"伸懒腰","挥手","招手","摇尾巴"};case SHORE->new String[]{"甩水"};
                case JUMP->new String[]{"叉腰"};case NIGHT->new String[]{"打哈欠"};case WALK->new String[]{"擦汗"};
                default->new String[0];
            };
            if(LifeDirector.ambient(p,m,scene,fact,line,()->relevant(m,event) && switch(event){
                case RAIN,SNOW,STORM->sky(level,m).name().equals(event.name());
                case CLEAR->sky(level,m)==Sky.DRY;
                case NIGHT,DAWN->(level.getDayTime()%24000>=13000 && level.getDayTime()%24000<23000)==(event==Event.NIGHT);
                default->true;
            },extra)){nextBubble.put(p,now+160);return;}
            m.getChatBubbleManager().addChatBubble(TextChatBubbleData.create(90,Component.literal(line),IChatBubbleData.TYPE_2,0));
            String actual="说话";
            nextBubble.put(p,now+100);
            MaidAiToolsMod.LOGGER.debug("environment bubble maid={} event={} idle={}",m.getUUID(),event,idle);
            if(idle) {
                String learned=LifeJournal.familiarAction(m,scene);
                actual=(learned.equals("点头") || learned.equals("歪头") || java.util.Arrays.asList(extra).contains(learned))
                        && MaidActionManager.chosen(m,p,learned)?learned:MaidActionManager.environment(m,p,event);
                w.gesture=event;w.until=now+30;
                gesture(level,m,p,event,30);
            }
            LifeJournal.target(m,scene,actual);
        } catch(RuntimeException ex) {
            watches.remove(m);
            if(m.tickCount%200==0) MaidAiToolsMod.LOGGER.warn("environment reaction failed maid={}",m.getUUID(),ex);
        }
    }

    private static Sky sky(ServerLevel level,EntityMaid m) {
        if(!level.dimensionType().hasSkyLight() || level.dimensionType().hasFixedTime() || m.isUnderWater()) return Sky.COVERED;
        var head=net.minecraft.core.BlockPos.containing(m.getEyePosition());
        if(!level.canSeeSky(head) || level.getHeight(Heightmap.Types.MOTION_BLOCKING,head.getX(),head.getZ())>head.getY()) return Sky.COVERED;
        if(!level.isRaining()) return Sky.DRY;
        return switch(level.getBiome(head).value().getPrecipitationAt(head)) {
            case SNOW -> Sky.SNOW;
            case RAIN -> level.isThundering()?Sky.STORM:Sky.RAIN;
            default -> Sky.COVERED;
        };
    }

    static boolean canGesture(EntityMaid m,ServerPlayer p) {
        return !BusyRegistry.isBusy(m.getUUID())
                && MaidSocial.freeForGesture(m,p) && !TeamOrder.active(m) && SoloMineOrders.pending(m.getUUID())==null
                && !MaidSummon.awaiting(p,m) && !m.isLeashed() && !m.isUnderWater() && m.hurtTime==0;
    }

    private static boolean relevant(EntityMaid m,Event e) {
        return switch(e) {
            case SWIM -> m.isUnderWater();
            case WADE -> m.isInWaterOrBubble() && !m.isUnderWater();
            case SHORE -> m.onGround() && !m.isInWaterOrBubble();
            case JUMP,WALK -> !m.isInWaterOrBubble();
            default -> true;
        };
    }

    private static void gesture(ServerLevel level,EntityMaid m,ServerPlayer p,Event e,int left) {
        // One short glance, rechecked each sample. Never stop an existing path or change velocity.
        if(left<=10 || e==Event.WALK) {
            m.getLookControl().setLookAt(p,35,25);return;
        }
        double angle=Math.toRadians(m.yBodyRot+(e==Event.SHORE?(left%10==0?35:-35):0));
        double dy=switch(e) {
            case RAIN,SNOW,CLEAR,DAWN,NIGHT -> 3;
            case STORM -> 1;
            default -> -1.6;
        };
        m.getLookControl().setLookAt(m.getX()-Math.sin(angle)*1.4,m.getEyeY()+dy,m.getZ()+Math.cos(angle)*1.4,35,25);
        if(e==Event.SHORE && (left==30 || left==20))
            level.sendParticles(ParticleTypes.SPLASH,m.getX(),m.getY()+0.35,m.getZ(),6,0.22,0.16,0.22,0.02);
    }

    private static String phrase(Event e,boolean idle,int i) {
        String[] options=switch(e) {
            case RAIN -> idle?new String[]{"咦，雨点落到鼻尖了。","主人，听听这阵雨。","裙角要淋湿啦。"}:new String[]{"下雨了，手上这活还得仔细些。","雨点都落到袖口了。","雨声沙沙的……"};
            case SNOW -> idle?new String[]{"主人，快看雪花！","雪落到睫毛上了。","想接一片雪花看看。"}:new String[]{"下雪了，脚下要稳一点。","雪花落在手背上了。","呵，呼出来的气都白了。"};
            case STORM -> idle?new String[]{"打雷了，主人在旁边吧？","这雷声，吓了我一跳！","我们要不要找个地方避雨？"}:new String[]{"雷声好响……我会小心的。","打雷了，先看清脚下。","雨声快盖过脚步声了。"};
            case CLEAR -> new String[]{"天晴了，空气好清新。","天放晴啦！","终于能晾晾袖子了。"};
            case WALK -> idle?new String[]{"走了好远，主人累不累？","回头都快看不见来路了。","呼，陪你走了好长一段呢。"}:new String[]{"这一路可真不短呀。","一步一步，走了好远。","呼，已经走了这么远了。"};
            case JUMP -> idle?new String[]{"一跳、两跳……又一跳！","主人，刚才我跳得高吗？","鞋带还系得好好的吧？"}:new String[]{"这一路要跳好多次呀。","落脚要稳……","又跳了一回。"};
            case WADE -> idle?new String[]{"水凉凉的，主人也来啦？","脚边的水纹散开了。","呀，鞋子进水了。"}:new String[]{"脚下有水，慢慢来。","裙摆湿了一截。","哗啦……在水里呢。"};
            case SWIM -> new String[]{"咕噜……水面在上面。","一串小气泡……","水下的声音闷闷的。"};
            case SHORE -> idle?new String[]{"上岸啦，甩甩水！","袖子还在滴水呢。","呼，终于踩到干地了。"}:new String[]{"上岸了，脚下踏实多了。","鞋子里还有水。","总算离开水面了。"};
            case NIGHT -> new String[]{"天黑了，主人看得清路吗？","夜色落下来了。","天暗啦，留意脚下。"};
            case DAWN -> new String[]{"天边开始亮了。","新的一天到了。","看，天快亮了！"};
        };
        return options[i];
    }
}
