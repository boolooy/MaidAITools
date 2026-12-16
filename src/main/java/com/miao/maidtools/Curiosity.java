package com.miao.maidtools;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.*;

/** Observe a visible display or block, without changing its contents. */
record Curiosity(BlockPos pos,ItemFrame frame,String id,String name,int interest){
    private static String blockId(EntityMaid m,BlockPos pos){return BuiltInRegistries.BLOCK.getKey(m.level().getBlockState(pos).getBlock()).toString();}
    private static String itemId(ItemFrame frame){return BuiltInRegistries.ITEM.getKey(frame.getItem().getItem()).toString();}
    boolean visible(EntityMaid m){
        if(!m.level().hasChunkAt(pos) || m.distanceToSqr(pos.getCenter())>49)return false;
        if(frame!=null)return frame.isAlive() && frame.level()==m.level() && !frame.getItem().isEmpty() && id.equals(itemId(frame)) && m.hasLineOfSight(frame);
        var hit=m.level().clip(new ClipContext(m.getEyePosition(),pos.getCenter(),ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,m));
        return hit.getType()==HitResult.Type.BLOCK && pos.equals(hit.getBlockPos()) && id.equals(blockId(m,pos));
    }
    static Curiosity find(EntityMaid m){
        if(!MaidConfig.LIFE_MEMORY.get())return null;
        Curiosity best=null;
        for(var f:m.level().getEntitiesOfClass(ItemFrame.class,m.getBoundingBox().inflate(6)).stream().limit(8).toList()){
            if(f.getItem().isEmpty())continue;
            var id=itemId(f);int n=PersonalTaste.score(m,"拥有:"+id);
            if(Math.abs(n)<14 || best!=null && Math.abs(n)<=Math.abs(best.interest))continue;
            var view=new Curiosity(f.blockPosition(),f,id,f.getItem().getItem().getDescription().getString(),n);
            if(view.visible(m))best=view;
        }
        if(best!=null)return best;
        var origin=m.blockPosition();
        for(int i=0;i<24;i++){
            var pos=origin.offset(m.getRandom().nextInt(9)-4,m.getRandom().nextInt(4)-1,m.getRandom().nextInt(9)-4);
            if(!m.level().hasChunkAt(pos))continue;
            var state=m.level().getBlockState(pos);if(state.isAir() || !state.getFluidState().isEmpty())continue;
            var id=blockId(m,pos);int n=PersonalTaste.score(m,"方块:"+id);
            if(Math.abs(n)<16 || best!=null && Math.abs(n)<=Math.abs(best.interest))continue;
            var view=new Curiosity(pos,null,id,state.getBlock().getName().getString(),n);
            if(view.visible(m))best=view;
        }
        return best;
    }
    String fact(){return "我能看见"+(frame==null?"方块":"展示框里的")+name+"，我"+(interest>0?"喜欢":"不太喜欢")+"它，没有拿取。";}
    boolean observe(EntityMaid m,ServerPlayer p){
        if(!visible(m))return false;
        var at=pos.getCenter();m.getLookControl().setLookAt(at.x,at.y,at.z,40,30);
        var book=LifeJournal.root(m,true);
        if(book!=null){
            String key=(frame==null?"方块:":"拥有:")+id;
            PersonalTaste.learn(m,key,name,interest,"留意到眼前的物品");
            if(frame!=null && interest>=15 && !PersonalTaste.owns(m,frame.getItem().getItem()))GrowthRecord.request(book,"拥有",id,name,m.level().getGameTime(),"留意到展示框里的心仪物品");
        }
        return MaidActionManager.chosen(m,p,interest>0?"歪头":"摇头");
    }
}
