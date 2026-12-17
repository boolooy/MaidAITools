package com.miao.maidtools.promise;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.miao.maidtools.MaidConfig;
import com.miao.maidtools.MaidRegistry;
import com.miao.maidtools.PromiseBridge;
import com.miao.maidtools.llm.LlmCall;
import com.miao.maidtools.llm.LlmGateway;
import com.miao.maidtools.llm.LlmPriority;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Listens to owner chat beside the normal maid chat (never cancels it): a keyword hit asks the model
 * for structured fields (promise.parse.v1), maps the answer through PromiseIntent and opens a
 * pending proposal that the owner confirms with ---约定+ or declines with ---约定-.
 */
public final class PromiseIntake {
    private static final Logger LOG = LogManager.getLogger("maid_ai_tools");
    private static final int MAX_PLACES = 6;

    private PromiseIntake() {}

    public static void reset() {
        // No memory state survives between servers; in-flight requests are dropped by LlmGateway.reset().
        PromiseReflect.reset();
        PromiseProposer.reset();
    }

    private record SiteRef(String key, String label, int visits, long time) {}

    /**
     * Every owner line addressed to her (GUI chat, -- remote chat, voice): a short spoken answer settles a
     * pending promise first; anything else goes to {@link #observe}. The original AI chat always continues.
     */
    public static void listen(ServerPlayer owner, EntityMaid maid, String raw) {
        try {
            if (owner == null || maid == null || raw == null || !maid.isOwnedBy(owner)) return;
            PromiseReply.Kind kind = PromiseReply.classify(raw);
            if (kind != PromiseReply.Kind.NONE) {
                boolean ritual = PromiseBridge.ritualActive(maid);
                Optional<String> reply = PromiseCommands.answer(owner, maid, kind == PromiseReply.Kind.YES);
                if (kind == PromiseReply.Kind.NO && ritual) PromiseBridge.ritualDismiss(maid, "declined");
                if (reply.isPresent()) {
                    PromiseBridge.tell(owner, reply.get());
                    LOG.info("promise spoken answer maid={} kind={}", maid.getUUID(), kind.name());
                    return;
                }
                if (kind == PromiseReply.Kind.NO && ritual) return;
            }
        } catch (RuntimeException ex) {
            LOG.warn("promise listen failed: {}", ex.toString());
        }
        if (handleRitualCall(owner, maid, raw)) return;
        observe(owner, maid, raw);
    }

    /** Owner asks to do a DO_TOGETHER promise now; a hit never reaches promise.parse. */
    private static boolean handleRitualCall(ServerPlayer owner, EntityMaid maid, String raw) {
        try {
            if (raw == null || owner == null || maid == null) return false;
            CompoundTag book = PromiseBridge.book(maid, false);
            if (book == null) return false;
            long now = maid.level().getGameTime();
            PromiseWorld world = PromiseSense.snapshot(maid, owner);
            List<Promise> active = PromiseRitualCall.activeTogether(book, world, now);
            if (active.isEmpty()) return false;
            List<Promise> startable = new ArrayList<>();
            for (Promise p : active) if (PromiseRitualCall.canStart(p, world, now)) startable.add(p);
            boolean single = startable.size() == 1;
            for (Promise p : startable) {
                if (!PromiseRitualCall.matches(raw, p.condition(), single)) continue;
                PromiseBridge.ritualStart(maid, owner, p.threadId(), p.condition(), null, "OWNER");
                return true;
            }
            for (Promise p : active) {
                boolean hit = PromiseRitualCall.matches(raw, p.condition(), false)
                        || active.size() == 1 && PromiseRitualCall.shortStart(raw);
                if (!hit) continue;
                if (!PromisePredicates.holds(p.condition(), world)) {
                    String line = PromiseText.notYetLine(p.condition());
                    if (!PromiseBridge.bubble(maid, line)) {
                        PromiseBridge.tell(owner, "[" + maid.getName().getString() + "] " + line);
                    }
                }
                return true;
            }
            return false;
        } catch (RuntimeException ex) {
            LOG.warn("promise ritual call failed: {}", ex.toString());
            return false;
        }
    }

    /** Observe an owner chat line addressed to her maid. Never throws and never alters the original chat. */
    public static void observe(ServerPlayer owner, EntityMaid maid, String raw) {
        try {
            if (owner == null || maid == null || raw == null) return;
            if (!maid.isOwnedBy(owner)) return;
            if (!MaidConfig.LIFE_AI.get()) return;
            if (!PromiseIntent.likely(raw)) return;
            var refs = siteRefs(owner, maid);
            Map<String, String> places = new LinkedHashMap<>();
            Map<String, String> labels = new LinkedHashMap<>();
            List<String> lines = new ArrayList<>();
            for (int i = 0; i < refs.size() && i < MAX_PLACES; i++) {
                SiteRef ref = refs.get(i);
                String place = "p" + (i + 1);
                places.put(place, ref.key);
                labels.put(ref.key, ref.label);
                lines.add(place + " " + ref.label);
            }
            String prompt = PromisePrompts.parseV1(raw, lines);
            int timeout = Math.max(20, MaidConfig.LLM_TIMEOUT_SECONDS.get() * 20);
            var call = new LlmCall(maid.getUUID(), owner.getUUID(), "promise.parse", LlmPriority.P0_INTERACTIVE, prompt, timeout);
            MinecraftServer server = owner.server;
            boolean sent = LlmGateway.submit(call, PromisePrompts::parseOutput,
                    parsed -> handle(server, owner.getUUID(), maid.getUUID(), parsed, places, labels),
                    () -> LOG.debug("promise parse fallback maid={}", maid.getUUID()));
            if (!sent) LOG.debug("promise parse not sent maid={}", maid.getUUID());
        } catch (RuntimeException ex) {
            LOG.warn("promise intake failed: {}", ex.toString());
        }
    }

