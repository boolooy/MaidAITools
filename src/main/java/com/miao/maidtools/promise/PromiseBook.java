package com.miao.maidtools.promise;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

/**
 * Pure NBT state machine for promises stored under {@code book.promises = {v, next, active, history}}.
 * v > VERSION is read-only: reads still work, every write returns false/empty and leaves the tag untouched.
 */
public final class PromiseBook {
    public static final int MAX_ACTIVE = 6, MAX_HISTORY = 24;
    static final int VERSION = 1;
    static final int PROPOSE_WINDOW = 1200;
    static final long DAY_TICKS = 24000L;
    private static final String KEY = "promises";

    private PromiseBook() {}

    /** Open promises in insertion order; a fresh or missing tag gives an empty list. */
    public static List<Promise> active(CompoundTag book) {
        return open(book).active;
    }

    public static List<Promise> history(CompoundTag book) {
        return open(book).history;
    }

    public static int threshold(PromiseCategory c) {
        if (c == null) return 1;
        return switch (c) {
            case DO_TOGETHER -> 600;
            case WAIT_RETURN -> 2;
            default -> 1;
        };
    }

    public static Optional<Promise> propose(CompoundTag book, PromiseParty by, PromiseCategory c,
                                            PromiseCondition cond, int days, long now, boolean conditionTrueNow) {
        if (book == null || by == null || c == null || cond == null || !cond.fits(c)) return Optional.empty();
        var state = open(book);
        if (state.readOnly) return Optional.empty();
        if (state.active.size() >= MAX_ACTIVE) return Optional.empty();
        state.active.removeIf(p -> {
            if (p.state() != PromiseState.PROPOSED) return false;
            state.history.add(closed(p, PromiseState.CANCELLED, now));
            return true;
        });
        trimHistory(state.history);
        int clamped = Math.max(1, Math.min(7, days));
        int threadId = state.next++;
        long activeFrom = c == PromiseCategory.DO_TOGETHER && conditionTrueNow ? sat(now, PROPOSE_WINDOW) : now;
        long deadline = sat(now, clamped * DAY_TICKS);
        Promise p = new Promise(threadId, by, c, cond, now, activeFrom, deadline, PromiseState.PROPOSED, 0, 0);
        state.active.add(p);
        save(book, state);
        return Optional.of(p);
    }

    public static boolean confirm(CompoundTag book, int threadId, long now) {
        var state = open(book);
        if (state.readOnly) return false;
        int index = indexOf(state.active, threadId, PromiseState.PROPOSED);
        if (index < 0) return false;
        Promise p = state.active.get(index);
        if (now > sat(p.createdAt(), PROPOSE_WINDOW)) {
            state.active.remove(index);
            state.history.add(closed(p, PromiseState.CANCELLED, now));
            trimHistory(state.history);
            save(book, state);
            return false;
        }
        state.active.set(index, new Promise(p.threadId(), p.by(), p.category(), p.condition(), p.createdAt(),
                p.activeFrom(), p.deadline(), PromiseState.ACTIVE, 0, p.progressTicks()));
        save(book, state);
        return true;
    }

    public static boolean decline(CompoundTag book, int threadId, long now) {
        var state = open(book);
        if (state.readOnly) return false;
        int index = indexOf(state.active, threadId, PromiseState.PROPOSED);
        if (index < 0) return false;
        Promise p = state.active.remove(index);
        state.history.add(closed(p, PromiseState.DECLINED, now));
        trimHistory(state.history);
        save(book, state);
        return true;
    }

    /** Adds progress to an ACTIVE promise at or after activeFrom. Returns whether the threshold is reached. */
    public static boolean addProgress(CompoundTag book, int threadId, int ticks, long now) {
        if (ticks <= 0) return false;
        var state = open(book);
        if (state.readOnly) return false;
        int index = indexOf(state.active, threadId, PromiseState.ACTIVE);
        if (index < 0) return false;
        Promise p = state.active.get(index);
        if (now < p.activeFrom()) return false;
        int limit = threshold(p.category());
        long sum = (long) p.progressTicks() + ticks;
        int progress = (int) Math.min(limit, sum);
        state.active.set(index, new Promise(p.threadId(), p.by(), p.category(), p.condition(), p.createdAt(),
                p.activeFrom(), p.deadline(), p.state(), p.resolvedAt(), progress));
        save(book, state);
        return progress >= limit;
    }

    /** ACTIVE -> KEPT/LAPSED/CANCELLED; PROPOSED -> CANCELLED only. Moves the promise into history. */
    public static boolean resolve(CompoundTag book, int threadId, PromiseState end, long now) {
        if (end != PromiseState.KEPT && end != PromiseState.LAPSED && end != PromiseState.CANCELLED) return false;
        var state = open(book);
        if (state.readOnly) return false;
        int index = -1;
        for (int i = 0; i < state.active.size(); i++) {
            if (state.active.get(i).threadId() == threadId) { index = i; break; }
        }
        if (index < 0) return false;
        Promise p = state.active.get(index);
        if (p.state() == PromiseState.PROPOSED && end != PromiseState.CANCELLED) return false;
        state.active.remove(index);
        state.history.add(closed(p, end, now));
        trimHistory(state.history);
        save(book, state);
        return true;
    }

