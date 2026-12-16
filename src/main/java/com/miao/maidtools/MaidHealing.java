package com.miao.maidtools;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.entity.chatbubble.IChatBubbleData;
import com.github.tartaricacid.touhoulittlemaid.entity.chatbubble.implement.ImageChatBubbleData;
import com.github.tartaricacid.touhoulittlemaid.init.InitSounds;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.UseAnim;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.common.extensions.IEntityExtension;
import net.neoforged.neoforge.common.extensions.IItemExtension;
import net.neoforged.neoforge.event.entity.EntityEvent;
import net.neoforged.neoforge.items.ItemHandlerHelper;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.entity.EntityTypeTest;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Keeps a working maid alive instead of abandoning the job the moment she is hurt.
 *
 * Observed failure: a mining request died after ZERO ticks with "我受伤太重了，先停下" because she
 * arrived already wounded. Gathering bamboo is not combat, so a hard 35% health gate (with no way
 * to recover) made the tool look broken.
 *
 * Now she eats food from her backpack first, and only gives up when she is both hurt AND has
 * nothing to eat. Combat still uses a stricter threshold (fighting while nearly dead is lethal).
 */
public final class MaidHealing {

    private static final Logger LOGGER = LogManager.getLogger("maid_ai_tools");
    /** Do not eat more often than this, so one meal is not wasted every tick. */
    private static final int EAT_COOLDOWN = 60;
    /** Below this fraction of max health she considers eating. */
    private static final float EAT_BELOW = 0.75F;
    /** Satiety (hunger) ceiling. Hunger lives in TLM's DATA_HUNGER (maid.getHunger()). */
    private static final int HUNGER_MAX = 100;
    /** Below this hunger she eats even when healthy. */
    private static final int HUNGER_EAT_BELOW = 25;
    private static final int HUNGER_TARGET = 65;
    private static final int WELL_FED = 70;
    private static final int DAY = 24_000;
    private static final String FED_TICKS = "maid_ai_tools_well_fed_ticks";
    private static final String FAVOR_CREDIT = "maid_ai_tools_well_fed_credit";
    private static final String STOCKED = "maid_ai_tools_rich_rations";
    private static final String REFILLING = "maid_ai_tools_refilling";
    private static final TagKey<Item> RESERVED = TagKey.create(Registries.ITEM,
            ResourceLocation.fromNamespaceAndPath("maid_ai_tools", "reserved_foods"));
    private static final String WORK_REMAINDER = "maid_ai_tools_work_remainder";
    private static final String WORK_QUARTERS = "maid_ai_tools_work_quarters";
    private static final String WARNED = "maid_ai_tools_warned_no_food";
    private static final String BEG_END = "maid_ai_tools_beg_end";
    private static final int BEG_DURATION_TICKS = 30 * 20;
    private static final String MEAL_IN_HAND = "maid_ai_tools_meal_in_hand";
    private static final String STOW = "maid_ai_tools_meal_leftover";
    static final ResourceLocation CAKE_EMOJI = ResourceLocation.fromNamespaceAndPath(
            "touhou_little_maid", "textures/chat_bubble/maid_emoji/emoji_18.png");

    /** Charge one successful action; carry the max-favour half point across saves. */
    public static void worked(EntityMaid maid) {
        LifeEvents.worked(maid);
        if (maid.getHunger() <= 0) return;
        var data = ((IEntityExtension) maid).getPersistentData();
        int cost = data.getInt(WORK_QUARTERS) + FavorabilityBonus.workCostInQuarters(maid);
        if (data.contains(WORK_REMAINDER)) {
            // The old save format stored one unpaid half-point at maximum favour.
            cost += data.getInt(WORK_REMAINDER) * 2;
            data.remove(WORK_REMAINDER);
        }
        data.putInt(WORK_QUARTERS, cost % FavorabilityBonus.QUARTERS_PER_HUNGER);
        if (cost < FavorabilityBonus.QUARTERS_PER_HUNGER) return;
        maid.setHunger(maid.getHunger() - 1);
        if(maid.getHunger()==14)PersonalTaste.work(maid,-70,"工作时挨饿");
    }
    public static void crafted(EntityMaid maid){PersonalTaste.practice(maid,"合成",1);}

