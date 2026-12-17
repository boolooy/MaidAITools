package com.miao.maidtools.promise;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.miao.maidtools.MaidConfig;
import com.miao.maidtools.MaidRegistry;
import com.miao.maidtools.PromiseBridge;
import com.miao.maidtools.llm.FactGuard;
import com.miao.maidtools.llm.FactSheet;
import com.miao.maidtools.llm.LlmCall;
import com.miao.maidtools.llm.LlmGateway;
import com.miao.maidtools.llm.LlmPriority;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.entity.EntityTypeTest;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * After a promise is kept, she says one short line in her own voice about what really happened and picks
 * an afterglow. The model output is schema-parsed and FactGuard-checked; anything rejected falls back to
 * program text and a deterministic echo. Afterglow never changes relationship values, only memory and
 * future behaviour: RECALL (mention it next time), PROPOSE_AGAIN, KEEPSAKE (gift promise), QUIET.
 */
public final class PromiseReflect {
    private static final Logger LOG = LogManager.getLogger("maid_ai_tools");
    private static final Set<String> PRECIOUS = Set.of("钻石", "下界合金", "附魔金苹果", "金苹果", "绿宝石", "鞘翅", "不死图腾", "信标");
    private static final int MAX_FACTS_AFTER_FIRST = 5;
    private static final long BUBBLE_RETRY_TICKS = 600;
    private static final int MAX_PENDING_BUBBLES = 8;
    private static final List<PendingBubble> PENDING = new ArrayList<>();

    private PromiseReflect() {}

    private record PendingBubble(UUID maid, String line, long expiresAt) {}

    public static void reset() {
        PENDING.clear();
    }

    /** Called from PromiseLoop.kept: build facts, ask the model for line|echo|ref, fall back on any failure. */
    public static void start(ServerPlayer ownerOrNull, EntityMaid maid, Promise p, String described) {
        MinecraftServer server = null;
        try {
            if (maid == null || p == null) return;
            server = maid.level().getServer();
            boolean gift = p.category() == PromiseCategory.GIVE_ITEM;
            UUID ownerId = maid.getOwnerUUID();
            if (ownerId == null) return;
            String desc = described == null ? "" : described;
            String maidName = maid.getName().getString();
            String persona = PromiseBridge.persona(maid, 600);
            List<String> memories = PromiseBridge.recentMemories(maid, MAX_FACTS_AFTER_FIRST);
            Set<String> watchlist = new HashSet<>(PromiseBridge.watchlist(ownerOrNull, maid));
            watchlist.addAll(PRECIOUS);
            FactSheet facts;
            String prompt;
            while (true) {
                facts = buildFacts(maidName, desc, memories, watchlist, p);
                prompt = PromisePrompts.reflectV1(maidName, persona, facts, gift);
                if (prompt.codePointCount(0, prompt.length()) <= PromisePrompts.MAX_PROMPT_CODE_POINTS || memories.isEmpty()) break;
                memories = memories.subList(0, memories.size() - 1);
            }
            int timeout = Math.max(20, MaidConfig.LLM_TIMEOUT_SECONDS.get() * 20);
            var call = new LlmCall(maid.getUUID(), ownerId, "promise.reflect", LlmPriority.P1_REACTION, prompt, timeout);
            final FactSheet sheet = facts;
            final Set<String> watch = watchlist;
            final MinecraftServer runningServer = server;
            final UUID maidId = maid.getUUID();
            boolean sent = LlmGateway.submit(call, PromisePrompts.REFLECT_V1::parse,
                    parsed -> onParsed(runningServer, ownerId, maidId, p, desc, parsed, sheet, watch),
                    () -> fallback(runningServer, maidId, p, desc));
            if (!sent) fallback(server, maidId, p, desc);
        } catch (RuntimeException ex) {
            LOG.warn("promise reflect start failed: {}", ex.toString());
            try { fallback(server, maid.getUUID(), p, described == null ? "" : described); } catch (RuntimeException ignored) { }
        }
    }

    private static FactSheet buildFacts(String maidName, String described, List<String> memories, Set<String> watchlist, Promise p) {
        FactSheet facts = new FactSheet();
        facts.event("和主人说好" + described + "，现在做到了");
        for (String memory : memories) if (facts.event(memory) == null) break;
        facts.allowName(maidName);
        facts.allowName("主人");
        if (p.category() == PromiseCategory.GIVE_ITEM) {
            String item = PromiseBridge.itemName(p.condition().value());
            if (!item.isEmpty()) facts.allowName(item);
        }
        for (String name : watchlist) facts.allowName(name);
        return facts;
    }

