package com.miao.maidtools.promise;

import com.miao.maidtools.llm.FactGuard;
import com.miao.maidtools.llm.FactSheet;
import com.miao.maidtools.llm.LlmSchema;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * promise.moment.v1: three small beats (action + line) for a DO_TOGETHER ritual. The model may choose
 * only from the condition's action whitelist and its lines pass FactGuard; any failure uses local
 * fallback beats. The parser is strict first, then lenient about a literal format header / fences.
 */
public final class PromiseMoment {
    public static final int MAX_PROMPT_CODE_POINTS = 1800;
    public static final int MAX_LINE_CODE_POINTS = 30;
    private static final List<String> ALL_ACTIONS = List.of(
            "POINT", "WAVE", "WAG", "NOD", "LOOK_OWNER", "STRETCH", "SHELTER", "THINK", "BECKON", "QUIET", "CURTSY");
    private static final Map<String, String> LABELS = Map.ofEntries(
            Map.entry("POINT", "指一指"), Map.entry("WAVE", "挥手"), Map.entry("WAG", "摇尾巴"),
            Map.entry("NOD", "点头"), Map.entry("LOOK_OWNER", "看向主人"), Map.entry("STRETCH", "伸懒腰"),
            Map.entry("SHELTER", "遮雨"), Map.entry("THINK", "托腮想想"), Map.entry("BECKON", "招手"),
            Map.entry("QUIET", "安静看着"), Map.entry("CURTSY", "屈膝礼"));
    private static final Map<String, List<String>> WHITELISTS = Map.of(
            "dawn", List.of("POINT", "WAVE", "WAG", "NOD", "LOOK_OWNER", "STRETCH", "QUIET"),
            "dusk", List.of("POINT", "WAVE", "WAG", "NOD", "LOOK_OWNER", "STRETCH", "QUIET"),
            "rain", List.of("SHELTER", "POINT", "LOOK_OWNER", "WAG", "NOD", "QUIET"),
            "snow", List.of("WAVE", "WAG", "LOOK_OWNER", "NOD", "STRETCH", "QUIET"),
            "night", List.of("POINT", "LOOK_OWNER", "WAG", "THINK", "NOD", "QUIET"),
            "clear", List.of("STRETCH", "WAG", "LOOK_OWNER", "NOD", "WAVE", "QUIET"));
    private static final Map<String, List<Beat>> FALLBACKS = Map.of(
            "dawn", List.of(new Beat("POINT", "看，太阳要出来了！"), new Beat("WAG", "天一点点亮起来了呢。"),
                    new Beat("LOOK_OWNER", "能和主人一起看到，真好。")),
            "dusk", List.of(new Beat("POINT", "看，夕阳把天染红了。"), new Beat("WAG", "晚霞真好看呀。"),
                    new Beat("LOOK_OWNER", "能和主人一起看日落，真开心。")),
            "rain", List.of(new Beat("SHELTER", "下雨啦，主人别淋湿了。"), new Beat("POINT", "看，雨丝亮晶晶的。"),
                    new Beat("WAG", "和主人一起听雨真安心。")),
            "snow", List.of(new Beat("WAVE", "下雪啦，主人快看！"), new Beat("STRETCH", "雪花轻轻飘下来了呢。"),
                    new Beat("LOOK_OWNER", "能和主人一起看雪，真好。")),
            "night", List.of(new Beat("POINT", "看，今晚的星星真亮。"), new Beat("THINK", "月亮好像也在看着我们。"),
                    new Beat("LOOK_OWNER", "能和主人一起看夜空，真安心。")),
            "clear", List.of(new Beat("STRETCH", "晴天晒晒太阳真舒服。"), new Beat("WAG", "阳光暖暖的，好开心。"),
                    new Beat("LOOK_OWNER", "能和主人一起晒太阳，真好。")));

    public static final LlmSchema MOMENT_V1 = LlmSchema.of("promise.moment.v1",
            LlmSchema.Field.enumOf("a1", ALL_ACTIONS.toArray(String[]::new)),
            LlmSchema.Field.text("l1", MAX_LINE_CODE_POINTS),
            LlmSchema.Field.enumOf("a2", ALL_ACTIONS.toArray(String[]::new)),
            LlmSchema.Field.text("l2", MAX_LINE_CODE_POINTS),
            LlmSchema.Field.enumOf("a3", ALL_ACTIONS.toArray(String[]::new)),
            LlmSchema.Field.text("l3", MAX_LINE_CODE_POINTS));

