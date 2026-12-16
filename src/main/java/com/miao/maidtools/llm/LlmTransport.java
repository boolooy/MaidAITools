package com.miao.maidtools.llm;

import java.util.function.Consumer;

/**
 * Transport boundary. Implementations may complete on any thread and must invoke exactly one callback
 * (or either one; duplicates are ignored by the gateway).
 */
public interface LlmTransport {
    void send(LlmCall call, Consumer<String> onText, Consumer<String> onError);
}