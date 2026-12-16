package com.miao.maidtools.llm;

import java.util.UUID;

/** One gateway request. timeoutTicks <= 0 means the default of 240 ticks (12 seconds at 20 tps). */
public record LlmCall(UUID maid, UUID owner, String kind, LlmPriority priority, String prompt, int timeoutTicks) {
    public LlmCall {
        kind = kind == null ? "" : kind;
        prompt = prompt == null ? "" : prompt;
    }
}