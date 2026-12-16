package com.miao.maidtools;

import com.github.tartaricacid.touhoulittlemaid.network.message.SendUserChatPackage;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

public record VoiceRequest(SendUserChatPackage chat) implements CustomPacketPayload {
    private static final Type<VoiceRequest> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("maid_ai_tools","voice_request"));
    public Type<VoiceRequest> type(){return TYPE;}
    static void register(RegisterPayloadHandlersEvent e){
        e.registrar("1").playToServer(TYPE,SendUserChatPackage.STREAM_CODEC.map(VoiceRequest::new,VoiceRequest::chat),
                (packet,ctx)->VoiceOrders.hear((ServerPlayer)ctx.player(),packet.chat));
    }
}
