package com.miao.maidtools;

import com.github.tartaricacid.touhoulittlemaid.api.task.IMaidTask;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.entity.task.TaskManager;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.server.level.TicketType;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Shared "keep her where the job needs her" guard, previously duplicated in MiningManager and
 * CombatManager and entirely missing from collecting / smelting / brewing.
 *
 * TLM moves a maid behind our back in three ways:
 *  - follow task teleports her to the owner (only when NOT in Home mode),
 *  - chunk-unload teleport (also only when NOT in Home mode),
 *  - SchedulePos#tick teleports her back to the schedule restrict centre every 40 ticks.
 *
 * So while a job runs we switch Home mode ON, pin the three schedule points to her position and
 * force-load her chunk; everything is restored on release(). The chunk ticket is released through
 * the SERVER, not the maid, so a dead/unloaded maid cannot leak a permanently loaded chunk.
 */
public final class JobStateGuard {

    private static final Logger LOGGER = LogManager.getLogger("maid_ai_tools");

    private final ResourceKey<Level> dimension;
    private final IMaidTask originalTask;
    private final boolean originalHomeMode;
    private final boolean originalSitting;
    private final boolean hadRestriction;
    private final BlockPos originalRestrictCenter;
    private final float originalRestrictRadius;
    private final SchedulePosGuard.Snapshot scheduleSnapshot;
    private final UUID maidId;

    private ChunkPos ticketChunk;
    private boolean released;
    private boolean guardFollow;
    /** Radius actually used for the region ticket, so release() matches acquire() exactly. */
    private int ticketRadius;

    private JobStateGuard(EntityMaid maid) {
        this.maidId = maid.getUUID();
        this.dimension = maid.level().dimension();
        this.originalTask = maid.getTask();
        this.originalHomeMode = maid.isHomeModeEnable();
        this.originalSitting = maid.isMaidInSittingPose();
        this.hadRestriction = maid.hasRestriction();
        this.originalRestrictCenter = maid.getRestrictCenter();
        this.originalRestrictRadius = maid.getRestrictRadius();
        this.scheduleSnapshot = SchedulePosGuard.Snapshot.capture(maid);
    }

    /** A persistable snapshot of the overridden state, for crash recovery. */
    private JobStateGuardStore.Snapshot snapshot() {
        return new JobStateGuardStore.Snapshot(dimension.location().toString(),
                originalTask == null ? null : originalTask.getUid().toString(), originalHomeMode,
                originalSitting, hadRestriction, hadRestriction ? originalRestrictCenter : BlockPos.ZERO,
                originalRestrictRadius,
                scheduleSnapshot == null ? null : scheduleSnapshot.workPos(),
                scheduleSnapshot == null ? null : scheduleSnapshot.idlePos(),
                scheduleSnapshot == null ? null : scheduleSnapshot.sleepPos(),
                scheduleSnapshot == null ? null : (scheduleSnapshot.scheduleDimension() == null ? null
                        : scheduleSnapshot.scheduleDimension().toString()));
    }

    /** Captures her state and applies the guard. Never throws: failures are logged, not fatal. */
    public static JobStateGuard acquire(EntityMaid maid) {
        return acquire(maid, MaidConfig.GUARD_FOLLOW_STATE.get());
    }

    static JobStateGuard acquire(EntityMaid maid, boolean guardFollow) {
        JobStateGuardStore.Snapshot stale = JobStateGuardStore.get(maid.getUUID());
        if (stale != null) {
            // An earlier job never got to put her state back (she was unloaded, or a solo order is
            // parked). Restore it first, or this job would record the overridden state as original.
            MaidAiToolsMod.restoreGuard(maid, stale);
        }
        JobStateGuard guard = new JobStateGuard(maid);
        JobStateGuardStore.put(maid.getUUID(), guard.snapshot());
        guard.guardFollow = guardFollow;
        if (guardFollow) {
            try {
                if (guard.originalSitting) {
                    maid.setInSittingPose(false);
                }
                if (!guard.originalHomeMode) {
                    // Home mode ON == "do not follow"; also stops the follow-based teleports.
                    maid.restrictTo(maid.blockPosition(), 32);
                    maid.setHomeModeEnable(true);
                }
                maid.setTask(TaskManager.getIdleTask());
            } catch (Exception exception) {
                LOGGER.warn("could not prepare maid for job: {}", exception.getMessage());
            }
        }
        if (guardFollow) SchedulePosGuard.pinTo(maid);
        guard.ticketRadius = MaidConfig.CHUNK_TICKET_RADIUS.get();
        if (guard.ticketRadius > 0) {
            try {
                if (maid.level() instanceof ServerLevel serverLevel) {
                    ChunkPos chunk = new ChunkPos(maid.blockPosition());
                    serverLevel.getChunkSource().addRegionTicket(TicketType.FORCED, chunk, guard.ticketRadius, chunk);
                    guard.ticketChunk = chunk;
                }
            } catch (Exception exception) {
                LOGGER.warn("could not force-load maid chunk: {}", exception.getMessage());
            }
        }
        return guard;
    }