    private static final String TASK = "任务：你正和主人一起完成约定。为接下来的三个时刻各选一个动作并说一句不超过30字的话。只输出一行：a1|l1|a2|l2|a3|l3";
    private static final String TAIL = "三句话要连贯、符合你的性格，不要重复；只能提到上面事实里出现的人、物和数字，不要编造。";
    private static final String HINT = "a1|l1|a2|l2|a3|l3";
    private static final Pattern LABEL_PREFIX = Pattern.compile("^(?:输出|答案|结果|格式|moment|promise\\.moment[^：:]*)\\s*[：:]\\s*", Pattern.CASE_INSENSITIVE);

    public record Beat(String action, String line) {}

    /** Result of parsing + FactGuard for one model answer. beats == null means use fallback; reason tells why. */
    public record Guarded(List<Beat> beats, String reason) {
        public boolean ok() { return beats != null; }
    }

    private PromiseMoment() {}

    public static List<String> allowedActions(String conditionValue) {
        return allowedActions(conditionValue, 0);
    }

    public static List<String> allowedActions(String conditionValue, int keptTotal) {
        List<String> list = WHITELISTS.get(conditionValue == null ? "" : conditionValue);
        List<String> base = list == null ? List.of("QUIET") : list;
        List<String> extra = PromiseRewards.extraRitualActions(keptTotal);
        if (extra.isEmpty()) return base;
        List<String> out = new ArrayList<>(base);
        for (String action : extra) if (!out.contains(action)) out.add(action);
        return List.copyOf(out);
    }

    public static String actionLabel(String action) {
        String label = action == null ? null : LABELS.get(action);
        return label == null ? "" : label;
    }

    public static String whitelistText(String conditionValue) {
        return whitelistText(conditionValue, 0);
    }

    public static String whitelistText(String conditionValue, int keptTotal) {
        StringBuilder out = new StringBuilder();
        for (String action : allowedActions(conditionValue, keptTotal)) {
            if (out.length() > 0) out.append('、');
            out.append(action).append('（').append(actionLabel(action)).append('）');
        }
        return out.toString();
    }

    public static String momentV1(String maidName, String persona, FactSheet facts, String conditionValue) {
        return momentV1(maidName, persona, facts, conditionValue, 0);
    }

    public static String momentV1(String maidName, String persona, FactSheet facts, String conditionValue, int keptTotal) {
        String name = maidName == null || maidName.isBlank() ? "女仆" : maidName.strip();
        String role = cutCodePoints(persona == null ? "" : persona.strip(), 600);
        String rendered = (facts == null ? new FactSheet() : facts).render();
        String allowed = whitelistText(conditionValue, keptTotal);
        String prompt = composeMoment(name, role, rendered, allowed);
        if (codePoints(prompt) <= MAX_PROMPT_CODE_POINTS) return prompt;
        int excess = codePoints(prompt) - MAX_PROMPT_CODE_POINTS;
        role = cutCodePoints(role, Math.max(0, codePoints(role) - excess));
        prompt = composeMoment(name, role, rendered, allowed);
        return cut(prompt);
    }

    private static String composeMoment(String name, String role, String rendered, String allowed) {
        return "你是" + name + "。角色设定（节选）：" + role + "\n"
                + rendered + "\n"
                + TASK + "\n"
                + "动作只能从这里选：" + allowed + "\n"
                + TAIL;
    }

    /**
     * Parse one model answer for the condition: strict schema first, then lenient (skip echoed format
     * header, strip fences/full-width pipes/literal label prefix). Out-of-whitelist actions become QUIET.
     */
    public static Optional<Map<String, String>> parseOutput(String raw, String conditionValue) {
        return parseOutput(raw, conditionValue, 0);
    }

    public static Optional<Map<String, String>> parseOutput(String raw, String conditionValue, int keptTotal) {
        if (raw == null) return Optional.empty();
        Optional<Map<String, String>> strict = MOMENT_V1.parse(raw);
        if (strict.isPresent()) return Optional.of(fixWhitelist(strict.get(), conditionValue, keptTotal));
        List<String> lines = contentLines(raw);
        List<String> candidates = new ArrayList<>();
        for (String line : lines) {
            if (line.indexOf('|') >= 0 && !isHint(line)) candidates.add(line);
        }
        if (candidates.isEmpty()) return Optional.empty();
        for (int i = 0; i < candidates.size(); i++) {
            String candidate = cleanCandidate(candidates.get(i));
            Optional<Map<String, String>> parsed = MOMENT_V1.parse(candidate);
            if (parsed.isEmpty() && candidate.chars().filter(c -> c == '|').count() == 5 && i + 1 < lines.size()
                    && lines.get(i + 1).indexOf('|') < 0) {
                parsed = MOMENT_V1.parse(candidate + "|" + lines.get(i + 1));
            }
            if (parsed.isPresent()) return Optional.of(fixWhitelist(parsed.get(), conditionValue, keptTotal));
        }
        return Optional.empty();
    }

