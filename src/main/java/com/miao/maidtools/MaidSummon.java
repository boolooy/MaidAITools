package com.miao.maidtools;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * "Come here" over the remote chat channel.
 *
 * Summoning INTERRUPTS whatever she is doing, so it is never done silently while a job is running:
 * the first request returns a confirmation prompt (with the real progress) and only a following
 * "confirm" actually teleports her. Idle maids come immediately.
 *
 * Works through the same chat channel as --, so the reachability rules are identical: she must be
 * an entity in a loaded chunk owned by the player. Maids stored as items or in unloaded chunks
 * cannot be summoned, and the player is told why.
 */
public final class MaidSummon {

    /** How long a confirmation stays valid. */
    private static final long CONFIRM_TICKS = 20 * 60;

    private static final Map<UUID, Pending> PENDING = new ConcurrentHashMap<>();
    static boolean awaitingConfirmation(ServerPlayer owner){
        var pending=PENDING.get(owner.getUUID());
        if(pending==null)return false;
        if(pending.expiresAt()>owner.server.overworld().getGameTime())return true;
        PENDING.remove(owner.getUUID(),pending);return false;
    }
    static boolean awaiting(ServerPlayer owner,EntityMaid maid){
        return awaitingConfirmation(owner) && PENDING.get(owner.getUUID()).maidId().equals(maid.getUUID());
    }

    private record Pending(UUID maidId, String maidName, String jobDescription, long expiresAt) {
    }

    private MaidSummon() {
    }

    static void reset() {
        PENDING.clear();
    }

    /** True when this message is a summon request (and was therefore not forwarded to the LLM). */
    public static boolean isSummonMessage(String text) {
        String t = normalize(text);
        return java.util.Set.of("过来", "到我这", "来我这", "来我身边", "回到我身边", "传送到我",
                "tp到我", "t到我", "召唤", "come here", "come to me", "tp to me", "teleport to me").contains(t);
    }

    public static boolean isConfirmMessage(String text) {
        String t = normalize(text);
        return t.equals("确认") || t.equals("确定") || t.equals("是") || t.equals("好的") || t.equals("好")
                || t.equals("可以") || t.equals("继续") || t.equals("confirm") || t.equals("yes")
                || t.equals("y") || t.equals("ok");
    }

    public static boolean isCancelMessage(String text) {
        String t = normalize(text);
        return t.equals("取消") || t.equals("算了") || t.equals("不用了") || t.equals("先别来")
                || t.equals("cancel") || t.equals("no") || t.equals("n");
    }

    /**
     * Handles a summon request.
     *
     * @param maid chosen target (already checked reachable & owned)
     */
    public static void request(ServerPlayer player, EntityMaid maid) {
        String running = TaskStatus.describe(maid.getUUID());
        if (MiningSupplies.active(maid)) running = MiningSupplies.status(maid);
        if (running != null && !MaidConfig.SUMMON_WITHOUT_CONFIRM.get()) {
            if(awaitingConfirmation(player) && !awaiting(player,maid)){tell(player,"请先处理上一位女仆的召唤：---#召唤+ 确认，---#召唤- 取消。");return;}
            PENDING.put(player.getUUID(), new Pending(maid.getUUID(), maid.getName().getString(),
                    running, player.server.overworld().getGameTime() + CONFIRM_TICKS));
            tell(player, maid.getName().getString() + " 正在执行任务：" + running);
            tell(player, "召唤她会【打断这个任务】并传送到你身边。回复 ---#召唤+ 继续，---#召唤- 放弃。");
            return;
        }
        perform(player, maid);
    }

    /** Handles "---确认": teleports the previously requested maid. */
    public static boolean confirm(ServerPlayer player) {
        if (!awaitingConfirmation(player)) return false;
        Pending pending = PENDING.remove(player.getUUID());
        if (pending == null) {
            return false;
        }
        EntityMaid maid = find(player, pending.maidId());
        if (maid == null) {
            tell(player, "召唤失败：" + pending.maidName() + " 现在不在已加载区块内（可能被收回了）。");
            return true;
        }
        perform(player, maid);
        return true;
    }

    /** Handles "---取消". */
    public static boolean cancel(ServerPlayer player) {
        Pending pending = PENDING.remove(player.getUUID());
        if (pending == null) {
            return false;
        }
        tell(player, "好的，" + pending.maidName() + " 继续手头的工作。");
        return true;
    }

