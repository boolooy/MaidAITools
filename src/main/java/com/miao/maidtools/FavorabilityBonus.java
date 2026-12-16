package com.miao.maidtools;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;

/**
 * Central hub for the "max favour" bonuses the maid earns when her favour level is at its
 * maximum (favour level 3, i.e. favour points >= 384).
 *
 * All numeric values are kept here so they can be tuned in ONE place. Callers only need
 * {@link #isMaxLevel(EntityMaid)} plus the relevant constant / helper below.
 */
public final class FavorabilityBonus {

    /** [1] Chance drop floor: when a collect job rolls a chance-drop and gets nothing, this is
     * the probability of granting one anyway (user picked 60%, i.e. "almost guaranteed within
     * 5 blocks"). */
    public static final float COLLECT_DROP_CHANCE = 0.60F;

    /** [2] Mining speed multiplier (+50%). */
    public static final double MINING_SPEED_MULT = 1.5;

    /** Working hunger is accumulated in quarters, including across favour level changes. */
    static final int QUARTERS_PER_HUNGER = 4;

    static int workCostInQuarters(EntityMaid maid) {
        return isMaxLevel(maid) ? 1 : 2;
    }

    /** [4] Smelting efficiency multiplier (+50%), applied by shrinking the cooking time. */
    public static final double SMELT_EFFICIENCY_MULT = 1.5;

    /** [5] Chance that placing a scaffolding block does NOT consume one from the backpack. */
    public static final float SCAFFOLD_NO_CONSUME_CHANCE = 0.70F;

    /** [6] Chance that a tool/armour durability point is NOT consumed. */
    public static final float DURABILITY_SAVE_CHANCE = 0.70F;

    /** [7] Food gain multiplier when eating (+20% satiety). */
    public static final float FOOD_GAIN_MULT = 1.2F;

    private FavorabilityBonus() {
    }

    /** True when the maid's favour level is at its maximum (level >= 3). */
    public static boolean isMaxLevel(EntityMaid maid) {
        try {
            return maid.getFavorabilityManager().getLevel() >= 3;
        } catch (Exception e) {
            return false;
        }
    }

    /** True when a durability point SHOULD be consumed. At max favour it is skipped 70% of the
     * time; otherwise every use consumes one. */
    public static boolean shouldConsumeDurability(EntityMaid maid) {
        return !isMaxLevel(maid) || maid.getRandom().nextFloat() >= DURABILITY_SAVE_CHANCE;
    }
}
