package com.miao.maidtools;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.entity.task.TaskManager;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Explicit "attack that entity" jobs.
 *
 * TLM's auto-targeting only picks what its current attack task considers hostile, which in a modded
 * pack excludes most custom mobs. This manager drives the fight itself: chase the chosen entity and
 * call doHurtTarget on cooldown, so any living entity (except players and other maids) is fair game.
 */
public final class CombatManager {

    private static final Logger LOGGER = LogManager.getLogger("maid_ai_tools");
    private static final Map<UUID, Job> JOBS = new ConcurrentHashMap<>();
    private static final double ATTACK_REACH = 3.2;
    static final int ATTACK_COOLDOWN_TICKS = 20;
    private static final int MAX_JOB_TICKS = 20 * 120;
    /** Last ticked server, used to release chunk tickets even when the maid is gone. */
    private static MinecraftServer LAST_SERVER;

    private CombatManager() {
    }

    private static final class Job {
        final UUID maidId;
        final UUID targetId;
        final ResourceKey<Level> dimension;
        final String targetName;
        int previousWeapon = -1;
        String delegatedTaskPath;
        JobStateGuard guard;
        int cooldown;
        long ticks;

        Job(UUID maidId, UUID targetId, ResourceKey<Level> dimension, String targetName) {
            this.maidId = maidId;
            this.targetId = targetId;
            this.dimension = dimension;
            this.targetName = targetName;
        }
    }

    public static boolean stop(EntityMaid maid) {
        Job job = JOBS.get(maid.getUUID());
        if (job == null) {
            return false;
        }
        finish(job, maid, "好，我不打了。");
        return true;
    }

    public static boolean isBusy(UUID maidId) {
        return JOBS.containsKey(maidId);
    }

    /** Human-readable progress for the task_status tool and /maidtools status. */
    public static String describe(UUID maidId) {
        Job job = JOBS.get(maidId);
        if (job == null) {
            return null;
        }
        return String.format("战斗：攻击 %s，已进行 %.0f 秒%s", job.targetName, job.ticks / 20.0,
                job.delegatedTaskPath == null ? "（近战）" : "（远程，由 " + job.delegatedTaskPath + " 执行）");
    }

    /** @return null if the fight started, otherwise a message for the model (she is busy). */
    public static String start(EntityMaid maid, LivingEntity target) {
        String busy = BusyRegistry.tryClaim(maid.getUUID(), BusyRegistry.COMBAT);
        if (busy != null) {
            return busy;
        }
        if (MaidHealing.tooHurtForCombat(maid) && !MaidHealing.hasFood(maid)) {
            TaskStatus.askOwner(maid,"我受伤太重，已经撤下来了。请给我补些食物。");
            BusyRegistry.release(maid.getUUID(), BusyRegistry.COMBAT);
            return String.format("我伤得太重了（血量 %.1f/%.1f），也没吃的，打不过它。先给我些食物吧。",
                    maid.getHealth(), maid.getMaxHealth());
        }
        Job job = new Job(maid.getUUID(), target.getUUID(), maid.level().dimension(),
                target.getDisplayName().getString());
        job.guard = JobStateGuard.acquire(maid);
        JOBS.put(maid.getUUID(), job);
        try {
            String rangedTask = MaidInventory.rangedTaskPath(maid.getMainHandItem());
            if (rangedTask != null) {
                // Bow / crossbow / trident / gun: let TLM's own attack task drive movement and firing.
                job.delegatedTaskPath = rangedTask;
                TaskManager.findTask(ResourceLocation.fromNamespaceAndPath("touhou_little_maid", rangedTask))
                        .ifPresent(maid::setTask);
            } else {
                job.previousWeapon = MaidInventory.equipBestWeapon(maid);
            }
            maid.setTarget(target);
        } catch (Exception exception) {
            LOGGER.warn("could not prepare maid for combat: {}", exception.getMessage());
        }
        LOGGER.info("attack job start maid={} target={} ({})", maid.getUUID(), job.targetName,
                BuiltInRegistries.ENTITY_TYPE.getKey(target.getType()));
        return null;
    }

    public static void onServerTick(MinecraftServer server) {
        LAST_SERVER = server;
        if (JOBS.isEmpty()) {
            return;
        }
        for (Job job : List.copyOf(JOBS.values())) {
            try {
                tickJob(server, job);
            } catch (Exception exception) {
                LOGGER.error("attack job failed", exception);
                finish(job, null, "攻击时出错：" + exception.getMessage());
            }
        }
    }

    public static void cancelAll(String reason) {
        for (Job job : List.copyOf(JOBS.values())) {
            finish(job, null, reason);
        }
        LAST_SERVER = null;
    }

