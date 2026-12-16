package com.miao.maidtools;

import java.util.UUID;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Owner -> server: refresh the current maid's handbook (direction 0) or cycle to another loaded owned maid (+1/-1). */
public record HandbookRequest(UUID maid, int direction) implements CustomPacketPayload {
    static final Type<HandbookRequest> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("maid_ai_tools", "handbook_request"));
    static final StreamCodec<FriendlyByteBuf, HandbookRequest> CODEC = StreamCodec.composite(
            net.minecraft.core.UUIDUtil.STREAM_CODEC, HandbookRequest::maid,
            ByteBufCodecs.VAR_INT, HandbookRequest::direction, HandbookRequest::new);

    @Override
    public Type<HandbookRequest> type() { return TYPE; }
}
