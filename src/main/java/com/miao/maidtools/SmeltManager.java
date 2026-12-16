package com.miao.maidtools;

import net.neoforged.neoforge.items.IItemHandlerModifiable;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.neoforge.common.extensions.IEntityExtension;
import net.neoforged.neoforge.common.extensions.IBlockEntityExtension;
import net.neoforged.neoforge.items.wrapper.InvWrapper;
import net.neoforged.neoforge.items.ItemHandlerHelper;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.AbstractCookingRecipe;
import net.minecraft.world.level.block.Blocks;
import java.util.EnumSet;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Smelting jobs: feed a nearby furnace / blast furnace / smoker one item at a time, collect the
 * results into the maid's backpack, and report when the whole batch is done.
 */
public final class SmeltManager {

    private static final Logger LOGGER = LogManager.getLogger("maid_ai_tools");
    private static final Map<UUID, Job> JOBS = new ConcurrentHashMap<>();
    private static final String BOX = TaskOutput.BOX;
    private static final String RECEIPT = "maid_ai_tools_last_smelt_receipt";

    static BaseContainerBlockEntity productBox(ServerLevel level, BlockPos pos) {
        var box = level.getBlockEntity(pos);
        if (box instanceof ChestBlockEntity chest) return chest;
        if (box instanceof BarrelBlockEntity barrel) return barrel;
        return null;
    }

    public static String bindBox(ServerPlayer owner, EntityMaid maid, boolean clear) {
        var data = ((IEntityExtension) maid).getPersistentData();
        if (clear) {
            if (TeamSupplies.assignedMiner(maid)) return "请先让工匠取消协作备货，再解除绑定。";
            MiningSupplies.cancel(maid);
            data.remove(BOX);
            return "已解除成品箱，之后的任务收获会放进我的背包。";
        }
        var hit = owner.pick(owner.blockInteractionRange(), 1, false);
        if (!(hit instanceof BlockHitResult block) || hit.getType() != HitResult.Type.BLOCK) return "请靠近并看着要绑定的箱子或木桶。";
        return bindAt(owner, maid, block.getBlockPos());
    }

    static String bindAt(ServerPlayer owner, EntityMaid maid, BlockPos pos) {
        var data = ((IEntityExtension) maid).getPersistentData();
        var level = owner.serverLevel();
        var box = productBox(level, pos);
        if (owner.isSpectator() || box == null || !level.mayInteract(owner, pos) || !box.canOpen(owner)) return "请指向你可以使用的箱子或木桶。";
        var marker = ((IBlockEntityExtension) box).getPersistentData();
        if (!marker.hasUUID(BOX)) marker.putUUID(BOX, UUID.randomUUID());
        box.setChanged();
        var target = new CompoundTag();
        target.putUUID("id", marker.getUUID(BOX));
        target.putLong("pos", pos.asLong());
        target.putString("dim", level.dimension().location().toString());
        if ((MiningSupplies.active(maid) || TeamSupplies.assignedMiner(maid)) && !target.equals(data.getCompound(BOX))) return "备货中，请先取消委托再换箱。";
        data.put(BOX, target);
        return "记住了，成品箱在 " + pos.toShortString() + "。之后的任务收获都会送到这里。";
    }

    public static String receipts(EntityMaid maid, boolean list, boolean yesterday) {
        var history = ((IEntityExtension) maid).getPersistentData().getList(RECEIPT, Tag.TAG_COMPOUND);
        long day = maid.getServer().overworld().getDayTime() / 24000;
        List<String> lines = new java.util.ArrayList<>();
        for (int i = 0; i < history.size(); i++) {
            var entry = history.getCompound(i);
            if (yesterday && entry.getLong("day") != day - 1) continue;
            lines.add("第 " + entry.getLong("day") + " 天：" + entry.getString("text"));
            if (!list && !yesterday) break;
        }
        if (!lines.isEmpty()) return String.join("\n", lines);
        return yesterday ? "最近五笔记录里没有游戏内昨天的烧炼委托。" : "我还没有记下烧炼委托。";
    }
    /** How long to wait for an owner reply to a fuel-permission request before giving up. */
    private static final long PERMISSION_TIMEOUT_TICKS = 20L * 60L;

    private SmeltManager() {
    }

