package com.miao.maidtools;

import com.miao.maidtools.promise.Promise;
import com.miao.maidtools.promise.PromiseBook;
import com.miao.maidtools.promise.PromiseCandidates;
import com.miao.maidtools.promise.PromiseCandidates.Candidate;
import com.miao.maidtools.promise.PromiseCandidates.Site;
import com.miao.maidtools.promise.PromiseCategory;
import com.miao.maidtools.promise.PromiseCondition;
import com.miao.maidtools.promise.PromiseMemo;
import com.miao.maidtools.promise.PromiseParty;
import com.miao.maidtools.promise.PromiseState;
import com.miao.maidtools.promise.PromiseText;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import net.minecraft.nbt.CompoundTag;

public class PromiseCandidateCheck {
    private static int checks = 0;

    private static void ok(boolean condition, String what) {
        checks++;
        if (!condition) throw new AssertionError(what);
    }

    private static PromiseCondition cond(String type, String value) {
        return PromiseCondition.parse(type, value).orElseThrow();
    }

    private static Promise open(PromiseCategory category, PromiseCondition condition, PromiseState state) {
        return new Promise(1, PromiseParty.OWNER, category, condition, 0, 0, 24000, state, 0, 0);
    }

    private static PromiseCandidates.Input input(String weather, long dayTime, String wishId, String wishName, List<Site> sites,
                                                 List<Promise> open, Set<PromiseCategory> cooling, Map<PromiseCategory, Integer> weights) {
        return new PromiseCandidates.Input(weather, null, dayTime, Optional.ofNullable(wishId), wishName, sites, open,
                cooling == null ? c -> false : cooling::contains,
                weights == null ? c -> 1 : c -> weights.getOrDefault(c, 1));
    }

    private static PromiseCandidates.Input fullInput(String weather, long dayTime, String wishId, String wishName, List<Site> sites,
                                                     List<Promise> open, Set<PromiseCategory> cooling, Map<PromiseCategory, Integer> weights,
                                                     boolean rainStarted, boolean snowStarted, String cravedId, String cravedName) {
        return new PromiseCandidates.Input(weather, null, dayTime, Optional.ofNullable(wishId), wishName, sites, open,
                cooling == null ? c -> false : cooling::contains,
                weights == null ? c -> 1 : c -> weights.getOrDefault(c, 1),
                rainStarted, snowStarted, Optional.ofNullable(cravedId), cravedName);
    }

    private static String timeCandidate(long dayTime) {
        for (Candidate c : PromiseCandidates.build(input("rain", dayTime, null, null, null, null, null, null))) {
            if (c.category() == PromiseCategory.DO_TOGETHER) return c.condition().value();
        }
        return "none";
    }

    private static boolean has(List<Candidate> list, PromiseCategory category, PromiseCondition condition) {
        for (Candidate c : list) if (c.category() == category && c.condition().equals(condition)) return true;
        return false;
    }

