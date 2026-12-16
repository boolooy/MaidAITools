package com.miao.maidtools;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import java.util.Set;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.entity.EntityTypeTest;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Enhances the built-in farming work tasks: while a maid is doing farm-type work, mature crops
 * around her are harvested and replanted automatically instead of being left standing.
 */
public final class FarmAssist {

    private static final Logger LOGGER = LogManager.getLogger("maid_ai_tools");
    private static final int TICK_INTERVAL = 40;
    private static final Set<String> FARM_TASKS = Set.of("farm", "sugar_cane", "melon", "cocoa");
    private static int ticker;

    private FarmAssist() {
    }

    public static void onServerTick(MinecraftServer server) {
        if (!MaidConfig.FARM_ASSIST.get()) {
            return;
        }
        if (++ticker < TICK_INTERVAL) {
            return;
        }
        ticker = 0;
        for (ServerLevel level : server.getAllLevels()) {
            for (EntityMaid maid : level.getEntities(EntityTypeTest.forClass(EntityMaid.class), maid -> true)) {
                try {
                    if (!isFarming(maid) || MiningManager.isBusy(maid.getUUID())
                            || CollectManager.isBusy(maid.getUUID()) || CombatManager.isBusy(maid.getUUID())) {
                        continue;
                    }
                    if (MaidHealing.shortage(maid) != null) continue;
                    int harvested = CropHarvester.harvest(level, maid, 6, 8, true);
                    if (harvested > 0) {
                        LOGGER.info("farm assist maid={} harvested={}", maid.getUUID(), harvested);
                    }
                } catch (Exception exception) {
                    LOGGER.warn("farm assist failed: {}", exception.getMessage());
                }
            }
        }
    }

    private static boolean isFarming(EntityMaid maid) {
        try {
            var uid = maid.getTask().getUid();
            return uid != null && FARM_TASKS.contains(uid.getPath());
        } catch (Exception exception) {
            return false;
        }
    }
}
