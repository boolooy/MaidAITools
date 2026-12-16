package com.miao.maidtools;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.items.ItemStackHandler;

/**
 * Small inventory helper: picks the best tool in the maid's backpack for a block and swaps it into
 * her main hand, keeping the previously held item in the freed slot.
 */
public final class MaidInventory {

    private MaidInventory() {
    }

    public static net.neoforged.neoforge.items.wrapper.CombinedInvWrapper carried(EntityMaid maid) {
        return new net.neoforged.neoforge.items.wrapper.CombinedInvWrapper(maid.getMaidInv(), maid.getHandsInvWrapper());
    }

    public static void equipBestTool(EntityMaid maid, BlockState state) {
        try {
            var inv = MaidInventory.carried(maid);
            ItemStack current = maid.getMainHandItem();
            double currentScore = score(current, state);

            int bestSlot = -1;
            double bestScore = currentScore;
            for (int slot = 0; slot < inv.getSlots(); slot++) {
                ItemStack stack = inv.getStackInSlot(slot);
                if (stack.isEmpty()) {
                    continue;
                }
                double candidate = score(stack, state);
                if (candidate > bestScore + 1.0) {
                    bestScore = candidate;
                    bestSlot = slot;
                }
            }
            if (bestSlot < 0) {
                return;
            }

            ItemStack picked = inv.extractItem(bestSlot, inv.getStackInSlot(bestSlot).getCount(), false);
            if (picked.isEmpty()) {
                return;
            }
            if (!current.isEmpty()) {
                ItemStack leftover = inv.insertItem(bestSlot, current.copy(), false);
                if (!leftover.isEmpty()) {
                    Block.popResource(maid.level(), maid.blockPosition(), leftover);
                }
            }
            maid.setItemSlot(EquipmentSlot.MAINHAND, picked);
            MaidAiToolsMod.LOGGER.info("equip tool maid={} slot={} item={} score={} block={}",
                    maid.getUUID(), bestSlot, picked.getItem(), bestScore, state.getBlock());
        } catch (Exception exception) {
            MaidAiToolsMod.LOGGER.warn("equip tool failed: {}", exception.getMessage());
        }
    }

    /**
     * Picks the tool that actually PRODUCES DROPS for this block, not merely the fastest one.
     *
     * Vanilla (and many mods) gate drops on the held item: vines / leaves / grass / cobweb only drop
     * themselves with shears, ores need a pickaxe, etc. So we simulate Block.getDrops for every
     * tool-like stack in the backpack and prefer the one that yields the block itself.
     */
    public static void equipBestForDrops(EntityMaid maid, net.minecraft.server.level.ServerLevel level,
            net.minecraft.core.BlockPos pos, BlockState state) {
        equipBestForDrops(maid, level, pos, state, null);
    }

    /**
     * Chooses the tool that best serves what we actually want from this block.
     *
     * @param wanted the item we are collecting (apple), or null for a plain mining job.
     *
     * The generic "keep the block itself" bonus is WRONG for chance drops: shears make leaves drop
     * leaf blocks (silk touch), so the old scoring always picked shears and apples could never drop.
     * When a target item is given, a tool that can never yield it scores zero, and shears are
     * excluded outright for leaves.
     */
    public static void equipBestForDrops(EntityMaid maid, net.minecraft.server.level.ServerLevel level,
            net.minecraft.core.BlockPos pos, BlockState state,
            net.minecraft.world.item.Item wanted) {
        equipBestForDrops(maid,level,pos,state,wanted,false);
    }

