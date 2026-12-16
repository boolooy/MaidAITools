package com.miao.maidtools;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.phys.Vec3;

/** Per-trip surface waypoints. Never place blocks, teleport, or steer through an obstacle. */
final class WaterRoute {
    private BlockPos goal;
    private final Map<BlockPos,Integer> rejected=new HashMap<>();
    private int nextSearch,stale,elapsed;
    private double best=Double.MAX_VALUE;
    private static final Map<EntityMaid,WaterRoute> following=new WeakHashMap<>();
    static void reset(){following.clear();}
    static void follow(EntityMaid m){
        if(!m.isInWater() || m.isHomeModeEnable() || !m.canBrainMoving() || m.getTarget()!=null || m.isUsingItem()
                || BusyRegistry.isBusy(m.getUUID()) || FoodVisit.away(m.getUUID()) || !(m.getOwner() instanceof ServerPlayer p)
                || p.level()!=m.level() || !p.isAlive() || p.isSpectator() || p.isInWater() || m.distanceToSqr(p)<16
                || m.getTask()!=com.github.tartaricacid.touhoulittlemaid.entity.task.TaskManager.getIdleTask()) {
            var old=following.remove(m);
            if(old!=null && !BusyRegistry.isBusy(m.getUUID()))old.release(m);
            return;
        }
        var trip=following.computeIfAbsent(m,k->new WaterRoute());
        if(trip.elapsed<30){trip.elapsed++;return;}
        if(trip.elapsed<240) {
            try {trip.swim(m,p.blockPosition());}
            catch(RuntimeException ex){trip.elapsed=240;MaidAiToolsMod.LOGGER.warn("follow water recovery skipped",ex);}
        } else if(trip.elapsed++==240) trip.release(m);
        else if(trip.elapsed>=300)trip.clear();
    }
    private void release(EntityMaid m){
        var target=m.getBrain().getMemory(MemoryModuleType.WALK_TARGET);
        if(goal!=null && target.isPresent() && goal.equals(target.get().getTarget().currentBlockPosition())) {
            m.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
            m.getNavigationManager().getWaterNavigation().stop();
        }
    }

    static boolean dry(ServerLevel level,BlockPos at){
        if(!level.hasChunkAt(at) || !level.getWorldBorder().isWithinBounds(at))return false;
        var floor=level.getBlockState(at.below());
        if(!floor.isFaceSturdy(level,at.below(),Direction.UP) || !floor.getFluidState().isEmpty()
                || floor.is(Blocks.MAGMA_BLOCK) || floor.is(Blocks.CAMPFIRE) || floor.is(Blocks.SOUL_CAMPFIRE))return false;
        for(int i=0;i<2;i++){
            var pos=at.above(i);var state=level.getBlockState(pos);
            if(!state.getFluidState().isEmpty() || !state.getCollisionShape(level,pos).isEmpty() || state.is(Blocks.FIRE)
                    || state.is(Blocks.SOUL_FIRE) || state.is(Blocks.POWDER_SNOW) || state.is(Blocks.SWEET_BERRY_BUSH))return false;
        }
        return true;
    }
    static boolean touchesFluid(ServerLevel level,Path path){
        for(int i=0;i<path.getNodeCount();i++) {
            var p=path.getNodePos(i);
            if(!level.hasChunkAt(p)||!level.getFluidState(p).isEmpty()||!level.getFluidState(p.above()).isEmpty())return true;
        }
        return false;
    }
    static boolean clearPath(ServerLevel level,Path path,boolean water){
        if(path==null || !path.canReach() || path.getNodeCount()==0)return false;
        for(int i=0;i<path.getNodeCount();i++){
            var pos=path.getNodePos(i);
            if(!level.hasChunkAt(pos) || !level.getWorldBorder().isWithinBounds(pos))return false;
            var fluid=level.getFluidState(pos);
            if(!fluid.isEmpty() && (!water || !fluid.is(FluidTags.WATER)))return false;
            if(level.getFluidState(pos.above()).is(FluidTags.LAVA) || level.getFluidState(pos.below()).is(FluidTags.LAVA))return false;
            if(i>0 && path.getNodePos(i-1).getY()-pos.getY()>1 && fluid.isEmpty())return false;
        }
        return true;
    }
    static Path landPath(EntityMaid m,Set<BlockPos> goals){
        if(goals.isEmpty())return null;
        var level=(ServerLevel)m.level();var nav=m.getNavigation();
        float old=m.getPathfindingMalus(PathType.WATER);
        try {
            m.setPathfindingMalus(PathType.WATER,-1);
            var path=nav.createPath(goals,0);
            if(path!=null && path==nav.getPath() && (!goals.contains(path.getTarget()) || !clearPath(level,path,false))) {
                nav.stop();path=nav.createPath(goals,0);
            }
            return clearPath(level,path,false) && goals.contains(path.getTarget())?path:null;
        } finally {m.setPathfindingMalus(PathType.WATER,old);}
    }

