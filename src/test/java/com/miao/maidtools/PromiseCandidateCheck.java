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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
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
        ok(timeCandidate(11500).equals("night") && timeCandidate(13499).equals("night"), "11500..13499 offers night");
        ok(timeCandidate(13500).equals("dawn") && timeCandidate(22499).equals("dawn"), "13500..22499 offers dawn");
        ok(timeCandidate(22500).equals("dawn") && timeCandidate(23999).equals("dawn") && timeCandidate(-1).equals("dawn"), "dayTime >= 22500 (and wrapped -1) falls into the else branch: dawn");
        ok(timeCandidate(24000L * 70 + 12000).equals("night") && timeCandidate(-24000L * 3 + 5000).equals("dusk"), "large and negative dayTime are wrapped");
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

        System.out.printf("PromiseCandidates: %d assertions passed; source order, site distance/at most one, time/weather candidates, wish, cooling/open exclusions, weights, null safety, dailyOffset, expiry-not-decline; 2000 builds avg %.4f ms%n", checks, perMs);
    }
}
