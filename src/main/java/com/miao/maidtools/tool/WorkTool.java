package com.miao.maidtools.tool;

import com.github.tartaricacid.touhoulittlemaid.ai.agent.tool.ITool;
import com.github.tartaricacid.touhoulittlemaid.ai.manager.entity.LLMCallback;
import com.miao.maidtools.MaidHealing;

/** All commands that perform work pass the same preflight before touching inventory or world. */
interface WorkTool<T> extends ITool<T> {
    @Override
    default LLMCallback onCall(String id, T args, LLMCallback callback) {
        var server = callback.getMaid().getServer();
        if (server == null) return callback.addToolResult("现在无法开始任务。", id);
        if (!server.isSameThread()) {
            return server.submit(() -> onCall(id, args, callback)).join();
        }
        String shortage = MaidHealing.shortage(callback.getMaid());
        return shortage == null ? perform(id, args, callback) : callback.addToolResult("无法开始任务：" + shortage, id);
    }

    LLMCallback perform(String id, T args, LLMCallback callback);
}