    private static List<SiteRef> siteRefs(ServerPlayer owner, EntityMaid maid) {
        String dim = maid.level().dimension().location().toString();
        BlockPos from = owner.blockPosition();
        long dayTime = maid.level().getDayTime();
        List<SiteRef> refs = new ArrayList<>();
        for (CompoundTag site : PromiseBridge.sites(maid)) {
            if (!dim.equals(site.getString("dim"))) continue;
            BlockPos pos = BlockPos.of(site.getLong("pos"));
            long time = site.getLong("time");
            long daysAgo = Math.max(0, (dayTime - time) / 24000L);
            String label = PromiseText.placeLabel(pos.getX() - from.getX(), pos.getZ() - from.getZ(), site.getInt("visits"), daysAgo);
            refs.add(new SiteRef(String.valueOf(time), label, site.getInt("visits"), time));
        }
        refs.sort(Comparator.comparingInt(SiteRef::visits).reversed().thenComparing(Comparator.comparingLong(SiteRef::time).reversed()));
        return refs;
    }

    private static void handle(MinecraftServer server, UUID ownerId, UUID maidId, Map<String, String> parsed,
                               Map<String, String> places, Map<String, String> labels) {
        try {
            if (server == null) return;
            ServerPlayer p = server.getPlayerList().getPlayer(ownerId);
            if (p == null) return;
            EntityMaid m = MaidRegistry.liveEntity(server, maidId);
            if (m == null || !m.isAlive() || m.isRemoved() || !m.isOwnedBy(p) || m.level() != p.level()) return;
            Optional<PromiseIntent.Draft> maybe = PromiseIntent.interpret(parsed, places, PromiseBridge::itemIdByName);
            if (maybe.isEmpty()) {
                LOG.debug("promise parse ignored maid={} parsed={}", maidId, parsed);
                return;
            }
            PromiseIntent.Draft draft = maybe.get();
            long now = m.level().getGameTime();
            CompoundTag book = PromiseBridge.book(m, true);
            if (book == null) return;
            String name = m.getName().getString();
            if (PromiseBook.active(book).size() >= PromiseBook.MAX_ACTIVE) {
                PromiseBridge.tell(p, "[" + name + "] 我们已经有好多约定了，先完成几个吧。");
                return;
            }
            // One pending proposal per owner: retire the other loaded maids' pending ones first.
            for (EntityMaid other : PromiseBridge.ownedLoaded(p)) {
                if (other == m) continue;
                CompoundTag otherBook = PromiseBridge.book(other, false);
                if (otherBook == null) continue;
                for (Promise open : PromiseBook.active(otherBook)) {
                    if (open.state() == PromiseState.PROPOSED) PromiseBook.resolve(otherBook, open.threadId(), PromiseState.CANCELLED, now);
                }
            }
            boolean trueNow = PromisePredicates.holds(draft.condition(), PromiseSense.snapshot(m, p));
            Optional<Promise> proposed = PromiseBook.propose(book, PromiseParty.OWNER, draft.category(), draft.condition(), draft.days(), now, trueNow);
            if (proposed.isEmpty()) {
                PromiseBridge.tell(p, "[" + name + "] 我们已经有好多约定了，先完成几个吧。");
                return;
            }
            Promise promise = proposed.get();
            String label = switch (promise.category()) {
                case GO_PLACE -> labels.getOrDefault(promise.condition().value(), "");
                case GIVE_ITEM -> {
                    String item = PromiseBridge.itemName(promise.condition().value());
                    yield item.isEmpty() ? promise.condition().value() : item;
                }
                default -> "";
            };
            String described = PromiseText.describe(promise.category(), promise.condition(), label);
            LOG.info("promise proposed maid={} thread={} category={} cond={}:{} days={}", maidId, promise.threadId(),
                    promise.category().name(), promise.condition().type(), promise.condition().value(), draft.days());
            PromiseBridge.bubble(m, "那我们说好了：" + described + "？");
            PromiseBridge.tell(p, "[" + name + "] 那我们说好了：" + PromiseText.withDays(described, draft.days())
                    + "？直接对她说“好呀/一言为定”或“算了”，也可回复 ---约定+ / ---约定-。");
        } catch (RuntimeException ex) {
            LOG.warn("promise intake callback failed: {}", ex.toString());
        }
    }
}
