package com.miao.maidtools;

import java.util.UUID;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.network.chat.Component;

/** Aggregates the per-manager progress lines into one report. */
public final class TaskStatus {

    private TaskStatus() {
    }

    static boolean askOwner(EntityMaid maid, String message) {
        if (maid.getServer() == null || maid.getOwnerUUID() == null) return false;
        var owner = maid.getServer().getPlayerList().getPlayer(maid.getOwnerUUID());
        if (owner == null) return false;
        owner.sendSystemMessage(Component.literal("[" + maid.getName().getString() + "] " + message));
        return true;
    }

    /** One-line summary of what she is doing right now, or null when idle. */
    public static String describe(UUID maidId) {
        String line = MiningManager.describe(maidId);
        if(line==null)line=MountedTravel.status(maidId);
        if (line == null) {
            line = CombatManager.describe(maidId);
        }
        if (line == null) {
            line = CollectManager.describe(maidId);
        }
        if (line == null) {
            line = SmeltManager.describe(maidId);
        }
        if (line == null) {
            line = StationManager.describe(maidId);
        }
        if (line == null) {
            // BusyRegistry is the source of truth for mutual exclusion: if it still holds a claim
            // but no manager reports a job, something went wrong and the model should know.
            String claim = BusyRegistry.current(maidId);
            return claim == null ? null : "正在" + claim + "（进度信息不可用）";
        }
        return line;
    }
}
