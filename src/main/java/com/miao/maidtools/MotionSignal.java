package com.miao.maidtools;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** Only a start or a cancel; no per-frame packets. Client runtime state dies with the entity. */
public record MotionSignal(int entity, UUID id, String action) implements CustomPacketPayload {
    static final Type<MotionSignal> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("maid_ai_tools","motion_v1"));
    static final StreamCodec<FriendlyByteBuf,MotionSignal> CODEC=StreamCodec.composite(
            ByteBufCodecs.VAR_INT,MotionSignal::entity,net.minecraft.core.UUIDUtil.STREAM_CODEC,MotionSignal::id,
            ByteBufCodecs.stringUtf8(32),MotionSignal::action,MotionSignal::new);
    public Type<MotionSignal> type(){return TYPE;}
    public record Playing(MaidMotion action,MaidExpression face,int start,java.lang.ref.WeakReference<net.minecraft.world.entity.LivingEntity> partner) {
        public int ticks(){return action==null?54:action.ticks;}
    }
    private static final Map<EntityMaid,Playing> client=new WeakHashMap<>();
    static void register(RegisterPayloadHandlersEvent event){
        event.registrar("1").playToClient(TYPE,CODEC,(packet,ctx)->{
            if(!(ctx.player().level().getEntity(packet.entity) instanceof EntityMaid m) || !m.getUUID().equals(packet.id)) return;
            client.remove(m);
            if(packet.action.isEmpty()) return;
            String[] fields=packet.action.split(":",-1);
            try {
                var motion=fields[0].isEmpty()?null:MaidMotion.valueOf(fields[0]);
                var face=fields.length>=2 && !fields[1].isEmpty()?MaidExpression.valueOf(fields[1]):null;
                net.minecraft.world.entity.LivingEntity partner=null;
                if(fields.length==3 && m.level().getEntity(Integer.parseInt(fields[2])) instanceof net.minecraft.world.entity.LivingEntity e)partner=e;
                if(motion!=null || face!=null) client.put(m,new Playing(motion,face,m.tickCount,new java.lang.ref.WeakReference<>(partner)));
            } catch(IllegalArgumentException ignored) { /* unknown cue from a newer server */ }
        });
    }
    static void send(EntityMaid m,MaidMotion action,MaidExpression face,net.minecraft.world.entity.LivingEntity partner){
        String token=action==null?"":action.name();
        if(face!=null || partner!=null) token+=":"+(face==null?"":face.name());
        if(partner!=null)token+=":"+partner.getId();
        PacketDistributor.sendToPlayersTrackingEntity(m,new MotionSignal(m.getId(),m.getUUID(),token));
    }
    public static Playing current(EntityMaid m){
        var value=client.get(m);
        if(value==null) return null;
        if(m.tickCount-value.start>=value.ticks() || m.tickCount<value.start || !m.isAlive() || m.isSleeping()
                || m.isUsingItem() || m.hurtTime>0 || m.isPassenger() || m.isMaidInSittingPose() || m.isYsmModel()) {
            client.remove(m);return null;
        }
        return value;
    }
}
