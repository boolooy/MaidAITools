package com.miao.maidtools.promise;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.miao.maidtools.PromiseBridge;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.entity.EntityTypeTest;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Server-side promise loop, every 20 ticks: expire, accumulate verifiable progress, settle kept
 * promises, and let lapsed ones be mentioned the next time she is calmly near her owner.
 * Failures here never touch any value except the promise itself; lapsed/cancelled/declined are penalty-free.
 */
public final class PromiseLoop {
    private static final Logger LOG = LogManager.getLogger("maid_ai_tools");
    private static final int INTERVAL = 20;
    private static final int INVITE_COOLDOWN = 2400;
    private static final Set<UUID> CORRUPT_WARNED = new HashSet<>();
    private static final Map<String, Long> INVITED_AT = new HashMap<>();
    private static long lastWarnTick = Long.MIN_VALUE / 2;

    private PromiseLoop() {}

    public static void reset() {
        CORRUPT_WARNED.clear();
        INVITED_AT.clear();
        lastWarnTick = Long.MIN_VALUE / 2;
    }

    public static void tick(MinecraftServer server) {
        if (server == null || server.getTickCount() % INTERVAL != 0) return;
        for (ServerLevel level : server.getAllLevels()) {
            for (EntityMaid m : level.getEntities(EntityTypeTest.forClass(EntityMaid.class), e -> e.isAlive() && !e.isRemoved())) {
                if (m.getOwnerUUID() == null) continue;
                try {
                    checkMaid(server, m);
                } catch (RuntimeException ex) {
                    if (server.getTickCount() - lastWarnTick >= 200) {
                        lastWarnTick = server.getTickCount();
                        LOG.warn("promise loop skipped maid={}: {}", m.getUUID(), ex.toString());
                    }
                }
            }
        }
        try {
            PromiseProposer.tick(server);
        } catch (RuntimeException ex) {
            LOG.debug("promise propose tick skipped: {}", ex.toString());
        }
        try {
            PromiseReflect.tick(server);
        } catch (RuntimeException ex) {
            LOG.debug("promise reflect tick skipped: {}", ex.toString());
        }
    }

    private static void checkMaid(MinecraftServer server, EntityMaid maid) {
        CompoundTag book = PromiseBridge.book(maid, false);
        if (book == null || !book.contains("promises", Tag.TAG_COMPOUND)) {
            CORRUPT_WARNED.remove(maid.getUUID());
            return;
        }
        long now = maid.level().getGameTime();
        ServerPlayer owner = server.getPlayerList().getPlayer(maid.getOwnerUUID());
        // 1. expire first, so nothing can be kept or progressed past its deadline
        List<Promise> expired = PromiseBook.expire(book, now);
        for (Promise p : expired) {
            if (p.state() == PromiseState.LAPSED) lapsed(owner, maid, book, p, now);
            else LOG.debug("promise pending expired maid={} thread={}", maid.getUUID(), p.threadId());
        }
        warnCorruptOnce(book, maid.getUUID());
        // 2. progress active promises from the verifiable snapshot (offline owner = +Infinity distance)
        PromiseWorld world = PromiseSense.snapshot(maid, owner);
        for (Promise p : PromiseBook.active(book)) {
            if (p.state() != PromiseState.ACTIVE) continue;
            if (p.category() == PromiseCategory.DO_TOGETHER) continue; // only a ritual completes it
            int delta = PromisePredicates.delta(p, world, INTERVAL);
            if (delta <= 0) continue;
            if (PromiseBook.addProgress(book, p.threadId(), delta, now) && PromiseBook.resolve(book, p.threadId(), PromiseState.KEPT, now)) {
                kept(owner, maid, p);
            }
        }
        scanInvite(maid, owner, book, world, now);
        // 3. mention the oldest lapsed promise once when she is calm and the owner is close
        OptionalInt mention = PromiseMemo.nextMention(book);
        if (mention.isPresent() && owner != null && !PromiseBridge.ritualActive(maid) && PromiseBridge.calmNear(maid, owner, 8)) {
            Promise target = findInHistory(book, mention.getAsInt());
            if (target == null) {
                PromiseMemo.mentioned(book, mention.getAsInt(), now); // nothing to describe; drop it
                return;
            }
            String line = PromiseText.lapseLine(described(owner, maid, target));
            if (PromiseBridge.bubble(maid, line)) {
                PromiseBridge.tell(owner, "[" + maid.getName().getString() + "] " + line + " 想续约的话对她说“好呀”或回复 ---约定+。");
                PromiseMemo.mentioned(book, mention.getAsInt(), now);
                LOG.info("promise mentioned maid={} thread={}", maid.getUUID(), mention.getAsInt());
            }
        }
    }