    public static void onDamage(net.neoforged.neoforge.event.entity.living.LivingDamageEvent.Post event) {
        if (event.getNewDamage() > 0 && event.getSource().getEntity() instanceof EntityMaid maid
                && !maid.level().isClientSide()) worked(maid);
    }

    public static String shortage(EntityMaid maid) {
        var data = ((IEntityExtension) maid).getPersistentData();
        if (maid.getHunger() >= HUNGER_EAT_BELOW || hasFood(maid)) {
            if (data.getBoolean(WARNED) && hasFood(maid)) {
                maid.playSound(InitSounds.MAID_ITEM_GET.get(), 1, 1);
            }
            data.remove(WARNED);
            stopHungerBeg(maid);
            return null;
        }
        String message = "【缺少口粮】主人，我有些饿了，翻了翻包也没找到能吃的。方便的时候，可以分我一点吃的吗？";
        if (!data.getBoolean(WARNED) && maid.getOwnerUUID() != null && maid.getServer() != null) {
            var owner = maid.getServer().getPlayerList().getPlayer(maid.getOwnerUUID());
            if (owner != null) {
                owner.sendSystemMessage(net.minecraft.network.chat.Component.literal("[" + maid.getName().getString() + "] " + message));
                data.putBoolean(WARNED, true);
                if (!maid.isBegging() && maid.getTarget() == null && !maid.isUsingItem()) {
                    maid.setBegging(true);
                    data.putLong(BEG_END, maid.level().getGameTime() + BEG_DURATION_TICKS);
                }
                if (com.github.tartaricacid.touhoulittlemaid.config.subconfig.MaidConfig.ENABLE_EMOJI.get()) {
                    maid.getChatBubbleManager().addChatBubble(ImageChatBubbleData.create(60,
                            IChatBubbleData.TYPE_2, CAKE_EMOJI, 16, 16, 0, 0, 16, 16, 0));
                }
            }
        }
        FoodVisit.offer(maid);
        return message;
    }

    private MaidHealing() {
    }

    private static void stopHungerBeg(EntityMaid maid) {
        var data = ((IEntityExtension) maid).getPersistentData();
        if (data.contains(BEG_END)) {
            maid.setBegging(false);
            data.remove(BEG_END);
        }
    }

    public static void onConstruct(EntityEvent.EntityConstructing event) {
        if (event.getEntity() instanceof EntityMaid maid && !maid.level().isClientSide()) {
            // Entity data is ready here; loading an existing maid subsequently restores MaidHunger, even zero.
            maid.setHunger(HUNGER_TARGET);
        }
    }

    /** True when she is too hurt for COMBAT (stricter than gathering). */
    public static boolean tooHurtForCombat(EntityMaid maid) {
        return maid.getHealth() < maid.getMaxHealth() * 0.25F;
    }

    /** True when she is too hurt even for safe gathering work. */
    public static boolean tooHurtForWork(EntityMaid maid) {
        return maid.getHealth() < maid.getMaxHealth() * MaidConfig.MIN_HEALTH_TO_WORK.get().floatValue();
    }

    /** Same check, but explained for the player (used by the pre-flight check at job start). */
    public static String refuseReason(EntityMaid maid) {
        if (!tooHurtForWork(maid)) {
            return null;
        }
        float hp = maid.getHealth();
        float max = maid.getMaxHealth();
        if (hasFood(maid)) {
            return null;   // she can recover on her own
        }
        return String.format("我伤得太重了（血量 %.1f/%.1f），背包里也没有吃的。"
                + "先给我一些食物，或让我休息一下再说。", hp, max);
    }

    public static boolean hasFood(EntityMaid maid) {
        return (((IEntityExtension) maid).getPersistentData().contains(MEAL_IN_HAND)
                && maid.isUsingItem() && maid.getUsedItemHand() == InteractionHand.OFF_HAND) || chooseMeal(maid, true) != null;
    }

