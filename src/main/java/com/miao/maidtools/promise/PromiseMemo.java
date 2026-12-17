package com.miao.maidtools.promise;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

/**
 * Companion memory of promises, stored under {@code book.promiseMemo} separately from book.promises:
 * daily bond credit, decline cooldown, daily proposal quota, afterglow echoes (RECALL / PROPOSE_AGAIN /
 * KEEPSAKE), the lapse-mention queue and the renewal window. v > VERSION is read-only.
 */
public final class PromiseMemo {
    public enum Echo { RECALL, PROPOSE_AGAIN, KEEPSAKE, QUIET }

    public record EchoEntry(int threadId, Echo echo, PromiseCategory category, PromiseCondition condition,
                            long createdAt, long lastUsed, long until) {}

    public static final int MAX_ECHOES = 8, MAX_KEEPSAKES = 4, MAX_MENTIONS = 6;
    static final int VERSION = 1;
    static final long DAY_TICKS = 24000L, RECALL_TICKS = 720000L, AGAIN_TICKS = 72000L, RECALL_GAP = 24000L, RENEW_WINDOW = 1200L;
    static final long OFFER_GAP = 6000L;
    private static final String KEY = "promiseMemo";

    private PromiseMemo() {}

    public static boolean markBonded(CompoundTag book, PromiseCategory c, long day) {
        State s = open(book);
        if (book == null || c == null || s.readOnly) return false;
        if (s.bonded.contains(c.name(), Tag.TAG_LONG) && s.bonded.getLong(c.name()) == day) return false;
        s.bonded.putLong(c.name(), day);
        save(book, s);
        return true;
    }

    public static void declined(CompoundTag book, PromiseCategory c, long now) {
        State s = open(book);
        if (book == null || c == null || s.readOnly) return;
        s.declined.putLong(c.name(), sat(now, DAY_TICKS));
        save(book, s);
    }

    public static boolean declineCooling(CompoundTag book, PromiseCategory c, long now) {
        if (c == null) return false;
        State s = open(book);
        return s.declined.contains(c.name(), Tag.TAG_LONG) && now < s.declined.getLong(c.name());
    }

    public static boolean markProposed(CompoundTag book, long day) {
        State s = open(book);
        if (book == null || s.readOnly) return false;
        if (s.hasProposedDay && s.proposedDay == day) return false;
        s.hasProposedDay = true;
        s.proposedDay = day;
        save(book, s);
        return true;
    }

    /** Daily offer quota and spacing: at most perDay on the same day, and 6000 ticks since the last real submit. */
    public static boolean offerAllowed(CompoundTag book, long day, long now, int perDay) {
        State s = open(book);
        if (book == null || s.readOnly || perDay <= 0) return false;
        if (s.offerCount > 0 && s.offerDay == day && s.offerCount >= perDay) return false;
        if (s.hasOfferLast) {
            long elapsed = now - s.offerLast;
            if (now < s.offerLast || elapsed < OFFER_GAP) return false;
        }
        return true;
    }

    /** Records one actually submitted offer; a new day resets the count. */
    public static boolean markOffer(CompoundTag book, long day, long now) {
        State s = open(book);
        if (book == null || s.readOnly) return false;
        if (s.offerCount == 0 || s.offerDay != day) {
            s.offerDay = day;
            s.offerCount = 0;
        }
        s.offerCount++;
        s.offerLast = now;
        s.hasOfferLast = true;
        save(book, s);
        return true;
    }

    /** Gives back one slot when an offer was not sent (or timed out before reaching the model). */
    public static void refundOffer(CompoundTag book, long day, long now) {
        State s = open(book);
        if (book == null || s.readOnly) return;
        if (s.offerCount <= 0 || s.offerDay != day) return;
        s.offerCount--;
        if (s.hasOfferLast) {
            // Allow a retry 600 ticks after this refund, without letting a clock rollback move it earlier.
            long at = Math.max(now, s.offerLast);
            s.offerLast = at - OFFER_GAP + 600L;
        }
        save(book, s);
    }

    /** Number of offers counted for the given day (0 on another day or a read-only future save). */
    public static int offerCount(CompoundTag book, long day) {
        State s = open(book);
        if (s.readOnly) return 0;
        return s.offerCount > 0 && s.offerDay == day ? s.offerCount : 0;
    }

