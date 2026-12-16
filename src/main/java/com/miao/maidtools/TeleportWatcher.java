package com.miao.maidtools;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.entity.EntityTypeTest;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Teleport watchdog: logs any maid that jumps a long distance in a single tick, with enough state
 * to tell WHICH mechanism moved her (follow teleport, item recall, chunk reload, our own jobs).
 */
public final class TeleportWatcher {

    private static final Logger LOGGER = LogManager.getLogger("maid_ai_tools");
    private static final double ALERT_DISTANCE_SQ = 36.0;   // 6 blocks in one tick
    private static final Map<UUID, Vec3> LAST_POS = new ConcurrentHashMap<>();

    private TeleportWatcher() {
    }

    static void reset() {
        LAST_POS.clear();
    }

    public static void onServerTick(MinecraftServer server) {
        if (!MaidConfig.TELEPORT_WATCH.get()) {
            return;
        }
        for (ServerLevel level : server.getAllLevels()) {
            for (EntityMaid maid : level.getEntities(EntityTypeTest.forClass(EntityMaid.class), maid -> true)) {
                Vec3 now = maid.position();
                Vec3 before = LAST_POS.put(maid.getUUID(), now);
                if (before == null) {
                    continue;
                }
                double movedSq = before.distanceToSqr(now);
                if (movedSq > ALERT_DISTANCE_SQ) {
                    LOGGER.warn("maid teleported maid={} from={} to={} distance={} following={} canBrainMove={} mining={} combat={} onGround={} vehicle={}",
                            maid.getUUID(),
                            String.format("%.1f,%.1f,%.1f", before.x, before.y, before.z),
                            String.format("%.1f,%.1f,%.1f", now.x, now.y, now.z),
                            String.format("%.1f", Math.sqrt(movedSq)),
                            !maid.isHomeModeEnable(),
                            maid.canBrainMoving(),
                            MiningManager.isBusy(maid.getUUID()),
                            CombatManager.isBusy(maid.getUUID()),
                            maid.onGround(),
                            maid.getVehicle() != null);
                }
            }
        }
    }
}
