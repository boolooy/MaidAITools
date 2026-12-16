package com.miao.maidtools;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.entity.task.TaskManager;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;

final class PersonalTaste {
    static int score(EntityMaid m,String key){
        if(m.getOwnerUUID()==null || !MaidConfig.LIFE_MEMORY.get())return 0;
        var b=LifeJournal.root(m,false);return b==null?Interests.initial(m.getUUID(),key):Interests.score(b,m.getUUID(),key);
    }
    static void learn(EntityMaid m,String key,String name,int result,String cause){
        var b=LifeJournal.root(m,true);if(b!=null)Interests.learn(b,m.getUUID(),key,name,result,cause,m.level().getGameTime());
    }
    static String food(ItemStack food){return "食物:"+BuiltInRegistries.ITEM.getKey(food.getItem());}
    static String job(EntityMaid m){
        String current=BusyRegistry.current(m.getUUID());if(current!=null)return current;
        var uid=m.getTask().getUid();if(uid.equals(TaskManager.getIdleTask().getUid()))return null;
        return switch(uid.getPath()){case "fish","fishing"->"钓鱼";case "farm","farming"->"农耕";default->uid.toString();};
    }
    static void fished(com.github.tartaricacid.touhoulittlemaid.api.event.MaidFishedEvent e){
        var m=e.getMaid();if(m==null || m.level().isClientSide() || e.isCanceled() || e.getDrops().stream().allMatch(ItemStack::isEmpty))return;
        practice(m,"钓鱼",1);LifeJournal.episode(m,"钓获");
    }
    static String shownFood(EntityMaid m,net.minecraft.server.level.ServerPlayer p){
        for(var stack:p.getHandSlots())if(!stack.isEmpty() && ((net.neoforged.neoforge.common.extensions.IItemExtension)stack.getItem()).getFoodProperties(stack,m)!=null){
            String name=stack.getItem().getDescription().getString();int score=score(m,food(stack));
            return "主人正展示"+name+"，尚未交付。"+(!MaidConfig.MEMORY_CHAT.get()?"":score>=15?"我喜欢这种食物。":score<=-15?"我不太喜欢这种食物。":"");
        }
        return "主人曾展示食物，尚未交付。";
    }
    static String inspect(EntityMaid m,net.minecraft.server.level.ServerPlayer p){
        if(!m.isOwnedBy(p) || m.level()!=p.level() || m.distanceToSqr(p)>64 || !m.hasLineOfSight(p) || !MaidConfig.LIFE_MEMORY.get())return "请在8格内向开启记忆的女仆展示物品。";
        var sample=p.getMainHandItem();if(sample.isEmpty())return "请将要询问的物品拿在主手。";
        var name=sample.getItem().getDescription().getString();String id=BuiltInRegistries.ITEM.getKey(sample.getItem()).toString();
        var book=LifeJournal.root(m,true);var text=new java.util.StringJoiner("，");
        for(String type:java.util.List.of("拥有","使用","食物","方块")){
            if(type.equals("食物") && ((net.neoforged.neoforge.common.extensions.IItemExtension)sample.getItem()).getFoodProperties(sample,m)==null)continue;
            if(type.equals("方块") && !(sample.getItem() instanceof net.minecraft.world.item.BlockItem))continue;
            String key=type+":"+id;int value=score(m,key);var rec=book.getCompound("interests").getCompound(key);
            text.add(type+" "+value+"（"+(rec.isEmpty()?"初始倾向":rec.getString("reason"))+"）");
        }
        String key="拥有:"+id;
        if(score(m,key)>=15 && !owns(m,sample.getItem()))GrowthRecord.request(book,"拥有",id,name,m.level().getGameTime(),"看到主人展示的心仪物品");
        return "["+m.getName().getString()+"] "+name+"："+text+"。只看不取。";
    }
    static void work(EntityMaid m,int outcome,String reason){
        String job=job(m);if(job!=null)learn(m,"工作:"+job,job,outcome,reason);
    }
    static void practice(EntityMaid m,String job,int n){
        var b=LifeJournal.root(m,true);if(b==null)return;
        GrowthRecord.practice(b,job,n,m.level().getGameTime());
        if(m.getHunger()>=25 && m.hurtTime==0)learn(m,"工作:"+job,job,40,"实际产出");
    }
    static double speed(EntityMaid m,String job){
        var b=LifeJournal.root(m,false);int skill=b==null?0:GrowthRecord.skill(b,job);
        return 1+score(m,"工作:"+job)*.001+skill*.0008;
    }
    static void evidence(EntityMaid m,String type,String id){
        var b=LifeJournal.root(m,false);if(b==null)return;
        String wish=GrowthRecord.describe(b,m.level().getGameTime());
        if(GrowthRecord.fulfill(b,type,id,m.level().getGameTime())){
            LifeJournal.owner(m,"心愿实现",wish);LifeJournal.feel(m,"开心",1500);
        }
    }
    static void sample(EntityMaid m){
        if(!MaidConfig.LIFE_MEMORY.get() || m.getOwnerUUID()==null || !m.isAlive())return;
        if(m.getHunger()<15 && (m.swinging || BusyRegistry.isBusy(m.getUUID())))work(m,-70,"工作时挨饿");
        else if(job(m)!=null && m.getHunger()>=50 && m.getHealth()>=m.getMaxHealth()*.8f && m.swinging)
            work(m,35,"状态良好时工作");
        var bag=m.getAvailableBackpackInv();
        var book=LifeJournal.root(m,true);long now=m.level().getGameTime();
        if(book!=null && !GrowthRecord.active(book,now) && now>=book.getLong("wishRest") && !BusyRegistry.isBusy(m.getUUID())){
            var seen=book.getCompound("interests");
            for(String key:seen.getAllKeys().stream().sorted(java.util.Comparator.comparingInt((String k)->seen.getCompound(k).getInt("value")).reversed()).toList()){
                var v=seen.getCompound(key);if(v.getInt("value")<15)break;
                String[] parts=key.split(":",2);if(parts.length!=2 || !parts[0].matches("食物|拥有|使用"))continue;
                var id=net.minecraft.resources.ResourceLocation.tryParse(parts[1]);if(id==null || !BuiltInRegistries.ITEM.containsKey(id))continue;
                var item=BuiltInRegistries.ITEM.get(id);
                if(parts[0].equals("拥有") && owns(m,item))continue;
                if(parts[0].equals("食物") && (m.getHunger()>=70 || Interests.monotony(book,key,now)>0 || MaidHealing.safeFood(m,new ItemStack(item))==null))continue;
                GrowthRecord.request(book,parts[0],parts[1],v.getString("label"),now,parts[0].equals("食物")?"饿了，想起喜欢的食物":"根据个人喜恶自然想起");break;
            }
        }
        if(book!=null && GrowthRecord.active(book,now)){
            var w=book.getCompound("desire");var id=net.minecraft.resources.ResourceLocation.tryParse(w.getString("id"));
            if(id!=null && w.getString("type").equals("拥有") && BuiltInRegistries.ITEM.containsKey(id) && owns(m,BuiltInRegistries.ITEM.get(id)))evidence(m,"拥有",id.toString());
        }
        if(bag.getSlots()>0){
            var held=bag.getStackInSlot(m.getRandom().nextInt(bag.getSlots()));
            if(!held.isEmpty()){
                String key="拥有:"+BuiltInRegistries.ITEM.getKey(held.getItem());
                learn(m,key,held.getItem().getDescription().getString(),Interests.initial(m.getUUID(),key)+5,"随身携带");
            }
        }
        if(m.onGround() && m.getRandom().nextInt(4)==0){
            var block=m.level().getBlockState(m.getOnPos()).getBlock();String key="方块:"+BuiltInRegistries.BLOCK.getKey(block);
            int value=Interests.initial(m.getUUID(),key);
            learn(m,key,block.getName().getString(),value+5,"脚下环境");
        }
        if(m.isUsingItem() && !m.getUseItem().isEmpty()){
            var stack=m.getUseItem();String key="使用:"+BuiltInRegistries.ITEM.getKey(stack.getItem());
            learn(m,key,stack.getItem().getDescription().getString(),25,"实际使用");
            evidence(m,"使用",BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
        }
    }
    static boolean owns(EntityMaid m,net.minecraft.world.item.Item item){
        var bag=m.getAvailableBackpackInv();if(m.getMainHandItem().is(item)||m.getOffhandItem().is(item))return true;
        for(int i=0;i<bag.getSlots();i++)if(bag.getStackInSlot(i).is(item))return true;
        return false;
    }
    static String wish(EntityMaid m){
        var b=LifeJournal.root(m,false);if(b==null)return "";
        return GrowthRecord.describe(b,m.level().getGameTime());
    }
}