    /** Invite the owner when a DO_TOGETHER promise can start now, at most once per 2400 ticks per promise. */
    private static void scanInvite(EntityMaid maid, ServerPlayer owner, CompoundTag book, PromiseWorld world, long now) {
        if (owner == null || owner.level() != maid.level() || !owner.isAlive() || owner.isSpectator()) return;
        if (maid.distanceToSqr(owner) > 24 * 24 || PromiseBridge.ritualActive(maid)) return;
        if (!PromiseBridge.ritualFree(maid, owner)) return;
        List<Promise> candidates = new ArrayList<>(PromiseBook.active(book));
        candidates.sort(Comparator.comparingInt(Promise::threadId));
        Promise first = null;
        boolean firstIsNow = false;
        for (Promise p : candidates) {
            if (p.state() != PromiseState.ACTIVE || p.category() != PromiseCategory.DO_TOGETHER) continue;
            boolean nowOffer = PromiseProposer.isNow(maid, p.threadId());
            if (now < p.activeFrom() || now > p.deadline()) continue;
            if (!PromisePredicates.holds(p.condition(), world)) {
                // Confirmed after the moment passed (e.g. rain stopped): fall back to an ordinary 1-day promise.
                if (nowOffer) PromiseProposer.clearNow(maid, p.threadId());
                continue;
            }
            String key = maid.getUUID() + ":" + p.threadId();
            Long last = INVITED_AT.get(key);
            if (!nowOffer && last != null && now - last < INVITE_COOLDOWN) continue;
            first = p;
            firstIsNow = nowOffer;
            break;
        }
        if (first == null) return;
        String key = maid.getUUID() + ":" + first.threadId();
        if (PromiseBridge.ritualStart(maid, owner, first.threadId(), first.condition(), null, "INVITE")) {
            INVITED_AT.put(key, now);
            if (firstIsNow) PromiseProposer.clearNow(maid, first.threadId());
        }
    }

    /** Called by the ritual runner every 20 held ticks; false when the promise is no longer active. */
    public static boolean ritualProgress(EntityMaid maid, int threadId, int ticks, long now) {
        if (maid == null || ticks <= 0) return false;
        CompoundTag book = PromiseBridge.book(maid, false);
        if (book == null) return false;
        Promise target = null;
        for (Promise p : PromiseBook.active(book)) {
            if (p.threadId() == threadId && p.state() == PromiseState.ACTIVE && p.category() == PromiseCategory.DO_TOGETHER) {
                target = p;
                break;
            }
        }
        if (target == null || now < target.activeFrom()) return false;
        PromiseBook.addProgress(book, threadId, ticks, now);
        return true;
    }

    /** The ritual held for 600 ticks: top up progress, settle KEPT and run the normal kept consequences. */
    public static void ritualDone(ServerPlayer ownerOrNull, EntityMaid maid, int threadId) {
        try {
            if (maid == null) return;
            CompoundTag book = PromiseBridge.book(maid, false);
            if (book == null) return;
            long now = maid.level().getGameTime();
            Promise target = null;
            for (Promise p : PromiseBook.active(book)) {
                if (p.threadId() == threadId && p.state() == PromiseState.ACTIVE && p.category() == PromiseCategory.DO_TOGETHER) {
                    target = p;
                    break;
                }
            }
            if (target == null || now < target.activeFrom() || now > target.deadline()) return;
            int remaining = Math.max(0, PromiseBook.threshold(PromiseCategory.DO_TOGETHER) - target.progressTicks());
            if (remaining > 0) PromiseBook.addProgress(book, threadId, remaining, now);
            if (PromiseBook.resolve(book, threadId, PromiseState.KEPT, now)) {
                kept(ownerOrNull, maid, target);
            }
        } catch (RuntimeException ex) {
            LOG.warn("promise ritual done hook failed: {}", ex.toString());
        }
    }

    private static void warnCorruptOnce(CompoundTag book, UUID maid) {
        CompoundTag root = book.getCompound("promises");
        int rawActive = root.contains("active", Tag.TAG_LIST) ? root.getList("active", Tag.TAG_COMPOUND).size() : 0;
        int rawHistory = root.contains("history", Tag.TAG_LIST) ? root.getList("history", Tag.TAG_COMPOUND).size() : 0;
        boolean corrupt = rawActive > PromiseBook.active(book).size() || rawHistory > PromiseBook.history(book).size();
        if (corrupt) {
            if (CORRUPT_WARNED.add(maid)) LOG.warn("promise data has corrupt entries that are skipped maid={}", maid);
        } else {
            CORRUPT_WARNED.remove(maid);
        }
    }