    public static void addEcho(CompoundTag book, int threadId, Echo e, PromiseCategory c, PromiseCondition cond, long now) {
        State s = open(book);
        if (book == null || e == null || e == Echo.QUIET || c == null || cond == null || s.readOnly) return;
        long until = switch (e) {
            case RECALL -> sat(now, RECALL_TICKS);
            case PROPOSE_AGAIN -> sat(now, AGAIN_TICKS);
            case KEEPSAKE -> Long.MAX_VALUE;
            default -> now;
        };
        long createdAt = now;
        for (int i = 0; i < s.echoes.size(); i++) {
            EchoEntry old = s.echoes.get(i);
            if (old.threadId() == threadId && old.echo() == e) {
                createdAt = old.createdAt();
                s.echoes.remove(i);
                break;
            }
        }
        s.echoes.add(new EchoEntry(threadId, e, c, cond, createdAt, 0, until));
        trimEchoes(s.echoes);
        save(book, s);
    }

    public static List<EchoEntry> echoes(CompoundTag book, long now) {
        State s = open(book);
        List<EchoEntry> out = new ArrayList<>();
        for (EchoEntry entry : s.echoes) if (entry.until() > now) out.add(entry);
        return Collections.unmodifiableList(out);
    }

    public static Optional<EchoEntry> recallReady(CompoundTag book, PromiseCondition cond, long now) {
        if (cond == null) return Optional.empty();
        EchoEntry best = null;
        for (EchoEntry entry : open(book).echoes) {
            if (entry.echo() != Echo.RECALL || entry.until() <= now || !cond.equals(entry.condition())) continue;
            if (entry.lastUsed() != 0 && now - entry.lastUsed() < RECALL_GAP) continue;
            if (best == null || entry.createdAt() < best.createdAt()
                    || (entry.createdAt() == best.createdAt() && entry.threadId() < best.threadId())) best = entry;
        }
        return Optional.ofNullable(best);
    }

    public static void usedRecall(CompoundTag book, int threadId, long now) {
        State s = open(book);
        if (book == null || s.readOnly) return;
        for (int i = 0; i < s.echoes.size(); i++) {
            EchoEntry entry = s.echoes.get(i);
            if (entry.threadId() == threadId && entry.echo() == Echo.RECALL) {
                s.echoes.set(i, new EchoEntry(entry.threadId(), entry.echo(), entry.category(), entry.condition(),
                        entry.createdAt(), now, entry.until()));
                save(book, s);
                return;
            }
        }
    }

    public static int weight(CompoundTag book, PromiseCategory c, long now) {
        if (c == null) return 1;
        for (EchoEntry entry : open(book).echoes) {
            if (entry.echo() == Echo.PROPOSE_AGAIN && entry.category() == c && entry.until() > now) return 2;
        }
        return 1;
    }

    public static void lapsed(CompoundTag book, int threadId) {
        State s = open(book);
        if (book == null || s.readOnly || s.mentions.contains(threadId)) return;
        s.mentions.add(threadId);
        while (s.mentions.size() > MAX_MENTIONS) s.mentions.remove(0);
        save(book, s);
    }

    public static OptionalInt nextMention(CompoundTag book) {
        List<Integer> queue = open(book).mentions;
        return queue.isEmpty() ? OptionalInt.empty() : OptionalInt.of(queue.get(0));
    }

    public static void mentioned(CompoundTag book, int threadId, long now) {
        State s = open(book);
        if (book == null || s.readOnly) return;
        s.mentions.removeIf(id -> id == threadId);
        s.renewThread = threadId;
        s.renewUntil = sat(now, RENEW_WINDOW);
        save(book, s);
    }

    public static OptionalInt renewable(CompoundTag book, long now) {
        State s = open(book);
        if (s.renewThread <= 0 || now > s.renewUntil) return OptionalInt.empty();
        return OptionalInt.of(s.renewThread);
    }

    public static void clearRenew(CompoundTag book) {
        State s = open(book);
        if (book == null || s.readOnly || (s.renewThread == 0 && s.renewUntil == 0)) return;
        s.renewThread = 0;
        s.renewUntil = 0;
        save(book, s);
    }

    /** Cumulative count of kept promises across all categories. */
    public static int keptTotal(CompoundTag book) {
        return open(book).keptTotal;
    }

    /** Adds one kept promise and returns the new cumulative total (read-only saves are unchanged). */
    public static int addKept(CompoundTag book) {
        State s = open(book);
        if (book == null || s.readOnly) return s.keptTotal;
        s.keptTotal++;
        save(book, s);
        return s.keptTotal;
    }

