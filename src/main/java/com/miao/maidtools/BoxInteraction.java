package com.miao.maidtools;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.core.BlockPos;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.common.extensions.IBlockEntityExtension;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.UUID;

final class BoxInteraction {
    private record Selection(net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension, BlockPos pos, UUID marker) {}
    private static final Map<ServerPlayer, Selection> selected = new WeakHashMap<>();

    private static boolean wand(PlayerInteractEvent e) {
        return e.getHand() == InteractionHand.MAIN_HAND && e.getItemStack().is(Items.STICK) && !e.getEntity().isSpectator();
    }

    static void select(PlayerInteractEvent.RightClickBlock e) {
        if (!wand(e) || !e.getEntity().isShiftKeyDown()) return;
        var be = e.getLevel().getBlockEntity(e.getPos());
        if (!(be instanceof BarrelBlockEntity || be instanceof ChestBlockEntity)) return;
        e.setCancellationResult(InteractionResult.SUCCESS);
        e.setCanceled(true);
        if (!(e.getEntity() instanceof ServerPlayer owner)) return;
        var box = SmeltManager.productBox(owner.serverLevel(), e.getPos());
        if (!owner.serverLevel().mayInteract(owner,e.getPos()) || !box.canOpen(owner)) {
            selected.remove(owner);
            owner.displayClientMessage(Component.literal("无法选择这个容器。"),true);
            return;
        }
        var data = ((IBlockEntityExtension)box).getPersistentData();
        if (!data.hasUUID(TaskOutput.BOX)) { data.putUUID(TaskOutput.BOX, UUID.randomUUID()); box.setChanged(); }
        selected.put(owner,new Selection(owner.level().dimension(),e.getPos().immutable(),data.getUUID(TaskOutput.BOX)));
        owner.displayClientMessage(Component.literal("已选成品箱。松开潜行，用木棍右键自己的女仆，可连续绑定多位。"),true);
    }

    static void apply(PlayerInteractEvent.EntityInteract e) {
        if (!wand(e) || !(e.getTarget() instanceof EntityMaid maid) || !maid.isOwnedBy(e.getEntity())) return;
        e.setCancellationResult(InteractionResult.SUCCESS);
        e.setCanceled(true);
        if (!(e.getEntity() instanceof ServerPlayer owner)) return;
        var target = selected.get(owner);
        String message;
        if (owner.isShiftKeyDown()) {
            if (!TaskOutput.bound(maid)) message = "她还没有绑定成品箱。";
            else if (MiningSupplies.active(maid) || TeamSupplies.assignedMiner(maid)) message = "正在备货，请先取消委托再解绑。";
            else message = SmeltManager.bindBox(owner,maid,true);
        } else if (target == null || target.dimension() != owner.level().dimension() || !owner.level().hasChunkAt(target.pos())) {
            message = "先用木棍潜行右键同维度的箱子或木桶。";
        } else {
            var box = SmeltManager.productBox(owner.serverLevel(),target.pos());
            var marker = box == null ? null : ((IBlockEntityExtension)box).getPersistentData();
            message = marker != null && marker.hasUUID(TaskOutput.BOX) && target.marker().equals(marker.getUUID(TaskOutput.BOX))
                    ? SmeltManager.bindAt(owner,maid,target.pos()) : "选中的箱子已更换，请重新点选。";
        }
        owner.displayClientMessage(Component.literal(message),true);
    }
}