    private static boolean surface(ServerLevel level,BlockPos p){
        return level.hasChunkAt(p) && level.getWorldBorder().isWithinBounds(p) && level.getFluidState(p).is(FluidTags.WATER)
                && level.getBlockState(p).getCollisionShape(level,p).isEmpty() && level.getBlockState(p.above()).isAir()
                && level.getBlockState(p.above(2)).isAir();
    }
    private record Candidate(BlockPos pos,double score) {}
    private BlockPos find(EntityMaid m,BlockPos dest,int radius){
        var level=(ServerLevel)m.level();BlockPos origin=m.blockPosition();
        var flow=level.getFluidState(origin).getFlow(level,origin);
        var candidates=new PriorityQueue<Candidate>(Comparator.comparingDouble(Candidate::score).reversed());
        var steer=Vec3.atCenterOf(dest).subtract(m.position()).multiply(1,0,1).normalize();
        for(int x=-radius;x<=radius;x++)for(int z=-radius;z<=radius;z++){
            if(x*x+z*z>radius*radius)continue;
            BlockPos col=origin.offset(x,0,z);if(!level.hasChunkAt(col)) continue;
            for(int y=2;y>=-1;y--){
                var at=col.above(y);
                boolean wet=surface(level,at);
                if(wet && (x*x+z*z<16 || steer.x*x+steer.z*z<2))continue;
                if(!wet && !dry(level,at))continue;
                if(rejected.containsKey(at))continue;
                double distance=Math.hypot(x,z);
                double ahead=steer.x*x+steer.z*z;
                double current=(flow.x*x+flow.z*z)/Math.max(1,distance);
                double score=WaterScore.rank(wet,distance,ahead,current);
                if(candidates.size()<24 || score<candidates.peek().score){
                    candidates.add(new Candidate(at,score));if(candidates.size()>24)candidates.poll();
                }
                break;
            }
        }
        var sorted=new ArrayList<>(candidates);sorted.sort(Comparator.comparingDouble(Candidate::score));
        var nav=m.getNavigationManager().getWaterNavigation();
        for(int i=0;i<sorted.size();i+=8){
            var targets=new HashSet<BlockPos>();
            for(int k=i;k<Math.min(i+8,sorted.size());k++)targets.add(sorted.get(k).pos);
            var route=nav.createPath(targets,0);
            if(clearPath(level,route,true) && targets.contains(route.getTarget()) && nav.moveTo(route,1.2))return route.getTarget();
        }
        return null;
    }

    void clear(){if(elapsed==0)return;goal=null;elapsed=stale=nextSearch=0;best=Double.MAX_VALUE;rejected.clear();}
    boolean swim(EntityMaid m,BlockPos dest){
        var level=(ServerLevel)m.level(); int now=m.tickCount;
        if(++elapsed>400)return false;
        if(m.getSwimManager().isGoingToBreath())return true;
        var nav=m.getNavigationManager().getWaterNavigation();
        if(m.isUnderWater() && (m.getAirSupply()<120 || level.getFluidState(m.blockPosition().above()).is(FluidTags.WATER))) {
            // Ascend through a clear water column before choosing a horizontal exit.
            for(int y=0;y<16;y++) {
                var at=m.blockPosition().above(y);
                if(!level.getFluidState(at).is(FluidTags.WATER) || !level.getBlockState(at).getCollisionShape(level,at).isEmpty())break;
                if(surface(level,at)) {
                    goal=at;best=Double.MAX_VALUE;stale=0;
                    m.getJumpControl().jump();
                    m.getBrain().setMemory(MemoryModuleType.WALK_TARGET,new WalkTarget(at,1.15f,0));
                    if(now%10==0)nav.moveTo(at.getX()+.5,at.getY()+.8,at.getZ()+.5,1.15);
                    return true;
                }
            }
        }
        if(goal!=null){
            double distance=m.position().distanceTo(Vec3.atBottomCenterOf(goal));
            if(distance<best-.3){best=distance;stale=0;}else stale++;
            if(stale>45 || !dry(level,goal) && !surface(level,goal) || distance<1.6 && surface(level,goal)){
                if(stale>45)rejected.put(goal,now+160);
                nav.stop();goal=null;nextSearch=now;
            }
        }
        if(goal==null && now>=nextSearch){
            rejected.values().removeIf(until->until<=now);
            nextSearch=now+20;best=Double.MAX_VALUE;stale=0;
            goal=find(m,dest,elapsed<20?8:14);
            if(goal!=null) MaidAiToolsMod.LOGGER.debug("shore route maid={} waypoint={} goal={}",m.getUUID(),goal,dest);
        }
        if(goal==null){m.getJumpControl().jump();return true;}
        m.getBrain().setMemory(MemoryModuleType.WALK_TARGET,new WalkTarget(goal,1.2f,0));
        if(now%10==0 && (nav.isDone() || nav.getPath()==null || !goal.equals(nav.getPath().getTarget()))) {
            var path=nav.createPath(Set.of(goal),0);
            if(clearPath(level,path,true) && goal.equals(path.getTarget()))nav.moveTo(path,1.2);
        }
        if(goal.getY()>m.getY() && m.position().distanceToSqr(Vec3.atBottomCenterOf(goal))<5)m.getJumpControl().jump();
        return true;
    }
}
