package com.miao.maidtools.mixin;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.network.message.SendUserChatPackage;
import com.miao.maidtools.MaidSocial;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value=SendUserChatPackage.class, remap=false)
abstract class GuideChatMixin {
    // TLM has already checked ownership and life at this call site, on the server thread.
    @Inject(method="onHandle", at=@At(value="INVOKE", target="Lcom/github/tartaricacid/touhoulittlemaid/ai/manager/entity/MaidAIChatManager;chat(Ljava/lang/String;Lcom/github/tartaricacid/touhoulittlemaid/ai/manager/entity/ChatClientInfo;Lnet/minecraft/server/level/ServerPlayer;)V"), cancellable=true, require=1)
    private static void maidTools$guide(SendUserChatPackage packet, IPayloadContext ctx, CallbackInfo ci) {
        if (!(ctx.player() instanceof ServerPlayer owner) || !(owner.level().getEntity(packet.maidId()) instanceof EntityMaid maid)) return;
        if (com.miao.maidtools.LifeJournal.preference(owner,maid,packet.message())
                || com.miao.maidtools.MiningManager.control(owner,maid,packet.message(),true)
                || com.miao.maidtools.PointOrders.handle(owner,maid,packet.message())
                || MaidSocial.guideReply(owner, maid, packet.message())) { ci.cancel(); return; }
        // Promise intake only listens (spoken answers, new promises); the original AI chat below runs unchanged.
        com.miao.maidtools.promise.PromiseIntake.listen(owner, maid, packet.message());
    }
}