    /**
     * Eats when hurt and food is available. Called every tick from the job managers.
     */
    public static void tick(EntityMaid maid) {
        try {
            if (maid.getHealth() < maid.getMaxHealth() * EAT_BELOW) {
                eat(maid, true);
            }
        } catch (Exception exception) {
            LOGGER.warn("maid healing failed: {}", exception.getMessage());
        }
    }

    /**
     * Refill and alert independently of whether a job is running.
     */
    public static void onServerTick(MinecraftServer server) {
        try {
            for (ServerLevel level : server.getAllLevels()) {
                for (EntityMaid maid : level.getEntities(EntityTypeTest.forClass(EntityMaid.class), m -> true)) {
                    var data = ((IEntityExtension) maid).getPersistentData();
                    if(maid.tickCount%10==0){
                        if(data.contains(STOW))data.remove(STOW); // r48 stored a comparison snapshot, not an item.
                        autoStow(maid);
                    }
                    if ((maid.tickCount % 100) == 0) TaskOutput.retry(maid);
                    if (maid.tickCount % 20 == 0) SoloMineOrders.resume(maid);
                    MaidHazards.tick(maid);
                    if (maid.tickCount % 20 == 0) MiningSupplies.tick(maid);
                    MaidSocial.tick(maid);
                    MaidEnvironment.tick(maid);
                    if(maid.tickCount%200==0)LifeJournal.reflect(maid);
                    if(maid.tickCount%100==0)PersonalTaste.sample(maid);
                    WaterRoute.follow(maid);
                    if (data.contains(BEG_END) && (level.getGameTime() >= data.getLong(BEG_END) || maid.getTarget() != null)) {
                        stopHungerBeg(maid);
                    }
                    if (data.contains(MEAL_IN_HAND) && (!maid.isUsingItem() || maid.getUsedItemHand() != InteractionHand.OFF_HAND)) {
                        // Interrupted or reloaded: only return our unconsumed portion, never a replacement tool.
                        ItemStack saved = ItemStack.parseOptional(level.registryAccess(), data.getCompound(MEAL_IN_HAND));
                        ItemStack held = maid.getOffhandItem();
                        if (ItemStack.matches(saved, held) && !held.isEmpty()) {
                            maid.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
                            returnItem(maid, held);
                        }
                        data.remove(MEAL_IN_HAND);
                    }
                    if (data.contains(BEG_END) || maid.tickCount % 20 == 0) shortage(maid);
                    if (data.contains(BEG_END) && !maid.isBegging() && !maid.isUsingItem()) {
                        maid.setBegging(true);
                    }
                    if (maid.getHunger() < HUNGER_EAT_BELOW) {
                        data.putBoolean(REFILLING, true);
                    }
                    if (data.getBoolean(REFILLING)) {
                        if (maid.getHunger() < HUNGER_TARGET) eat(maid, false);
                        if (maid.getHunger() >= HUNGER_TARGET) data.remove(REFILLING);
                    }
                    if (maid.tickCount % 20 == 0) idleMeal(maid);
                    wellFedTick(maid);
                    FoodVisit.tick(maid);
                }
            }
        } catch (Exception exception) {
            LOGGER.warn("maid hunger tick failed: {}", exception.getMessage());
        }
    }


    /** Eats one food item: heals, restores hunger (with the max-favour +20% bonus) and applies effects. */
    private static void eat(EntityMaid maid, boolean healing) {
        eat(maid, healing, Long.MAX_VALUE);
    }