    static void equipBestForDrops(EntityMaid maid, net.minecraft.server.level.ServerLevel level,
            net.minecraft.core.BlockPos pos, BlockState state, net.minecraft.world.item.Item wanted, boolean intact) {
        try {
            var inv = MaidInventory.carried(maid);
            ItemStack current = maid.getMainHandItem();
            // Already holding shears while collecting fruit? Put them away first, otherwise the
            // "current tool is good enough" comparison would keep them in her hand forever.
            if (wanted != null && isSilkTouchOnlyTool(current, state)) {
                stowMainHand(maid);
                current = maid.getMainHandItem();
            }
            double currentScore = intact ? intactScore(maid,level,pos,state,current) : dropScore(maid, level, pos, state, current, wanted);
            if (state.requiresCorrectToolForDrops() && !current.isCorrectToolForDrops(state)) currentScore = Double.NEGATIVE_INFINITY;
            int bestSlot = -1;
            double bestScore = currentScore;
            for (int slot = 0; slot < inv.getSlots(); slot++) {
                ItemStack stack = inv.getStackInSlot(slot);
                if (stack.isEmpty() || !isToolLike(stack)) {
                    continue;
                }
                if (state.requiresCorrectToolForDrops() && !stack.isCorrectToolForDrops(state)) continue;
                if (wanted != null && isSilkTouchOnlyTool(stack, state)) {
                    continue;   // shears on leaves: yields the block, never the fruit
                }
                double score = intact ? intactScore(maid,level,pos,state,stack) : dropScore(maid, level, pos, state, stack, wanted);
                if (score > bestScore + 1.0) {
                    bestScore = score;
                    bestSlot = slot;
                }
            }
            if (bestSlot < 0) {
                return;
            }
            ItemStack picked = inv.extractItem(bestSlot, inv.getStackInSlot(bestSlot).getCount(), false);
            if (picked.isEmpty()) {
                return;
            }
            if (!current.isEmpty()) {
                ItemStack leftover = inv.insertItem(bestSlot, current.copy(), false);
                if (!leftover.isEmpty()) {
                    Block.popResource(maid.level(), maid.blockPosition(), leftover);
                }
            }
            maid.setItemSlot(EquipmentSlot.MAINHAND, picked);
            MaidAiToolsMod.LOGGER.info("equip for drops maid={} slot={} item={} score={} block={}",
                    maid.getUUID(), bestSlot, picked.getItem(), bestScore, state.getBlock());
        } catch (Exception exception) {
            MaidAiToolsMod.LOGGER.warn("equip for drops failed: {}", exception.getMessage());
        }
    }

    private static boolean isToolLike(ItemStack stack) {
        return stack.isDamageableItem()
                || stack.has(net.minecraft.core.component.DataComponents.TOOL)
                || stack.getItem() instanceof net.minecraft.world.item.ShearsItem;
    }

    private static double dropScore(EntityMaid maid, net.minecraft.server.level.ServerLevel level,
            net.minecraft.core.BlockPos pos, BlockState state, ItemStack tool) {
        return dropScore(maid, level, pos, state, tool, null);
    }

    private static double dropScore(EntityMaid maid, net.minecraft.server.level.ServerLevel level,
            net.minecraft.core.BlockPos pos, BlockState state, ItemStack tool,
            net.minecraft.world.item.Item wanted) {
        try {
            if (wanted != null) {
                return collectScore(maid, level, pos, state, tool, wanted);
            }
            java.util.List<ItemStack> drops = Block.getDrops(state, level, pos,
                    level.getBlockEntity(pos), maid, tool);
            int count = 0;
            boolean selfDrop = false;
            for (ItemStack drop : drops) {
                if (drop.isEmpty()) {
                    continue;
                }
                count += drop.getCount();
                if (drop.getItem() instanceof net.minecraft.world.item.BlockItem blockItem
                        && blockItem.getBlock() == state.getBlock()) {
                    selfDrop = true;
                }
            }
            double score = count * 1000.0;
            if (selfDrop) {
                score += 3000.0;   // keeping the block itself is almost always what we want
            }
            if (!drops.isEmpty()) {
                score += 500.0;
            }
            if (tool.isCorrectToolForDrops(state)) {
                score += 100.0;
            }
            score += Math.max(1.0F, tool.getDestroySpeed(state));
            return score;
        } catch (Exception exception) {
            return 0.0;
        }
    }

    /**
     * Scores a tool by whether it can produce the WANTED item, not the block itself.
     *
     * getDrops() is a single random roll, so "this roll had no apple" must NOT disqualify a tool
     * (apples drop ~0.5% of the time). We only reject a tool that structurally cannot yield the
     * item - silk touch / shears, which replace the drop with the block itself.
     */
    private static double collectScore(EntityMaid maid, net.minecraft.server.level.ServerLevel level,
            net.minecraft.core.BlockPos pos, BlockState state, ItemStack tool,
            net.minecraft.world.item.Item wanted) {
        if (isSilkTouchOnlyTool(tool, state)) {
            return 0.0;
        }
        if (hasSilkTouch(tool)) {
            return 0.0;
        }
        double score = 1000.0;
        // Fortune increases the CHANCE of leaves' fruit/stick drops, so prefer it for collecting.
        score += enchantmentLevel(level, tool, net.minecraft.world.item.enchantment.Enchantments.FORTUNE) * 200.0;
        // A roll that actually produced the wanted item is strong positive evidence.
        try {
            for (ItemStack drop : Block.getDrops(state, level, pos, level.getBlockEntity(pos), maid, tool)) {
                if (!drop.isEmpty() && drop.getItem() == wanted) {
                    score += 400.0;
                    break;
                }
            }
        } catch (Exception ignored) {
        }
        // Bare hands are fine for leaves; a real tool mainly speeds the job up.
        score += Math.max(1.0F, tool.getDestroySpeed(state));
        return score;
    }