    /** Does the actual interrupt + teleport. */
    public static void perform(ServerPlayer player, EntityMaid maid) {
        try {
            String wasDoing = TaskStatus.describe(maid.getUUID());
            if (MiningSupplies.cancel(maid)) wasDoing = "下矿备货";
            // Stop every kind of job first: this releases the busy claim, restores her follow /
            // schedule state and drops the chunk ticket, so she does not teleport back mid-summon.
            MiningManager.stop(maid);
            MountedTravel.stop(maid);
            MaidSocial.stopGuide(maid);
            FarmPlots.stop(maid);
            CombatManager.stop(maid);
            CollectManager.stop(maid);
            SmeltManager.stop(maid);
            StationManager.stop(maid);
            maid.getNavigation().stop();
            maid.setTarget(null);

            ServerLevel from = (ServerLevel) maid.level();
            ServerLevel destinationLevel = (ServerLevel) player.level();
            Vec3 destination = safeSpot(player);
            if (maid.level() != player.level()) {
                // 1.21 cross-dimension travel uses DimensionTransition (ITeleporter is gone).
                maid.changeDimension(new net.minecraft.world.level.portal.DimensionTransition(
                        destinationLevel, destination, Vec3.ZERO, player.getYRot(), 0.0f,
                        net.minecraft.world.level.portal.DimensionTransition.DO_NOTHING));
            } else {
                maid.teleportTo(destinationLevel, destination.x, destination.y, destination.z,
                        java.util.Set.of(), player.getYRot(), 0.0f);
            }
            // After the summon she should stay with you, not walk back to a Home-mode anchor.
            if (maid.isHomeModeEnable()) {
                maid.setHomeModeEnable(false);
            }
            maid.clearRestriction();

            Level level = player.level();
            if (level instanceof ServerLevel serverLevel) {
                serverLevel.sendParticles(ParticleTypes.PORTAL, destination.x, destination.y + 1,
                        destination.z, 40, 0.4, 0.8, 0.4, 0.1);
                serverLevel.playSound(null, BlockPos.containing(destination),
                        SoundEvents.ENDERMAN_TELEPORT, SoundSource.NEUTRAL, 0.8f, 1.0f);
            }
            MaidAiToolsMod.LOGGER.info("summon player={} maid={} from={} interrupted={}",
                    player.getGameProfile().getName(), maid.getUUID(), from.dimension(), wasDoing != null);
            tell(player, maid.getName().getString() + " 已传送到你身边。"
                    + (wasDoing == null ? "" : "（已中断：" + wasDoing + "）"));
        } catch (Exception exception) {
            MaidAiToolsMod.LOGGER.warn("summon failed: {}", exception.toString());
            tell(player, "召唤失败：" + exception.getMessage());
        }
    }

    /** Picks a spot next to the player that she will not suffocate or fall from. */
    private static Vec3 safeSpot(ServerPlayer player) {
        BlockPos base = player.blockPosition();
        ServerLevel level = (ServerLevel) player.level();
        for (BlockPos pos : new BlockPos[]{base, base.north(), base.south(), base.east(), base.west(),
                base.north(2), base.south(2), base.east(2), base.west(2)}) {
            if (level.getBlockState(pos).getCollisionShape(level, pos).isEmpty()
                    && level.getBlockState(pos.above()).getCollisionShape(level, pos.above()).isEmpty()
                    && !level.getBlockState(pos.below()).getCollisionShape(level, pos.below()).isEmpty()) {
                return Vec3.atBottomCenterOf(pos);
            }
        }
        return player.position();
    }

    private static EntityMaid find(ServerPlayer player, UUID maidId) {
        for (ServerLevel level : player.getServer().getAllLevels()) {
            if (level.getEntity(maidId) instanceof EntityMaid maid
                    && maid.isAlive() && !maid.isRemoved()
                    && player.getUUID().equals(maid.getOwnerUUID())) {
                return maid;
            }
        }
        return null;
    }

    private static String normalize(String text) {
        return text == null ? "" : text.trim().toLowerCase(Locale.ROOT).replace("，", "").replace("。", "");
    }


    private static void tell(ServerPlayer player, String text) {
        player.sendSystemMessage(Component.literal("[远程女仆] " + text));
    }
}
