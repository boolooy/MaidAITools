package com.miao.maidtools.llm;

import com.miao.maidtools.MaidConfig;
import net.minecraft.server.MinecraftServer;

/** Installs the TLM transport and forwards the server tick to the gateway. */
public final class LlmWiring {
    private LlmWiring() {}

    public static void init(MinecraftServer server) {
        LlmGateway.setTransport(new TlmTransport(server));
        LlmGateway.setEnabled(() -> MaidConfig.LIFE_AI.get());
        LlmGateway.setLimits(MaidConfig.LLM_CALLS_PER_HOUR.get(), MaidConfig.LLM_INTERACTIVE_PER_HOUR.get());
    }

    public static void tick(MinecraftServer server) {
        LlmGateway.tick(server.getTickCount());
        if (server.getTickCount() % 200 == 0) {
            LlmGateway.setLimits(MaidConfig.LLM_CALLS_PER_HOUR.get(), MaidConfig.LLM_INTERACTIVE_PER_HOUR.get());
        }
    }
}
