package com.miao.maidtools;

import net.neoforged.neoforge.items.IItemHandlerModifiable;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import java.util.Comparator;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.entity.animal.Bucketable;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BeehiveBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LayeredCauldronBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.items.ItemStackHandler;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Job-driven version of the special collection actions: highlight the target, walk to it, collect,
 * repeat until the requested count is reached.
 */
public final class CollectManager {

    private static final Logger LOGGER = LogManager.getLogger("maid_ai_tools");
    private static final Map<UUID, Job> JOBS = new ConcurrentHashMap<>();


    private CollectManager() {
    }

    private static final class Job {
        final UUID maidId;
        final ResourceKey<Level> dimension;
        String kind;
        String thenKind;
        int thenCount;
        final int radius;
        int remaining;
        int collected;
        long ticks;
        int moveTicks;
        int stuckTicks;
        double bestDistSq = Double.MAX_VALUE;
        BlockPos block;
        BlockPos stand;
        final WaterRoute water=new WaterRoute();
        final java.util.Set<BlockPos> rejected=new java.util.HashSet<>();
        UUID entityId;
        JobStateGuard guard;

        Job(UUID maidId, ResourceKey<Level> dimension, String kind, int radius, int remaining) {
            this.maidId = maidId;
            this.dimension = dimension;
            this.kind = kind;
            this.radius = radius;
            this.remaining = remaining;
        }
    }

    public static boolean stop(EntityMaid maid) {
        Job job = JOBS.get(maid.getUUID());
        if (job == null) {
            return false;
        }
        var server = maid.level().getServer();
        if (server != null) {
            finish(server, job, "好，我停下了。");
        } else {
            JOBS.remove(maid.getUUID());
            BusyRegistry.release(maid.getUUID(), BusyRegistry.COLLECT);
        }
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
        return String.format("采集 %s：已采 %d 个，剩 %d 个，用时 %.0f 秒%s", job.kind, job.collected,
                job.remaining, job.ticks / 20.0,
                job.thenKind == null ? "" : "（之后接着做 " + job.thenKind + "）");
    }

    /** @return null when the job started, otherwise a short explanation for the model. */
    public static String start(EntityMaid maid, String kind, int radius, int count) {
        if (!(maid.level() instanceof ServerLevel level)) {
            return "现在没法采集。";
        }
        String busy = BusyRegistry.tryClaim(maid.getUUID(), BusyRegistry.COLLECT);
        if (busy != null) {
            return busy;
        }
        String hurt = MaidHealing.refuseReason(maid);
        if (hurt != null) {
            return fail(maid, hurt);
        }
        // Prerequisite chaining: catching a fish needs a FILLED water bucket. If she only has an
        // empty bucket, fill it first and then continue with the original request.
        String followUp = null;
        int followCount = 0;
        if (kind.equals("fish_bucket") && findItem(MaidInventory.carried(maid), Items.WATER_BUCKET) < 0) {
            if (findItem(MaidInventory.carried(maid), Items.BUCKET) < 0) {
                return fail(maid, "装鱼需要水桶：背包里既没有水桶也没有空桶。");
            }
            followUp = "fish_bucket";
            followCount = Math.max(1, Math.min(16, count));
            kind = "water_bucket";
            count = 1;
        }
        Item container = containerFor(kind);
        if (container == null) {
            return fail(maid, "不认识的采集类型：" + kind);
        }
        if (findItem(MaidInventory.carried(maid), container) < 0) {
            return fail(maid, "背包里没有 " + container.getDescription().getString() + "。");
        }
        if (pick(level, maid, kind, radius) == null) {
            return fail(maid, "附近没有可采集的目标（" + kind + "，半径 " + radius + " 格）。");
        }
        Job created = new Job(maid.getUUID(), level.dimension(), kind, radius,
                Math.max(1, Math.min(16, count)));
        created.thenKind = followUp;
        created.thenCount = followCount;
        created.guard = JobStateGuard.acquire(maid);
        JOBS.put(maid.getUUID(), created);
        LOGGER.info("collect job start maid={} kind={} count={} radius={}", maid.getUUID(), kind, count, radius);
        return null;
    }