    /** Shears on leaves (and similar "harvest the block itself" tools) never yield the fruit. */
    private static boolean isSilkTouchOnlyTool(ItemStack stack, BlockState state) {
        if (stack.getItem() instanceof net.minecraft.world.item.ShearsItem) {
            return state.is(net.minecraft.tags.BlockTags.LEAVES)
                    || state.is(net.minecraft.tags.BlockTags.WOOL)
                    || stack.isCorrectToolForDrops(state);
        }
        return false;
    }

    private static double intactScore(EntityMaid maid, net.minecraft.server.level.ServerLevel level,
            net.minecraft.core.BlockPos pos, BlockState state, ItemStack tool) {
        return keepsBlock(maid,level,pos,state,tool) ? tool.getDestroySpeed(state) : Double.NEGATIVE_INFINITY;
    }

    static boolean keepsBlock(EntityMaid maid, net.minecraft.server.level.ServerLevel level,
            net.minecraft.core.BlockPos pos, BlockState state, ItemStack tool) {
        if (state.requiresCorrectToolForDrops() && !tool.isCorrectToolForDrops(state)) return false;
        if (!tool.isEmpty() && !isToolLike(tool) && (hasSilkTouch(tool) || tool!=maid.getMainHandItem())) return false;
        try {
            var entity=level.getBlockState(pos).is(state.getBlock()) ? level.getBlockEntity(pos) : null;
            return Block.getDrops(state,level,pos,entity,maid,tool).stream()
                    .anyMatch(s->!s.isEmpty() && s.is(state.getBlock().asItem()));
        } catch (RuntimeException ex) {
            MaidAiToolsMod.LOGGER.debug("Cannot verify intact drop for {}",state,ex);
            return false;
        }
    }

    private static boolean hasSilkTouch(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        // Silk touch replaces the drop with the block itself, which is the opposite of collecting.
        return stack.getEnchantments().keySet().stream()
                .anyMatch(holder -> holder.is(net.minecraft.world.item.enchantment.Enchantments.SILK_TOUCH));
    }

    private static int enchantmentLevel(net.minecraft.server.level.ServerLevel level, ItemStack stack,
            net.minecraft.resources.ResourceKey<net.minecraft.world.item.enchantment.Enchantment> enchantment) {
        if (stack.isEmpty()) {
            return 0;
        }
        try {
            return net.minecraft.world.item.enchantment.EnchantmentHelper.getItemEnchantmentLevel(
                    level.holderLookup(net.minecraft.core.registries.Registries.ENCHANTMENT)
                            .getOrThrow(enchantment), stack);
        } catch (Exception exception) {
            return 0;
        }
    }

    /** Puts the current main-hand item back into her backpack. */
    private static void stowMainHand(EntityMaid maid) {
        try {
            ItemStack current = maid.getMainHandItem();
            if (current.isEmpty()) {
                return;
            }
            ItemStackHandler inv = maid.getMaidInv();
            ItemStack rest = current.copy();
            for (int slot = 0; slot < inv.getSlots() && !rest.isEmpty(); slot++) {
                rest = inv.insertItem(slot, rest, false);
            }
            if (!rest.isEmpty()) {
                Block.popResource(maid.level(), maid.blockPosition(), rest);
            }
            maid.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
            MaidAiToolsMod.LOGGER.info("stowed main hand for collecting maid={}", maid.getUUID());
        } catch (Exception exception) {
            MaidAiToolsMod.LOGGER.warn("stow main hand failed: {}", exception.getMessage());
        }
    }

    private static double score(ItemStack stack, BlockState state) {
        if (stack.isEmpty()) {
            return 0.0;
        }
        boolean correctTool = stack.isCorrectToolForDrops(state);
        float speed = stack.getDestroySpeed(state);
        if (!correctTool && speed <= 1.0F) {
            return 0.0;   // not a tool for this block (blocks, food, torches...)
        }
        // Prefer a correct tool; among them the fastest one wins.
        return (correctTool ? 100.0 : 0.0) + speed;
    }