    private static void eat(EntityMaid maid, boolean healing, long budget) {
        if (maid.isUsingItem() || ((IEntityExtension) maid).getPersistentData().contains(MEAL_IN_HAND)) return;
        if(!healing && maid.getHunger()>=HUNGER_EAT_BELOW && interacting(maid))return;
        Long last = LAST_MEAL.get(maid.getUUID());
        long now = maid.level().getGameTime();
        if (last != null && now - last < EAT_COOLDOWN) {
            return;
        }
        LAST_MEAL.put(maid.getUUID(), now); // Also throttle empty-backpack searches.
        Meal meal = chooseMeal(maid, healing, budget);
        if (meal == null) return;
        var data = ((IEntityExtension) maid).getPersistentData();
        if (data.getBoolean(WARNED)) shortage(maid);
        var inv = MaidInventory.carried(maid);
        ItemStack portion = inv.extractItem(meal.slot(), 1, false);
        if (portion.isEmpty()) return;
        UseAnim animation = portion.getUseAnimation();
        if (maid.getOffhandItem().isEmpty() && maid.getHideInv().getStackInSlot(0).isEmpty()
                && (animation == UseAnim.EAT || animation == UseAnim.DRINK) && portion.getUseDuration(maid) > 0) {
            data.put(MEAL_IN_HAND, portion.save(maid.registryAccess()));
            maid.setItemInHand(InteractionHand.OFF_HAND, portion);
            maid.startUsingItem(InteractionHand.OFF_HAND);
            return;
        }
        // Preserve occupied hands and foods without a normal eat/drink use action.
        ItemStack original = portion.copy();
        ItemStack remainder;
        try {
            remainder = portion.finishUsingItem(maid.level(), maid);
        } catch (RuntimeException ex) {
            returnItem(maid, original);
            LOGGER.warn("could not consume {}: {}", original, ex.toString());
            return;
        }
        boolean unchanged = ItemStack.matches(original, remainder);
        if (remainder.isEmpty()) {
            remainder = meal.food().usingConvertsTo().map(ItemStack::copy).orElse(ItemStack.EMPTY);
        }
        returnItem(maid, remainder);
        if (unchanged) return;
        creditMeal(maid, meal.food(), original);
    }

    public static void onMealFinished(LivingEntityUseItemEvent.Finish event) {
        if (!(event.getEntity() instanceof EntityMaid maid) || maid.level().isClientSide()
                || maid.getUsedItemHand() != InteractionHand.OFF_HAND) return;
        var data = ((IEntityExtension) maid).getPersistentData();
        if (!data.contains(MEAL_IN_HAND)) return;
        ItemStack original = ItemStack.parseOptional(maid.registryAccess(), data.getCompound(MEAL_IN_HAND));
        data.remove(MEAL_IN_HAND);
        if (!ItemStack.matches(original, event.getItem()) || ItemStack.matches(original, event.getResultStack())) return;
        FoodProperties food = ((IItemExtension) original.getItem()).getFoodProperties(original, maid);
        if (food == null) return;
        ItemStack remainder = event.getResultStack();
        if (remainder.isEmpty()) remainder = food.usingConvertsTo().map(ItemStack::copy).orElse(ItemStack.EMPTY);
        returnItem(maid, remainder);
        event.setResultStack(ItemStack.EMPTY);
        creditMeal(maid, food, original);
    }

