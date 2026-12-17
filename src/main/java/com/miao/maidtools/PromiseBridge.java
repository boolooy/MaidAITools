package com.miao.maidtools;

import com.github.tartaricacid.touhoulittlemaid.entity.chatbubble.IChatBubbleData;
import com.github.tartaricacid.touhoulittlemaid.entity.chatbubble.implement.TextChatBubbleData;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.entity.task.TaskManager;
import com.github.tartaricacid.touhoulittlemaid.ai.manager.entity.MaidAIChatManager;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

/**
 * The single bridge through which the promise package touches the main package
 * (ARCHITECTURE §4.5). Keeps promise code free of package-private main classes.
 */
public final class PromiseBridge {
    private static volatile java.util.Map<String, String> itemIdsByName;

    private PromiseBridge() {}

    public static CompoundTag book(EntityMaid m, boolean create) {
        return m == null ? null : LifeJournal.root(m, create);
    }

    public static long day(EntityMaid m) {
        return Math.floorDiv(m.level().getDayTime(), 24000L);
    }

    public static void journal(EntityMaid m, String kind, String detail) {
        LifeJournal.owner(m, kind, detail);
    }

    public static void bond(EntityMaid m, String cause) {
        CompoundTag book = LifeJournal.root(m, true);
        if (book != null) Interests.bond(book, cause, m.level().getGameTime());
    }

    /** Forwarding entry for promise code: grant the T-M1-14 rewards for a kept promise. */
    public static void reward(ServerPlayer owner, EntityMaid maid, com.miao.maidtools.promise.Promise promise) {
        PromiseRewardGiver.grant(owner, maid, promise);
    }

    public static void change(EntityMaid m, String domain, String subject, String change, String reason, String tone) {
        CompoundTag book = LifeJournal.root(m, true);
        if (book != null) GrowthChanges.record(book, m.level().getGameTime(), domain, subject, change, reason, tone);
    }

    /** Bubble through the existing life-events channel; false when she is in quiet mode or already bubbling. */
    public static boolean bubble(EntityMaid m, String text) {
        if (m == null || text == null || LifeJournal.silent(m)) return false;
        return LifeEvents.bubble(m, text);
    }

    /**
     * Ritual beat/invite bubble: replace whatever bubble she currently shows (e.g. TLM's reply bubble) so
     * the line is not pushed to chat just because the slot is busy. Silent mode or failure returns false.
     */
    public static boolean ritualBubble(EntityMaid m, String text) {
        if (m == null || text == null || LifeJournal.silent(m)) return false;
        try {
            if (!m.isAlive() || m.isRemoved() || m.isSleeping()) return false;
            var manager = m.getChatBubbleManager();
            var collection = manager.getChatBubbleDataCollection();
            if (!collection.isEmpty()) {
                for (long key : collection.keySet().toLongArray()) manager.removeChatBubble(key);
            }
            manager.addChatBubble(TextChatBubbleData.create(82, Component.literal(text.strip()), IChatBubbleData.TYPE_2, 0));
            return true;
        } catch (RuntimeException ex) {
            return false;
        }
    }

    public static List<EntityMaid> ownedLoaded(ServerPlayer p) {
        return RemoteMaidChat.ownedMaids(p);
    }

    public static EntityMaid unique(List<EntityMaid> owned, String name) {
        if (owned == null || name == null || name.isBlank()) return null;
        return VoiceOrders.unique(owned, name.strip());
    }

    /** Copies of the sites she remembers (same shape as book.sites: dim, pos, time, visits). */
    public static List<CompoundTag> sites(EntityMaid m) {
        List<CompoundTag> out = new ArrayList<>();
        CompoundTag book = LifeJournal.root(m, false);
        if (book == null) return out;
        ListTag sites = book.getList("sites", Tag.TAG_COMPOUND);
        for (int i = 0; i < sites.size(); i++) out.add(sites.getCompound(i).copy());
        return out;
    }

    /** Item id of her active item wish ("拥有"), if any. */
    public static Optional<String> wishItem(EntityMaid m) {
        CompoundTag book = LifeJournal.root(m, false);
        if (book == null) return Optional.empty();
        long now = m.level().getGameTime();
        if (!GrowthRecord.active(book, now)) return Optional.empty();
        CompoundTag desire = book.getCompound("desire");
        if (!"拥有".equals(desire.getString("type"))) return Optional.empty();
        String id = desire.getString("id");
        return id.isBlank() ? Optional.empty() : Optional.of(id);
    }