    /** Lapses ACTIVE promises past deadline and cancels timed-out PROPOSED ones; returns the changed entries. */
    public static List<Promise> expire(CompoundTag book, long now) {
        var state = open(book);
        if (state.readOnly) return List.of();
        List<Promise> changed = new ArrayList<>();
        List<Promise> keep = new ArrayList<>();
        for (Promise p : state.active) {
            PromiseState end = null;
            if (p.state() == PromiseState.ACTIVE && now > p.deadline()) end = PromiseState.LAPSED;
            else if (p.state() == PromiseState.PROPOSED && now > sat(p.createdAt(), PROPOSE_WINDOW)) end = PromiseState.CANCELLED;
            if (end == null) { keep.add(p); continue; }
            Promise done = closed(p, end, now);
            state.history.add(done);
            changed.add(done);
        }
        if (changed.isEmpty()) return List.of();
        state.active = keep;
        trimHistory(state.history);
        save(book, state);
        return Collections.unmodifiableList(changed);
    }

    // ---- internals ----

    private static final class State {
        boolean readOnly;
        int next = 1;
        List<Promise> active = new ArrayList<>();
        List<Promise> history = new ArrayList<>();
    }

    private static State open(CompoundTag book) {
        State state = new State();
        if (book == null || !book.contains(KEY, Tag.TAG_COMPOUND)) return state;
        CompoundTag root = book.getCompound(KEY);
        if (root.contains("v") && root.getInt("v") > VERSION) state.readOnly = true;
        state.active = readList(root, "active");
        state.history = readList(root, "history");
        int maxId = 0;
        for (Promise p : state.active) maxId = Math.max(maxId, p.threadId());
        for (Promise p : state.history) maxId = Math.max(maxId, p.threadId());
        int stored = root.contains("next", Tag.TAG_INT) ? root.getInt("next") : 1;
        state.next = Math.max(1, Math.max(stored, maxId + 1));
        return state;
    }

    private static List<Promise> readList(CompoundTag root, String key) {
        List<Promise> out = new ArrayList<>();
        if (!root.contains(key, Tag.TAG_LIST)) return out;
        ListTag list = root.getList(key, Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            Promise p = read(list.getCompound(i));
            if (p != null) out.add(p);
        }
        return out;
    }

    private static Promise read(CompoundTag t) {
        try {
            if (!t.contains("threadId", Tag.TAG_INT)) return null;
            int threadId = t.getInt("threadId");
            if (threadId <= 0) return null;
            PromiseParty by = PromiseParty.valueOf(require(t, "by"));
            PromiseCategory category = PromiseCategory.valueOf(require(t, "category"));
            PromiseCondition cond = PromiseCondition.parse(require(t, "condType"), require(t, "condValue")).orElse(null);
            if (cond == null) return null;
            PromiseState state = PromiseState.valueOf(require(t, "state"));
            long createdAt = requireLong(t, "createdAt");
            long activeFrom = requireLong(t, "activeFrom");
            long deadline = requireLong(t, "deadline");
            long resolvedAt = requireLong(t, "resolvedAt");
            if (!t.contains("progressTicks", Tag.TAG_INT)) return null;
            int progress = t.getInt("progressTicks");
            if (progress < 0) return null;
            return new Promise(threadId, by, category, cond, createdAt, activeFrom, deadline, state, resolvedAt, progress);
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private static String require(CompoundTag t, String key) {
        if (!t.contains(key, Tag.TAG_STRING)) throw new IllegalArgumentException("missing " + key);
        return t.getString(key);
    }

    private static long requireLong(CompoundTag t, String key) {
        if (!t.contains(key, Tag.TAG_LONG)) throw new IllegalArgumentException("missing " + key);
        return t.getLong(key);
    }

    private static void save(CompoundTag book, State state) {
        CompoundTag root = new CompoundTag();
        root.putInt("v", VERSION);
        root.putInt("next", state.next);
        root.put("active", writeList(state.active));
        root.put("history", writeList(state.history));
        book.put(KEY, root);
    }

    private static ListTag writeList(List<Promise> items) {
        ListTag list = new ListTag();
        for (Promise p : items) {
            CompoundTag t = new CompoundTag();
            t.putInt("threadId", p.threadId());
            t.putString("by", p.by().name());
            t.putString("category", p.category().name());
            t.putString("condType", p.condition().type());
            t.putString("condValue", p.condition().value());
            t.putLong("createdAt", p.createdAt());
            t.putLong("activeFrom", p.activeFrom());
            t.putLong("deadline", p.deadline());
            t.putString("state", p.state().name());
            t.putLong("resolvedAt", p.resolvedAt());
            t.putInt("progressTicks", p.progressTicks());
            list.add(t);
        }
        return list;
    }

    private static Promise closed(Promise p, PromiseState end, long now) {
        return new Promise(p.threadId(), p.by(), p.category(), p.condition(), p.createdAt(), p.activeFrom(),
                p.deadline(), end, now, p.progressTicks());
    }

    private static int indexOf(List<Promise> list, int threadId, PromiseState wanted) {
        for (int i = 0; i < list.size(); i++) {
            Promise p = list.get(i);
            if (p.threadId() == threadId && p.state() == wanted) return i;
        }
        return -1;
    }

    private static void trimHistory(List<Promise> history) {
        while (history.size() > MAX_HISTORY) history.remove(0);
    }

    private static long sat(long a, long b) {
        long r = a + b;
        return ((a ^ r) & (b ^ r)) < 0 ? Long.MAX_VALUE : r;
    }
}
