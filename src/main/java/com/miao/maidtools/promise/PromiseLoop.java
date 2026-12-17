package com.miao.maidtools.promise;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.miao.maidtools.PromiseBridge;
import java.util.HashSet;
import java.util.List;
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
    private static final Set<UUID> CORRUPT_WARNED = new HashSet<>();
    private static long lastWarnTick = Long.MIN_VALUE / 2;

    private PromiseLoop() {}

    public static void reset() {
        CORRUPT_WARNED.clear();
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
            int delta = PromisePredicates.delta(p, world, INTERVAL);
            if (delta <= 0) continue;
            if (PromiseBook.addProgress(book, p.threadId(), delta, now) && PromiseBook.resolve(book, p.threadId(), PromiseState.KEPT, now)) {
                kept(owner, maid, p);
            }
        }
        // 3. mention the oldest lapsed promise once when she is calm and the owner is close
        OptionalInt mention = PromiseMemo.nextMention(book);
        if (mention.isPresent() && owner != null && PromiseBridge.calmNear(maid, owner, 8)) {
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
            PromiseReflect.start(ownerOrNull, maid, p, described);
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
