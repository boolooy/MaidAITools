package com.miao.maidtools.mixin;

import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.GeoReplacedEntityRenderer;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.IGeoRenderer;
import com.github.tartaricacid.touhoulittlemaid.geckolib3.geo.animated.AnimatedGeoModel;
import com.miao.maidtools.client.MotionOverlay;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value=GeoReplacedEntityRenderer.class,remap=false,priority=900)
abstract class MotionRenderMixin {
    @SuppressWarnings({"unchecked","rawtypes"})
    @Redirect(method="render(Lnet/minecraft/world/entity/LivingEntity;Lcom/github/tartaricacid/touhoulittlemaid/geckolib3/core/AnimatableEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at=@At(value="INVOKE",target="Lcom/github/tartaricacid/touhoulittlemaid/geckolib3/geo/GeoReplacedEntityRenderer;render(Lcom/github/tartaricacid/touhoulittlemaid/geckolib3/geo/animated/AnimatedGeoModel;Ljava/lang/Object;FLnet/minecraft/client/renderer/RenderType;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;Lcom/mojang/blaze3d/vertex/VertexConsumer;IIFFFF)V"),require=0)
    private void maidTools$draw(GeoReplacedEntityRenderer renderer, AnimatedGeoModel model, Object entity, float partial,
            RenderType type, PoseStack poses, MultiBufferSource buffers, VertexConsumer vertices,
            int light,int overlay,float r,float g,float b,float alpha) {
        try(var frame=MotionOverlay.apply(model,entity,partial)) {
            ((IGeoRenderer)renderer).render(model,entity,partial,type,poses,buffers,vertices,light,overlay,r,g,b,alpha);
        }
    }
}
