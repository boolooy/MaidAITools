package com.miao.maidtools;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;

/** A visit belongs to one live job. Releasing that job also invalidates its permission and return trip. */
final class FoodVisit {
    private static final Map<UUID, FoodVisit> visits = new HashMap<>();
    private final UUID maidId, owner;
    private final String name;
    private final ResourceKey<Level> workLevel;
    private final Vec3 workSpot;
    private final BlockState toolTarget;
    private boolean visiting;
    private boolean declined;
    private boolean failedReturn;

    private FoodVisit(EntityMaid maid, BlockState toolTarget) {
        this.toolTarget = toolTarget;
        maidId = maid.getUUID();
        owner = maid.getOwnerUUID();
        name = maid.getName().getString();
        workLevel = maid.level().dimension();
        workSpot = maid.position();
    }

    static void offer(EntityMaid maid) {
        // Hunger pauses the mining tick before its tool check; resolve food first at the worksite.
        FoodVisit pending = visits.get(maid.getUUID());
        if (pending != null && pending.toolTarget != null && !pending.visiting) visits.remove(maid.getUUID());
        offer(maid, null);
    }

    static void offerTool(EntityMaid maid, BlockState target) {
        offer(maid, target);
    }

    private boolean hasTool(EntityMaid maid) {
        var slots = MaidInventory.carried(maid);
        for (int i = 0; i < slots.getSlots(); i++)
            if (slots.getStackInSlot(i).isCorrectToolForDrops(toolTarget)) return true;
        return false;
    }

    private static void offer(EntityMaid maid, BlockState target) {
        String job = BusyRegistry.current(maid.getUUID());
        if (job == null || BusyRegistry.COMBAT.equals(job) || visits.containsKey(maid.getUUID()) || maid.getOwnerUUID() == null) return;
        ServerPlayer owner = maid.getServer().getPlayerList().getPlayer(maid.getOwnerUUID());
        if (owner == null) return;
        FoodVisit visit = new FoodVisit(maid, target);
        visits.put(visit.maidId, visit);
        VoiceOrders.say(owner, maid, target == null ? "我暂停了" + job + "。可以传送到你身边拿食物，再回这里继续吗？" :
                "我缺一件能采下「" + target.getBlock().getName().getString() + "」的工具。可以传送回来拿，拿到后回这里接着挖吗？（---同意补工具 / ---拒绝补工具）");
    }

    static boolean handle(ServerPlayer player, String body) {
        String[] parts = body.split("\\s+", 2);
        boolean tool = parts[0].endsWith("补工具");
        String kind = tool ? "补工具" : "补粮";
        boolean allow = parts[0].equals("同意" + kind);
        if (!allow && !parts[0].equals("拒绝" + kind)) return false;
        List<FoodVisit> pending = visits.values().stream().filter(v -> v.owner.equals(player.getUUID())
                && (v.toolTarget != null) == tool && !v.visiting && (parts.length == 1 || v.name.equals(parts[1]) || v.maidId.toString().equals(parts[1]))).toList();
        if (pending.size() != 1) {
            player.sendSystemMessage(Component.literal(pending.isEmpty() ? "没有匹配的" + kind + "请求。" : "有多名女仆在等，请在回复后加空格和女仆名或编号：" +
                    pending.stream().map(v -> v.name + " " + v.maidId).toList()));
            return true;
        }
        FoodVisit visit = pending.getFirst();
        if (!allow) {
            visit.declined = true;
            player.sendSystemMessage(Component.literal("[" + visit.name + "] 好，我留在工地等" + (tool ? "工具。" : "食物。")));
            return true;
        }
        ServerLevel level = player.server.getLevel(visit.workLevel);
        if (level == null || !(level.getEntity(visit.maidId) instanceof EntityMaid maid) || !maid.isAlive()
                || !player.getUUID().equals(maid.getOwnerUUID()) || (tool ? !MiningManager.needsTool(maid, visit.toolTarget) || visit.hasTool(maid) : MaidHealing.shortage(maid) == null)) {
            visits.remove(visit.maidId);
            player.sendSystemMessage(Component.literal("这次" + kind + "请求已失效。"));
            return true;
        }
        EntityMaid arrived = move(maid, player.serverLevel(), player.position());
        if (arrived == null) {
            player.sendSystemMessage(Component.literal("你附近没有可用落点，请站到平地后再同意。"));
        } else {
            visit.visiting = true;
            player.sendSystemMessage(Component.literal("[" + visit.name + "] " + (tool ? "我到了，把合适的工具放进我的背包或手里，我就回去继续挖。" : "我到了，请把食物放进我的背包。吃到至少 25% 后我会返回工地。")));
        }
        return true;
    }

