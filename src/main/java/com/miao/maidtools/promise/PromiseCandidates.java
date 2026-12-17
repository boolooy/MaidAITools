package com.miao.maidtools.promise;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;

/**
 * Pure candidate generator for maid-initiated promises. Every candidate is something the program can
 * verify later (item wish, a craved food, a site she remembers, the next time of day, rain when it is
 * currently clear) plus right-now offers when rain/snow just started or dawn/dusk is near.
 * Order of sources: wish item, craved food, far site, time of day, weather, right-now offers;
 * result is sorted by now flag first, then weight (stable).
 */
public final class PromiseCandidates {
    public record Candidate(PromiseCategory category, PromiseCondition condition, String label, int weight, boolean now) {
        public Candidate(PromiseCategory category, PromiseCondition condition, String label, int weight) {
            this(category, condition, label, weight, false);
        }
    }

    public record Site(String key, String label, double distanceToMaid) {}

    public record Input(String weatherNow, String timeNow, long dayTime,
                        Optional<String> wishItemId, String wishItemName,
                        List<Site> sites, List<Promise> open,
                        Predicate<PromiseCategory> cooling, ToIntFunction<PromiseCategory> weight,
                        boolean rainStarted, boolean snowStarted,
                        Optional<String> craved, String cravedName) {
        public Input(String weatherNow, String timeNow, long dayTime, Optional<String> wishItemId, String wishItemName,
                     List<Site> sites, List<Promise> open, Predicate<PromiseCategory> cooling,
                     ToIntFunction<PromiseCategory> weight) {
            this(weatherNow, timeNow, dayTime, wishItemId, wishItemName, sites, open, cooling, weight,
                    false, false, Optional.empty(), "");
        }
    }

    /** In-memory weather transition tracker (not saved): last observed weather and when it changed. */
    public record WeatherTrack(String weather, long changedAt) {}

    public static final long WEATHER_WINDOW = 1200L;
    public static final int CRAVING_THRESHOLD = 30;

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

    /** Updates the weather tracker; any change (including the first observation) starts a new window. */
    public static WeatherTrack trackWeather(WeatherTrack previous, String weatherNow, long now) {
        String weather = weatherNow == null ? "" : weatherNow;
        if (previous == null || !weather.equals(previous.weather())) return new WeatherTrack(weather, now);
        return previous;
    }

    /** True when weather equals the tracked current weather and changed within the inclusive 1200-tick window. */
    public static boolean weatherStarted(WeatherTrack track, String weatherNow, long now, String weather) {
        if (track == null || weather == null || weatherNow == null) return false;
        if (!weather.equals(weatherNow) || !weather.equals(track.weather())) return false;
        long elapsed = now - track.changedAt();
        return elapsed >= 0 && elapsed <= WEATHER_WINDOW;
    }

