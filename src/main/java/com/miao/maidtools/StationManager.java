package com.miao.maidtools;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Watches brewing stands the maid filled so the finished potions can be moved into her backpack.
 * Brewing takes 400 ticks; the tool returns immediately and this manager reports when it is done.
 */
public final class StationManager {

    private static final Logger LOGGER = LogManager.getLogger("maid_ai_tools");
    private static final Map<UUID, BrewJob> JOBS = new ConcurrentHashMap<>();

    private StationManager() {
    }

    /** A brewing chain: stage 1 (e.g. nether wart) then stage 2 (e.g. golden carrot). */
    private static final class BrewJob {
        UUID teamStep;
        String potion;
        final ResourceKey<Level> dimension;
        final BlockPos stand;
        final List<net.minecraft.world.item.Item> stages;
        int slots;
        int stage;
        long deadline;
        final String label;
        JobStateGuard guard;

        BrewJob(ResourceKey<Level> dimension, BlockPos stand, List<net.minecraft.world.item.Item> stages,
                String label) {
            this.dimension = dimension;
            this.stand = stand;
            this.stages = stages;
            this.label = label;
        }
    }

    /** @return null when the watch started, otherwise a message for the model (she is busy). */
    public static String watch(EntityMaid maid, BlockPos stand, List<net.minecraft.world.item.Item> stages, int slots) {
        String busy = BusyRegistry.tryClaim(maid.getUUID(), BusyRegistry.BREW);
        if (busy != null) {
            return busy;
        }
        BrewJob job = new BrewJob(maid.level().dimension(), stand, stages,
                stages.get(stages.size() - 1).getDescription().getString());
        job.deadline = maid.level().getGameTime() + 400 + 1200;
        job.slots = slots;
        job.guard = JobStateGuard.acquire(maid);
        MaidHealing.worked(maid);
        JOBS.put(maid.getUUID(), job);
        return null;
    }

    public static boolean inUse(ServerLevel level,BlockPos pos) {
        return JOBS.values().stream().anyMatch(j->j.dimension.equals(level.dimension()) && j.stand.equals(pos));
    }
    public static boolean nearbyStandBusy(EntityMaid maid) {
        var pos=maid.blockPosition();
        return JOBS.values().stream().anyMatch(j -> j.dimension.equals(maid.level().dimension()) &&
                Math.abs(j.stand.getX()-pos.getX())<=8 && Math.abs(j.stand.getY()-pos.getY())<=4 && Math.abs(j.stand.getZ()-pos.getZ())<=8);
    }
    public static void linkTeamStep(EntityMaid m,UUID token,String potion) {
        var job=JOBS.get(m.getUUID()); job.teamStep=token; job.potion=potion;
    }
    static boolean hasTeamStep(EntityMaid m,UUID token) {
        var job=JOBS.get(m.getUUID()); return job!=null && token.equals(job.teamStep);
    }
    static boolean matchesPotion(ItemStack stack,String id) {
        var contents=stack.get(net.minecraft.core.component.DataComponents.POTION_CONTENTS);
        return stack.is(net.minecraft.world.item.Items.POTION) && contents!=null && contents.potion().flatMap(h->h.unwrapKey()).map(k->k.location().toString().equals(id)).orElse(false);
    }
    public static boolean stop(EntityMaid maid) {
        BrewJob job = JOBS.get(maid.getUUID());
        if (job == null) {
            return false;
        }
        end(maid.level().getServer(), job, maid.getUUID());
        return true;
    }

    public static void cancelAll(MinecraftServer server, String reason) {
        for (Map.Entry<UUID, BrewJob> entry : Map.copyOf(JOBS).entrySet()) {
            end(server, entry.getValue(), entry.getKey());
        }
    }

    /** Removes the job, releases the claim and restores her state (never throws). */
    private static void end(MinecraftServer server, BrewJob job, UUID maidId) {
        if (!JOBS.remove(maidId, job)) {
            return;
        }
        BusyRegistry.release(maidId, BusyRegistry.BREW);
        EntityMaid maid = null;
        if (server != null) {
            ServerLevel level = server.getLevel(job.dimension);
            if (level != null && level.getEntity(maidId) instanceof EntityMaid found) {
                maid = found;
            }
        }
        if (job.guard != null) {
            job.guard.release(server, maid);
        }
    }

    public static boolean isBusy(UUID maidId) {
        return JOBS.containsKey(maidId);
    }

    /** Human-readable progress for the task_status tool and /maidtools status. */
    public static String describe(UUID maidId) {
        BrewJob job = JOBS.get(maidId);
        if (job == null) {
            return null;
        }
        return String.format("炼药 %s：第 %d/%d 阶段（当前材料 %s），炼药台位于 %s",
                job.label, job.stage + 1, job.stages.size(),
                job.stages.get(job.stage).getDescription().getString(), job.stand.toShortString());
    }