    private static void onParsed(MinecraftServer server, UUID ownerId, UUID maidId, Promise p, String described,
                                 Map<String, String> parsed, FactSheet facts, Set<String> watchlist) {
        try {
            if (server == null || server.isStopped()) return;
            ServerPlayer owner = server.getPlayerList().getPlayer(ownerId);
            if (owner == null) return;
            EntityMaid m = MaidRegistry.liveEntity(server, maidId);
            if (m == null || !m.isAlive() || m.isRemoved() || !m.isOwnedBy(owner)) return;
            FactGuard.Verdict verdict = FactGuard.check(facts, parsed, List.of("line"), List.of("ref"), watchlist);
            if (!verdict.ok()) {
                LOG.info("promise reflect guard rejected maid={} thread={} reason={}", maidId, p.threadId(), verdict.reason());
                LlmGateway.reportGuardFailure("promise.reflect");
                fallback(server, maidId, p, described);
                return;
            }
            String line = parsed.getOrDefault("line", "").strip();
            PromiseMemo.Echo echo;
            try {
                echo = PromiseMemo.Echo.valueOf(parsed.getOrDefault("echo", "QUIET"));
            } catch (IllegalArgumentException ex) {
                echo = PromiseMemo.Echo.QUIET;
            }
            if (echo == PromiseMemo.Echo.KEEPSAKE && p.category() != PromiseCategory.GIVE_ITEM) echo = PromiseMemo.Echo.QUIET;
            LOG.info("promise reflected maid={} thread={} echo={} line={}", maidId, p.threadId(), echo.name(), line);
            applyAfterglow(server, m, owner, p, described, echo);
            showOrQueue(server, m, line);
        } catch (RuntimeException ex) {
            LOG.warn("promise reflect callback failed: {}", ex.toString());
        }
    }

    /** Local fallback: program line and deterministic echo (gift promise -> KEEPSAKE, otherwise QUIET). */
    private static void fallback(MinecraftServer server, UUID maidId, Promise p, String described) {
        try {
            if (server == null || server.isStopped() || p == null) return;
            EntityMaid m = MaidRegistry.liveEntity(server, maidId);
            if (m == null || !m.isAlive() || m.isRemoved()) return;
            ServerPlayer owner = m.getOwnerUUID() == null ? null : server.getPlayerList().getPlayer(m.getOwnerUUID());
            PromiseMemo.Echo echo = p.category() == PromiseCategory.GIVE_ITEM ? PromiseMemo.Echo.KEEPSAKE : PromiseMemo.Echo.QUIET;
            LOG.info("promise reflect fallback maid={} thread={} echo={}", maidId, p.threadId(), echo.name());
            applyAfterglow(server, m, owner, p, described, echo);
            showOrQueue(server, m, PromiseText.keptLine(p.category()));
        } catch (RuntimeException ex) {
            LOG.warn("promise reflect fallback failed: {}", ex.toString());
        }
    }

    private static void applyAfterglow(MinecraftServer server, EntityMaid m, ServerPlayer owner, Promise p, String described, PromiseMemo.Echo echo) {
        CompoundTag book = PromiseBridge.book(m, true);
        if (book == null) return;
        long now = m.level().getGameTime();
        switch (echo) {
            case RECALL, PROPOSE_AGAIN -> PromiseMemo.addEcho(book, p.threadId(), echo, p.category(), p.condition(), now);
            case KEEPSAKE -> {
                PromiseMemo.addEcho(book, p.threadId(), echo, p.category(), p.condition(), now);
                String item = PromiseBridge.itemName(p.condition().value());
                PromiseBridge.journal(m, "约定信物", item.isEmpty() ? p.condition().value() : item);
            }
            case QUIET -> {
                if (owner != null && owner.level() == m.level()) PromiseBridge.gesture(m, owner, "摇尾巴");
            }
        }
        PromiseBridge.change(m, "约定", described, "余韵：" + echoText(echo), "兑现后的余韵", "note");
    }

    private static String echoText(PromiseMemo.Echo echo) {
        return switch (echo) {
            case RECALL -> "想起";
            case PROPOSE_AGAIN -> "想再约";
            case KEEPSAKE -> "信物";
            case QUIET -> "满足";
        };
    }

