package com.miao.maidtools;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.entity.task.TaskManager;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.entity.EntityTypeTest;

/**
 * Turns owner gifts and quiet time together into concrete, observable follow-through:
 * a maid may actually offer spare food back after receiving a gift, and long quiet company
 * slowly adds to owner closeness/rapport. Active wishes are spoken once while idle nearby.
 * All side effects happen on the server thread and never reserve items before delivery.
 */
final class OwnerCare {
    private OwnerCare() {}

    static void tick(MinecraftServer server) {
        if (server.getTickCount() % 40 != 0 || !MaidConfig.LIFE_MEMORY.get()) return;
        for (ServerLevel level : server.getAllLevels()) {
            for (EntityMaid maid : level.getEntities(EntityTypeTest.forClass(EntityMaid.class), m -> m.isAlive() && !m.isRemoved())) {
                if (!(maid.getOwner() instanceof ServerPlayer owner)) continue;
                try {
                    var book = LifeJournal.root(maid, true);
                    if (book == null) continue;
                    long now = level.getGameTime();
                    expressWish(owner, maid, book, now);
                    returnGift(owner, maid, book, now);
                    quietCompany(owner, maid, book, now);
                } catch (RuntimeException ex) {
                    MaidAiToolsMod.LOGGER.warn("owner care tick skipped maid={}", maid.getUUID(), ex);
                }
            }
        }
    }

    private static boolean available(ServerPlayer owner, EntityMaid maid) {
        // Social gesture watches and TLM image/emoji bubbles must not silence a simple wish or
        // block offering food back. Speech still checks for a free bubble in LifeEvents.bubble();
        // LifeVisits.begin() performs its own stricter gesture/path validation for real errands.
        return owner.isAlive() && !owner.isSpectator() && owner.level() == maid.level() && maid.isAlive() && !maid.isRemoved()
                && maid.isOwnedBy(owner) && !maid.isPassenger() && !maid.isSleeping() && maid.onGround()
                && !maid.isInWaterOrBubble() && !maid.isInLava() && !maid.isUsingItem() && maid.hurtTime == 0
                && !BusyRegistry.isBusy(maid.getUUID()) && maid.getTarget() == null
                && !LifeVisits.active(maid) && !MaidActionManager.visitBlocked(maid)
                && !MaidCompanions.talking(maid) && !MaidActionManager.inConversation(maid)
                && !LifeDirector.waiting(maid) && !PromiseRitualRunner.active(maid);
    }

    /** A wish is mentioned once, only when she is idle and the owner is close enough to hear it. */
    private static void expressWish(ServerPlayer owner, EntityMaid maid, net.minecraft.nbt.CompoundTag book, long now) {
        if (!MaidConfig.AUTONOMY.get() || !MaidConfig.ENVIRONMENT_REACTIONS.get()) return;
        if (!GrowthRecord.active(book, now) || LifeJournal.silent(maid)) return;
        var desire = book.getCompound("desire");
        if (desire.contains("askedAt")) return;
        if (now - desire.getLong("formedAt") < 60 || now < book.getLong("wishAskRest")) return;
        if (maid.distanceToSqr(owner) > 64 || !maid.hasLineOfSight(owner) || !available(owner, maid)) return;
        String type = desire.getString("type"), name = desire.getString("name");
        String line = switch (type) {
            case "食物" -> "主人，我有点想吃" + name + "了……可以给我一份吗？";
            case "使用" -> "主人，我想试试用" + name + "。";
            default -> "主人，要是能有一个" + name + "就好了。";
        };
        if (!LifeEvents.bubble(maid, line)) return;
        desire.putLong("askedAt", now);
        book.put("desire", desire);
        book.putLong("wishAskRest", now + 2400);
        LifeJournal.target(maid, "表达心愿", "说话");
        GrowthChanges.record(book, now, "心愿", name, "向主人提起", "只表达愿望，不会自己拿取", "note");
    }

    /** After a real gift, reserve nothing: if she still has spare food when both are free, she walks over and offers it. */
    private static void returnGift(ServerPlayer owner, EntityMaid maid, net.minecraft.nbt.CompoundTag book, long now) {
        long due = book.getLong("returnGiftAt");
        if (due <= 0) return;
        if (LifeVisits.active(maid)) return;
        if (now > due) {
            book.remove("returnGiftAt"); book.remove("returnGiftName"); book.remove("returnAskRest");
            GrowthChanges.record(book, now, "心愿", "回礼", "暂时搁下", "等了很久没找到合适时机", "neutral");
            return;
        }
        if (now < due - 48000 + 100) return; // tiny settle delay after the gift
        if (now < book.getLong("returnAskRest")) return;
        if (!MaidConfig.LIFE_VISITS.get() || !MaidConfig.AUTONOMY.get() || LifeJournal.silent(maid)) return;
        if (!available(owner, maid) || maid.distanceToSqr(owner) > 144 || !maid.hasLineOfSight(owner)) return;
        if (maid.getHunger() < 50 || maid.getHealth() < maid.getMaxHealth() * .75f) return;
        if (MaidHealing.offerMeal(maid, owner, false) == null) return;
        if (LifeVisits.begin(owner, maid, owner, LifeVisits.Kind.GIVE, null)) {
            book.putLong("returnAskRest", now + 600);
        } else {
            book.putLong("returnAskRest", now + 200);
        }
    }

    /** Three to five minutes of calm, idle company adds a little closeness and rapport, at most once per game day. */
    private static void quietCompany(ServerPlayer owner, EntityMaid maid, net.minecraft.nbt.CompoundTag book, long now) {
        boolean idle = maid.getTask().getUid().equals(TaskManager.getIdleTask().getUid());
        boolean eligible = MaidConfig.AUTONOMY.get() && MaidConfig.ENVIRONMENT_REACTIONS.get() && idle
                && owner.onGround() && !owner.isSleeping() && !owner.isSpectator() && owner.isAlive()
                && owner.level() == maid.level() && maid.level() == owner.level()
                && owner.getHealth() >= owner.getMaxHealth() * .5f && owner.hurtTime == 0
                && maid.distanceToSqr(owner) <= 100 && maid.onGround() && !maid.isPassenger() && !maid.isSleeping()
                && !maid.isInWaterOrBubble() && !maid.isInLava() && !BusyRegistry.isBusy(maid.getUUID())
                && maid.getTarget() == null && !TeamOrder.active(maid) && !LifeVisits.active(maid)
                && !MaidActionManager.visitBlocked(maid) && !MaidCompanions.talking(maid) && !maid.isUsingItem();
        long last = book.getLong("quietLast");
        int progress = book.getInt("quietProgress");
        if (now < book.getLong("quietUntil")) {
            if (progress != 0) book.putInt("quietProgress", 0);
            book.putLong("quietLast", now);
            return;
        }
        // Ordinary idle visits/gestures pause the counter; only a real separation, task or reload (>60s) resets it.
        if (!eligible) return;
        long gap = last > 0 && now >= last ? now - last : Long.MAX_VALUE;
        if (gap > 1200) progress = 0;
        progress = Math.min(6000, progress + 40);
        book.putLong("quietLast", now);
        if (progress >= 6000) {
            book.putInt("quietProgress", 0);
            book.putLong("quietUntil", now + 24000);
            LifeJournal.owner(maid, "安静陪伴", "");
        } else {
            book.putInt("quietProgress", progress);
        }
    }
}
