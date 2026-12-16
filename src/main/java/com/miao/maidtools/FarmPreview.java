package com.miao.maidtools;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Batch block outlines into one owner-only packet rather than 51 particle packets per cell. */
record FarmPreview(List<BlockPos> cells) implements CustomPacketPayload {
    static final Type<FarmPreview> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("maid_ai_tools","farm_preview"));
    static final StreamCodec<FriendlyByteBuf,FarmPreview> CODEC=StreamCodec.composite(
            BlockPos.STREAM_CODEC.apply(ByteBufCodecs.list(256)),FarmPreview::cells,FarmPreview::new);
    public Type<FarmPreview> type(){return TYPE;}
    static void register(RegisterPayloadHandlersEvent event){
        event.registrar("1").playToClient(TYPE,CODEC,(packet,ctx)->{
            var level=ctx.player().level();
            for(var cell:packet.cells)TargetHighlighter.outline(cell,(x,y,z)->level.addParticle(
                    net.minecraft.core.particles.ParticleTypes.GLOW,x,y,z,0,0,0));
        });
    }
}
