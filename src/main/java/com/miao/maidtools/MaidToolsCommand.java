package com.miao.maidtools;

import com.github.tartaricacid.touhoulittlemaid.ai.manager.entity.MaidAIChatData;
import com.github.tartaricacid.touhoulittlemaid.ai.service.llm.LLMMessage;
import com.github.tartaricacid.touhoulittlemaid.config.subconfig.AIConfig;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.util.CappedQueue;
import com.miao.maidtools.llm.LlmCall;
import com.miao.maidtools.llm.LlmGateway;
import com.miao.maidtools.llm.LlmPriority;
import com.miao.maidtools.llm.LlmSchema;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/**
 * /maidtools clearhistory - dumps and wipes every maid's stored AI chat memory.
 *
 * Needed when a broken history (a "role: tool" message without its matching assistant
 * "tool_calls" entry) makes DeepSeek reject every request with HTTP 400.
 */
public final class MaidToolsCommand {
    private static final LlmSchema PING_SCHEMA = LlmSchema.of("ping",
            LlmSchema.Field.enumOf("status", "ok"),
            LlmSchema.Field.text("word", 8));

    private MaidToolsCommand() {
    }

    public static void register(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();
        MaidHelp.register(dispatcher);
        dispatcher.register(Commands.literal("maidtools")
                .then(Commands.literal("about").executes(context -> {
                    About.tell(context.getSource().getPlayer());
                    if (context.getSource().getPlayer() == null) context.getSource().sendSuccess(() -> Component.literal(About.text()), false);
                    return 1;
                }))
                .then(Commands.literal("handbook")
                        .executes(context -> handbook(context.getSource(), null))
                        .then(Commands.argument("name", StringArgumentType.greedyString())
                                .executes(context -> handbook(context.getSource(), StringArgumentType.getString(context, "name")))))
                .then(Commands.literal("maid_names").then(Commands.argument("name", com.mojang.brigadier.arguments.StringArgumentType.greedyString())
                        .suggests((context, builder) -> {
                            var unique = new java.util.TreeSet<String>();
                            var duplicate = new java.util.HashSet<String>();
                            var player = context.getSource().getPlayer();
                            if (player != null && MaidConfig.REMOTE_CHAT_ENABLED.get()) {
                                for (var maid : RemoteMaidChat.ownedMaids(player)) {
                                    String name = maid.getName().getString();
                                    if (!unique.add(name)) duplicate.add(name);
                                }
                            }
                            unique.removeAll(duplicate);
                            for (String name : unique) if (!name.isBlank()) builder.suggest(name);
                            return builder.buildFuture();
                        })))
                .then(Commands.literal("clearhistory")
                        .requires(source -> source.hasPermission(2))
                        .executes(context -> clearAll(context.getSource())))
                .then(Commands.literal("dumphistory")
                        .requires(source -> source.hasPermission(2))
                        .executes(context -> dump(context.getSource())))
                .then(Commands.literal("llm")
                        .then(Commands.literal("ping")
                                .then(Commands.argument("name", StringArgumentType.greedyString())
                                        .executes(context -> llmPing(context.getSource(), StringArgumentType.getString(context, "name"))))))
                .then(Commands.literal("promise")
                        .requires(source -> source.hasPermission(2))
                        .then(Commands.literal("lapse")
                                .then(Commands.argument("name", StringArgumentType.greedyString())
                                        .executes(context -> promiseLapse(context.getSource(), StringArgumentType.getString(context, "name"))))))
                .then(Commands.literal("status")
                        .requires(source -> source.hasPermission(2))
                        .executes(context -> status(context.getSource()))));
    }