    public static void onServerTick(MinecraftServer server) {
        if (JOBS.isEmpty()) {
            return;
        }
        for (Map.Entry<UUID, BrewJob> entry : Map.copyOf(JOBS).entrySet()) {
            UUID maidId = entry.getKey();
            BrewJob job = entry.getValue();
            if (FoodVisit.away(maidId)) {
                job.deadline++;
                continue;
            }
            ServerLevel level = server.getLevel(job.dimension);
            if (level == null) {
                end(server, job, maidId);
                continue;
            }
            if (!(level.getBlockEntity(job.stand) instanceof BrewingStandBlockEntity stand)) {
                end(server, job, maidId);
                continue;
            }
            EntityMaid maid = level.getEntity(maidId) instanceof EntityMaid found ? found : null;
            if (maid == null || !maid.isAlive()) {
                end(server, job, maidId);
                continue;
            }
            if (MaidHealing.shortage(maid) != null) {
                job.deadline++;
                continue;
            }
            if (job.guard != null) {
                job.guard.tick(maid);
            }
            if (level.getGameTime() % 10 == 0) {
                JobStateGuard.pinTo(maid);
            }
            boolean finished = isBrewFinished(stand);
            boolean timeout = level.getGameTime() > job.deadline;
            if (!finished && !timeout) {
                continue;
            }
            if (finished && job.stage + 1 < job.stages.size()) {
                // Continue the chain in place: put the brewed potions back and add the next ingredient.
                boolean refilled = refillStand(level, maid, stand, job.stages.get(job.stage + 1));
                if (refilled) {
                    MaidHealing.worked(maid);
                    job.stage++;
                    job.deadline = level.getGameTime() + 400 + 1200;
                    LOGGER.info("brew stage {} maid={} ingredient={}", job.stage, maidId,
                            job.stages.get(job.stage));
                    continue;
                }
            }
            end(server, job, maidId);
            int moved = 0;
            for (int slot = 0; slot < 3; slot++) {
                if ((job.slots & (1 << slot)) == 0) continue;
                ItemStack stack = stand.getItem(slot);
                if (stack.isEmpty()) {
                    continue;
                }
                if (finished) {
                    if (job.teamStep!=null && matchesPotion(stack,job.potion)) TeamOrder.progress(maid,job.teamStep,stack.getCount());
                    TaskOutput.give(maid, stack.copy());
                    stand.setItem(slot, ItemStack.EMPTY);
                    moved++;
                } else {
                    var rest = net.neoforged.neoforge.items.ItemHandlerHelper.insertItemStacked(maid.getMaidInv(), stack.copy(), false);
                    moved += stack.getCount() - rest.getCount();
                    stand.setItem(slot, rest);
                }
            }
            String message = finished
                    ? "药水炼好了：" + moved + " 瓶已收取。"
                    : "炼药超时了（可能缺燃料或材料），取回 " + moved + " 瓶。";
            LOGGER.info("brew done maid={} stand={} moved={} finished={}", maidId, job.stand, moved, finished);
            if (job.teamStep!=null) TeamOrder.endReason(maid,job.teamStep,!finished?message:job.stage+1<job.stages.size()?"未能装入下一阶段材料："+job.stages.get(job.stage+1).getDescription().getString():"收取的指定药水数量不足");
            else if (!finished) TaskStatus.askOwner(maid,message + " 请检查酿造台的燃料和材料。");
            else if (job.stage + 1 < job.stages.size()) TaskStatus.askOwner(maid,"下一步没能装料，请检查酿造台和背包里的材料。");
        }
    }

    /** Puts the just-brewed potions and the next ingredient back into the stand. */
    private static boolean refillStand(ServerLevel level, EntityMaid maid, BrewingStandBlockEntity stand,
            net.minecraft.world.item.Item nextIngredient) {
        try {
            var inv = MaidInventory.carried(maid);
            int bottles = 0;
            for (int slot = 0; slot < 3; slot++) {
                if (!stand.getItem(slot).isEmpty()) {
                    bottles++;
                    continue;
                }
            }
            if (bottles == 0) {
                return false;
            }
            int ingredientSlot = -1;
            for (int i = 0; i < inv.getSlots(); i++) {
                if (inv.getStackInSlot(i).getItem() == nextIngredient) {
                    ingredientSlot = i;
                    break;
                }
            }
            if (ingredientSlot < 0) {
                return false;
            }
            stand.setItem(3, inv.extractItem(ingredientSlot, 1, false));
            if (stand.getItem(4).isEmpty() && stand.saveWithoutMetadata(level.registryAccess()).getByte("Fuel")==0) {
                for (int i = 0; i < inv.getSlots(); i++) {
                    if (inv.getStackInSlot(i).is(net.minecraft.world.item.Items.BLAZE_POWDER)) {
                        stand.setItem(4, inv.extractItem(i, 1, false));
                        break;
                    }
                }
            }
            stand.setChanged();
            return true;
        } catch (Exception exception) {
            LOGGER.warn("brew refill failed: {}", exception.getMessage());
            return false;
        }
    }

    private static boolean isBrewFinished(BrewingStandBlockEntity stand) {
        try {
            var tag = stand.saveWithoutMetadata(stand.getLevel().registryAccess());
            short brewTime = tag.getShort("BrewTime");
            return brewTime <= 0 && stand.getItem(3).isEmpty();
        } catch (Exception exception) {
            LOGGER.warn("could not read brew progress at {}: {}", stand.getBlockPos(), exception.toString());
            return false;
        }
    }
}
