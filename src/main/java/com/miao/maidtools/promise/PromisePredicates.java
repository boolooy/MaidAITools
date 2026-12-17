package com.miao.maidtools.promise;

/**
 * Pure fulfilment predicates shared by the promise loop and, later, director storylet conditions.
 * They only look at the condition and the snapshot; state, activeFrom and thresholds stay in PromiseBook.
 */
public final class PromisePredicates {
    private PromisePredicates() {}

    /** Maps dayTime to dawn/day/dusk/night; negative or huge values are wrapped into a 24000 tick day. */
    public static String timeOf(long dayTime) {
        long t = Math.floorMod(dayTime, 24000L);
        if (t < 1000 || t >= 22500) return "dawn";
        if (t < 11500) return "day";
        if (t < 13500) return "dusk";
        return "night";
    }

    public static boolean holds(PromiseCondition c, PromiseWorld w) {
        if (c == null || c.type() == null || c.value() == null) return false;
        return switch (c.type()) {
            case "weather" -> w != null && c.value().equals(w.weather());
            case "time" -> w != null && c.value().equals(w.timeOfDay());
            case "place" -> w != null && w.siteKey() != null && !w.siteKey().isEmpty() && c.value().equals(w.siteKey());
            default -> false; // item and return are driven by events, never by the snapshot
        };
    }

    /** Progress this interval would add for the promise's condition. Zero means "do not call addProgress". */
    public static int delta(Promise p, PromiseWorld w, int intervalTicks) {
        if (p == null || w == null || p.category() == null || intervalTicks <= 0) return 0;
        return switch (p.category()) {
            case DO_TOGETHER -> holds(p.condition(), w) && w.together() ? intervalTicks : 0;
            case GO_PLACE -> holds(p.condition(), w) ? 1 : 0;
            case WAIT_RETURN -> {
                double d = w.ownerDistance();
                if (p.progressTicks() == 0) yield d >= 64 ? 1 : 0; // owner has left
                if (p.progressTicks() == 1) yield d <= 8 ? 1 : 0;  // owner came back
                yield 0;
            }
            case GIVE_ITEM -> 0; // driven by the gift event
        };
    }
}
