package com.miao.maidtools;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.miao.maidtools.tool.AnalyzeRecipeTool;
import com.miao.maidtools.tool.MineBlockTool;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.neoforge.common.extensions.IEntityExtension;

/** One short-lived reference per owner. No cached entity, world, or mutable inventory stack. */
public final class PointOrders {
    private record Subject(Block block, Item item, boolean intact) {
        String name(){return block==null?item.getDescription().getString():block.getName().getString();}
        String id(){return (block==null?BuiltInRegistries.ITEM.getKey(item):BuiltInRegistries.BLOCK.getKey(block)).toString();}
    }
    private record Context(UUID maid, String dim, long time, Subject target, int pending) {}
    private static final Map<ServerPlayer,Context> contexts=new WeakHashMap<>();
    private static final String MARK="maid_ai_tools_marker";
    private PointOrders() {}

    public static boolean handle(ServerPlayer owner,EntityMaid listener,String raw) {
        if(listener.isOwnedBy(owner) && listener.isAlive()) {
            var reply=LifeEvents.request(owner,listener,raw);
            if(reply!=null){owner.sendSystemMessage(net.minecraft.network.chat.Component.literal(reply));return true;}
        }
        if(MaidActionManager.gestureRequest(owner,listener,raw))return true;
        var request=PointIntent.parse(raw);
        if(request==null || !listener.isOwnedBy(owner) || !listener.isAlive() || !owner.isAlive()) return false;
        if(owner.isSpectator() || listener.level()!=owner.level()) {
            VoiceOrders.say(owner,listener,"请在同一维度、非旁观模式下指给我看。");return true;
        }
        var level=owner.serverLevel();
        String dim=level.dimension().location().toString();
        long now=level.getGameTime();
        var ref=contexts.get(owner);
        if(ref!=null && (!ref.dim.equals(dim)||now<ref.time||now-ref.time>1200)) {contexts.remove(owner);ref=null;}
        var kind=request.kind();
        boolean answer=kind==PointIntent.Kind.YES || kind==PointIntent.Kind.NO;
        EntityMaid worker=listener;
        String reply;
        if(!answer && request.source()!=PointIntent.Source.LAST && ref!=null && ref.pending>0) contexts.remove(owner);
        if(answer || request.source()==PointIntent.Source.LAST) {
            if(ref==null || (answer && (ref.pending==0 || now-ref.time>400))) {
                if(answer && !raw.contains("确认")) return false;
                reply="没有有效的指代或待确认采集，请重新指给我看。";
            } else if(kind==PointIntent.Kind.NO) {
                contexts.remove(owner);reply="好，不采这个。";
            } else if(!answer && ref.pending>0) {
                reply="刚才的采集尚未确认，请重新指给我看。";
            } else {
                var original=MaidRegistry.liveEntity(owner.server,ref.maid);
                if(original==null || !original.isOwnedBy(owner) || original.level()!=level) {
                    contexts.remove(owner);reply="刚才接话的女仆不在场，请重新指明目标。";
                } else {
                    worker=original;
                    Subject target=ref.target;
                    if(request.intact()) target=new Subject(target.block,target.item,true);
                    reply=process(owner,worker,request,target,answer?ref.pending:request.count(),dim,now);
                }
            }
        } else if(kind==PointIntent.Kind.MARK || kind==PointIntent.Kind.RECALL) {
            var data=((IEntityExtension)listener).getPersistentData();
            var mark=data.getCompound(MARK);
            if(kind==PointIntent.Kind.MARK) {
                mark=new CompoundTag();mark.putUUID("owner",owner.getUUID());mark.putString("dim",dim);
                mark.putLong("pos",owner.blockPosition().asLong());data.put(MARK,mark);
                reply="记住了，你脚下的位置是 "+dim+" "+owner.blockPosition().toShortString()+"。";
            } else reply=mark.hasUUID("owner") && owner.getUUID().equals(mark.getUUID("owner"))
                    ? "上次标记在 "+mark.getString("dim")+" "+BlockPos.of(mark.getLong("pos")).toShortString()+"。":"我还没替你标记过地点。";
        } else {
            var hit=owner.pick(owner.blockInteractionRange(),1,false);
            BlockPos pos=hit instanceof BlockHitResult b && hit.getType()==HitResult.Type.BLOCK && level.hasChunkAt(b.getBlockPos())?b.getBlockPos():null;
            if(kind==PointIntent.Kind.BIND) {
                reply=pos==null?"请靠近并对准成品箱或木桶。":TeamOrder.active(listener)||TaskOutput.awaitingDelivery(listener)
                        ?"还有协作订单或待交付物品，请处理完再换箱。":SmeltManager.bindAt(owner,listener,pos);
            } else {
                var hand=owner.getMainHandItem().isEmpty()?owner.getOffhandItem():owner.getMainHandItem();
                boolean held=request.source()==PointIntent.Source.HAND || (request.source()==PointIntent.Source.AUTO && !hand.isEmpty()
                        && (kind==PointIntent.Kind.RECIPE || (kind==PointIntent.Kind.IDENTIFY && pos==null)));
                if(held && hand.isEmpty()) reply="你手上没有物品，请拿在手里再问我。";
                else if(!held && pos==null) reply="请靠近并对准方块，或明确说‘我手里的这个’。";
                else {
                    Block block=held?Block.byItem(hand.getItem()):level.getBlockState(pos).getBlock();
                    Item item=held?hand.getItem():block.asItem();
                    Subject target=new Subject(block==Blocks.AIR?null:block,item,request.intact() || held && block!=Blocks.AIR);
                    reply=process(owner,listener,request,target,request.count(),dim,now);
                }
            }
        }
        MaidAiToolsMod.LOGGER.info("point interaction maid={} kind={} source={} result={}",worker.getUUID(),kind,request.source(),reply);
        VoiceOrders.say(owner,worker,reply);
        return true;
    }

    private static String process(ServerPlayer p,EntityMaid m,PointIntent req,Subject target,int count,String dim,long now) {
        contexts.put(p,new Context(m.getUUID(),dim,now,target,0));
        if(req.kind()==PointIntent.Kind.IDENTIFY) return "这是「"+target.name()+"」（"+target.id()+"）。";
        if(req.kind()==PointIntent.Kind.RECIPE) return target.item==Items.AIR?"这个方块没有对应的物品。":AnalyzeRecipeTool.describe(p.serverLevel(),target.item);
        if(count<1 || count>256 || target.block==null && count>64) return "数量无效，方块每次1到256块，掉落物1到64个。";
        if(target.block!=null && (MineBlockTool.forbidden(target.block) || target.block.defaultBlockState().hasBlockEntity()
                || target.item==Items.AIR)) return "这个目标不能用指向采集，请换一个普通资源方块。";
        if(req.confirm()) {
            contexts.put(p,new Context(m.getUUID(),dim,now,target,count));
            MaidActionManager.clarify(m);
            return "你是想让我采集附近的「"+target.name()+"」×"+count+"吗？20秒内说‘确认采集’或‘不是这个’。";
        }
        if(TeamOrder.active(m)||MiningSupplies.active(m)||TeamSupplies.assignedMiner(m)) return "我正在执行订单，请先处理原订单。";
        return "「"+target.name()+"」："+MineBlockTool.pointed(m,target.id(),count,target.intact);
    }
}
