package com.miao.maidtools;

import com.github.tartaricacid.touhoulittlemaid.ai.manager.entity.LLMCallback;
import com.github.tartaricacid.touhoulittlemaid.ai.manager.response.ResponseChat;
import com.github.tartaricacid.touhoulittlemaid.ai.service.llm.LLMClient;
import com.github.tartaricacid.touhoulittlemaid.ai.service.llm.LLMMessage;
import com.github.tartaricacid.touhoulittlemaid.ai.service.llm.openai.response.Message;
import com.github.tartaricacid.touhoulittlemaid.config.subconfig.AIConfig;
import com.github.tartaricacid.touhoulittlemaid.entity.chatbubble.IChatBubbleData;
import com.github.tartaricacid.touhoulittlemaid.entity.chatbubble.implement.ImageChatBubbleData;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.entity.task.TaskManager;
import com.github.tartaricacid.touhoulittlemaid.init.InitDataAttachment;
import java.net.http.HttpRequest;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.attachment.IAttachmentHolder;
import net.neoforged.neoforge.common.extensions.IEntityExtension;
import net.neoforged.neoforge.common.extensions.IItemExtension;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;

public final class MaidSocial {
    private static final String GUIDE = "带路";
    private static final int WAIT_FOR_OWNER = 20 * 30;
    private enum Incident { FOOD, DISCOVERY, OWNER_HIT, OTHER_HIT, REUNION }
    private record Scene(Incident kind, Vec3 point, String fact) {}
    private static final int DISPLAY_TICKS = 20;
    private static final double DISPLAY_RANGE = 4.0;
    private static final class Watch {
        Scene scene, injury;
        int deadline, hurtUntil, observeAt;
        int followUntil, nextRepath;
        boolean shown, guiding, paused, generated;
        final WaterRoute water=new WaterRoute();
        int routeFailures;
        JobStateGuard guard;
        double waitingDistance = Double.POSITIVE_INFINITY;
        int displayTicks;
        String action, line, voice;
        Path path;
        Vec3 ownerStart;
        UUID owner;
    }
    private static final Map<EntityMaid,Watch> watches = new WeakHashMap<>();
    private static final Map<ServerPlayer,Long> nextLead = new WeakHashMap<>();
    /** The building each maid last pointed out. Concurrent: the guide tool reads it while building a request. */
    private record Offer(UUID owner, String name, long time, BlockPos pos, String line) {}
    private static final Map<UUID,Offer> offers = new java.util.concurrent.ConcurrentHashMap<>();
    private static final int OFFER_FRESH_TICKS = 1200;
    private record Focus(UUID maid, BlockPos point, long time) {}
    private static final Map<ServerPlayer,Focus> focus = new WeakHashMap<>();
    private static CompoundTag memory(EntityMaid maid) {
        var data = ((IEntityExtension)maid).getPersistentData();
        String key = "maid_ai_tools_social";
        CompoundTag mem = data.getCompound(key);
        if (!mem.hasUUID("owner") || !mem.getUUID("owner").equals(maid.getOwnerUUID())) {
            mem = new CompoundTag(); mem.putUUID("owner", maid.getOwnerUUID()); data.put(key, mem);
        }
        return mem;
    }
    private static void append(CompoundTag mem, String key, String text, int limit) {
        var list = mem.getList(key, Tag.TAG_STRING);
        if (list.size() >= limit) list.remove(0);
        list.add(StringTag.valueOf(text)); mem.put(key, list);
    }
    static boolean preference(EntityMaid maid, String message) {
        if (!message.equals("别跑太远") && !message.equals("可以跑前面")) return false;
        memory(maid).putString("distance", message);
        var w = watches.get(maid);
        if (w != null && !w.guiding && w.scene != null && w.scene.kind == Incident.DISCOVERY) stop(maid,w);
        return true;
    }
    static void hurt(LivingDamageEvent.Post event) {
        if (!(event.getEntity() instanceof EntityMaid maid) || maid.level().isClientSide || event.getNewDamage() <= 0
                || !(event.getSource().getEntity() instanceof LivingEntity attacker) || maid.getOwnerUUID() == null) return;
        Watch w = watches.computeIfAbsent(maid, unused -> new Watch());
        stop(maid,w);
        boolean owner = attacker.getUUID().equals(maid.getOwnerUUID());
        w.injury = new Scene(owner ? Incident.OWNER_HIT : Incident.OTHER_HIT, attacker.position(),
                owner ? "被主人击中；原因未知" : "被其他生物或玩家击中；原因未知");
        w.hurtUntil = maid.tickCount + 200;
    }
    static boolean freeForGesture(EntityMaid m, ServerPlayer p) {
        var w=watches.get(m);
        return (w==null || (!w.guiding && w.scene==null && w.displayTicks==0 && w.hurtUntil<=m.tickCount)) && idle(m,p);
    }