    /**
     * Swaps the highest ATTACK_DAMAGE weapon from the backpack into the main hand.
     *
     * @return the swapped source slot, or -1 if the main hand did not change.
     */
    public static int equipBestWeapon(EntityMaid maid) {
        ItemStack previous = maid.getMainHandItem().copy();
        try {
            var inv = MaidInventory.carried(maid);
            double currentDamage = attackDamage(previous);
            int bestSlot = -1;
            double bestDamage = currentDamage;
            for (int slot = 0; slot < inv.getSlots(); slot++) {
                ItemStack stack = inv.getStackInSlot(slot);
                if (stack.isEmpty()) {
                    continue;
                }
                double damage = attackDamage(stack);
                if (damage > bestDamage + 0.5) {
                    bestDamage = damage;
                    bestSlot = slot;
                }
            }
            if (bestSlot < 0) {
                return -1;
            }
            ItemStack picked = inv.extractItem(bestSlot, inv.getStackInSlot(bestSlot).getCount(), false);
            if (picked.isEmpty()) {
                return -1;
            }
            if (!previous.isEmpty()) {
                ItemStack leftover = inv.insertItem(bestSlot, previous.copy(), false);
                if (!leftover.isEmpty()) {
                    Block.popResource(maid.level(), maid.blockPosition(), leftover);
                }
            }
            maid.setItemSlot(EquipmentSlot.MAINHAND, picked);
            MaidAiToolsMod.LOGGER.info("equip weapon maid={} slot={} item={} damage={}",
                    maid.getUUID(), bestSlot, picked.getItem(), bestDamage);
            return bestSlot;
        } catch (Exception exception) {
            MaidAiToolsMod.LOGGER.warn("equip weapon failed: {}", exception.getMessage());
        }
        return -1;
    }

    /** Puts the pre-combat main-hand item back and returns whatever she holds now to the backpack. */
    public static void restoreMainHand(EntityMaid maid, int source) {
        if (source < 0) return;
        var carried = carried(maid);
        ItemStack previous = carried.getStackInSlot(source);
        carried.setStackInSlot(source, maid.getMainHandItem());
        maid.setItemSlot(EquipmentSlot.MAINHAND, previous);
    }

    /**
     * Returns the TLM attack-task path that matches a ranged weapon in hand, or null for melee.
     * Guns from gun mods (TaCZ etc.) are detected by id because they have no ATTACK_DAMAGE modifier.
     */
    public static String rangedTaskPath(ItemStack stack) {
        if (stack.isEmpty()) {
            return null;
        }
        if (stack.getItem() instanceof net.minecraft.world.item.BowItem) {
            return "bow_attack";
        }
        if (stack.getItem() instanceof net.minecraft.world.item.CrossbowItem) {
            return "crossbow_attack";
        }
        if (stack.getItem() instanceof net.minecraft.world.item.TridentItem) {
            return "trident_attack";
        }
        net.minecraft.resources.ResourceLocation id =
                net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (id == null) {
            return null;
        }
        String namespace = id.getNamespace();
        String path = id.getPath();
        boolean gunNamespace = namespace.equals("tacz") || namespace.contains("cbm") || namespace.contains("gun");
        boolean gunName = path.contains("gun") || path.contains("rifle") || path.contains("pistol")
                || path.contains("smg") || path.contains("lmg") || path.contains("shotgun")
                || path.contains("sniper") || path.contains("launcher") || path.contains("musket");
        if (gunNamespace || gunName) {
            return "gun_attack";
        }
        return null;
    }
    /** Sum of ATTACK_DAMAGE modifiers on the stack (0 for non-weapons). */
    public static double attackDamage(ItemStack stack) {
        try {
            if (stack.isEmpty()) {
                return 0.0;
            }
            net.minecraft.world.item.component.ItemAttributeModifiers modifiers =
                    stack.get(net.minecraft.core.component.DataComponents.ATTRIBUTE_MODIFIERS);
            if (modifiers == null) {
                return 0.0;
            }
            double damage = 0.0;
            for (net.minecraft.world.item.component.ItemAttributeModifiers.Entry entry : modifiers.modifiers()) {
                if (entry.attribute().equals(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE)) {
                    damage += entry.modifier().amount();
                }
            }
            return damage;
        } catch (Exception exception) {
            return 0.0;
        }
    }
}
