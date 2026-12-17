package com.miao.maidtools.promise;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import net.minecraft.nbt.CompoundTag;

/** Pure recognition of the owner asking to start a DO_TOGETHER promise right now. */
public final class PromiseRitualCall {
    private static final int MAX_CODE_POINTS = 24;
    private static final Set<String> SHORT = Set.of(
            "来吧", "开始吧", "就现在", "现在就看", "走，去看", "走去看", "去看", "去看吧", "走吧",
            "现在就去看", "现在开始吧", "我们开始吧", "开始看吧", "一起看吧", "现在吧",
            "我们去看吧", "一起去看吧", "现在一起看吧", "现在就去");

    private PromiseRitualCall() {}

    public static boolean matches(String raw, PromiseCondition condition) {
        String text = normalize(raw);
        if (text == null) return false;
        String value = condition == null || condition.value() == null ? "" : String.valueOf(condition.value());
        boolean verb = text.contains("看") || text.contains("赏") || text.contains("等");
        if (value.equals("clear")) verb = verb || text.contains("晒");
        if (!verb) return false;
        return switch (value) {
            case "rain" -> text.contains("雨");
            case "snow" -> text.contains("雪");
            case "clear" -> text.contains("太阳") || text.contains("晴天") || text.contains("晒太阳");
            case "dawn" -> text.contains("日出") || text.contains("天亮") || text.contains("太阳升");
            case "dusk" -> text.contains("日落") || text.contains("夕阳") || text.contains("晚霞");
            case "night" -> text.contains("夜空") || text.contains("星星") || text.contains("月亮");
            default -> false;
        };
    }

    /** Generic "let's start" phrases only count when the maid has exactly one startable DO_TOGETHER promise. */
    public static boolean shortStart(String raw) {
        String text = normalize(raw);
        if (text == null) return false;
        String trimmed = text.replaceAll("[。！!…~～.，,]+$", "");
        return SHORT.contains(trimmed);
    }

    public static boolean matches(String raw, PromiseCondition condition, boolean singleStartable) {
        return matches(raw, condition) || singleStartable && shortStart(raw);
    }

    public static boolean looksLikeCall(String raw) {
        String text = normalize(raw);
        if (text == null) return false;
        if (shortStart(raw)) return true;
        boolean verb = text.contains("看") || text.contains("赏") || text.contains("等") || text.contains("晒");
        if (!verb) return false;
        return text.contains("雨") || text.contains("雪") || text.contains("太阳") || text.contains("晴天")
                || text.contains("日出") || text.contains("天亮") || text.contains("太阳升")
                || text.contains("日落") || text.contains("夕阳") || text.contains("晚霞")
                || text.contains("夜空") || text.contains("星星") || text.contains("月亮");
    }

    public static boolean canStart(Promise p, PromiseWorld world, long now) {
        if (p == null || world == null || p.state() != PromiseState.ACTIVE || p.category() != PromiseCategory.DO_TOGETHER) {
            return false;
        }
        return now >= p.activeFrom() && now <= p.deadline() && PromisePredicates.holds(p.condition(), world);
    }

    public static List<Promise> activeTogether(CompoundTag book, PromiseWorld world, long now) {
        List<Promise> all = new ArrayList<>();
        if (book == null || world == null) return all;
        for (Promise p : PromiseBook.active(book)) {
            if (p.state() != PromiseState.ACTIVE || p.category() != PromiseCategory.DO_TOGETHER) continue;
            all.add(p);
        }
        all.sort(Comparator.comparingInt(Promise::threadId));
        return all;
    }

    public static List<Promise> startable(CompoundTag book, PromiseWorld world, long now) {
        List<Promise> out = new ArrayList<>();
        for (Promise p : activeTogether(book, world, now)) {
            if (canStart(p, world, now)) out.add(p);
        }
        return out;
    }

    public static Optional<Promise> firstStartable(CompoundTag book, PromiseWorld world, long now) {
        return startable(book, world, now).stream().findFirst();
    }

    private static String normalize(String raw) {
        if (raw == null) return null;
        String text = raw.replaceAll("[\\s\\u3000]+", "");
        if (text.isEmpty()) return null;
        if (text.indexOf('?') >= 0 || text.indexOf('？') >= 0 || text.contains("吗")) return null;
        if (text.codePointCount(0, text.length()) > MAX_CODE_POINTS) return null;
        return text;
    }
}