    private static final class Job {
        UUID teamStep;
        final UUID maidId;
        final UUID receiptId = UUID.randomUUID();
        UUID owner;
        final ResourceKey<Level> dimension;
        final BlockPos furnace;
        final FurnaceChoice kind;
        final int requested;
        final Item input;
        final String inputName;
        int remaining;
        int smelted;
        int delivered;
        String product = "成品";
        int bagged;
        long ticks;
        int manualCookTime;
        int manualFuelTime;
        int fuelPermissionState; // 0=未问, 1=已问未回复, 2=同意, 3=拒绝
        Item pendingFuel;
        long permissionAskTick; // tick count when the fuel-permission request was (last) sent
        JobStateGuard guard;

        Job(UUID maidId, ResourceKey<Level> dimension, BlockPos furnace, Item input,
                String inputName, int remaining,FurnaceChoice kind) {
            this.kind=kind;this.requested=remaining;
            this.maidId = maidId;
            this.dimension = dimension;
            this.furnace = furnace;
            this.input = input;
            this.inputName = inputName;
            this.remaining = remaining;
        }
    }

    public static boolean stop(EntityMaid maid) {
        Job job = JOBS.get(maid.getUUID());
        if (job == null) {
            return false;
        }
        var server = maid.level().getServer();
        var level = server == null ? null : server.getLevel(job.dimension);
        if (server != null && level != null) {
            finish(server, level, maid.getUUID(), job, "好，我不烧了。");
        } else {
            JOBS.remove(maid.getUUID());
            BusyRegistry.release(maid.getUUID(), BusyRegistry.SMELT);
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
        return String.format("%s烧炼 %s：计划 %d 个，已投料 %d 个，已收成品 %d 个，待投料 %d 个，用时 %.0f 秒，炉位 %s",
                job.kind.label,job.inputName,job.requested,job.requested-job.remaining,job.smelted,job.remaining,job.ticks/20.0,job.furnace.toShortString());
    }

    /** @return null when started, otherwise an explanation for the model. */
    static void linkTeamStep(EntityMaid maid, UUID step) { JOBS.get(maid.getUUID()).teamStep = step; }
    static boolean hasTeamStep(EntityMaid maid, UUID step) {
        var job = JOBS.get(maid.getUUID()); return job != null && step.equals(job.teamStep);
    }

    public static String start(EntityMaid maid, Item input, int count, int radius) {
        return start(maid,input,count,radius,FurnaceChoice.resolve("","auto"));
    }

    public static String start(EntityMaid maid,Item input,int count,int radius,FurnaceChoice.Request request){
        return start(maid,input,count,radius,request,true);
    }
    public static String start(EntityMaid maid,Item input,int count,int radius,FurnaceChoice.Request request,boolean explicit){
        if (!(maid.level() instanceof ServerLevel level)) {
            return "现在没法熔炼。";
        }
        var inv=MaidInventory.carried(maid);int slot=findItem(inv,input);
        if(slot<0)return "背包里没有 "+input.getDescription().getString()+"。";
        var sample=inv.getStackInSlot(slot).copyWithCount(1);
        if(!explicit){
            String scope=recipe(level,sample,FurnaceChoice.SMOKER)!=null?"烹饪":recipe(level,sample,FurnaceChoice.BLAST_FURNACE)!=null?"炼矿":"";
            if(!scope.isEmpty())request=OwnerNotes.furnace(LifeJournal.note(maid,scope),request,false);
        }
        var allowed=EnumSet.noneOf(FurnaceChoice.class);
        for(var kind:FurnaceChoice.values())if(kind!=FurnaceChoice.AUTO && request.accepts(kind)
                && recipe(level,sample,kind)!=null)allowed.add(kind);
        var required=request.required();
        if(allowed.isEmpty())return sample.getHoverName().getString()+" 在"+(required==FurnaceChoice.AUTO?"允许的炉型":required.label)+"中没有可用配方，未投料。";
        String busy = BusyRegistry.tryClaim(maid.getUUID(), BusyRegistry.SMELT);
        if (busy != null) {
            return busy;
        }
        BlockPos furnace = allowed.contains(request.preferred())?findFurnace(level,maid,radius,EnumSet.of(request.preferred())):null;
        if(furnace==null)furnace=findFurnace(level, maid, radius,allowed);
        if (furnace == null) {
            // Look further out: if one exists nearby-ish, move her next to it.
            furnace = findFurnace(level, maid, 48,allowed);
            if (furnace != null) {
                teleportNextTo(maid, level, furnace);
                LOGGER.info("smelt teleport to furnace maid={} pos={}", maid.getUUID(), furnace);
            }
        }
        if (furnace == null) {
            furnace = placeFurnaceNearby(maid, level,allowed);
            if (furnace == null) {
                String need=required==FurnaceChoice.AUTO?"配方匹配的炉子":required.label;
                return fail(maid,"附近没有空闲的"+need+"，也未能在身边放置。请准备一台空闲的"+need+"。未换用其他炉型，未投料。");
            }
            LOGGER.info("smelt placed furnace maid={} pos={}", maid.getUUID(), furnace);
        }
        var kind=kindAt(level,furnace);
        if(!allowed.contains(kind))return fail(maid,"炉型发生变化，未投料。");
        Job job = new Job(maid.getUUID(), level.dimension(), furnace, input,
                input.getDescription().getString(), Math.max(1, Math.min(64, count)),kind);
        job.guard = JobStateGuard.acquire(maid);
        job.owner=maid.getOwnerUUID();
        saveReceipt(maid, job, "已接单");
        JOBS.put(maid.getUUID(), job);
        LOGGER.info("smelt job start maid={} input={} count={} requested={} selected={} furnace={}", maid.getUUID(),
                BuiltInRegistries.ITEM.getKey(input), count,required,kind,furnace);
        return null;
    }

    /** Refuses the request: the claim must be released or she would stay "busy" forever. */
    private static String fail(EntityMaid maid, String message) {
        BusyRegistry.release(maid.getUUID(), BusyRegistry.SMELT);
        return message;
    }

    public static void cancelAll(MinecraftServer server, String reason) {
        for (Map.Entry<UUID, Job> entry : Map.copyOf(JOBS).entrySet()) {
            ServerLevel level = server.getLevel(entry.getValue().dimension);
            finish(server, level, entry.getKey(), entry.getValue(), reason);
        }
    }

    public static void onServerTick(MinecraftServer server) {
        if (JOBS.isEmpty()) {
            return;
        }
        for (Map.Entry<UUID, Job> entry : Map.copyOf(JOBS).entrySet()) {
            try {
                tick(server, entry.getKey(), entry.getValue());
            } catch (Exception exception) {
                LOGGER.error("smelt job failed", exception);
                finish(server, server.getLevel(entry.getValue().dimension), entry.getKey(),
                        entry.getValue(), "烧炼时出错：" + exception.getMessage());
            }
        }
    }

    private static void tick(MinecraftServer server, UUID maidId, Job job) {
        if (FoodVisit.away(maidId)) return;
        ServerLevel level = server.getLevel(job.dimension);
        if (level == null) {
            finish(server, null, maidId, job, "这个维度不存在了。");
            return;
        }
        if (!(level.getBlockEntity(job.furnace) instanceof AbstractFurnaceBlockEntity furnace) || kindAt(level,job.furnace)!=job.kind) {
            finishNeedsOwner(server, level, maidId, job, job.kind.label+"不见了或已换成其他炉型，已停止烧炼。");
            return;
        }
        EntityMaid maid = level.getEntity(maidId) instanceof EntityMaid found ? found : null;
        if (maid == null || !maid.isAlive()) {
            finish(server, level, maidId, job, "我不在那边了，停止烧炼。");
            return;
        }
        if (MaidHealing.shortage(maid) != null) {
            maid.getNavigation().stop();
            return;
        }
        if (job.guard != null) {
            job.guard.tick(maid);
        }
        // Keep her next to the furnace: while working she is out of follow mode and would otherwise
        // wander off in home mode and get lost. Pull her back whenever she drifts too far.
        if (maid.blockPosition().distSqr(job.furnace) > 8.0 * 8.0) {
            teleportNextTo(maid, level, job.furnace);
        }
        if (job.ticks % 10 == 0) {
            JobStateGuard.pinTo(maid);
        }
        if (++job.ticks > MaidConfig.smeltMaxTicks()) {
            finish(server, level, maidId, job, "烧炼超时，先停下（已烧好 " + job.smelted + " 个）。");
            return;
        }
        var inv = MaidInventory.carried(maid);

        // Collect finished output.
        ItemStack output = furnace.getItem(2);
        if (!output.isEmpty()) {
            int original = output.getCount();
            job.product = output.getHoverName().getString();
            if (TaskOutput.bound(maid)) {
                job.delivered += TaskOutput.give(maid, output.copy());
                furnace.setItem(2, ItemStack.EMPTY);
            } else {
                var rest = ItemHandlerHelper.insertItemStacked(maid.getMaidInv(), output.copy(), false);
                job.bagged += original - rest.getCount();
                furnace.setItem(2, rest);
            }
            job.smelted += original - furnace.getItem(2).getCount();
            if (job.teamStep != null) TeamOrder.progress(maid, job.teamStep, original - furnace.getItem(2).getCount());
            saveReceipt(maid, job, "最近一次收取");
            if (!furnace.getItem(2).isEmpty()) {
                finishNeedsOwner(server, level, maidId, job, "背包满了，剩余成品还在炉内。");
                return;
            }
        }

        // Keep the input slot fed, one item at a time.
        if (furnace.getItem(0).isEmpty() && job.remaining > 0) {
            int slot = findItem(inv, job.input);
            if (slot >= 0) {
                if(recipe(level,inv.getStackInSlot(slot).copyWithCount(1),job.kind)==null){
                    finishNeedsOwner(server,level,maidId,job,"当前原料不适用"+job.kind.label+"，已停止投料。");return;
                }
                ItemStack one = inv.extractItem(slot, 1, false);
                if(one.isEmpty()){finishNeedsOwner(server,level,maidId,job,"原料无法取出，已停止投料。");return;}
                furnace.setItem(0, one);
                MaidHealing.worked(maid);
                job.remaining--;
                saveReceipt(maid,job,"烧炼中");
            } else {
                finishNeedsOwner(server, level, maidId, job, job.inputName + " 不够了，还差 " + job.remaining + " 个，先停在这里。");
                return;
            }
        }

        // Keep fuel burning. Recognise ANY burnable item via the vanilla furnace fuel table
        // (all logs, planks, wooden items, bamboo, etc.) instead of a short hard-coded list, so
        // a maid with e.g. jungle logs or cherry planks no longer wrongly reports "no fuel".
        if (furnace.getItem(1).isEmpty() && !furnace.getItem(0).isEmpty() && job.manualFuelTime <= 0
                && !level.getBlockState(job.furnace).getValue(AbstractFurnaceBlock.LIT)) {
            // Prefer the standard fuels (coal / charcoal) so we never burn something valuable
            // without asking. Only fall back to other burnable items after the owner says "可以".
            int fuelSlot = findItem(inv, Items.COAL);
            if (fuelSlot < 0) {
                fuelSlot = findItem(inv, Items.CHARCOAL);
            }
            boolean hasWork = job.remaining > 0 || !furnace.getItem(0).isEmpty()
                    || !furnace.getItem(2).isEmpty();
            if (fuelSlot >= 0) {
                furnace.setItem(1, inv.extractItem(fuelSlot, 1, false));
            } else if (job.fuelPermissionState == 3) {
                // Owner refused to use other burnable items: stop instead of freezing.
                if (hasWork) {
                    finish(server, level, maidId, job,
                            "熔炉没燃料了，主人不同意用其他可燃物，先停下（已烧好 " + job.smelted + " 个）。");
                    return;
                }
            } else if (job.fuelPermissionState == 2) {
                // Permission applies to the item named in the question, never a different fuel.
                int any = job.pendingFuel==null?-1:findItem(inv,job.pendingFuel);
                if (any >= 0) {
                    furnace.setItem(1, inv.extractItem(any, 1, false));
                } else if (hasWork) {
                    job.fuelPermissionState=0;
                    job.pendingFuel=null;
                }
            } else if (job.fuelPermissionState == 0) {
                // No standard fuel; find another burnable item and ask the owner first. The job
                // keeps waiting (not finished) so the task is not interrupted while asking.
                int any = findNonStandardFuel(inv);
                if (any >= 0) {
                    job.pendingFuel = inv.getStackInSlot(any).getItem();
                    job.fuelPermissionState = 1;
                    job.permissionAskTick = job.ticks;
                    askFuelPermission(maid, job.pendingFuel);
                } else if (hasWork) {
                    finishNeedsOwner(server, level, maidId, job,"请补些燃料，背包里没有能烧的东西了。");
                    return;
                }
            }
            // A pending decision expires quietly; do not repeat the same question.
            if (job.fuelPermissionState == 1) {
                long waited = job.ticks - job.permissionAskTick;
                if (waited >= PERMISSION_TIMEOUT_TICKS) {
                    finish(server, level, maidId, job,
                            "主人一直没回复燃料许可，我先停下了（已烧好 " + job.smelted + " 个）。");
                    return;
                }
            }
        }

        // Manual smelting drive (compat with FastFurnace / Lithium): those two optimiser mods
        // replace / sleep the furnace's own ticking path, which can leave a maid-fed furnace
        // unlit forever. If the furnace has input + fuel but never lights on its own, the maid
        // drives the cooking progress herself, using the vanilla recipe manager directly (which
        // bypasses FastFurnace's recipe-cache redirect entirely).
        boolean furnaceLit = level.getBlockState(job.furnace).getValue(AbstractFurnaceBlock.LIT);
        if (furnaceLit) {
            job.manualCookTime = 0;
        } else if (!furnace.getItem(0).isEmpty() && (job.manualFuelTime > 0 || !furnace.getItem(1).isEmpty()) && job.ticks > 5) {
            manualSmelt(level, furnace, job, maid);
        }

        if (job.remaining <= 0 && furnace.getItem(0).isEmpty() && furnace.getItem(2).isEmpty()) {
            finish(server, level, maidId, job, "烧炼完成。");
        }
    }

    /**
     * Drives one tick of smelting manually, bypassing the furnace's own tick (which FastFurnace
     * and Lithium can interfere with). Looks the recipe up straight from the recipe manager,
     * advances cooking time, and produces the result directly into the output slot.
     */
    private static void manualSmelt(ServerLevel level, AbstractFurnaceBlockEntity furnace, Job job, EntityMaid maid) {
        ItemStack input = furnace.getItem(0);
        if (input.isEmpty()) {
            return;
        }
        try {
            var recipe = recipe(level,input,job.kind);
            if (recipe == null) {
                return;
            }
            // Burn fuel the same way the vanilla furnace does: one fuel item keeps burning for its
            // full burn time (coal = 8 items, log = 1.5 items, etc.), not one item per product.
            if (job.manualFuelTime <= 0) {
                ItemStack fuel = furnace.getItem(1);
                if (fuel.isEmpty()) {
                    return;   // out of fuel; the caller refuels the slot
                }
                job.manualFuelTime = burnTimeOf(fuel);
                if(job.kind!=FurnaceChoice.FURNACE)job.manualFuelTime=Math.max(1,job.manualFuelTime/2);
                fuel.shrink(1);
                if (fuel.isEmpty()) {
                    furnace.setItem(1, ItemStack.EMPTY);
                }
            }
            job.manualFuelTime--;
            // [Max-favour bonus] smelting is 50% faster: shrink the cooking time.
            int cookTime = recipe.getCookingTime();
            if (FavorabilityBonus.isMaxLevel(maid)) {
                cookTime = (int) (cookTime / FavorabilityBonus.SMELT_EFFICIENCY_MULT);
            }
            job.manualCookTime++;
            if (job.manualCookTime < cookTime) {
                return;
            }
            ItemStack result = recipe.assemble(new SingleRecipeInput(input), level.registryAccess());
            furnace.setItem(0, ItemStack.EMPTY);
            ItemStack out = furnace.getItem(2);
            if (out.isEmpty()) {
                furnace.setItem(2, result);
            } else if (ItemStack.isSameItem(out, result)) {
                out.grow(result.getCount());
            }
            job.manualCookTime = 0;
            // NOTE: we intentionally do NOT set the LIT block state here. A forced LIT=true would
            // make the next tick's furnaceLit check flip to true and stop manual driving, even
            // though the vanilla furnace never actually lit (FastFurnace redirect returned null) —
            // which would freeze the job after one item. Leave LIT to the vanilla tick only.
        } catch (Exception exception) {
            LOGGER.warn("manual smelt failed: {}", exception.getMessage());
        }
    }

    /** Burn time (in ticks) for a fuel item, straight from the vanilla furnace fuel table. */
    private static int burnTimeOf(ItemStack stack) {
        return FUEL_TIME.getOrDefault(stack.getItem(), 200);
    }

    private static final Map<Item, Integer> FUEL_TIME = AbstractFurnaceBlockEntity.getFuel();

    /** Moves her right next to the furnace (keeps her in the loaded chunk). */
    private static void teleportNextTo(EntityMaid maid, ServerLevel level, BlockPos furnace) {
        for (net.minecraft.core.Direction direction : net.minecraft.core.Direction.Plane.HORIZONTAL) {
            BlockPos spot = furnace.relative(direction);
            if (!level.getBlockState(spot).canBeReplaced()
                    || !level.getBlockState(spot.above()).canBeReplaced()) {
                continue;
            }
            if (level.getBlockState(spot.below()).getCollisionShape(level, spot.below()).isEmpty()) {
                continue;
            }
            maid.teleportTo(spot.getX() + 0.5, spot.getY(), spot.getZ() + 0.5);
            maid.getNavigation().stop();
            return;
        }
    }

    /** Use carried stations first. Only a permitted ordinary furnace may be made from cobble. */
    private static BlockPos placeFurnaceNearby(EntityMaid maid, ServerLevel level,EnumSet<FurnaceChoice> allowed) {
        try {
            BlockPos spot = null;
            for (net.minecraft.core.Direction direction : net.minecraft.core.Direction.Plane.HORIZONTAL) {
                BlockPos candidate = maid.blockPosition().relative(direction);
                if (level.isLoaded(candidate) && level.isEmptyBlock(candidate) && level.getWorldBorder().isWithinBounds(candidate)
                        && level.noCollision(new net.minecraft.world.phys.AABB(candidate))
                        && level.getBlockState(candidate.above()).canBeReplaced()
                        && !level.getBlockState(candidate.below()).getCollisionShape(level, candidate.below()).isEmpty()) {
                    spot = candidate;
                    break;
                }
            }
            if (spot == null) {
                return null;
            }
            for(var kind:List.of(FurnaceChoice.SMOKER,FurnaceChoice.BLAST_FURNACE,FurnaceChoice.FURNACE)){
                if(!allowed.contains(kind))continue;
                var block=switch(kind){case SMOKER->Blocks.SMOKER;case BLAST_FURNACE->Blocks.BLAST_FURNACE;default->Blocks.FURNACE;};
                if(placePaid(maid,level,spot,block,block.asItem(),1))return spot.immutable();
            }
            return allowed.contains(FurnaceChoice.FURNACE) && placePaid(maid,level,spot,Blocks.FURNACE,Items.COBBLESTONE,8)?spot.immutable():null;
        } catch (Exception exception) {
            LOGGER.warn("place furnace failed: {}", exception.getMessage());
            return null;
        }
    }

    private static boolean placePaid(EntityMaid maid,ServerLevel level,BlockPos spot,net.minecraft.world.level.block.Block block,Item cost,int need){
        var inv=MaidInventory.carried(maid);var plan=new java.util.LinkedHashMap<Integer,Integer>();
        for(int i=0;i<inv.getSlots() && need>0;i++){
            var stack=inv.extractItem(i,need,true);
            if(!ItemStack.isSameItemSameComponents(stack,new ItemStack(cost)))continue;
            plan.put(i,stack.getCount());need-=stack.getCount();
        }
        if(need>0 || !level.isEmptyBlock(spot) || !level.isUnobstructed(block.defaultBlockState(),spot,net.minecraft.world.phys.shapes.CollisionContext.empty()))return false;
        var paid=new java.util.LinkedHashMap<Integer,ItemStack>();boolean placed=false;
        try{
            for(var part:plan.entrySet()){
                var stack=inv.extractItem(part.getKey(),part.getValue(),false);paid.put(part.getKey(),stack);
                if(stack.getCount()!=part.getValue() || !ItemStack.isSameItemSameComponents(stack,new ItemStack(cost)))return false;
            }
            placed=level.setBlockAndUpdate(spot,block.defaultBlockState());
            if(placed)PlacedBlockTracker.recordMaid(level.dimension(),spot);
            return placed;
        }finally{
            if(!placed)paid.forEach((slot,stack)->{var left=inv.insertItem(slot,stack,false);if(!left.isEmpty())maid.spawnAtLocation(left);});
        }
    }

    private static BlockPos findFurnace(ServerLevel level, EntityMaid maid, int radius,EnumSet<FurnaceChoice> allowed) {
        BlockPos best = null;
        FurnaceChoice bestKind=null;
        double bestDist = Double.MAX_VALUE;
        for (BlockPos pos : BlockPos.betweenClosed(
                maid.blockPosition().offset(-radius, -4, -radius),
                maid.blockPosition().offset(radius, 4, radius))) {
            if (!level.isLoaded(pos) || !level.getBlockState(pos).hasBlockEntity() || !(level.getBlockEntity(pos) instanceof AbstractFurnaceBlockEntity furnace)
                    || !furnace.getItem(0).isEmpty() || !furnace.getItem(2).isEmpty()
                    || JOBS.values().stream().anyMatch(job -> job.dimension.equals(level.dimension()) && job.furnace.equals(pos))) {
                continue;
            }
            double dist = maid.blockPosition().distSqr(pos);
            var kind=kindAt(level,pos);
            if (allowed.contains(kind) && kind.betterThan(bestKind,dist,bestDist)) {
                bestKind=kind;
                bestDist = dist;
                best = pos.immutable();
            }
        }
        return best;
    }

    private static FurnaceChoice kindAt(ServerLevel level, BlockPos pos) {
        var state = level.getBlockState(pos);
        if (state.getBlock() instanceof net.minecraft.world.level.block.BlastFurnaceBlock) {
            return FurnaceChoice.BLAST_FURNACE;
        }
        if (state.getBlock() instanceof net.minecraft.world.level.block.SmokerBlock) {
            return FurnaceChoice.SMOKER;
        }
        return state.getBlock() instanceof net.minecraft.world.level.block.FurnaceBlock?FurnaceChoice.FURNACE:null;
    }

    private static AbstractCookingRecipe recipe(ServerLevel level,ItemStack input,FurnaceChoice kind){
        try {
            var recipes=level.getRecipeManager();var in=new SingleRecipeInput(input);
            var found=switch(kind){
                case SMOKER->recipes.getRecipeFor(RecipeType.SMOKING,in,level).orElse(null);
                case BLAST_FURNACE->recipes.getRecipeFor(RecipeType.BLASTING,in,level).orElse(null);
                case FURNACE->recipes.getRecipeFor(RecipeType.SMELTING,in,level).orElse(null);
                default->null;
            };
            return found==null?null:found.value();
        } catch (RuntimeException exception) {
            LOGGER.warn("smelt recipe check failed type={}",kind,exception);return null;
        }
    }

    private static String saveReceipt(EntityMaid maid, Job job, String state) {
        String receipt = "【烧炼记录】"+job.kind.label+" · "+job.inputName+"："+state+" 计划 "+job.requested+"，已投料 "+(job.requested-job.remaining)+"，已收取 "+job.product+" × "+job.smelted+"。";
        receipt += "收取时直接入箱 " + job.delivered + " 个，收进背包 " + job.bagged + " 个。";
        int deferred = job.smelted - job.delivered - job.bagged;
        if (deferred > 0) receipt += "另有 " + deferred + " 个在收取时转为待投递。";
        var data = ((IEntityExtension) maid).getPersistentData();
        ListTag history = data.getList(RECEIPT, Tag.TAG_COMPOUND);
        if (history.isEmpty() || !job.receiptId.equals(history.getCompound(0).getUUID("job"))) {
            var entry = new CompoundTag();
            entry.putUUID("job", job.receiptId);
            history.add(0, entry);
            if (history.size() > 5) history.remove(history.size() - 1);
        }
        history.getCompound(0).putLong("day", maid.getServer().overworld().getDayTime() / 24000);
        history.getCompound(0).putString("text", receipt);
        data.put(RECEIPT, history);
        return receipt;
    }

    private static void finishNeedsOwner(MinecraftServer server, ServerLevel level, UUID maidId, Job job, String message) {
        if (level.getEntity(maidId) instanceof EntityMaid maid && !MiningSupplies.active(maid)) TaskStatus.askOwner(maid,message);
        finish(server,level,maidId,job,message);
    }

    private static void finish(MinecraftServer server, ServerLevel level, UUID maidId, Job job,
            String message) {
        if (!JOBS.remove(maidId, job)) {
            return;
        }
        BusyRegistry.release(maidId, BusyRegistry.SMELT);
        EntityMaid maid = level != null && level.getEntity(maidId) instanceof EntityMaid found ? found : null;
        TeamOrder.endReason(maid,job.teamStep,message);
        if (job.guard != null) {
            job.guard.release(server, maid);
        }
        LOGGER.info("smelt job finish maid={} smelted={} msg={}", maidId, job.smelted, message);
        try {
            if (maid != null) {
                saveReceipt(maid, job, message);
                if(java.util.Objects.equals(job.owner,maid.getOwnerUUID()))LifeJournal.work(maid,job.receiptId,"烧炼"+job.inputName,
                        job.requested,job.smelted,job.delivered,job.kind.label,"烧炼完成。".equals(message)?"完成":"停止");
            }
        } catch (Exception exception) {
            LOGGER.warn("smelt report failed: {}", exception.getMessage());
        }
    }

    /** Returns a backpack slot holding a burnable item that is NOT coal/charcoal. */
    private static int findNonStandardFuel(IItemHandlerModifiable inv) {
        for (int slot = 0; slot < inv.getSlots(); slot++) {
            ItemStack stack = inv.getStackInSlot(slot);
            if (stack.isEmpty()) {
                continue;
            }
            if (stack.getItem() == Items.COAL || stack.getItem() == Items.CHARCOAL) {
                continue;
            }
            if (AbstractFurnaceBlockEntity.isFuel(stack)) {
                return slot;
            }
        }
        return -1;
    }

    /** Asks the maid's owner whether an unusual fuel may be used. */
    private static void askFuelPermission(EntityMaid maid, Item fuel) {
        try {
            var server = maid.level().getServer();
            if (server == null) {
                return;
            }
            ServerPlayer owner = server.getPlayerList().getPlayer(maid.getOwnerUUID());
            if (owner == null) {
                return;
            }
            Component fuelName = Component.translatable(fuel.getDescriptionId());
            VoiceOrders.say(owner,maid,"我想用「"+fuelName.getString()+"」当燃料烧东西，可以吗？");
        } catch (Exception exception) {
            LOGGER.warn("ask fuel permission failed: {}", exception.getMessage());
        }
    }

    /**
     * Handles an owner reply ("可以" / "不可以") to a pending fuel-permission request. Returns
     * true when the message was consumed by a waiting smelt job, so the caller can cancel the chat.
     */
    public static boolean handleFuelPermissionReply(ServerPlayer player, String raw) {
        if (raw == null) {
            return false;
        }
        boolean deny = isDenyReply(raw);
        boolean allow = !deny && isAllowReply(raw);
        if (!allow && !deny) {
            return false;
        }
        MinecraftServer server = player.getServer();
        if (server == null) {
            return false;
        }
        if (!awaitingFuelReply(player)) return false;
        if (MaidSummon.awaitingConfirmation(player)) {
            player.sendSystemMessage(Component.literal("燃料和召唤都在等待。请用 ---#燃料+/- 或 ---#召唤+/-（选一个符号）。"));
            return true;
        }
        return fuelReply(player,null,allow);
    }

    static boolean fuelReply(ServerPlayer player, EntityMaid target, boolean allow) {
        Job waiting = null;
        for (Job job : JOBS.values()) {
            if (job.fuelPermissionState != 1 || (target!=null && !target.getUUID().equals(job.maidId))) {
                continue;
            }
            EntityMaid maid = null;
            for (ServerLevel level : player.server.getAllLevels()) {
                if (level.getEntity(job.maidId) instanceof EntityMaid found) {
                    maid = found;
                    break;
                }
            }
            if (maid == null) {
                LOGGER.warn("fuel permission: waiting smelt job maid {} not found in any loaded level", job.maidId);
                continue;
            }
            UUID owner = maid.getOwnerUUID();
            if (!player.getUUID().equals(owner)) {
                LOGGER.info("fuel permission: reply from {} ignored, owner is {}", player.getUUID(), owner);
                continue;
            }
            if (waiting!=null) {
                player.sendSystemMessage(Component.literal("多名女仆在等，请点名：---@女仆全名:#燃料+ 或 ---@女仆全名:#燃料-"));
                return true;
            }
            waiting=job;
        }
        if (waiting==null) return false;
        waiting.fuelPermissionState=allow?2:3;
        return true;
    }

    static boolean awaitingFuelReply(ServerPlayer owner){
        for(var job:JOBS.values())if(job.fuelPermissionState==1){
            for(var level:owner.server.getAllLevels())if(level.getEntity(job.maidId) instanceof EntityMaid m && m.isOwnedBy(owner))return true;
        }
        return false;
    }

    static boolean askingFuel(EntityMaid m){
        var job=JOBS.get(m.getUUID());
        return job!=null && job.fuelPermissionState==1;
    }

    private static boolean isDenyReply(String raw) {
        String s = raw.trim();
        return s.equals("不可以") || s.equals("不行") || s.equals("不能")
                || s.equalsIgnoreCase("no") || s.equalsIgnoreCase("否");
    }

    private static boolean isAllowReply(String raw) {
        String s = raw.trim();
        return s.equals("可以") || s.equals("行") || s.equals("好的")
                || s.equalsIgnoreCase("yes") || s.equalsIgnoreCase("是");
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