    private static void tickJob(MinecraftServer server, Job job) {
        ServerLevel level = server.getLevel(job.dimension);
        if (level == null) {
            finish(job, null, "这个维度不存在了。");
            return;
        }
        EntityMaid maid = level.getEntity(job.maidId) instanceof EntityMaid found ? found : null;
        if (maid == null || !maid.isAlive()) {
            finish(job, maid, "我不在那边了。");
            return;
        }
        if (job.guard != null) {
            job.guard.tick(maid);
        }
        if (job.ticks % 10 == 0) {
            JobStateGuard.pinTo(maid);
        }
        LivingEntity target = level.getEntity(job.targetId) instanceof LivingEntity living ? living : null;
        if (target == null || !target.isAlive() || target instanceof Player) {
            finish(job, maid, target == null ? "目标不见了。" : "打倒了 " + job.targetName + "。");
            return;
        }
        if (job.delegatedTaskPath != null) {
            // TLM's ranged task handles aiming and firing; we only keep the target pinned.
            maid.setTarget(target);
            if (job.ticks > 20 * 60) {
                finish(job, maid, "打不动 " + job.targetName + "（可能没弹药、望不到或被挡住）。");
            }
            return;
        }
        if (++job.ticks > MAX_JOB_TICKS) {
            finish(job, maid, "追了太久，先停下。");
            return;
        }
        // Combat keeps the stricter threshold (fighting while nearly dead is lethal), but she still
        // eats if she can - a meal mid-fight is better than abandoning the owner to the mob.
        MaidHealing.tick(maid);
        if (MaidHealing.tooHurtForCombat(maid) && !MaidHealing.hasFood(maid)) {
            finish(job, maid, "我受伤太重了，先撤。给我点吃的我就能继续打。");
            return;
        }

        double distSq = maid.distanceToSqr(target);
        if (distSq > ATTACK_REACH * ATTACK_REACH) {
            chase(maid, target);
        } else {
            maid.getNavigation().stop();
            maid.getLookControl().setLookAt(target, 30.0F, 30.0F);
            if (--job.cooldown <= 0) {
                job.cooldown = ATTACK_COOLDOWN_TICKS;
                maid.swing(InteractionHand.MAIN_HAND, true);
                maid.doHurtTarget(target);
            }
        }
    }

    private static void chase(EntityMaid maid, LivingEntity target) {
        BlockPos pos = target.blockPosition();
        PathNavigation navigation = maid.getNavigation();
        try {
            maid.getBrain().setMemory(MemoryModuleType.WALK_TARGET,
                    new WalkTarget(Vec3.atBottomCenterOf(pos), 1.25F, 1));
        } catch (Exception ignored) {
            // memory may be unavailable during transitions
        }
        if (navigation.isDone() || maid.tickCount % 10 == 0) {
            net.minecraft.world.level.pathfinder.Path path = navigation.createPath(pos, 1);
            if (path != null && MinePathCheck.isCliffSafe(path)) {
                if (navigation.moveTo(path, 1.25)) {
                    path.advance();
                }
            } else {
                try {
                    maid.getMoveControl().setWantedPosition(target.getX(), target.getY(), target.getZ(), 1.25);
                } catch (Exception ignored) {
                    // fall through to the stuck timeout
                }
            }
        }
    }

    private static void finish(Job job, EntityMaid maid, String message) {
        if (!JOBS.remove(job.maidId, job)) {
            return;
        }
        BusyRegistry.release(job.maidId, BusyRegistry.COMBAT);
        if (maid != null) {
            maid.setTarget(null);
            if (job.delegatedTaskPath == null) {
                // Ranged fights never swapped her weapon, so restoreMainHand would stash her own
                // bow in the backpack and leave her empty-handed.
                MaidInventory.restoreMainHand(maid, job.previousWeapon);
            }
        }
        MinecraftServer server = maid != null && maid.level() instanceof ServerLevel level
                ? level.getServer() : LAST_SERVER;
        if (job.guard != null) {
            job.guard.release(server, maid);
        }
        LOGGER.info("attack job finish maid={} msg={}", job.maidId, message);
    }

    /** Shared cliff check so combat chasing does not walk off ledges either. */
    static final class MinePathCheck {
        static boolean isCliffSafe(net.minecraft.world.level.pathfinder.Path path) {
            int count = path.getNodeCount();
            if (count <= 1) {
                return true;
            }
            net.minecraft.world.level.pathfinder.Node previous = path.getNode(0);
            for (int i = 1; i < count; i++) {
                net.minecraft.world.level.pathfinder.Node node = path.getNode(i);
                if (node.y - previous.y < -1) {
                    return false;
                }
                previous = node;
            }
            return true;
        }
    }
}
