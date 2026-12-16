package com.miao.maidtools;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.SchedulePos;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * TLM's SchedulePos#tick teleports a maid back to her schedule restrict center every 40 ticks when
 * she is outside the restriction radius, and otherwise keeps steering her toward it. During a long
 * job that means random teleports / drifting toward the owner.
 *
 * We cannot patch TLM, so instead we keep her three schedule points pinned to wherever she currently
 * is: the next restrictTo() then resolves to her own position and no teleport (or pull) happens.
 * The original schedule points are restored when the job ends.
 */
public final class SchedulePosGuard {

    private static final Logger LOGGER = LogManager.getLogger("maid_ai_tools");

    private SchedulePosGuard() {
    }

    public static final class Snapshot {
        private final BlockPos work;
        private final BlockPos idle;
        private final BlockPos sleep;
        private final ResourceLocation dimension;

        private Snapshot(SchedulePos pos) {
            this.work = pos.getWorkPos();
            this.idle = pos.getIdlePos();
            this.sleep = pos.getSleepPos();
            this.dimension = pos.getDimension();
        }

        public static Snapshot capture(EntityMaid maid) {
            try {
                return new Snapshot(maid.getSchedulePos());
            } catch (Exception exception) {
                LOGGER.warn("capture schedule points failed: {}", exception.toString());
                return null;
            }
        }

        public void restore(EntityMaid maid) {
            try {
                SchedulePos pos = maid.getSchedulePos();
                if (work != null) {
                    pos.setWorkPos(work);
                }
                if (idle != null) {
                    pos.setIdlePos(idle);
                }
                if (sleep != null) {
                    pos.setSleepPos(sleep);
                }
                if (dimension != null) {
                    pos.setDimension(dimension);
                }
            } catch (Exception exception) {
                LOGGER.warn("restore schedule points failed: {}", exception.getMessage());
            }
        }

        BlockPos workPos() {
            return work;
        }

        BlockPos idlePos() {
            return idle;
        }

        BlockPos sleepPos() {
            return sleep;
        }

        ResourceLocation scheduleDimension() {
            return dimension;
        }
    }

    /** Restores the three schedule points from persisted values (null fields are skipped). */
    public static void restore(EntityMaid maid, BlockPos work, BlockPos idle, BlockPos sleep,
            ResourceLocation dimension) {
        try {
            SchedulePos pos = maid.getSchedulePos();
            if (work != null) {
                pos.setWorkPos(work);
            }
            if (idle != null) {
                pos.setIdlePos(idle);
            }
            if (sleep != null) {
                pos.setSleepPos(sleep);
            }
            if (dimension != null) {
                pos.setDimension(dimension);
            }
        } catch (Exception exception) {
            LOGGER.warn("restore schedule points failed: {}", exception.getMessage());
        }
    }

    /** Pins all three schedule points to the maid's current position. */
    public static void pinTo(EntityMaid maid) {
        try {
            SchedulePos pos = maid.getSchedulePos();
            BlockPos here = maid.blockPosition();
            pos.setWorkPos(here);
            pos.setIdlePos(here);
            pos.setSleepPos(here);
        } catch (Exception exception) {
            LOGGER.warn("pin schedule points failed: {}", exception.getMessage());
        }
    }
}