    /**
     * A food she likes strongly (stored interests key "食物:<item>", value >= 30), preferring the highest
     * score, excluding non-food items and the active wish item. Empty when none qualifies.
     */
    public static Optional<String> cravedFood(EntityMaid m) {
        if (m == null) return Optional.empty();
        CompoundTag book = LifeJournal.root(m, false);
        if (book == null) return Optional.empty();
        CompoundTag interests = book.getCompound("interests");
        java.util.Map<String, Integer> foods = new java.util.HashMap<>();
        for (String key : interests.getAllKeys()) {
            if (!key.startsWith("食物:")) continue;
            CompoundTag entry = interests.getCompound(key);
            if (!entry.contains("value")) continue;
            String id = key.substring("食物:".length());
            if (!id.isBlank()) foods.put(id, entry.getInt("value"));
        }
        if (foods.isEmpty()) return Optional.empty();
        String wish = wishItem(m).orElse("");
        return com.miao.maidtools.promise.PromiseCandidates.pickCraving(foods, wish, id -> {
            ResourceLocation rl = ResourceLocation.tryParse(id);
            if (rl == null || !BuiltInRegistries.ITEM.containsKey(rl)) return false;
            Item item = BuiltInRegistries.ITEM.get(rl);
            return item != null && item != Items.AIR && item.components().has(net.minecraft.core.component.DataComponents.FOOD);
        });
    }

    /** Her TLM character setting, cut to maxCodePoints; falls back to her name. */
    public static String persona(EntityMaid m, int maxCodePoints) {
        String role = "";
        try {
            MaidAIChatManager manager = m.getAiChatManager();
            if (manager != null) role = manager.getSetting().map(s -> s.getSetting(m, manager.getChatLanguage())).orElse("");
        } catch (RuntimeException ignored) {
            role = "";
        }
        role = ContextLimit.limit(role == null ? "" : role.strip(), maxCodePoints);
        return role.isBlank() ? m.getName().getString() : role;
    }

    /** Idle, not busy, visible, no bubble showing, same dimension, both on the ground, within maxDistance. */
    public static boolean calmNear(EntityMaid m, ServerPlayer p, double maxDistance) {
        if (m == null || p == null || !m.isAlive() || m.isRemoved() || !p.isAlive() || p.isSpectator()) return false;
        if (m.level() != p.level() || m.distanceToSqr(p) > maxDistance * maxDistance) return false;
        if (m.getTask() == null || !m.getTask().getUid().equals(TaskManager.getIdleTask().getUid())) return false;
        if (!m.onGround() || !p.onGround() || m.isPassenger() || m.isSleeping() || m.isUsingItem()) return false;
        if (BusyRegistry.isBusy(m.getUUID()) || TeamOrder.active(m) || LifeVisits.active(m)) return false;
        if (MaidCompanions.talking(m) || MaidActionManager.visitBlocked(m)) return false;
        if (m.getTarget() != null || !m.getChatBubbleManager().getChatBubbleDataCollection().isEmpty()) return false;
        return p.hasLineOfSight(m);
    }

    /** Names a model must not invent: the owner's loaded maids and the pets she remembers. */
    public static Set<String> watchlist(ServerPlayer p, EntityMaid m) {
        Set<String> names = new LinkedHashSet<>();
        if (p != null) for (EntityMaid other : RemoteMaidChat.ownedMaids(p)) names.add(other.getName().getString());
        CompoundTag book = LifeJournal.root(m, false);
        if (book != null) {
            ListTag pets = book.getList("pets", Tag.TAG_COMPOUND);
            for (int i = 0; i < pets.size(); i++) {
                String name = pets.getCompound(i).getString("name");
                if (!name.isBlank()) names.add(name);
            }
        }
        return names;
    }

    /** Newest-first distinct memory lines (events and treasured), taken from the personal journal. */
    public static List<String> recentMemories(EntityMaid m, int max) {
        List<String> out = new ArrayList<>();
        if (m == null || max <= 0) return out;
        CompoundTag book = LifeJournal.root(m, false);
        if (book == null) return out;
        Set<String> seen = new HashSet<>();
        for (String key : new String[]{"events", "treasured"}) {
            ListTag list = book.getList(key, Tag.TAG_COMPOUND);
            for (int i = list.size() - 1; i >= 0 && out.size() < max; i--) {
                String text = LifeJournal.describeEvent(list.getCompound(i));
                text = text == null ? "" : text.strip();
                if (text.isEmpty() || !seen.add(text)) continue;
                out.add(text);
            }
            if (out.size() >= max) break;
        }
        return out;
    }

