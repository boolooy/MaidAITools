package com.miao.maidtools.mixin;

import com.github.tartaricacid.touhoulittlemaid.ai.manager.entity.STTCallback;
import com.github.tartaricacid.touhoulittlemaid.network.message.SendUserChatPackage;
import com.miao.maidtools.VoiceRequest;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.PacketDistributor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value=STTCallback.class, remap=false)
abstract class VoiceInputMixin {
    // Preserve the original transcript display and recording lifecycle. Replace just its single send.
    @Redirect(method="onSuccess(Ljava/lang/String;)V", at=@At(value="INVOKE", target="Lnet/neoforged/neoforge/network/PacketDistributor;sendToServer(Lnet/minecraft/network/protocol/common/custom/CustomPacketPayload;[Lnet/minecraft/network/protocol/common/custom/CustomPacketPayload;)V"), require=1)
    private void maidTools$voice(CustomPacketPayload payload, CustomPacketPayload[] rest) {
        var chat=(SendUserChatPackage)payload;
        PacketDistributor.sendToServer(new VoiceRequest(chat));
    }
}