    /** Player-facing gateway smoke test: one P0 request through the maid's own TLM LLM site. */
    private static int llmPing(CommandSourceStack source, String name) {
        ServerPlayer player;
        try { player = source.getPlayerOrException(); }
        catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
            source.sendFailure(Component.literal("只有玩家可以使用 llm ping。"));
            return 0;
        }
        List<EntityMaid> owned = new ArrayList<>();
        for (ServerLevel level : player.server.getAllLevels())
            for (EntityMaid maid : level.getEntities(EntityTypeTest.forClass(EntityMaid.class), m -> m.isOwnedBy(player) && m.isAlive() && !m.isRemoved()))
                owned.add(maid);
        String query = name == null ? "" : name.strip();
        EntityMaid chosen = query.isEmpty() ? null : VoiceOrders.unique(owned, query);
        if (chosen == null) {
            source.sendFailure(Component.literal(query.isEmpty()
                    ? "请指定一位已加载的女仆，例如 /maidtools llm ping 新春酒狐。"
                    : "没有找到唯一已加载的女仆：" + query));
            return 0;
        }
        var manager = chosen.getAiChatManager();
        var site = manager == null ? null : manager.getLLMSite();
        if (!AIConfig.LLM_ENABLED.get() || site == null || !site.enabled()) {
            replyPlayer(player, "未发送：已关闭、预算用尽、正在等待上一次结果或无可用站点。");
            return 0;
        }
        String maidName = chosen.getName().getString();
        int timeoutTicks = Math.max(1, MaidConfig.LLM_TIMEOUT_SECONDS.get() * 20);
        var call = new LlmCall(chosen.getUUID(), player.getUUID(), "ping", LlmPriority.P0_INTERACTIVE,
                "只输出一行：ok|一个两字中文词。不要输出其他内容。", timeoutTicks);
        boolean sent = LlmGateway.submit(call, PING_SCHEMA::parse,
                parsed -> replyPlayer(player, "[" + maidName + "] 模型连通：" + parsed.getOrDefault("word", "")),
                () -> replyPlayer(player, "[" + maidName + "] 模型未返回有效结果（见 ---AI统计）"));
        if (!sent) {
            replyPlayer(player, "未发送：已关闭、预算用尽、正在等待上一次结果或无可用站点。");
            return 0;
        }
        return 1;
    }

    /** Debug (OP 2): lapse every ACTIVE promise of one loaded maid right now, for testing lapse mention and renewal. */
    private static int promiseLapse(CommandSourceStack source, String name) {
        String query = name == null ? "" : name.strip();
        if (query.isEmpty()) {
            source.sendFailure(Component.literal("请指定一位已加载的女仆，例如 /maidtools promise lapse 新春酒狐。"));
            return 0;
        }
        ServerPlayer player = source.getPlayer();
        List<EntityMaid> candidates = new ArrayList<>();
        for (ServerLevel level : source.getServer().getAllLevels())
            for (EntityMaid maid : level.getEntities(EntityTypeTest.forClass(EntityMaid.class),
                    m -> m.isAlive() && !m.isRemoved() && (player == null || m.isOwnedBy(player))))
                candidates.add(maid);
        EntityMaid chosen = VoiceOrders.unique(candidates, query);
        if (chosen == null) {
            source.sendFailure(Component.literal("没有找到唯一已加载的女仆：" + query));
            return 0;
        }
        int count = com.miao.maidtools.promise.PromiseLoop.lapseNow(chosen);
        String result = "已将 " + chosen.getName().getString() + " 的 " + count + " 条进行中约定处理为落空（不扣关系）。";
        source.sendSuccess(() -> Component.literal(result), false);
        return count;
    }

    private static void replyPlayer(ServerPlayer player, String text) {
        if (player.server.getPlayerList().getPlayer(player.getUUID()) == player)
            player.sendSystemMessage(Component.literal(text));
    }

    /** Opens the read-only growth handbook. Also reachable in chat as ---手账 [女仆名]. */
    private static int handbook(CommandSourceStack source, String name) {
        ServerPlayer player;
        try { player = source.getPlayerOrException(); }
        catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
            source.sendFailure(Component.literal("只有玩家可以打开成长手账。"));
            return 0;
        }
        List<EntityMaid> owned = new ArrayList<>();
        for (ServerLevel level : player.server.getAllLevels())
            for (EntityMaid maid : level.getEntities(EntityTypeTest.forClass(EntityMaid.class), m -> m.isOwnedBy(player) && m.isAlive() && !m.isRemoved()))
                owned.add(maid);
        String query = name == null ? "" : name.strip();
        EntityMaid chosen = query.isEmpty() ? (owned.size() == 1 ? owned.getFirst() : null) : VoiceOrders.unique(owned, query);
        if (chosen == null) {
            String message = query.isEmpty()
                    ? (owned.isEmpty() ? "没有已加载的女仆。" : "你有 " + owned.size() + " 位已加载的女仆，请用 /maidtools handbook 女仆名 指定一位。")
                    : "没有找到唯一已加载的女仆：" + query;
            source.sendFailure(Component.literal(message));
            return 0;
        }
        String result = GrowthHandbook.open(player, chosen);
        source.sendSuccess(() -> Component.literal(result), false);
        return 1;
    }

    /** Lists every loaded maid and what she is currently doing (or that she is idle). */
    private static int status(CommandSourceStack source) {
        MinecraftServer server = source.getServer();
        int found = 0;
        for (ServerLevel level : server.getAllLevels()) {
            for (EntityMaid maid : level.getEntities(EntityTypeTest.forClass(EntityMaid.class), maid -> true)) {
                found++;
                String status = TaskStatus.describe(maid.getUUID());
                String line = "[" + maid.getName().getString() + "] "
                        + (status == null ? "空闲（没有长任务）" : status);
                source.sendSuccess(() -> Component.literal(line), false);
            }
        }
        if (found == 0) {
            source.sendSuccess(() -> Component.literal("[maid_ai_tools] 没有已加载的女仆。"), false);
        }
        return found;
    }

    private static int clearAll(CommandSourceStack source) {
        MinecraftServer server = source.getServer();
        List<String> report = new ArrayList<>();
        int cleared = 0;
        for (ServerLevel level : server.getAllLevels()) {
            for (EntityMaid maid : level.getEntities(EntityTypeTest.forClass(EntityMaid.class), maid -> true)) {
                try {
                    MaidAIChatData data = maid.getAiChatManager();
                    if (data == null) {
                        continue;
                    }
                    CappedQueue<LLMMessage> history = data.getHistory();
                    int size = history == null ? 0 : history.size();
                    String tail = describeTail(history);
                    report.add(maid.getName().getString() + "(" + size + "条, 末尾: " + tail + ")");
                    MaidAiToolsMod.LOGGER.info("history maid={} name={} size={} tail={}",
                            maid.getUUID(), maid.getName().getString(), size, tail);
                    data.clearAllChatMemory();
                    cleared++;
                } catch (Exception exception) {
                    MaidAiToolsMod.LOGGER.warn("could not clear history for {}: {}",
                            maid.getUUID(), exception.getMessage());
                }
            }
        }
        final int count = cleared;
        final String detail = report.isEmpty() ? "没有找到女仆" : String.join(" | ", report);
        source.sendSuccess(() -> Component.literal(
                "[maid_ai_tools] 已清空 " + count + " 个女仆的 AI 聊天记忆：" + detail), false);
        return cleared;
    }

    /** Prints (but never wipes) every maid's stored AI chat history, for inspection. */
    private static int dump(CommandSourceStack source) {
        MinecraftServer server = source.getServer();
        List<String> report = new ArrayList<>();
        int found = 0;
        for (ServerLevel level : server.getAllLevels()) {
            for (EntityMaid maid : level.getEntities(EntityTypeTest.forClass(EntityMaid.class), maid -> true)) {
                try {
                    MaidAIChatData data = maid.getAiChatManager();
                    if (data == null) {
                        continue;
                    }
                    CappedQueue<LLMMessage> history = data.getHistory();
                    int size = history == null ? 0 : history.size();
                    report.add(maid.getName().getString() + "(" + size + "条, 末尾: "
                            + describeTail(history) + ")");
                    MaidAiToolsMod.LOGGER.info("history dump maid={} name={} size={} tail={}",
                            maid.getUUID(), maid.getName().getString(), size, describeTail(history));
                    found++;
                } catch (Exception exception) {
                    MaidAiToolsMod.LOGGER.warn("could not dump history for {}: {}",
                            maid.getUUID(), exception.getMessage());
                }
            }
        }
        final int count = found;
        final String detail = report.isEmpty() ? "没有找到女仆" : String.join(" | ", report);
        source.sendSuccess(() -> Component.literal(
                "[maid_ai_tools] 共 " + count + " 个女仆的 AI 聊天记忆：" + detail), false);
        return found;
    }

    private static String describeTail(CappedQueue<LLMMessage> history) {
        if (history == null || history.isEmpty()) {
            return "空";
        }
        List<LLMMessage> all = new ArrayList<>(history.getDeque());
        int from = Math.max(0, all.size() - 4);
        StringBuilder builder = new StringBuilder();
        for (int i = from; i < all.size(); i++) {
            LLMMessage message = all.get(i);
            if (builder.length() > 0) {
                builder.append(", ");
            }
            builder.append(message.role());
            if (message.toolCalls() != null && !message.toolCalls().isEmpty()) {
                builder.append("[tool_calls]");
            }
            if (message.toolCallId() != null && !message.toolCallId().isEmpty()) {
                builder.append("[tool_id]");
            }
        }
        return builder.toString();
    }
}
