package com.miao.maidtools;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.miao.maidtools.promise.PromiseCategory;
import com.miao.maidtools.promise.PromiseCondition;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/** Short local celebration after non-DO_TOGETHER promises are kept: 150-250 ticks, no LLM and no bubble. */
final class PromiseCelebrate {
    private static final Logger LOG = LogManager.getLogger("maid_ai_tools");
    private static final int DURATION = 180;
    private static final Map<UUID, Celebration> SESSIONS = new HashMap<>();

    private PromiseCelebrate() {}

    private static final class Celebration {
        final UUID maidId;
        final UUID ownerId;
        final PromiseCategory category;
        final PromiseCondition condition;
        int age;
        int retry;
        boolean arrived;
        boolean firstPlayed;
        boolean secondPlayed;
        Path path;
        WalkTarget memory;

        Celebration(EntityMaid maid, ServerPlayer owner, PromiseCategory category, PromiseCondition condition) {
            this.maidId = maid.getUUID();
            this.ownerId = owner.getUUID();
            this.category = category;
            this.condition = condition;
        }
    }

    static boolean active(EntityMaid m) {
        return m != null && SESSIONS.containsKey(m.getUUID());
    }

    static void reset() {
        SESSIONS.clear();
    }

    static void cancel(UUID id) {
        SESSIONS.remove(id);
    }

    static boolean start(EntityMaid maid, ServerPlayer owner, int threadId, PromiseCategory category, PromiseCondition condition) {
        if (maid == null || owner == null || category == null || category == PromiseCategory.DO_TOGETHER) return false;
        if (!maid.isAlive() || maid.isRemoved() || !maid.isOwnedBy(owner) || !owner.isAlive() || owner.isSpectator()) return false;
        if (maid.level() != owner.level() || SESSIONS.containsKey(maid.getUUID()) || PromiseRitualRunner.active(maid)) return false;
        SESSIONS.put(maid.getUUID(), new Celebration(maid, owner, category, condition));
        LOG.info("promise celebrate maid={} thread={} category={}", maid.getUUID(), threadId, category.name());
        return true;
    }

    static void tick(MinecraftServer server) {
        if (server == null || SESSIONS.isEmpty()) return;
        for (Celebration c : new ArrayList<>(SESSIONS.values())) {
            try {
                tickOne(server, c);
            } catch (RuntimeException ex) {
                LOG.warn("promise celebrate skipped maid={}: {}", c.maidId, ex.toString());
                end(c, null);
            }
        }
    }

    private static void tickOne(MinecraftServer server, Celebration c) {
        ServerPlayer owner = server.getPlayerList().getPlayer(c.ownerId);
        EntityMaid maid = MaidRegistry.liveEntity(server, c.maidId);
        if (maid == null || !maid.isAlive() || maid.isRemoved() || owner == null || !owner.isAlive()
                || owner.isSpectator() || owner.level() != maid.level()) {
            end(c, maid);
            return;
        }
        if (maid.isSleeping() || maid.isLeashed() || maid.isMaidInSittingPose() || BusyRegistry.isBusy(maid.getUUID())
                || maid.hurtTime > 0 || maid.isRemoved()) {
            end(c, maid);
            return;
        }
        switch (c.category) {
            case GO_PLACE -> tickGoPlace(server, c, maid, owner);
            case WAIT_RETURN -> tickWaitReturn(server, c, maid, owner);
            case GIVE_ITEM -> tickGiveItem(c, maid, owner);
            default -> { }
        }
        c.age++;
        if (c.age >= DURATION) end(c, maid);
    }

    private static void tickGoPlace(MinecraftServer server, Celebration c, EntityMaid maid, ServerPlayer owner) {
        if (c.age < 40) lookAround(maid, 55);
        else if (c.age < 80) lookAround(maid, -55);
        else {
            Vec3 site = siteCenter(maid, c.condition);
            Vec3 aim = site != null ? site : maid.position().add(Vec3.directionFromRotation(0, maid.getYRot()).scale(6));
            maid.getLookControl().setLookAt(aim.x, aim.y, aim.z, 40, 30);
            if (!c.firstPlayed) {
                c.firstPlayed = true;
                MaidActionManager.ritual(maid, owner, MaidMotion.POINT, MaidExpression.forMotion(MaidMotion.POINT));
            }
        }
    }

    private static void lookAround(EntityMaid maid, double offsetDegrees) {
        double angle = Math.toRadians(maid.yBodyRot + offsetDegrees);
        double x = maid.getX() - Math.sin(angle) * 3.0;
        double z = maid.getZ() + Math.cos(angle) * 3.0;
        maid.getLookControl().setLookAt(x, maid.getEyeY() + 0.6, z, 35, 25);
    }