    /**
     * Picks her craved food: keys are item ids, value >= 30, must pass the injected food predicate, and
     * must differ from the active wish item. Highest value wins (lexicographic id breaks ties).
     */
    public static Optional<String> pickCraving(Map<String, Integer> foodScores, String wishItemId, Predicate<String> isFood) {
        if (foodScores == null || foodScores.isEmpty() || isFood == null) return Optional.empty();
        String wish = wishItemId == null ? "" : wishItemId.strip();
        String best = null;
        int bestValue = Integer.MIN_VALUE;
        for (Map.Entry<String, Integer> entry : foodScores.entrySet()) {
            String id = entry.getKey();
            Integer value = entry.getValue();
            if (id == null || id.isBlank() || value == null || value < CRAVING_THRESHOLD) continue;
            if (!wish.isEmpty() && wish.equals(id.strip())) continue;
            if (!isFood.test(id)) continue;
            if (best == null || value > bestValue || (value == bestValue && id.compareTo(best) < 0)) {
                best = id;
                bestValue = value;
            }
        }
        return Optional.ofNullable(best);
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
            add(out, open, cooling, weights, PromiseCategory.GIVE_ITEM, PromiseCondition.parse("item", id).orElse(null), label, false);
        }
        // 2. a food she craves (skipped when it is the same as the wish item)
        Optional<String> craved = in.craved() == null ? Optional.empty() : in.craved();
        if (craved.isPresent() && !craved.get().isBlank()) {
            String id = craved.get().strip();
            String label = in.cravedName() == null || in.cravedName().isBlank() ? id : in.cravedName().strip();
            add(out, open, cooling, weights, PromiseCategory.GIVE_ITEM, PromiseCondition.parse("item", id).orElse(null), label, false);
        }
        // 3. at most one remembered site at least 32 blocks away (sites arrive in priority order: most visits first)
        if (in.sites() != null) {
            for (Site site : in.sites()) {
                if (site == null || site.distanceToMaid() < 32 || site.key() == null) continue;
                PromiseCondition cond = PromiseCondition.parse("place", site.key()).orElse(null);
                if (cond == null) continue;
                if (add(out, open, cooling, weights, PromiseCategory.GO_PLACE, cond, site.label() == null ? "" : site.label(), false)) break;
            }
        }
        // 4. the next time of day
        long t = Math.floorMod(in.dayTime(), 24000L);
        String upcoming = t < 11500 ? "dusk" : t < 13500 ? "night" : "dawn";
        add(out, open, cooling, weights, PromiseCategory.DO_TOGETHER, PromiseCondition.parse("time", upcoming).orElse(null), "", false);
        // 5. rain, only while it is clear now (ordinary future promise)
        if ("clear".equals(in.weatherNow())) {
            add(out, open, cooling, weights, PromiseCategory.DO_TOGETHER, PromiseCondition.parse("weather", "rain").orElse(null), "", false);
        }
        // 6. right-now offers: rain/snow just started, or dusk/dawn is at the door (triple weight, sorted first)
        if (in.rainStarted()) {
            add(out, open, cooling, weights, PromiseCategory.DO_TOGETHER, PromiseCondition.parse("weather", "rain").orElse(null), "现在一起看雨", true);
        }
        if (in.snowStarted()) {
            add(out, open, cooling, weights, PromiseCategory.DO_TOGETHER, PromiseCondition.parse("weather", "snow").orElse(null), "现在一起看雪", true);
        }
        if (t >= 11500 && t <= 12500) {
            add(out, open, cooling, weights, PromiseCategory.DO_TOGETHER, PromiseCondition.parse("time", "dusk").orElse(null), "", true);
        }
        if (t >= 22000 && t <= 23000) {
            add(out, open, cooling, weights, PromiseCategory.DO_TOGETHER, PromiseCondition.parse("time", "dawn").orElse(null), "", true);
        }
        out.sort(Comparator.comparing(Candidate::now).reversed().thenComparing(Comparator.comparingInt(Candidate::weight).reversed()));
        return out.size() > 4 ? List.copyOf(out.subList(0, 4)) : List.copyOf(out);
    }

    private static boolean add(List<Candidate> out, List<Promise> open, Predicate<PromiseCategory> cooling,
                               ToIntFunction<PromiseCategory> weights, PromiseCategory category,
                               PromiseCondition condition, String label, boolean now) {
        if (condition == null || !categoryFits(category, condition) || category == PromiseCategory.WAIT_RETURN) return false;
        if (cooling.test(category)) return false;
        for (Promise p : open) {
            if (p != null && p.category() == category && condition.equals(p.condition())) return false;
        }
        int base = Math.max(1, weights.applyAsInt(category));
        int weight = now ? base * 3 : base;
        for (int i = 0; i < out.size(); i++) {
            Candidate existing = out.get(i);
            if (existing.category() != category || !condition.equals(existing.condition())) continue;
            if (now && !existing.now()) {
                out.set(i, new Candidate(category, condition, label, weight, true));
                return true;
            }
            return false;
        }
        out.add(new Candidate(category, condition, label, weight, now));
        return true;
    }

    private static boolean categoryFits(PromiseCategory category, PromiseCondition condition) {
        return condition.fits(category);
    }
}