    private static boolean interacting(EntityMaid m){
        return MaidActionManager.performing(m) || LifeVisits.active(m) || MaidCompanions.talking(m) || LifeDirector.waiting(m);
    }
    private static boolean canStow(EntityMaid m){
        return !m.level().isClientSide() && m.getOwnerUUID()!=null && m.isAlive() && !m.isRemoved() && !m.isSleeping()
                && !m.isUsingItem() && !m.swinging && m.getTarget()==null && m.hurtTime==0 && !m.isOnFire()
                && !BusyRegistry.isBusy(m.getUUID()) && m.getHideInv().getStackInSlot(0).isEmpty()
                && m.getTask().getUid().equals(com.github.tartaricacid.touhoulittlemaid.entity.task.TaskManager.getIdleTask().getUid())
                && !((IEntityExtension)m).getPersistentData().contains(MEAL_IN_HAND)
                && !MiningSupplies.active(m) && !TeamSupplies.assignedMiner(m) && SoloMineOrders.pending(m.getUUID())==null
                && !MaidSocial.guiding(m) && !FoodVisit.away(m.getUUID()) && !LifeVisits.active(m);
    }
    static void autoStow(EntityMaid m){
        if(!MaidConfig.IDLE_STOW.get() || m.getMainHandItem().isEmpty() && m.getOffhandItem().isEmpty())return;
        try{
            stowHands(m,false);
        }catch(RuntimeException ex){LOGGER.warn("idle hand stow failed maid={}",m.getUUID(),ex);}
    }
    static String stowHands(EntityMaid m,boolean foodOnly){
        if(!canStow(m))return "请等我吃完、任务和近身互动结束后再试。";
        int moved=0;boolean full=false;var hands=m.getHandsInvWrapper();
        for(int i=0;i<hands.getSlots();i++){
            var held=hands.getStackInSlot(i);
            if(held.isEmpty() || foodOnly && ((IItemExtension)held.getItem()).getFoodProperties(held,m)==null)continue;
            int count=held.getCount();if(stow(m,i))moved+=count;else full=true;
        }
        return (moved>0?"已收起 "+moved+(foodOnly?" 份食物。":" 件物品。"):full?"":foodOnly?"手上没有食物。":"双手已经空了。")
                +(full?"背包空间不足或无法存入，放不下的仍在手里。":"");
    }
    private static boolean stow(EntityMaid m,int handSlot){
        var bag=m.getAvailableBackpackInv();var hands=m.getHandsInvWrapper();var item=hands.getStackInSlot(handSlot).copy();
        var before=new ItemStack[bag.getSlots()];
        return MealStow.move(item.getCount(),bag.getSlots(),new MealStow.Bag(){
            public boolean occupied(int i){return !bag.getStackInSlot(i).isEmpty();}
            public int capacity(int i,int wanted){
                var prior=bag.getStackInSlot(i);
                if(!prior.isEmpty() && !ItemStack.isSameItemSameComponents(prior,item))return 0;
                int n=wanted-bag.insertItem(i,item.copyWithCount(wanted),true).getCount();
                if(n>0)before[i]=prior.copy();return n;
            }
            public boolean put(int i,int n){
                return bag.insertItem(i,item.copyWithCount(n),false).isEmpty()
                        && ItemStack.matches(bag.getStackInSlot(i),item.copyWithCount(before[i].getCount()+n))
                        && ItemStack.matches(hands.getStackInSlot(handSlot),item);
            }
            public void restore(int i){bag.setStackInSlot(i,before[i]);}
            public boolean clearHand(){
                if(!ItemStack.matches(hands.getStackInSlot(handSlot),item))return false;
                hands.setStackInSlot(handSlot,ItemStack.EMPTY);
                return hands.getStackInSlot(handSlot).isEmpty();
            }
        });
    }
    private static void creditMeal(EntityMaid maid, FoodProperties food, ItemStack original) {
        int before=maid.getHunger();float hp=maid.getHealth();
        boolean crisis=before<=10 || hp<maid.getMaxHealth()*.30f;
        String key=PersonalTaste.food(original);
        double effect=Interests.multiplier(PersonalTaste.score(maid,key),crisis);
        maid.heal((float)(healAmount(food)*effect));
        int gain = Math.max(1,(int)Math.round(nutrition(maid,food)*effect));
        maid.setHunger((int) Math.min(HUNGER_MAX, (long) maid.getHunger() + gain));
        String eaten=net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(original.getItem()).toString();
        PersonalTaste.evidence(maid,"食物",eaten);PersonalTaste.evidence(maid,"使用",eaten);
        if(maid.getHunger()>before || maid.getHealth()>hp){
            String name=original.getItem().getDescription().getString();
            var b=LifeJournal.root(maid,true);
            if(b!=null)Interests.meal(b,maid.getUUID(),key,name,crisis,maid.level().getGameTime());
            if(crisis)LifeJournal.owner(maid,"应急进食",name);
        }
        LOGGER.info("maid ate {} maid={} hunger={}", original, maid.getUUID(), maid.getHunger());
    }

    private static void returnItem(EntityMaid maid, ItemStack stack) {
        if (stack.isEmpty()) return;
        ItemStack left = ItemHandlerHelper.insertItemStacked(maid.getMaidInv(), stack, false);
        if (!left.isEmpty()) Block.popResource(maid.level(), maid.blockPosition(), left);
    }