    /** Bubble now, or keep it up to 600 ticks while her bubble slot is busy / she is unavailable. */
    private static void showOrQueue(MinecraftServer server, EntityMaid m, String line) {
        if (line == null || line.isBlank()) return;
        if (!PromiseBridge.ritualActive(m) && PromiseBridge.bubble(m, line)) return;
        PENDING.add(new PendingBubble(m.getUUID(), line, server.getTickCount() + BUBBLE_RETRY_TICKS));
        while (PENDING.size() > MAX_PENDING_BUBBLES) PENDING.remove(0);
    }

    /** Called by PromiseLoop.tick every 20 ticks: retry pending bubbles, then let RECALL echoes surface. */
    public static void tick(MinecraftServer server) {
        if (server == null) return;
        long clock = server.getTickCount();
        if (!PENDING.isEmpty()) {
            var it = PENDING.iterator();
            while (it.hasNext()) {
                PendingBubble pending = it.next();
                if (clock > pending.expiresAt()) {
                    it.remove();
                    continue;
                }
                EntityMaid m = MaidRegistry.liveEntity(server, pending.maid());
                if (m != null && !PromiseBridge.ritualActive(m) && PromiseBridge.bubble(m, pending.line())) it.remove();
            }
        }
        for (ServerLevel level : server.getAllLevels()) {
            for (EntityMaid m : level.getEntities(EntityTypeTest.forClass(EntityMaid.class), e -> e.isAlive() && !e.isRemoved())) {
                if (m.getOwnerUUID() == null) continue;
                try {
                    recall(server, m);
                } catch (RuntimeException ex) {
                    LOG.debug("promise recall check skipped maid={}: {}", m.getUUID(), ex.toString());
                }
            }
        }
    }

    /** Local text only: the earliest ready RECALL echo whose condition currently holds, when she is calm and together. */
    private static void recall(MinecraftServer server, EntityMaid m) {
        if (PromiseBridge.ritualActive(m)) return;
        ServerPlayer owner = server.getPlayerList().getPlayer(m.getOwnerUUID());
        if (owner == null) return;
        CompoundTag book = PromiseBridge.book(m, false);
        if (book == null || !book.contains("promiseMemo", Tag.TAG_COMPOUND)) return;
        long now = m.level().getGameTime();
        List<PromiseMemo.EchoEntry> echoes = PromiseMemo.echoes(book, now);
        boolean anyRecall = false;
        for (PromiseMemo.EchoEntry e : echoes) if (e.echo() == PromiseMemo.Echo.RECALL) { anyRecall = true; break; }
        if (!anyRecall) return;
        if (!PromiseBridge.calmNear(m, owner, 10)) return;
        PromiseWorld world = PromiseSense.snapshot(m, owner);
        if (!world.together()) return;
        Map<PromiseCondition, PromiseMemo.EchoEntry> byCondition = new LinkedHashMap<>();
        for (PromiseMemo.EchoEntry e : echoes) {
            if (e.echo() != PromiseMemo.Echo.RECALL || !PromisePredicates.holds(e.condition(), world)) continue;
            Optional<PromiseMemo.EchoEntry> ready = PromiseMemo.recallReady(book, e.condition(), now);
            if (ready.isPresent()) byCondition.putIfAbsent(e.condition(), ready.get());
        }
        if (byCondition.isEmpty()) return;
        PromiseMemo.EchoEntry best = byCondition.values().stream()
                .min(Comparator.comparingLong(PromiseMemo.EchoEntry::createdAt).thenComparingInt(PromiseMemo.EchoEntry::threadId))
                .orElse(null);
        if (best == null) return;
        String described = PromiseText.describe(best.category(), best.condition(), label(owner, m, best.category(), best.condition()));
        if (!PromiseBridge.bubble(m, PromiseText.recallLine(best.condition(), described))) return;
        PromiseMemo.usedRecall(book, best.threadId(), now);
        PromiseBridge.change(m, "约定", described, "想起", "兑现后的余韵", "note");
        LOG.info("promise recalled maid={} thread={} category={}", m.getUUID(), best.threadId(), best.category().name());
    }

    private static String label(ServerPlayer owner, EntityMaid maid, PromiseCategory category, PromiseCondition condition) {
        return switch (category) {
            case GO_PLACE -> {
                String site = PromiseBridge.siteLabel(maid, owner, condition.value());
                yield site.isEmpty() ? "那个地方" : site;
            }
            case GIVE_ITEM -> {
                String item = PromiseBridge.itemName(condition.value());
                yield item.isEmpty() ? condition.value() : item;
            }
            default -> "";
        };
    }
}
