package com.miao.maidtools;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * One long-running job per maid, across ALL managers.
 *
 * Previously only MineBlockTool checked both mining and combat; collecting / smelting / brewing
 * could start while she was mining. Two managers driving her navigation (and overwriting the
 * follow state / schedule pins) at once made her spin, teleport and restore each other's state.
 *
 * A job claims her BEFORE mutating any world state and releases her on every exit path.
 */
public final class BusyRegistry {

    public static final String MINING = "挖掘";
    public static final String COMBAT = "战斗";
    public static final String COLLECT = "采集";
    public static final String SMELT = "烧炼";
    public static final String BREW = "炼药";

    private static final Map<UUID, String> CLAIMS = new ConcurrentHashMap<>();

    private BusyRegistry() {
    }

    /**
     * @param kind one of the constants above
     * @return null if the claim succeeded, otherwise a short message describing what she is doing.
     */
    public static String tryClaim(UUID maidId, String kind) {
        String existing = CLAIMS.putIfAbsent(maidId, kind);
        if (existing == null) {LifeVisits.cancel(maidId);MaidActionManager.cancel(maidId);}
        return existing == null ? null : "我正在" + existing + "，做完再叫我。（也可以说“停下”）";
    }

    public static boolean isBusy(UUID maidId) {
        return CLAIMS.containsKey(maidId);
    }

    public static String current(UUID maidId) {
        return CLAIMS.get(maidId);
    }

    /** Only releases the claim if it is still ours, so a stale job cannot free a newer one. */
    public static void release(UUID maidId, String kind) {
        if (CLAIMS.remove(maidId, kind)) FoodVisit.forget(maidId);
    }

    /** Force-clears everything on server shutdown. */
    public static void clearAll() {
        CLAIMS.clear();
        FoodVisit.reset();
    }
}