    static boolean away(UUID id) {
        FoodVisit visit = visits.get(id);
        return visit != null && visit.visiting;
    }

    static String pendingKind(EntityMaid m) {
        var visit=visits.get(m.getUUID());
        if (visit == null || visit.visiting || visit.declined || !visit.owner.equals(m.getOwnerUUID())) return null;
        return visit.toolTarget == null ? "补粮" : "补工具";
    }

    static void tick(EntityMaid maid) {
        FoodVisit visit = visits.get(maid.getUUID());
        if (visit == null) return;
        if (!visit.visiting) {
            if (visit.toolTarget == null ? maid.getHunger() >= 25 || MaidHealing.hasFood(maid) : !MiningManager.needsTool(maid,visit.toolTarget) || visit.hasTool(maid)) visits.remove(visit.maidId);
            return;
        }
        if (maid.isUsingItem() || maid.tickCount % 10 != 0) return;
        if (visit.toolTarget == null ? maid.getHunger() < 25 : !visit.hasTool(maid)) return;
        ServerLevel level = maid.getServer().getLevel(visit.workLevel);
        var owner = maid.getServer().getPlayerList().getPlayer(visit.owner);
        if (level == null || move(maid, level, visit.workSpot) == null) {
            if (!visit.failedReturn && owner != null) owner.sendSystemMessage(Component.literal("工地附近没有可用落点，任务保持暂停，清出落脚处后会自动返回。"));
            visit.failedReturn = true;
            return;
        }
        visits.remove(visit.maidId);
    }

    private static EntityMaid move(EntityMaid maid, ServerLevel level, Vec3 target) {
        return move(maid,level,target,true);
    }

    static EntityMaid move(EntityMaid maid, ServerLevel level, Vec3 target, boolean pin) {
        BlockPos base = BlockPos.containing(target);
        level.getChunkAt(base);
        for (int dy : new int[]{0, 1, -1}) {
            for (BlockPos pos : BlockPos.withinManhattan(base.above(dy), 2, 0, 2)) {
                Vec3 at = Vec3.atBottomCenterOf(pos);
                var box = maid.getBoundingBox().move(at.subtract(maid.position()));
                if (!level.getWorldBorder().isWithinBounds(pos) || !level.getBlockState(pos.below()).isFaceSturdy(level, pos.below(), net.minecraft.core.Direction.UP)
                        || !level.noCollision(maid, box) || level.containsAnyLiquid(box)) continue;
                maid.getNavigation().stop();
                EntityMaid arrived;
                if (level == maid.level()) {
                    if (!maid.teleportTo(level, at.x, at.y, at.z, Set.of(), maid.getYRot(), maid.getXRot())) return null;
                    arrived = maid;
                } else if (maid.changeDimension(new DimensionTransition(level, at, Vec3.ZERO, maid.getYRot(), maid.getXRot(),
                        DimensionTransition.DO_NOTHING)) instanceof EntityMaid moved) arrived = moved;
                else return null;
                if (pin && MaidConfig.GUARD_FOLLOW_STATE.get()) {
                    arrived.getSchedulePos().setDimension(level.dimension().location());
                    JobStateGuard.pinTo(arrived);
                    arrived.restrictTo(arrived.blockPosition(), 32);
                }
                return arrived;
            }
        }
        return null;
    }

    static void forget(UUID id) { visits.remove(id); }
    static void onLeave(net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide() || !(event.getEntity() instanceof EntityMaid maid)) return;
        var reason = maid.getRemovalReason();
        if (reason == null) return;
        if (reason.shouldDestroy()) {
            forget(maid.getUUID());
            return;
        }
        // Changing dimension is how a visit travels; only a real unload ends it. Nobody ticks an
        // unloaded visitor, so without this her job would stay paused, claimed and chunk-loaded forever.
        if (reason != net.minecraft.world.entity.Entity.RemovalReason.UNLOADED_TO_CHUNK
                && reason != net.minecraft.world.entity.Entity.RemovalReason.UNLOADED_WITH_PLAYER) return;
        FoodVisit visit = visits.get(maid.getUUID());
        if (visit == null || !visit.visiting) return;
        visits.remove(visit.maidId);
        MaidAiToolsMod.LOGGER.info("supply visit ended by unload maid={} kind={}", visit.maidId, visit.toolTarget == null ? "food" : "tool");
        var owner = maid.getServer() == null ? null : maid.getServer().getPlayerList().getPlayer(visit.owner);
        if (owner != null) owner.sendSystemMessage(Component.literal("[" + visit.name + "] 我离开了加载范围，这次"
                + (visit.toolTarget == null ? "补粮" : "补工具") + "和原来的任务先结束了；回到我身边后可以重新吩咐。"));
    }
    static void reset() { visits.clear(); }
}