    public static void main(String[] args) {
        var apple = cond("item", "minecraft:apple");
        var placeA = cond("place", "100");
        var placeB = cond("place", "200");
        var dusk = cond("time", "dusk");

        // ---- 1. order and sources: wish, far site, time, rain ----
        var sites = List.of(new Site("100", "东北方约60格、去过3次、上次在2天前的地方", 40.0),
                new Site("200", "南方约100格、去过1次、上次在1天前的地方", 10.0));
        var all = PromiseCandidates.build(input("clear", 5000, "minecraft:apple", "苹果", sites, null, null, null));
        ok(all.size() == 4, "all four sources give four candidates");
        ok(all.get(0).equals(new Candidate(PromiseCategory.GIVE_ITEM, apple, "苹果", 1)), "1st is the wish item");
        ok(all.get(1).category() == PromiseCategory.GO_PLACE && all.get(1).condition().equals(placeA), "2nd is the far site (first site in priority order), skipping the near one");
        ok(all.get(1).label().equals("东北方约60格、去过3次、上次在2天前的地方") && all.get(1).weight() == 1, "place candidate keeps its label and weight 1");
        ok(all.get(2).category() == PromiseCategory.DO_TOGETHER && all.get(2).condition().equals(dusk) && all.get(2).label().equals(""), "3rd is the upcoming time of day (dayTime 5000 -> dusk)");
        ok(all.get(3).category() == PromiseCategory.DO_TOGETHER && all.get(3).condition().equals(cond("weather", "rain")), "4th is rain while clear");
        boolean anyWait = false;
        for (Candidate c : all) if (c.category() == PromiseCategory.WAIT_RETURN) anyWait = true;
        ok(!anyWait, "WAIT_RETURN is never a candidate");

        // ---- 2. site distance boundary and at most one place ----
        var nearOnly = PromiseCandidates.build(input("rain", 5000, null, null, List.of(new Site("100", "近的", 31.99)), null, null, null));
        ok(!has(nearOnly, PromiseCategory.GO_PLACE, placeA), "site closer than 32 blocks is not offered");
        ok(nearOnly.size() == 1 && nearOnly.get(0).condition().equals(dusk), "only the time candidate remains without a far site");
        var exact = PromiseCandidates.build(input("rain", 5000, null, null, List.of(new Site("100", "正好32格", 32.0)), null, null, null));
        ok(has(exact, PromiseCategory.GO_PLACE, placeA), "site at exactly 32 blocks is offered");
        var twoFar = PromiseCandidates.build(input("rain", 5000, null, null,
                List.of(new Site("100", "第一", 35.0), new Site("200", "第二", 90.0)), null, null, null));
        long placeCount = twoFar.stream().filter(c -> c.category() == PromiseCategory.GO_PLACE).count();
        ok(placeCount == 1 && has(twoFar, PromiseCategory.GO_PLACE, placeA) && !has(twoFar, PromiseCategory.GO_PLACE, placeB), "at most one site candidate, the higher-priority one");

        // ---- 3. time transitions ----
        ok(timeCandidate(0).equals("dusk") && timeCandidate(1000).equals("dusk") && timeCandidate(11499).equals("dusk"), "dayTime before 11500 offers dusk");
        ok(timeCandidate(11500).equals("dusk") && timeCandidate(12500).equals("dusk"), "11500..12500 puts the right-now dusk offer first");
        ok(timeCandidate(12501).equals("night") && timeCandidate(13000).equals("night") && timeCandidate(13499).equals("night"), "12501..13499 offers only night");
        ok(timeCandidate(13500).equals("dawn") && timeCandidate(22499).equals("dawn"), "13500..22499 offers dawn");
        ok(timeCandidate(22500).equals("dawn") && timeCandidate(23999).equals("dawn") && timeCandidate(-1).equals("dawn"), "dayTime >= 22500 (and wrapped -1) falls into the else branch: dawn");
        ok(timeCandidate(24000L * 70 + 12000).equals("dusk") && timeCandidate(-24000L * 3 + 5000).equals("dusk"), "large and negative dayTime are wrapped");
        ok(timeCandidate(6000).equals("dusk") && timeCandidate(13000).equals("night"), "night never proposes night again (only dawn)");

        // ---- 4. weather ----
        var rainNow = PromiseCandidates.build(input("rain", 5000, null, null, null, null, null, null));
        ok(rainNow.size() == 1 && !has(rainNow, PromiseCategory.DO_TOGETHER, cond("weather", "rain")), "raining now: no rain candidate");
        var snowNow = PromiseCandidates.build(input("snow", 5000, null, null, null, null, null, null));
        ok(!has(snowNow, PromiseCategory.DO_TOGETHER, cond("weather", "rain")), "snowing now: no rain candidate");
        var clearNow = PromiseCandidates.build(input("clear", 5000, null, null, null, null, null, null));
        ok(clearNow.size() == 2 && has(clearNow, PromiseCategory.DO_TOGETHER, cond("weather", "rain")) && has(clearNow, PromiseCategory.DO_TOGETHER, dusk), "clear now: time and rain candidates");
        var unknownWeather = PromiseCandidates.build(input(null, 5000, null, null, null, null, null, null));
        ok(unknownWeather.size() == 1 && unknownWeather.get(0).condition().equals(dusk), "unknown weather: only time candidate");

        // ---- 5. wish item ----
        var noWish = PromiseCandidates.build(input("rain", 5000, null, null, null, null, null, null));
        ok(noWish.stream().noneMatch(c -> c.category() == PromiseCategory.GIVE_ITEM), "no wish: no GIVE_ITEM candidate");
        ok(PromiseCandidates.build(input("rain", 5000, "  ", "苹果", null, null, null, null)).stream().noneMatch(c -> c.category() == PromiseCategory.GIVE_ITEM), "blank wish id: no candidate");
        var noWishName = PromiseCandidates.build(input("rain", 5000, "minecraft:apple", "", null, null, null, null));
        ok(noWishName.get(0).label().equals("minecraft:apple"), "blank wish name falls back to the item id");
        var nullName = PromiseCandidates.build(input("rain", 5000, "minecraft:apple", null, null, null, null, null));
        ok(nullName.get(0).label().equals("minecraft:apple"), "null wish name falls back to the item id");

        // ---- 6. cooling exclusion (declined category) ----
        var coolPlace = PromiseCandidates.build(input("clear", 5000, "minecraft:apple", "苹果", sites, null, Set.of(PromiseCategory.GO_PLACE), null));
        ok(coolPlace.size() == 3 && !has(coolPlace, PromiseCategory.GO_PLACE, placeA) && coolPlace.get(0).category() == PromiseCategory.GIVE_ITEM && has(coolPlace, PromiseCategory.DO_TOGETHER, dusk) && has(coolPlace, PromiseCategory.DO_TOGETHER, cond("weather", "rain")), "cooling GO_PLACE removes only the site candidate");
        var coolGift = PromiseCandidates.build(input("rain", 5000, "minecraft:apple", "苹果", sites, null, Set.of(PromiseCategory.GIVE_ITEM), null));
        ok(coolGift.size() == 2 && coolGift.get(0).category() == PromiseCategory.GO_PLACE && coolGift.get(1).condition().equals(dusk), "cooling GIVE_ITEM removes only the wish candidate");
        var coolBoth = PromiseCandidates.build(input("rain", 5000, "minecraft:apple", "苹果", null, null, Set.of(PromiseCategory.GIVE_ITEM, PromiseCategory.DO_TOGETHER), null));
        ok(coolBoth.isEmpty(), "cooling every generated category leaves no candidates");
        var coolWait = PromiseCandidates.build(input("rain", 5000, null, null, null, null, Set.of(PromiseCategory.WAIT_RETURN), null));
        ok(coolWait.size() == 1 && coolWait.get(0).category() == PromiseCategory.DO_TOGETHER, "cooling WAIT_RETURN changes nothing");

        // ---- 7. open promises with same category and condition are excluded ----
        var openApple = PromiseCandidates.build(input("rain", 5000, "minecraft:apple", "苹果", null, List.of(open(PromiseCategory.GIVE_ITEM, apple, PromiseState.ACTIVE)), null, null));
        ok(!has(openApple, PromiseCategory.GIVE_ITEM, apple) && openApple.size() == 1, "open GIVE_ITEM for the same item removes the wish candidate");
        var openOtherItem = PromiseCandidates.build(input("rain", 5000, "minecraft:apple", "苹果", null, List.of(open(PromiseCategory.GIVE_ITEM, cond("item", "minecraft:bread"), PromiseState.PROPOSED)), null, null));
        ok(has(openOtherItem, PromiseCategory.GIVE_ITEM, apple), "open promise for another item does not block the wish");
        var openRain = PromiseCandidates.build(input("clear", 5000, null, null, null, List.of(open(PromiseCategory.DO_TOGETHER, cond("weather", "rain"), PromiseState.ACTIVE)), null, null));
        ok(!has(openRain, PromiseCategory.DO_TOGETHER, cond("weather", "rain")) && has(openRain, PromiseCategory.DO_TOGETHER, dusk), "open DO_TOGETHER rain blocks only the rain candidate");
        var openDusk = PromiseCandidates.build(input("clear", 5000, null, null, null, List.of(open(PromiseCategory.DO_TOGETHER, dusk, PromiseState.PROPOSED)), null, null));
        ok(!has(openDusk, PromiseCategory.DO_TOGETHER, dusk) && has(openDusk, PromiseCategory.DO_TOGETHER, cond("weather", "rain")), "open DO_TOGETHER dusk blocks only the dusk candidate");
        var openPlaceB = PromiseCandidates.build(input("rain", 5000, null, null, List.of(new Site("100", "第一", 50.0)), List.of(open(PromiseCategory.GO_PLACE, placeB, PromiseState.ACTIVE)), null, null));
        ok(has(openPlaceB, PromiseCategory.GO_PLACE, placeA), "open promise for another site does not block this site");

        // ---- 8. weights: PROPOSE_AGAIN doubles a category, order is stable within equal weights ----
        var weightedPlace = PromiseCandidates.build(input("clear", 5000, "minecraft:apple", "苹果", sites, null, null, Map.of(PromiseCategory.GO_PLACE, 2)));
        ok(weightedPlace.size() == 4 && weightedPlace.get(0).category() == PromiseCategory.GO_PLACE && weightedPlace.get(0).weight() == 2, "weight 2 category moves to the front");
        ok(weightedPlace.get(1).category() == PromiseCategory.GIVE_ITEM && weightedPlace.get(2).condition().equals(dusk) && weightedPlace.get(3).condition().equals(cond("weather", "rain")), "equal weights keep source order after the boosted one");
        var weightedTogether = PromiseCandidates.build(input("clear", 5000, "minecraft:apple", "苹果", sites, null, null, Map.of(PromiseCategory.DO_TOGETHER, 2)));
        ok(weightedTogether.get(0).condition().equals(dusk) && weightedTogether.get(0).weight() == 2 && weightedTogether.get(1).condition().equals(cond("weather", "rain")) && weightedTogether.get(1).weight() == 2, "both DO_TOGETHER candidates boosted, dusk before rain");
        ok(weightedTogether.get(2).category() == PromiseCategory.GIVE_ITEM && weightedTogether.get(3).category() == PromiseCategory.GO_PLACE, "unboosted categories follow in source order");
        var zeroWeight = PromiseCandidates.build(input("rain", 5000, "minecraft:apple", "苹果", null, null, null, Map.of(PromiseCategory.GIVE_ITEM, 0)));
        ok(zeroWeight.get(0).category() == PromiseCategory.GIVE_ITEM && zeroWeight.get(0).weight() == 1, "non-positive weight is clamped to 1");
        ok(weightedTogether.size() <= 4, "never more than four candidates");

        // ---- 9. null safety ----
        ok(PromiseCandidates.build(null).isEmpty(), "null input gives an empty list");
        var bare = PromiseCandidates.build(new PromiseCandidates.Input(null, null, 5000, null, null, null, null, null, null));
        ok(bare.size() == 1 && bare.get(0).category() == PromiseCategory.DO_TOGETHER && bare.get(0).condition().equals(dusk) && bare.get(0).weight() == 1, "null fields are safe; time candidate uses weight 1");
        var nullSites = PromiseCandidates.build(new PromiseCandidates.Input("clear", "dusk", 5000, Optional.of("minecraft:apple"), null, List.of(new Site(null, "坏地点", 99.0)), null, c -> false, c -> 1));
        ok(nullSites.size() == 3 && !has(nullSites, PromiseCategory.GO_PLACE, placeA) && nullSites.get(0).label().equals("minecraft:apple"), "site with null key skipped; null wish name falls back to id");

        // ---- 10. dailyOffset: deterministic, inside 2000..18000, varies with day and maid ----
        boolean inRange = true;
        boolean deterministic = true;
        int first = PromiseCandidates.dailyOffset(UUID.fromString("cc79d3de-c77f-4aba-b4d0-d72f2fb17fab"), 72);
        for (int i = 0; i < 200; i++) {
            UUID id = new UUID(0x12345678L * (i + 1), 0x9abcdef0L + i * 7919L);
            for (long day = 70; day < 76; day++) {
                int off = PromiseCandidates.dailyOffset(id, day);
                if (off < 2000 || off > 18000) inRange = false;
                if (off != PromiseCandidates.dailyOffset(id, day)) deterministic = false;
            }
        }
        ok(inRange, "dailyOffset always within 2000..18000");
        ok(deterministic, "dailyOffset is deterministic");
        ok(first >= 2000 && first <= 18000, "dailyOffset known maid in range");
        ok(first != PromiseCandidates.dailyOffset(UUID.fromString("cc79d3de-c77f-4aba-b4d0-d72f2fb17fab"), 73), "dailyOffset changes with the day");
        ok(PromiseCandidates.dailyOffset(null, 5) == 2000, "null maid gets the earliest offset");
        int distinct = 0;
        for (int i = 0; i < 50; i++) {
            UUID id = new UUID(i * 104729L, i * 1299709L + 17);
            if (PromiseCandidates.dailyOffset(id, 72) != first) distinct++;
        }
        ok(distinct > 45, "dailyOffset differs across maids so they do not all speak together");

        // ---- 11. edge 3: a timed-out proposal expires without any decline cooldown ----
        var book = new CompoundTag();
        var p = PromiseBook.propose(book, PromiseParty.MAID, PromiseCategory.DO_TOGETHER, cond("weather", "rain"), 3, 1000, false).orElseThrow();
        var expired = PromiseBook.expire(book, 1000 + 1201);
        ok(expired.size() == 1 && expired.get(0).state() == PromiseState.CANCELLED && p.by() == PromiseParty.MAID, "unanswered proposal turns CANCELLED on expiry");
        ok(!PromiseMemo.declineCooling(book, PromiseCategory.DO_TOGETHER, 2300), "expiry is not a decline: no cooldown");
        PromiseMemo.declined(book, PromiseCategory.DO_TOGETHER, 2300);
        ok(PromiseMemo.declineCooling(book, PromiseCategory.DO_TOGETHER, 2300), "explicit decline does open a cooldown");
        var afterDecline = PromiseCandidates.build(input("rain", 5000, null, null, null, null, Set.of(PromiseCategory.DO_TOGETHER), null));
        ok(afterDecline.isEmpty(), "declined category produces no further candidates that day");

        // ---- 12. weather tracker: rain/snow started window is 1200 ticks inclusive ----
        var track = PromiseCandidates.trackWeather(null, "rain", 1000);
        ok(track.weather().equals("rain") && track.changedAt() == 1000, "first weather observation starts the window");
        ok(PromiseCandidates.trackWeather(track, "rain", 2000) == track, "same weather keeps changedAt");
        ok(PromiseCandidates.weatherStarted(track, "rain", 2200, "rain"), "rain started at exactly 1200 ticks is still inside the window");
        ok(!PromiseCandidates.weatherStarted(track, "rain", 2201, "rain"), "rain started closes after 1200 ticks");
        ok(!PromiseCandidates.weatherStarted(track, "snow", 1500, "rain"), "target/current weather mismatch is false");
        var switched = PromiseCandidates.trackWeather(track, "snow", 3000);
        ok(switched.changedAt() == 3000 && switched.weather().equals("snow"), "weather change resets changedAt");
        ok(PromiseCandidates.weatherStarted(switched, "snow", 4200, "snow") && !PromiseCandidates.weatherStarted(switched, "snow", 4201, "snow"), "snow started window is 1200 ticks inclusive");
        ok(!PromiseCandidates.weatherStarted(null, "rain", 1000, "rain") && !PromiseCandidates.weatherStarted(track, null, 1000, "rain") && !PromiseCandidates.weatherStarted(track, "rain", 1000, null), "weatherStarted null safe");

        // ---- 13. right-now time windows: dusk 11500..12500, dawn 22000..23000 ----
        var nowDusk = PromiseCandidates.build(fullInput("rain", 11500, null, null, null, null, null, null, false, false, null, null));
        ok(nowDusk.size() == 2, "dusk window yields the right-now dusk plus the ordinary night candidate");
        ok(nowDusk.get(0).equals(new Candidate(PromiseCategory.DO_TOGETHER, cond("time", "dusk"), "", 3, true)), "dusk right-now candidate: now=true, weight x3, sorted first");
        ok(!nowDusk.get(1).now() && nowDusk.get(1).condition().equals(cond("time", "night")), "ordinary next-time candidate keeps now=false and weight 1");
        ok(PromiseText.candidateDescription(nowDusk.get(0).category(), nowDusk.get(0).condition(), nowDusk.get(0).label(), nowDusk.get(0).now()).equals("现在一起看日落（1天内）"), "right-now dusk description adds prefix 现在 and 1 day");
        ok(PromiseCandidates.build(fullInput("rain", 11499, null, null, null, null, null, null, false, false, null, null)).stream().noneMatch(Candidate::now), "11499 is outside the dusk window");
        ok(PromiseCandidates.build(fullInput("rain", 12500, null, null, null, null, null, null, false, false, null, null)).get(0).now(), "12500 is inside the dusk window");
        var pastDusk = PromiseCandidates.build(fullInput("rain", 12501, null, null, null, null, null, null, false, false, null, null));
        ok(pastDusk.size() == 1 && !pastDusk.get(0).now() && pastDusk.get(0).condition().equals(cond("time", "night")), "12501 is outside the dusk window");
        var nowDawn = PromiseCandidates.build(fullInput("rain", 22000, null, null, null, null, null, null, false, false, null, null));
        ok(nowDawn.size() == 1 && nowDawn.get(0).equals(new Candidate(PromiseCategory.DO_TOGETHER, cond("time", "dawn"), "", 3, true)), "22000 dawn right-now replaces the ordinary dawn candidate without duplicating it");
        ok(PromiseText.candidateDescription(nowDawn.get(0).category(), nowDawn.get(0).condition(), nowDawn.get(0).label(), nowDawn.get(0).now()).equals("现在一起看日出（1天内）"), "right-now dawn description adds prefix 现在 and 1 day");
        var beforeDawn = PromiseCandidates.build(fullInput("rain", 21999, null, null, null, null, null, null, false, false, null, null));
        ok(beforeDawn.get(0).condition().equals(cond("time", "dawn")) && !beforeDawn.get(0).now() && beforeDawn.get(0).weight() == 1, "21999 offers ordinary dawn only");
        ok(PromiseCandidates.build(fullInput("rain", 23000, null, null, null, null, null, null, false, false, null, null)).get(0).now(), "23000 is inside the dawn window");
        var pastDawn = PromiseCandidates.build(fullInput("rain", 23001, null, null, null, null, null, null, false, false, null, null));
        ok(pastDawn.get(0).condition().equals(cond("time", "dawn")) && !pastDawn.get(0).now(), "23001 is outside the dawn window");
        ok(PromiseCandidates.build(fullInput("rain", 24000L * 70 + 11500, null, null, null, null, null, null, false, false, null, null)).get(0).now()
                && PromiseCandidates.build(fullInput("rain", -24000L * 2 + 22000, null, null, null, null, null, null, false, false, null, null)).get(0).now(), "wrapped dayTime enters the now windows");
        var duskBoost = PromiseCandidates.build(fullInput("rain", 11500, null, null, null, null, null, Map.of(PromiseCategory.DO_TOGETHER, 2), false, false, null, null));
        ok(duskBoost.get(0).weight() == 6 && duskBoost.get(0).now(), "right-now weight triples the category weight");
        var duskBlocked = PromiseCandidates.build(fullInput("rain", 11500, null, null, null, List.of(open(PromiseCategory.DO_TOGETHER, cond("time", "dusk"), PromiseState.ACTIVE)), null, null, false, false, null, null));
        ok(!has(duskBlocked, PromiseCategory.DO_TOGETHER, cond("time", "dusk")) && has(duskBlocked, PromiseCategory.DO_TOGETHER, cond("time", "night")), "open dusk promise excludes the right-now dusk candidate");
        ok(PromiseCandidates.build(fullInput("rain", 11500, null, null, null, null, Set.of(PromiseCategory.DO_TOGETHER), null, false, false, null, null)).isEmpty(), "category cooling removes right-now candidates too");

        // ---- 14. right-now weather candidates ----
        var nowRain = PromiseCandidates.build(fullInput("rain", 5000, null, null, null, null, null, null, true, false, null, null));
        ok(nowRain.get(0).equals(new Candidate(PromiseCategory.DO_TOGETHER, cond("weather", "rain"), "现在一起看雨", 3, true)), "rain started gives the right-now rain candidate first");
        ok(PromiseText.candidateDescription(nowRain.get(0).category(), nowRain.get(0).condition(), nowRain.get(0).label(), nowRain.get(0).now()).equals("现在一起看雨（1天内）"), "right-now rain keeps its now label and 1-day suffix");
        ok(!nowRain.get(1).now() && nowRain.get(1).condition().equals(dusk), "ordinary dusk follows the right-now offer");
        var nowSnow = PromiseCandidates.build(fullInput("snow", 5000, null, null, null, null, null, null, false, true, null, null));
        ok(nowSnow.get(0).equals(new Candidate(PromiseCategory.DO_TOGETHER, cond("weather", "snow"), "现在一起看雪", 3, true)), "snow started gives the right-now snow candidate first");
        ok(PromiseText.candidateDescription(nowSnow.get(0).category(), nowSnow.get(0).condition(), nowSnow.get(0).label(), nowSnow.get(0).now()).equals("现在一起看雪（1天内）"), "right-now snow description");
        var rainBoost = PromiseCandidates.build(fullInput("rain", 5000, null, null, null, null, null, Map.of(PromiseCategory.DO_TOGETHER, 2), true, false, null, null));
        ok(rainBoost.get(0).weight() == 6 && rainBoost.get(0).now(), "right-now rain weight triples the category weight");
        var bothNow = PromiseCandidates.build(fullInput("rain", 11500, null, null, null, null, null, null, true, false, null, null));
        ok(bothNow.get(0).condition().equals(cond("weather", "rain")) && bothNow.get(1).condition().equals(cond("time", "dusk")) && bothNow.get(0).now() && bothNow.get(1).now(), "both right-now candidates keep now=true, source order on equal weight");
        var noStart = PromiseCandidates.build(fullInput("rain", 5000, null, null, null, null, null, null, false, false, null, null));
        ok(noStart.size() == 1 && noStart.get(0).condition().equals(dusk) && !noStart.get(0).now(), "no weather start gives no right-now offer");

        // ---- 15. priority: now first even below a heavier ordinary candidate; cap still four ----
        var priority = PromiseCandidates.build(fullInput("clear", 11500, "minecraft:apple", "苹果",
                List.of(new Site("100", "东北方约60格、去过3次、上次在2天前的地方", 50.0)), null, null,
                Map.of(PromiseCategory.GO_PLACE, 5), false, false, null, null));
        ok(priority.size() == 4, "priority build still capped at four candidates");
        ok(priority.get(0).condition().equals(cond("time", "dusk")) && priority.get(0).now() && priority.get(0).weight() == 3, "now candidate comes first although its weight 3 is below the site weight 5");
        ok(priority.get(1).category() == PromiseCategory.GO_PLACE && priority.get(1).weight() == 5 && !priority.get(1).now(), "heavier ordinary candidate follows the now candidate");
        ok(priority.get(2).category() == PromiseCategory.GIVE_ITEM && priority.get(3).condition().equals(cond("time", "night")) && !priority.get(3).now(), "remaining ordinary candidates follow by weight and source order");

        // ---- 16. craving candidate (pure picker with injected food predicate) ----
        Map<String, Integer> foods = new LinkedHashMap<>();
        foods.put("minecraft:low", 29);
        foods.put("minecraft:bread", 30);
        foods.put("minecraft:not_food", 90);
        foods.put("minecraft:apple", 50);
        Predicate<String> isFood = id -> id.equals("minecraft:apple") || id.equals("minecraft:bread") || id.equals("minecraft:low");
        ok(PromiseCandidates.pickCraving(foods, "", isFood).orElse("").equals("minecraft:apple"), "craving picks the highest-value food, ignoring the higher non-food");
        ok(PromiseCandidates.pickCraving(foods, "minecraft:apple", isFood).orElse("").equals("minecraft:bread"), "wish item is excluded; value 30 is inclusive; value 29 is excluded");
        ok(PromiseCandidates.pickCraving(foods, "minecraft:apple", id -> id.equals("minecraft:low")).isEmpty(), "below threshold 30 or non-food gives empty");
        ok(PromiseCandidates.pickCraving(null, "", isFood).isEmpty() && PromiseCandidates.pickCraving(Map.of(), "", isFood).isEmpty() && PromiseCandidates.pickCraving(foods, "", null).isEmpty(), "pickCraving null safe");
        Map<String, Integer> tie = new HashMap<>();
        tie.put("minecraft:bread", 40);
        tie.put("minecraft:apple", 40);
        ok(PromiseCandidates.pickCraving(tie, "", id -> true).orElse("").equals("minecraft:apple"), "equal food values break ties by item id");
        var crave = PromiseCandidates.build(fullInput("rain", 5000, "minecraft:apple", "苹果", null, null, null, null, false, false, "minecraft:bread", "面包"));
        ok(crave.size() == 3, "wish + craving + time give three candidates");
        ok(crave.get(0).equals(new Candidate(PromiseCategory.GIVE_ITEM, apple, "苹果", 1, false)), "wish candidate stays first");
        ok(crave.get(1).equals(new Candidate(PromiseCategory.GIVE_ITEM, cond("item", "minecraft:bread"), "面包", 1, false)), "craving candidate follows the wish with its own item and label");
        var craveWeighted = PromiseCandidates.build(fullInput("rain", 5000, "minecraft:apple", "苹果", null, null, null, Map.of(PromiseCategory.GIVE_ITEM, 2), false, false, "minecraft:bread", "面包"));
        ok(craveWeighted.get(0).weight() == 2 && craveWeighted.get(1).weight() == 2 && craveWeighted.get(0).category() == PromiseCategory.GIVE_ITEM && craveWeighted.get(1).category() == PromiseCategory.GIVE_ITEM, "craving uses the same category weight as the wish");
        var craveSame = PromiseCandidates.build(fullInput("rain", 5000, "minecraft:apple", "苹果", null, null, null, null, false, false, "minecraft:apple", "苹果"));
        ok(craveSame.size() == 2 && craveSame.stream().filter(c -> c.category() == PromiseCategory.GIVE_ITEM).count() == 1, "craving identical to the wish is not duplicated");
        var craveBlank = PromiseCandidates.build(fullInput("rain", 5000, "minecraft:apple", "苹果", null, null, null, null, false, false, "", "面包"));
        ok(craveBlank.size() == 2, "blank craving id adds nothing");
        var craveFallback = PromiseCandidates.build(fullInput("rain", 5000, "minecraft:apple", "苹果", null, null, null, null, false, false, "minecraft:bread", null));
        ok(craveFallback.get(1).label().equals("minecraft:bread"), "blank craving name falls back to item id");
        var craveCool = PromiseCandidates.build(fullInput("rain", 5000, "minecraft:apple", "苹果", null, null, Set.of(PromiseCategory.GIVE_ITEM), null, false, false, "minecraft:bread", "面包"));
        ok(craveCool.size() == 1 && craveCool.get(0).category() == PromiseCategory.DO_TOGETHER, "cooling GIVE_ITEM removes wish and craving together");
        var craveOpenWish = PromiseCandidates.build(fullInput("rain", 5000, "minecraft:apple", "苹果", null,
                List.of(open(PromiseCategory.GIVE_ITEM, apple, PromiseState.ACTIVE)), null, null, false, false, "minecraft:bread", "面包"));
        ok(!has(craveOpenWish, PromiseCategory.GIVE_ITEM, apple) && has(craveOpenWish, PromiseCategory.GIVE_ITEM, cond("item", "minecraft:bread")) && !craveOpenWish.get(0).now(), "open wish blocks only the wish; craving remains");
        ok(crave.stream().noneMatch(Candidate::now) && nowRain.get(0).now() && !crave.get(1).now(), "now flag distinguishes right-now from ordinary candidates");

        // ---- numbers written in candidate lines are allowed for the model's invite ----
        var written = PromiseCandidates.numbersIn(List.of("主人带一份苹果给我（3天内）", "一起去东北方约120格、去过3次、上次在5天前的地方（3天内）"));
        ok(written.equals(Set.of(3L, 120L, 5L)), "numbersIn collects distinct digit runs including the 3-day deadline: " + written);
        ok(PromiseCandidates.numbersIn(List.of()).isEmpty() && PromiseCandidates.numbersIn(null).isEmpty() && PromiseCandidates.numbersIn(java.util.Arrays.asList("无数字", null)).isEmpty(), "numbersIn null/empty safe");
        ok(PromiseCandidates.numbersIn(List.of("编号1234567890123456789超长，短号42")).equals(Set.of(42L)), "numbersIn skips runs over 18 digits");
        ok(PromiseCandidates.numbersIn(List.of("一起看日落", "主人带一份苹果给我")).isEmpty(), "lines without digits yield no numbers");

        // ---- performance: 2000 builds stay under 0.05 ms each ----
        var perfIn = input("clear", 5000, "minecraft:apple", "苹果", sites, null, null, Map.of(PromiseCategory.GO_PLACE, 2));
        int sink = 0;
        for (int i = 0; i < 500; i++) sink += PromiseCandidates.build(perfIn).size();
        long start = System.nanoTime();
        for (int i = 0; i < 2000; i++) sink += PromiseCandidates.build(perfIn).size();
        double perMs = (System.nanoTime() - start) / 1_000_000.0 / 2000.0;
        ok(sink > 0 && perMs <= 0.05, "PromiseCandidates.build within 0.05 ms, was " + perMs + " ms");

        System.out.printf("PromiseCandidates: %d assertions passed; source order, site distance/at most one, time/weather candidates, wish, craving, weather-start window, right-now windows/priority, cooling/open exclusions, weights, null safety, dailyOffset, expiry-not-decline; 2000 builds avg %.4f ms%n", checks, perMs);
    }
}
