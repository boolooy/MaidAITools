package com.miao.maidtools;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;

/** A literal owner command transfers one item. Merely displaying an item never transfers it. */
final class OwnerGifts {
    static String give(ServerPlayer p,EntityMaid m){
        if(!m.isOwnedBy(p) || !m.isAlive() || m.isRemoved() || !p.isAlive() || p.isSpectator() || p.level()!=m.level()
                || m.distanceToSqr(p)>16 || !p.hasLineOfSight(m))return "请在4格内面对自己的女仆。";
        if(p.isUsingItem() || p.containerMenu!=p.inventoryMenu || m.isUsingItem() || LifeVisits.active(m) || m.isPassenger()
                || m.isSleeping() || m.getTarget()!=null || BusyRegistry.isBusy(m.getUUID()) || TeamOrder.active(m))return "等双方空闲后再送吧。";
        var held=p.getMainHandItem().copy();if(held.isEmpty())return "请把礼物放在主手。";
        var bag=m.getAvailableBackpackInv();var gift=held.copyWithCount(1);
        for(int i=0;i<bag.getSlots();i++){
            var prior=bag.getStackInSlot(i).copy();
            if(!prior.isEmpty() && !ItemStack.isSameItemSameComponents(prior,gift))continue;
            if(!bag.insertItem(i,gift.copy(),true).isEmpty())continue;
            if(!ItemStack.matches(p.getMainHandItem(),held))return "手中物品发生变化，未赠送。";
            boolean committed=false;
            try{
                if(!bag.insertItem(i,gift.copy(),false).isEmpty() || !ItemStack.matches(bag.getStackInSlot(i),gift.copyWithCount(prior.getCount()+1)))return "背包发生变化，未赠送。";
                p.setItemInHand(InteractionHand.MAIN_HAND,held.copyWithCount(held.getCount()-1));
                if(!ItemStack.matches(p.getMainHandItem(),held.copyWithCount(held.getCount()-1)))return "礼物未交付。";
                committed=true;
            }finally{if(!committed){bag.setStackInSlot(i,prior);p.setItemInHand(InteractionHand.MAIN_HAND,held);}}
            p.inventoryMenu.broadcastChanges();
            String name=gift.getItem().getDescription().getString();String id=BuiltInRegistries.ITEM.getKey(gift.getItem()).toString();
            var b=LifeJournal.root(m,true);long now=m.level().getGameTime();
            boolean wanted=b!=null && GrowthRecord.active(b,now) && id.equals(b.getCompound("desire").getString("id"));
            boolean thanked=b!=null && GrowthRecord.praise(b,now);
            if(thanked){
                Interests.bond(b,wanted?"如愿获赠":"主人赠礼",now);
                PersonalTaste.learn(m,"拥有:"+id,name,wanted?75:36,"主人赠礼");
                LifeJournal.feel(m,"开心",1200);
            }
            LifeJournal.owner(m,wanted?"如愿获赠":"主人赠礼",name);
            PersonalTaste.evidence(m,"拥有",id);
            if(thanked && b.getLong("returnGiftAt")<=now){
                b.putLong("returnGiftAt",now+48000);b.putString("returnGiftName",name);
                b.putLong("returnAskRest",now+100);
                GrowthChanges.record(b,now,"心愿","回礼","想为主人做点什么","收到主人赠礼："+name,"note");
            }
            if(!LifeJournal.silent(m))LifeEvents.bubble(m,wanted?"就是我想要的，谢谢主人！":"收到啦，谢谢主人！");
            com.miao.maidtools.promise.PromiseLoop.gifted(p, m, id);
            return m.getName().getString()+" 已收到 "+name+" ×1。";
        }
        return "女仆背包无法接收，礼物仍在你手上。";
    }
}