    /** Refuses the request: the claim must be released or she would stay "busy" forever. */
    private static String fail(EntityMaid maid, String message) {
        BusyRegistry.release(maid.getUUID(), BusyRegistry.COLLECT);
        return message;
    }

    public static void cancelAll(MinecraftServer server, String reason) {
        for (Job job : java.util.List.copyOf(JOBS.values())) {
            finish(server, job, reason);
        }
    }

    public static void onServerTick(MinecraftServer server) {
        if (JOBS.isEmpty()) {
            return;
        }
        for (Job job : java.util.List.copyOf(JOBS.values())) {
            try {
                tick(server, job);
            } catch (Exception exception) {
                LOGGER.error("collect job failed", exception);
                finish(server, job, "采集时出错：" + exception.getMessage());
            }
        }
    }

    private static void tick(MinecraftServer server, Job job) {
        if (FoodVisit.away(job.maidId)) return;
        ServerLevel level = server.getLevel(job.dimension);
        if (level == null) {
            finish(server, job, "这个维度不存在了。");
            return;
        }
        EntityMaid maid = level.getEntity(job.maidId) instanceof EntityMaid found ? found : null;
        if (maid == null || !maid.isAlive()) {
            finish(server, job, "我不在那边了，停止采集。");
            return;
        }
        if(maid.isInWater() && !job.kind.equals("fish_bucket")) {
            job.guard.tick(maid);
            if(!job.water.swim(maid,job.stand!=null?job.stand:maid.getOwner()!=null?maid.getOwner().blockPosition():maid.blockPosition()))
                finish(server,job,"找不到可达岸边，先停止采集。");
            return;
        }
        job.water.clear();
        if (MaidHealing.shortage(maid) != null) {
            maid.getNavigation().stop();
            return;
        }
        if (job.guard != null) {
            job.guard.tick(maid);
        }
        if (job.ticks % 10 == 0) {
            JobStateGuard.pinTo(maid);
        }
        MaidHealing.tick(maid);
        if (++job.ticks > MaidConfig.collectMaxTicks()) {
            finish(server, job, "采集超时，先停下（已采到 " + job.collected + " 个）。");
            return;
        }
        if (job.remaining <= 0) {
            if (job.thenKind != null) {
                // Prerequisite finished: continue with the original request.
                LOGGER.info("collect chain maid={} {} -> {}", job.maidId, job.kind, job.thenKind);
                job.kind = job.thenKind;
                job.remaining = job.thenCount;
                job.thenKind = null;
                job.block = null;
                job.entityId = null;
                return;
            }
            finish(server, job, "采集完成：共 " + job.collected + " 个。");
            return;
        }
        if (job.block == null && job.entityId == null) {
            Target target = pick(level, maid, job.kind, job.radius,job.rejected);
            if (target == null) {
                finish(server, job, job.collected > 0
                        ? "附近的可采集目标已经没有了（共采到 " + job.collected + " 个）。"
                        : "附近没有可采集的目标。");
                return;
            }
            job.block = target.block();
            job.stand = null;
            job.entityId = target.entityId();
            job.moveTicks = 0;
            job.stuckTicks = 0;
            job.bestDistSq = Double.MAX_VALUE;
        }

        Vec3 targetPos;
        double reach;
        if (job.block != null) {
            targetPos = Vec3.atCenterOf(job.block);
            reach = 4.5;
            if (job.ticks % 10 == 0) {
                TargetHighlighter.highlight(level, job.block);
            }
        } else {
            Entity entity = level.getEntity(job.entityId);
            if (entity == null || !entity.isAlive()) {
                job.entityId = null;
                return;
            }
            targetPos = entity.position();
            reach = 3.5;
            if (job.ticks % 10 == 0) {
                TargetHighlighter.highlight(level, entity.blockPosition());
            }
        }

        double distSq = maid.position().distanceToSqr(targetPos);
        if(job.block!=null && (distSq>reach*reach || !visible(level,maid,maid.getEyePosition(),job.block))) {
            if(job.moveTicks++%15==0) {
                var goals=new java.util.HashSet<BlockPos>();
                for(var cell:BlockPos.betweenClosed(job.block.offset(-4,-3,-4),job.block.offset(4,3,4))) {
                    var feet=Vec3.atBottomCenterOf(cell);
                    if(feet.distanceToSqr(targetPos)>18 || !WaterRoute.dry(level,cell) || cell.equals(maid.blockPosition()))continue;
                    if(visible(level,maid,feet.add(0,maid.getEyeHeight(),0),job.block)) goals.add(cell.immutable());
                }
                var path=WaterRoute.landPath(maid,goals);
                if(path==null || !maid.getNavigation().moveTo(path,1)) {reject(job,maid);return;}
                job.stand=path.getTarget();
                maid.getBrain().setMemory(MemoryModuleType.WALK_TARGET,new WalkTarget(job.stand,1f,0));
            }
            if(job.stand!=null){
                double d=maid.position().distanceTo(Vec3.atBottomCenterOf(job.stand));
                if(d<job.bestDistSq-.2){job.bestDistSq=d;job.stuckTicks=0;}
                else if(++job.stuckTicks>100)reject(job,maid);
            }
            return;
        }
        if (distSq > reach * reach) {
            walkTo(job, level, maid, targetPos);
            return;
        }
        maid.getNavigation().stop();
        maid.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
        Result result = perform(level, maid, job);
        if (result == null) {
            return;   // waiting (e.g. no container left) - keep trying
        }
        if (!result.success()) {
            TaskStatus.askOwner(maid,result.message()+" 请检查容器或更换目标后再让我采集。");
            finish(server, job, result.message());
            return;
        }
        MaidHealing.worked(maid);
        PersonalTaste.practice(maid,BusyRegistry.COLLECT,1);
        if(job.thenKind==null)job.collected++;
        job.remaining--;
        job.block = null;
        job.entityId = null;
        if (job.remaining <= 0 && job.thenKind==null) {
            finish(server, job, "采集完成：共 " + job.collected + " 个" + result.itemName()
                    + "。");
        }
    }

