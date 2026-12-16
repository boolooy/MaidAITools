package com.miao.maidtools.mixin;

import com.github.tartaricacid.touhoulittlemaid.ai.manager.entity.TTSCallback;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.network.message.ai.TTSAudioToClientPackage;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = TTSCallback.class, remap = false)
abstract class SharedMaidSpeechMixin {
    @Shadow @Final private EntityMaid maid;
    @Shadow @Final private String chatText;
    @Shadow @Final private long waitingChatBubbleId;

    @Inject(method = "onSuccess([B)V", at = @At("HEAD"), cancellable = true, require = 1)
    private void maidAiTools$shareSpeech(byte[] audio, CallbackInfo callback) {
        if (!(maid.level() instanceof ServerLevel level)) return;
        callback.cancel(); // Replace the owner-only send; the synthesis has already finished.
        level.getServer().execute(() -> {
            if (!maid.isAlive() || maid.level() != level) return;
            TTSAudioToClientPackage packet = new TTSAudioToClientPackage(maid.getId(), audio);
            for (ServerPlayer listener : level.players()) {
                if (listener.getUUID().equals(maid.getOwnerUUID()) || listener.distanceToSqr(maid) <= 16 * 16) {
                    PacketDistributor.sendToPlayer(listener, packet);
                }
            }
            maid.getChatBubbleManager().addLLMChatText(chatText, waitingChatBubbleId);
        });
    }
}
