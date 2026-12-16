package com.miao.maidtools;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.util.*;
import java.util.regex.Pattern;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.*;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.*;
import net.neoforged.neoforge.common.ItemAbilities;
import net.neoforged.neoforge.common.extensions.IItemStackExtension;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.items.ItemHandlerHelper;
import net.neoforged.neoforge.network.PacketDistributor;

public final class FarmPlots {
    private FarmPlots() {}
    private record Layout(List<BlockPos> soil,List<BlockPos> holes) {}
    private static final class Proposal {
        final UUID maid;
        final BlockPos origin;
        final int radius;
        final Set<BlockPos> rejected=new HashSet<>();
        List<BlockPos> shape;
        Layout layout;
        Proposal(EntityMaid m,int radius){maid=m.getUUID();origin=m.blockPosition().below();this.radius=radius;}
    }
    private static final class Selection {
        final ServerLevel level;
        final List<BlockPos> vertices=new ArrayList<>();
        List<BlockPos> cells=List.of();
        boolean closed;
        Proposal proposal;
        Selection(ServerLevel level){this.level=level;}
    }
    private static final Map<ServerPlayer,Selection> selections=new WeakHashMap<>();
    static boolean awaiting(ServerPlayer owner, EntityMaid maid) {
        Selection s = selections.get(owner);
        return s != null && s.proposal != null && s.proposal.maid.equals(maid.getUUID());
    }
    private static final Pattern MOVE=Pattern.compile("(?:往|向)?([东西南北])(?:边|面|方)?(?:偏移|平移|移动|移|挪|偏)?([0-9]{1,2}|[一二两三四五六七八九十])?(?:格|块)?");
    private static final Map<UUID, FieldJob> jobs = new HashMap<>();
    private static final String TILLING = "耕地";
    private static final class FieldJob {
        final EntityMaid maid;
        final ServerLevel level;
        final JobStateGuard guard;
        final List<BlockPos> cells = new ArrayList<>();
        final Set<BlockPos> holes;
        int index, skipped, walking;
        double closest = Double.POSITIVE_INFINITY;
        FieldJob(EntityMaid maid, ServerLevel level, Layout layout) {
            this.maid = maid;
            this.level = level;
            holes = Set.copyOf(layout.holes);
            cells.addAll(layout.holes);
            layout.soil.stream().filter(p -> !holes.contains(p)).forEach(cells::add);
            guard = JobStateGuard.acquire(maid);
        }
        void next(boolean skippedCell) {
            if (skippedCell) skipped++;
            index++;
            walking = 0;
            closest = Double.POSITIVE_INFINITY;
        }
    }
    static void clear(){
        for (var job : List.copyOf(jobs.values())) stop(job.maid);
        selections.clear();
    }
    public static boolean stop(EntityMaid maid) {
        var job = jobs.remove(maid.getUUID());
        if (job == null) return false;
        maid.getNavigation().stop();
        job.guard.release(job.level.getServer(), maid);
        BusyRegistry.release(maid.getUUID(), TILLING);
        return true;
    }
    private static boolean hoe(ItemStack stack){return stack.getItem() instanceof HoeItem || ((IItemStackExtension)(Object)stack).canPerformAction(ItemAbilities.HOE_TILL);}
    private static Selection selection(ServerPlayer owner){
        var current=selections.get(owner);
        if(current==null || current.level!=owner.serverLevel()){current=new Selection(owner.serverLevel());selections.put(owner,current);}
        return current;
    }
    private static void tell(ServerPlayer owner,String text){owner.sendSystemMessage(Component.literal(text));}
    private static void preview(ServerPlayer owner,List<BlockPos> cells){
        if(!cells.isEmpty())PacketDistributor.sendToPlayer(owner,new FarmPreview(cells));
    }
    static void refresh(){
        for(var entry:selections.entrySet()){
            var owner=entry.getKey();var s=entry.getValue();
            if(owner.isRemoved() || owner.serverLevel()!=s.level)continue;
            if(s.proposal==null)preview(owner,s.cells);
            else if(s.proposal.layout!=null)preview(owner,s.proposal.layout.soil);
        }
    }
    static void mark(PlayerInteractEvent.RightClickBlock e){
        if(e.getEntity().isSpectator() || !e.getEntity().isShiftKeyDown() || !hoe(e.getItemStack()))return;
        e.setCanceled(true);e.setCancellationResult(InteractionResult.SUCCESS);
        if(!(e.getEntity() instanceof ServerPlayer owner))return;
        var s=selection(owner);var p=e.getPos().immutable();
        if(s.closed || s.proposal!=null){s.vertices.clear();s.closed=false;s.proposal=null;s.cells=List.of();}
        var points=s.vertices;
        if(!points.isEmpty() && points.getFirst().getY()!=p.getY()){tell(owner,"所有标记点必须在同一高度。");return;}
        boolean closing=!points.isEmpty() && p.equals(points.getFirst());
        if(closing && points.size()<3){tell(owner,"至少需要三个不同的顶点。");return;}
        if(!closing && (points.contains(p) || points.size()>=64)){tell(owner,"顶点重复或过多，请点起点闭合或取消圈地。");return;}
        if(!points.isEmpty()){
            var last=points.getLast();
            for(int i=closing?1:0;i<points.size()-2;i++){
                var a=points.get(i);var b=points.get(i+1);
                if(Line2D.linesIntersect(a.getX(),a.getZ(),b.getX(),b.getZ(),last.getX(),last.getZ(),p.getX(),p.getZ())){
                    tell(owner,"边界不能自交，请换一个点。");return;
                }
            }
        }
        var next=new ArrayList<>(points);if(!closing)next.add(p);
        try{s.cells=raster(next,closing);}catch(IllegalArgumentException ex){tell(owner,ex.getMessage());return;}
        if(!closing)points.add(p);s.closed=closing;
        preview(owner,s.cells);
        tell(owner,closing?"圈地已闭合。用 ---女仆名 耕地 让她预览这片地。":"已标记 "+p.toShortString()+"。继续点同层顶点，点回起点闭合。");
    }
    private static List<BlockPos> raster(List<BlockPos> points,boolean closing){
        var path=new Path2D.Double();var first=points.getFirst();path.moveTo(first.getX(),first.getZ());
        long area=0;
        for(int i=0;i<points.size();i++){
            var a=points.get(i);var b=points.get((i+1)%points.size());
            area+=(long)(a.getX()-first.getX())*(b.getZ()-first.getZ())-(long)(b.getX()-first.getX())*(a.getZ()-first.getZ());
            path.lineTo(a.getX(),a.getZ());
        }
        if(closing && area==0)throw new IllegalArgumentException("标记不能全部在一条直线上。");
        path.closePath();var bounds=path.getBounds();
        if((long)(bounds.width+1)*(bounds.height+1)>256)throw new IllegalArgumentException("单片外框最多256格，请缩小或分片。");
        List<BlockPos> result=new ArrayList<>();
        for(int x=bounds.x;x<=bounds.x+bounds.width;x++)for(int z=bounds.y;z<=bounds.y+bounds.height;z++){
            boolean inside=path.contains(x,z);
            for(int i=0;!inside && i<points.size();i++){
                var a=points.get(i);var b=points.get((i+1)%points.size());
                inside=Line2D.ptSegDistSq(a.getX(),a.getZ(),b.getX(),b.getZ(),x,z)<1e-9;
            }
            if(inside)result.add(new BlockPos(x,first.getY(),z));
        }
        return List.copyOf(result);
    }
    private static boolean usable(ServerPlayer owner,BlockPos p){
        var level=owner.serverLevel();
        if(!level.hasChunkAt(p) || !level.getWorldBorder().isWithinBounds(p) || !level.mayInteract(owner,p) || !owner.mayBuild()
                || PlacedBlockTracker.isPlayerPlaced(level.dimension(),p) || !clearable(owner,p.above()))return false;
        var state=level.getBlockState(p);
        return state.is(Blocks.DIRT)||state.is(Blocks.GRASS_BLOCK)||state.is(Blocks.DIRT_PATH)||state.is(Blocks.ROOTED_DIRT)||state.is(Blocks.COARSE_DIRT);
    }
    private static boolean clearable(ServerPlayer owner, BlockPos pos) {
        var level = owner.serverLevel();
        var plant = level.getBlockState(pos);
        if (plant.isAir()) return true;
        if (!(plant.getBlock() instanceof BushBlock) || plant.getBlock() instanceof CropBlock
                || plant.hasBlockEntity() || !plant.getFluidState().isEmpty()
                || !level.mayInteract(owner,pos) || PlacedBlockTracker.isPlayerPlaced(level.dimension(),pos)) return false;
        var upper = pos.above();
        return !(plant.getBlock() instanceof DoublePlantBlock) || (level.mayInteract(owner,upper)
                && !PlacedBlockTracker.isPlayerPlaced(level.dimension(),upper));
    }
    private static boolean wet(ServerLevel level,BlockPos p){
        for(var q:BlockPos.betweenClosed(p.offset(-4,0,-4),p.offset(4,1,4)))
            if(level.hasChunkAt(q) && level.getFluidState(q).is(FluidTags.WATER))return true;
        return false;
    }
    private static boolean contained(ServerLevel level,BlockPos p){
        for(var dir:Direction.values())if(dir!=Direction.UP){var q=p.relative(dir);
            if(!level.hasChunkAt(q)||!level.getBlockState(q).isFaceSturdy(level,q,dir.getOpposite()))return false;}
        return true;
    }
    private static Layout layout(ServerPlayer owner,List<BlockPos> shape){
        var level=owner.serverLevel();var soil=shape.stream().filter(p->usable(owner,p)).toList();
        if(soil.isEmpty())return null;
        BitSet dry=new BitSet();for(int i=0;i<soil.size();i++)if(!wet(level,soil.get(i)))dry.set(i);
        if(dry.isEmpty())return new Layout(soil,List.of());
        if(level.dimensionType().ultraWarm())return null;
        var candidates=soil.stream().filter(p->contained(level,p)).toList();var covers=new ArrayList<BitSet>();
        for(var p:candidates){var covered=new BitSet();for(int i=dry.nextSetBit(0);i>=0;i=dry.nextSetBit(i+1)){
            var q=soil.get(i);if(Math.abs(p.getX()-q.getX())<=4 && Math.abs(p.getZ()-q.getZ())<=4)covered.set(i);
        }covers.add(covered);}
        var best=Irrigation.minimum(dry,covers);
        return best==null || best.size()==soil.size()?null:new Layout(soil,best.stream().map(candidates::get).toList());
    }
    private static boolean propose(ServerPlayer owner,Proposal proposal,List<BlockPos> shape,boolean strict){
        if(!Collections.disjoint(proposal.rejected,shape))return false;
        if(strict && !shape.stream().allMatch(p->usable(owner,p)))return false;
        var plan=layout(owner,shape);if(plan==null)return false;
        proposal.shape=shape;proposal.layout=plan;return true;
    }
    private static boolean search(ServerPlayer owner,Proposal proposal,List<BlockPos> offsets){
        if(owner.serverLevel().dimensionType().ultraWarm())return false;
        for(int ring=0;ring<=proposal.radius;ring++)for(int dx=-ring;dx<=ring;dx++)for(int dz=-ring;dz<=ring;dz++){
            if(Math.max(Math.abs(dx),Math.abs(dz))!=ring)continue;
            for(int dy:new int[]{0,-1,1,-2,2}){
                var base=proposal.origin.offset(dx,dy,dz);
                if(!usable(owner,base))continue;
                var shape=offsets.stream().map(base::offset).toList();
                if(propose(owner,proposal,shape,true))return true;
            }
        }return false;
    }
    private static String question(ServerPlayer owner,Proposal p){
        preview(owner,p.layout.soil);
        return "这片地可以吗？位置 "+p.shape.getFirst().toShortString()+"，耕地 "+(p.layout.soil.size()-p.layout.holes.size())+" 格，新水坑 "+p.layout.holes.size()+" 个。---#耕地+ 开工，---#耕地- 换地，---#耕地取消 撤销；也可输入 ---往东3格。";
    }
    public static String request(EntityMaid maid,int count,int radius){
        if(!(maid.getOwner() instanceof ServerPlayer owner) || maid.level()!=owner.level())return "请主人与女仆在同一维度选地。";
        if(jobs.containsKey(maid.getUUID()))return "我正在逐格开垦。";
        var s=selection(owner);if(s.proposal!=null)return "已有待确认的耕地，请先确认、换地或取消。";
        if(!s.vertices.isEmpty()&&!s.closed)return "请先点回起点，闭合标记区域。";
        var p=new Proposal(maid,Math.clamp(radius,2,24));
        try{
            if(s.closed){if(!propose(owner,p,s.cells,false))return "圈内没有可完整灌溉的天然耕地，请重新标记。";}
            else{
                if(count<1 || count>252)return "自动选址支持1～252格耕地；更大的农田请分片。";
                int want=count;var offsets=new ArrayList<BlockPos>();int width=(int)Math.ceil(Math.sqrt(want));
                // Start with the requested footprint. One dry cell on its own cannot be both soil and water.
                for(int i=0;i<want;i++)offsets.add(new BlockPos(i%width,0,i/width));
                boolean found=want==1?propose(owner,p,List.of(p.origin),true):search(owner,p,offsets);
                if(!found && want!=1)return "附近没找到足够大、能安全灌溉的天然平地；可以用锄头圈选。";
                while(!found || p.layout.soil.size()-p.layout.holes.size()<want){
                    int next=offsets.size();if(next>=256)return "水坑占地后空间不足，请分片开垦。";
                    offsets.add(new BlockPos(next%width,0,next/width));
                    found=search(owner,p,offsets);
                    if(!found)return "附近没有足够空间同时容纳耕地和水坑。";
                }
            }
        }catch(IllegalArgumentException e){return e.getMessage();}
        s.proposal=p;return question(owner,p);
    }
    static boolean reply(ServerPlayer owner,String raw){
        var s=selections.get(owner);
        String text=raw.strip().replaceFirst("[。！!]$","");
        if (text.equals("取消耕地") && (s == null || s.proposal == null)) {
            var active=jobs.values().stream().filter(job->job.maid.isOwnedBy(owner)).toList();
            if(active.size()>1){tell(owner,"多位女仆在耕地，请用 ---@女仆全名:#耕地取消 点名。");return true;}
            if(active.size()==1 && stop(active.getFirst().maid)){tell(owner,"已停下耕地，已完成的地块保留。");return true;}
        }
        if(s==null || s.level!=owner.serverLevel())return false;
        if(text.equals("取消圈地")||text.equals("取消耕地")){selections.remove(owner);tell(owner,"已取消耕地选区。");return true;}
        var p=s.proposal;if(p==null)return false;
        var entity=s.level.getEntity(p.maid);var maid=entity instanceof EntityMaid m?m:null;
        if(maid!=null && text.startsWith(maid.getName().getString()+" "))text=text.substring(maid.getName().getString().length()).strip();
        var move=MOVE.matcher(text);boolean deny=text.matches("不行|不可以|不同意|不要|换一块|换个地方|换一片");
        boolean yes=text.matches("可以(?:了)?|行|行吧|同意|同意耕地|确认耕地|没问题|好的?|就这里|就这块|可以开始");
        if(!yes&&!deny&&!move.matches())return false;
        if((yes && !text.endsWith("耕地") || deny && (text.equals("不行") || text.equals("不可以"))) && (SmeltManager.awaitingFuelReply(owner)||MaidSummon.awaitingConfirmation(owner))){tell(owner,"有多个请求。请用 ---#耕地+/-、---#燃料+/- 或 ---#召唤+/- 指明答复（选 + 或 -）。");return true;}
        if(maid==null || !maid.isOwnedBy(owner)){selections.remove(owner);tell(owner,"原女仆已离开，选址已取消。");return true;}
        try{
            if(deny){
                p.rejected.addAll(p.shape);var origin=p.shape.getFirst();var offsets=p.shape.stream().map(q->q.subtract(origin)).toList();
                p.layout=null;
                if(!search(owner,p,offsets)){selections.remove(owner);tell(owner,"附近没有另一片互不重叠的合适土地，请重新圈选。");return true;}
            }else if(move.matches()){
                String n=move.group(2);int d=n==null?1:n.matches("[0-9]+")?Integer.parseInt(n):"一二三四五六七八九十".indexOf(n.replace("两","二"))+1;
                var dir=switch(move.group(1)){case "东"->Direction.EAST;case "西"->Direction.WEST;case "南"->Direction.SOUTH;default->Direction.NORTH;};
                var shape=p.shape.stream().map(q->q.relative(dir,d)).toList();
                if(!propose(owner,p,shape,!s.closed)){p.layout=null;p.shape=shape;tell(owner,"偏移后没有合适地块，不能开工。可继续偏移，或说「不行」换地。");return true;}
            }else{
                if(p.layout==null){tell(owner,"当前没有有效预览，请调整位置。");return true;}
                var fresh=layout(owner,p.shape);
                if(!p.layout.equals(fresh)){p.layout=fresh;tell(owner,fresh==null?"地形已改变，不能开工，请重新选址。":"地形已改变。"+question(owner,p));return true;}
                String message=work(owner,maid,p.layout);
                tell(owner,message);if(jobs.containsKey(maid.getUUID()))selections.remove(owner);return true;
            }
            tell(owner,question(owner,p));
        }catch(IllegalArgumentException e){p.layout=null;tell(owner,e.getMessage());}
        return true;
    }
    private static String work(ServerPlayer owner,EntityMaid maid,Layout plan){
        if(BusyRegistry.isBusy(maid.getUUID()) || FoodVisit.away(maid.getUUID()))return "女仆正在执行其他任务，请稍后再确认。";
        String refuse=MaidHealing.refuseReason(maid);if(refuse==null)refuse=MaidHealing.shortage(maid);if(refuse!=null)return refuse;
        var bag=MaidInventory.carried(maid);int water=0,tool=-1;
        for(int i=0;i<bag.getSlots();i++){var item=bag.getStackInSlot(i);if(item.is(Items.WATER_BUCKET))water+=item.getCount();if(tool<0 && hoe(item))tool=i;}
        if(!hoe(maid.getMainHandItem())&&tool<0)return "缺少锄头，给我后再说「可以」。";
        if(water<plan.holes.size())return "还缺 "+(plan.holes.size()-water)+" 桶水，放进我的背包后再确认。";
        String busy = BusyRegistry.tryClaim(maid.getUUID(), TILLING);
        if (busy != null) return busy;
        jobs.put(maid.getUUID(), new FieldJob(maid,owner.serverLevel(),plan));
        return "好的，我会走过去，先清草、安置水源，再一格一格耕。";
    }
    static void tick(MinecraftServer server) {
        if (server.getTickCount() % 10 != 0) return;
        for (var job : List.copyOf(jobs.values())) advance(job);
    }
    private static void advance(FieldJob job) {
        var maid = job.maid;
        var level = job.level;
        if (!maid.isAlive() || maid.isRemoved() || maid.level()!=level || !(maid.getOwner() instanceof ServerPlayer owner)
                || owner.serverLevel()!=level) {stop(maid);return;}
        if (job.index >= job.cells.size()) {
            if (job.skipped > 0) tell(owner,"有 "+job.skipped+" 格因地形变化、缺水或无法靠近而跳过。");
            stop(maid);return;
        }
        if (FoodVisit.away(maid.getUUID())) return;
        if (MaidHealing.shortage(maid)!=null || maid.isUsingItem()) {maid.getNavigation().stop();return;}
        job.guard.tick(maid);
        JobStateGuard.pinTo(maid);
        var pos = job.cells.get(job.index);
        boolean hole = job.holes.contains(pos);
        if (!usable(owner,pos) || !(hole ? contained(level,pos) : wet(level,pos))) {job.next(true);return;}
        var center = net.minecraft.world.phys.Vec3.atCenterOf(pos.above());
        var hit = level.clip(new net.minecraft.world.level.ClipContext(maid.getEyePosition(), center,
                net.minecraft.world.level.ClipContext.Block.COLLIDER, net.minecraft.world.level.ClipContext.Fluid.NONE, maid));
        if (maid.distanceToSqr(center)>6.25 || (hit.getType()!=net.minecraft.world.phys.HitResult.Type.MISS && !hit.getBlockPos().equals(pos.above()))) {
            double distance = maid.distanceToSqr(center);
            if (distance + 1 < job.closest) {job.closest=distance;job.walking=0;}
            if (++job.walking >= 24) {maid.getNavigation().stop();job.next(true);return;}
            maid.getNavigation().moveTo(center.x, pos.getY()+1, center.z,1.0);
            return;
        }
        maid.getNavigation().stop();
        maid.getLookControl().setLookAt(center.x, pos.getY()+1, center.z);
        var bag = MaidInventory.carried(maid);
        int slot = -1;
        for (int i=0;i<bag.getSlots();i++) if (hole ? bag.getStackInSlot(i).is(Items.WATER_BUCKET) : hoe(bag.getStackInSlot(i))) {slot=i;break;}
        if (slot<0) {tell(owner,hole?"水桶用完了，先停在这里。":"没有可用的锄头了，先停在这里。");stop(maid);return;}
        if (!level.isEmptyBlock(pos.above())) {
            maid.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
            if (!level.destroyBlock(pos.above(),true,maid)) job.next(true);
            else MaidHealing.worked(maid);
            return;
        }
        var selected = bag.getStackInSlot(slot);
        if (selected!=maid.getMainHandItem()) {
            bag.setStackInSlot(slot,maid.getMainHandItem());
            maid.setItemSlot(EquipmentSlot.MAINHAND,selected);
        }
        maid.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
        boolean changed;
        if (hole) {
            changed=level.setBlock(pos,Blocks.WATER.defaultBlockState(),3);
            if (changed) {
                selected.shrink(1);
                if(selected.isEmpty()) maid.setItemSlot(EquipmentSlot.MAINHAND,new ItemStack(Items.BUCKET));
                else {var rest=ItemHandlerHelper.insertItemStacked(maid.getMaidInv(),new ItemStack(Items.BUCKET),false);if(!rest.isEmpty())Block.popResource(level,maid.blockPosition(),rest);}
                level.playSound(null,pos,net.minecraft.sounds.SoundEvents.BUCKET_EMPTY,net.minecraft.sounds.SoundSource.BLOCKS,1,1);
            }
        } else {
            changed=level.setBlock(pos,Blocks.FARMLAND.defaultBlockState().setValue(FarmBlock.MOISTURE,7),3);
            if(changed){level.playSound(null,pos,net.minecraft.sounds.SoundEvents.HOE_TILL,net.minecraft.sounds.SoundSource.BLOCKS,1,1);
                if(FavorabilityBonus.shouldConsumeDurability(maid))selected.hurtAndBreak(1,maid,EquipmentSlot.MAINHAND);}
        }
        if(changed)MaidHealing.worked(maid);
        job.next(!changed);
    }
}