    private static boolean visible(ServerLevel level,EntityMaid m,Vec3 eyes,BlockPos target){
        var hit=level.clip(new net.minecraft.world.level.ClipContext(eyes,Vec3.atCenterOf(target),
                net.minecraft.world.level.ClipContext.Block.COLLIDER,net.minecraft.world.level.ClipContext.Fluid.NONE,m));
        return hit.getType()==net.minecraft.world.phys.HitResult.Type.MISS || target.equals(hit.getBlockPos());
    }

    private static void reject(Job job,EntityMaid m){
        job.rejected.add(job.block);job.block=null;job.stand=null;
        m.getNavigation().stop();m.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
        if(job.rejected.size()>=16)finish(m.getServer(),job,"尝试多个目标都没有安全站位，先停止采集。");
    }

    private static void walkTo(Job job, ServerLevel level, EntityMaid maid, Vec3 targetPos) {
        var navigation = maid.getNavigation();
        try {
            maid.getBrain().setMemory(MemoryModuleType.WALK_TARGET,
                    new WalkTarget(targetPos, 1.0F, 1));
        } catch (Exception ignored) {
            // memory write may fail during transitions
        }
        if (job.moveTicks % 10 == 0 || navigation.isDone()) {
            BlockPos pos = BlockPos.containing(targetPos);
            net.minecraft.world.level.pathfinder.Path path = navigation.createPath(pos, 1);
            if (path != null && isCliffSafe(path)) {
                navigation.moveTo(path, 1.0);
            } else {
                try {
                    maid.getMoveControl().setWantedPosition(targetPos.x, targetPos.y, targetPos.z, 1.0);
                } catch (Exception ignored) {
                    // stuck detection below handles it
                }
            }
        }
        job.moveTicks++;
        double distSq = maid.position().distanceToSqr(targetPos);
        if (distSq < job.bestDistSq - 0.25) {
            job.bestDistSq = distSq;
            job.stuckTicks = 0;
        } else if (++job.stuckTicks > 240) {
            finish(maid.level().getServer(), job, "过不去（被挡住或够不着），先停下。");
        }
    }