    /** Parse output, then FactGuard each line; any format or guard failure returns fallback (null beats). */
    public static Guarded parseAndGuard(String raw, String conditionValue, FactSheet facts, Set<String> watchlist) {
        return parseAndGuard(raw, conditionValue, facts, watchlist, 0);
    }

    public static Guarded parseAndGuard(String raw, String conditionValue, FactSheet facts, Set<String> watchlist, int keptTotal) {
        Optional<Map<String, String>> parsed = parseOutput(raw, conditionValue, keptTotal);
        if (parsed.isEmpty()) return new Guarded(null, "format");
        return guard(parsed.get(), facts, watchlist);
    }

    /** FactGuard each of the three lines; any failure rejects the whole set so callers use fallback. */
    public static Guarded guard(Map<String, String> values, FactSheet facts, Set<String> watchlist) {
        if (values == null) return new Guarded(null, "format");
        List<Beat> beats = new ArrayList<>(3);
        for (int i = 1; i <= 3; i++) {
            String line = values.getOrDefault("l" + i, "").strip();
            FactGuard.Verdict verdict = FactGuard.check(facts, Map.of("line", line), List.of("line"), List.of(), watchlist);
            if (!verdict.ok()) return new Guarded(null, verdict.reason());
            beats.add(new Beat(values.get("a" + i), line));
        }
        return new Guarded(List.copyOf(beats), "");
    }

    public static List<Beat> fallback(String conditionValue) {
        List<Beat> beats = FALLBACKS.get(conditionValue == null ? "" : conditionValue);
        return beats == null ? FALLBACKS.get("dawn") : beats;
    }

    private static Map<String, String> fixWhitelist(Map<String, String> parsed, String conditionValue, int keptTotal) {
        List<String> allowed = allowedActions(conditionValue, keptTotal);
        Map<String, String> out = new LinkedHashMap<>();
        for (int i = 1; i <= 3; i++) {
            String action = parsed.get("a" + i);
            String line = parsed.get("l" + i);
            if (!allowed.contains(action)) action = "QUIET";
            out.put("a" + i, action);
            out.put("l" + i, line);
        }
        return java.util.Collections.unmodifiableMap(out);
    }

    private static String cleanCandidate(String line) {
        String out = line.strip();
        var m = LABEL_PREFIX.matcher(out);
        if (m.find() && out.indexOf('|', m.end()) >= 0) out = out.substring(m.end()).strip();
        if (out.length() >= 2 && ((out.startsWith("`") && out.endsWith("`")) || (out.startsWith("\"") && out.endsWith("\"")))) {
            out = out.substring(1, out.length() - 1).strip();
        }
        return out;
    }

    private static List<String> contentLines(String raw) {
        String text = raw.startsWith("\uFEFF") ? raw.substring(1) : raw;
        List<String> lines = new ArrayList<>();
        for (String line : text.replace('｜', '|').split("\\R")) {
            String trimmed = line.strip();
            boolean fence = trimmed.startsWith("```");
            if (fence) trimmed = trimmed.substring(3).strip();
            if (trimmed.endsWith("```")) trimmed = trimmed.substring(0, trimmed.length() - 3).strip();
            if (trimmed.isEmpty()) continue;
            if (fence && trimmed.matches("[A-Za-z0-9_-]+")) continue;
            lines.add(trimmed);
        }
        return lines;
    }

    private static boolean isHint(String line) {
        return line.replace(" ", "").equalsIgnoreCase(HINT);
    }

    private static int codePoints(String text) {
        return text.codePointCount(0, text.length());
    }

    private static String cutCodePoints(String text, int max) {
        if (max <= 0) return "";
        if (codePoints(text) <= max) return text;
        return text.substring(0, text.offsetByCodePoints(0, max));
    }

    private static String cut(String text) {
        if (codePoints(text) <= MAX_PROMPT_CODE_POINTS) return text;
        return text.substring(0, text.offsetByCodePoints(0, MAX_PROMPT_CODE_POINTS));
    }
}
