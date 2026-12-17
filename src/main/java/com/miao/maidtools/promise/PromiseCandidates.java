package com.miao.maidtools.promise;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;

/**
 * Pure candidate generator for maid-initiated promises. Every candidate is something the program can
 * verify later (item wish, a site she remembers, the next time of day, rain when it is currently clear).
 * Order of sources: wish item, far site, time of day, weather; result is sorted by weight (stable).
 */
public final class PromiseCandidates {
    public record Candidate(PromiseCategory category, PromiseCondition condition, String label, int weight) {}

    public record Site(String key, String label, double distanceToMaid) {}

    public record Input(String weatherNow, String timeNow, long dayTime,
                        Optional<String> wishItemId, String wishItemName,
                        List<Site> sites, List<Promise> open,
                        Predicate<PromiseCategory> cooling, ToIntFunction<PromiseCategory> weight) {}

    private PromiseCandidates() {}

    /** Day offset (2000..18000 ticks into the day) derived from maid UUID and game day, so maids do not all speak together. */
    public static int dailyOffset(UUID maid, long day) {
        if (maid == null) return 2000;
        long h = maid.hashCode() ^ (day * 0x9E3779B97F4A7C15L);
        h ^= (h >>> 33);
        h *= 0xff51afd7ed558ccdL;
        h ^= (h >>> 33);
        return 2000 + (int) Math.floorMod(h, 16001L);
    }

    private static final java.util.regex.Pattern DIGITS = java.util.regex.Pattern.compile("\\d+");

    /** Digit runs (<=18 digits) appearing in program-written candidate lines; her invite may quote these numbers. */
    public static java.util.Set<Long> numbersIn(java.util.Collection<String> texts) {
        java.util.Set<Long> out = new java.util.LinkedHashSet<>();
        if (texts == null) return out;
        for (String text : texts) {
            if (text == null) continue;
            var matcher = DIGITS.matcher(text);
            while (matcher.find()) {
                String digits = matcher.group();
                if (digits.length() > 18) continue;
                try {
                    out.add(Long.parseLong(digits));
                } catch (NumberFormatException ignored) {
                    // defensive only: >18 digits were skipped above
                }
            }
        }
        return out;
    }

    public static List<Candidate> build(Input in) {
        List<Candidate> out = new ArrayList<>();
        if (in == null) return out;
        List<Promise> open = in.open() == null ? List.of() : in.open();
        Predicate<PromiseCategory> cooling = in.cooling() == null ? c -> false : in.cooling();
        ToIntFunction<PromiseCategory> weights = in.weight() == null ? c -> 1 : in.weight();

        // 1. her active item wish
        Optional<String> wish = in.wishItemId();
        if (wish != null && wish.isPresent() && !wish.get().isBlank()) {
            String id = wish.get().strip();
            String label = in.wishItemName() == null || in.wishItemName().isBlank() ? id : in.wishItemName().strip();
            add(out, open, cooling, weights, PromiseCategory.GIVE_ITEM, PromiseCondition.parse("item", id).orElse(null), label);
        }
        // 2. at most one remembered site at least 32 blocks away (sites arrive in priority order: most visits first)
        if (in.sites() != null) {
            for (Site site : in.sites()) {
                if (site == null || site.distanceToMaid() < 32 || site.key() == null) continue;
                PromiseCondition cond = PromiseCondition.parse("place", site.key()).orElse(null);
                if (cond == null) continue;
                if (add(out, open, cooling, weights, PromiseCategory.GO_PLACE, cond, site.label() == null ? "" : site.label())) break;
            }
        }
        // 3. the next time of day
        long t = Math.floorMod(in.dayTime(), 24000L);
        String upcoming = t < 11500 ? "dusk" : t < 13500 ? "night" : "dawn";
        add(out, open, cooling, weights, PromiseCategory.DO_TOGETHER, PromiseCondition.parse("time", upcoming).orElse(null), "");
        // 4. rain, only while it is clear now
        if ("clear".equals(in.weatherNow())) {
            add(out, open, cooling, weights, PromiseCategory.DO_TOGETHER, PromiseCondition.parse("weather", "rain").orElse(null), "");
        }
        out.sort(Comparator.comparingInt(Candidate::weight).reversed());
        return out.size() > 4 ? List.copyOf(out.subList(0, 4)) : List.copyOf(out);
    }

    private static boolean add(List<Candidate> out, List<Promise> open, Predicate<PromiseCategory> cooling,
                               ToIntFunction<PromiseCategory> weights, PromiseCategory category,
                               PromiseCondition condition, String label) {
        if (condition == null || !condition.fits(category) || category == PromiseCategory.WAIT_RETURN) return false;
        if (cooling.test(category)) return false;
        for (Promise p : open) {
            if (p != null && p.category() == category && condition.equals(p.condition())) return false;
        }
        int weight = weights.applyAsInt(category);
        out.add(new Candidate(category, condition, label, Math.max(1, weight)));
        return true;
    }
}
