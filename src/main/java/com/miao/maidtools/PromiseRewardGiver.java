package com.miao.maidtools;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.miao.maidtools.promise.Promise;
import com.miao.maidtools.promise.PromiseCategory;
import com.miao.maidtools.promise.PromiseMemo;
import com.miao.maidtools.promise.PromiseRewards;
import com.miao.maidtools.promise.PromiseText;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/** Server-thread reward delivery for a kept promise: return gift, warmth buffs, xp and milestones. */
@EventBusSubscriber(modid = MaidAiToolsMod.MOD_ID)
public final class PromiseRewardGiver {
    private static final Logger LOG = LogManager.getLogger("maid_ai_tools");
    private static final String WARMTH_ID_STRING = "maid_ai_tools:promise_warmth";
    private static final double WARMTH_BONUS = 0.10D;
    private static final long WARMTH_TICKS = 24000L;
    private static final String[] GIFT_LINES = {
            "这个给你，算是约定的纪念～",
            "给，这是说好的小礼物。",
            "收下吧，看到它就想起我们一起做到的事。"
    };
    private static final Map<UUID, Warmth> WARMTH = new HashMap<>();

    private record Warmth(UUID ownerId, long until) {}

    private PromiseRewardGiver() {}

    public static boolean shouldGrant(boolean enabled, boolean ownerPresent, boolean ownerAlive) {
        return enabled && ownerPresent && ownerAlive;
    }

    static boolean configEnabled() {
        try {
            return MaidConfig.PROMISE_REWARDS.get();
        } catch (RuntimeException ex) {
            return true;
        }
    }