    /** Return gifts handed out on the given game day (0 on another day or legacy saves). */
    public static int giftsToday(CompoundTag book, long day) {
        State s = open(book);
        return s.giftCount > 0 && s.giftDay == day ? s.giftCount : 0;
    }

    /** Records one return gift for the day; a new day resets the count. */
    public static boolean markGift(CompoundTag book, long day) {
        State s = open(book);
        if (book == null || s.readOnly) return false;
        if (s.giftCount <= 0 || s.giftDay != day) {
            s.giftDay = day;
            s.giftCount = 0;
        }
        s.giftCount++;
        save(book, s);
        return true;
    }

    /** Whether the daily warmth buff was already granted on the given game day. */
    public static boolean buffUsedToday(CompoundTag book, long day) {
        State s = open(book);
        if (day == 0) return s.buffDay == Long.MIN_VALUE; // 0 in old saves means "never used"
        return s.buffDay == day && day != Long.MIN_VALUE;
    }

    /** Marks the daily warmth buff as used; returns false when it was already used today. */
    public static boolean markBuff(CompoundTag book, long day) {
        State s = open(book);
        if (book == null || s.readOnly) return false;
        long stamp = day == 0 ? Long.MIN_VALUE : day;
        if (s.buffDay == stamp) return false;
        s.buffDay = stamp;
        save(book, s);
        return true;
    }

    // ---- internals ----

    private static final class State {
        boolean readOnly;
        CompoundTag bonded = new CompoundTag();
        CompoundTag declined = new CompoundTag();
        boolean hasProposedDay;
        long proposedDay;
        long offerDay;
        int offerCount;
        long offerLast;
        boolean hasOfferLast;
        List<EchoEntry> echoes = new ArrayList<>();
        List<Integer> mentions = new ArrayList<>();
        int renewThread;
        long renewUntil;
        int keptTotal;
        long giftDay;
        int giftCount;
        long buffDay;
    }

    private static State open(CompoundTag book) {
        State s = new State();
        if (book == null || !book.contains(KEY, Tag.TAG_COMPOUND)) return s;
        CompoundTag root = book.getCompound(KEY);
        if (root.contains("v") && root.getInt("v") > VERSION) s.readOnly = true;
        if (root.contains("bonded", Tag.TAG_COMPOUND)) s.bonded = root.getCompound("bonded").copy();
        if (root.contains("declined", Tag.TAG_COMPOUND)) s.declined = root.getCompound("declined").copy();
        if (root.contains("proposedDay", Tag.TAG_LONG)) {
            s.hasProposedDay = true;
            s.proposedDay = root.getLong("proposedDay");
        }
        boolean hasOfferDay = root.contains("offerDay", Tag.TAG_LONG);
        boolean hasOfferCount = root.contains("offerCount", Tag.TAG_INT);
        if (hasOfferDay) s.offerDay = root.getLong("offerDay");
        if (hasOfferCount) s.offerCount = Math.max(0, root.getInt("offerCount"));
        if (!hasOfferDay && !hasOfferCount && s.hasProposedDay) {
            // Older save: proposedDay was the single daily slot, so it counts as one offer that day.
            s.offerDay = s.proposedDay;
            s.offerCount = 1;
        }
        if (root.contains("offerLast", Tag.TAG_LONG)) {
            s.offerLast = root.getLong("offerLast");
            s.hasOfferLast = true;
        }
        if (root.contains("echoes", Tag.TAG_LIST)) {
            ListTag list = root.getList("echoes", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                EchoEntry entry = readEcho(list.getCompound(i));
                if (entry != null) s.echoes.add(entry);
            }
        }
        if (root.contains("mentions", Tag.TAG_INT_ARRAY)) {
            for (int id : root.getIntArray("mentions")) if (id > 0 && !s.mentions.contains(id)) s.mentions.add(id);
            while (s.mentions.size() > MAX_MENTIONS) s.mentions.remove(0);
        }
        if (root.contains("renewThread", Tag.TAG_INT)) s.renewThread = root.getInt("renewThread");
        if (root.contains("renewUntil", Tag.TAG_LONG)) s.renewUntil = root.getLong("renewUntil");
        if (root.contains("keptTotal", Tag.TAG_INT)) s.keptTotal = Math.max(0, root.getInt("keptTotal"));
        if (root.contains("giftDay", Tag.TAG_LONG)) s.giftDay = root.getLong("giftDay");
        if (root.contains("giftCount", Tag.TAG_INT)) s.giftCount = Math.max(0, root.getInt("giftCount"));
        if (root.contains("buffDay", Tag.TAG_LONG)) s.buffDay = root.getLong("buffDay");
        return s;
    }