    private static boolean isCliffSafe(net.minecraft.world.level.pathfinder.Path path) {
        int count = path.getNodeCount();
        if (count <= 1) {
            return true;
        }
        var previous = path.getNode(0);
        for (int i = 1; i < count; i++) {
            var node = path.getNode(i);
            if (node.y - previous.y < -1) {
                return false;
            }
            previous = node;
        }
        return true;
    }

    private record Target(BlockPos block, UUID entityId) {
    }

    private record Result(boolean success, Item output, String message) {
        static Result ok(Item item, String message, String itemName) {
            return new Result(true, item, message + "|" + itemName);
        }

        static Result fail(String message) {
            return new Result(false, Items.AIR, message);
        }

        String itemName() {
            return message.contains("|") ? message.substring(message.indexOf('|') + 1) : "";
        }
    }

    private static Target pick(ServerLevel level, EntityMaid maid, String kind, int radius) {
        return pick(level,maid,kind,radius,java.util.Set.of());
    }
    private static Target pick(ServerLevel level, EntityMaid maid, String kind, int radius,java.util.Set<BlockPos> rejected) {
        BlockPos center = maid.blockPosition();
        if (kind.equals("fish_bucket")) {
            AABB box = maid.getBoundingBox().inflate(radius);
            Entity entity = level.getEntitiesOfClass(Entity.class, box,
                            candidate -> candidate instanceof Bucketable
                                    && bucketItemFor(candidate.getType()) != null)
                    .stream()
                    .min(Comparator.comparingDouble(maid::distanceToSqr))
                    .orElse(null);
            return entity == null ? null : new Target(null, entity.getUUID());
        }
        if (kind.equals("dragon_breath")) {
            AreaEffectCloud cloud = level.getEntitiesOfClass(AreaEffectCloud.class,
                            maid.getBoundingBox().inflate(radius)).stream()
                    .min(Comparator.comparingDouble(maid::distanceToSqr))
                    .orElse(null);
            return cloud == null ? null : new Target(null, cloud.getUUID());
        }
        BlockPos pos = findBlock(level, center, radius, state -> matches(kind, state),rejected);
        return pos == null ? null : new Target(pos, null);
    }

    private static boolean matches(String kind, BlockState state) {
        return switch (kind) {
            case "water_bottle" -> state.is(Blocks.WATER) && state.getFluidState().isSource()
                    || state.getBlock() == Blocks.WATER_CAULDRON;
            case "lava_bucket" -> state.is(Blocks.LAVA) && state.getFluidState().isSource();
            case "water_bucket" -> state.is(Blocks.WATER) && state.getFluidState().isSource();
            case "powder_snow_bucket" -> state.getBlock() == Blocks.POWDER_SNOW;
            case "honey_bottle" -> state.getBlock() instanceof BeehiveBlock
                    && state.hasProperty(BeehiveBlock.HONEY_LEVEL)
                    && state.getValue(BeehiveBlock.HONEY_LEVEL) >= 5;
            case "dragon_breath" -> false;   // entity based, handled by pick()
            default -> false;
        };
    }

