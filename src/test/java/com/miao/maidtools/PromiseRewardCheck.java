package com.miao.maidtools;

import com.miao.maidtools.promise.PromiseCategory;
import com.miao.maidtools.promise.PromiseCondition;
import com.miao.maidtools.promise.PromiseMemo;
import com.miao.maidtools.promise.PromiseRewards;
import com.miao.maidtools.promise.PromiseRewards.Reward;
import java.util.List;
import net.minecraft.nbt.CompoundTag;

public class PromiseRewardCheck {
    private static int checks = 0;

    private static void ok(boolean condition, String what) {
        checks++;
        if (!condition) throw new AssertionError(what);
    }

    private static PromiseCondition cond(String type, String value) {
        return PromiseCondition.parse(type, value).orElseThrow();
    }

    private static Reward gift(PromiseCategory c, PromiseCondition cond, String given, long seed) {
        return PromiseRewards.forKept(c, cond, given, 0, true, 1, seed);
    }

    private static void expectGift(PromiseCategory c, PromiseCondition cond, String given, long seed, String item, int count) {
        Reward r = gift(c, cond, given, seed);
        ok(r.itemId().equals(item) && r.count() == count,
                c + "/" + (cond == null ? "-" : cond.value()) + " seed=" + seed + " expected " + item + " x" + count
                        + " got " + r.itemId() + " x" + r.count());
    }