    private record Meal(int slot, FoodProperties food) {}

    private static int nutrition(EntityMaid maid, FoodProperties food) {
        return FavorabilityBonus.isMaxLevel(maid) ? (int) (food.nutrition() * FavorabilityBonus.FOOD_GAIN_MULT) : food.nutrition();
    }

    private static FoodProperties shareable(EntityMaid donor,EntityMaid recipient,ItemStack stack){
        if(stack.isEmpty() || stack.has(net.minecraft.core.component.DataComponents.CUSTOM_NAME)
                || stack.getMaxStackSize()<=1 || stack.getUseAnimation()!=UseAnim.EAT)return null;
        var food=safeFood(donor,stack);
        if(food==null || !food.effects().isEmpty() || food.usingConvertsTo().isPresent())return null;
        var other=safeFood(recipient,stack);
        return other!=null && other.effects().isEmpty() && other.usingConvertsTo().isEmpty()?food:null;
    }

    /** Both inventories are local TLM backpacks. Run only on the server thread, never from a model callback. */
    static String shareOne(EntityMaid donor,EntityMaid recipient){
        if(donor==recipient || donor.getServer()==null || !donor.getServer().isSameThread() || donor.level()!=recipient.level()
                || donor.getOwnerUUID()==null || !donor.getOwnerUUID().equals(recipient.getOwnerUUID()) || !recipient.isAlive()
                || donor.distanceToSqr(recipient)>9 || !donor.hasLineOfSight(recipient) || !donor.isAlive()
                || recipient.getHunger()>=25 || donor.getHunger()<50 || recipient.isUsingItem() || hasFood(recipient))return null;
        return transferMeal(donor,recipient,recipient.getMaidInv(),recipient.getUUID(),true);
    }

    static String offerMeal(EntityMaid donor,net.minecraft.server.level.ServerPlayer owner,boolean commit){
        if(!donor.isOwnedBy(owner) || donor.level()!=owner.level() || owner.isSpectator() || !owner.isAlive()
                || donor.getHunger()<50 || !donor.isAlive() || donor.getHealth()<donor.getMaxHealth()*.75f
                || commit && (donor.distanceToSqr(owner)>6.25 || !donor.hasLineOfSight(owner))) return null;
        return transferMeal(donor,donor,new net.neoforged.neoforge.items.wrapper.PlayerMainInvWrapper(owner.getInventory()),owner.getUUID(),commit);
    }

    static boolean canShare(EntityMaid donor,EntityMaid recipient){
        return transferMeal(donor,recipient,recipient.getMaidInv(),recipient.getUUID(),false)!=null;
    }

