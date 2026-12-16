package com.miao.maidtools;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.items.ItemStackHandler;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Timed, player-like block breaking with simple pathfinding.
 *
 * Jobs run in the background: the tool call returns immediately ("started mining") and the final
 * report is printed into chat when the job ends. Keeping the LLM turn short avoids orphaned
 * "role: tool" messages in the chat history, which DeepSeek rejects with HTTP 400.
 */
public final class MiningManager {

    private static final Logger LOGGER = LogManager.getLogger("maid_ai_tools");
    private static final double REACH = 4.5;
    private static final double STUCK_ABANDON_TICKS = 120.0;
    private static final int MOVE_REPATH_TICKS = 10;
    /** Last ticked server, used to release chunk tickets even when the maid is gone. */
    private static MinecraftServer LAST_SERVER;
    private static final double WALK_SPEED = 1.0;
    private static int maxJobTicks() {
        return MaidConfig.miningMaxTicks();
    }
    private static final double MIN_PROGRESS_PER_TICK = 1.0 / 1200.0;
    private static final Map<UUID, Job> JOBS = new ConcurrentHashMap<>();

    private MiningManager() {
    }

    static boolean needsTool(EntityMaid maid, BlockState target) {
        Job job = JOBS.get(maid.getUUID());
        return job != null && job.waitingForTool && job.current != null && maid.level().getBlockState(job.current).equals(target);
    }

    static boolean reservedForMining(EntityMaid maid, BlockState state) {
        Job job = JOBS.get(maid.getUUID());
        if (job == null) return false;
        if (state.is(job.block) || state.getBlock().asItem() == job.targetItem
                || (job.currentState != null && state.is(job.currentState.getBlock()))) return true;
        if (job.collectMode && !isByproductCandidate(job,state)) return false;
        return maid.level() instanceof ServerLevel level && dropsTarget(job,level,maid,state);
    }

    private static final class Job {
        UUID teamStep;
        boolean soloOrder;
        int originY;
        boolean quarry;
        final WaterRoute water=new WaterRoute();
        UUID supplyOrder;
        SharedDig shared;
        final UUID maidId;
        final int breakerId;
        final ResourceKey<Level> dimension;
        final Block block;
        net.minecraft.world.item.Item targetItem;
        boolean intact;
        ItemStack checkedTool;
        /** True when the request named an ITEM (apple), not a block: count real drops, not blocks. */
        boolean collectMode;
        /** Preferred source block in collect mode (oak_leaves for apples); null = leaves only. */
        Block collectHint;
        /** Distinct target items actually obtained, used for the completion check in collect mode. */
        int obtained;
        /** Blocks broken in collect mode, for reporting ("翻了 60 格树叶才凑齐 3 个苹果"). */
        int brokenBlocks;
        final java.util.Map<Block, Boolean> dropCache = new java.util.HashMap<>();
        net.minecraft.world.item.ItemStack cacheTool = net.minecraft.world.item.ItemStack.EMPTY;
        final int radius;
        int requested;
        UUID owner;
        String workerName;
        long pauseUntil;
        final Map<net.minecraft.world.item.Item, Integer> loot = new java.util.LinkedHashMap<>();
        final Set<Long> skipped = new HashSet<>();
        JobStateGuard guard;

        BlockPos current;
        BlockPos previousMined;
        BlockPos walkStand;
        List<BlockPos> candidates;
        int candidateIndex;
        BlockPos constructionFallback;
        final Map<BlockPos, Map<BlockPos, Long>> failedStands = new java.util.HashMap<>();
        double bestWalkRemaining = Double.POSITIVE_INFINITY;
        int walkStallTicks;
        BlockState currentState;
        double progressPerTick = 1.0;
        double progress;
        int stage = -1;
        int mined;
        long ticks;
        long jobTicks;
        int moveTicks;
        double bestDistSq = Double.MAX_VALUE;
        double stuckTicks;
        int pathFailures;
        int abandons;
        int scaffolds;
        int scaffoldCooldown;
        boolean noSafePath;
        int edgeTicks;
        net.minecraft.core.Direction bridgeDirection;
        int safeTicks;
        int pillars;
        int pillarCooldown;
        int climbTicks;
        int pillarChecks;
        boolean pillarMode;
        int pillarFailures;
        BlockPos obstacle;
        double obstacleProgress;
        int obstacleStage = -1;
        int obstacles;
        int obstaclesAtTargetStart;
        boolean waitingForTool;
        int stateLogTicks;
        int idleTicks;
        int narrowHold;
        boolean digDown;
        boolean steerOnly;
        int steerTicks;
        boolean allowUnderwater;
        double digDownProgress;
        int digDownStage = -1;
        int digDownCount;
        BlockPos shaftTarget;
        Vec3 lastPos;
        boolean giveUp;
        /** Ticks to wait before rescanning for a shared member who ran out of reachable targets. */
        int rescanCooldown;
        /** Matching blocks the last scan left alone because they touch liquid and diving was not allowed. */
        int wetSkipped;

        Job(UUID maidId, int breakerId, ResourceKey<Level> dimension, Block block, int radius, int requested) {
            this.maidId = maidId;
            this.breakerId = breakerId;
            this.dimension = dimension;
            this.block = block;
            this.radius = radius;
            this.requested = requested;
        }

        void clearTarget() {
            current = null;
            walkStand = null;
            bestWalkRemaining = Double.POSITIVE_INFINITY;
            walkStallTicks = 0;
            currentState = null;
            stage = -1;
            progress = 0;
            moveTicks = 0;
            stuckTicks = 0;
            bestDistSq = Double.MAX_VALUE;
        }
    }

    /** Cancels a running mining job (used when the owner asks her to stop). */
    public static boolean stop(EntityMaid maid) {
        Job job = JOBS.get(maid.getUUID());
        if (job == null) {
            return SoloMineOrders.forget(maid.getUUID());
        }
        finish(job, maid, "好，我停下了。");
        return true;
    }

    public static boolean isBusy(UUID maidId) {
        return JOBS.containsKey(maidId);
    }

    static boolean sharedDig(UUID maidId) {
        Job job = JOBS.get(maidId);
        return job != null && job.shared != null;
    }

    static boolean runningSolo(UUID id) {
        var j=JOBS.get(id);
        return j!=null && j.soloOrder;
    }

    /** One member leaves a shared dig; the shared count stays with the remaining members. */
    static boolean stopShared(EntityMaid maid) {
        Job job = JOBS.get(maid.getUUID());
        if (job == null || job.shared == null) return false;
        finish(job, maid, "主人让我退出协作挖掘。");
        return true;
    }

    /** Long enough for every idle member to rescan (every 40 ticks) at least twice. */
    private static final int TEAM_STALL_TICKS = 100;

    /**
     * A shared member only ends her own job when the WHOLE team is stuck. If any live member still
     * has a target, the idling member keeps waiting and periodically rescans for newly exposed ore.
     */
    private static void teamStallCheck(Job job) {
        SharedDig shared = job.shared;
        if (shared == null || shared.teamGiveUp) return;
        boolean anyoneWorking = false;
        int live = 0;
        for (Job other : JOBS.values()) {
            if (other.shared == shared) {
                live++;
                // Still probing routes counts too: she may be about to get a target.
                if (other.current != null || other.candidates != null) anyoneWorking = true;
            }
        }
        if (live == 0 || anyoneWorking) {
            shared.stalledTicks = 0;
            return;
        }
        // Every idle member calls this each tick; count server ticks, not calls.
        if (LAST_SERVER != null) {
            int now = LAST_SERVER.getTickCount();
            if (now == shared.stallTick) return;
            shared.stallTick = now;
        }
        if (++shared.stalledTicks > TEAM_STALL_TICKS) {
            shared.teamGiveUp = true;
            LOGGER.info("team mining give up shared total={}/{} live={}", shared.mined, job.requested, live);
        }
    }

    /** Human-readable progress for the task_status tool and /maidtools status. */
    public static String describe(UUID maidId) {
        Job job = JOBS.get(maidId);
        if (job == null) {
            return SoloMineOrders.pending(maidId);
        }
        if (job.pauseUntil!=0) return "已暂停："+tally(job);
        if (job.collectMode) {
            return String.format("采集 %s：已获得 %d/%d 个（翻了 %d 格方块），用时 %.0f 秒",
                    job.targetItem.getDescription().getString(), job.obtained, job.requested,
                    job.brokenBlocks, job.jobTicks / 20.0);
        }
        if (job.shared != null) return "协作挖掘 " + (job.shared.anyLog ? "原木" : BuiltInRegistries.BLOCK.getKey(job.block)) + "：全队 " + job.shared.mined + "/" + job.requested + " 块，我挖了 " + job.shared.contributions.getOrDefault(maidId,0) + " 块。";
        return String.format("挖掘 %s：已挖 %d/%d 个，用时 %.0f 秒，当前目标 %s",
                BuiltInRegistries.BLOCK.getKey(job.block), job.mined, job.requested, job.jobTicks / 20.0,
                job.current == null ? "寻找中" : job.current.toShortString());
    }

    /** Blocks mined normally, or items actually obtained when collecting chance drops. */
    private static final class SharedDig {
        int mined;
        final Map<UUID,String> names=new java.util.LinkedHashMap<>();
        final Map<UUID,Integer> contributions=new java.util.HashMap<>();
        void add(Job job) {
            names.put(job.maidId,job.workerName);
            contributions.merge(job.maidId,job.mined,Integer::sum);
            job.shared=this;
        }
        boolean anyLog;
        /** Consecutive ticks with no member holding a target: the team only stops when everyone is stuck. */
        int stalledTicks;
        int stallTick = -1;
        boolean teamGiveUp;
    }

    static void linkTeamStep(EntityMaid maid, UUID step) { JOBS.get(maid.getUUID()).teamStep = step; }
    static boolean hasTeamStep(EntityMaid maid, UUID step) {
        var job = JOBS.get(maid.getUUID()); return job != null && step.equals(job.teamStep);
    }

    static String startTogether(List<EntityMaid> owned, String[] args) {
        if (args.length < 5) return "用法：---协作挖掘 方块ID 总块数 女仆名 女仆名 [更多女仆名]";
        boolean anyLog = args[1].equals("#minecraft:logs");
        var id = net.minecraft.resources.ResourceLocation.tryParse(anyLog ? "minecraft:oak_log" : args[1]);
        Block block = id == null ? Blocks.AIR : BuiltInRegistries.BLOCK.get(id);
        if (com.miao.maidtools.tool.MineBlockTool.forbidden(block)) return "未知或不可挖掘的方块："+args[1];
        int goal;
        try { goal = Integer.parseInt(args[2]); } catch (NumberFormatException e) { return "总块数须为1到256的整数。"; }
        if (goal < 1 || goal > 256) return "总块数须为1到256。";
        var members = new java.util.ArrayList<EntityMaid>();
        for (int i=3; i<args.length; i++) {
            String name = args[i];
            var matches = owned.stream().filter(m -> m.getName().getString().equals(name)).toList();
            if (matches.size()!=1) return "找不到唯一的已加载成员："+name;
            var maid = matches.getFirst();
            if (SoloMineOrders.pending(maid.getUUID())!=null) return name+"已有单人挖掘委托。要合队请说‘让某某也来帮忙’。";
            if (TeamOrder.active(maid)) return name+"已有协作订单，未派单。";
            if (members.contains(maid) || (!members.isEmpty() && members.getFirst().level()!=maid.level())) return "请指定同维度的不同女仆。";
            if (!maid.isAlive() || BusyRegistry.isBusy(maid.getUUID()) || MiningSupplies.active(maid) || TeamSupplies.assignedMiner(maid) || FoodVisit.away(maid.getUUID())) return name+"当前不能参加。";
            String reason = MaidHealing.refuseReason(maid);
            if (reason == null) reason = MaidHealing.shortage(maid);
            if (reason != null) return name+"："+reason;
            String missing = checkHarvestTool(maid, block);
            if (missing != null) return name+"："+missing+"全队未开工。";
            members.add(maid);
        }
        var shared = new SharedDig();
        shared.anyLog = anyLog;
        var started = new java.util.ArrayList<EntityMaid>();
        try {
            for (var maid : members) {
                String error = start(maid,block,32,goal,false);
                if (error != null) return error;
                shared.add(JOBS.get(maid.getUUID()));
                started.add(maid);
            }
        } finally {
            if (started.size() != members.size()) for (var maid : started) stop(maid);
        }
        return String.join("、",members.stream().map(m->m.getName().getString()).toList())+"已共同开工："+(anyLog?"原木":id)+"，全队合计挖 "+goal+" 块。";
    }

    private static int progress(Job job) {
        if (job.shared != null) return job.shared.mined;
        return job.collectMode ? job.obtained : job.mined;
    }

    private static String tally(Job j) {
        String target=j.shared!=null && j.shared.anyLog?"原木":j.block.getName().getString();
        String counts=target+" "+progress(j)+"/"+j.requested+" 块";
        if(j.shared==null) return j.workerName+"："+counts;
        var names=new java.util.StringJoiner("、");
        j.shared.names.forEach((id,name)->names.add(name+" "+j.shared.contributions.getOrDefault(id,0)+" 块"));
        return "全队"+counts+"（"+names+"）";
    }

    private static List<Job> crew(Job j) {
        if(j.shared==null) return List.of(j);
        return JOBS.values().stream().filter(other->other.shared==j.shared).toList();
    }

