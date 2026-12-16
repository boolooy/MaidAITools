package com.miao.maidtools;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.extensions.IEntityExtension;

/** The owner's hand is a sample only. Never remove cargo until a matching destination is reached. */
record TravelParcel(CompoundTag binding,ItemStack sample){
    private static CompoundTag box(EntityMaid m){return ((IEntityExtension)m).getPersistentData().getCompound(TaskOutput.BOX);}
    BlockPos target(){return BlockPos.of(binding.getLong("pos"));}
    static TravelParcel prepare(EntityMaid m,ServerPlayer p){
        if(p.getMainHandItem().isEmpty() || !TaskOutput.bound(m) || TaskOutput.awaitingDelivery(m))return null;
        var parcel=new TravelParcel(box(m).copy(),p.getMainHandItem().copyWithCount(1));
        return parcel.valid(m,p) && parcel.source(m)>=0?parcel:null;
    }
    boolean valid(EntityMaid m,ServerPlayer p){
        if(!m.isOwnedBy(p) || m.level()!=p.level() || !binding.equals(box(m)) || !binding.hasUUID("id")
                || !binding.getString("dim").equals(p.level().dimension().location().toString()) || !p.serverLevel().hasChunkAt(target())
                || !p.serverLevel().mayInteract(p,target()))return false;
        var destination=SmeltManager.productBox(p.serverLevel(),target());
        return destination!=null && destination.canOpen(p) && TaskOutput.destination(m)!=null;
    }
    private int source(EntityMaid m){
        var bag=m.getAvailableBackpackInv();
        for(int i=0;i<bag.getSlots();i++)if(ItemStack.matches(bag.extractItem(i,1,true),sample))return i;
        return -1;
    }
    record Delivery(boolean ok,String text){}
    Delivery deliver(EntityMaid m,ServerPlayer p){return deliver(m,p,()->{});}
    Delivery deliver(EntityMaid m,ServerPlayer p,Runnable confirmed){
        if(!valid(m,p) || m.distanceToSqr(target().getCenter())>16)return new Delivery(false,"目标箱不可达或已更换，未交付。");
        int from=source(m);if(from<0)return new Delivery(false,"背包已没有匹配物品，未交付。");
        var bag=m.getAvailableBackpackInv();var dest=TaskOutput.destination(m);if(dest==null)return new Delivery(false,"箱子已不可用，未交付。");
        for(int i=0;i<dest.getSlots();i++){
            if(!dest.insertItem(i,sample.copy(),true).isEmpty())continue;
            var before=bag.getStackInSlot(from).copy();var prior=dest.getStackInSlot(i).copy();boolean done=false;
            try{
                var one=bag.extractItem(from,1,false);
                if(!ItemStack.matches(one,sample) || !dest.insertItem(i,one,false).isEmpty()
                        || !ItemStack.matches(bag.getStackInSlot(from),before.copyWithCount(before.getCount()-1))
                        || !ItemStack.matches(dest.getStackInSlot(i),sample.copyWithCount(prior.getCount()+1)))return new Delivery(false,"交付核对失败，已回退。");
                done=true;confirmed.run();
            }finally{if(!done){dest.setStackInSlot(i,prior);bag.setStackInSlot(from,before);}}
            String name=sample.getItem().getDescription().getString();LifeJournal.owner(m,"送货入箱",name);
            PersonalTaste.practice(m,"送货",1);return new Delivery(true,"已核实入箱："+name+" ×1。");
        }
        return new Delivery(false,"成品箱放不下，未交付，物品仍在女仆背包。");
    }
}
