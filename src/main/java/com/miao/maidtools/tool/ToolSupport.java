package com.miao.maidtools.tool;

import com.github.tartaricacid.touhoulittlemaid.ai.manager.entity.LLMCallback;
import java.util.function.Supplier;

public final class ToolSupport {
    private ToolSupport() {
    }

    /**
     * TLM may call tools from the LLM thread; world mutations must happen on the server thread.
     *
     * NOTE: LLMCallback#addToolResult is (resultContent, toolCallId) - content FIRST.
     * Passing them the other way round makes the API see a tool_call without a matching
     * tool response and DeepSeek answers 400 "tool_calls must be followed by tool messages".
     */
    public static LLMCallback runOnServer(LLMCallback callback, String toolCallId, Supplier<String> work) {
        if (callback.isOnServerThread()) {
            return callback.addToolResult(work.get(), toolCallId);
        }
        callback.runOnServerThread(() -> callback.addToolResult(work.get(), toolCallId));
        return callback;
    }
}
