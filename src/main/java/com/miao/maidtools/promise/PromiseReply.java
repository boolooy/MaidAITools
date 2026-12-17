package com.miao.maidtools.promise;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Spoken answers to a pending promise ("好呀" / "算了"), so the owner does not need ---约定+/-.
 * Only short lines are judged, and only whole clauses from fixed lists count, so ordinary chat
 * such as "好累" or "改天带你去看日落" is never taken as an answer.
 */
public final class PromiseReply {
    public enum Kind { YES, NO, NONE }

    private static final int MAX_CODE_POINTS = 16;
    private static final Pattern CLAUSE = Pattern.compile("[，,、;；]+");
    private static final Pattern TRAILING = Pattern.compile("[吧呀啊呢哦了啦嘛哟喔~～]+$");
    private static final Pattern LEADING = Pattern.compile("^(?:那么|那|嗯呐|呃|唔|哎|诶|欸|好吧那|其实)+");
    private static final Set<String> YES = Set.of(
            "好", "好好", "好的", "好嘞", "好耶", "好滴", "行", "可以", "当然", "当然可以", "当然好", "没问题",
            "答应", "答应你", "我答应", "我答应你", "一言为定", "说好", "说好的", "说定", "约好", "就这么定",
            "就这么说定", "就这样", "就这么办", "走", "一起", "成交", "拉钩", "来", "好主意", "听你的", "愿意",
            "我愿意", "嗯", "嗯嗯", "ok", "okay", "yes", "可以的", "行的", "好啊好啊", "那就这么定");
    private static final Set<String> NO = Set.of(
            "不要", "不用", "算", "不", "不约", "下次", "下次再说", "改天", "改天再说", "不行", "不去", "不想",
            "拒绝", "没空", "别", "先不", "不必", "不好", "不太想", "婉拒", "还是算", "还是不", "不太行", "下回",
            "以后再说", "再说", "不方便", "不太方便", "no", "不答应", "我不答应");

    private PromiseReply() {}

    public static Kind classify(String raw) {
        if (raw == null) return Kind.NONE;
        String text = raw.strip().toLowerCase(Locale.ROOT).replaceAll("\\s+", "");
        if (text.isEmpty() || text.indexOf('?') >= 0 || text.indexOf('？') >= 0 || text.contains("吗")) return Kind.NONE;
        text = text.replaceAll("[。！!…~～.]+$", "").replaceAll("^[。！!…~～.，,]+", "");
        if (text.isEmpty() || text.codePointCount(0, text.length()) > MAX_CODE_POINTS) return Kind.NONE;
        boolean yes = false;
        boolean other = false;
        for (String part : CLAUSE.split(text)) {
            String clause = normalize(part);
            if (clause.isEmpty()) continue;
            if (NO.contains(clause)) return Kind.NO;
            if (YES.contains(clause)) yes = true;
            else other = true;
        }
        if (!yes) return Kind.NONE;
        // "好，但是不行" style lines carry a negation outside the answer clause: do not guess.
        if (other && (text.contains("不") || text.contains("别") || (text.contains("没") && !text.contains("没问题")))) return Kind.NONE;
        return Kind.YES;
    }

    private static String normalize(String part) {
        String s = LEADING.matcher(part).replaceAll("");
        s = TRAILING.matcher(s).replaceAll("");
        s = s.replaceAll("^(?:嗯+|哦+|噢+)(?=.)", "");
        if (s.matches("嗯{2,}")) s = "嗯嗯";
        if (s.matches("好{2,}")) s = "好好";
        return s;
    }
}