    private static Vec3 siteCenter(EntityMaid maid, PromiseCondition condition) {
        if (condition == null) return null;
        String key = String.valueOf(condition.value());
        String dim = maid.level().dimension().location().toString();
        for (CompoundTag site : PromiseBridge.sites(maid)) {
            if (!dim.equals(site.getString("dim")) || !key.equals(String.valueOf(site.getLong("time")))) continue;
            BlockPos pos = BlockPos.of(site.getLong("pos"));
            return Vec3.atCenterOf(pos).add(0, 1.0, 0);
        }
        return null;
    }

    private static void tickGiveItem(Celebration c, EntityMaid maid, ServerPlayer owner) {
        if (!c.firstPlayed) {
            c.firstPlayed = true;
            MaidActionManager.ritual(maid, owner, MaidMotion.ACCEPT, MaidExpression.forMotion(MaidMotion.ACCEPT));
        } else if (c.age >= 50 && !c.secondPlayed) {
            c.secondPlayed = true;
            MaidActionManager.ritual(maid, owner, MaidMotion.NOD, MaidExpression.forMotion(MaidMotion.NOD));
        }
    }

    private static void tickWaitReturn(MinecraftServer server, Celebration c, EntityMaid maid, ServerPlayer owner) {
        double distSq = maid.distanceToSqr(owner);
        boolean close = distSq <= 9.0 && Math.abs(maid.getY() - owner.getY()) <= 1.5;
        if (close || c.age >= 140) {
            if (!c.arrived) {
                c.arrived = true;
                release(c, maid);
            }
            faceOwner(maid, owner);
            if (!c.firstPlayed) {
                c.firstPlayed = true;
                MaidActionManager.ritual(maid, owner, MaidMotion.WAVE, MaidExpression.forMotion(MaidMotion.WAVE));
            } else if (c.age >= 60 && !c.secondPlayed) {
                c.secondPlayed = true;
                MaidActionManager.ritual(maid, owner, MaidMotion.WAG, MaidExpression.forMotion(MaidMotion.WAG));
            }
            return;
        }
        walkToOwner(c, maid, owner);
    }

    private static void faceOwner(EntityMaid maid, ServerPlayer owner) {
        maid.getLookControl().setLookAt(owner, 35, 25);
        Vec3 aim = owner.getEyePosition();
        float yaw = (float) Math.toDegrees(Math.atan2(maid.getZ() - aim.z, maid.getX() - aim.x)) + 90;
        maid.setYRot(net.minecraft.util.Mth.approachDegrees(maid.getYRot(), yaw, 18));
        maid.setYBodyRot(maid.getYRot());
    }

    private static void walkToOwner(Celebration c, EntityMaid maid, ServerPlayer owner) {
        int now = maid.tickCount;
        if (now < c.retry) return;
        c.retry = now + 12;
        ServerLevel level = (ServerLevel) maid.level();
        BlockPos center = owner.blockPosition();
        HashSet<BlockPos> goals = new HashSet<>();
        for (BlockPos pos : BlockPos.betweenClosed(center.offset(-2, -1, -2), center.offset(2, 1, 2))) {
            if (!WaterRoute.dry(level, pos)) continue;
            if (maid.isHomeModeEnable() && !maid.isWithinRestriction(pos)) continue;
            Vec3 at = Vec3.atBottomCenterOf(pos);
            double horiz = Math.hypot(at.x - owner.getX(), at.z - owner.getZ());
            if (horiz < 0.9 || horiz > 2.5 || Math.abs(at.y - owner.getY()) > 1.5) continue;
            AABB box = maid.getBoundingBox().move(at.subtract(maid.position()));
            if (box.intersects(owner.getBoundingBox()) || !level.noCollision(maid, box)) continue;
            goals.add(pos.immutable());
        }
        if (goals.isEmpty()) return;
        Path route = WaterRoute.landPath(maid, goals);
        if (route == null || !maid.getNavigation().moveTo(route, 1.05)) return;
        c.path = maid.getNavigation().getPath();
        c.memory = new WalkTarget(route.getTarget(), 1.05f, 0);
        maid.getBrain().setMemory(MemoryModuleType.WALK_TARGET, c.memory);
    }

    private static void release(Celebration c, EntityMaid maid) {
        if (c.path != null && maid.getNavigation().getPath() == c.path) maid.getNavigation().stop();
        if (c.memory != null && maid.getBrain().getMemory(MemoryModuleType.WALK_TARGET).orElse(null) == c.memory) {
            maid.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
        }
        c.path = null;
        c.memory = null;
    }

    private static void end(Celebration c, EntityMaid maid) {
        if (SESSIONS.remove(c.maidId) == null) return;
        if (maid != null && !maid.isRemoved()) {
            release(c, maid);
            MaidActionManager.endVisit(maid);
        }
    }
}