    public static boolean gesture(EntityMaid m, ServerPlayer p, String action) {
        return MaidActionManager.chosen(m, p, action);
    }

    /** Forwarding entry for promise code: start a DO_TOGETHER ritual (plan is reserved, currently null). */
    public static boolean ritualStart(EntityMaid maid, ServerPlayer owner, int threadId,
                                      com.miao.maidtools.promise.PromiseCondition condition, String plan, String trigger) {
        return PromiseRitualRunner.start(maid, owner, threadId, condition, plan, trigger);
    }

    public static boolean ritualActive(EntityMaid maid) {
        return PromiseRitualRunner.active(maid);
    }

    /** Description and held percentage of the ritual in progress, or null when she has none. */
    public record RitualProgress(String described, int percent) {}

    public static RitualProgress ritualProgress(EntityMaid maid) {
        return PromiseRitualRunner.progress(maid);
    }

    public static boolean ritualFree(EntityMaid maid, ServerPlayer owner) {
        return PromiseRitualRunner.free(maid, owner);
    }

    /** Owner spoke a NO phrase while a ritual is running. */
    public static boolean ritualDismiss(EntityMaid maid, String reason) {
        return PromiseRitualRunner.dismiss(maid, reason);
    }

    /** Short local celebration after GO_PLACE / WAIT_RETURN / GIVE_ITEM are kept (no bubble, no LLM). */
    public static void celebrate(EntityMaid maid, ServerPlayer owner, int threadId,
                                 com.miao.maidtools.promise.PromiseCategory category,
                                 com.miao.maidtools.promise.PromiseCondition condition) {
        PromiseRitualRunner.celebrate(maid, owner, threadId, category, condition);
    }

    public static String itemName(String itemId) {
        if (itemId == null || itemId.isBlank()) return "";
        ResourceLocation rl = ResourceLocation.tryParse(itemId);
        if (rl == null || !BuiltInRegistries.ITEM.containsKey(rl)) return "";
        Item item = BuiltInRegistries.ITEM.get(rl);
        return item == null || item == Items.AIR ? "" : item.getDescription().getString();
    }

    /** Exact display-name lookup over the item registry; built once on first use. */
    public static Optional<String> itemIdByName(String displayName) {
        if (displayName == null || displayName.isBlank()) return Optional.empty();
        var map = itemIdsByName;
        if (map == null) {
            var built = new java.util.HashMap<String, String>();
            for (Item item : BuiltInRegistries.ITEM) {
                if (item == Items.AIR) continue;
                String name = item.getDescription().getString();
                if (!name.isBlank()) built.putIfAbsent(name, BuiltInRegistries.ITEM.getKey(item).toString());
            }
            itemIdsByName = map = built;
        }
        return Optional.ofNullable(map.get(displayName.strip()));
    }

    /** Chat line to the owner in the same "[远程女仆] " style as the remote chat commands. */
    public static void tell(ServerPlayer p, String text) {
        if (p != null && text != null) p.sendSystemMessage(Component.literal("[远程女仆] " + text));
    }

    /** Site label relative to the owner, or "" when the key is not one of her remembered sites. */
    public static String siteLabel(EntityMaid m, ServerPlayer owner, String siteKey) {
        if (m == null || owner == null || siteKey == null || siteKey.isBlank()) return "";
        long key;
        try {
            key = Long.parseLong(siteKey);
        } catch (NumberFormatException ex) {
            return "";
        }
        String dim = m.level().dimension().location().toString();
        for (CompoundTag site : sites(m)) {
            if (site.getLong("time") != key || !dim.equals(site.getString("dim"))) continue;
            BlockPos pos = BlockPos.of(site.getLong("pos"));
            BlockPos from = owner.blockPosition();
            long daysAgo = Math.max(0, (m.level().getDayTime() - site.getLong("time")) / 24000L);
            return com.miao.maidtools.promise.PromiseText.placeLabel(pos.getX() - from.getX(), pos.getZ() - from.getZ(), site.getInt("visits"), daysAgo);
        }
        return "";
    }
}