    /** Resolve on the server from actual active orders, not from the nearest maid's chat history. */
    public static boolean control(net.minecraft.server.level.ServerPlayer p,EntityMaid listener,String raw,boolean named) {
        var intent=DigIntent.parse(raw);
        if(intent==null || !listener.isAlive() || !listener.isOwnedBy(p) || p.isSpectator() || !p.isAlive()) return false;
        var owned=RemoteMaidChat.ownedMaids(p);
        if(intent.contextual() && (owned.stream().anyMatch(MaidSocial::guiding) || MaidSummon.awaitingConfirmation(p))
                && raw.matches(".*(?:等一下|先停一下|暂停一下|继续).*" ) && !raw.contains("挖")) return false;
        if(intent.action()==DigIntent.Action.CHANGE && intent.contextual() && !raw.contains("块")
                && owned.stream().anyMatch(m->TeamOrder.active(m)||MiningSupplies.active(m))) return false;
        var choices=new java.util.ArrayList<EntityMaid>();
        var seenTeams=new HashSet<SharedDig>();
        for(var m:owned) {
            Job j=JOBS.get(m.getUUID());
            if(j==null) {
                if(SoloMineOrders.paused(m)) choices.add(m);
            } else if((j.soloOrder || j.shared!=null) && p.getUUID().equals(j.owner)) {
                if(j.shared==null || seenTeams.add(j.shared)) choices.add(m);
            }
        }
        if(intent.action()==DigIntent.Action.LAST || choices.isEmpty() && intent.action()==DigIntent.Action.STATUS) {
            String line=SoloMineOrders.last(p.getUUID());
            VoiceOrders.say(p,listener,line.isEmpty()?"还没有已结束的按块挖掘记录。":"最近一单："+line);
            return true;
        }
        if(choices.isEmpty()) {
            if(intent.contextual()) return false;
            VoiceOrders.say(p,listener,"没有可操作的单人或共享挖掘委托。");return true;
        }
        EntityMaid worker=choices.getFirst();
        if(named) {
            var selected=JOBS.get(listener.getUUID());
            if(choices.contains(listener) || selected!=null && selected.shared!=null && p.getUUID().equals(selected.owner)) worker=listener;
            else {
                if(intent.contextual() && (MaidSocial.guiding(listener) || BusyRegistry.isBusy(listener.getUUID()))) return false;
                VoiceOrders.say(p,listener,"我没有参加这份挖掘委托，请点名正在挖掘的女仆。");return true;
            }
        } else if(choices.size()>1) {
            VoiceOrders.say(p,listener,"有多份挖掘委托，请用 --@女仆全名:内容 指定一份："+choices.stream().map(m->m.getName().getString()).toList());return true;
        }
        var job=JOBS.get(worker.getUUID());
        String reply;
        if(job==null) {
            if(intent.action()==DigIntent.Action.RESUME && (BusyRegistry.isBusy(worker.getUUID()) || TeamOrder.active(worker))) reply="还有其他任务，暂时不能恢复挖掘。";
            else if(intent.action()==DigIntent.Action.RESUME) reply=SoloMineOrders.unpark(worker);
            else if(intent.action()==DigIntent.Action.END) reply=SoloMineOrders.cancel(p,worker.getName().getString());
            else reply=SoloMineOrders.pending(worker.getUUID())+"。说‘继续挖掘’复工后可改量或加人。";
        } else reply=adjust(p,owned,job,intent);
        LOGGER.info("dig control owner={} maid={} action={} result={}",p.getUUID(),worker.getUUID(),intent.action(),reply);
        VoiceOrders.say(p,worker,reply);
        return true;
    }

    private static String adjust(net.minecraft.server.level.ServerPlayer p,List<EntityMaid> owned,Job j,DigIntent cmd) {
        var team=crew(j);
        String state=j.pauseUntil!=0?"暂停中，":"";
        if(cmd.action()==DigIntent.Action.STATUS) return state+tally(j)+"，还差 "+Math.max(0,j.requested-progress(j))+" 块。";
        if(progress(j)>=j.requested || j.shared!=null && j.shared.teamGiveUp) return "正在收工。"+tally(j);
        var live=new java.util.HashMap<UUID,EntityMaid>();
        for(var member:team) {
            var m=MaidRegistry.liveEntity(p.server,member.maidId);
            if(m==null || !m.isOwnedBy(p) || !p.getUUID().equals(member.owner)) return "成员状态变化，暂时无法调整。";
            if(FoodVisit.away(member.maidId) || !m.level().dimension().equals(member.dimension)) return "有成员离开工地，请等她返回后再调整。";
            live.put(member.maidId,m);
        }
        switch(cmd.action()) {
            case CHANGE, END -> {
                boolean end=cmd.action()==DigIntent.Action.END;
                if(!end && (cmd.total()<1 || cmd.total()>256)) return "总数须在1到256块之间，原委托未改。";
                int done=progress(j);
                if(!end) for(var member:team) {
                    member.requested=cmd.total();
                    if(member.soloOrder) SoloMineOrders.edit(member.maidId,cmd.total(),member.pauseUntil!=0);
                }
                if(end || done>=cmd.total()) {
                    for(var member:team) finish(member,live.get(member.maidId),"主人调整后收工。"+tally(member));
                    return "已收工，已挖的方块保留。"+tally(j);
                }
                return "已改总量，"+state+tally(j)+"，还差 "+(cmd.total()-done)+" 块。";
            }
            case PAUSE, RESUME -> {
                boolean pause=cmd.action()==DigIntent.Action.PAUSE;
                if(!pause && j.pauseUntil==0) return "已经在执行。"+tally(j);
                if(pause && team.stream().anyMatch(member->FoodVisit.pendingKind(live.get(member.maidId))!=null)) return "有成员正等你答复补给请求，请先处理补给。";
                long until=pause?p.server.overworld().getGameTime()+2400:0;
                for(var member:team) {
                    var m=live.get(member.maidId);
                    member.pauseUntil=until;
                    if(member.soloOrder) SoloMineOrders.edit(member.maidId,member.requested,pause);
                    if(pause) {
                        m.getNavigation().stop();
                        m.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
                        if(member.current!=null) m.level().destroyBlockProgress(member.breakerId,member.current,-1);
                        if(member.obstacle!=null) m.level().destroyBlockProgress(member.breakerId,member.obstacle,-1);
                        member.clearTarget(); member.candidates=null; member.obstacle=null;
                        member.obstacleProgress=0; member.obstacleStage=-1; member.rescanCooldown=0;
                        member.digDown=false; member.digDownProgress=0; member.digDownStage=-1;
                        member.shaftTarget=null; member.bridgeDirection=null; member.pillarMode=false;
                    }
                }
                return (pause?"已暂停，原地等两分钟。":"已继续。")+tally(j);
            }
            case JOIN, LEAVE -> {
                var m=VoiceOrders.unique(owned,cmd.member());
                if(m==null) return "没认准「"+cmd.member()+"」，请说唯一的已加载女仆名。";
                String name=m.getName().getString();
                if(cmd.action()==DigIntent.Action.LEAVE) {
                    if(j.shared==null || !live.containsKey(m.getUUID())) return name+"没有参加这份共享挖掘。";
                    stopShared(m);
                    return name+"已退出，"+(crew(j).isEmpty()?"无人继续，已收工。":"其余成员保留进度。")+tally(j);
                }
                if(live.containsKey(m.getUUID())) return name+"已经在这份委托里了。";
                if(!m.level().dimension().equals(j.dimension) || BusyRegistry.isBusy(m.getUUID()) || TeamOrder.active(m)
                        || MiningSupplies.active(m) || TeamSupplies.assignedMiner(m) || SoloMineOrders.pending(m.getUUID())!=null
                        || FoodVisit.away(m.getUUID())) return name+"不在同维度或已有任务，原委托不变。";
                if(j.allowUnderwater) return "水下许可只给了原成员，不能直接加人。";
                String error=MaidHealing.shortage(m);
                if(error==null) error=start(m,j.block,j.radius,j.requested,false,j.intact);
                if(error!=null) return name+"未加入："+error;
                var helper=JOBS.get(m.getUUID());
                if(j.shared==null) {
                    var shared=new SharedDig(); shared.mined=j.mined; shared.add(j);
                    j.soloOrder=false; SoloMineOrders.forget(j.maidId);
                }
                j.shared.add(helper); helper.pauseUntil=j.pauseUntil;
                if(helper.pauseUntil!=0) {
                    m.getNavigation().stop();
                    m.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
                }
                helper.targetItem=j.targetItem; j.shared.stalledTicks=0;
                return name+"已加入，"+state+tally(j)+"。已转为共享挖掘，退出世界后不续作。";
            }
            default -> throw new IllegalStateException("Unexpected dig control");
        }
    }

    /**
     * @return null if the job started, otherwise a message for the model (she is busy elsewhere).
     */
    public static String startSolo(EntityMaid maid, Block block, int radius, int requested, boolean underwater, boolean intact) {
        if (maid.getOwnerUUID() == null) return "需要主人委托才能保存挖掘任务。";
        if (SoloMineOrders.pending(maid.getUUID()) != null) return "已有未完成的挖掘委托；要换目标请先让我停止任务。";
        String error = resumeSolo(maid, block, radius, requested, underwater, 0, intact);
        if (error == null) SoloMineOrders.begin(maid, block, radius, requested, underwater, intact);
        return error;
    }

    static String resumeSolo(EntityMaid maid, Block block, int radius, int total, boolean underwater, int mined, boolean intact) {
        String error = start(maid, block, radius, total, underwater, intact);
        if (error == null) {
            Job job = JOBS.get(maid.getUUID());
            job.soloOrder = true;
            job.mined = mined;
            var saved=SoloMineOrders.snapshot(maid.getUUID());
            if(!saved.isEmpty()){
                job.jobTicks=Math.clamp(saved.getLong("elapsed"),0L,(long)maxJobTicks());
                if(saved.contains("originY"))job.originY=saved.getInt("originY");
                var loot=saved.getCompound("loot");
                for(String key:loot.getAllKeys()){
                    var id=net.minecraft.resources.ResourceLocation.tryParse(key);
                    if(id!=null && BuiltInRegistries.ITEM.containsKey(id) && loot.getInt(key)>0)job.loot.put(BuiltInRegistries.ITEM.get(id),loot.getInt(key));
                }
            }
        }
        return error;
    }

    static boolean preserveByDefault(Block block) {
        return block == Blocks.MYCELIUM || block == Blocks.GRASS_BLOCK || block == Blocks.PODZOL
                || block == Blocks.CRIMSON_NYLIUM || block == Blocks.WARPED_NYLIUM
                || block == Blocks.GLASS || block == Blocks.GLASS_PANE || block == Blocks.BEE_NEST
                || block == Blocks.ICE || block == Blocks.PACKED_ICE || block == Blocks.BLUE_ICE
                || block instanceof net.minecraft.world.level.block.StainedGlassBlock
                || block instanceof net.minecraft.world.level.block.StainedGlassPaneBlock
                || DropQuery.isLeaves(block.defaultBlockState());
    }

    static String checkHarvestTool(EntityMaid maid, Block block) {
        return checkHarvestTool(maid,block,false);
    }

    public static String checkHarvestTool(EntityMaid maid, Block block, boolean intact) {
        if (!intact && !preserveByDefault(block)) return null;
        var state=block.defaultBlockState();
        if (!(maid.level() instanceof ServerLevel level) || block.asItem()==Items.AIR) return "无法确认这个方块的原物品，未开工。";
        if (MaidInventory.keepsBlock(maid,level,maid.blockPosition(),state,ItemStack.EMPTY)) return null;
        var slots = MaidInventory.carried(maid);
        for (int i=0; i<slots.getSlots(); i++) {
            var tool=slots.getStackInSlot(i);
            if (!tool.isEmpty() && MaidInventory.keepsBlock(maid,level,maid.blockPosition(),state,tool)) return null;
        }
        String hint=DropQuery.isLeaves(state)?"请准备剪刀或精准采集工具。":
                block==Blocks.GRASS_BLOCK || block==Blocks.PODZOL || block==Blocks.MYCELIUM ? "普通挖掘只会掉泥土，请准备精准采集工具。":
                preserveByDefault(block) || block==Blocks.MELON || block==Blocks.STONE ? "请准备带精准采集的合适工具。":
                "请检查工具等级、精准采集附魔和方块掉落条件。";
        String reason = "我现在无法完整采下「"+block.getName().getString()+"」，未开工。"+hint;
        TaskStatus.askOwner(maid, reason);
        LOGGER.info("mine refused maid={} block={} missing=intact_drop", maid.getUUID(), BuiltInRegistries.BLOCK.getKey(block));
        MaidActionManager.result(maid,false);
        return reason;
    }

    public static String start(EntityMaid maid, Block block, int radius, int requested, boolean allowUnderwater) {
        return start(maid,block,radius,requested,allowUnderwater,false);
    }

    private static String start(EntityMaid maid, Block block, int radius, int requested, boolean allowUnderwater, boolean intact) {
        String missing = checkHarvestTool(maid,block,intact);
        if (missing != null) return missing;
        String busy = BusyRegistry.tryClaim(maid.getUUID(), BusyRegistry.MINING);
        if (busy != null) {
            return busy;
        }
        // Pre-flight: a wounded maid used to be accepted and then aborted after ZERO ticks with a
        // bare "我受伤太重了", which looked like the tool simply did not work (bamboo gathering).
        String hurt = MaidHealing.refuseReason(maid);
        if (hurt != null) {
            BusyRegistry.release(maid.getUUID(), BusyRegistry.MINING);
            return hurt;
        }
        Job job = new Job(maid.getUUID(), maid.getId(), maid.level().dimension(), block, radius, requested);
        job.originY=maid.blockPosition().getY();
        job.quarry=block==Blocks.STONE || block==Blocks.COBBLESTONE || block==Blocks.DEEPSLATE || block==Blocks.COBBLED_DEEPSLATE
                || block==Blocks.DIRT || block==Blocks.SAND || block==Blocks.GRAVEL || block==Blocks.NETHERRACK || block==Blocks.END_STONE;
        job.owner=maid.getOwnerUUID();
        job.workerName=maid.getName().getString();
        job.allowUnderwater = allowUnderwater;
        if (maid.level() instanceof ServerLevel startLevel) {
            job.intact = intact || preserveByDefault(block);
            job.targetItem = job.intact ? block.asItem() : primaryDropItem(startLevel, maid, block);
        } else {
            job.targetItem = block.asItem();
        }
        // Guard first: if acquiring it throws, there is no half-registered job to clean up.
        job.guard = JobStateGuard.acquire(maid);
        JOBS.put(maid.getUUID(), job);
        LOGGER.info("mine job start maid={} block={} requested={} radius={} homeModeNow={} intact={}",
                maid.getUUID(), BuiltInRegistries.BLOCK.getKey(block), requested, radius,
                maid.isHomeModeEnable(),job.intact);
        return null;
    }

    /**
     * Collect a chance-dropped ITEM (apple, sapling, a modded rare drop) instead of a block.
     *
     * The block is only a hint: when null, any block that can yield the item counts (oak leaves,
     * dark oak leaves...). Completion is based on how many of the item she ACTUALLY picked up, so
     * dry rolls no longer advance the counter.
     */
    public static String startCollect(EntityMaid maid, net.minecraft.world.item.Item item,
            Block hint, int radius, int requested, boolean allowUnderwater) {
        String busy = BusyRegistry.tryClaim(maid.getUUID(), BusyRegistry.MINING);
        if (busy != null) {
            return busy;
        }
        String hurt = MaidHealing.refuseReason(maid);
        if (hurt != null) {
            BusyRegistry.release(maid.getUUID(), BusyRegistry.MINING);
            return hurt;
        }
        // A null block would break the "exact requested block" check, so use a sentinel that never
        // matches a real block; candidate selection then relies on DropQuery alone.
        Job job = new Job(maid.getUUID(), maid.getId(), maid.level().dimension(),
                hint == null ? net.minecraft.world.level.block.Blocks.BEDROCK : hint,
                radius, requested);
        job.allowUnderwater = allowUnderwater;
        job.collectMode = true;
        job.targetItem = item;
        job.collectHint = hint;
        job.guard = JobStateGuard.acquire(maid);
        JOBS.put(maid.getUUID(), job);
        LOGGER.info("collect-by-item job start maid={} item={} hint={} requested={} radius={}",
                maid.getUUID(), BuiltInRegistries.ITEM.getKey(item),
                hint == null ? "any" : BuiltInRegistries.BLOCK.getKey(hint), requested, radius);
        return null;
    }