    private static String transferMeal(EntityMaid donor,EntityMaid recipient,net.neoforged.neoforge.items.IItemHandlerModifiable dest,
            java.util.UUID recipientId,boolean commit){
        var source=donor.getMaidInv();
        if(source==dest)return null;
        int portions=0;long supply=0;
        for(int i=0;i<source.getSlots();i++) {
            var stack=source.getStackInSlot(i);var food=shareable(donor,recipient,stack);
            if(food!=null){portions+=stack.getCount();supply+=(long)food.nutrition()*stack.getCount();}
        }
        int from=-1,to=-1,best=0;
        for(int i=0;i<source.getSlots();i++) {
            var stack=source.getStackInSlot(i);var food=shareable(donor,recipient,stack);
            if(food==null || food.nutrition()<=best || !PairProgress.spare(donor.getHunger(),portions,food.nutrition(),supply))continue;
            var sample=source.extractItem(i,1,true);
            if(sample.getCount()!=1 || !ItemStack.isSameItemSameComponents(stack,sample))continue;
            for(int j=0;j<dest.getSlots();j++) if(dest.insertItem(j,sample.copy(),true).isEmpty()) {
                from=i;to=j;best=food.nutrition();break;
            }
        }
        if(from<0)return null;
        var before=source.getStackInSlot(from).copy();var prior=dest.getStackInSlot(to).copy();
        if(!commit)return before.getItem().getDescription().getString();
        boolean committed=false;
        try {
            var one=source.extractItem(from,1,false);
            if(one.getCount()!=1 || !ItemStack.isSameItemSameComponents(before,one) || !dest.insertItem(to,one,false).isEmpty())return null;
            var after=dest.getStackInSlot(to);
            if(!ItemStack.matches(source.getStackInSlot(from),before.copyWithCount(before.getCount()-1))
                    || !ItemStack.matches(after,before.copyWithCount(prior.getCount()+1)))return null;
            committed=true;
        } finally {
            if(!committed){
                dest.setStackInSlot(to,prior);source.setStackInSlot(from,before);
                LOGGER.warn("companion food transfer rolled back donor={} recipient={}",donor.getUUID(),recipient.getUUID());
            }
        }
        LOGGER.info("companion meal donor={} recipient={} food={} amount=1",donor.getUUID(),recipientId,before.getItem());
        if(donor.level() instanceof ServerLevel level && level.getEntity(recipientId) instanceof net.minecraft.world.entity.LivingEntity receiver) {
            var at=donor.getEyePosition().lerp(receiver.getEyePosition(),.5);
            try {
                level.sendParticles(new net.minecraft.core.particles.ItemParticleOption(net.minecraft.core.particles.ParticleTypes.ITEM,before.copyWithCount(1)),
                        at.x,at.y-.28,at.z,5,.05,.03,.05,.01);
            }catch(RuntimeException ex){LOGGER.debug("meal handover particles unavailable",ex);}
        }
        return before.getItem().getDescription().getString();
    }

    static FoodProperties safeFood(EntityMaid maid, ItemStack stack) {
        if (stack.isEmpty() || stack.is(RESERVED)) return null;
        FoodProperties food = ((IItemExtension) stack.getItem()).getFoodProperties(stack, maid);
        if (food == null || food.nutrition() <= 0 || food.effects().stream().anyMatch(effect -> effect.probability() > 0 &&
                effect.effect().getEffect().value().getCategory() == MobEffectCategory.HARMFUL)) return null;
        return food;
    }

    private static void report(EntityMaid maid, String text) {
        if (maid.getOwnerUUID() == null) return;
        var owner = maid.getServer().getPlayerList().getPlayer(maid.getOwnerUUID());
        if (owner != null) owner.sendSystemMessage(net.minecraft.network.chat.Component.literal("[" + maid.getName().getString() + "] " + text));
    }

    private static void idleMeal(EntityMaid maid) {
        var data = ((IEntityExtension) maid).getPersistentData();
        if (maid.getOwnerUUID() == null) return;
        boolean idle = !BusyRegistry.isBusy(maid.getUUID()) && maid.getTarget() == null &&
                maid.getTask().getUid().equals(com.github.tartaricacid.touhoulittlemaid.entity.task.TaskManager.getIdleTask().getUid());
        if (!idle && !data.getBoolean(STOCKED)) return;
        int daily = DAY / CombatManager.ATTACK_COOLDOWN_TICKS * FavorabilityBonus.workCostInQuarters(maid)
                / FavorabilityBonus.QUARTERS_PER_HUNGER;
        long supply = 0;
        var inv = MaidInventory.carried(maid);
        for (int slot = 0; slot < inv.getSlots(); slot++) {
            var stack = inv.getStackInSlot(slot);
            var food = safeFood(maid, stack);
            if (food != null) supply += (long) stack.getCount() * nutrition(maid, food);
        }
        if (!data.getBoolean(STOCKED)) {
            if (supply < daily) return;
            data.putBoolean(STOCKED, true);
        }
        long budget = supply - daily / 2;
        if (budget <= 0 || (maid.getHunger() < WELL_FED && chooseMeal(maid, false, budget) == null)) {
            data.remove(STOCKED);
        } else if (idle && maid.getHunger() < WELL_FED) {
            eat(maid, false, budget);
        }
    }

