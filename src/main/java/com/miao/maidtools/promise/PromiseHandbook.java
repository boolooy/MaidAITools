package com.miao.maidtools.promise;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiFunction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

/**
 * Pure projection of promises for the handbook's "recent" page: blocks of {title, body, tone}.
 * All text comes from PromiseText and program enums (never model output, coordinates or UUIDs).
 * The two-argument overload is the pure fallback; the glue layer passes a label resolver so the
 * real handbook can show item names and site labels.
 */
public final class PromiseHandbook {
    private static final int MAX_ACTIVE_LINES = 12;
    private static final int MAX_KEEPSAKE_LINES = 12;
    private static final int MAX_RECENT = 5;

    private PromiseHandbook() {}

    public static List<String[]> blocks(CompoundTag book, long now) {
        return blocks(book, now, (category, value) -> category == PromiseCategory.GO_PLACE ? "那个地方" : String.valueOf(value));
    }

    public static List<String[]> blocks(CompoundTag book, long now, BiFunction<PromiseCategory, String, String> labels) {
        List<String[]> out = new ArrayList<>();
        if (book == null) return out;
        boolean hasPromises = book.contains("promises", Tag.TAG_COMPOUND);
        boolean hasMemo = book.contains("promiseMemo", Tag.TAG_COMPOUND);
        int promiseVersion = hasPromises ? book.getCompound("promises").getInt("v") : 0;
        int memoVersion = hasMemo ? book.getCompound("promiseMemo").getInt("v") : 0;
        if (promiseVersion > 1 || memoVersion > 1) out.add(new String[]{"约定", "约定数据来自更新的版本，只读。", "note"});
        if (!hasPromises && !hasMemo) return out;
        BiFunction<PromiseCategory, String, String> resolver = labels == null ? (c, v) -> "" : labels;
        List<PromiseMemo.EchoEntry> echoes = hasMemo ? PromiseMemo.echoes(book, now) : List.of();

        // 1. open promises
        if (hasPromises) {
            List<Promise> active = PromiseBook.active(book);
            if (!active.isEmpty()) {
                StringBuilder body = new StringBuilder();
                for (int i = 0; i < active.size() && i < MAX_ACTIVE_LINES; i++) {
                    if (body.length() > 0) body.append('\n');
                    body.append(activeLine(active.get(i), now, resolver));
                }
                out.add(new String[]{"进行中的约定", body.toString(), "good"});
            }
        }
        // 2. keepsake echoes (gift promises kept as tokens)
        List<PromiseMemo.EchoEntry> keepsakes = new ArrayList<>();
        for (PromiseMemo.EchoEntry e : echoes) if (e.echo() == PromiseMemo.Echo.KEEPSAKE) keepsakes.add(e);
        if (!keepsakes.isEmpty()) {
            StringBuilder body = new StringBuilder();
            for (int i = 0; i < keepsakes.size() && i < MAX_KEEPSAKE_LINES; i++) {
                if (body.length() > 0) body.append('\n');
                body.append(keepsakeLine(book, keepsakes.get(i), resolver));
            }
            out.add(new String[]{"约定信物", body.toString(), "note"});
        }
        // 2b. cumulative reward title (only once at least one promise has been kept)
        int keptTotal = hasMemo ? PromiseMemo.keptTotal(book) : 0;
        if (keptTotal > 0) {
            String title = PromiseRewards.titleFor(keptTotal);
            String body = title.isEmpty()
                    ? "累计兑现" + keptTotal + "次（3 次后获得称号）"
                    : title + " · 累计兑现" + keptTotal + "次";
            out.add(new String[]{"约定称号", body, "good"});
        }
        // 3. recent results (latest five, newest first)
        if (hasPromises) {
            List<Promise> history = PromiseBook.history(book);
            if (!history.isEmpty()) {
                StringBuilder body = new StringBuilder();
                for (int i = history.size() - 1, shown = 0; i >= 0 && shown < MAX_RECENT; i--, shown++) {
                    Promise p = history.get(i);
                    if (body.length() > 0) body.append('\n');
                    body.append(PromiseText.describe(p.category(), p.condition(), label(resolver, p.category(), p.condition().value())))
                            .append(" · ").append(stateText(p.state()));
                    PromiseMemo.Echo echo = echoOf(echoes, p.threadId());
                    if (echo != null) body.append(" · ").append(echoText(echo));
                }
                out.add(new String[]{"最近的约定", body.toString(), "note"});
            }
        }
        return out;
    }

