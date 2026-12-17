package com.miao.maidtools.promise;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.miao.maidtools.MaidConfig;
import com.miao.maidtools.PromiseBridge;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiFunction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;

/**
 * The promise part of her ordinary AI chat context, so she can talk about what was really agreed.
 * Program text only (no coordinates, UUIDs or model lines); appended after the life-memory context.
 */
public final class PromiseContext {
    public static final int MAX_CODE_POINTS = 260;
    private static final int MAX_RECENT = 3;
    public static final String HEADER = "\n我和主人的约定（系统的真实记录，只作背景；可以自然提起，不要编造没有的约定）：";
    public static final String HINT = "\n约定提示：主人这句话可能是在和我约定将来的事，系统会请主人确认；我可以自然地回应。";

    private PromiseContext() {}

    /** Context text for one chat line, or "" when there is nothing to add. Server thread only. */
    public static String chat(EntityMaid maid, String message) {
        try {
            if (maid == null || !MaidConfig.LIFE_AI.get() || maid.getServer() == null || !maid.getServer().isSameThread()) return "";
            ServerPlayer owner = maid.getOwner() instanceof ServerPlayer sp ? sp : null;
            CompoundTag book = PromiseBridge.book(maid, false);
            BiFunction<PromiseCategory, String, String> labels = (category, value) -> switch (category) {
                case GO_PLACE -> {
                    String site = PromiseBridge.siteLabel(maid, owner, value);
                    yield site.isEmpty() ? "那个地方" : site;
                }
                case GIVE_ITEM -> {
                    String item = PromiseBridge.itemName(value);
                    yield item.isEmpty() ? value : item;
                }
                default -> "";
            };
            PromiseBridge.RitualProgress ritual = PromiseBridge.ritualActive(maid) ? PromiseBridge.ritualProgress(maid) : null;
            return summary(book, maid.level().getGameTime(), labels, message != null && PromiseIntent.likely(message), ritual);
        } catch (RuntimeException ex) {
            return "";
        }
    }

    /** Pure part: active and pending promises, then the latest results, capped at MAX_CODE_POINTS. */
    public static String summary(CompoundTag book, long now, BiFunction<PromiseCategory, String, String> labels, boolean likelyPromise) {
        return summary(book, now, labels, likelyPromise, null);
    }

    /** Same as above, with the ritual she is holding right now (description + held percentage) placed first. */
    public static String summary(CompoundTag book, long now, BiFunction<PromiseCategory, String, String> labels, boolean likelyPromise,
                                 PromiseBridge.RitualProgress ritual) {
        String ritualText = ritualClause(ritual);
        List<String> items = new ArrayList<>();
        if (book != null) {
            for (Promise p : PromiseBook.active(book)) {
                String described = describe(p, labels);
                int daysLeft = (int) ((Math.max(0, p.deadline() - now) + 23999) / 24000);
                if (p.state() == PromiseState.PROPOSED) {
                    String who = p.by() == PromiseParty.MAID ? "我提议的" : "主人提的";
                    items.add("等主人确认：" + described + "（" + who + "，主人直接说“好”或“不要”就行）");
                } else if (p.state() == PromiseState.ACTIVE) {
                    String extra = p.category() == PromiseCategory.DO_TOGETHER && p.progressTicks() > 0
                            ? "，已经一起待了" + Math.min(100, p.progressTicks() * 100 / PromiseBook.threshold(PromiseCategory.DO_TOGETHER)) + "%"
                            : "";
                    items.add("说好了还没做：" + described + "（还剩" + daysLeft + "天" + extra + "）");
                }
            }
            List<Promise> history = PromiseBook.history(book);
            for (int i = history.size() - 1, shown = 0; i >= 0 && shown < MAX_RECENT; i--) {
                Promise p = history.get(i);
                String result = switch (p.state()) {
                    case KEPT -> "已经做到了" + ago(now, p.resolvedAt());
                    case LAPSED -> "没赶上" + ago(now, p.resolvedAt()) + "，不怪主人";
                    case DECLINED -> "这次没约成";
                    default -> null;
                };
                if (result == null) continue;
                items.add("最近：" + describe(p, labels) + "——" + result);
                shown++;
            }
        }
        int keptTotal = book == null ? 0 : PromiseMemo.keptTotal(book);
        String title = PromiseRewards.titleFor(keptTotal);
        String titleLine = title.isEmpty() ? "" : "我们已经一起完成了" + keptTotal + "个约定（称号：" + title + "）";
        if (items.isEmpty() && titleLine.isEmpty()) {
            if (!ritualText.isEmpty()) return ritualText;
            return likelyPromise ? HINT : "";
        }
        StringBuilder out = new StringBuilder(ritualText);
        int used = ritualText.codePointCount(0, ritualText.length());
        int headerLen = HEADER.codePointCount(0, HEADER.length());
        if (used > 0 && used + headerLen > MAX_CODE_POINTS) return ritualText;
        out.append(HEADER);
        used += headerLen;
        boolean appended = false;
        for (int i = 0; i < items.size(); i++) {
            String item = (appended ? "；" : "") + clean(items.get(i));
            int len = item.codePointCount(0, item.length());
            if (used + len > MAX_CODE_POINTS) break;
            out.append(item);
            used += len;
            appended = true;
        }
        if (!titleLine.isEmpty()) {
            String item = (appended ? "；" : "") + clean(titleLine);
            int len = item.codePointCount(0, item.length());
            if (used + len <= MAX_CODE_POINTS) out.append(item);
        }
        return out.toString();
    }

    /** "此刻：我正和主人一起看日出（已经50%），天正在亮起来。" or "" when no ritual is running. */
    static String ritualClause(PromiseBridge.RitualProgress ritual) {
        if (ritual == null || ritual.described() == null || ritual.described().isBlank()) return "";
        String d = ritual.described().strip();
        String activity = d;
        if (activity.startsWith("一起")) activity = activity.substring(2);
        else {
            int at = activity.indexOf("一起");
            if (at >= 0) activity = activity.substring(at + 2);
        }
        int percent = Math.max(0, Math.min(100, ritual.percent()));
        return "此刻：我正和主人一起" + activity + "（已经" + percent + "%），" + ritualNote(d) + "。";
    }

    private static String ritualNote(String described) {
        if (described.contains("雨")) return "正下着雨";
        if (described.contains("雪")) return "正下着雪";
        if (described.contains("日出")) return "天正在亮起来";
        if (described.contains("日落")) return "天正慢慢暗下来";
        if (described.contains("夜空")) return "夜空正好";
        if (described.contains("太阳") || described.contains("晴")) return "阳光正好";
        return "现在正好";
    }

    private static String describe(Promise p, BiFunction<PromiseCategory, String, String> labels) {
        String label = "";
        if (labels != null && (p.category() == PromiseCategory.GO_PLACE || p.category() == PromiseCategory.GIVE_ITEM)) {
            String resolved = labels.apply(p.category(), p.condition().value());
            label = resolved == null ? "" : resolved;
        }
        if (label.isEmpty() && p.category() == PromiseCategory.GO_PLACE) label = "那个地方";
        if (label.isEmpty() && p.category() == PromiseCategory.GIVE_ITEM) label = p.condition().value();
        return PromiseText.describe(p.category(), p.condition(), label);
    }

    private static String ago(long now, long at) {
        if (at <= 0) return "";
        long days = Math.max(0, now - at) / 24000;
        return days == 0 ? "（今天）" : "（" + days + "天前）";
    }

    private static String clean(String text) {
        return text.replaceAll("[<>\\p{Cntrl}§]", "");
    }
}
