package com.miao.maidtools;

import com.github.tartaricacid.touhoulittlemaid.ai.manager.entity.MaidAIChatData;
import com.github.tartaricacid.touhoulittlemaid.ai.service.llm.LLMMessage;
import com.github.tartaricacid.touhoulittlemaid.ai.service.llm.Role;
import com.github.tartaricacid.touhoulittlemaid.ai.service.llm.openai.response.ToolCall;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.util.CappedQueue;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.entity.EntityTypeTest;

/**
 * Detects and repairs broken AI chat history.
 *
 * A history where a "role: tool" message has no matching assistant tool_calls entry makes DeepSeek
 * answer HTTP 400 for every following message, permanently poisoning the maid. There is no event to
 * hook before the request is built, so we scan loaded maids periodically and wipe such histories.
 */
public final class HistorySanitizer {

    private static final int CHECK_INTERVAL_TICKS = 100;
    /** A transient orphan can appear while a tool batch is in flight; require it to persist. */
    private static final int CLEAR_AFTER_CHECKS = 2;
    private static final java.util.Map<java.util.UUID, Integer> BROKEN_STREAK = new java.util.concurrent.ConcurrentHashMap<>();
    private static int ticker;

    private HistorySanitizer() {
    }

    static void reset() {
        BROKEN_STREAK.clear();
        ticker = 0;
    }

    public static void onServerTick(MinecraftServer server) {
        if (++ticker < CHECK_INTERVAL_TICKS) {
            return;
        }
        ticker = 0;
        for (ServerLevel level : server.getAllLevels()) {
            for (EntityMaid maid : level.getEntities(EntityTypeTest.forClass(EntityMaid.class), maid -> true)) {
                try {
                    sanitize(maid);
                } catch (Exception exception) {
                    MaidAiToolsMod.LOGGER.warn("history sanitize failed for {}: {}",
                            maid.getUUID(), exception.getMessage());
                }
            }
        }
    }

    private static void sanitize(EntityMaid maid) {
        MaidAIChatData data = maid.getAiChatManager();
        if (data == null) {
            return;
        }
        CappedQueue<LLMMessage> history = data.getHistory();
        if (history == null || history.isEmpty()) {
            return;
        }
        List<LLMMessage> messages = new ArrayList<>(history.getDeque());
        // TLM pushes new messages to the FRONT of the deque; pair calls with results in time order.
        java.util.Collections.reverse(messages);
        Set<String> openToolCallIds = new HashSet<>();
        List<LLMMessage> orphans = new ArrayList<>();
        for (LLMMessage message : messages) {
            if (message.role() == Role.ASSISTANT) {
                List<ToolCall> calls = message.toolCalls();
                if (calls != null) {
                    for (ToolCall call : calls) {
                        if (call.getId() != null) {
                            openToolCallIds.add(call.getId());
                        }
                    }
                }
            } else if (message.role() == Role.TOOL) {
                String id = message.toolCallId();
                if (id == null || !openToolCallIds.remove(id)) {
                    orphans.add(message);
                }
            }
        }
        if (orphans.isEmpty()) {
            BROKEN_STREAK.remove(maid.getUUID());
            return;
        }
        // An orphan can be transient while a tool batch is still in flight: only act once it has
        // been seen on two consecutive checks (~10 s), otherwise we would delete valid responses.
        int streak = BROKEN_STREAK.merge(maid.getUUID(), 1, Integer::sum);
        if (streak < CLEAR_AFTER_CHECKS) {
            return;
        }
        BROKEN_STREAK.remove(maid.getUUID());
        // Remove ONLY the orphan tool messages: wiping the whole history made her forget the request
        // halfway through a task.
        try {
            var deque = history.getDeque();
            synchronized (deque) {
                deque.removeIf(orphans::contains);
            }
            MaidAiToolsMod.LOGGER.warn("removed {} orphan tool message(s) on maid {} (kept {} of {})",
                    orphans.size(), maid.getUUID(), history.size(), messages.size());
        } catch (Exception exception) {
            MaidAiToolsMod.LOGGER.warn("history repair failed, clearing instead: {}", exception.getMessage());
            data.clearAllChatMemory();
        }
    }
}
