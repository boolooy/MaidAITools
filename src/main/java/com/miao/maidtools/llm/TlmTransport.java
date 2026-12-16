package com.miao.maidtools.llm;

import com.github.tartaricacid.touhoulittlemaid.ai.manager.entity.LLMCallback;
import com.github.tartaricacid.touhoulittlemaid.ai.manager.response.ResponseChat;
import com.github.tartaricacid.touhoulittlemaid.ai.service.llm.LLMClient;
import com.github.tartaricacid.touhoulittlemaid.ai.service.llm.LLMMessage;
import com.github.tartaricacid.touhoulittlemaid.ai.service.llm.openai.response.Message;
import com.github.tartaricacid.touhoulittlemaid.config.subconfig.AIConfig;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.init.InitDataAttachment;
import com.miao.maidtools.MaidRegistry;
import java.net.http.HttpRequest;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.attachment.IAttachmentHolder;

/** Production transport: sends a tool-free request through the maid's own TLM LLM site. */
public final class TlmTransport implements LlmTransport {
    private final MinecraftServer server;

    public TlmTransport(MinecraftServer server) {
        this.server = server;
    }

    @Override
    public void send(LlmCall call, Consumer<String> onText, Consumer<String> onError) {
        try {
            if (call == null || call.maid() == null) {
                onError.accept("maid unavailable");
                return;
            }
            EntityMaid maid = MaidRegistry.liveEntity(server, call.maid());
            if (maid == null) {
                onError.accept("maid unavailable");
                return;
            }
            if (!AIConfig.LLM_ENABLED.get()) {
                onError.accept("site unavailable");
                return;
            }
            var manager = maid.getAiChatManager();
            var site = manager == null ? null : manager.getLLMSite();
            if (site == null || !site.enabled()) {
                onError.accept("site unavailable");
                return;
            }
            ServerPlayer owner = call.owner() == null ? null : server.getPlayerList().getPlayer(call.owner());
            if (owner != null && ((IAttachmentHolder) owner).getData(InitDataAttachment.CHAT_TOKENS).get() >= AIConfig.MAX_TOKENS_PER_PLAYER.get()) {
                onError.accept("token cap");
                return;
            }
            var callback = new LLMCallback(manager, List.of(LLMMessage.userChat(maid, call.prompt())), true) {
                @Override public void onSuccess(ResponseChat response) {
                    if (server.isStopped()) return;
                    String text = response == null ? null : response.getChatText();
                    server.execute(() -> onText.accept(text));
                }

                @Override public void onFailure(HttpRequest request, Throwable error, int status) {
                    if (server.isStopped()) return;
                    server.execute(() -> onError.accept("request failed"));
                }

                @Override public void onFunctionCall(Message message, LLMClient client) {
                    if (server.isStopped()) return;
                    server.execute(() -> onError.accept("function call not allowed"));
                }
            };
            callback.needAddTools = false;
            try {
                site.client().chat(callback);
            } catch (RuntimeException ex) {
                onError.accept("send failed");
            }
        } catch (RuntimeException ex) {
            onError.accept("transport error");
        }
    }
}