    private static Promise findInHistory(CompoundTag book, int threadId) {
        for (Promise p : PromiseBook.history(book)) if (p.threadId() == threadId) return p;
        return null;
    }

    /** Gift delivery event: advances a matching ACTIVE GIVE_ITEM promise and settles it when it reaches its threshold. */
    public static void gifted(ServerPlayer owner, EntityMaid maid, String itemId) {
        try {
            if (maid == null || itemId == null) return;
            CompoundTag book = PromiseBridge.book(maid, false);
            if (book == null || !book.contains("promises", Tag.TAG_COMPOUND)) return;
            long now = maid.level().getGameTime();
            for (Promise p : PromiseBook.active(book)) {
                if (p.state() != PromiseState.ACTIVE || p.category() != PromiseCategory.GIVE_ITEM) continue;
                if (!itemId.equals(p.condition().value()) || now > p.deadline()) continue;
                if (PromiseBook.addProgress(book, p.threadId(), 1, now) && PromiseBook.resolve(book, p.threadId(), PromiseState.KEPT, now)) {
                    kept(owner, maid, p);
                }
            }
        } catch (RuntimeException ex) {
            LOG.warn("promise gift hook failed: {}", ex.toString());
        }
    }

    /** The single place where the consequences of a kept promise are applied (T-M1-06 replaces the local bubble with reflection). */
    public static void kept(ServerPlayer ownerOrNull, EntityMaid maid, Promise p) {
        try {
            if (maid == null || p == null) return;
            CompoundTag book = PromiseBridge.book(maid, true);
            if (book == null) return;
            String described = described(ownerOrNull, maid, p);
            PromiseBridge.journal(maid, "约定兑现", described);
            boolean bonded = PromiseMemo.markBonded(book, p.category(), PromiseBridge.day(maid));
            if (bonded) PromiseBridge.bond(maid, "约定兑现");
            String reason = p.by() == PromiseParty.OWNER ? "主人说到做到" : "主人答应了我的提议";
            PromiseBridge.change(maid, "约定", described, "兑现", reason, "good");
            LOG.info("promise kept maid={} thread={} category={} bonded={}", maid.getUUID(), p.threadId(), p.category().name(), bonded);
            // Short local celebration (no bubble) runs alongside the reflection; chosen ordering recorded in HANDOFF.
            if (p.category() != PromiseCategory.DO_TOGETHER && ownerOrNull != null) {
                PromiseBridge.celebrate(maid, ownerOrNull, p.threadId(), p.category(), p.condition());
            }
            PromiseReflect.start(ownerOrNull, maid, p, described);
            PromiseBridge.reward(ownerOrNull, maid, p);
        } catch (RuntimeException ex) {
            LOG.warn("promise kept hook failed: {}", ex.toString());
        }
    }

    /** Lapse consequences: a memory and a ledger note, never a value penalty. */
    private static void lapsed(ServerPlayer ownerOrNull, EntityMaid maid, CompoundTag book, Promise p, long now) {
        String described = described(ownerOrNull, maid, p);
        PromiseBridge.journal(maid, "约定落空", described);
        PromiseBridge.change(maid, "约定", described, "落空", "没赶上，不扣关系", "note");
        PromiseMemo.lapsed(book, p.threadId());
        LOG.info("promise lapsed maid={} thread={} category={}", maid.getUUID(), p.threadId(), p.category().name());
    }

    /** Debug (OP 2): turn every ACTIVE promise of this loaded maid into a lapse right now. Returns how many. */
    public static int lapseNow(EntityMaid maid) {
        if (maid == null) return 0;
        CompoundTag book = PromiseBridge.book(maid, false);
        if (book == null || !book.contains("promises", Tag.TAG_COMPOUND)) return 0;
        long now = maid.level().getGameTime();
        ServerPlayer owner = maid.getOwner() instanceof ServerPlayer sp ? sp : null;
        int count = 0;
        for (Promise p : PromiseBook.active(book)) {
            if (p.state() != PromiseState.ACTIVE) continue;
            if (PromiseBook.resolve(book, p.threadId(), PromiseState.LAPSED, now)) {
                lapsed(owner, maid, book, p, now);
                count++;
            }
        }
        return count;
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
        return PromiseText.describe(p.category(), p.condition(), label);
    }
}
