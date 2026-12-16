package com.miao.maidtools.client;

import com.github.tartaricacid.touhoulittlemaid.api.event.client.MaidContainerGuiEvent;
import com.github.tartaricacid.touhoulittlemaid.client.renderer.entity.chatbubble.EntityGraphics;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityAttachment;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.ClientHooks;
import net.neoforged.neoforge.client.event.RenderNameTagEvent;

@EventBusSubscriber(modid = "maid_ai_tools", value = Dist.CLIENT)
public final class HungerOverlay {
    private static final ResourceLocation SIDE = ResourceLocation.fromNamespaceAndPath(
            "touhou_little_maid", "textures/gui/maid_gui_side.png");
    private static final int ORANGE = 0xFFFFAA24;
    private static final int TRACK = 0xFF322B27;
    private static final String WIDGET_ID = "maid_ai_tools:hunger";

    private HungerOverlay() {}

    @SubscribeEvent
    public static void initInventory(MaidContainerGuiEvent.Init event) {
        // Last nine pixels of the portrait, directly above the four native status rows.
        event.removeButton(WIDGET_ID); // TLM retains the map across screen resizes.
        event.addButton(WIDGET_ID, new HungerWidget(event.getLeftPos() + 5,
                event.getTopPos() + 99, event.getGui().getMaid()));
    }

    private static final class HungerWidget extends AbstractWidget {
        private final EntityMaid maid;

        HungerWidget(int x, int y, EntityMaid maid) {
            super(x, y, 68, 9, Component.literal("饱食度"));
            this.maid = maid;
            active = false;
        }

        @Override
        protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            int x = getX();
            int y = getY();
            int hunger = Math.clamp(maid.getHunger(), 0, 100);
            PoseStack pose = graphics.pose();
            pose.pushPose();
            try {
                pose.translate(0, 0, 200);
                graphics.blit(SIDE, x, y, 0, 9, 47, 9);
                graphics.fill(x + 2, y + 2, x + 2 + Math.round(43 * hunger / 100f), y + 7, ORANGE);
                pose.translate(x + 23, y + 1, 1);
                pose.scale(0.75f, 0.75f, 1);
                var font = Minecraft.getInstance().font;
                graphics.drawCenteredString(font, getMessage(), 0, 0, 0xFFFFFFFF);
                graphics.drawString(font, hunger + "%", 33, 0, 0xFFFFFFFF);
            } finally {
                pose.popPose();
            }
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            defaultButtonNarrationText(output);
        }
    }

    @SubscribeEvent
    public static void renderAboveMaid(RenderNameTagEvent event) {
        if (!(event.getEntity() instanceof EntityMaid maid)) return;
        Minecraft mc = Minecraft.getInstance();
        var dispatcher = mc.getEntityRenderDispatcher();
        if (mc.screen != null || mc.options.hideGui || maid.isInvisible()
                || !ClientHooks.isNameplateInRenderDistance(maid, dispatcher.distanceToSqr(maid))) return;

        float tick = event.getPartialTick();
        Vec3 anchor = maid.getAttachments().getNullable(EntityAttachment.NAME_TAG, 0, maid.getViewYRot(tick));
        if (anchor == null) return;

        PoseStack pose = event.getPoseStack();
        pose.pushPose();
        try {
            // Same entity-local anchor and billboard basis as EntityMaidRenderer's chat bubbles.
            // Leave the bubble origin above the bar and the vanilla name below it.
            pose.translate(anchor.x, anchor.y + 0.5 - (maid.isMaidInSittingPose() ? 0.25 : 0), anchor.z);
            pose.mulPose(dispatcher.cameraOrientation());
            pose.mulPose(Axis.YP.rotationDegrees(180));
            pose.scale(-0.025f, -0.025f, 0.025f);
            EntityGraphics graphics = new EntityGraphics(event.getMultiBufferSource(), pose, maid, event.getPackedLight(), tick);
            int filled = Math.round(24 * Math.clamp(maid.getHunger(), 0, 100) / 100f);
            // Tile the bar instead of layering coplanar quads; depth and buffer order cannot hide the fill.
            int end = -12 + filled;
            graphics.fill(-13, 1, 13, 2, TRACK);
            graphics.fill(-13, 5, 13, 6, TRACK);
            graphics.fill(-13, 2, -12, 5, TRACK);
            if (filled > 0) graphics.fill(-12, 2, end, 5, ORANGE);
            graphics.fill(end, 2, 13, 5, TRACK);
        } finally {
            pose.popPose();
        }
    }
}
