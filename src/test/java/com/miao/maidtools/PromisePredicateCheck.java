package com.miao.maidtools;

import com.miao.maidtools.promise.Promise;
import com.miao.maidtools.promise.PromiseCategory;
import com.miao.maidtools.promise.PromiseCondition;
import com.miao.maidtools.promise.PromiseParty;
import com.miao.maidtools.promise.PromisePredicates;
import com.miao.maidtools.promise.PromiseState;
import com.miao.maidtools.promise.PromiseWorld;

public class PromisePredicateCheck {
    private static int checks = 0;

    private static void ok(boolean condition, String what) {
        checks++;
        if (!condition) throw new AssertionError(what);
    }

    private static PromiseCondition cond(String type, String value) {
        return PromiseCondition.parse(type, value).orElseThrow();
    }

    private static Promise promise(PromiseCategory c, PromiseCondition cond, int progress) {
        return new Promise(1, PromiseParty.OWNER, c, cond, 0, 0, 24000, PromiseState.ACTIVE, 0, progress);
    }

    private static PromiseWorld world(String weather, String time, boolean together, double distance, String siteKey) {
        return new PromiseWorld(weather, time, together, distance, siteKey);
    }

    public static void main(String[] args) {
        // ---- timeOf boundaries ----
        ok(PromisePredicates.timeOf(0).equals("dawn") && PromisePredicates.timeOf(999).equals("dawn"), "dawn early");
        ok(PromisePredicates.timeOf(1000).equals("day") && PromisePredicates.timeOf(11499).equals("day"), "day range");
        ok(PromisePredicates.timeOf(11500).equals("dusk") && PromisePredicates.timeOf(13499).equals("dusk"), "dusk range");
        ok(PromisePredicates.timeOf(13500).equals("night") && PromisePredicates.timeOf(22499).equals("night"), "night range");
        ok(PromisePredicates.timeOf(22500).equals("dawn") && PromisePredicates.timeOf(23999).equals("dawn"), "dawn late");
        ok(PromisePredicates.timeOf(24000).equals("dawn") && PromisePredicates.timeOf(24000 + 11500).equals("dusk"), "day wraps every 24000");
        ok(PromisePredicates.timeOf(-1).equals("dawn") && PromisePredicates.timeOf(-24000 + 5000).equals("day") && PromisePredicates.timeOf(-100).equals("dawn"), "negative dayTime wraps");
        ok(PromisePredicates.timeOf(24000L * 100000 + 12000).equals("dusk"), "large dayTime");

        // ---- holds ----
        var rain = cond("weather", "rain");
        var dawn = cond("time", "dawn");
        var place = cond("place", "2030646");
        var item = cond("item", "minecraft:apple");
        var ret = cond("return", "-");
        var clearDay = world("clear", "day", true, 3, "");
        ok(PromisePredicates.holds(rain, world("rain", "night", false, 99, "")), "weather matches regardless of company");
        ok(!PromisePredicates.holds(rain, clearDay) && !PromisePredicates.holds(cond("weather", "snow"), world("rain", "day", true, 1, "")), "weather mismatch");
        ok(PromisePredicates.holds(dawn, world("clear", "dawn", false, 50, "")), "time matches");
        ok(!PromisePredicates.holds(dawn, clearDay), "time mismatch");
        ok(PromisePredicates.holds(place, world("clear", "day", true, 2, "2030646")), "place matches siteKey");
        ok(!PromisePredicates.holds(place, world("clear", "day", true, 2, "42")) && !PromisePredicates.holds(place, clearDay) && !PromisePredicates.holds(place, world("clear", "day", true, 2, null)), "place mismatch or empty/null siteKey");
        ok(!PromisePredicates.holds(item, world("clear", "day", true, 1, "x")) && !PromisePredicates.holds(ret, clearDay), "item/return are event-driven, never snapshot-true");
        ok(!PromisePredicates.holds(rain, null) && !PromisePredicates.holds(null, clearDay) && !PromisePredicates.holds(null, null), "null safe");
        ok(!PromisePredicates.holds(new PromiseCondition(null, "rain"), clearDay) && !PromisePredicates.holds(cond("weather", "rain"), new PromiseWorld(null, "day", true, 1, "")), "null fields safe");

        // ---- delta: DO_TOGETHER ----
        var together = promise(PromiseCategory.DO_TOGETHER, rain, 0);
        ok(PromisePredicates.delta(together, world("rain", "night", true, 4, ""), 20) == 20, "DO_TOGETHER accumulates interval while together");
        ok(PromisePredicates.delta(together, world("rain", "night", false, 12, ""), 20) == 0, "DO_TOGETHER paused when apart");
        ok(PromisePredicates.delta(together, world("clear", "night", true, 4, ""), 20) == 0, "DO_TOGETHER paused when condition false");
        ok(PromisePredicates.delta(promise(PromiseCategory.DO_TOGETHER, cond("time", "night"), 600), world("clear", "night", true, 1, ""), 20) == 20, "time-based DO_TOGETHER works and ignores current progress");
        ok(PromisePredicates.delta(together, world("rain", "night", true, 4, ""), 0) == 0 && PromisePredicates.delta(together, world("rain", "night", true, 4, ""), -5) == 0, "non-positive interval adds nothing");

        // ---- delta: GO_PLACE ----
        var go = promise(PromiseCategory.GO_PLACE, place, 0);
        ok(PromisePredicates.delta(go, world("clear", "day", true, 2, "2030646"), 20) == 1, "GO_PLACE adds 1 when both at the site");
        ok(PromisePredicates.delta(go, world("clear", "day", true, 2, "42"), 20) == 0 && PromisePredicates.delta(go, world("clear", "day", true, 2, ""), 20) == 0, "GO_PLACE zero elsewhere");

        // ---- delta: WAIT_RETURN two phases ----
        var wait = promise(PromiseCategory.WAIT_RETURN, ret, 0);
        ok(PromisePredicates.delta(wait, world("clear", "day", false, 63.9, ""), 20) == 0, "WAIT_RETURN needs 64+ blocks to mark leaving");
        ok(PromisePredicates.delta(wait, world("clear", "day", false, 64, ""), 20) == 1, "WAIT_RETURN marks leaving at exactly 64");
        ok(PromisePredicates.delta(wait, world("clear", "day", false, Double.POSITIVE_INFINITY, ""), 20) == 1, "offline owner counts as leaving");
        var waitLeft = promise(PromiseCategory.WAIT_RETURN, ret, 1);
        ok(PromisePredicates.delta(waitLeft, world("clear", "day", true, 8, ""), 20) == 1, "WAIT_RETURN return at 8 blocks");
        ok(PromisePredicates.delta(waitLeft, world("clear", "day", false, 8.1, ""), 20) == 0, "WAIT_RETURN not returned past 8 blocks");
        ok(PromisePredicates.delta(waitLeft, world("clear", "day", false, 64, ""), 20) == 0, "WAIT_RETURN already-left stays zero while still away");
        ok(PromisePredicates.delta(waitLeft, world("clear", "day", false, Double.POSITIVE_INFINITY, ""), 20) == 0, "offline after leaving adds nothing");
        ok(PromisePredicates.delta(promise(PromiseCategory.WAIT_RETURN, ret, 2), world("clear", "day", true, 2, ""), 20) == 0, "WAIT_RETURN complete adds nothing");
        ok(PromisePredicates.delta(wait, world("clear", "day", false, Double.NaN, ""), 20) == 0, "NaN distance safe");

        // ---- delta: GIVE_ITEM and null safety ----
        ok(PromisePredicates.delta(promise(PromiseCategory.GIVE_ITEM, item, 0), world("clear", "day", true, 1, ""), 20) == 0, "GIVE_ITEM never moves by snapshot");
        ok(PromisePredicates.delta(null, clearDay, 20) == 0 && PromisePredicates.delta(together, null, 20) == 0, "delta null safe");

        System.out.println("PromisePredicates: " + checks + " assertions passed; timeOf boundaries/wrap, holds for all condition types and nulls, delta for four categories incl. WAIT_RETURN two phases");
    }
}
