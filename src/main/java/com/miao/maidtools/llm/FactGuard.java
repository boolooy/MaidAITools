package com.miao.maidtools.llm;

import java.util.Collection;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Deterministic checks on parsed model output: event references must exist, suspects from the
 * watchlist must be allowed fact names, and Arabic digit runs must be allowed numbers.
 * Known limit: Chinese numerals ("三个") and semantic paraphrase are not checked here.
 */
public final class FactGuard {
    private static final Pattern DIGITS = Pattern.compile("\\d+");

    public record Verdict(boolean ok, String reason) {}

    private FactGuard() {}

    private static boolean nullElement(Collection<String> values) {
        for (String value : values) if (value == null) return true;
        return false;
    }

    public static Verdict check(FactSheet facts, Map<String, String> parsed, Collection<String> textFields,
                                Collection<String> refFields, Set<String> watchlist) {
        if (facts == null || parsed == null || textFields == null || refFields == null || watchlist == null) {
            return new Verdict(false, "null input");
        }
        if (nullElement(textFields) || nullElement(refFields) || nullElement(watchlist)) return new Verdict(false, "null input");
        try {
            for (String field : refFields) {
                String value = parsed.get(field);
                value = value == null ? "" : value.strip();
                if (!facts.hasRef(value)) return new Verdict(false, "unknown ref " + value);
            }
            Set<String> allowedNames = facts.names();
            for (String field : textFields) {
                String text = parsed.get(field);
                if (text == null) text = "";
                for (String watch : watchlist) {
                    if (watch.codePointCount(0, watch.length()) < 2) continue;
                    if (!text.contains(watch) || allowedNames.contains(watch)) continue;
                    // A strictly longer allowed name only excuses the characters it actually covers:
                    // "新春酒狐和新春" still contains a standalone "新春".
                    String residual = text;
                    for (String allowed : allowedNames) {
                        if (allowed.length() > watch.length() && allowed.contains(watch) && residual.contains(allowed)) {
                            residual = residual.replace(allowed, "\u0000");
                        }
                    }
                    if (residual.contains(watch)) return new Verdict(false, "unlisted name " + watch);
                }
                Matcher matcher = DIGITS.matcher(FactSheet.asciiDigits(text));
                while (matcher.find()) {
                    String digits = matcher.group();
                    long value;
                    try {
                        value = Long.parseLong(digits);
                    } catch (NumberFormatException ex) {
                        return new Verdict(false, "unlisted number " + digits);
                    }
                    if (!facts.numbers().contains(value)) return new Verdict(false, "unlisted number " + digits);
                }
            }
            return new Verdict(true, "");
        } catch (RuntimeException ex) {
            return new Verdict(false, "invalid input");
        }
    }
}