    public static void onServerTick(MinecraftServer server) {
        LAST_SERVER = server;
        if (JOBS.isEmpty()) {
            return;
        }
        for (Job job : List.copyOf(JOBS.values())) {
            try {
                tickJob(server, job);
            } catch (Exception exception) {
                LOGGER.error("mining job failed", exception);
                finish(job, null, "挖掘时出错：" + exception.getMessage());
            }
        }
    }

    public static void shutdown(MinecraftServer server, String reason) {
        LAST_SERVER = server;
        for (Job job : List.copyOf(JOBS.values())) {
            if (job.soloOrder && SoloMineOrders.pending(job.maidId) != null) {
                suspendSolo(server,job,MaidRegistry.liveEntity(server,job.maidId));
            } else finish(job, null, reason);
        }
        LAST_SERVER = null;
    }

    static void onLeave(net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel) || !(event.getEntity() instanceof EntityMaid maid)) return;
        var reason = maid.getRemovalReason();
        if (reason == null) return;
        Job job = JOBS.get(maid.getUUID());
        if (reason.shouldDestroy()) {
            SoloMineOrders.forget(maid.getUUID());
            if (job != null && job.soloOrder) finish(job, maid, "女仆已移除，结束挖掘。");
            return;
        }
        if (job == null || !job.soloOrder || reason != net.minecraft.world.entity.Entity.RemovalReason.UNLOADED_TO_CHUNK) return;
        suspendSolo(maid.getServer(),job,maid);
    }

    private static void suspendSolo(MinecraftServer server, Job job, EntityMaid maid) {
        if (!JOBS.remove(job.maidId,job)) return;
        SoloMineOrders.checkpoint(job.maidId,job.jobTicks,job.originY,job.loot);
        if (maid != null && !FoodVisit.away(job.maidId) && maid.level().dimension().equals(job.dimension)) {
            SoloMineOrders.progress(maid,job.mined);
            if(job.pauseUntil==0) SchedulePosGuard.pinTo(maid);
        }
        if(job.pauseUntil!=0) job.guard.release(server,maid);
        else job.guard.suspend(server);
        BusyRegistry.release(job.maidId,BusyRegistry.MINING);
        LOGGER.info("solo mining suspended maid={} progress={}/{}",job.maidId,job.mined,job.requested);
    }

    private static void tickJob(MinecraftServer server, Job job) {
        if (FoodVisit.away(job.maidId)) return;
        ServerLevel level = server.getLevel(job.dimension);
        if (level == null) {
            finish(job, null, "这个维度不存在了。");
            return;
        }
        EntityMaid maid = level.getEntity(job.maidId) instanceof EntityMaid found ? found : null;
        if (maid == null || !maid.isAlive()) {
            finish(job, maid, "我不在那边了，停止挖掘。");
            return;
        }
        // NOTE: do NOT call Brain#stopAll here. TLM's MaidNavigationManager resets the maid's
        // navigation whenever the brain has no WALK_TARGET memory, so wiping the brain every tick
        // erased our own path and the maid barely moved. We now feed WALK_TARGET instead (walkTo).
        if (progress(job) >= job.requested) {
            finish(job, maid, buildResult(job));
            return;
        }
        if(job.pauseUntil!=0) {
            if(server.overworld().getGameTime()>=job.pauseUntil) {
                if(job.soloOrder) {
                    suspendSolo(server,job,maid);
                    TaskStatus.askOwner(maid,"已等待两分钟，保留单人进度并恢复原模式。说‘继续挖掘’可以复工。");
                } else {
                    finish(job,maid,"协作暂停超过两分钟，已收工。");
                    TaskStatus.askOwner(maid,"协作暂停超过两分钟，已收工。"+tally(job));
                }
            } else if(maid.tickCount%10==0) {
                maid.getNavigation().stop();
                maid.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
                JobStateGuard.pinTo(maid);
            }
            return;
        }
        if (job.shared != null && job.shared.teamGiveUp) {
            finish(job, maid, buildResult(job));
            return;
        }
        if (job.giveUp) {
            if (job.shared != null) {
                // One member running out of reachable blocks must not strand the team: she waits
                // and rescans, and only the team-level stall check ends everyone together.
                job.giveUp = false;
                job.rescanCooldown = 40;
                teamStallCheck(job);
                return;
            }
            finish(job, maid, buildResult(job));
            return;
        }
        if(maid.isInWater() && (!job.allowUnderwater || maid.getAirSupply()<100
                || job.current!=null && !isUnderwater(level,job.current))) {
            job.guard.tick(maid);
            if(maid.tickCount%10==0) JobStateGuard.pinTo(maid);
            if(!job.water.swim(maid,job.walkStand!=null?job.walkStand:job.current!=null?job.current:
                    maid.getOwner()!=null?maid.getOwner().blockPosition():maid.blockPosition())) {
                TaskStatus.askOwner(maid,"水流太强或岸边不可达，先结束挖掘，请带我上岸。");
                finish(job,maid,"找不到可达岸边。");
            }
            return;
        }
        if(!maid.isInWater())job.water.clear();
        if (MaidHealing.shortage(maid) != null) {
            maid.getNavigation().stop();
            return;
        }
        if (job.guard != null) {
            job.guard.tick(maid);
        }
        if (job.jobTicks % 10 == 0) {
            JobStateGuard.pinTo(maid);
        }

        // Safety net: she can wander over cliffs while pathing. Slow falling removes fall damage
        // (so repeated falls cannot kill her) and we abort the job when she is badly hurt.
        // Slow falling only while she is actually dropping fast: a permanent effect made her hover
        // after leaving a ledge, which confused both pathing and scaffolding.
        if (job.jobTicks % 20 == 0 && !maid.onGround() && maid.getDeltaMovement().y < -0.35) {
            maid.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, 100, 0, false, false, false));
        }
        // Hurt? Eat something first. Only a maid who is BOTH badly hurt AND out of food gives up;
        // gathering is not combat, so the threshold is lower than CombatManager's.
        MaidHealing.tick(maid);
        if (MaidHealing.tooHurtForWork(maid) && !MaidHealing.hasFood(maid)) {
            if (!MiningSupplies.active(maid)) TaskStatus.askOwner(maid,"我受伤了，背包里没有食物，请帮我补一些。");
            finish(job, maid, String.format("我伤得太重了（血量 %.1f/%.1f），背包里也没吃的了，先停下。",
                    maid.getHealth(), maid.getMaxHealth()));
            return;
        }
        if (!TaskOutput.bound(maid) && !hasDropSpace(maid)) {
            TaskStatus.askOwner(maid,"背包满了，请腾些位置再让我挖。");
            finish(job, maid, "背包满了，先停下。（背包 " + maid.getMaidInv().getSlots() + " 格全部占满）");
            return;
        }

        if (job.rescanCooldown > 0) {
            // A shared member is idle but still on task: do not tick the job clock while she waits.
            job.rescanCooldown--;
            if (job.shared != null) teamStallCheck(job);
            return;
        }
        if (!job.waitingForTool && ++job.jobTicks > maxJobTicks()) {
            finish(job, maid, "挖太久了，先停一下。" + buildResult(job));
            return;
        }
        if (job.current == null && !pickTarget(job, level, maid)) {
            if (job.candidates != null) return; // continue probing routes next tick
            if (job.shared != null) {
                // Out of reachable blocks near her: wait for teammates instead of reverting to follow.
                job.rescanCooldown = 40;
                teamStallCheck(job);
                return;
            }
            finish(job, maid, buildResult(job));
            return;
        }

        BlockPos pos = job.current;
        if(job.quarry && !quarryTarget(job,maid.blockPosition(),pos)){
            level.destroyBlockProgress(job.breakerId,pos,-1);job.clearTarget();return;
        }
        BlockState now = level.getBlockState(pos);
        boolean wasWaiting = job.waitingForTool;
        job.waitingForTool = false;
        // Validate by DROP, not by block id: since targeting became drop-based she may legitimately
        // chase a variant block (deepslate iron ore while "raw iron" was requested). The old
        // block-id check rejected it, cleared the target and re-picked the very same block forever.
        if (now.isAir() || !(now.is(job.block) && !job.collectMode || dropsTarget(job, level, maid, now))) {
            job.clearTarget();
            return;
        }

        if (job.intact && (job.checkedTool==null || !ItemStack.isSameItemSameComponents(job.checkedTool,maid.getMainHandItem()) || now!=job.currentState)) {
            MaidInventory.equipBestForDrops(maid,level,pos,now,null,true);
            if (!MaidInventory.keepsBlock(maid,level,pos,now,maid.getMainHandItem())) {
                stopPreserved(job,level,maid,pos);
                return;
            }
            job.checkedTool=maid.getMainHandItem().copy();
            job.currentState=now;
            job.progressPerTick=progressPerTick(now,level,pos,maid.getMainHandItem(),maid);
        }
        // Glowing outline around whatever block she is heading for (refreshed twice per second).
        if (now.requiresCorrectToolForDrops() && !maid.getMainHandItem().isCorrectToolForDrops(now)) {
            if (!wasWaiting || maid.tickCount % 10 == 0) MaidInventory.equipBestForDrops(maid, level, pos, now, job.collectMode ? job.targetItem : null);
            if (!maid.getMainHandItem().isCorrectToolForDrops(now)) {
                job.waitingForTool = true;
                maid.getNavigation().stop();
                maid.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
                if (!wasWaiting || maid.tickCount % 10 == 0) FoodVisit.offerTool(maid, now);
                return;
            }
        }
        if (now.requiresCorrectToolForDrops()) job.progressPerTick = progressPerTick(now, level, pos, maid.getMainHandItem(), maid);
        if (job.jobTicks % 10 == 0) {
            TargetHighlighter.highlight(level, pos);
        }

        // Suffocation guard: sand / gravel (and other falling blocks) can drop onto her head while
        // she tunnels, plugging the block above her and dealing suffocation damage. Dig straight up
        // to clear it before anything else — this is the recovery path for every "buried" scenario.
        BlockPos headPos = maid.blockPosition().above();
        BlockState headState = level.getBlockState(headPos);
        if (!headState.getCollisionShape(level, headPos).isEmpty()
                && headState.getDestroySpeed(level, headPos) >= 0.0F
                && !(PlacedBlockTracker.isPlayerPlaced(level.dimension(), headPos)
                        && !PlacedBlockTracker.isMaidBuilt(level.dimension(), headPos))) {
            job.obstacle = headPos.immutable();
            digObstacle(job, level, maid);
            return;
        }

        // Give up on a target that needs an absurd amount of bridging: she would run out of blocks
        // (and of job time) long before reaching it.
        if (job.scaffolds >= 48 && maid.distanceToSqr(Vec3.atCenterOf(pos)) > 16.0 * 16.0) {
            job.abandons++;
            LOGGER.info("mine job abandon target {} (too much bridging, bridged={} abandons={} dist={})",
                    pos, job.scaffolds, job.abandons,
                    String.format("%.1f", Math.sqrt(maid.distanceToSqr(Vec3.atCenterOf(pos)))));
            skipAround(job, pos);
            job.clearTarget();
            job.bridgeDirection = null;
            if (job.abandons >= 8) {
                job.giveUp = true;
            }
            return;
        }
        // Wedge detection: if she has not moved at all for 40 ticks she is stuck inside blocks
        // (usually her own upward tunnel). Free her before the job burns through abandons.
        if (job.lastPos == null || job.lastPos.distanceToSqr(maid.position()) > 0.0025) {
            job.lastPos = maid.position();
            job.idleTicks = 0;
        } else if (++job.idleTicks > 40 && job.walkStand == null && job.obstacle == null && job.progress == 0) {
            freeWedged(job, level, maid);
        }

        double distSq = maid.distanceToSqr(Vec3.atCenterOf(pos));
        // Periodic heartbeat: without this a silently frozen job leaves no trace in the log.
        if (++job.stateLogTicks % 100 == 0) {
            LOGGER.info("mine job state maid={} target={} dist={} edge={} stuck={} noSafePath={} pillarMode={} "
                            + "scaffolds={} pillars={} obstacles={} obstacle={} hasBlock={} bridge={} pos={}",
                    maid.getUUID(), pos, String.format("%.1f", Math.sqrt(distSq)), job.edgeTicks,
                    job.stuckTicks, job.noSafePath, job.pillarMode, job.scaffolds, job.pillars,
                    job.obstacles, job.obstacle, Scaffolder.hasBuildingBlock(maid),
                    job.bridgeDirection, maid.blockPosition());
        }
        if (distSq > REACH * REACH || !visible(level, maid, maid.getEyePosition(), pos)) {
            if (job.walkStand != null) {
                var nav = maid.getNavigation();
                var active = nav.getPath();
                if (active != null && !active.isDone() && job.walkStand.equals(active.getTarget())) {
                    double remaining = active.getNodeCount() - active.getNextNodeIndex()
                            + Math.min(1, maid.position().distanceTo(active.getNextEntityPos(maid)));
                    if (remaining < job.bestWalkRemaining - 0.1) {
                        job.bestWalkRemaining = remaining;
                        job.walkStallTicks = 0;
                    }
                }
                ++job.walkStallTicks;
                if (++job.moveTicks % MOVE_REPATH_TICKS == 1 || nav.isDone()) {
                    var route = job.allowUnderwater?nav.createPath(job.walkStand, 0):WaterRoute.landPath(maid,Set.of(job.walkStand));
                    if (job.walkStallTicks >= 80 || !usableWalk(route,level,job.allowUnderwater)
                            || maid.blockPosition().equals(job.walkStand) || !nav.moveTo(route, WALK_SPEED)) {
                        BlockPos rejected = job.walkStand;
                        job.failedStands.computeIfAbsent(pos, ignored -> new java.util.HashMap<>())
                                .put(rejected, job.jobTicks + 200);
                        nav.stop();
                        maid.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
                        job.walkStand = walkingStand(level, maid, pos, job);
                        job.walkStallTicks = 0;
                        job.bestWalkRemaining = Double.POSITIVE_INFINITY;
                        job.moveTicks = 0;
                        LOGGER.debug("mine walk recovery target={} rejected={} next={}", pos, rejected, job.walkStand);
                        if (job.walkStand == null) job.clearTarget();
                        return;
                    }
                    maid.getBrain().setMemory(MemoryModuleType.WALK_TARGET, new WalkTarget(job.walkStand, 1F, 0));
                }
                return;
            }
            if (distSq <= REACH * REACH) {
                var hit = sightRay(level,maid,maid.getEyePosition(),pos);
                BlockPos blocker = hit.getBlockPos();
                if (!blocker.equals(pos) && canDigTunnel(level,blocker,job.block)
                        && !blocker.equals(maid.blockPosition().below())) {
                    if (!blocker.equals(job.obstacle)) {
                        job.obstacle = blocker;
                        job.obstacleProgress = 0;
                        job.obstacleStage = -1;
                    }
                    digObstacle(job,level,maid);
                    return;
                }
            }
            walkTo(job, level, maid, pos, distSq);
            return;
        }

        // Pin her in place while mining: any leftover navigation/momentum walks her off a 1-wide
        // bridge at high altitude.
        maid.getNavigation().stop();
        Vec3 mineHold = maid.getDeltaMovement();
        maid.setDeltaMovement(0.0, mineHold.y, 0.0);
        try {
            maid.getBrain().setMemory(MemoryModuleType.WALK_TARGET,
                    new WalkTarget(Vec3.atBottomCenterOf(maid.blockPosition()), 0.0F, 1));
        } catch (Exception ignored) {
            // memory write may fail during transitions
        }
        job.moveTicks = 0;
        job.stuckTicks = 0;
        job.bestDistSq = Double.MAX_VALUE;

        maid.getLookControl().setLookAt(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
        if (job.ticks % 5 == 0) {
            maid.swing(InteractionHand.MAIN_HAND, true);
        }

        job.ticks++;
        job.progress += job.progressPerTick*PersonalTaste.speed(maid,job.collectMode?BusyRegistry.COLLECT:BusyRegistry.MINING);
        int newStage = (int) Math.min(9.0, Math.floor(job.progress * 10.0));
        if (newStage != job.stage) {
            job.stage = newStage;
            level.destroyBlockProgress(job.breakerId, pos, newStage);
        }
        if (job.progress >= 1.0) {
            completeBlock(job, level, maid, pos);
        }
    }

    /**
     * Scaffolding is only worth it in two deadly situations (and only when no safe path exists):
     *  1) lava sits between her and the target,
     *  2) the vertical gap exceeds the fall-damage threshold (>3 blocks).
     */
    private static boolean scaffoldWorthTrying(ServerLevel level, EntityMaid maid, BlockPos target) {
        double dy = target.getY() - maid.getY();
        if (Math.abs(dy) > 3.0) {
            return true;
        }
        return lavaBetween(level, maid, target);
    }

    /** Samples the straight corridor between the maid and the target for lava. */
    private static boolean lavaBetween(ServerLevel level, EntityMaid maid, BlockPos target) {
        double dx = target.getX() - maid.getX();
        double dz = target.getZ() - maid.getZ();
        int steps = (int) Math.min(12, Math.ceil(Math.sqrt(dx * dx + dz * dz)));
        if (steps < 1) {
            return false;
        }
        int baseY = (int) Math.floor(maid.getY());
        for (int i = 1; i <= steps; i++) {
            double t = (double) i / steps;
            int x = (int) Math.floor(maid.getX() + dx * t);
            int z = (int) Math.floor(maid.getZ() + dz * t);
            for (int offsetY = -2; offsetY <= 1; offsetY++) {
                BlockPos sample = new BlockPos(x, baseY + offsetY, z);
                if (level.getBlockState(sample).getFluidState()
                        .is(net.minecraft.tags.FluidTags.LAVA)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean visible(ServerLevel level, EntityMaid maid, Vec3 eyes, BlockPos target) {
        return sightRay(level,maid,eyes,target).getBlockPos().equals(target);
    }

    private static net.minecraft.world.phys.BlockHitResult sightRay(ServerLevel level, EntityMaid maid, Vec3 eyes, BlockPos target) {
        return level.clip(new net.minecraft.world.level.ClipContext(eyes, Vec3.atCenterOf(target),
                net.minecraft.world.level.ClipContext.Block.OUTLINE, net.minecraft.world.level.ClipContext.Fluid.NONE, maid));
    }

    private static boolean usableWalk(net.minecraft.world.level.pathfinder.Path path, ServerLevel level, boolean allowWater) {
        if (path == null || !path.canReach() || !isCliffSafe(path)) return false;
        for (int i = 0; i < path.getNodeCount(); i++) {
            var fluid = level.getFluidState(path.getNodePos(i));
            if (!fluid.isEmpty() && !(allowWater && fluid.is(net.minecraft.tags.FluidTags.WATER))) return false;
        }
        return true;
    }

    private static boolean exposed(ServerLevel level, BlockPos target) {
        for (var face : net.minecraft.core.Direction.values()) {
            if (!level.getBlockState(target.relative(face)).canOcclude()) return true;
        }
        return false;
    }

    private static BlockPos walkingStand(ServerLevel level, EntityMaid maid, BlockPos target, Job job) {
        if (maid.distanceToSqr(Vec3.atCenterOf(target)) <= REACH * REACH && visible(level, maid, maid.getEyePosition(), target)) return maid.blockPosition();
        if (!exposed(level, target)) return null;
        Set<BlockPos> stands = new HashSet<>();
        var rejected = job.failedStands.get(target);
        if (rejected != null) rejected.values().removeIf(until -> until <= job.jobTicks);
        for (var p : BlockPos.betweenClosed(target.offset(-4,-4,-4), target.offset(4,4,4))) {
            if (rejected != null && rejected.containsKey(p)) continue;
            Vec3 feet = Vec3.atBottomCenterOf(p);
            if (feet.distanceToSqr(Vec3.atCenterOf(target)) > REACH * REACH || !level.isLoaded(p)
                    || !level.getBlockState(p.below()).isFaceSturdy(level,p.below(),net.minecraft.core.Direction.UP)
                    || !level.getFluidState(p).isEmpty() || !level.getBlockState(p).getCollisionShape(level,p).isEmpty()
                    || !level.getBlockState(p.above()).getCollisionShape(level,p.above()).isEmpty()) continue;
            if (visible(level,maid,feet.add(0,maid.getEyeHeight(),0),target)) stands.add(p.immutable());
        }
        if (stands.isEmpty()) return null;
        if(!job.allowUnderwater){
            var land=WaterRoute.landPath(maid,stands);
            return land==null?null:land.getTarget();
        }
        var nav = maid.getNavigation();
        var path = nav.createPath(stands,0);
        if (path != null && !stands.contains(path.getTarget())) {
            // Vanilla returns her CURRENT route whenever its cached goal is in the requested set, and
            // neighbouring targets share stands, so that route can lead somewhere else entirely.
            nav.stop();
            path = nav.createPath(stands,0);
        }
        return usableWalk(path,level,job.allowUnderwater) && stands.contains(path.getTarget()) ? path.getTarget() : null;
    }

    /** First natural, breakable block between her and the target that blocks the way. */
    private static BlockPos findObstacle(ServerLevel level, EntityMaid maid, BlockPos targetPos,
            net.minecraft.world.level.block.Block targetBlock) {
        net.minecraft.core.Direction direction = net.minecraft.core.Direction.getNearest(
                targetPos.getX() - maid.getX(), 0.0, targetPos.getZ() - maid.getZ());
        if (direction == null || direction.getAxis().isVertical()) {
            return null;
        }
        // Always dig a 2-high tunnel: her model needs two passable cells (feet + head) or she gets
        // wedged in a 1-block hole. A column is only touched when BOTH cells can be cleared.
        BlockPos feet = maid.blockPosition();
        for (int step = 1; step <= 2; step++) {
            BlockPos base = feet.relative(direction, step);
            BlockPos head = base.above();
            if (base.equals(feet) || head.equals(feet) || base.equals(feet.above())) {
                continue;   // never dig the space she stands in
            }
            boolean baseSolid = !level.getBlockState(base).getCollisionShape(level, base).isEmpty();
            boolean headSolid = !level.getBlockState(head).getCollisionShape(level, head).isEmpty();
            if (baseSolid && !canDigTunnel(level, base, targetBlock)) {
                continue;
            }
            if (headSolid && !canDigTunnel(level, head, targetBlock)) {
                continue;   // would leave only one passable cell -> wedge
            }
            if (level.getBlockState(base.below()).getCollisionShape(level, base.below()).isEmpty()) {
                continue;   // keep a floor under the tunnel
            }
            if (baseSolid) {
                return base.immutable();
            }
            if (headSolid) {
                return head.immutable();
            }
        }
        return null;
    }

    private static boolean canDigTunnel(ServerLevel level, BlockPos pos, net.minecraft.world.level.block.Block targetBlock) {
        BlockState state = level.getBlockState(pos);
        if (state.hasBlockEntity()) {
            return false;
        }
        if (state.is(targetBlock)) {
            return false;   // handled by the mining phase
        }
        if (PlacedBlockTracker.isPlayerPlaced(level.dimension(), pos)) {
            return false;   // never dig player builds
        }
        float hardness = state.getDestroySpeed(level, pos);
        return hardness >= 0.0F && hardness <= 12.0F;
    }

    private static void digObstacle(Job job, ServerLevel level, EntityMaid maid) {
        BlockPos pos = job.obstacle;
        if (pos == null) {
            return;
        }
        BlockState state = level.getBlockState(pos);
        if (state.getCollisionShape(level, pos).isEmpty() || state.hasBlockEntity()) {
            job.obstacle = null;
            job.obstacleProgress = 0.0;
            job.obstacleStage = -1;
            return;
        }
        maid.getNavigation().stop();
        maid.getLookControl().setLookAt(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
        if (job.jobTicks % 5 == 0 || job.obstacleStage < 0) {
            maid.swing(net.minecraft.world.InteractionHand.MAIN_HAND, true);
        }
        job.obstacleProgress += progressPerTick(state, level, pos, maid.getMainHandItem(), maid);
        int stage = (int) Math.min(9.0, Math.floor(job.obstacleProgress * 10.0));
        if (stage != job.obstacleStage) {
            job.obstacleStage = stage;
            level.destroyBlockProgress(job.breakerId, pos, stage);
        }
        if (job.obstacleProgress < 1.0) {
            return;
        }
        java.util.List<ItemStack> drops = net.minecraft.world.level.block.Block.getDrops(state, level, pos,
                level.getBlockEntity(pos), maid, maid.getMainHandItem());
        if (!level.destroyBlock(pos, false)) return;
        MaidHealing.worked(maid);
        for (ItemStack drop : drops) {
            TaskOutput.give(maid, drop);
        }
        job.obstacles++;
        job.obstacle = null;
        job.obstacleProgress = 0.0;
        job.obstacleStage = -1;
        job.pathFailures = 0;
        LOGGER.info("tunnel maid={} broke={} at={} target={} total={}", maid.getUUID(),
                BuiltInRegistries.BLOCK.getKey(state.getBlock()), pos, job.current, job.obstacles);
    }
    /** Nearest dry, standable block — used to escape flowing water before resuming the job. */
    /** Highest water block in the column above an underwater target (her dive entry point). */
    private static BlockPos waterSurfaceAbove(ServerLevel level, BlockPos target) {
        BlockPos probe = target.above();
        BlockPos last = null;
        for (int i = 0; i < 48; i++) {
            var state = level.getBlockState(probe);
            if (state.getFluidState().is(net.minecraft.tags.FluidTags.WATER)) {
                last = probe.immutable();
            } else if (last != null) {
                break;
            }
            probe = probe.above();
        }
        return last;
    }

    /** Direct move-controller steering without navigation (used to walk/dive into water). */
    private static void steerTowards(EntityMaid maid, Vec3 goal) {
        try {
            maid.getMoveControl().setWantedPosition(goal.x, goal.y, goal.z, 1.0);
        } catch (Exception ignored) {
            // ignore
        }
    }

    private static void walkTo(Job job, ServerLevel level, EntityMaid maid, BlockPos pos, double distSq) {
        PathNavigation navigation = maid.getNavigation();
        if (job.scaffoldCooldown > 0) {
            // Stand still for a moment after placing a block (mob version of sneaking).
            job.scaffoldCooldown--;
            navigation.stop();
            return;
        }
        // Water first: ground navigation / MoveControl cannot swim, so when she is submerged we must
        // hand control to TLM's water navigation and never touch her motion.
        if(maid.isInLava()){finish(job,maid,"遇到岩浆，停止挖掘。");return;}
        if (maid.isInWater()) {
            job.edgeTicks = 0;
            PathNavigation waterNavigation = maid.getNavigationManager().getWaterNavigation();
            // If the ore itself is under water, dive to it instead of escaping to the shore.
            boolean diveToOre = job.current != null
                    && (!level.getBlockState(job.current).getFluidState().isEmpty()
                    || !level.getBlockState(job.current.above()).getFluidState().isEmpty());
            if (!diveToOre) {
                if(!job.water.swim(maid,pos))finish(job,maid,"水路不可达，停止挖掘。");
                return;
            }
            // TLM's MaidNavigationManager drops any navigation whose brain has no WALK_TARGET, so the
            // water branch must feed it every tick exactly like the land branch does.
            try {
                maid.getBrain().setMemory(MemoryModuleType.WALK_TARGET,
                        new WalkTarget(new Vec3(pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5),
                                1.0F, 1));
            } catch (Exception ignored) {
                // memory write may fail during transitions
            }
            if (job.moveTicks % MOVE_REPATH_TICKS == 0 || waterNavigation.isDone()) {
                waterNavigation.moveTo(pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5, 1.0);
            }
            job.moveTicks++;
            if (distSq < job.bestDistSq - 0.25) {
                job.bestDistSq = distSq;
                job.stuckTicks = 0;
                job.pathFailures = 0;
            } else if (++job.stuckTicks > STUCK_ABANDON_TICKS) {
                job.abandons++;
                LOGGER.info("mine job abandon target {} (inWater={} abandons={} maidPos={})",
                        pos, maid.isInWater(), job.abandons, maid.blockPosition());
                skipAround(job, pos);
                waterNavigation.stop();
                job.clearTarget();
                if (job.abandons >= 8) {
                    job.giveUp = true;
                }
            }
            return;
        }

        if (job.pillarCooldown > 0) {
            // Standing on a 1x1 pillar: any horizontal input walks her off it, so hold her still.
            job.pillarCooldown--;
            navigation.stop();
            Vec3 hold = maid.getDeltaMovement();
            maid.setDeltaMovement(0.0, hold.y, 0.0);
            try {
                maid.getBrain().setMemory(MemoryModuleType.WALK_TARGET,
                        new WalkTarget(Vec3.atBottomCenterOf(maid.blockPosition()), 0.0F, 1));
            } catch (Exception ignored) {
                // memory write may fail during transitions
            }
            return;
        }
        // Climbing assist: a mob only climbs while it is inside a climbable block and moving up with
        // input, so we drive the vertical motion ourselves and hop sideways when the ladder ends.
        if (maid.onClimbable() && !maid.isInWater()) {
            double dy = pos.getY() - maid.getY();
            if (dy > 0.3) {
                BlockPos head = maid.blockPosition().above();
                if (!level.getBlockState(head).canBeReplaced()) {
                    net.minecraft.core.Direction dir = Scaffolder.directionToPublic(maid, pos);
                    if (dir != null
                            && level.getBlockState(maid.blockPosition().relative(dir)).canBeReplaced()
                            && level.getBlockState(head.relative(dir)).canBeReplaced()) {
                        maid.setDeltaMovement(dir.getStepX() * 0.3, 0.42, dir.getStepZ() * 0.3);
                    }
                } else {
                    Vec3 motion = maid.getDeltaMovement();
                    maid.setDeltaMovement(motion.x, 0.28, motion.z);
                }
            }
            job.moveTicks++;
            if (++job.climbTicks > 300) {
                job.abandons++;
                LOGGER.info("mine job abandon target {} (climb timeout abandons={}) maidPos={}",
                        pos, job.abandons, maid.blockPosition());
                skipAround(job, pos);
                job.clearTarget();
                if (job.abandons >= 8) {
                    job.giveUp = true;
                }
            }
            return;
        }
        job.climbTicks = 0;

        // Vertical goal: once we decide to pillar, stay in pillar mode until we are level with the
        // target. Re-deciding every tick made her walk to a new spot and scatter blocks around.
        boolean targetAbove = pos.getY() - maid.getY() > 1.0;
        if (job.pillarMode) {
            if (!targetAbove || job.pillars >= 64 || job.pillarFailures >= 8) {
                job.pillarMode = false;
                // Re-pick the nearest target from the new elevation: the block that was "unreachable
                // from below" is now often not the closest one any more.
                LOGGER.info("pillar mode off maid={} y={} mined={}/{}", maid.getUUID(),
                        String.format("%.1f", maid.getY()), job.mined, job.requested);
                // Keep the SAME target: re-picking here threw away the tower she just built and sent
                // her to a different block.
                job.bridgeDirection = null;
                job.edgeTicks = 0;
                job.stuckTicks = 0;
                return;
            }
        } else if (targetAbove && job.pillars < 64 && job.pillarFailures < 8
                && !Scaffolder.hasClimbableOrWaterNearby(level, maid, 3)) {
            job.pillarChecks++;
            if (job.pillarChecks % 10 == 0 && job.pillarCooldown == 0) {
                net.minecraft.world.level.pathfinder.Path check = navigation.createPath(pos, 1);
                if (check == null || !isCliffSafe(check)) {
                    job.pillarMode = true;
                    LOGGER.info("pillar mode on maid={} dy={} pos={}", maid.getUUID(),
                            String.format("%.1f", pos.getY() - maid.getY()), maid.blockPosition());
                }
            }
        }
        if (job.pillarMode) {
            // Stand perfectly still between placements: a 1x1 tower leaves no room for walking.
            navigation.stop();
            Vec3 hold = maid.getDeltaMovement();
            maid.setDeltaMovement(0.0, hold.y, 0.0);
            try {
                maid.getBrain().setMemory(MemoryModuleType.WALK_TARGET,
                        new WalkTarget(Vec3.atBottomCenterOf(maid.blockPosition()), 0.0F, 1));
            } catch (Exception ignored) {
                // memory write may fail during transitions
            }
            job.pillarChecks++;
            if (job.pillarCooldown == 0 && job.pillarChecks % 6 == 0) {
                if (Scaffolder.tryPillarUp(maid, level, pos)) {
                    job.pillars++;
                    job.pillarFailures = 0;
                    job.pillarCooldown = 20;
                    job.stuckTicks = 0;
                } else {
                    job.pillarFailures++;
                    LOGGER.info("pillar refused maid={} dy={} hasBlock={} reason={} pos={} failures={}",
                            maid.getUUID(), String.format("%.1f", pos.getY() - maid.getY()),
                            Scaffolder.hasBuildingBlock(maid), Scaffolder.lastPillarReason,
                            maid.blockPosition(), job.pillarFailures);
                }
            }
            return;
        }
        // High-altitude guard: on a 1-wide bridge never run normal navigation — only extend the
        // bridge forward (or hold still). Walking diagonally on a 1x1 line is how she fell before.
        // Only applies while she actually stands on a bridge SHE built. Natural narrow terrain
        // (tree tops, 1-wide ledges) must keep normal pathing, otherwise she just freezes.
        boolean onOwnBridge = PlacedBlockTracker.isPlayerPlaced(level.dimension(),
                maid.blockPosition().below());
        // Only lock movement when she is actually bridging over a deadly gap. Standing on top of a
        // 1x1 pillar with solid ground around must NOT freeze her (that is what stalled the job).
        if (onOwnBridge && Scaffolder.isNarrowFooting(level, maid)
                && Scaffolder.gapWithin(level, maid, pos, 2)) {
            job.narrowHold++;
            if (job.narrowHold > 40) {
                // Cannot get anywhere from this spot: release the lock and let normal pathing try.
                job.narrowHold = 0;
                job.bridgeDirection = null;
            } else {
            navigation.stop();
            Vec3 narrowHold = maid.getDeltaMovement();
            maid.setDeltaMovement(0.0, narrowHold.y, 0.0);
            // Controlled single step along the bridge axis: this is the ONLY movement allowed on a
            // 1-wide line, and it is what lets her walk onto the block she just placed.
            net.minecraft.core.Direction axis = job.bridgeDirection != null
                    ? job.bridgeDirection : Scaffolder.directionToPublic(maid, pos);
            if (axis != null) {
                // Stay glued to the bridge line: kill sideways velocity and pull her back if she
                // has drifted towards the edge. This is what used to make her fall off.
                Vec3 drift = maid.getDeltaMovement();
                double along = drift.x * axis.getStepX() + drift.z * axis.getStepZ();
                maid.setDeltaMovement(along * axis.getStepX(), drift.y, along * axis.getStepZ());
                BlockPos here = maid.blockPosition();
                double centerX = here.getX() + 0.5;
                double centerZ = here.getZ() + 0.5;
                double offset = axis.getStepX() != 0 ? maid.getZ() - centerZ : maid.getX() - centerX;
                if (Math.abs(offset) > 0.3) {
                    maid.setPos(centerX, maid.getY(), centerZ);
                }
                BlockPos step = here.relative(axis);
                boolean stepFree = level.getBlockState(step).canBeReplaced();
                boolean stepFloored = !level.getBlockState(step.below()).canBeReplaced();
                if (stepFree && stepFloored) {
                    maid.getMoveControl().setWantedPosition(
                            step.getX() + 0.5, step.getY(), step.getZ() + 0.5, 0.6);
                    job.stuckTicks = 0;
                    return;
                }
            }
            boolean extended = false;
            if (job.scaffoldCooldown == 0 && job.scaffolds < 128
                    && Scaffolder.gapWithin(level, maid, pos, 2)) {
                if (job.bridgeDirection == null) {
                    job.bridgeDirection = Scaffolder.directionToPublic(maid, pos);
                }
                if (job.bridgeDirection != null
                        && Scaffolder.tryPlaceForward(maid, level, job.bridgeDirection)) {
                    job.scaffolds++;
                    job.scaffoldCooldown = 10;
                    extended = true;
                }
            }
            if (!extended) {
                // Blocked on the bridge: if the goal is higher, climb; otherwise dig through a
                // natural block. Both modes may be used repeatedly for the same target.
                if (pos.getY() - maid.getY() > 1.0 && job.pillars < 64) {
                    job.pillarMode = true;
                    job.pillarFailures = 0;
                    return;
                }
                if (job.obstacles - job.obstaclesAtTargetStart < 160) {
                    if (job.obstacle == null) {
                        job.obstacle = findObstacle(level, maid, pos, job.block);
                    }
                    if (job.obstacle != null) {
                        digObstacle(job, level, maid);
                        return;
                    }
                }
                job.stuckTicks++;
                if (job.stuckTicks > STUCK_ABANDON_TICKS) {
                    job.abandons++;
                    LOGGER.info("mine job abandon target {} (narrow bridge hold, abandons={}) maidPos={}",
                            pos, job.abandons, maid.blockPosition());
                    skipAround(job, pos);
                    job.clearTarget();
                    job.bridgeDirection = null;
                    if (job.abandons >= 8) {
                        job.giveUp = true;
                    }
                }
            }
            return;
            }
        }

        // Once the path has proven useless, steer ONLY with the move controller. Mixing navigation
        // and move-control each tick made her spin in place.
        if (job.steerOnly && !job.allowUnderwater && liquidBetween(level,maid.blockPosition(),pos)) {
            job.steerOnly=false;navigation.stop();maid.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
            skipAround(job,pos);job.clearTarget();return;
        }
        if (job.steerOnly) {
            job.steerTicks++;
            // Re-evaluate alternatives before blindly steering into a wall.
            if (pos.getY() - maid.getY() > 1.5 && job.pillars < 64 && job.pillarFailures < 8) {
                job.pillarMode = true;
                job.pillarFailures = 0;
                job.steerOnly = false;
                job.steerTicks = 0;
                return;
            }
            if (!job.quarry && pos.getY() - maid.getY() < -1.5 && job.digDownCount < 64) {
                job.digDown = true;
                job.steerOnly = false;
                job.steerTicks = 0;
                return;
            }
            if (job.obstacles - job.obstaclesAtTargetStart < 160) {
                if (job.obstacle == null) {
                    job.obstacle = carveStep(level, maid, pos);
                }
                if (job.obstacle != null) {
                    digObstacle(job, level, maid);
                    job.steerTicks = 0;
                    return;
                }
            }
            if (job.steerTicks > 120) {
                job.abandons++;
                LOGGER.info("mine job abandon target {} (steer timeout, abandons={} dist={})",
                        pos, job.abandons,
                        String.format("%.1f", Math.sqrt(maid.distanceToSqr(Vec3.atCenterOf(pos)))));
                skipAround(job, pos);
                job.clearTarget();
                job.steerOnly = false;
                job.steerTicks = 0;
                if (job.abandons >= 8) {
                    job.giveUp = true;
                }
                return;
            }
            navigation.stop();
            steerDirectly(maid, pos);
            job.moveTicks++;
            if (distSq < job.bestDistSq - 0.25) {
                job.bestDistSq = distSq;
                job.stuckTicks = 0;
                job.steerOnly = false;
                job.steerTicks = 0;
            }
            return;
        }

        // Underwater goal: swimming beats bridging. Walk/dive to the water column above the target
        // and let the water navigation take her down instead of paving a bridge over the ocean.
        // A target buried in a river/lake bed (the block above it is stone but water lies further up)
        // must still trigger the dive path — otherwise she stands at the ledge forever: edge hold
        // counts it as stuck while shouldBridge() refuses to bridge over water, so she abandons it.
        BlockPos surface = job.allowUnderwater ? waterSurfaceAbove(level, pos) : null;
        if (surface != null && !maid.isInWater()) {
            Vec3 entry = new Vec3(surface.getX() + 0.5, surface.getY(), surface.getZ() + 0.5);
            if (maid.position().distanceToSqr(entry) > 9.0) {
                maid.getNavigation().stop();
                steerTowards(maid, entry);
                job.moveTicks++;
                return;
            }
        }

        // Vertical descent: the goal is below her, so dig a shaft straight down instead of walking.
        if (job.digDown) {
            if (pos.getY() - maid.getY() >= -1.0 || job.digDownCount >= 64) {
                job.digDown = false;
                job.digDownProgress = 0.0;
                job.digDownStage = -1;
            } else {
                digDownTick(job, level, maid);
                return;
            }
        }

        // Edge safety comes FIRST and applies no matter what the pathfinder returned: vanilla
        // navigation happily walks a mob off a ledge, and momentum can carry her over even if we
        // stop the path this tick.
        if (Scaffolder.isGapAhead(level, maid, pos)) {
            navigation.stop();
            Vec3 velocity = maid.getDeltaMovement();
            maid.setDeltaMovement(0.0, velocity.y, 0.0);
            try {
                maid.getBrain().setMemory(MemoryModuleType.WALK_TARGET,
                        new WalkTarget(Vec3.atBottomCenterOf(maid.blockPosition()), 0.0F, 1));
            } catch (Exception ignored) {
                // memory write may fail during transitions
            }
            job.safeTicks = 0;
            job.edgeTicks++;
            job.moveTicks++;
            // Pillar-up is attempted first; if it cannot work (ceiling, no footing, no blocks) bridging
            // is still the only way forward, even for a higher goal.
            boolean bridgeAllowed = job.scaffolds < 128 && job.scaffoldCooldown == 0
                    && Scaffolder.shouldBridge(level, maid, pos);
            if (job.edgeTicks > 5 && bridgeAllowed) {
                // Lock the direction on the first placement so the bridge is a straight line.
                if (job.bridgeDirection == null) {
                    job.bridgeDirection = Scaffolder.directionToPublic(maid, pos);
                }
                if (job.bridgeDirection != null
                        && Scaffolder.tryPlaceForward(maid, level, job.bridgeDirection)) {
                    job.scaffolds++;
                    job.edgeTicks = 0;
                    job.stuckTicks = 0;
                    job.pathFailures = 0;
                    job.scaffoldCooldown = 10;
                } else {
                    // Previously this branch did nothing: a failing placement meant an endless retry
                    // with edgeTicks climbing forever. Now it counts as no progress.
                    job.stuckTicks++;
                    if (job.edgeTicks % 50 == 0) {
                        LOGGER.info("bridge blocked maid={} reason={} edge={} stuck={} onGround={} motion={} "
                                        + "hasBlock={} gapDepth={} feet={} target={}",
                                maid.getUUID(), Scaffolder.lastPillarReason, job.edgeTicks,
                                Math.round(job.stuckTicks), maid.onGround(),
                                String.format("%.2f", maid.getDeltaMovement().length()),
                                Scaffolder.hasBuildingBlock(maid),
                                Scaffolder.gapDepth(level, maid, pos), maid.blockPosition(), pos);
                    }
                    if (job.stuckTicks > 60) {
                        job.abandons++;
                        LOGGER.info("mine job abandon target {} (bridge blocked, abandons={})",
                                pos, job.abandons);
                        skipAround(job, pos);
                        job.clearTarget();
                        job.bridgeDirection = null;
                        if (job.abandons >= 8) {
                            job.giveUp = true;
                        }
                    }
                }
            } else if (job.edgeTicks > 60) {
                // Standing at a ledge we cannot (or should not) bridge must still count as being
                // stuck, otherwise the job waits here forever.
                job.stuckTicks++;
                if (job.edgeTicks % 100 == 0) {
                    LOGGER.info("edge hold maid={} edgeTicks={} stuck={} gapDepth={} shouldBridge={} scaffolds={} feet={}",
                            maid.getUUID(), job.edgeTicks, Math.round(job.stuckTicks),
                            Scaffolder.gapDepth(level, maid, pos), Scaffolder.shouldBridge(level, maid, pos),
                            job.scaffolds, maid.blockPosition());
                }
                if (job.stuckTicks > STUCK_ABANDON_TICKS || job.pathFailures > 300) {
                    job.abandons++;
                    LOGGER.info("mine job abandon target {} (edge, stuck={} abandons={})",
                            pos, Math.round(job.stuckTicks), job.abandons);
                    skipAround(job, pos);
                    job.clearTarget();
                    job.bridgeDirection = null;
                    if (job.abandons >= 8) {
                        job.giveUp = true;
                    }
                }
            }
            return;
        }
        job.edgeTicks = 0;
        if (++job.safeTicks > 40) {
            job.bridgeDirection = null;   // back on solid ground for a while: next bridge re-locks
        }

        // A path ending at a tunnel wall is often reported as a valid partial path.
        // Once movement stalls, work on the reachable face instead of waiting for steer timeout.
        if (job.stuckTicks >= 5 && job.obstacles - job.obstaclesAtTargetStart < 160) {
            BlockPos face = findObstacle(level, maid, pos, job.block);
            if (face != null && visible(level, maid, maid.getEyePosition(), face)) {
                if (!face.equals(job.obstacle)) {
                    job.obstacle = face;
                    job.obstacleProgress = 0;
                    job.obstacleStage = -1;
                }
                digObstacle(job, level, maid);
                return;
            }
        }

        Vec3 target = Vec3.atBottomCenterOf(pos);
        // Feed the brain's walk target: TLM's MaidNavigationManager only keeps a path alive while
        // WALK_TARGET exists, otherwise it resets navigation every tick.
        try {
            maid.getBrain().setMemory(MemoryModuleType.WALK_TARGET, new WalkTarget(target, 1.2F, 1));
        } catch (Exception ignored) {
            // memory write may fail while the entity is transitioning
        }
        if (job.moveTicks % MOVE_REPATH_TICKS == 0 || navigation.isDone()) {
            net.minecraft.world.level.pathfinder.Path path = navigation.createPath(pos, 1);
            if (path != null && isCliffSafe(path) && (job.allowUnderwater || !WaterRoute.touchesFluid(level,path))) {
                job.noSafePath = false;
                if (!navigation.moveTo(path, WALK_SPEED)) {
                    job.pathFailures++;
                } else {
                    path.advance();
                }
            } else {
                // No walkable path (or the only one drops off a cliff).
                job.noSafePath = true;
                job.pathFailures++;
                if (Scaffolder.isGapAhead(level, maid, pos)) {
                    // Never steer straight into a gap: hold at the edge and bridge instead.
                    navigation.stop();
                    job.edgeTicks++;
                    if (job.edgeTicks > 5 && job.scaffolds < 128 && job.scaffoldCooldown == 0
                            && Scaffolder.shouldBridge(level, maid, pos)) {
                        if (Scaffolder.tryPlaceForward(maid, level, pos)) {
                            job.scaffolds++;
                            job.edgeTicks = 0;
                            job.stuckTicks = 0;
                            job.pathFailures = 0;
                            job.scaffoldCooldown = 10;
                        } else {
                            // Failed placement must count as no progress, otherwise this loop spins.
                            job.stuckTicks++;
                            if (job.edgeTicks % 100 == 0) {
                                LOGGER.info("bridge blocked maid={} reason={} edge={} onGround={} motion={} "
                                                + "hasBlock={} feet={} target={}",
                                        maid.getUUID(), Scaffolder.lastPillarReason, job.edgeTicks,
                                        maid.onGround(),
                                        String.format("%.2f", maid.getDeltaMovement().length()),
                                        Scaffolder.hasBuildingBlock(maid), maid.blockPosition(), pos);
                            }
                        }
                    } else {
                        job.stuckTicks++;
                    }
                    return;
                }
                job.edgeTicks = 0;
                // Ore is usually buried: dig through a NATURAL block that blocks the way so she can
                // reach the target instead of standing there forever.
                if (job.obstacles - job.obstaclesAtTargetStart < 160) {
                    if (job.obstacle == null) {
                        job.obstacle = findObstacle(level, maid, pos, job.block);
                    }
                    if (job.obstacle != null) {
                        digObstacle(job, level, maid);
                        return;
                    }
                }
                if(!job.allowUnderwater && liquidBetween(level,maid.blockPosition(),pos)) {
                    navigation.stop();maid.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
                    skipAround(job,pos);job.clearTarget();return;
                }
                steerDirectly(maid, pos);
            }
        }
        job.moveTicks++;
        if (distSq < job.bestDistSq - 0.25) {
            job.bestDistSq = distSq;
            job.stuckTicks = 0;
            job.pathFailures = 0;
            job.steerOnly = false;
        } else if (++job.stuckTicks > 30) {
            // 1) goal is below -> dig a shaft straight down
            if (!job.quarry && pos.getY() - maid.getY() < -1.5 && job.digDownCount < 64) {
                job.digDown = true;
                job.stuckTicks = 0;
                LOGGER.info("mine job dig down maid={} dy={} pos={} target={}", maid.getUUID(),
                        String.format("%.1f", pos.getY() - maid.getY()), maid.blockPosition(), pos);
                return;
            }
            // 2) blocked at her level -> carve a 2-high tunnel toward the goal, even when the
            //    pathfinder insists a path exists (it was usually wrong).
            if (job.stuckTicks > 40 && job.obstacles - job.obstaclesAtTargetStart < 160) {
                if (job.obstacle == null || level.getBlockState(job.obstacle).getCollisionShape(level, job.obstacle).isEmpty()) {
                    job.obstacle = carveStep(level, maid, pos);
                }
                if (job.obstacle != null) {
                    digObstacle(job, level, maid);
                    return;
                }
            }
            // 3) still nothing: give up on this target instead of spinning forever
            if (job.stuckTicks > STUCK_ABANDON_TICKS || job.pathFailures > 300) {
                job.abandons++;
                LOGGER.info("mine job abandon target {} (stuck hard, stuck={} abandons={} dist={})",
                        pos, Math.round(job.stuckTicks), job.abandons,
                        String.format("%.1f", Math.sqrt(maid.distanceToSqr(Vec3.atCenterOf(pos)))));
                skipAround(job, pos);
                job.clearTarget();
                job.bridgeDirection = null;
                job.steerOnly = false;
                job.stuckTicks = 0;
                if (job.abandons >= 8) {
                    job.giveUp = true;
                }
                return;
            }
            // 4) last resort: steer straight at the goal with the move controller only
            if (job.stuckTicks > 45) {
                job.steerOnly = true;
                steerDirectly(maid, pos);
            }        } else if (job.stuckTicks > 20 && job.scaffolds < 128 && job.scaffoldCooldown == 0
                && job.noSafePath && Scaffolder.gapWithin(level, maid, pos, 2)
                && scaffoldWorthTrying(level, maid, pos)) {
            // Scaffolding is a LAST resort: only when no safe path exists AND the gap is deadly
            // (lava between, or a vertical drop that would hurt her).
            if (Scaffolder.tryPlaceForward(maid, level, pos)) {
                job.scaffolds++;
                job.stuckTicks = 0;
                job.pathFailures = 0;
                job.scaffoldCooldown = 10;
                navigation.stop();
            }
        } else if (job.stuckTicks > STUCK_ABANDON_TICKS || job.pathFailures > 300) {
            job.abandons++;
            LOGGER.info("mine job abandon target {} (stuck={} pathFailures={} abandons={} dist={} maidPos={})",
                    pos, Math.round(job.stuckTicks), job.pathFailures, job.abandons,
                    String.format("%.1f", Math.sqrt(distSq)), maid.blockPosition());
            skipAround(job, pos);
            navigation.stop();
            job.clearTarget();
            if (job.abandons >= 8) {
                job.giveUp = true;
            }
        }
    }

    /** Reject paths that would walk her off a ledge (drops of more than one block). */
    private static boolean isCliffSafe(net.minecraft.world.level.pathfinder.Path path) {
        int count = path.getNodeCount();
        if (count <= 1) {
            return true;
        }
        net.minecraft.world.level.pathfinder.Node previous = path.getNode(0);
        for (int i = 1; i < count; i++) {
            net.minecraft.world.level.pathfinder.Node node = path.getNode(i);
            if (node.y - previous.y < -1) {
                return false;
            }
            previous = node;
        }
        return true;
    }

    /** Plain straight-line steering, used when no cliff-safe path exists. */
    private static void steerDirectly(EntityMaid maid, BlockPos pos) {
        try {
            maid.getMoveControl().setWantedPosition(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, WALK_SPEED);
        } catch (Exception ignored) {
            // move control may be busy; the stuck detector will handle it
        }
    }

    /** A failed construction approach says nothing about the neighbouring ore faces. */
    private static void skipAround(Job job, BlockPos pos) {
        job.skipped.add(pos.asLong());
    }

    private static List<BlockPos> scanTargets(Job job, ServerLevel level, EntityMaid maid) {
        BlockPos center = maid.blockPosition();
        int radius = job.radius;
        // Vertical window is capped: a 64-block radius in all axes would mean 2M+ lookups.
        int yRadius = Math.min(radius, 24);
        java.util.List<BlockPos> found = new java.util.ArrayList<>();
        int matches = 0;
        int unloaded = 0;
        int skippedSet = 0;
        int playerPlaced = 0;
        int underwaterSkipped = 0;
        int tooDeep = 0;
        for (BlockPos pos : BlockPos.betweenClosed(
                center.offset(-radius, -yRadius, -radius),
                center.offset(radius, yRadius, radius))) {
            if(job.quarry && !quarryTarget(job,center,pos))continue;
            if (!level.isLoaded(pos)) {
                unloaded++;
                continue;
            }
            if (job.skipped.contains(pos.asLong())) {
                skippedSet++;
                continue;
            }
            BlockState state = level.getBlockState(pos);
            // Cheap reject first: a 64-radius scan visits ~1.6M positions, and most of them are
            // air or stone. Block.getDrops builds a LootContext, so it must never run for those.
            if (state.isAir()) {
                continue;
            }
            if (job.collectMode) {
                // Sampling a loot table ~48 times per block is far too expensive for a volume scan.
                // Only consider blocks whose own item form differs from what they drop (leaves,
                // gravel, crops...) - i.e. blocks that CAN have a byproduct at all.
                if (!isByproductCandidate(job, state)) {
                    continue;
                }
            }
            // Match by DROP, not by block id: iron ore and deepslate iron ore (and modded variants)
            // all satisfy "mine raw iron".
            if (!dropsTarget(job, level, maid, state)) {
                continue;
            }
            matches++;
            if (PlacedBlockTracker.isPlayerPlaced(level.dimension(), pos)
                    && !PlacedBlockTracker.isMaidBuilt(level.dimension(), pos)) {
                playerPlaced++;
                continue;
            }
            if (isUnderwater(level, pos)) {
                if (!job.allowUnderwater) {
                    underwaterSkipped++;
                    continue;   // land targets always win; water needs the owner's permission
                }
                if (!maid.hasEffect(net.minecraft.world.effect.MobEffects.WATER_BREATHING)
                        && predictedDiveSeconds(level, pos) > MaidConfig.DIVE_SECONDS_LIMIT.get()) {
                    tooDeep++;
                    continue;   // round trip would drown her
                }
            }
            found.add(pos.immutable());
        }
        if (job.shared != null || job.teamStep != null) {
            for (Job other : JOBS.values()) {
                if (other == job || other.current == null || !other.dimension.equals(job.dimension)) continue;
                if (job.teamStep != null || other.shared == job.shared) found.remove(other.current);
            }
        }
        job.wetSkipped = underwaterSkipped;
        if (found.isEmpty()) {
            LOGGER.info("mine job no target maid={} block={} radius={} matches={} playerPlaced={} skippedSet={} unloaded={} underwater={} tooDeep={} mined={}/{}",
                    maid.getUUID(), BuiltInRegistries.BLOCK.getKey(job.block), radius, matches, playerPlaced,
                    skippedSet, unloaded, underwaterSkipped, tooDeep, job.mined, job.requested);
        }
        Vec3 anchor = job.previousMined == null ? maid.position() : Vec3.atCenterOf(job.previousMined);
        found.sort(java.util.Comparator.comparingDouble((BlockPos p) -> anchor.distanceToSqr(Vec3.atCenterOf(p))+(job.quarry && p.getY()<center.getY()?16:0))
                .thenComparingDouble(p -> maid.distanceToSqr(Vec3.atCenterOf(p))));
        return found;
    }

    private static boolean quarryTarget(Job job,BlockPos feet,BlockPos pos){
        return WorkFacts.allowed(job.originY,feet.getY(),pos.getY(),feet.getX()==pos.getX() && feet.getZ()==pos.getZ());
    }
    private static boolean available(Job job, ServerLevel level, EntityMaid maid, BlockPos pos) {
        if(job.quarry && !quarryTarget(job,maid.blockPosition(),pos))return false;
        if (!level.isLoaded(pos) || (PlacedBlockTracker.isPlayerPlaced(level.dimension(),pos) && !PlacedBlockTracker.isMaidBuilt(level.dimension(),pos))
                || level.getBlockState(pos).isAir() || !dropsTarget(job,level,maid,level.getBlockState(pos))) return false;
        if (job.shared != null || job.teamStep != null) for (Job other : JOBS.values()) {
            if (other != job && pos.equals(other.current) && other.dimension.equals(job.dimension)
                    && (job.teamStep != null || job.shared == other.shared)) return false;
        }
        return true;
    }

    private static BlockPos exposedNeighbour(Job job, ServerLevel level, EntityMaid maid) {
        if (job.previousMined == null) return null;
        BlockPos best = null;
        double nearest = Double.POSITIVE_INFINITY;
        BlockPos feet = maid.blockPosition();
        for (var side : net.minecraft.core.Direction.values()) {
            BlockPos pos = job.previousMined.relative(side);
            if(job.quarry && side==net.minecraft.core.Direction.DOWN)continue;
            double dist = maid.distanceToSqr(Vec3.atCenterOf(pos));
            if (dist > REACH * REACH || dist >= nearest || job.skipped.contains(pos.asLong())
                    || Math.abs(feet.getX()-pos.getX()) > job.radius || Math.abs(feet.getZ()-pos.getZ()) > job.radius
                    || Math.abs(feet.getY()-pos.getY()) > Math.min(job.radius,24) || !level.isLoaded(pos)) continue;
            if (job.collectMode && !isByproductCandidate(job,level.getBlockState(pos))) continue;
            // Leave submerged targets to the regular scan and its dive-time checks.
            if (!available(job,level,maid,pos) || isUnderwater(level,pos) || !visible(level,maid,maid.getEyePosition(),pos)) continue;
            nearest = dist;
            best = pos;
        }
        return best;
    }

    private static boolean pickTarget(Job job, ServerLevel level, EntityMaid maid) {
        BlockPos best = job.candidates == null ? exposedNeighbour(job,level,maid) : null;
        if (best != null) {
            job.walkStand = maid.blockPosition();
        } else {
            best = probeTargets(job,level,maid);
            if (best == null) return false;
        }
        startTarget(job,level,maid,best);
        return true;
    }

    private static BlockPos probeTargets(Job job, ServerLevel level, EntityMaid maid) {
        BlockPos best = null;
        if (job.candidates == null) {
            job.candidates = scanTargets(job,level,maid);
            job.candidateIndex = 0;
            job.constructionFallback = null;
        }
        // Buried blocks are rejected without a stand search or a path, so they barely count: common
        // blocks (stone) have thousands of them between her and the first one she can walk to.
        int probes = 0;
        int limit = Math.min(job.candidates.size(), job.candidateIndex + 1024);
        while (job.candidateIndex < limit && probes < 8) {
            BlockPos pos = job.candidates.get(job.candidateIndex++);
            if (!available(job,level,maid,pos)) continue;
            if (exposed(level,pos)) probes++;
            BlockPos stand = walkingStand(level,maid,pos,job);
            if (stand != null) { best = pos; job.walkStand = stand; break; }
            if (job.constructionFallback == null && (isUnderwater(level,pos) || !liquidBetween(level,maid.blockPosition(),pos))) job.constructionFallback = pos;
        }
        if (best == null && job.candidateIndex < job.candidates.size()) return null;
        job.candidates = null;
        if (best == null) {
            best = job.constructionFallback;
            if (best == null) return null;
            if (!available(job,level,maid,best)) {
                job.candidates = scanTargets(job,level,maid);
                job.candidateIndex = 0;
                job.constructionFallback = null;
                return null;
            }
        }
        return best;
    }

    private static void startTarget(Job job, ServerLevel level, EntityMaid maid, BlockPos best) {
        job.obstaclesAtTargetStart = job.obstacles;
        double bestDist = maid.distanceToSqr(Vec3.atCenterOf(best));
        job.current = best;
        job.currentState = level.getBlockState(best);
        job.progress = 0;
        job.stage = -1;
        job.moveTicks = 0;
        job.stuckTicks = 0;
        job.bestDistSq = bestDist;
        // Manage her inventory: swap the best tool for this block into the main hand.
        // In collect mode the tool must serve the ITEM (no shears / silk touch on leaves).
        if (job.intact) job.checkedTool=null;
        else MaidInventory.equipBestForDrops(maid, level, best, job.currentState,
                job.collectMode ? job.targetItem : null);
        job.progressPerTick = progressPerTick(job.currentState, level, best, maid.getMainHandItem(), maid);
        LOGGER.info("mine job target maid={} pos={} previous={} walkStand={} dist={}",
                maid.getUUID(), best, job.previousMined, job.walkStand, Math.sqrt(bestDist));
    }

    /** First item this block drops with her current tool; used as the job's goal item. */
    private static net.minecraft.world.item.Item primaryDropItem(ServerLevel level, EntityMaid maid, Block block) {
        try {
            BlockState state = block.defaultBlockState();
            for (ItemStack stack : Block.getDrops(state, level, maid.blockPosition(), null, maid,
                    maid.getMainHandItem())) {
                if (!stack.isEmpty()) {
                    return stack.getItem();
                }
            }
        } catch (Exception ignored) {
            // fall through to the block's own item form
        }
        return block.asItem();
    }

    /** True when this block drops the job's target item (cached per block type and tool). */
    private static boolean isUnderwater(ServerLevel level, BlockPos pos) {
        if (!level.getBlockState(pos).getFluidState().isEmpty()
                || !level.getBlockState(pos.above()).getFluidState().isEmpty()) {
            return true;
        }
        // A target embedded in an aquifer (liquid on its sides, stone above) looks dry from the
        // outside but floods the tunnel the moment she digs into it. Treat "surrounded by liquid"
        // as underwater too, so land-only jobs skip it instead of drowning.
        for (net.minecraft.core.Direction dir : net.minecraft.core.Direction.values()) {
            BlockPos neighbor = pos.relative(dir);
            if (level.isLoaded(neighbor) && !level.getBlockState(neighbor).getFluidState().isEmpty()) {
                return true;
            }
        }
        return false;
    }

    /** True when any liquid (water/lava/other fluid) sits along the straight from→to path. */
    private static boolean liquidBetween(ServerLevel level, BlockPos from, BlockPos to) {
        int dx = to.getX() - from.getX();
        int dy = to.getY() - from.getY();
        int dz = to.getZ() - from.getZ();
        int steps = Math.max(1, Math.max(Math.abs(dx), Math.max(Math.abs(dy), Math.abs(dz))));
        for (int i = 1; i <= steps; i++) {
            double t = (double) i / steps;
            BlockPos sample = new BlockPos(
                    from.getX() + (int) Math.round(dx * t),
                    from.getY() + (int) Math.round(dy * t),
                    from.getZ() + (int) Math.round(dz * t));
            if (level.isLoaded(sample) && !level.getBlockState(sample).getFluidState().isEmpty()) {
                return true;
            }
        }
        return false;
    }

    /** Conservative seconds for surface -> ore -> surface, including a little mining time. */
    private static double predictedDiveSeconds(ServerLevel level, BlockPos pos) {
        int surfaceY = pos.getY();
        BlockPos probe = pos.above();
        for (int i = 0; i < 64; i++) {
            if (level.getBlockState(probe).getFluidState()
                    .is(net.minecraft.tags.FluidTags.WATER)) {
                surfaceY = probe.getY();
            }
            probe = probe.above();
        }
        int depth = Math.max(0, surfaceY - pos.getY());
        return 2.0 * depth / 1.4 + 2.0;   // 1.4 blocks/s swimming, 2s to break the ore
    }

    /**
     * Cheap pre-filter for collect mode, applied BEFORE any loot-table sampling.
     *
     * Sampling rolls the loot table dozens of times, which is fine for a handful of block TYPES
     * (results are cached in job.dropCache) but the volume scan still has to reject the other
     * ~1.6M positions cheaply. Leaves are always candidates (apples, sticks, saplings); otherwise
     * only the hinted block type is considered.
     */
    private static boolean isByproductCandidate(Job job, BlockState state) {
        if (DropQuery.isLeaves(state)) {
            return true;
        }
        return job.collectHint != null && state.is(job.collectHint);
    }

    private static boolean dropsTarget(Job job, ServerLevel level, EntityMaid maid, BlockState state) {
        if (job.intact) return state.is(job.block);
        if(job.shared!=null && job.shared.anyLog)return state.is(net.minecraft.tags.BlockTags.LOGS);
        ItemStack tool = maid.getMainHandItem();
        if (!ItemStack.isSameItemSameComponents(tool, job.cacheTool)) {
            job.dropCache.clear();
            job.cacheTool = tool.copy();
        }
        Block block = state.getBlock();
        if (!job.collectMode && state.is(job.block)) {
            return true;   // the exact requested block always counts
        }
        Boolean cached = job.dropCache.get(block);
        if (cached != null) {
            return cached;
        }
        boolean match;
        if (job.collectMode) {
            // Chance-based drops: a single getDrops() roll almost never contains an apple, so we
            // sample the loot table repeatedly (and fast-path leaves' fruit/stick byproducts).
            // DropQuery probes with a neutral tool, so holding shears cannot veto the match.
            match = DropQuery.canDrop(level, state, maid.blockPosition(), maid, tool, job.targetItem);
        } else {
            match = false;
            try {
                for (ItemStack stack : Block.getDrops(state, level, maid.blockPosition(), null, maid, tool)) {
                    if (!stack.isEmpty() && stack.is(job.targetItem)) {
                        match = true;
                        break;
                    }
                }
            } catch (Exception ignored) {
                match = state.is(job.block);
            }
        }
        job.dropCache.put(block, match);
        return match;
    }

    /** Breaks the block she is standing in / her head is in, so a wedged maid can get out. */
    private static void freeWedged(Job job, ServerLevel level, EntityMaid maid) {
        BlockPos feet = maid.blockPosition();
        for (BlockPos cell : new BlockPos[]{feet, feet.above()}) {
            BlockState state = level.getBlockState(cell);
            if (state.getCollisionShape(level, cell).isEmpty() || state.hasBlockEntity()) {
                continue;
            }
            if (PlacedBlockTracker.isPlayerPlaced(level.dimension(), cell)
                    && !PlacedBlockTracker.isMaidBuilt(level.dimension(), cell)) {
                continue;
            }
            if (state.getDestroySpeed(level, cell) < 0.0F) {
                continue;
            }
            List<ItemStack> drops = Block.getDrops(state, level, cell, level.getBlockEntity(cell), maid,
                    maid.getMainHandItem());
            if (!level.destroyBlock(cell, false)) continue;
            MaidHealing.worked(maid);
            for (ItemStack drop : drops) {
                TaskOutput.give(maid, drop);
            }
            job.idleTicks = 0;
            LOGGER.info("self-rescue maid={} broke={} at={} target={}", maid.getUUID(),
                    BuiltInRegistries.BLOCK.getKey(state.getBlock()), cell, job.current);
            return;
        }
        job.idleTicks = 0;
    }

    /** Digs the block directly under her feet, letting her fall one block deeper. */
    private static void digDownTick(Job job, ServerLevel level, EntityMaid maid) {
        if (!maid.onGround()) {
            return;   // still falling into the last hole
        }
        // Walking to a relocated shaft (previous column had water / lava underneath).
        if (job.shaftTarget != null) {
            if (maid.blockPosition().equals(job.shaftTarget)) {
                job.shaftTarget = null;
            } else {
                maid.getNavigation().stop();
                maid.getMoveControl().setWantedPosition(job.shaftTarget.getX() + 0.5,
                        job.shaftTarget.getY(), job.shaftTarget.getZ() + 0.5, 0.6);
                return;
            }
        }
        // Re-centre her on a single column first: a maid straddling two blocks has a 2-column
        // footprint, and digging only one of them wedges her or leaves her hanging.
        BlockPos basePos = maid.blockPosition();
        double centerX = basePos.getX() + 0.5;
        double centerZ = basePos.getZ() + 0.5;
        if (Math.abs(maid.getX() - centerX) > 0.2 || Math.abs(maid.getZ() - centerZ) > 0.2) {
            BlockState here = level.getBlockState(basePos);
            BlockState head = level.getBlockState(basePos.above());
            if (here.getCollisionShape(level, basePos).isEmpty()
                    && head.getCollisionShape(level, basePos.above()).isEmpty()) {
                maid.setPos(centerX, maid.getY(), centerZ);
                maid.setDeltaMovement(0.0, 0.0, 0.0);
                return;   // let her settle, then dig next tick
            }
        }
        BlockPos below = maid.blockPosition().below();
        BlockState state = level.getBlockState(below);
        if (!state.getFluidState().isEmpty()) {
            // Water or lava underneath: try a neighbouring column before giving up.
            if (relocateShaft(job, level, maid)) {
                LOGGER.info("dig down relocate maid={} fluid={} at={} newColumn={}", maid.getUUID(),
                        state.getFluidState().getType(), below, job.shaftTarget);
                return;
            }
            job.digDown = false;   // never dig into water / lava
            job.stuckTicks = STUCK_ABANDON_TICKS;
            LOGGER.info("mine job stop dig down maid={} fluid={} at={}", maid.getUUID(),
                    state.getFluidState().getType(), below);
            return;
        }
        if (state.getCollisionShape(level, below).isEmpty()) {
            return;                // already a hole: gravity will move her
        }
        // The block underfoot is solid, but if the block beneath IT is a fluid, digging this one
        // out would drop her straight into water/lava. Relocate/stop just like digging into fluid —
        // otherwise she falls in and treads water next to the shore until she abandons the job.
        BlockState belowBelow = level.getBlockState(below.below());
        if (!belowBelow.getFluidState().isEmpty()) {
            if (relocateShaft(job, level, maid)) {
                LOGGER.info("dig down relocate maid={} wouldFallInto={} at={} newColumn={}", maid.getUUID(),
                        belowBelow.getFluidState().getType(), below, job.shaftTarget);
                return;
            }
            job.digDown = false;
            job.stuckTicks = STUCK_ABANDON_TICKS;
            LOGGER.info("mine job stop dig down maid={} wouldFallInto={} at={}", maid.getUUID(),
                    belowBelow.getFluidState().getType(), below);
            return;
        }
        if (state.getDestroySpeed(level, below) < 0.0F
                || (PlacedBlockTracker.isPlayerPlaced(level.dimension(), below)
                        && !PlacedBlockTracker.isMaidBuilt(level.dimension(), below))) {
            job.digDown = false;
            return;
        }
        maid.getNavigation().stop();
        Vec3 motion = maid.getDeltaMovement();
        maid.setDeltaMovement(0.0, motion.y, 0.0);
        maid.getLookControl().setLookAt(below.getX() + 0.5, below.getY() + 0.5, below.getZ() + 0.5);
        if (job.moveTicks % 5 == 0) {
            maid.swing(net.minecraft.world.InteractionHand.MAIN_HAND, true);
        }
        job.digDownProgress += progressPerTick(state, level, below, maid.getMainHandItem(), maid);
        int stage = (int) Math.min(9.0, Math.floor(job.digDownProgress * 10.0));
        if (stage != job.digDownStage) {
            job.digDownStage = stage;
            level.destroyBlockProgress(job.breakerId, below, stage);
        }
        if (job.digDownProgress < 1.0) {
            return;
        }
        List<ItemStack> drops = Block.getDrops(state, level, below, level.getBlockEntity(below), maid,
                maid.getMainHandItem());
        if (!level.destroyBlock(below, false)) return;
        MaidHealing.worked(maid);
        for (ItemStack drop : drops) {
            TaskOutput.give(maid, drop);
        }
        job.digDownCount++;
        job.digDownProgress = 0.0;
        job.digDownStage = -1;
        LOGGER.info("dig down maid={} broke={} at={} total={}", maid.getUUID(),
                BuiltInRegistries.BLOCK.getKey(state.getBlock()), below, job.digDownCount);
    }

    /** Finds a nearby column with solid, non-fluid ground beneath and walks her onto it. */
    private static boolean relocateShaft(Job job, ServerLevel level, EntityMaid maid) {
        BlockPos base = maid.blockPosition();
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                if (dx == 0 && dz == 0) {
                    continue;
                }
                BlockPos cand = base.offset(dx, 0, dz);
                BlockPos ground = cand.below();
                BlockState groundState = level.getBlockState(ground);
                if (!groundState.getFluidState().isEmpty()
                        || groundState.getCollisionShape(level, ground).isEmpty()
                        || groundState.getDestroySpeed(level, ground) < 0.0F) {
                    continue;
                }
                if (!level.getBlockState(cand).getCollisionShape(level, cand).isEmpty()
                        || !level.getBlockState(cand.above()).getCollisionShape(level, cand.above()).isEmpty()) {
                    continue;
                }
                job.shaftTarget = cand.immutable();
                return true;
            }
        }
        return false;
    }

    /**
     * Picks the next block to carve on the way to the goal: forward 1-2 blocks, feet level first
     * then head level. Used when normal pathing insists a path exists but she cannot move.
     */
    private static BlockPos carveStep(ServerLevel level, EntityMaid maid, BlockPos targetPos) {
        net.minecraft.core.Direction direction = net.minecraft.core.Direction.getNearest(
                targetPos.getX() - maid.getX(), 0.0, targetPos.getZ() - maid.getZ());
        if (direction == null) {
            return null;
        }
        if (direction.getAxis().isVertical()) {
            // Directly above/below: nothing horizontal to carve here.
            return null;
        }
        BlockPos feet = maid.blockPosition();
        // Carve column by column (step outer, dy inner): clear the foot and head cells of the SAME
        // column before advancing, so she never has to turn back for the head cell. The old dy-outer
        // order (foot@1, foot@2, head@1, head@2) made her walk forward, then reverse to clear the
        // head cells — which looked like pacing/jumping back and forth inside the tunnel.
        for (int step = 1; step <= 2; step++) {
            for (int dy = 0; dy <= 1; dy++) {
                BlockPos cell = feet.relative(direction, step).above(dy);
                if (cell.equals(feet) || cell.equals(feet.above())) {
                    continue;
                }
                BlockState state = level.getBlockState(cell);
                if (state.getCollisionShape(level, cell).isEmpty() || state.hasBlockEntity()) {
                    continue;
                }
                if (PlacedBlockTracker.isPlayerPlaced(level.dimension(), cell)
                        && !PlacedBlockTracker.isMaidBuilt(level.dimension(), cell)) {
                    continue;
                }
                if (state.getDestroySpeed(level, cell) < 0.0F) {
                    continue;
                }
                return cell.immutable();
            }
        }
        return null;
    }

    private static void stopPreserved(Job job,ServerLevel level,EntityMaid maid,BlockPos pos) {
        level.destroyBlockProgress(job.breakerId,pos,-1);
        String message="当前条件无法完整采下「"+job.block.getName().getString()+"」，已停工，保留了目标方块。请检查工具或掉落条件。";
        finish(job,maid,message);
        TaskStatus.askOwner(maid,message);
    }

    private static void completeBlock(Job job, ServerLevel level, EntityMaid maid, BlockPos pos) {
        BlockState state = job.currentState;
        // Last line of defence: even if she somehow ended up holding shears or a silk-touch tool,
        // a collect job must roll the loot table with a neutral tool, or the fruit can never drop.
        ItemStack tool = maid.getMainHandItem();
        ItemStack effective = job.collectMode && DropQuery.isSelfHarvestTool(tool) ? ItemStack.EMPTY : tool;
        List<ItemStack> drops = Block.getDrops(state, level, pos, level.getBlockEntity(pos), maid, effective);
        if (job.intact && ((state.requiresCorrectToolForDrops() && !tool.isCorrectToolForDrops(state))
                || !level.getBlockState(pos).is(job.block)
                || drops.stream().noneMatch(s -> !s.isEmpty() && s.is(job.block.asItem())))) {
            stopPreserved(job,level,maid,pos);
            return;
        }
        level.destroyBlockProgress(job.breakerId, pos, -1);
        if (!level.destroyBlock(pos, false, maid, 512)) {
            job.clearTarget();
            return;
        }
        MaidHealing.worked(maid);
        PlacedBlockTracker.forget(level.dimension(), pos);
        int targetCount = 0;
        PersonalTaste.practice(maid,job.collectMode?BusyRegistry.COLLECT:BusyRegistry.MINING,1);
        for (ItemStack drop : drops) {
            if (drop.is(job.targetItem)) {
                targetCount += drop.getCount();
            }
        }
        if (job.collectMode) {
            // Chance drops: only count the item when it ACTUALLY dropped. A dry roll breaks the
            // block but yields nothing, so counting it (the old "+1") would finish the task with
            // far fewer apples than requested.
            job.obtained += targetCount;
            job.brokenBlocks++;
            // [Max-favour bonus] a chance-drop that rolled nothing is granted anyway with a fixed
            // chance, so rare drops (apples, flint, ...) become reliable.
            if (targetCount == 0 && FavorabilityBonus.isMaxLevel(maid)
                    && maid.getRandom().nextFloat() < FavorabilityBonus.COLLECT_DROP_CHANCE) {
                ItemStack bonus = new ItemStack(job.targetItem);
                TaskOutput.give(maid, bonus);
                job.loot.merge(job.targetItem, 1, Integer::sum);
                job.obtained += 1;
            }
        } else {
            // Count BLOCKS dug, not the items dropped: one redstone/lapis ore drops several items,
            // and "dig 10 blocks" must not finish after only 2-3 ores.
            job.mined += 1;
            if (job.teamStep != null) TeamOrder.progress(maid, job.teamStep, 1);
            if (job.shared != null) {
                job.shared.mined++; job.shared.stalledTicks = 0;
                job.shared.contributions.merge(job.maidId,1,Integer::sum);
            }
        }
        for (ItemStack drop : drops) {
            if (drop.isEmpty()) {
                continue;
            }
            TaskOutput.give(maid, drop.copy());
            job.loot.merge(drop.getItem(), drop.getCount(), Integer::sum);
        }
        if(job.soloOrder){
            SoloMineOrders.progress(maid,job.mined);
            SoloMineOrders.checkpoint(job.maidId,job.jobTicks,job.originY,job.loot);
        }

        if (!tool.isEmpty() && tool.isDamageableItem() && tool.isCorrectToolForDrops(state)
                && FavorabilityBonus.shouldConsumeDurability(maid)) {
            tool.hurtAndBreak(1, maid, EquipmentSlot.MAINHAND);
        }
        job.previousMined = pos;
        if(!job.collectMode && job.mined%8==0){
            PersonalTaste.work(maid,40,"完成一批挖掘");
            PersonalTaste.learn(maid,"方块:"+BuiltInRegistries.BLOCK.getKey(state.getBlock()),state.getBlock().getName().getString(),35,"采掘成功");
        }
        job.failedStands.clear();
        job.clearTarget();
        // A new target may be in another direction: drop the locked bridge direction and any stale
        // obstacle memory (it may point 9 blocks away from where she is now).
        job.bridgeDirection = null;
        job.edgeTicks = 0;
        job.obstacle = null;
        job.obstacleProgress = 0.0;
        job.obstacleStage = -1;
        job.narrowHold = 0;
    }

    private static double progressPerTick(BlockState state, ServerLevel level, BlockPos pos, ItemStack tool, EntityMaid maid) {
        float hardness = state.getDestroySpeed(level, pos);
        if (hardness < 0.0F) {
            return 0.0;
        }
        if (hardness == 0.0F) {
            return 1.0;
        }
        float speed = Math.max(1.0F, tool.getDestroySpeed(state));
        boolean correctTool = tool.isCorrectToolForDrops(state);
        double base = Math.max((double) speed / hardness / (correctTool ? 30.0 : 100.0), MIN_PROGRESS_PER_TICK);
        if (FavorabilityBonus.isMaxLevel(maid)) {
            base *= FavorabilityBonus.MINING_SPEED_MULT;
        }
        return base;
    }

    /** True when at least one slot is empty or can still stack more of what it holds. */
    private static boolean hasDropSpace(EntityMaid maid) {
        try {
            var inv = maid.getMaidInv();
            for (int slot = 0; slot < inv.getSlots(); slot++) {
                var stack = inv.getStackInSlot(slot);
                if (stack.isEmpty()) {
                    return true;
                }
                if (stack.isStackable() && stack.getCount() < stack.getMaxStackSize()) {
                    return true;
                }
            }
            return false;
        } catch (Exception exception) {
            LOGGER.warn("could not read backpack of maid={}, assuming there is room: {}", maid.getUUID(), exception.toString());
            return true;
        }
    }

    /** Number of completely empty backpack slots (a rough "can still pick things up" check). */
    private static int freeSlots(EntityMaid maid) {
        try {
            ItemStackHandler inv = maid.getMaidInv();
            int free = 0;
            for (int slot = 0; slot < inv.getSlots(); slot++) {
                if (inv.getStackInSlot(slot).isEmpty()) {
                    free++;
                }
            }
            return free;
        } catch (Exception exception) {
            LOGGER.warn("could not count free slots of maid={}, assuming one: {}", maid.getUUID(), exception.toString());
            return 1;
        }
    }

    private static String describeLoot(Job job) {
        if (job.loot.isEmpty()) {
            return "没有掉落物";
        }
        StringBuilder builder = new StringBuilder();
        for (Map.Entry<net.minecraft.world.item.Item, Integer> entry : job.loot.entrySet()) {
            if (builder.length() > 0) {
                builder.append("、");
            }
            builder.append(entry.getValue()).append("x ")
                    .append(BuiltInRegistries.ITEM.getKey(entry.getKey()));
        }
        return builder.toString();
    }

    static String startSupplyBatch(EntityMaid miner, UUID order, Block ore, int count) {
        String error = start(miner, ore, 32, count, false);
        if (error == null) JOBS.get(miner.getUUID()).supplyOrder = order;
        return error;
    }

    static void stopSupplyBatch(EntityMaid miner, UUID order) {
        Job job = JOBS.get(miner.getUUID());
        if (job != null && order.equals(job.supplyOrder)) stop(miner);
    }

    /** Why she stopped short: blocks touching liquid are left alone unless diving was allowed. */
    private static String noMore(Job job, String plain) {
        return job.wetSkipped > 0 ? "剩下的 " + job.wetSkipped + " 块贴着水或岩浆，没有许可我不下水" : plain;
    }

    private static String buildResult(Job job) {
        if (job.collectMode) {
            String name = job.targetItem.getDescription().getString();
            if (job.obtained == 0) {
                return "附近没找到能掉 " + name + " 的方块（翻了 " + job.brokenBlocks
                        + " 格也没出），或者它们够不着。这种物品是概率掉落的，可以换个地方或让我多试几次。";
            }
            return "采到 " + job.obtained + "/" + job.requested + " 个 " + name
                    + "（翻了 " + job.brokenBlocks + " 格方块，概率掉落，实际数量以这个为准），用时 "
                    + String.format("%.1f", job.jobTicks / 20.0) + " 秒。";
        }
        if (job.shared != null) {
            String shortfall = job.shared.mined < job.requested
                    ? "（目标 " + job.requested + " 块，" + noMore(job, "附近都没有了") + "）" : "";
            return "挖好了：全队共挖 " + job.shared.mined + " 块" + shortfall + "，我挖了 " + job.shared.contributions.getOrDefault(job.maidId,0)
                    + " 块，用时 " + String.format("%.1f", job.jobTicks / 20.0) + " 秒。";
        }
        if (job.mined == 0) {
            return "附近没挖到东西（" + noMore(job, "够不着、被挡住或者已经被挖走了") + "）。";
        }
        String loot = describeLoot(job);
        String shortfall = job.mined < job.requested
                ? "（要挖 " + job.requested + " 个，只挖到 " + job.mined + " 个，" + noMore(job, "附近没有了") + "）"
                : "";
        return "挖好了：挖掉 " + job.mined + " 个方块" + shortfall
                + "，用时 " + String.format("%.1f", job.jobTicks / 20.0) + " 秒，拾取：" + loot + "。";
    }

    private static void finish(Job job, EntityMaid maid, String message) {
        if (!JOBS.remove(job.maidId, job)) {
            return;
        }
        if (job.soloOrder) SoloMineOrders.forget(job.maidId);
        BusyRegistry.release(job.maidId, BusyRegistry.MINING);
        TeamOrder.endReason(maid,job.teamStep,message);
        // Restores follow mode / schedule pins / task / restriction and releases the chunk ticket.
        // The ticket is released via the server, so a dead or unloaded maid cannot leak it.
        MinecraftServer server = maid != null && maid.level() instanceof ServerLevel level
                ? level.getServer() : LAST_SERVER;
        if (job.guard != null) {
            job.guard.release(server, maid);
        }
        if(maid!=null && (job.soloOrder || job.shared!=null) && progress(job)>=job.requested) MaidActionManager.result(maid,true);
        if(job.soloOrder || job.shared!=null && JOBS.values().stream().noneMatch(j->j.shared==job.shared)) {
            if(job.soloOrder && maid!=null && java.util.Objects.equals(job.owner,maid.getOwnerUUID()))
                LifeJournal.work(maid,UUID.randomUUID(),"挖掘"+job.block.getName().getString(),job.requested,job.mined,-1,"",job.mined>=job.requested?"达标":"未达标");
            SoloMineOrders.receipt(job.owner,(progress(job)>=job.requested?"已达标：":"未达标收工：")+tally(job)
                    +(job.soloOrder?"，累计用时 "+String.format("%.1f",job.jobTicks/20.0)+" 秒，拾取："+describeLoot(job):""));
            if(job.shared!=null && progress(job)>=job.requested && MaidConfig.COMPANIONS.get())
                CompanionBonds.worked(server,job.owner,job.shared.contributions);
            if(progress(job)>=job.requested && job.mined>0 && job.soloOrder && maid!=null && java.util.Objects.equals(job.owner,maid.getOwnerUUID()))LifeJournal.completed(maid,progress(job),job.mined);
            if(job.shared!=null && progress(job)>=job.requested)
                LifeJournal.cooperation(server,job.owner,job.shared.contributions,progress(job),job.shared.anyLog?"原木":job.block.getName().getString());
        }
        if (maid != null && job.supplyOrder != null) {
            TeamSupplies.batchFinished(maid, job.supplyOrder, job.block == Blocks.IRON_ORE,
                    job.loot.getOrDefault(job.block == Blocks.IRON_ORE ? Items.RAW_IRON : Items.COAL, 0));
        }
        // Log only - no chat spam for the mining report.
        LOGGER.info("mine job finish maid={} mined={} ticks={} jobTicks={} followRestored={} msg={}",
                job.maidId, job.mined, job.ticks, job.jobTicks, maid != null && !maid.isHomeModeEnable(), message);
    }
}