    public static void main(String[] args) {
        // ---- xp per category ----
        ok(gift(PromiseCategory.DO_TOGETHER, cond("time", "dawn"), "", 0).xp() == 10, "DO_TOGETHER xp 10");
        ok(gift(PromiseCategory.GO_PLACE, cond("place", "1"), "", 0).xp() == 15, "GO_PLACE xp 15");
        ok(gift(PromiseCategory.WAIT_RETURN, cond("return", "-"), "", 0).xp() == 8, "WAIT_RETURN xp 8");
        ok(gift(PromiseCategory.GIVE_ITEM, cond("item", "minecraft:apple"), "minecraft:apple", 0).xp() == 5, "GIVE_ITEM xp 5");
        ok(PromiseRewards.forKept(null, null, null, 0, true, 1, 0).xp() == 0, "null category xp 0");

        // ---- return gift table: seed selects each entry deterministically ----
        expectGift(PromiseCategory.DO_TOGETHER, cond("time", "dawn"), "", 0, "minecraft:sunflower", 1);
        expectGift(PromiseCategory.DO_TOGETHER, cond("time", "dawn"), "", 1, "minecraft:dandelion", 1);
        expectGift(PromiseCategory.DO_TOGETHER, cond("time", "dusk"), "", 0, "minecraft:red_tulip", 1);
        expectGift(PromiseCategory.DO_TOGETHER, cond("time", "dusk"), "", 1, "minecraft:sweet_berries", 3);
        expectGift(PromiseCategory.DO_TOGETHER, cond("time", "night"), "", 0, "minecraft:glow_berries", 3);
        expectGift(PromiseCategory.DO_TOGETHER, cond("time", "night"), "", 1, "minecraft:glowstone_dust", 2);
        expectGift(PromiseCategory.DO_TOGETHER, cond("weather", "rain"), "", 0, "minecraft:lily_pad", 1);
        expectGift(PromiseCategory.DO_TOGETHER, cond("weather", "rain"), "", 1, "minecraft:kelp", 2);
        expectGift(PromiseCategory.DO_TOGETHER, cond("weather", "snow"), "", 0, "minecraft:snowball", 4);
        expectGift(PromiseCategory.DO_TOGETHER, cond("weather", "snow"), "", 1, "minecraft:blue_orchid", 1);
        expectGift(PromiseCategory.DO_TOGETHER, cond("weather", "clear"), "", 0, "minecraft:dandelion", 1);
        expectGift(PromiseCategory.DO_TOGETHER, cond("weather", "clear"), "", 1, "minecraft:oxeye_daisy", 1);
        expectGift(PromiseCategory.GO_PLACE, cond("place", "1"), "", 0, "minecraft:bread", 2);
        expectGift(PromiseCategory.GO_PLACE, cond("place", "1"), "", 1, "minecraft:cookie", 3);
        expectGift(PromiseCategory.WAIT_RETURN, cond("return", "-"), "", 0, "minecraft:cookie", 3);
        expectGift(PromiseCategory.WAIT_RETURN, cond("return", "-"), "", 1, "minecraft:baked_potato", 2);
        expectGift(PromiseCategory.GIVE_ITEM, cond("item", "minecraft:apple"), "minecraft:apple", 0, "minecraft:cookie", 2);
        expectGift(PromiseCategory.GIVE_ITEM, cond("item", "minecraft:apple"), "minecraft:apple", 1, "minecraft:poppy", 1);

        // ---- GIVE_ITEM flower: same flower back ----
        for (String flower : new String[]{"minecraft:poppy", "minecraft:dandelion", "minecraft:blue_orchid",
                "minecraft:red_tulip", "minecraft:oxeye_daisy", "minecraft:sunflower"}) {
            expectGift(PromiseCategory.GIVE_ITEM, cond("item", flower), flower, 0, flower, 1);
            expectGift(PromiseCategory.GIVE_ITEM, cond("item", flower), flower, 7, flower, 1);
        }
        expectGift(PromiseCategory.GIVE_ITEM, cond("item", "minecraft:apple"), null, 0, "minecraft:cookie", 2);

        // ---- deterministic seed (including negative and large seeds) ----
        Reward a = gift(PromiseCategory.DO_TOGETHER, cond("weather", "rain"), "", 123456789L);
        Reward b = gift(PromiseCategory.DO_TOGETHER, cond("weather", "rain"), "", 123456789L);
        ok(a.equals(b), "same seed gives identical reward");
        ok(gift(PromiseCategory.DO_TOGETHER, cond("weather", "rain"), "", 0)
                .equals(gift(PromiseCategory.DO_TOGETHER, cond("weather", "rain"), "", 2)), "seed modulo table size is stable");
        expectGift(PromiseCategory.DO_TOGETHER, cond("weather", "rain"), "", -1, "minecraft:kelp", 2);
        expectGift(PromiseCategory.DO_TOGETHER, cond("time", "dawn"), "", Long.MAX_VALUE, "minecraft:dandelion", 1);

        // ---- blacklist ----
        for (String id : new String[]{"minecraft:diamond", "minecraft:diamond_block", "minecraft:netherite_ingot",
                "minecraft:netherite_block", "minecraft:netherite_scrap", "minecraft:ancient_debris",
                "minecraft:netherite_sword", "minecraft:enchanted_golden_apple", "minecraft:golden_apple",
                "minecraft:emerald", "minecraft:emerald_block", "minecraft:gold_block", "minecraft:elytra",
                "minecraft:totem_of_undying", "minecraft:beacon", "diamond"}) {
            ok(PromiseRewards.precious(id), "precious blacklist contains " + id);
        }
        for (String id : new String[]{"minecraft:cookie", "minecraft:sunflower", "minecraft:bread", "minecraft:lily_pad",
                "minecraft:snowball", "minecraft:apple", "minecraft:stone", "", null}) {
            ok(!PromiseRewards.precious(id), "ordinary item is not precious: " + id);
        }
        Reward dangerous = new Reward("minecraft:diamond", 3, 10, true, true, "", false);
        Reward safe = PromiseRewards.sanitize(dangerous);
        ok(safe.itemId().equals("minecraft:cookie") && safe.count() == 3 && safe.xp() == 10
                && safe.ownerBuff() && safe.maidBuff(), "blacklisted reward is replaced with cookie");
        Reward alreadySafe = new Reward("minecraft:poppy", 1, 10, true, true, "", false);
        ok(PromiseRewards.sanitize(alreadySafe) == alreadySafe, "ordinary reward passes sanitize unchanged");
        ok(PromiseRewards.sanitize(null) == null, "null reward sanitizes safely");
        for (long seed = 0; seed < 40; seed++) {
            for (PromiseCategory c : PromiseCategory.values()) {
                Reward r = gift(c, cond("weather", "rain"), "minecraft:diamond", seed);
                if (seed < 2 || c == PromiseCategory.GIVE_ITEM) {
                    ok(!PromiseRewards.precious(r.itemId()), "every table reward avoids precious items: " + r.itemId());
                }
            }
        }

        // ---- daily gift cap ----
        ok(gift(PromiseCategory.GO_PLACE, cond("place", "1"), "", 0).count() > 0, "gift given with 0 gifts today");
        Reward second = PromiseRewards.forKept(PromiseCategory.GO_PLACE, cond("place", "1"), "", 1, true, 2, 0);
        ok(second.itemId().equals("minecraft:bread") && second.count() == 2, "gift given with 1 gift today");
        Reward third = PromiseRewards.forKept(PromiseCategory.GO_PLACE, cond("place", "1"), "", 2, true, 3, 0);
        ok(third.itemId().isEmpty() && third.count() == 0, "no gift at the third keep of a day");
        Reward later = PromiseRewards.forKept(PromiseCategory.GO_PLACE, cond("place", "1"), "", 3, true, 4, 0);
        ok(later.itemId().isEmpty() && later.count() == 0, "no gift above the daily cap");
        ok(third.xp() == 15 && second.xp() == 15, "xp is still granted when the gift cap is reached");

        // ---- warmth buff once per day ----
        Reward fresh = PromiseRewards.forKept(PromiseCategory.WAIT_RETURN, cond("return", "-"), "", 0, false, 1, 0);
        ok(fresh.ownerBuff() && fresh.maidBuff(), "first keep of the day grants both warmth buffs");
        Reward used = PromiseRewards.forKept(PromiseCategory.WAIT_RETURN, cond("return", "-"), "", 0, true, 2, 0);
        ok(!used.ownerBuff() && !used.maidBuff(), "later keep the same day has no warmth buff");
        Reward capped = PromiseRewards.forKept(PromiseCategory.GO_PLACE, cond("place", "1"), "", 5, false, 1, 0);
        ok(capped.ownerBuff() && capped.maidBuff() && capped.itemId().isEmpty(), "warmth is independent of the gift cap");
        Reward giftlessBuff = PromiseRewards.forKept(PromiseCategory.GO_PLACE, cond("place", "1"), "", 5, true, 1, 0);
        ok(!giftlessBuff.ownerBuff() && !giftlessBuff.maidBuff() && giftlessBuff.itemId().isEmpty(), "buff and gift flags independent");

        // ---- milestones: exactly 3, 7, 15 ----
        String[] milestones = {"", "说到做到的人", "约定的常客", "一辈子的约定"};
        for (int n = 0; n <= 20; n++) {
            Reward r = PromiseRewards.forKept(PromiseCategory.GO_PLACE, cond("place", "1"), "", 2, true, n, 0);
            boolean expected = n == 3 || n == 7 || n == 15;
            String title = n == 3 ? milestones[1] : n == 7 ? milestones[2] : n == 15 ? milestones[3] : "";
            ok(r.milestone() == expected, "milestone only at 3/7/15, n=" + n);
            ok(r.title().equals(title), "milestone title at n=" + n + " got " + r.title());
        }
        ok(PromiseRewards.forKept(PromiseCategory.GO_PLACE, cond("place", "1"), "", 2, true, 2, 0).milestone() == false, "2 -> 3 boundary before");
        ok(PromiseRewards.forKept(PromiseCategory.GO_PLACE, cond("place", "1"), "", 2, true, 3, 0).milestone(), "2 -> 3 triggers");
        ok(!PromiseRewards.forKept(PromiseCategory.GO_PLACE, cond("place", "1"), "", 2, true, 4, 0).milestone(), "3 -> 4 does not retrigger");
        ok(PromiseRewards.forKept(PromiseCategory.GO_PLACE, cond("place", "1"), "", 2, true, 7, 0).milestone(), "6 -> 7 triggers");
        ok(!PromiseRewards.forKept(PromiseCategory.GO_PLACE, cond("place", "1"), "", 2, true, 8, 0).milestone(), "7 -> 8 does not retrigger");
        ok(PromiseRewards.forKept(PromiseCategory.GO_PLACE, cond("place", "1"), "", 2, true, 15, 0).milestone(), "14 -> 15 triggers");
        ok(!PromiseRewards.forKept(PromiseCategory.GO_PLACE, cond("place", "1"), "", 2, true, 16, 0).milestone(), "15 -> 16 does not retrigger");

        // ---- titleFor / extraRitualActions ----
        ok(PromiseRewards.titleFor(-1).isEmpty() && PromiseRewards.titleFor(0).isEmpty() && PromiseRewards.titleFor(2).isEmpty(), "titleFor below 3 empty");
        ok(PromiseRewards.titleFor(3).equals("说到做到的人") && PromiseRewards.titleFor(6).equals("说到做到的人"), "titleFor 3..6");
        ok(PromiseRewards.titleFor(7).equals("约定的常客") && PromiseRewards.titleFor(14).equals("约定的常客"), "titleFor 7..14");
        ok(PromiseRewards.titleFor(15).equals("一辈子的约定") && PromiseRewards.titleFor(999).equals("一辈子的约定"), "titleFor 15+");
        for (int n = 0; n < 7; n++) ok(PromiseRewards.extraRitualActions(n).isEmpty(), "no extra ritual action below 7, n=" + n);
        ok(PromiseRewards.extraRitualActions(7).equals(List.of("CURTSY")), "CURTSY at 7");
        ok(PromiseRewards.extraRitualActions(15).equals(List.of("CURTSY")), "CURTSY stays at 15");
        ok(PromiseRewards.extraRitualActions(100).equals(List.of("CURTSY")), "CURTSY stays at 100");

        // ---- config off / offline: only keptTotal accumulates ----
        ok(!PromiseRewardGiver.shouldGrant(false, true, true), "disabled config does not grant rewards");
        ok(!PromiseRewardGiver.shouldGrant(true, false, true), "missing owner does not grant rewards");
        ok(!PromiseRewardGiver.shouldGrant(true, true, false), "dead owner does not grant rewards");
        ok(PromiseRewardGiver.shouldGrant(true, true, true), "enabled config with live owner grants rewards");
        CompoundTag off = new CompoundTag();
        int total = PromiseMemo.addKept(off);
        ok(total == 1 && PromiseMemo.keptTotal(off) == 1, "config-off / offline path still accumulates keptTotal");
        ok(PromiseMemo.giftsToday(off, 70) == 0 && !PromiseMemo.buffUsedToday(off, 70), "config-off path does not consume gift or buff counters");

        System.out.println("PromiseRewardCheck: " + checks + " assertions passed; gift table all conditions, deterministic seeds, blacklist replacement, daily gift cap, once-per-day warmth, xp values, 3/7/15 milestone boundaries, titleFor, extraRitualActions, config-off accumulation");
    }
}