    private static String activeLine(Promise p, long now, BiFunction<PromiseCategory, String, String> labels) {
        String described = PromiseText.describe(p.category(), p.condition(), label(labels, p.category(), p.condition().value()));
        int daysLeft = (int) Math.max(0, (p.deadline() - now + 23999) / 24000);
        if (p.state() != PromiseState.PROPOSED && p.category() == PromiseCategory.WAIT_RETURN) {
            return p.progressTicks() >= 1
                    ? "#" + p.threadId() + " 等主人回来（已出发｜剩" + daysLeft + "天）"
                    : "#" + p.threadId() + " 等主人出发（剩" + daysLeft + "天）";
        }
        String suffix;
        if (p.state() == PromiseState.PROPOSED) {
            suffix = "剩" + daysLeft + "天｜待确认";
        } else if (p.category() == PromiseCategory.DO_TOGETHER) {
            int pct = Math.max(0, Math.min(100, p.progressTicks() * 100 / PromiseBook.threshold(PromiseCategory.DO_TOGETHER)));
            suffix = "剩" + daysLeft + "天｜进度" + pct + "%";
        } else {
            suffix = "剩" + daysLeft + "天";
        }
        return "#" + p.threadId() + " " + described + "（" + suffix + "）";
    }

    private static String keepsakeLine(CompoundTag book, PromiseMemo.EchoEntry e, BiFunction<PromiseCategory, String, String> labels) {
        String fallback = label(labels, e.category(), e.condition().value());
        String name = "";
        Long day = null;
        ListTag events = book.getList("events", Tag.TAG_COMPOUND);
        for (int i = events.size() - 1; i >= 0; i--) {
            CompoundTag ev = events.getCompound(i);
            if (!"约定信物".equals(ev.getString("kind"))) continue;
            if (ev.getLong("time") == e.createdAt()) {
                name = ev.getString("detail");
                day = ev.getLong("day");
                break;
            }
        }
        if (name.isBlank() && !fallback.isBlank()) {
            for (int i = events.size() - 1; i >= 0; i--) {
                CompoundTag ev = events.getCompound(i);
                if (!"约定信物".equals(ev.getString("kind"))) continue;
                if (fallback.equals(ev.getString("detail"))) {
                    name = fallback;
                    day = ev.getLong("day");
                    break;
                }
            }
        }
        if (name.isBlank()) name = fallback;
        return day == null ? name : name + "（第" + (day + 1) + "天）";
    }

    private static String label(BiFunction<PromiseCategory, String, String> labels, PromiseCategory category, String value) {
        String text = "";
        try {
            text = labels.apply(category, value);
        } catch (RuntimeException ignored) {
            text = "";
        }
        if (text == null) text = "";
        text = text.strip();
        if (!text.isEmpty()) return text;
        return switch (category) {
            case GO_PLACE -> "那个地方";
            case GIVE_ITEM -> value == null ? "" : value;
            default -> "";
        };
    }

    private static PromiseMemo.Echo echoOf(List<PromiseMemo.EchoEntry> echoes, int threadId) {
        for (PromiseMemo.EchoEntry e : echoes) if (e.threadId() == threadId) return e.echo();
        return null;
    }

    private static String echoText(PromiseMemo.Echo echo) {
        return switch (echo) {
            case RECALL -> "想起";
            case PROPOSE_AGAIN -> "想再约";
            case KEEPSAKE -> "信物";
            case QUIET -> "满足";
        };
    }

    private static String stateText(PromiseState state) {
        return switch (state) {
            case KEPT -> "兑现";
            case LAPSED -> "落空";
            case DECLINED -> "婉拒";
            case CANCELLED -> "取消";
            default -> "进行中";
        };
    }
}
