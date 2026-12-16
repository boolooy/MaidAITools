package com.miao.maidtools;

import java.util.*;
import net.minecraft.nbt.*;

/**
 * Bounded, factual "why did she change?" ledger. Every entry comes from a real program event:
 * a preference update, a relationship adjustment, real practice, a formed/fulfilled wish or a
 * treasured memory. AI text is never used as evidence here.
 */
final class GrowthChanges {
    static final int LIMIT = 64;
    private static final int MERGE_WINDOW = 1200;
    private static final int REPEAT_WINDOW = 600;
    private static final String[] NUMERIC = {"from", "to", "delta"};

    private GrowthChanges() {}

    private static String clean(String raw, int limit) {
        if (raw == null) return "";
        String s = raw.replaceAll("[<>§\\p{Cntrl}]", " ").replaceAll("\\s+", " ").strip();
        if (s.codePointCount(0, s.length()) <= limit) return s;
        return s.substring(0, s.offsetByCodePoints(0, limit - 1)) + "…";
    }

    private static String sign(int n) { return n > 0 ? "+" + n : String.valueOf(n); }

    private static String describe(int from, int to, int delta, boolean range) {
        return range ? from + " → " + to + "（" + sign(delta) + "）" : sign(delta);
    }

    private static ListTag list(CompoundTag book) {
        return book.getList("changes", Tag.TAG_COMPOUND);
    }

    private static CompoundTag recent(CompoundTag book, long now, String domain, String subject, String reason, int window) {
        var list = list(book);
        for (int i = list.size() - 1; i >= 0 && i >= list.size() - 8; i--) {
            var e = list.getCompound(i);
            long age = now - e.getLong("at");
            if (age < 0 || age > window) continue;
            if (domain.equals(e.getString("domain")) && subject.equals(e.getString("subject")) && reason.equals(e.getString("reason")))
                return e;
        }
        return null;
    }

    private static void store(CompoundTag book, ListTag list, CompoundTag entry) {
        list.add(entry);
        while (list.size() > LIMIT) list.remove(0);
        book.put("changes", list);
    }

    /** A named change that is not a single numeric score, e.g. "亲近+2、信任+1" or "已实现". */
    static void record(CompoundTag book, long now, String domain, String subject, String change, String reason, String tone) {
        if (book == null) return;
        domain = clean(domain, 8); subject = clean(subject, 36); change = clean(change, 36);
        reason = clean(reason, 48); tone = normalizeTone(tone);
        if (domain.isEmpty() || subject.isEmpty() || change.isEmpty()) return;
        var list = list(book);
        var old = recent(book, now, domain, subject, reason, REPEAT_WINDOW);
        if (old != null) {
            old.putString("change", change);
            old.putString("tone", tone);
            old.putLong("at", now);
            book.put("changes", list);
            return;
        }
        var e = new CompoundTag();
        e.putLong("at", now); e.putString("domain", domain); e.putString("subject", subject);
        e.putString("change", change); e.putString("reason", reason); e.putString("tone", tone);
        e.putInt("delta", 0); e.putInt("from", 0); e.putInt("to", 0); e.putBoolean("range", false);
        store(book, list, e);
    }

    /**
     * A numeric change. With range=true the reader sees old -> new (+delta); otherwise only the
     * signed delta. Repeated samples within one minute are folded into one entry so small drift
     * does not bury the important causes.
     */
    static void delta(CompoundTag book, long now, String domain, String subject, int delta, int from, int to, boolean range, String reason, String tone) {
        if (book == null || delta == 0) return;
        domain = clean(domain, 8); subject = clean(subject, 36); reason = clean(reason, 48); tone = normalizeTone(tone);
        if (domain.isEmpty() || subject.isEmpty()) return;
        var list = list(book);
        var old = recent(book, now, domain, subject, reason, MERGE_WINDOW);
        if (old != null && old.getBoolean("range") == range) {
            int baseFrom = old.getInt("from"), total = old.getInt("delta") + delta;
            old.putInt("delta", total); old.putInt("to", to); old.putString("change", describe(baseFrom, to, total, range));
            old.putString("tone", tone); old.putLong("at", now);
            book.put("changes", list);
            return;
        }
        var e = new CompoundTag();
        e.putLong("at", now); e.putString("domain", domain); e.putString("subject", subject);
        e.putString("change", describe(from, to, delta, range));
        e.putString("reason", reason); e.putString("tone", tone);
        e.putInt("delta", delta); e.putInt("from", from); e.putInt("to", to); e.putBoolean("range", range);
        store(book, list, e);
    }

    private static String normalizeTone(String tone) {
        return switch (Objects.toString(tone, "")) {
            case "good", "bad", "note" -> tone;
            default -> "neutral";
        };
    }

    /** Newest first, copied so callers cannot mutate the journal's stored entries. */
    static List<CompoundTag> recent(CompoundTag book, int limit) {
        var out = new ArrayList<CompoundTag>();
        if (book == null) return out;
        var list = list(book);
        for (int i = list.size() - 1; i >= 0 && out.size() < limit; i--) out.add(list.getCompound(i).copy());
        return out;
    }

    static int size(CompoundTag book) { return book == null ? 0 : list(book).size(); }

    static String ago(long now, long at) {
        long age = Math.max(0, now - at);
        if (age < 600) return "刚刚";
        if (age < 24000) return Math.max(1, age / 1200) + "分钟前";
        long days = age / 24000;
        return days <= 60 ? days + "天前" : "很久以前";
    }

    static String line(CompoundTag change, long now) {
        return ago(now, change.getLong("at")) + " · " + change.getString("domain") + " · "
                + change.getString("subject") + "：" + change.getString("change")
                + (change.getString("reason").isBlank() ? "" : "（" + change.getString("reason") + "）");
    }
}