    private static EchoEntry readEcho(CompoundTag t) {
        try {
            if (!t.contains("threadId", Tag.TAG_INT) || !t.contains("echo", Tag.TAG_STRING) || !t.contains("category", Tag.TAG_STRING)
                    || !t.contains("condType", Tag.TAG_STRING) || !t.contains("condValue", Tag.TAG_STRING)
                    || !t.contains("createdAt", Tag.TAG_LONG) || !t.contains("lastUsed", Tag.TAG_LONG) || !t.contains("until", Tag.TAG_LONG)) return null;
            int threadId = t.getInt("threadId");
            if (threadId <= 0) return null;
            Echo echo = Echo.valueOf(t.getString("echo"));
            PromiseCategory category = PromiseCategory.valueOf(t.getString("category"));
            PromiseCondition cond = PromiseCondition.parse(t.getString("condType"), t.getString("condValue")).orElse(null);
            if (cond == null) return null;
            return new EchoEntry(threadId, echo, category, cond, t.getLong("createdAt"), t.getLong("lastUsed"), t.getLong("until"));
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private static long sat(long a, long b) {
        long r = a + b;
        return ((a ^ r) & (b ^ r)) < 0 ? Long.MAX_VALUE : r;
    }

    private static void trimEchoes(List<EchoEntry> echoes) {
        while (count(echoes, Echo.KEEPSAKE) > MAX_KEEPSAKES) echoes.remove(oldest(echoes, true));
        while (echoes.size() > MAX_ECHOES) {
            int index = oldest(echoes, false);
            if (index < 0) index = oldest(echoes, true);
            echoes.remove(index);
        }
    }

    private static int count(List<EchoEntry> echoes, Echo echo) {
        int n = 0;
        for (EchoEntry entry : echoes) if (entry.echo() == echo) n++;
        return n;
    }

    /** Index of the oldest entry (smallest createdAt, earliest in list on ties), optionally only KEEPSAKEs; -1 if none. */
    private static int oldest(List<EchoEntry> echoes, boolean keepsakeOnly) {
        int best = -1;
        for (int i = 0; i < echoes.size(); i++) {
            EchoEntry entry = echoes.get(i);
            if (keepsakeOnly != (entry.echo() == Echo.KEEPSAKE)) continue;
            if (best < 0 || entry.createdAt() < echoes.get(best).createdAt()) best = i;
        }
        return best;
    }

    private static void save(CompoundTag book, State s) {
        CompoundTag root = new CompoundTag();
        root.putInt("v", VERSION);
        root.put("bonded", s.bonded);
        root.put("declined", s.declined);
        if (s.hasProposedDay) root.putLong("proposedDay", s.proposedDay);
        root.putLong("offerDay", s.offerDay);
        root.putInt("offerCount", s.offerCount);
        if (s.hasOfferLast) root.putLong("offerLast", s.offerLast);
        ListTag list = new ListTag();
        for (EchoEntry entry : s.echoes) {
            CompoundTag t = new CompoundTag();
            t.putInt("threadId", entry.threadId());
            t.putString("echo", entry.echo().name());
            t.putString("category", entry.category().name());
            t.putString("condType", entry.condition().type());
            t.putString("condValue", entry.condition().value());
            t.putLong("createdAt", entry.createdAt());
            t.putLong("lastUsed", entry.lastUsed());
            t.putLong("until", entry.until());
            list.add(t);
        }
        root.put("echoes", list);
        int[] ids = new int[s.mentions.size()];
        for (int i = 0; i < ids.length; i++) ids[i] = s.mentions.get(i);
        root.put("mentions", new IntArrayTag(ids));
        root.putInt("renewThread", s.renewThread);
        root.putLong("renewUntil", s.renewUntil);
        root.putInt("keptTotal", s.keptTotal);
        root.putLong("giftDay", s.giftDay);
        root.putInt("giftCount", s.giftCount);
        root.putLong("buffDay", s.buffDay);
        book.put(KEY, root);
    }
}
