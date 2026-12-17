package com.miao.maidtools.promise;

import java.util.List;
import java.util.Set;

/** Pure reward table for a kept promise: return gift, warmth buffs, xp and cumulative milestones. */
public final class PromiseRewards {
    public record Reward(String itemId, int count, int xp, boolean ownerBuff, boolean maidBuff,
                         String title, boolean milestone) {}

    private record Gift(String itemId, int count) {}

    private static final Gift COOKIE = new Gift("minecraft:cookie", 1);
    private static final List<Gift> DAWN = List.of(
            new Gift("minecraft:sunflower", 1), new Gift("minecraft:dandelion", 1));
    private static final List<Gift> DUSK = List.of(
            new Gift("minecraft:red_tulip", 1), new Gift("minecraft:sweet_berries", 3));
    private static final List<Gift> NIGHT = List.of(
            new Gift("minecraft:glow_berries", 3), new Gift("minecraft:glowstone_dust", 2));
    private static final List<Gift> RAIN = List.of(
            new Gift("minecraft:lily_pad", 1), new Gift("minecraft:kelp", 2));
    private static final List<Gift> SNOW = List.of(
            new Gift("minecraft:snowball", 4), new Gift("minecraft:blue_orchid", 1));
    private static final List<Gift> CLEAR = List.of(
            new Gift("minecraft:dandelion", 1), new Gift("minecraft:oxeye_daisy", 1));
    private static final List<Gift> PLACE = List.of(
            new Gift("minecraft:bread", 2), new Gift("minecraft:cookie", 3));
    private static final List<Gift> RETURN = List.of(
            new Gift("minecraft:cookie", 3), new Gift("minecraft:baked_potato", 2));
    private static final List<Gift> ITEM = List.of(
            new Gift("minecraft:cookie", 2), new Gift("minecraft:poppy", 1));

    private static final Set<String> FLOWERS = Set.of(
            "minecraft:dandelion", "minecraft:poppy", "minecraft:blue_orchid", "minecraft:allium",
            "minecraft:azure_bluet", "minecraft:red_tulip", "minecraft:orange_tulip", "minecraft:white_tulip",
            "minecraft:pink_tulip", "minecraft:oxeye_daisy", "minecraft:cornflower", "minecraft:lily_of_the_valley",
            "minecraft:wither_rose", "minecraft:torchflower", "minecraft:sunflower", "minecraft:lilac",
            "minecraft:rose_bush", "minecraft:peony", "minecraft:spore_blossom", "minecraft:pink_petals",
            "minecraft:closed_eyeblossom", "minecraft:open_eyeblossom", "minecraft:pitcher_plant");

    private static final Set<String> PRECIOUS = Set.of(
            "minecraft:diamond", "minecraft:diamond_block",
            "minecraft:netherite_ingot", "minecraft:netherite_block",
            "minecraft:netherite_scrap", "minecraft:ancient_debris",
            "minecraft:enchanted_golden_apple", "minecraft:golden_apple",
            "minecraft:emerald", "minecraft:emerald_block", "minecraft:gold_block",
            "minecraft:elytra", "minecraft:totem_of_undying", "minecraft:beacon");

    private PromiseRewards() {}

    public static Reward forKept(PromiseCategory c, PromiseCondition cond, String givenItemId,
                                 int giftsToday, boolean buffToday, int keptTotalAfter, long seed) {
        int xp = switch (c == null ? "" : c.name()) {
            case "DO_TOGETHER" -> 10;
            case "GO_PLACE" -> 15;
            case "WAIT_RETURN" -> 8;
            case "GIVE_ITEM" -> 5;
            default -> 0;
        };
        String itemId = "";
        int count = 0;
        if (giftsToday < 2) {
            Gift gift = chooseGift(c, cond, givenItemId, seed);
            if (precious(gift.itemId())) gift = COOKIE;
            itemId = gift.itemId();
            count = gift.count();
        }
        boolean buff = !buffToday;
        String title = "";
        boolean milestone = false;
        if (keptTotalAfter == 3) {
            title = "说到做到的人";
            milestone = true;
        } else if (keptTotalAfter == 7) {
            title = "约定的常客";
            milestone = true;
        } else if (keptTotalAfter == 15) {
            title = "一辈子的约定";
            milestone = true;
        }
        return sanitize(new Reward(itemId, count, xp, buff, buff, title, milestone));
    }

    private static Gift chooseGift(PromiseCategory c, PromiseCondition cond, String givenItemId, long seed) {
        List<Gift> table;
        if (c == PromiseCategory.GIVE_ITEM) {
            String given = normalize(givenItemId);
            if (FLOWERS.contains(given)) return new Gift(given, 1);
            table = ITEM;
        } else if (c == PromiseCategory.GO_PLACE) {
            table = PLACE;
        } else if (c == PromiseCategory.WAIT_RETURN) {
            table = RETURN;
        } else if (c == PromiseCategory.DO_TOGETHER) {
            String value = cond == null || cond.value() == null ? "" : cond.value();
            table = switch (value) {
                case "dawn" -> DAWN;
                case "dusk" -> DUSK;
                case "night" -> NIGHT;
                case "rain" -> RAIN;
                case "snow" -> SNOW;
                case "clear" -> CLEAR;
                default -> List.of(COOKIE);
            };
        } else {
            table = List.of(COOKIE);
        }
        int index = (int) Math.floorMod(seed, table.size());
        return table.get(index);
    }

    /** True for valuable items that must never be handed out as a return gift (and their block forms). */
    public static boolean precious(String id) {
        String key = normalize(id);
        if (key.isEmpty()) return false;
        if (key.startsWith("minecraft:netherite_")) return true;
        return PRECIOUS.contains(key);
    }

    /** Last line of defence: anything valuable in a reward becomes a plain cookie. */
    public static Reward sanitize(Reward reward) {
        if (reward == null) return null;
        if (!precious(reward.itemId())) return reward;
        return new Reward("minecraft:cookie", Math.max(1, reward.count()), reward.xp(),
                reward.ownerBuff(), reward.maidBuff(), reward.title(), reward.milestone());
    }

    private static String normalize(String id) {
        if (id == null) return "";
        String key = id.strip().toLowerCase(java.util.Locale.ROOT);
        if (key.isEmpty()) return "";
        return key.contains(":") ? key : "minecraft:" + key;
    }

    /** Highest earned title for the cumulative kept count, or "" below three. */
    public static String titleFor(int keptTotal) {
        if (keptTotal >= 15) return "一辈子的约定";
        if (keptTotal >= 7) return "约定的常客";
        if (keptTotal >= 3) return "说到做到的人";
        return "";
    }

    /** Extra ritual whitelist actions unlocked by the cumulative kept count. */
    public static List<String> extraRitualActions(int keptTotal) {
        return keptTotal >= 7 ? List.of("CURTSY") : List.of();
    }
}
