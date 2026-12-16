package com.miao.maidtools;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.*;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.entity.animal.horse.Horse;
import net.minecraft.world.phys.*;
import net.minecraft.world.level.pathfinder.Path;
import com.google.common.collect.ImmutableList;
import com.miao.maidtools.mixin.BoatSeats;
import net.minecraft.network.protocol.game.ClientboundSetPassengersPacket;
import net.neoforged.neoforge.common.extensions.IEntityExtension;
import net.minecraft.nbt.CompoundTag;

/** Explicit, short-range trips in loaded chunks. No remote mounting or forced chunks. */
public final class MountedTravel {
    private static final Map<UUID,MountedTravel> trips=new HashMap<>();
    private static final String CLAIM="出行";
    private static final String ORIGIN="maid_ai_tools_departure";
    private static final String LAST="maid_ai_tools_last_trip";
    private String operation;private int dryTicks;
    private boolean dock;
    private final EntityMaid maid;private final Entity ride;private final UUID owner;
    private Vec3 goal;private final Vec3 departure;private final int started;
    private TravelParcel parcel;private boolean roundTrip,finished;
    private final Vec3 homeGoal;
    private int lastPlan=-100,stalled;private boolean mounted;private Path ownedPath;
    private boolean soloDriver,waitingForGoal;
    private Vec3 planned;private double bestDistance=Double.MAX_VALUE;private int lastGain;
    private List<TravelMath.Cell> route;private int index;private Vec3 checkpoint;
    private MountedTravel(EntityMaid m,Entity vehicle,ServerPlayer p,Vec3 goal){
        maid=m;ride=vehicle;owner=p.getUUID();this.goal=goal;started=p.server.getTickCount();checkpoint=departure=ride.position();lastGain=started;
        homeGoal=Vec3.atBottomCenterOf(ride.blockPosition()).add(0,departure.y-ride.blockPosition().getY(),0);
    }
    public static boolean active(EntityMaid m){var t=trips.get(m.getUUID());return t!=null && t.maid==m;}
    static String status(UUID id){var t=trips.get(id);return t==null?null:(t.mounted?"已上乘":"正在靠近")+" · "+t.operation
            +(t.roundTrip?(t.parcel==null?"（返程）":"（去程）"):"")
            +(t.ride.getPassengers().size()>1?"（载客）":"")+" · "+(t.goal==null?t.waitingForGoal?"主人同船，等待指定目的地":"跟随主人":"前往 "+BlockPos.containing(t.goal).toShortString()+"，水平距离 "+Math.round(t.goal.subtract(t.ride.position()).horizontalDistance())+" 格");}
    private static CompoundTag data(EntityMaid m){return ((IEntityExtension)m).getPersistentData();}
    private static void rememberRoundTrip(EntityMaid m,ServerPlayer p,Entity vehicle,TravelParcel parcel){
        if(parcel==null)return;
        var sample=parcel.sample();
        TripReceipt.create(data(m),p.getUUID(),vehicle.getUUID(),vehicle.blockPosition().asLong(),vehicle.getY(),
                vehicle.level().dimension().location().toString(),net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(sample.getItem()).toString(),
                sample.getItem().getDescription().getString(),m.level().getGameTime());
    }
    private static void rememberDeparture(EntityMaid maid,Entity ride,UUID owner,boolean replace){
        if(!(ride instanceof Boat))return;
        var prior=data(maid).getCompound(ORIGIN);
        if(!replace && prior.hasUUID("owner") && owner.equals(prior.getUUID("owner")) && prior.hasUUID("ride") && ride.getUUID().equals(prior.getUUID("ride"))
                && prior.getString("dim").equals(ride.level().dimension().location().toString()))return;
        var start=new CompoundTag();start.putUUID("owner",owner);start.putUUID("ride",ride.getUUID());
        start.putString("dim",ride.level().dimension().location().toString());start.putLong("pos",ride.blockPosition().asLong());data(maid).put(ORIGIN,start);
    }
    private static void result(EntityMaid m,String reason){
        if(m.getOwnerUUID()==null)return;
        var last=new CompoundTag();last.putUUID("owner",m.getOwnerUUID());last.putString("reason",reason);data(m).put(LAST,last);
    }
    private static TravelMath.Seat seat(Entity vehicle,EntityMaid m,ServerPlayer p,boolean solo){
        var list=vehicle.getPassengers();
        return TravelMath.seat(vehicle instanceof Boat,list.size(),vehicle.getFirstPassenger()==m,list.size()==2 && list.get(1)==m,
                vehicle.getFirstPassenger()==p,solo && vehicle.getFirstPassenger() instanceof ServerPlayer);
    }
    private boolean driver(ServerPlayer p){
        if(maid.getVehicle()!=ride)return false;
        var decision=seat(ride,maid,p,soloDriver);
        if(decision==TravelMath.Seat.RELEASE)return false;
        if(decision==TravelMath.Seat.SWAP){
            var rider=ride.getFirstPassenger();
            if(rider==null || rider.getVehicle()!=ride || !rider.isAlive())return false;
            ((BoatSeats)ride).maidTools$seats(ImmutableList.of(maid,rider));
            p.serverLevel().getChunkSource().broadcastAndSend(ride,new ClientboundSetPassengersPacket(ride));
        }
        soloDriver=ride.getPassengers().size()==1;
        return ride.getFirstPassenger()==maid && (!(ride instanceof Boat boat) || boat.getControllingPassenger()==maid && boat.isControlledByLocalInstance());
    }
    private static boolean allowed(Entity e,ServerPlayer p){
        if(!e.isAlive() || e.isRemoved() || e.isPassenger() || e.isOnFire() || e.isInLava())return false;
        if(e instanceof Boat boat)return boat.isInWater() && !boat.isUnderWater();
        return e instanceof Horse h && h.isTamed() && !h.isBaby() && h.isSaddled() && p.getUUID().equals(h.getOwnerUUID())
                && !h.isLeashed() && !h.isNoAi() && !h.isInWaterOrBubble();
    }
    static String command(ServerPlayer p,EntityMaid m,String op){
        if(!m.isOwnedBy(p))return "只能指挥自己的女仆。";
        if(op.equals("清除往返记录")){TripReceipt.clear(data(m));return "已清除本女仆的往返记录。";}
        if(op.equals("状态")){
            var line=status(m.getUUID());if(line!=null)return line;
            var last=data(m).getCompound(LAST);String receipt=TripReceipt.summary(data(m),p.getUUID());
            return (m.isPassenger()?"同乘中，未接管驾驶。":"没有出行任务。")
                    +(last.hasUUID("owner") && p.getUUID().equals(last.getUUID("owner"))?"上次："+last.getString("reason"):"")
                    +(receipt.isEmpty()?"":"\n"+receipt);
        }
        if(op.equals("停止")){
            if(!stop(m))return "没有出行任务。";
            result(m,"主人要求停驶。");return "已停止本次出行，未强制下乘。";
        }
        if(op.equals("记下码头")){
            if(!(m.getVehicle() instanceof Boat boat) || m.level()!=p.level() || m.distanceToSqr(p)>144 || !allowed(boat,p))return "请在女仆乘船时靠近她再标记。";
            rememberDeparture(m,boat,p.getUUID(),true);
            return "已将当前船位设为返航点："+boat.blockPosition().toShortString();
        }
        if(op.equals("下乘")){
            if(m.level()!=p.level() || m.distanceToSqr(p)>48*48 || !(m.getVehicle() instanceof Boat || m.getVehicle() instanceof Horse))return "请靠近正在乘船或骑马的女仆。";
            stop(m);return land(m)?"已在落脚点下乘。":"附近没有可用落脚点，请先靠岸或移到平地。";
        }
        boolean special=op.matches("沿视线|靠岸|返航");
        if(!special && !op.matches("[船马](跟随|到点|送货|往返)"))return "可选：船跟随、马跟随、船到点、马到点、沿视线、靠岸、记下码头、返航、船送货、马送货、船往返、马往返、状态、停止、下乘、清除往返记录。";
        var old=trips.get(m.getUUID());
        boolean retarget=old!=null && old.maid==m && old.owner.equals(p.getUUID()) && old.ride instanceof Boat && old.ride==m.getVehicle()
                && old.parcel==null && (special || op.startsWith("船")) && CLAIM.equals(BusyRegistry.current(m.getUUID()));
        if(old!=null && old.parcel!=null)return "仍在送货，请先停止原单再改道。";
        if(old!=null && old.roundTrip && !old.finished)return "正在往返运输，请先完成返程或停止原单再改道。";
        if(m.level()!=p.level() || !m.isAlive() || !p.isAlive() || p.isSpectator() || m.distanceToSqr(p)>144 || m.isUsingItem()
                || m.isOnFire() || m.isInLava() || m.hurtTime>0 || MaidCompanions.talking(m) || MaidActionManager.inConversation(m)
                || m.isSleeping() || m.isMaidInSittingPose() || m.getTarget()!=null || m.isLeashed() || m.isHomeModeEnable()
                || m.getTask()!=com.github.tartaricacid.touhoulittlemaid.entity.task.TaskManager.getIdleTask() || m.getHunger()<25
                || BusyRegistry.isBusy(m.getUUID()) && !retarget || TeamSupplies.assignedMiner(m) || MiningSupplies.active(m) || FoodVisit.away(m.getUUID())
                || SoloMineOrders.pending(m.getUUID())!=null || MaidSocial.guiding(m) || LifeVisits.active(m))return "请让女仆在12格内空闲跟随，先结束其他任务。";
        boolean boat=special || op.startsWith("船");var level=p.serverLevel();
        Entity vehicle=m.getVehicle();
        if(vehicle==null){
            var candidates=level.getEntities(m,m.getBoundingBox().inflate(6),e->(boat?e instanceof Boat:e instanceof Horse) && !e.isVehicle()
                    && e.distanceToSqr(m)<=36 && allowed(e,p) && m.hasLineOfSight(e) && trips.values().stream().noneMatch(t->t.ride==e));
            if(candidates.size()!=1)return candidates.isEmpty()?"6格内没有合适空船或你的已驯服带鞍马。":"有多个可用载具，请只留一个在她6格内。";
            vehicle=candidates.getFirst();
        }
        if(!(boat?vehicle instanceof Boat:vehicle instanceof Horse) || !allowed(vehicle,p) || vehicle.isVehicle() && seat(vehicle,m,p,retarget && old.soloDriver)==TravelMath.Seat.RELEASE)return "载具不匹配或驾驶位已被其他人占用。";
        Vec3 goal=null;TravelParcel parcel=null;
        if(special){
            Boat ship=(Boat)vehicle;var at=ship.blockPosition();var from=new TravelMath.Cell(at.getX(),at.getZ());
            if(op.equals("返航")){
                var start=data(m).getCompound(ORIGIN);
                if(!start.hasUUID("owner") || !p.getUUID().equals(start.getUUID("owner")) || !start.hasUUID("ride") || !ship.getUUID().equals(start.getUUID("ride"))
                        || !start.getString("dim").equals(level.dimension().location().toString()))return "这艘船还没有返航点。请先用‘记下码头’。";
                var original=BlockPos.of(start.getLong("pos"));goal=Vec3.atBottomCenterOf(original);
                var diff=goal.subtract(ship.position());
                if(!level.hasChunkAt(original) || !TravelMath.returnInRange(diff.x,diff.y,diff.z))return "返航点需在同一水面、48格内且已加载。";
            }else{
                java.util.function.BiPredicate<Integer,Integer> open=(x,z)->water(level,ship,x+.5,z+.5);
                var dest=op.equals("靠岸")?TravelMath.dock(from,open,(x,z)->shore(level,new BlockPos(x,at.getY(),z)))
                        :TravelMath.heading(from,p.getYRot(),open);
                if(dest==null)return op.equals("靠岸")?"16格内没有搜到可达的岸边。":"视线方向没有足够开阔的水面，请换个方向。";
                goal=new Vec3(dest.x()+.5,ship.getY(),dest.z()+.5);
            }
        }
        if(op.endsWith("送货") || op.endsWith("往返")){
            parcel=TravelParcel.prepare(m,p);
            if(parcel==null)return "请手持样品，确认女仆背包有同款物品、已绑定可用成品箱且没有待交付。";
            goal=parcel.target().getCenter();
            if(goal.distanceToSqr(vehicle.position())>40*40 || boat && Math.abs(goal.y-vehicle.getY())>2.5)return "成品箱需在40格内；水运请使用岸边箱。";
        }
        if(op.endsWith("到点")){
            var hit=p.pick(40,1,true);if(!(hit instanceof BlockHitResult block) || hit.getType()!=HitResult.Type.BLOCK || !level.hasChunkAt(block.getBlockPos()))return "请瞄准40格内已加载的水面或地面。";
            goal=block.getLocation();
            if(boat && Math.abs(goal.y-vehicle.getY())>2 || goal.distanceToSqr(vehicle.position())>48*48)return "目的地过远或水面高度不符。";
        }
        var trip=new MountedTravel(m,vehicle,p,goal);
        trip.operation=op;trip.dock=op.equals("靠岸");trip.roundTrip=op.endsWith("往返");
        if(!retarget){String busy=BusyRegistry.tryClaim(m.getUUID(),CLAIM);if(busy!=null)return busy;}
        else old.brake();
        trip.parcel=parcel;trip.mounted=m.getVehicle()==vehicle;trip.soloDriver=retarget && old.soloDriver;
        if(trip.roundTrip)rememberRoundTrip(m,p,vehicle,parcel);
        trips.put(m.getUUID(),trip);LifeDirector.cancel(m);
        if(trip.mounted && !trip.driver(p)){stop(m);return "未取得驾驶位，已停止。";}
        if(trip.mounted)rememberDeparture(m,vehicle,p.getUUID(),false);
        trip.waitingForGoal=trip.mounted && goal==null && p.getVehicle()==vehicle;
        if(trip.waitingForGoal)return "主人已同船，等待目的地。看向要去的方向输入 ---出行 沿视线 "+m.getName().getString()+"，或瞄准水面用船到点。";
        return "已接出行委托："+status(m.getUUID())+(parcel==null?"。":"，计划送女仆背包中的 "+parcel.sample().getItem().getDescription().getString()+" ×1，尚未入箱。");
    }
    static void tick(MinecraftServer server){
        if(trips.isEmpty())return;
        for(var t:List.copyOf(trips.values()))try{
            var p=server.getPlayerList().getPlayer(t.owner);String reason=t.advance(p,server.getTickCount());
            if(reason!=null){stop(t.maid);if(t.owner.equals(t.maid.getOwnerUUID())){result(t.maid,reason);if(p!=null)TaskStatus.askOwner(t.maid,reason);}
                MaidAiToolsMod.LOGGER.info("trip end maid={} mode={} ticks={} reason={}",t.maid.getUUID(),t.operation,server.getTickCount()-t.started,reason);}
        }catch(RuntimeException ex){stop(t.maid);MaidAiToolsMod.LOGGER.warn("travel ended",ex);}
    }
    private String advance(ServerPlayer p,int tick){
        if(p==null || !p.isAlive() || p.isSpectator() || !maid.isOwnedBy(p))return "主人不在场或归属改变，已停驶。";
        if(!maid.isAlive() || maid.isRemoved() || !ride.isAlive() || ride.isRemoved())return "女仆或载具已离开，行程结束。";
        if(maid.level()!=p.level() || ride.level()!=p.level())return "维度改变，已停驶。";
        if(maid.getTarget()!=null || maid.hurtTime>0 || maid.isOnFire())return "遭遇危险或受伤，已停驶。";
        if(maid.getHunger()<15)return "饱食度低于15，已停驶，请先补粮。";
        if(maid.isLeashed() || maid.isHomeModeEnable() || maid.isMaidInSittingPose())return "拴绳、驻留或坐姿限制移动，已停驶。";
        if(maid.getTask()!=com.github.tartaricacid.touhoulittlemaid.entity.task.TaskManager.getIdleTask() || !CLAIM.equals(BusyRegistry.current(maid.getUUID())))return "任务已切换，已停驶。";
        if(maid.distanceToSqr(p)>64*64)return "距离主人超过64格，已停驶。";
        if(!allowed(ride,p)){
            if(ride instanceof Boat boat && mounted && !boat.isInWater() && !boat.isOnFire() && !boat.isInLava() && !boat.isPassenger() && boat.getFirstPassenger()==maid){
                haltBoat(boat);if(++dryTicks<=12)return null;return "船已离开水面，可能搁浅，已停船。";
            }
            return ride instanceof Boat?"船已浸没或状态异常，已停止驾驶。":"坐骑状态变化，请检查水域、鞍具或拴绳。";
        }
        dryTicks=0;
        if(tick-started>12000)return "本次出行已满十分钟，已停止。";
        if(parcel!=null && tick%20==0 && !parcel.valid(maid,p))return "成品箱已更换或不可访问，已停下，未交付。";
        var level=p.serverLevel();
        if(!mounted){
            if(ride.isVehicle() || maid.isPassenger() || tick-started>160 || maid.distanceToSqr(ride)>100)return "没能靠近空闲载具，已停止。";
            if(maid.distanceToSqr(ride)>5 || !maid.hasLineOfSight(ride)){
                if(tick-lastPlan>=15){lastPlan=tick;var nav=maid.getNavigation();var path=nav.createPath(ride,1);
                    if(WaterRoute.clearPath(level,path,ride instanceof Boat) && nav.moveTo(path,1.05))ownedPath=nav.getPath();}
                return null;
            }
            maid.getNavigation().stop();ownedPath=null;
            if(!maid.startRiding(ride))return "载具未允许上乘。";
            mounted=true;lastPlan=-100;lastGain=tick;rememberDeparture(maid,ride,owner,false);
        }
        if(!driver(p))return "已下乘或失去驾驶位，交还控制。";
        if(goal==null && p.getVehicle()==ride){
            if(!waitingForGoal)TaskStatus.askOwner(maid,"主人已坐在后排。请瞄准水面，输入 ---出行 船到点 "+maid.getName().getString()+"；离船后我会继续跟随。");
            waitingForGoal=true;brake();route=null;stalled=0;lastPlan=-100;return null;
        }
        waitingForGoal=false;
        var dest=goal==null?p.position():goal;
        double gap=dest.subtract(ride.position()).horizontalDistance();double radius=goal==null?4:dock?.65:parcel!=null?2.8:2.35;
        if(goal!=null && gap<bestDistance-.45){bestDistance=gap;lastGain=tick;}
        if(goal!=null && tick-lastGain>400)return "长时间无法接近目标，出行已停止。";
        if(gap<=radius && Math.abs(ride.getY()-dest.y)<2.5){
            brake();stalled=0;route=null;lastPlan=-100;
            if(goal==null)return null;
            if(dock && !shore(level,BlockPos.containing(dest)))return "岸边落脚处已变化，已停船，请重新选择。";
            if(roundTrip && parcel!=null){
                boolean[] delivered={false};
                var outcome=parcel.deliver(maid,p,()->delivered[0]=TripReceipt.markDelivered(data(maid),maid.level().getGameTime()));
                if(!outcome.ok() || !delivered[0]){
                    finished=true;TripReceipt.markUndelivered(data(maid),outcome.text(),maid.level().getGameTime());
                    return outcome.text()+" 返程未开始，请处理后再试。";
                }
                parcel=null;goal=homeGoal;planned=null;route=null;index=0;stalled=0;lastPlan=-100;bestDistance=Double.MAX_VALUE;lastGain=tick;checkpoint=ride.position();
                TaskStatus.askOwner(maid,outcome.text()+" 现在返回出发处。");
                return null;
            }
            if(roundTrip){
                boolean passenger=ride instanceof Boat && ride.getPassengers().size()>1;
                boolean landed=!passenger && land(maid);
                finished=true;TripReceipt.markReturned(data(maid),maid.level().getGameTime());
                String handover="往返完成：货物已核实入箱，已返回出发处";
                if(passenger)return handover+"并停船，保留前后座。";
                return handover+(landed?"并下乘。":"；附近没有安全落脚点，仍在载具上。");
            }
            var delivered=parcel==null?new TravelParcel.Delivery(true,""):parcel.deliver(maid,p);
            String handover=delivered.text();
            boolean passenger=ride instanceof Boat && ride.getPassengers().size()>1;
            boolean landed=!passenger && land(maid);String mode=ride instanceof Boat?"乘船":"骑马";
            if(ride.distanceToSqr(departure)>9){LifeJournal.owner(maid,"出行到达",mode);PersonalTaste.practice(maid,mode,1);}
            if(passenger)return handover+"已抵达附近并停船，保留前后座。可再次指定目的地。";
            return handover+(landed?"已到目的地附近并下乘。":"已抵达附近，没有安全落脚点，仍在载具上。");
        }
        if(ride.distanceToSqr(checkpoint)>.49){checkpoint=ride.position();stalled=0;}
        if(++stalled>140)return "前路不通，已停下，请调整位置后再试。";
        if(ride instanceof Boat boat){
            if(boat.getControllingPassenger()!=maid || !boat.isControlledByLocalInstance())return "未取得船的控制权，已停止。";
            if(Math.abs(dest.y-boat.getY())>4)return "目的地不在当前水面附近，已停船。";
            if(tick-lastPlan>=20 && (planned==null || planned.distanceToSqr(dest)>4 || route==null || index>=route.size() || stalled>35)){
                planned=dest;
                lastPlan=tick;index=0;
                var from=boat.blockPosition();var to=BlockPos.containing(dest);
                route=TravelMath.path(new TravelMath.Cell(from.getX(),from.getZ()),new TravelMath.Cell(to.getX(),to.getZ()),radius-.35,
                        (x,z)->water(level,boat,x+.5,z+.5));
            }
            if(route==null){haltBoat(boat);return null;}
            if(index>=route.size()){
                if(route.isEmpty() && gap>radius){
                    var to=BlockPos.containing(dest);route=List.of(new TravelMath.Cell(to.getX(),to.getZ()));
                }else{haltBoat(boat);lastPlan=-100;return null;}
            }
            var target=route.get(index);double dx=target.x()+.5-boat.getX(),dz=target.z()+.5-boat.getZ(),distance=Math.hypot(dx,dz);
            if(distance<.35){
                if(++index>=route.size()){haltBoat(boat);return null;}
                target=route.get(index);dx=target.x()+.5-boat.getX();dz=target.z()+.5-boat.getZ();distance=Math.hypot(dx,dz);
            }
            double yaw=TravelMath.turn(boat.getYRot(),dx,dz);boat.setYRot((float)yaw);maid.setYRot((float)yaw);
            double fx=-Math.sin(Math.toRadians(yaw)),fz=Math.cos(Math.toRadians(yaw));
            double speed=TravelMath.speed(boat.getDeltaMovement().horizontalDistance(),gap-radius+.4,(fx*dx+fz*dz)/distance);
            if(!water(level,boat,boat.getX()+fx*speed*2,boat.getZ()+fz*speed*2)){haltBoat(boat);route=null;return null;}
            boat.setDeltaMovement(fx*speed,boat.getDeltaMovement().y,fz*speed);boat.setPaddleState(speed>.02,speed>.02);boat.hasImpulse=true;
        }else if(ride instanceof Horse horse && tick-lastPlan>=12){
            lastPlan=tick;var nav=horse.getNavigation();var path=nav.createPath(BlockPos.containing(dest),1);
            if(!WaterRoute.clearPath(level,path,false) || WaterRoute.touchesFluid(level,path)){brake();return null;}
            for(int i=0;i<path.getNodeCount();i++){
                var node=path.getNodePos(i);
                if(!WaterRoute.dry(level,node) || !level.getBlockState(node.above(2)).getCollisionShape(level,node.above(2)).isEmpty()){brake();return null;}
            }
            if(nav.moveTo(path,1.1))ownedPath=nav.getPath();
        }
        return null;
    }
    private static boolean shore(ServerLevel level,BlockPos cell){
        int y=cell.getY();
        for(int dx=-2;dx<=2;dx++)for(int dz=-2;dz<=2;dz++){
            if(dx==0 && dz==0 || dx*dx+dz*dz>6.25)continue;
            for(int dy=0;dy<=3;dy++){
                var feet=new BlockPos(cell.getX()+dx,y+dy,cell.getZ()+dz);
                if(level.hasChunkAt(feet) && level.getWorldBorder().isWithinBounds(feet) && WaterRoute.dry(level,feet))return true;
            }
        }
        return false;
    }
    private static boolean water(ServerLevel level,Boat boat,double x,double z){
        var pos=BlockPos.containing(x,boat.getY()+.1,z);
        if(!level.hasChunkAt(pos) || !level.getWorldBorder().isWithinBounds(pos) || level.getFluidState(pos).is(FluidTags.LAVA))return false;
        if(!level.getFluidState(pos).is(FluidTags.WATER) && !level.getFluidState(pos.below()).is(FluidTags.WATER))return false;
        var box=boat.getBoundingBox().move(x-boat.getX(),0,z-boat.getZ()).expandTowards(0,1.5,0);
        return level.hasChunksAt(BlockPos.containing(box.minX,box.minY,box.minZ),BlockPos.containing(box.maxX,box.maxY,box.maxZ)) && level.noCollision(boat,box);
    }
    private static TravelMath.Landing findLanding(EntityMaid m,Entity vehicle,ServerLevel level){
        int refY=(int)Math.floor(vehicle.getY());boolean boat=vehicle instanceof Boat;
        int minDy=boat?0:-1,maxDy=boat?3:2;
        int bx=(int)Math.floor(vehicle.getX()),bz=(int)Math.floor(vehicle.getZ());
        var candidates=new ArrayList<TravelMath.Landing>();
        for(int dx=-4;dx<=4;dx++)for(int dz=-4;dz<=4;dz++)for(int dy=minDy;dy<=maxDy;dy++){
            var feet=new BlockPos(bx+dx,refY+dy,bz+dz);
            double distance=Math.sqrt(Vec3.atCenterOf(feet).distanceToSqr(vehicle.position()));
            if(distance>3.5 || !level.hasChunkAt(feet) || !level.getWorldBorder().isWithinBounds(feet))continue;
            if(!WaterRoute.dry(level,feet))continue;
            var stand=new Vec3(feet.getX()+.5,feet.getY(),feet.getZ()+.5);
            if(!level.noCollision(m,m.getBoundingBox().move(stand.subtract(m.position()))))continue;
            candidates.add(new TravelMath.Landing(feet.getX(),feet.getY(),feet.getZ(),distance));
        }
        return TravelMath.chooseLanding(candidates,refY,boat);
    }
    private static boolean land(EntityMaid m){
        if(!(m.level() instanceof ServerLevel level) || m.getVehicle()==null)return false;
        var best=findLanding(m,m.getVehicle(),level);if(best==null)return false;
        m.stopRiding();if(m.isPassenger())return false;
        m.setDeltaMovement(Vec3.ZERO);
        m.teleportTo(level,best.x()+.5,best.y(),best.z()+.5,java.util.Set.of(),m.getYRot(),0f);
        return true;
    }
    private static void haltBoat(Boat boat){boat.setDeltaMovement(0,boat.getDeltaMovement().y,0);boat.setPaddleState(false,false);boat.hasImpulse=true;}
    private void brake(){
        if(ride instanceof Boat boat && ride.getFirstPassenger()==maid && boat.getControllingPassenger()==maid)haltBoat(boat);
        if(ownedPath!=null){var nav=mounted && ride instanceof Horse horse?horse.getNavigation():maid.getNavigation();
            if(nav.getPath()==ownedPath && (!mounted || ride.getFirstPassenger()==maid))nav.stop();ownedPath=null;}
    }
    public static boolean stop(EntityMaid m){
        var t=trips.remove(m.getUUID());if(t==null)return false;
        if(t.roundTrip && !t.finished){
            boolean sent=t.parcel==null;
            TripReceipt.stop(data(m),sent?"返程中断，已核实入箱，尚未回到出发处。":"去程中断，尚未交付，货物留在原处。",m.level().getGameTime());
        }
        BusyRegistry.release(m.getUUID(),CLAIM);t.brake();return true;
    }
    static void reset(){for(var t:List.copyOf(trips.values()))stop(t.maid);}
}