    private static boolean idle(EntityMaid m, ServerPlayer p) {
        return m.isAlive() && !m.isRemoved() && p.isAlive() && !p.isSpectator() && p.level() == m.level()
                && m.distanceToSqr(p) < 144 && m.getTarget() == null && !m.isOnFire()
                && !m.isSleeping() && !m.isMaidInSittingPose() && !m.isPassenger() && !m.isUsingItem()
                && !m.isBegging() && !MaidHealing.tooHurtForWork(m) && m.getTask() == TaskManager.getIdleTask()
                && !BusyRegistry.isBusy(m.getUUID()) && !MiningSupplies.active(m) && !TeamSupplies.assignedMiner(m)
                && !FoodVisit.away(m.getUUID()) && !FarmPlots.awaiting(p,m);
    }
    private static boolean holdingFood(EntityMaid m, ServerPlayer p) {
        for (var stack : p.getHandSlots()) if (!stack.isEmpty() && ((IItemExtension)stack.getItem()).getFoodProperties(stack,m)!=null) return true;
        return false;
    }
    private static boolean presentingFood(EntityMaid maid, ServerPlayer owner) {
        if (owner.isUsingItem() || maid.distanceToSqr(owner)>DISPLAY_RANGE*DISPLAY_RANGE || !holdingFood(maid,owner)) return false;
        Vec3 eye=owner.getEyePosition();
        Vec3 end=eye.add(owner.getLookAngle().scale(DISPLAY_RANGE));
        return maid.getBoundingBox().clip(eye,end).isPresent() && owner.hasLineOfSight(maid);
    }
    static void tick(EntityMaid m) {
        if(LifeVisits.active(m))return;
        Watch w = watches.get(m);
        if ((w == null || (w.scene == null && w.displayTicks == 0)) && m.tickCount % 20 != 0) return;
        if (m.getOwnerUUID()!=null && m.tickCount%20==0) {
            var owner=m.getOwner(); var mem=memory(m); long now=m.level().getGameTime();
            if (owner==null || owner.level()!=m.level() || m.distanceToSqr(owner)>32*32) {
                if (!mem.contains("apart")) mem.putLong("apart",now);
            } else if (m.distanceToSqr(owner)<144 && mem.contains("apart")) {
                if (mem.contains("met") && now-mem.getLong("apart")>=2400) mem.putLong("reunionUntil",now+200);
                mem.remove("apart");
            }
        }
        if (w != null && w.guiding) {
            if (m.getOwner() instanceof ServerPlayer owner && owner.isAlive() && !owner.isSpectator()
                    && owner.level()==m.level() && m.isAlive() && m.getTarget()==null && !m.isOnFire()) guideTick(m,owner,w);
            else stop(m,w);
            return;
        }
        if (!(m.getOwner() instanceof ServerPlayer p) || !idle(m,p) || LifeJournal.silent(m)) {
            if (w != null) { stop(m,w); w.observeAt=0; w.displayTicks=0; }
            return;
        }
        if (w == null) { w = new Watch(); watches.put(m,w); }
        boolean approaching = w.guiding || "CLOSE".equals(w.action) || (w.scene!=null && w.scene.kind==Incident.FOOD);
        if (!m.onGround() && (!approaching || m.fallDistance > 2 || m.isInWaterOrBubble() || m.isInLava())) { stop(m,w); w.displayTicks=0; return; }
        if (w.scene != null) {
            if (!p.getUUID().equals(w.owner) || (w.scene.kind==Incident.FOOD && (!holdingFood(m,p) || !p.hasLineOfSight(m)
                    || !w.scene.fact.equals(PersonalTaste.shownFood(m,p))))) stop(m,w);
            else if (w.action == null) {
                if (m.tickCount >= w.deadline) fallback(w,m);
                else anticipate(m,p,w);
            } else if (w.followUntil==0 && m.tickCount >= w.deadline) stop(m,w);
            else act(m,p,w);
            return;
        }
        if (!w.shown || m.tickCount % 20 == 0) {
            if (presentingFood(m,p)) w.displayTicks=w.shown ? 0 : Math.min(DISPLAY_TICKS,w.displayTicks+1);
            else { w.displayTicks=0; w.shown=false; }
        }
        if (m.tickCount % 20 != 0) return;
        if (w.observeAt > 0 && m.tickCount >= w.observeAt) {
            if (p.getUUID().equals(w.owner)) append(memory(m),"facts",p.position().distanceToSqr(w.ownerStart)>9 ? "互动后三秒内主人移动超过三格" : "互动后三秒内主人仍在附近",8);
            w.observeAt=0;
        }
        long now = m.level().getGameTime();
        var mem=memory(m);
        mem.putLong("met",now);
        if (now < nextLead.getOrDefault(p,0L) || now < memory(m).getLong("next") || MaidCompanions.talking(m)) return;
        Scene scene = m.tickCount < w.hurtUntil ? w.injury : null;
        if (scene == null && w.displayTicks>=DISPLAY_TICKS && !w.shown) { scene = new Scene(Incident.FOOD,p.position(),PersonalTaste.shownFood(m,p)); w.shown=true; }
        if (scene == null && mem.getLong("reunionUntil")>now) { scene=new Scene(Incident.REUNION,p.position(),"与主人分开一阵后再次见面"); mem.remove("reunionUntil"); }
        if (scene == null && m.tickCount % 100 == 0) scene = discover(m,p,false);
        if (scene == null) return;
        w.displayTicks=0;
        append(memory(m),"facts",scene.fact,8);
        w.injury=null; w.scene=scene; w.owner=p.getUUID(); w.deadline=m.tickCount+160;
        nextLead.put(p,now+100); memory(m).putLong("next",now+200);
        if (scene.kind==Incident.DISCOVERY) {
            BlockPos landmark=BlockPos.of(mem.getLong("landmark"));
            offers.put(m.getUUID(),new Offer(p.getUUID(),m.getName().getString(),now,landmark,""));
            TargetHighlighter.highlight((ServerLevel)m.level(),landmark);
            m.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
            p.displayClientMessage(net.minecraft.network.chat.Component.literal(m.getName().getString()+" 发现建筑！对她说“带我过去”，或输入 ---带路"),true);
        }
        anticipate(m,p,w);
        decide(m,p,w,scene);
    }
    // Only start movements shared by every valid response to this incident.
    private static void anticipate(EntityMaid m,ServerPlayer p,Watch w) {
        switch(w.scene.kind) {
            case FOOD -> {
                if (w.followUntil==0 || m.tickCount<w.followUntil) followOwner(m,p,w);
                else releasePath(m,w);
            }
            case REUNION -> m.getLookControl().setLookAt(p,45,35);
            case DISCOVERY, OWNER_HIT, OTHER_HIT -> {
                Vec3 point=w.scene.point;
                m.getLookControl().setLookAt(point.x,point.y,point.z);
            }
        }
    }
    // Only inspect starts in already loaded chunks and confirm a visible solid surface in a piece.
    private static Scene discover(EntityMaid m, ServerPlayer p, boolean includeSeen) {
        var level = (ServerLevel)m.level();
        var pos = m.chunkPosition();
        var seen = memory(m).getList("seen",Tag.TAG_STRING);
        for (int x=pos.x-2;x<=pos.x+2;x++) for (int z=pos.z-2;z<=pos.z+2;z++) {
            var chunk=level.getChunkSource().getChunkNow(x,z);
            if (chunk==null) continue;
            for (var start : chunk.getAllStarts().values()) {
                if (!start.isValid()) continue;
                String key=level.dimension().location()+":"+start.getBoundingBox().getCenter().asLong();
                boolean known=seen.contains(StringTag.valueOf(key));
                if (known && !includeSeen) continue;
                for (var piece : start.getPieces()) {
                    var box=piece.getBoundingBox();
                    // Aim at the near face at eye height, rather than the roof/centre of a large piece.
                    Vec3 eye=m.getEyePosition();
                    Vec3 target=new Vec3(Math.clamp(eye.x,box.minX()+0.5,box.maxX()+0.5),
                            Math.clamp(eye.y,box.minY()+0.5,box.maxY()+0.5),
                            Math.clamp(eye.z,box.minZ()+0.5,box.maxZ()+0.5));
                    if (m.distanceToSqr(target)>32*32 || m.distanceToSqr(target)<25) continue;
                    var hit=level.clip(new ClipContext(m.getEyePosition(),target,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,m));
                    if (hit.getType()!=HitResult.Type.BLOCK || !box.isInside(hit.getBlockPos())) {
                        target=new Vec3(box.getCenter().getX()+0.5,target.y,box.getCenter().getZ()+0.5);
                        hit=level.clip(new ClipContext(eye,target,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,m));
                    }
                    if (hit.getType()!=HitResult.Type.BLOCK || !box.isInside(hit.getBlockPos()) || !p.hasLineOfSight(m)) continue;
                    var mem=memory(m);
                    if (!known) append(mem,"seen",key,48);
                    mem.putLong("landmark",hit.getBlockPos().asLong());
                    mem.putString("landmarkDim",level.dimension().location().toString());
                    mem.putLong("landmarkTime",level.getGameTime());
                    if(!known)LifeJournal.place(m,hit.getBlockPos(),false);
                    return new Scene(Incident.DISCOVERY,hit.getLocation(),"同行时首次看见生成建筑，位置"+hit.getBlockPos().toShortString());
                }
            }
        }
        return null;
    }
    static boolean guideCommand(String text) {
        return asksGuide(text) || text.matches("(?:在哪(?:里|呢)?[，,、 ]*)?(?:请|帮我)?(?:带路|带我看看|带我去(?:看看|那里|那边|那个建筑)?|给我带路)(?:吧)?[。！!？?]?") || declinesGuide(text);
    }
    static boolean asksGuide(String text) { return GuideIntent.parse(text,false,false)==GuideIntent.START; }

