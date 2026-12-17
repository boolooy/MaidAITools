package com.miao.maidtools.promise;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * Pure intake helpers: keyword prefilter, utterance sanitising (ARCHITECTURE §7 rule 2) and the mapping
 * from the model's structured answer to a Draft. Nothing here talks to a model or an entity.
 */
public final class PromiseIntent {
    private static final List<String> KEYWORDS = List.of("下次", "明天", "后天", "改天", "过几天", "这周", "等我", "答应", "约好",
            "说好", "约定", "一起", "陪你", "带你去", "给你带", "给你拿", "回来");
    private static final Pattern LINK = Pattern.compile("(?i)https?://\\S+");
    private static final List<String> WEATHER = List.of("rain", "snow", "clear");
    private static final List<String> TIMES = List.of("dawn", "dusk", "night");
    static final double MIN_CONFIDENCE = 0.7;

    private PromiseIntent() {}

    public record Draft(PromiseCategory category, PromiseCondition condition, int days) {}

    /** Cheap local prefilter: only sentences that hit a promise keyword are worth a model call. */
    public static boolean likely(String text) {
        if (text == null) return false;
        String raw = text.stripLeading();
        if (raw.startsWith("---")) return false;
        String cleaned = sanitize(text);
        int length = cleaned.codePointCount(0, cleaned.length());
        if (length < 2 || length > 96) return false;
        for (String keyword : KEYWORDS) if (cleaned.contains(keyword)) return true;
        return false;
    }

    /** Removes control characters, section signs and links, drops command prefixes, trims and cuts to 96 code points. */
    public static String sanitize(String raw) {
        if (raw == null) return "";
        StringBuilder out = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); ) {
            int cp = raw.codePointAt(i);
            i += Character.charCount(cp);
            if (cp == '\u00A7' || Character.isISOControl(cp)) continue;
            out.appendCodePoint(cp);
        }
        String text = LINK.matcher(out).replaceAll("");
        text = text.strip();
        while (true) {
            if (text.startsWith("---")) text = text.substring(3);
            else if (text.startsWith("--")) text = text.substring(2);
            else if (text.startsWith("/")) text = text.substring(1);
            else break;
            text = text.strip();
        }
        text = text.strip();
        if (text.codePointCount(0, text.length()) > 96) {
            text = text.substring(0, text.offsetByCodePoints(0, 96));
        }
        return text;
    }

    /** Maps a parsed promise.parse.v1 answer to a Draft; anything doubtful becomes empty (no proposal). */
    public static Optional<Draft> interpret(Map<String, String> parsed, Map<String, String> places,
                                            Function<String, Optional<String>> itemIdByName) {
        if (parsed == null) return Optional.empty();
        String categoryText = parsed.get("category");
        if (categoryText == null || categoryText.equals("NONE")) return Optional.empty();
        PromiseCategory category;
        try {
            category = PromiseCategory.valueOf(categoryText);
        } catch (IllegalArgumentException ex) {
            return Optional.empty();
        }
        double confidence;
        double rawDays;
        try {
            confidence = Double.parseDouble(parsed.getOrDefault("confidence", ""));
            rawDays = Double.parseDouble(parsed.getOrDefault("days", ""));
        } catch (NumberFormatException ex) {
            return Optional.empty();
        }
        if (!Double.isFinite(confidence) || confidence < MIN_CONFIDENCE) return Optional.empty();
        if (!Double.isFinite(rawDays) || rawDays < 1 || rawDays > 7) return Optional.empty();
        int days = (int) Math.round(rawDays);
        if (days < 1 || days > 7) return Optional.empty();
        String cond = parsed.getOrDefault("cond", "").strip();
        String type;
        String value;
        switch (category) {
            case DO_TOGETHER -> {
                if (WEATHER.contains(cond)) { type = "weather"; value = cond; }
                else if (TIMES.contains(cond)) { type = "time"; value = cond; }
                else return Optional.empty();
            }
            case GO_PLACE -> {
                String siteKey = places == null ? null : places.get(cond);
                if (siteKey == null) return Optional.empty();
                type = "place";
                value = siteKey;
            }
            case GIVE_ITEM -> {
                if (itemIdByName == null || cond.isEmpty()) return Optional.empty();
                Optional<String> id = itemIdByName.apply(cond);
                if (id == null || id.isEmpty()) return Optional.empty();
                type = "item";
                value = id.get();
            }
            case WAIT_RETURN -> {
                if (!cond.equals("-")) return Optional.empty();
                type = "return";
                value = "-";
            }
            default -> {
                return Optional.empty();
            }
        }
        Optional<PromiseCondition> condition = PromiseCondition.parse(type, value);
        if (condition.isEmpty() || !condition.get().fits(category)) return Optional.empty();
        return Optional.of(new Draft(category, condition.get(), days));
    }
}
