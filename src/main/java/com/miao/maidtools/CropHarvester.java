package com.miao.maidtools;

import net.neoforged.neoforge.items.IItemHandlerModifiable;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.block.state.properties.Property;

/** Shared crop harvesting used by the harvest_crops tool and the farm-work assist. */
public final class CropHarvester {

    private CropHarvester() {
    }

    /** @return how many mature crops were harvested. */
    public static int harvest(ServerLevel level, EntityMaid maid, int radius, int limit, boolean replant) {
        return harvest(level,maid,radius,limit,replant,null);
    }

    static int harvest(ServerLevel level, EntityMaid maid, int radius, int limit, boolean replant,Block wanted) {
        var inv = MaidInventory.carried(maid);
        List<BlockPos> crops = new ArrayList<>();
        for (BlockPos pos : BlockPos.betweenClosed(
                maid.blockPosition().offset(-radius, -4, -radius),
                maid.blockPosition().offset(radius, 4, radius))) {
            if ((wanted==null || level.getBlockState(pos).is(wanted)) && isMature(level, pos)) {
                crops.add(pos.immutable());
            }
        }
        if (crops.isEmpty()) {
            return 0;
        }
        crops.sort(Comparator.comparingDouble(maid.blockPosition()::distSqr));
        int harvested = 0;
        for (BlockPos pos : crops) {
            if (harvested >= limit) {
                break;
            }
            if (!isMature(level, pos)) {
                continue;
            }
            BlockState state = level.getBlockState(pos);
            Block block = state.getBlock();
            List<ItemStack> drops = Block.getDrops(state, level, pos, level.getBlockEntity(pos), maid,
                    maid.getMainHandItem());
            if (!level.destroyBlock(pos, false)) continue;
            MaidHealing.worked(maid);
            harvested++;
            PersonalTaste.practice(maid,"农耕",1);
            Item seed = replant ? seedFor(block) : null;
            if (seed != null) {
                ItemStack fresh = drops.stream().filter(s -> s.is(seed)).findFirst().orElse(ItemStack.EMPTY);
                int slot = findItem(inv, seed);
                if ((!fresh.isEmpty() || slot >= 0) && level.setBlock(pos, block.defaultBlockState(), 3)) {
                    if (!fresh.isEmpty()) fresh.shrink(1);
                    else inv.extractItem(slot, 1, false);
                }
            }
            for (ItemStack drop : drops) TaskOutput.give(maid, drop);
        }
        return harvested;
    }

    public static boolean isMature(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof CropBlock crop)) {
            return false;
        }
        // Beetroots use AGE_3 (0-3), wheat/carrots/potatoes use AGE_7 (0-7); read the block's own
        // property instead of hard-coding AGE_7, otherwise beetroots are never "mature".
        for (Property<?> property : state.getProperties()) {
            if (property.getName().equals("age") && property instanceof IntegerProperty age) {
                return state.getValue(age) >= crop.getMaxAge();
            }
        }
        return false;
    }

    static Block cropFor(Item item) {
        if(item==Items.WHEAT)return Blocks.WHEAT;
        if(item==Items.CARROT)return Blocks.CARROTS;
        if(item==Items.POTATO)return Blocks.POTATOES;
        if(item==Items.BEETROOT)return Blocks.BEETROOTS;
        return null;
    }

    static String farm(EntityMaid maid,Block crop,net.minecraft.nbt.CompoundTag step,int left,boolean plant) {
        ServerLevel level=(ServerLevel)maid.level();
        var bag=MaidInventory.carried(maid); var seed=seedFor(crop);
        if (plant && findItem(bag,seed)<0) return "缺少种子："+seed.getDescription().getString();
        int changed=0;boolean growing=false;
        for(BlockPos p:BlockPos.betweenClosed(maid.blockPosition().offset(-12,-3,-12),maid.blockPosition().offset(12,3,12))) {
            if(!level.hasChunkAt(p))continue;
            if(plant) {
                if(!level.getBlockState(p.below()).is(Blocks.FARMLAND) || !level.isEmptyBlock(p) || !crop.defaultBlockState().canSurvive(level,p))continue;
                int slot=findItem(bag,seed); if(slot<0)break;
                if(level.setBlock(p,crop.defaultBlockState(),3)){bag.extractItem(slot,1,false);MaidHealing.worked(maid);PersonalTaste.practice(maid,"农耕",1);changed++;}
            } else if(level.getBlockState(p).is(crop)) {growing=true;break;}
            if(changed>=left)break;
        }
        if(!plant && growing) changed=harvest(level,maid,12,left,true,crop);
        step.putInt("done",step.getInt("done")+changed);
        if(changed>0)return null;
        if(!plant && growing){step.putString("wait","等待作物成熟");return null;}
        return plant?"附近没有可播种的空耕地":"附近没有指定作物，请先播种";
    }

    static Item seedFor(Block block) {
        if (block == Blocks.WHEAT) {
            return Items.WHEAT_SEEDS;
        }
        if (block == Blocks.CARROTS) {
            return Items.CARROT;
        }
        if (block == Blocks.POTATOES) {
            return Items.POTATO;
        }
        if (block == Blocks.BEETROOTS) {
            return Items.BEETROOT_SEEDS;
        }
        return null;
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