    private static long recent(ServerPlayer p, EntityMaid m) {
        var o=offers.get(m.getUUID());
        if(o==null || !p.getUUID().equals(o.owner()) || guideTime(m,p)<0
                || memory(m).getLong("landmark")!=o.pos().asLong()) return -1;
        long age=p.level().getGameTime()-o.time();
        return age>=0 && age<=OFFER_FRESH_TICKS ? o.time() : -1;
    }

    public static boolean guideReply(ServerPlayer p, EntityMaid listener, String raw) {
        if (!listener.isOwnedBy(p) || !listener.isAlive() || raw.length()>128) return false;
        return guideReply(p,RemoteMaidChat.ownedMaids(p),listener,raw);
    }

    static boolean guideReply(ServerPlayer p,List<EntityMaid> owned,EntityMaid listener,String raw) {
        if (owned.isEmpty() || raw.length()>128 || GuideIntent.parse(raw,true,true)==GuideIntent.NONE) return false;
        var active=owned.stream().filter(MaidSocial::guiding).filter(m->m.level()==p.level()).toList();
        var leader=active.contains(listener)?listener:active.isEmpty()?null:active.getFirst();
        var ref=focus.get(p);
        long now=p.level().getGameTime();
        if (ref!=null && (now<ref.time() || now-ref.time()>OFFER_FRESH_TICKS)) {focus.remove(p);ref=null;}
        if(active.isEmpty() && GuideIntent.parse(raw,true,false)==GuideIntent.NONE) return false;
        if(leader==null && ref!=null) {
            for(var m:owned) if(m.getUUID().equals(ref.maid()) && guideTime(m,p)>=0
                    && memory(m).getLong("landmark")==ref.point().asLong()) leader=m;
            if(leader==null) {
                focus.remove(p);
                VoiceOrders.say(p,listener,"刚才说的地点或领路人已不在附近，请重新点名带路。");
                return true;
            }
        }
        if(leader==null) leader=owned.stream().filter(m->recent(p,m)>=0)
                .max(java.util.Comparator.comparingLong(m->recent(p,m))).orElse(null);
        var intent=GuideIntent.parse(raw,leader!=null,!active.isEmpty());
        if(intent==GuideIntent.NONE) return false;
        if(active.size()>1 && !active.contains(listener)) {
            VoiceOrders.say(p,listener,"有多位女仆在带路，请用 --@女仆全名:内容 点名。");return true;
        }
        if(leader==null) leader=guideFor(p,owned,listener);
        var w=watches.get(leader);
        String reply;
        switch(intent) {
            case DISTANCE -> {
                BlockPos dest=guiding(leader)?BlockPos.containing(w.scene.point):BlockPos.of(memory(leader).getLong("landmark"));
                if(!guiding(leader)) focus.put(p,new Focus(leader.getUUID(),dest,now));
                Vec3 d=Vec3.atCenterOf(dest).subtract(p.position());
                String dir=Math.abs(d.x)>Math.abs(d.z)?(d.x>0?"东":"西"):(d.z>0?"南":"北");
                reply="建筑在"+(d.horizontalDistance()<1?"你附近":dir+"边")+"，直线约"+Math.round(d.length())+"格，位置 "+dest.toShortString()+"。";
            }
            case STOP -> {
                focus.remove(p);
                boolean running=guiding(leader);
                owned.forEach(m->offers.remove(m.getUUID()));
                if(!running && w!=null && w.scene!=null && w.scene.kind==Incident.DISCOVERY) stop(leader,w);
                reply=running?guide(leader,p,"停止带路"):"好，这次就不去了。";
            }
            case PAUSE -> {
                w.paused=true; w.deadline=leader.tickCount+2400;
                hold(leader,w); reply="好，我在这里等你两分钟。准备好了说‘继续带路’。";
            }
            default -> {
                if(guiding(leader) && w.paused) {
                    w.paused=false; w.waitingDistance=Double.POSITIVE_INFINITY;
                    w.deadline=leader.tickCount+1800; w.routeFailures=0; w.nextRepath=0;
                    reply="好，我们继续去刚才那座建筑。";
                } else reply=guide(leader,p,"带路");
            }
        }
        MaidAiToolsMod.LOGGER.info("guide interaction owner={} leader={} intent={} result={}",p.getUUID(),leader.getUUID(),intent,reply);
        VoiceOrders.say(p,leader,reply);
        return true;
    }
    /** Who leads: a maid already leading, else whoever near the owner saw a building most recently. */
    static EntityMaid guideFor(ServerPlayer p, List<EntityMaid> owned, EntityMaid fallback) {
        for (var m:owned) if (guiding(m) && m.level()==p.level()) return m;
        var latest=owned.stream().filter(m->recent(p,m)>=0).max(java.util.Comparator.comparingLong(m->recent(p,m)));
        if(latest.isPresent()) return latest.get();
        return owned.stream().filter(m->guideTime(m,p)>=0).max(java.util.Comparator.comparingLong(m->guideTime(m,p))).orElse(fallback);
    }
    /** Entry for the guide_owner tool: the maid being spoken to may not be the one who saw the building. */
    public static String lead(EntityMaid asked, boolean stop) {
        if (!(asked.getOwner() instanceof ServerPlayer p)) return "主人不在线，没法带路。";
        var owned=RemoteMaidChat.ownedMaids(p);
        EntityMaid leader=stop ? owned.stream().filter(MaidSocial::guiding).findFirst().orElse(asked) : guideFor(p,owned,asked);
        String result=guide(leader,p,stop?"停止带路":"带路");
        MaidAiToolsMod.LOGGER.info("guide_owner asked={} leader={} stop={} result={}",asked.getUUID(),leader.getUUID(),stop,result);
        return leader==asked ? result : "由"+leader.getName().getString()+"带路，她说："+result;
    }
    /** Live context for the guide_owner tool description. Reads only the concurrent offer map. */
    public static String offerHint(EntityMaid maid) {
        UUID owner=maid.getOwnerUUID();
        if (owner==null) return "";
        long now=maid.level().getGameTime();
        StringBuilder hint=new StringBuilder();
        offers.forEach((id,offer)->{
            long age=(now-offer.time())/20;
            if (!owner.equals(offer.owner()) || age<0 || age>600) return;
            hint.append(id.equals(maid.getUUID())?"你":"同行的"+offer.name()).append("约").append(age).append("秒前看见一座建筑（")
                    .append(offer.pos().toShortString()).append("）").append(offer.line().isEmpty()?"":"，并对主人说过「"+offer.line()+"」").append("。");
        });
        return hint.toString();
    }
    static boolean declinesGuide(String text) { return text.matches("(?:停止带路|不用带路了?|(?:我)?(?:先)?不(?:去|过去)(?:了)?)[。！!？?]?"); }
    public static boolean stopGuide(EntityMaid maid) {
        Watch w=watches.get(maid);
        if(w==null || !w.guiding) return false;
        stop(maid,w); return true;
    }
    static void shutdown() {
        watches.forEach((maid,w)->{ if(w.guiding) stop(maid,w); });
        watches.clear(); nextLead.clear(); offers.clear(); focus.clear();
    }
    static boolean guiding(EntityMaid m){var w=watches.get(m);return w!=null && w.guiding;}
    static Vec3 landmark(EntityMaid m,ServerPlayer p){
        if(!m.isOwnedBy(p) || guideTime(m,p)<0)return null;
        var at=BlockPos.of(memory(m).getLong("landmark"));
        return m.level().hasChunkAt(at) && m.blockPosition().closerThan(at,64)?Vec3.atCenterOf(at):null;
    }
    static long guideTime(EntityMaid m, ServerPlayer p) {
        if (m.level()!=p.level() || m.distanceToSqr(p)>=144) return -1;
        var mem=memory(m);
        return mem.contains("landmark") && mem.getString("landmarkDim").equals(p.level().dimension().location().toString()) ? mem.getLong("landmarkTime") : -1;
    }
    static String guide(EntityMaid m, ServerPlayer p,String text) {
        var w=watches.computeIfAbsent(m,unused->new Watch());
        if (declinesGuide(text)) {
            if (!w.guiding) return "我现在没有在带路。";
            stop(m,w); return "好，我停下了。";
        }
        if (w.guiding) return "跟着我就好，我在等你。";
        if (!idle(m,p) || TeamOrder.active(m)) return "等我空闲时，在我附近叫我带路吧。";
        var mem=memory(m);
        if (guideTime(m,p)<0 && discover(m,p,true)==null) return "我还没有发现可以带你去的建筑。";
        BlockPos dest=BlockPos.of(mem.getLong("landmark"));
        if (!m.level().hasChunkAt(dest) || !m.blockPosition().closerThan(dest,64)) return "上次发现的建筑太远了，靠近那边再叫我吧。";
        String busy=BusyRegistry.tryClaim(m.getUUID(),GUIDE);
        if (busy!=null) return busy;
        stop(m,w); w.guard=JobStateGuard.acquire(m,true); w.guiding=true; w.owner=p.getUUID(); w.deadline=m.tickCount+1800;
        w.scene=new Scene(Incident.DISCOVERY,Vec3.atCenterOf(dest),"受主人委托带路");
        focus.remove(p);
        offers.entrySet().removeIf(e->e.getValue().owner().equals(p.getUUID()));
        TargetHighlighter.highlight((ServerLevel)m.level(),dest);
        return "跟我来！目的地是建筑旁的 "+dest.toShortString()+"，你落后时我会等你。";
    }
    private static void hold(EntityMaid m,Watch w) {
        releasePath(m,w); m.getNavigation().stop();
        m.getBrain().eraseMemory(net.minecraft.world.entity.ai.memory.MemoryModuleType.WALK_TARGET);
    }
    private static void guideTick(EntityMaid m, ServerPlayer p, Watch w) {
        if (!p.getUUID().equals(w.owner)) {stop(m,w);return;}
        w.guard.tick(m);
        if(m.tickCount%10==0) { SchedulePosGuard.pinTo(m); m.restrictTo(m.blockPosition(),32); }
        if(w.paused) {
            if(m.tickCount>=w.deadline) {TaskStatus.askOwner(m,"等了两分钟，先结束带路啦。"); stop(m,w);}
            else if(m.tickCount%10==0) hold(m,w);
            return;
        }
        Vec3 point=w.scene.point;
        if(m.isInWater()) {
            if(!w.water.swim(m,BlockPos.containing(point))) {TaskStatus.askOwner(m,"水路过不去，先结束带路。");stop(m,w);}
            return;
        }
        w.water.clear();
        double gap=m.distanceToSqr(p);
        boolean arrived=m.distanceToSqr(point)<=25;
        if (arrived && p.distanceToSqr(point)<=64) {
            TargetHighlighter.highlight((ServerLevel)m.level(),BlockPos.containing(point));
            LifeJournal.place(m,BlockPos.containing(point),true);
            TaskStatus.askOwner(m,"到了！发光标记就是我发现建筑的位置。"); stop(m,w);return;
        }
        double leash=memory(m).getString("distance").equals("别跑太远")?3:6;
        if (arrived || gap>leash*leash) {
            hold(m,w); m.getLookControl().setLookAt(p,45,35);
            double distance=arrived?p.position().distanceTo(point):Math.sqrt(gap);
            if(distance <= w.waitingDistance-1) { w.waitingDistance=distance; w.deadline=m.tickCount+WAIT_FOR_OWNER; }
            if(m.tickCount>=w.deadline) { TaskStatus.askOwner(m,"你还没跟过来，那我们下次再去吧。"); stop(m,w); }
            return;
        }
        if(Double.isFinite(w.waitingDistance)) { w.waitingDistance=Double.POSITIVE_INFINITY; w.deadline=m.tickCount+1800; }
        if (m.tickCount>=w.deadline || w.routeFailures>=3) {
            TaskStatus.askOwner(m,"这次没能把你带到建筑旁，我们下次再去吧。"); stop(m,w);return;
        }
        m.getLookControl().setLookAt(point.x,point.y,point.z);
        if (m.tickCount<w.nextRepath) return;
        w.nextRepath=m.tickCount+15;
        var nav=m.getNavigation();
        if (w.path!=null && nav.getPath()==w.path && !nav.isDone()) return;
        var goals=new java.util.HashSet<BlockPos>();
        var level=m.level();
        BlockPos center=BlockPos.containing(point);
        for(var pos:BlockPos.betweenClosed(center.offset(-4,-4,-4),center.offset(4,4,4))) {
            if (Vec3.atCenterOf(pos).distanceToSqr(point)>16 || !level.hasChunkAt(pos) || !nav.isStableDestination(pos)) continue;
            if (level.getBlockState(pos).isAir() && level.getBlockState(pos.above()).isAir()) goals.add(pos.immutable());
        }
        Path route=WaterRoute.landPath(m,goals);
        if(route==null && !goals.isEmpty()) {
            var alternate=nav.createPath(goals,0);
            if(WaterRoute.clearPath((ServerLevel)m.level(),alternate,true))route=alternate;
        }
        if (route==null || !route.canReach() || !goals.contains(route.getTarget()) || !nav.moveTo(route,1.05)) { w.routeFailures++;return; }
        m.getBrain().setMemory(net.minecraft.world.entity.ai.memory.MemoryModuleType.WALK_TARGET,
                new net.minecraft.world.entity.ai.memory.WalkTarget(route.getTarget(),1.05F,0));
        w.path=nav.getPath(); w.routeFailures=0;
    }
    private static void decide(EntityMaid m, ServerPlayer p, Watch w, Scene scene) {
        var manager=m.getAiChatManager(); var site=manager.getLLMSite();
        if (!AIConfig.LLM_ENABLED.get() || site==null || !site.enabled() || ((IAttachmentHolder)p).getData(InitDataAttachment.CHAT_TOKENS).get() >= AIConfig.MAX_TOKENS_PER_PLAYER.get()) { fallback(w,m); return; }
        var mem=memory(m);
        String options=switch(scene.kind) {
            case FOOD -> "FOOD（靠近并冒食物表情）";
            case DISCOVERY -> "LOOK（注视建筑）、LEAD（小跑再回头）";
            case OWNER_HIT, OTHER_HIT -> "LOOK（看向来处）、CLOSE（靠近主人）";
            case REUNION -> "LOOK（回望主人）、CLOSE（迎上去）";
        };
        String prompt="你的角色设定："+manager.getSetting().map(s->s.getSetting(m,manager.getChatLanguage())).orElse(m.getName().getString())
                +"。表达习惯："+LifeJournal.profile(m,"同行互动")
                +"。事件："+scene.fact+"。选一个动作："+options+"。严格按此纯文本格式回复：动作代号|短台词---朗读台词。短台词用"+manager.getChatLanguage()+"，符合人设和现场；三个半角减号之后仅给同一句话的"+manager.getTTSLanguage()+"译文，不写动作或标签。主人明确偏好："+mem.getString("distance")
                +"。最近事实："+mem.getList("facts",Tag.TAG_STRING)+"。不要把一次移动或误伤当成喜恶。"
                +"你在同类场景最近实际说过："+mem.getList("lines_"+scene.kind,Tag.TAG_STRING)
                +"。这次换一个关注点或交流意图，不要重复开场或只换语气词。只提确实观察到的事。";
        var server=p.server;
        var cb=new LLMCallback(manager,List.of(LLMMessage.userChat(m,prompt)),true) {
            void answer(String text,String voice) { server.execute(()-> {
                if (w.scene!=scene || w.action!=null) return;
                if (!idle(m,p) || m.getOwner()!=p) { stop(m,w); return; }
                if (m.tickCount>=w.deadline) {fallback(w,m);return;}
                var parts=text.split("[|｜]",2);
                String code=parts[0].strip();
                boolean allowed=switch(scene.kind) {
                    case FOOD -> code.equals("FOOD"); case DISCOVERY -> code.equals("LEAD") || code.equals("LOOK");
                    default -> code.equals("LOOK") || code.equals("CLOSE");
                };
                fallback(w,m);
                if (allowed && parts.length==2 && !parts[1].isBlank()) {
                    w.action=code;
                    String candidate=sentence(parts[1]);
                    if (!recentlySaid(m,scene.kind,candidate)) {
                        w.line=candidate;w.generated=true;
                        w.voice=voice!=null && !voice.isBlank() && !voice.contains("|") && !voice.contains("｜") ? sentence(voice) : w.line;
                    }
                }
            }); }
            @Override public boolean shouldCacheTokenUsage(){return false;}
            @Override public void onSuccess(ResponseChat r){answer(java.util.Objects.toString(r.getChatText(),""),r.getTtsText());}
            @Override public void onFailure(HttpRequest req,Throwable error,int status){answer("","");}
            @Override public void onFunctionCall(Message msg,LLMClient client){answer("","");}
        };
        cb.needAddTools=false;
        try { site.client().chat(cb); } catch(RuntimeException ex){fallback(w,m);}
    }
    private static String sentence(String text) {
        String line=text.strip().lines().findFirst().orElse("");
        return line.substring(0,line.offsetByCodePoints(0,Math.min(80,line.codePointCount(0,line.length()))));
    }
    private record Reply(String text, String japanese) {}
    private static final Map<Incident,List<Reply>> REPLIES=Map.of(
        Incident.FOOD,List.of(new Reply("让我瞧一眼，是什么好吃的？","何を持ってるの？ちょっと見せて。"),new Reply("先别收起来，我还没看清呢。","まだしまわないで。よく見えなかったの。"),new Reply("你要开饭啦？我陪你坐会儿。","ご飯の時間？少し一緒にいようか。"),new Reply("要我猜猜味道吗？","どんな味か当ててみようか？")),
        Incident.REUNION,List.of(new Reply("你回来啦！","おかえりなさい！"),new Reply("这趟还顺利吗？","今回はうまくいった？"),new Reply("听见脚步声，我就想是不是你。","足音がして、あなたかなって思ったの。"),new Reply("让我陪你走一段吧。","少し一緒に歩こうよ。")),
        Incident.DISCOVERY,List.of(new Reply("看，那边有座建筑！","見て、あそこに建物があるよ！"),new Reply("入口会在哪一侧呢？","入り口はどっち側かな。"),new Reply("要不要绕过去瞧瞧？","少し寄り道してみない？"),new Reply("先记住这个地方，下回就认得路啦。","ここを覚えておけば、次は迷わないね。")),
        Incident.OWNER_HIT,List.of(new Reply("哎呀，刚刚怎么了？","あっ、今どうしたの？"),new Reply("我是不是挡着你了？","もしかして邪魔しちゃった？"),new Reply("等一下，让我缓口气。","ちょっと待って、一息つかせて。"),new Reply("下次动手前，先叫我一声好不好？","今度は先に声をかけてくれる？")),
        Incident.OTHER_HIT,List.of(new Reply("刚才有东西打到我了。","今、何かに叩かれたよ。"),new Reply("你也看见了吗？","今の、あなたにも見えた？"),new Reply("小心点，你也别受伤。","気をつけて。あなたまで怪我しないでね。"),new Reply("让我看看是从哪边来的。","どっちから来たのか見てみるね。")));