    private static void wellFedTick(EntityMaid maid) {
        if (maid.getOwnerUUID() == null) return;
        var data = ((IEntityExtension) maid).getPersistentData();
        int hunger = maid.getHunger();
        int ticks = data.getInt(FED_TICKS);
        if (hunger < WELL_FED) {
            if (ticks != 0) {
                data.remove(FED_TICKS);
                data.remove(FAVOR_CREDIT);
                if (ticks >= 2 * DAY && maid.getFavorabilityManager().getLevel() < 3) {
                    report(maid, "【好感增长暂停｜饱食度低于 70%】主人，我有点饿了，想先歇一歇。这些天您对我的好，我都记着呢。");
                }
            }
            return;
        }
        boolean accelerating = ticks < 3 * DAY;
        if (accelerating) {
            ticks++;
            data.putInt(FED_TICKS, ticks);
        }
        var favor = maid.getFavorabilityManager();
        int level = favor.getLevel();
        if (level < 3 && ticks == 2 * DAY) {
            report(maid, "【好感开始增长｜连续饱食两天】主人，这两天您都记得给我留饭。以前只敢站在您身后，现在也想和您并肩走一会儿了。");
        } else if (level < 3 && accelerating && ticks == 3 * DAY) {
            report(maid, "【好感增速已达上限｜每天 0.5 级】主人，今天也一起吃饭吧？连着三天都有您惦记，我和您亲近起来，比什么时候都快呢。");
        }
        if (ticks <= 2 * DAY || level >= 3) return;
        int span = favor.getPointByLevel(level + 1) - favor.getPointByLevel(level);
        // Integrate a linear rate ramp across day three; keep sub-point credit between saves.
        long fullPoint = 4L * DAY * DAY;
        long rate = accelerating ? 2L * (ticks - 2 * DAY) - 1 : 2L * DAY;
        long credit = data.getLong(FAVOR_CREDIT) + span * rate;
        if (credit >= fullPoint) {
            credit -= fullPoint;
            favor.add(1);
            if (favor.getLevel() >= 3) {
                report(maid, "【好感已满｜3 级】主人，最初一起吃饭时，我还有点拘谨。如今坐在您身边，就像回到家一样安心。");
            }
        }
        data.putLong(FAVOR_CREDIT, credit);
    }

    private static float healAmount(FoodProperties food) {
        return Math.max(1, food.nutrition() + food.saturation() * 0.6F);
    }

    private static Meal chooseMeal(EntityMaid maid, boolean healing) {
        return chooseMeal(maid, healing, Long.MAX_VALUE);
    }

    private static Meal chooseMeal(EntityMaid maid, boolean healing, long budget) {
        Meal best = null;
        var taste=!healing && maid.getHunger()>10?LifeJournal.root(maid,false):null;
        float bestScore = -1;
        var inv = MaidInventory.carried(maid);
        for (int slot = 0; slot < inv.getSlots(); slot++) {
            ItemStack stack = inv.getStackInSlot(slot);
            FoodProperties food = safeFood(maid, stack);
            if (food == null || nutrition(maid, food) > budget) continue;
            float score = healing ? healAmount(food) : food.nutrition();
            if(!healing && maid.getHunger()>10){
                String key=PersonalTaste.food(stack);
                int tired=taste==null?0:Interests.monotony(taste,key,maid.level().getGameTime());
                score*=1+(PersonalTaste.score(maid,key)-tired)*.004;
                if(taste!=null && GrowthRecord.active(taste,maid.level().getGameTime()) && key.equals("食物:"+taste.getCompound("desire").getString("id")) && taste.getCompound("desire").getString("type").equals("食物"))score*=1.5f;
            }
            boolean plain = food.effects().isEmpty();
            boolean bestPlain = best != null && best.food().effects().isEmpty();
            if (!healing && best != null && plain != bestPlain) {
                if (!plain) continue;
            } else if (score <= bestScore) continue;
            best = new Meal(slot, food);
            bestScore = score;
        }
        return best;
    }

    private static final java.util.Map<java.util.UUID, Long> LAST_MEAL = new java.util.concurrent.ConcurrentHashMap<>();


    public static void reset() {
        LAST_MEAL.clear();
    }

}