    private static Result perform(ServerLevel level, EntityMaid maid, Job job) {
        var inv = MaidInventory.carried(maid);
        Item container = containerFor(job.kind);
        int slot = container == null ? -1 : findItem(inv, container);
        if (job.kind.equals("dragon_breath")) {
            AreaEffectCloud cloud = findCloud(level, maid, job);
            if (cloud == null) {
                return null;
            }
            if (slot < 0) {
                return Result.fail("背包里没有玻璃瓶。");
            }
            if (cloud.getRadius() < 0.5F) {
                cloud.discard();
            } else {
                cloud.setRadius(cloud.getRadius() - 1.0F);
            }
            inv.extractItem(slot, 1, false);
            TaskOutput.give(maid, new ItemStack(Items.DRAGON_BREATH));
            return Result.ok(Items.DRAGON_BREATH, "收了一瓶龙息。", "龙息");
        }
        if (job.kind.equals("fish_bucket")) {
            Entity entity = level.getEntity(job.entityId);
            if (entity == null) {
                return null;
            }
            Item bucket = bucketItemFor(entity.getType());
            if (bucket == null) {
                return Result.fail("这只生物装不进桶里。");
            }
            if (slot < 0) {
                return Result.fail("背包里没有水桶。");
            }
            inv.extractItem(slot, 1, false);
            String name = entity.getType().getDescription().getString();
            entity.discard();
            TaskOutput.give(maid, new ItemStack(bucket));
            return Result.ok(bucket, "抓了 " + name + "。", name);
        }
        BlockPos pos = job.block;
        if (pos == null) {
            return null;
        }
        BlockState state = level.getBlockState(pos);
        if (!matches(job.kind, state) || PlacedBlockTracker.isPlayerPlaced(level.dimension(),pos)) {
            job.block = null;
            return null;
        }
        if (slot < 0) {
            return Result.fail("背包里没有对应的容器。");
        }
        switch (job.kind) {
            case "water_bottle" -> {
                if (state.getBlock() == Blocks.WATER_CAULDRON) {
                    int cauldronLevel = state.getValue(LayeredCauldronBlock.LEVEL);
                    level.setBlock(pos, cauldronLevel <= 1 ? Blocks.CAULDRON.defaultBlockState()
                            : state.setValue(LayeredCauldronBlock.LEVEL, cauldronLevel - 1), 3);
                }
                inv.extractItem(slot, 1, false);
                // Must carry POTION_CONTENTS(potion=water); a bare POTION stack renders as the
                // "uncraftable potion" and cannot be used for brewing.
                ItemStack bottle = net.minecraft.world.item.alchemy.PotionContents.createItemStack(
                        Items.POTION, net.minecraft.world.item.alchemy.Potions.WATER);
                TaskOutput.give(maid, bottle);
                return Result.ok(Items.POTION, "装了一瓶水。", "水瓶");
            }
            case "water_bucket", "lava_bucket" -> {
                boolean lava = job.kind.equals("lava_bucket");
                if(!level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3))return Result.fail("液源没有取出。");
                inv.extractItem(slot, 1, false);
                Item bucket = lava ? Items.LAVA_BUCKET : Items.WATER_BUCKET;
                if (job.thenKind != null) giveToMaid(level, maid, new ItemStack(bucket));
                else TaskOutput.give(maid, new ItemStack(bucket));
                return Result.ok(bucket, lava ? "打了一桶岩浆。" : "打了一桶水。",
                        lava ? "岩浆桶" : "水桶");
            }
            case "powder_snow_bucket" -> {
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
                inv.extractItem(slot, 1, false);
                TaskOutput.give(maid, new ItemStack(Items.POWDER_SNOW_BUCKET));
                return Result.ok(Items.POWDER_SNOW_BUCKET, "装了一桶细雪。", "细雪桶");
            }
            case "honey_bottle" -> {
                level.setBlock(pos, state.setValue(BeehiveBlock.HONEY_LEVEL, 0), 3);
                inv.extractItem(slot, 1, false);
                TaskOutput.give(maid, new ItemStack(Items.HONEY_BOTTLE));
                return Result.ok(Items.HONEY_BOTTLE, "装了一瓶蜂蜜。", "蜂蜜瓶");
            }
            default -> {
                return Result.fail("不认识的采集类型。");
            }
        }
    }

    private static AreaEffectCloud findCloud(ServerLevel level, EntityMaid maid, Job job) {
        if (job.block != null) {
            return null;
        }
        return level.getEntitiesOfClass(AreaEffectCloud.class, maid.getBoundingBox().inflate(job.radius))
                .stream()
                .min(Comparator.comparingDouble(maid::distanceToSqr))
                .orElse(null);
    }

    private static void giveToMaid(ServerLevel level, EntityMaid maid, ItemStack stack) {
        ItemStackHandler inv = maid.getMaidInv();
        ItemStack rest = stack;
        for (int slot = 0; slot < inv.getSlots() && !rest.isEmpty(); slot++) {
            rest = inv.insertItem(slot, rest, false);
        }
        if (!rest.isEmpty()) {
            net.minecraft.world.level.block.Block.popResource(level, maid.blockPosition(), rest);
        }
    }

    private static void finish(MinecraftServer server, Job job, String message) {
        if (!JOBS.remove(job.maidId, job)) {
            return;
        }
        BusyRegistry.release(job.maidId, BusyRegistry.COLLECT);
        EntityMaid maid = null;
        try {
            ServerLevel level = server.getLevel(job.dimension);
            if (level != null && level.getEntity(job.maidId) instanceof EntityMaid found) {
                maid = found;
            }
        } catch (Exception ignored) {
        }
        if (job.guard != null) {
            job.guard.release(server, maid);
        }
        LOGGER.info("collect job finish maid={} collected={} msg={}", job.maidId, job.collected, message);
    }

    private static Item containerFor(String kind) {
        return switch (kind) {
            case "water_bottle", "dragon_breath", "honey_bottle" -> Items.GLASS_BOTTLE;
            case "fish_bucket" -> Items.WATER_BUCKET;
            case "water_bucket", "lava_bucket", "powder_snow_bucket" -> Items.BUCKET;
            default -> null;
        };
    }

    private static Item bucketItemFor(EntityType<?> type) {
        if (type == EntityType.COD) {
            return Items.COD_BUCKET;
        }
        if (type == EntityType.SALMON) {
            return Items.SALMON_BUCKET;
        }
        if (type == EntityType.TROPICAL_FISH) {
            return Items.TROPICAL_FISH_BUCKET;
        }
        if (type == EntityType.PUFFERFISH) {
            return Items.PUFFERFISH_BUCKET;
        }
        if (type == EntityType.TADPOLE) {
            return Items.TADPOLE_BUCKET;
        }
        if (type == EntityType.AXOLOTL) {
            return Items.AXOLOTL_BUCKET;
        }
        return null;
    }

    private static BlockPos findBlock(ServerLevel level, BlockPos center, int radius,
            java.util.function.Predicate<BlockState> predicate,java.util.Set<BlockPos> rejected) {
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        for (BlockPos pos : BlockPos.betweenClosed(center.offset(-radius, -4, -radius),
                center.offset(radius, 4, radius))) {
            if(!level.hasChunkAt(pos) || rejected.contains(pos))continue;
            BlockState state = level.getBlockState(pos);
            if (!predicate.test(state) || PlacedBlockTracker.isPlayerPlaced(level.dimension(),pos)) {
                continue;
            }
            double dist = center.distSqr(pos);
            if (dist < bestDist) {
                bestDist = dist;
                best = pos.immutable();
            }
        }
        return best;
    }

    private static int findItem(IItemHandlerModifiable inv, Item item) {
        for (int slot = 0; slot < inv.getSlots(); slot++) {
            if (inv.getStackInSlot(slot).getItem() == item) {
                return slot;
            }
        }
        return -1;
    }
}