    /** Called once from PromiseLoop.kept, after the existing kept consequences. */
    public static void grant(ServerPlayer ownerOrNull, EntityMaid maid, Promise promise) {
        try {
            if (maid == null || promise == null) return;
            CompoundTag book = PromiseBridge.book(maid, true);
            if (book == null) return;
            int keptTotalAfter = PromiseMemo.addKept(book);
            boolean ownerOk = ownerOrNull != null && ownerOrNull.isAlive() && !ownerOrNull.isRemoved();
            if (!shouldGrant(configEnabled(), ownerOrNull != null, ownerOk)) return;
            ServerPlayer owner = ownerOrNull;
            long now = maid.level().getGameTime();
            long day = PromiseBridge.day(maid);
            int giftsToday = PromiseMemo.giftsToday(book, day);
            boolean buffToday = PromiseMemo.buffUsedToday(book, day);
            String givenItemId = promise.category() == PromiseCategory.GIVE_ITEM && promise.condition() != null
                    ? promise.condition().value() : "";
            long seed = maid.getUUID().getMostSignificantBits()
                    ^ Long.rotateLeft(maid.getUUID().getLeastSignificantBits(), 17)
                    ^ now ^ (promise.threadId() * 0x9E3779B97F4A7C15L);
            PromiseRewards.Reward reward = PromiseRewards.forKept(promise.category(), promise.condition(), givenItemId,
                    giftsToday, buffToday, keptTotalAfter, seed);
            String maidName = maid.getName().getString();
            String giftName = "";
            if (reward.itemId() != null && !reward.itemId().isBlank() && reward.count() > 0) {
                Item item = itemById(reward.itemId());
                if (item != null) {
                    ItemStack stack = new ItemStack(item, reward.count());
                    owner.getInventory().add(stack);
                    if (!stack.isEmpty()) owner.drop(stack, false);
                    PromiseMemo.markGift(book, day);
                    giftName = item.getDescription().getString();
                    owner.sendSystemMessage(Component.literal("[" + maidName + "] 把" + giftName + "×" + reward.count() + "塞给了你。"));
                    PromiseBridge.ritualBubble(maid, GIFT_LINES[(int) Math.floorMod(seed, GIFT_LINES.length)]);
                } else {
                    LOG.warn("promise reward item missing id={} maid={}", reward.itemId(), maid.getUUID());
                }
            }
            if (reward.xp() > 0) owner.giveExperiencePoints(reward.xp());
            if (reward.ownerBuff()) {
                owner.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 600, 0, false, true, true));
                owner.addEffect(new MobEffectInstance(MobEffects.LUCK, 2400, 0, false, true, true));
            }
            if (reward.maidBuff()) applyWarmth(maid, owner.getUUID(), now);
            if (reward.ownerBuff() || reward.maidBuff()) PromiseMemo.markBuff(book, day);
            String described = described(owner, maid, promise);
            PromiseBridge.change(maid, "约定", described, "回礼", giftName.isEmpty() ? "无" : giftName, "good");
            if (reward.milestone()) {
                PromiseBridge.change(maid, "约定", "累计兑现" + keptTotalAfter + "次", "里程碑", reward.title(), "good");
                owner.sendSystemMessage(Component.literal("[" + maidName + "] 我们已经一起完成了" + keptTotalAfter
                        + "个约定了！（手账称号：" + reward.title() + "）"));
            }
            LOG.info("promise reward maid={} thread={} keptTotal={} gift={} xp={} buff={}",
                    maid.getUUID(), promise.threadId(), keptTotalAfter, giftName.isEmpty() ? "none" : giftName,
                    reward.xp(), reward.ownerBuff() || reward.maidBuff());
        } catch (RuntimeException ex) {
            LOG.warn("promise reward failed maid={}: {}", maid == null ? null : maid.getUUID(), ex.toString());
        }
    }

    private static Item itemById(String itemId) {
        ResourceLocation rl = ResourceLocation.tryParse(itemId);
        if (rl == null || !BuiltInRegistries.ITEM.containsKey(rl)) return null;
        Item item = BuiltInRegistries.ITEM.get(rl);
        return item == null || item == Items.AIR ? null : item;
    }

    private static String described(ServerPlayer owner, EntityMaid maid, Promise p) {
        String label = switch (p.category()) {
            case GO_PLACE -> {
                String site = PromiseBridge.siteLabel(maid, owner, p.condition().value());
                yield site.isEmpty() ? "那个地方" : site;
            }
            case GIVE_ITEM -> {
                String item = PromiseBridge.itemName(p.condition().value());
                yield item.isEmpty() ? p.condition().value() : item;
            }
            default -> "";
        };
        String text = PromiseText.describe(p.category(), p.condition(), label);
        return text.isBlank() ? "约定兑现" : text;
    }

    private static void applyWarmth(EntityMaid maid, UUID ownerId, long now) {
        if (maid.isRemoved()) return;
        AttributeInstance speed = maid.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed == null) return;
        ResourceLocation id = ResourceLocation.parse(WARMTH_ID_STRING);
        speed.removeModifier(id);
        speed.addTransientModifier(new AttributeModifier(id, WARMTH_BONUS, AttributeModifier.Operation.ADD_MULTIPLIED_BASE));
        WARMTH.put(maid.getUUID(), new Warmth(ownerId, now + WARMTH_TICKS));
    }

    private static void removeWarmth(EntityMaid maid) {
        if (maid == null) return;
        AttributeInstance speed = maid.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed != null) speed.removeModifier(ResourceLocation.parse(WARMTH_ID_STRING));
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        try {
            tick(event.getServer());
        } catch (RuntimeException ex) {
            LOG.debug("promise warmth tick skipped: {}", ex.toString());
        }
    }

    /** Removes expired transient speed modifiers; called every server tick from the event subscriber. */
    static void tick(MinecraftServer server) {
        if (server == null || WARMTH.isEmpty()) return;
        long now = server.overworld().getGameTime();
        Iterator<Map.Entry<UUID, Warmth>> it = WARMTH.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, Warmth> entry = it.next();
            if (now < entry.getValue().until()) continue;
            it.remove();
            removeWarmth(MaidRegistry.liveEntity(server, entry.getKey()));
        }
    }

    /** Player login: transient modifiers are not saved, so drop leftover memory and live modifiers. */
    public static void onPlayerLogin(PlayerEvent.PlayerLoggedInEvent event) {
        try {
            if (event == null || event.getEntity() == null) return;
            Player player = event.getEntity();
            UUID ownerId = player.getUUID();
            MinecraftServer server = player.getServer();
            if (server != null) {
                for (ServerLevel level : server.getAllLevels()) {
                    for (EntityMaid maid : level.getEntities(EntityTypeTest.forClass(EntityMaid.class),
                            m -> ownerId.equals(m.getOwnerUUID()))) {
                        removeWarmth(maid);
                    }
                }
            }
            WARMTH.entrySet().removeIf(entry -> entry.getValue().ownerId().equals(ownerId));
        } catch (RuntimeException ex) {
            LOG.debug("promise warmth login cleanup skipped: {}", ex.toString());
        }
    }

    public static void reset() {
        WARMTH.clear();
    }
}