    private static boolean recentlySaid(EntityMaid m,Incident kind,String candidate) {
        String line=compact(candidate);
        if (line.isEmpty()) return true;
        var recent=memory(m).getList("lines_"+kind,Tag.TAG_STRING);
        for (var previous:recent) {
            String old=compact(previous.getAsString());
            int distance=org.apache.commons.lang3.StringUtils.getLevenshteinDistance(line,old);
            if (distance<=Math.max(line.length(),old.length())*0.35) return true;
        }
        return false;
    }
    private static String compact(String line) {
        return line.toLowerCase(java.util.Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
    }
    private static void fallback(Watch w,EntityMaid m) {
        w.action=switch(w.scene.kind){case FOOD -> "FOOD"; case REUNION -> "CLOSE"; default -> "LOOK";};
        var pool=REPLIES.get(w.scene.kind);
        var fresh=pool.stream().filter(r->!recentlySaid(m,w.scene.kind,r.text())).toList();
        var choices=fresh.isEmpty()?pool:fresh;
        Reply reply=choices.get(m.getRandom().nextInt(choices.size()));
        w.line=reply.text();w.generated=false;
        w.voice="ja_jp".equalsIgnoreCase(m.getAiChatManager().getTTSLanguage())?reply.japanese():w.line;
        w.deadline=m.tickCount+80;
    }
    private static void act(EntityMaid m,ServerPlayer p,Watch w) {
        String action=w.action;
        if (w.line!=null) {
            append(memory(m),"lines_"+w.scene.kind,w.line,3);
            if(w.generated)LifeJournal.expression(m,"同行互动",w.line);
            if (w.scene.kind==Incident.DISCOVERY) {
                String spoken=w.line; long at=m.level().getGameTime();
                offers.computeIfPresent(m.getUUID(),(id,offer)->new Offer(offer.owner(),offer.name(),at,offer.pos(),spoken));
            }
            var manager=m.getAiChatManager(); var site=manager.getTTSSite();
            boolean submitted=false;
            if (AIConfig.TTS_ENABLED.get() && site!=null && site.enabled() && !w.voice.isEmpty()) {
                try { manager.tts(site,w.line,w.voice,-1L); submitted=true; }
                catch(RuntimeException ex) { MaidAiToolsMod.LOGGER.debug("Social speech unavailable",ex); }
            }
            if (!submitted) p.sendSystemMessage(net.minecraft.network.chat.Component.literal("["+m.getName().getString()+"] "+w.line));
            w.line=null;
        }
        if (action.equals("LOOK")) {
            var point=w.scene.point; m.getLookControl().setLookAt(point.x,point.y,point.z);
            if (m.tickCount+55 < w.deadline) return;
        } else if (action.equals("LEAD")) {
            boolean close=memory(m).getString("distance").equals("别跑太远");
            Vec3 target=p.position().add(w.scene.point.subtract(p.position()).multiply(1,0,1).normalize().scale(close?2:5));
            if (m.distanceToSqr(target)>2.25) {
                if (w.path==null) {
                    Path path=m.getNavigation().createPath(BlockPos.containing(target),1);
                    if (path==null || !path.canReach() || !m.getNavigation().moveTo(path,1.1)) {stop(m,w);return;}
                    w.path=m.getNavigation().getPath();
                } else if (m.getNavigation().getPath()!=w.path || m.getNavigation().isDone()) stop(m,w);
                return;
            }
            m.getLookControl().setLookAt(p,45,35);
        } else {
            if (w.followUntil!=0 && m.tickCount>=w.followUntil) { finish(m,p,w); return; }
            followOwner(m,p,w);
            return;
        }
        finish(m,p,w);
    }
    private static void followOwner(EntityMaid m, ServerPlayer p, Watch w) {
        var nav=m.getNavigation();
        m.getLookControl().setLookAt(p,45,35);
        if (m.distanceToSqr(p)<=2.25) {
            if (w.path!=null && nav.getPath()==w.path) nav.stop();
            w.path=null;
            if (w.followUntil==0) {
                w.followUntil=m.tickCount+60+m.getRandom().nextInt(41);
                if (w.scene.kind==Incident.FOOD && com.github.tartaricacid.touhoulittlemaid.config.subconfig.MaidConfig.ENABLE_EMOJI.get())
                    m.getChatBubbleManager().addChatBubble(ImageChatBubbleData.create(50,IChatBubbleData.TYPE_2,MaidHealing.CAKE_EMOJI,16,16,0,0,16,16,0));
            }
        } else if (m.tickCount>=w.nextRepath) {
            w.nextRepath=m.tickCount+5;
            if (nav.moveTo(p,1.15)) w.path=nav.getPath();
        }
    }
    private static void finish(EntityMaid m,ServerPlayer p,Watch w) {
        append(memory(m),"facts",w.scene.fact+" → "+w.action,8);
        w.ownerStart=p.position(); w.observeAt=m.tickCount+60; stop(m,w);
    }
    private static void releasePath(EntityMaid m,Watch w) {
        if (w.path!=null && m.getNavigation().getPath()==w.path) m.getNavigation().stop();
        w.path=null;
    }
    private static void stop(EntityMaid m,Watch w) {
        if(w.guiding) hold(m,w);
        w.water.clear();
        w.paused=false;
        releasePath(m,w);
        if(w.guard!=null) {
            try { w.guard.release(m.getServer(),m); }
            finally { w.guard=null; BusyRegistry.release(m.getUUID(),GUIDE); }
        }
        w.waitingDistance=Double.POSITIVE_INFINITY;
        w.scene=null; w.action=null; w.followUntil=0; w.nextRepath=0; w.guiding=false; w.routeFailures=0; w.line=null;
    }
}