    public static void pinTo(EntityMaid maid) {
        if (MaidConfig.GUARD_FOLLOW_STATE.get()) {
            SchedulePosGuard.pinTo(maid);
        }
    }

    /** Moves the force-loaded region as she walks. Call every tick. */
    public void tick(EntityMaid maid) {
        if (released || ticketRadius <= 0) {
            return;
        }
        try {
            if (!(maid.level() instanceof ServerLevel level)) {
                return;
            }
            ChunkPos chunk = new ChunkPos(maid.blockPosition());
            if (chunk.equals(ticketChunk)) {
                return;
            }
            if (ticketChunk != null) {
                level.getChunkSource().removeRegionTicket(TicketType.FORCED, ticketChunk,
                        ticketRadius, ticketChunk);
            }
            level.getChunkSource().addRegionTicket(TicketType.FORCED, chunk, ticketRadius, chunk);
            ticketChunk = chunk;
        } catch (Exception exception) {
            LOGGER.warn("could not refresh chunk ticket: {}", exception.getMessage());
        }
    }

    /**
     * Restores everything. Safe to call with a null maid (dead / unloaded / dimension gone):
     * the chunk ticket is still released via the server.
     *
     * @param server used to resolve the level when the maid is unavailable; may be null.
     * @param maid   may be null.
     */
    public void release(MinecraftServer server, EntityMaid maid) {
        end(server,maid,false);
    }

    void suspend(MinecraftServer server) {
        end(server,null,true);
    }

    private void end(MinecraftServer server, EntityMaid maid, boolean suspend) {
        if (released) {
            return;
        }
        released = true;
        try {
            ServerLevel level = null;
            if (server != null) {
                level = server.getLevel(dimension);
            } else if (maid != null && maid.level() instanceof ServerLevel maidLevel && maidLevel.dimension().equals(dimension)) {
                level = maidLevel;
            }
            if (ticketChunk != null && level != null) {
                level.getChunkSource().removeRegionTicket(TicketType.FORCED, ticketChunk,
                        ticketRadius, ticketChunk);
            }
        } catch (Exception exception) {
            LOGGER.warn("could not release chunk ticket: {}", exception.getMessage());
        } finally {
            ticketChunk = null;
        }
        if (suspend) return;
        // A dying or removed entity (death, picked up as an item) is past restoring; her saved data
        // already holds the overridden state, so it has to be fixed when she comes back.
        if (maid != null && !maid.isAlive()) maid = null;
        if (maid == null && server != null) {
            for (ServerLevel level : server.getAllLevels()) {
                if (level.getEntity(maidId) instanceof EntityMaid found && found.isAlive()) {
                    maid = found;
                    break;
                }
            }
        }
        if (maid == null) {
            // The persisted snapshot stays, so the tick recovery restores her the next time she is
            // loaded instead of leaving her pinned in Home mode.
            if (guardFollow) {
                LOGGER.info("maid {} not loaded at job end; her state will be restored when she is", maidId);
            } else {
                JobStateGuardStore.remove(maidId);
            }
            return;
        }
        if (!guardFollow) {
            JobStateGuardStore.remove(maidId);
            maid.getNavigation().stop();
            return;
        }
        try {
            restoreMovement(maid, originalHomeMode, originalRestrictCenter, originalRestrictRadius);
            if (scheduleSnapshot != null) scheduleSnapshot.restore(maid);
            if (originalTask != null) maid.setTask(originalTask);
            if (originalSitting) maid.setInSittingPose(true);
            JobStateGuardStore.remove(maidId);
        } catch (Exception exception) {
            LOGGER.warn("job state restore deferred maid={}", maidId, exception);
        }
    }

    static void restoreMovement(EntityMaid maid, boolean home, BlockPos center, float radius) {
        maid.getNavigation().stop();
        maid.getBrain().eraseMemory(net.minecraft.world.entity.ai.memory.MemoryModuleType.WALK_TARGET);
        maid.setHomeModeEnable(home);
        if (home) {
            maid.restrictTo(center, (int) radius);
            return;
        }
        // TLM clearRestriction clears the schedule, but leaves the job radius in entity data.
        // FollowOwner reads that radius even with Home OFF. Old non-home snapshots omit it.
        float before = maid.getRestrictRadius();
        int follow = com.github.tartaricacid.touhoulittlemaid.config.subconfig.MaidConfig.MAID_NON_HOME_RANGE.get();
        maid.restrictTo(maid.blockPosition(), follow);
        LOGGER.info("follow restored maid={} radius={} -> {} home={} mobile={}", maid.getUUID(),
                before, maid.getRestrictRadius(), maid.isHomeModeEnable(), maid.canBrainMoving());
    }
}
