package com.miao.maidtools;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Server -> owner: one already-projected handbook snapshot. Read-only. */
public record HandbookOpen(CompoundTag data) implements CustomPacketPayload {
    static final Type<HandbookOpen> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("maid_ai_tools", "handbook_open"));
    static final StreamCodec<FriendlyByteBuf, HandbookOpen> CODEC = StreamCodec.composite(
            ByteBufCodecs.COMPOUND_TAG, HandbookOpen::data, HandbookOpen::new);

    @Override
    public Type<HandbookOpen> type() { return TYPE; }

    public static void register(net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent event) {
        GrowthHandbook.registerPayloads(event);
    }
}
