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
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.entity.EntityTypeTest;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Maid-initiated proposals: up to a configured number per maid per game day (default 2) spaced at
 * least 6000 ticks apart. The program generates 0-4 promises that are guaranteed to be verifiable
 * (item wish, craved food, remembered far site, next time of day, rain while clear, plus right-now
 * offers when rain/snow just started or dawn/dusk is near); the model only picks one and words the
 * invite. A decline or silence costs no value; a decline only puts that category on cooldown for one
 * game day. Any failure simply means "no proposal this time".
 */
public final class PromiseProposer {
    private static final Logger LOG = LogManager.getLogger("maid_ai_tools");
    private static final Set<String> PRECIOUS = Set.of("钻石", "下界合金", "附魔金苹果", "金苹果", "绿宝石", "鞘翅", "不死图腾", "信标");
    private static final int CHECK_INTERVAL_TICKS = 200;
    private static final Map<UUID, PromiseCandidates.WeatherTrack> WEATHER = new java.util.HashMap<>();
    private static final Set<String> NOW_OFFERS = new HashSet<>();

    private PromiseProposer() {}

    public static void reset() {
        WEATHER.clear();
        NOW_OFFERS.clear();
    }

    /** True when this promise was accepted from a "right now" offer (skips the invite cooldown). */
    public static boolean isNow(EntityMaid maid, int threadId) {
        return maid != null && NOW_OFFERS.contains(maid.getUUID() + ":" + threadId);
    }

    static void clearNow(EntityMaid maid, int threadId) {
        if (maid != null) NOW_OFFERS.remove(maid.getUUID() + ":" + threadId);
    }

    /** Called by PromiseLoop.tick every 20 ticks; does real work only every 200 ticks. */
    public static void tick(MinecraftServer server) {
        if (server == null || server.getTickCount() % CHECK_INTERVAL_TICKS != 0) return;
        if (!MaidConfig.LIFE_AI.get()) return;
        Set<UUID> submittedOwners = new HashSet<>();
        for (ServerLevel level : server.getAllLevels()) {
            for (EntityMaid m : level.getEntities(EntityTypeTest.forClass(EntityMaid.class), e -> e.isAlive() && !e.isRemoved())) {
                if (m.getOwnerUUID() == null) continue;
                try {
                    consider(server, m, submittedOwners);
                } catch (RuntimeException ex) {
                    LOG.warn("promise propose check skipped maid={}: {}", m.getUUID(), ex.toString());
                }
            }
        }
    }

    private static void consider(MinecraftServer server, EntityMaid m, Set<UUID> submittedOwners) {
        long now = m.level().getGameTime();
        PromiseCandidates.WeatherTrack track = PromiseCandidates.trackWeather(WEATHER.get(m.getUUID()),
                PromiseSense.snapshot(m, null).weather(), now);
        WEATHER.put(m.getUUID(), track);
        UUID ownerId = m.getOwnerUUID();
        ServerPlayer owner = server.getPlayerList().getPlayer(ownerId);
        if (submittedOwners.contains(ownerId)) return;
        if (owner == null || owner.level() != m.level() || !owner.isAlive() || owner.isSpectator()) return;
        if (PromiseBridge.ritualActive(m)) return;
        CompoundTag book = PromiseBridge.book(m, false);
        if (book == null) return;
        List<Promise> open = PromiseBook.active(book);
        for (Promise p : open) if (p.state() == PromiseState.PROPOSED) return;
        if (open.size() >= PromiseBook.MAX_ACTIVE) return;
        if (ownerHasPending(owner, m)) return;
        long day = PromiseBridge.day(m);
        int perDay = MaidConfig.PROMISE_OFFERS_PER_DAY.get();
        if (!PromiseBridge.calmNear(m, owner, 8)) return;
        if (!PromiseMemo.offerAllowed(book, day, now, perDay)) return;
        PromiseWorld world = PromiseSense.snapshot(m, owner);
        Optional<String> wish = PromiseBridge.wishItem(m);
        String wishName = wish.map(PromiseBridge::itemName).orElse("");
        Optional<String> craved = PromiseBridge.cravedFood(m);
        String cravedName = craved.map(PromiseBridge::itemName).orElse("");
        List<PromiseCandidates.Site> sites = sites(owner, m);
        boolean rainStarted = PromiseCandidates.weatherStarted(track, world.weather(), now, "rain");
        boolean snowStarted = PromiseCandidates.weatherStarted(track, world.weather(), now, "snow");
        List<PromiseCandidates.Candidate> candidates = PromiseCandidates.build(new PromiseCandidates.Input(
                world.weather(), world.timeOfDay(), m.level().getDayTime(), wish, wishName, sites, open,
                c -> PromiseMemo.declineCooling(book, c, now), c -> PromiseMemo.weight(book, c, now),
                rainStarted, snowStarted, craved, cravedName));
        if (candidates.isEmpty()) return;
        long dayTime = Math.floorMod(m.level().getDayTime(), 24000L);
        boolean anyNow = candidates.stream().anyMatch(PromiseCandidates.Candidate::now);
        if (!anyNow && PromiseMemo.offerCount(book, day) == 0 && dayTime < PromiseCandidates.dailyOffset(m.getUUID(), day)) return;
        String maidName = m.getName().getString();
        String persona = PromiseBridge.persona(m, 600);
        Set<String> watchlist = new HashSet<>(PromiseBridge.watchlist(owner, m));
        watchlist.addAll(PRECIOUS);
        FactSheet facts = new FactSheet();
        List<String> memories = PromiseBridge.recentMemories(m, 5);
        int start = 0;
        if (wish.isPresent()) {
            facts.event("我现在的心愿是想要" + (wishName.isBlank() ? wish.get() : wishName));
        } else if (!memories.isEmpty()) {
            facts.event(memories.get(0));
            start = 1;
        }
        for (int i = start; i < memories.size() && i - start < 4; i++) if (facts.event(memories.get(i)) == null) break;
        facts.allowName(maidName);
        facts.allowName("主人");
        for (PromiseCandidates.Candidate c : candidates) if (c.label() != null && !c.label().isBlank()) facts.allowName(c.label());
        for (String n : watchlist) facts.allowName(n);
        List<String> lines = new ArrayList<>();
        List<String> describedLines = new ArrayList<>();
        for (int i = 0; i < candidates.size(); i++) {
            PromiseCandidates.Candidate c = candidates.get(i);
            String body = PromiseText.candidateDescription(c.category(), c.condition(), c.label(), c.now());
            lines.add("c" + (i + 1) + " " + body);
            describedLines.add(body);
        }
        // Numbers written in the offered candidates (e.g. "3天内", "约120格", "去过3次") are facts for this prompt; the cN ids are not.
        for (long n : PromiseCandidates.numbersIn(describedLines)) facts.allowNumber(n);
        String prompt = PromisePrompts.proposeV1(maidName, persona, facts, lines);
        CompoundTag writeBook = PromiseBridge.book(m, true);
        if (writeBook == null) return;
        // Occupy today's offer slot right before the request actually goes out.
        if (!PromiseMemo.markOffer(writeBook, day, now)) return;
        int timeout = Math.max(20, MaidConfig.LLM_TIMEOUT_SECONDS.get() * 20);
        var call = new LlmCall(m.getUUID(), ownerId, "promise.propose", LlmPriority.P2_INTROSPECTION, prompt, timeout);
        final List<PromiseCandidates.Candidate> offered = List.copyOf(candidates);
        final boolean[] refunded = {false};
        Runnable refund = () -> {
            if (!refunded[0]) {
                refunded[0] = true;
                long refundNow = now;
                try { refundNow = Math.max(now, m.level().getGameTime()); } catch (RuntimeException ignored) { }
                PromiseMemo.refundOffer(writeBook, day, refundNow);
            }
        };
        boolean sent = LlmGateway.submit(call, raw -> PromisePrompts.proposeOutput(raw, offered.size()),
                parsed -> onParsed(server, ownerId, m.getUUID(), offered, parsed, facts, watchlist),
                () -> {
                    refund.run();
                    LOG.debug("promise propose fallback maid={}", m.getUUID());
                });
        if (!sent) {
            refund.run();
            LOG.debug("promise propose not sent maid={}", m.getUUID());
        } else {
            submittedOwners.add(ownerId);
        }
    }

    /** At most one PROPOSED proposal per owner at a time across all her loaded maids. */
    private static boolean ownerHasPending(ServerPlayer owner, EntityMaid self) {
        for (EntityMaid other : PromiseBridge.ownedLoaded(owner)) {
            if (other == null || other.getUUID().equals(self.getUUID())) continue;
            CompoundTag b = PromiseBridge.book(other, false);
            if (b == null) continue;
            for (Promise p : PromiseBook.active(b)) if (p.state() == PromiseState.PROPOSED) return true;
        }
        return false;
    }

    /** Same-dimension remembered sites in priority order (most visits first), labels relative to the owner. */
    private static List<PromiseCandidates.Site> sites(ServerPlayer owner, EntityMaid maid) {
        String dim = maid.level().dimension().location().toString();
        BlockPos from = owner.blockPosition();
        long dayTime = maid.level().getDayTime();
        record Row(String key, String label, double distance, int visits, long time) {}
        List<Row> rows = new ArrayList<>();
        for (CompoundTag site : PromiseBridge.sites(maid)) {
            if (!dim.equals(site.getString("dim"))) continue;
            BlockPos pos = BlockPos.of(site.getLong("pos"));
            long time = site.getLong("time");
            long daysAgo = Math.max(0, (dayTime - time) / 24000L);
            String label = PromiseText.placeLabel(pos.getX() - from.getX(), pos.getZ() - from.getZ(), site.getInt("visits"), daysAgo);
            rows.add(new Row(String.valueOf(time), label, Math.sqrt(pos.distSqr(maid.blockPosition())), site.getInt("visits"), time));
        }
        rows.sort(Comparator.comparingInt(Row::visits).reversed().thenComparing(Comparator.comparingLong(Row::time).reversed()));
        List<PromiseCandidates.Site> out = new ArrayList<>();
        for (Row row : rows) out.add(new PromiseCandidates.Site(row.key(), row.label(), row.distance()));
        return out;
    }

    private static void onParsed(MinecraftServer server, UUID ownerId, UUID maidId, List<PromiseCandidates.Candidate> offered,
                                 Map<String, String> parsed, FactSheet facts, Set<String> watchlist) {
        try {
            if (server == null || server.isStopped()) return;
            String pick = parsed.getOrDefault("pick", "NONE");
            if (pick.equals("NONE")) {
                LOG.debug("promise propose none maid={}", maidId);
                return;
            }
            if (pick.length() < 2 || pick.charAt(0) != 'c') return;
            int index;
            try {
                index = Integer.parseInt(pick.substring(1));
            } catch (NumberFormatException ex) {
                return;
            }
            if (index < 1 || index > offered.size()) return;
            PromiseCandidates.Candidate chosen = offered.get(index - 1);
            ServerPlayer p = server.getPlayerList().getPlayer(ownerId);
            if (p == null) return;
            EntityMaid m = MaidRegistry.liveEntity(server, maidId);
            if (m == null || !m.isAlive() || m.isRemoved() || !m.isOwnedBy(p) || m.level() != p.level()) return;
            if (PromiseBridge.ritualActive(m)) {
                LOG.info("promise propose skipped ritual active maid={}", maidId);
                return;
            }
            FactGuard.Verdict verdict = FactGuard.check(facts, parsed, List.of("line"), List.of(), watchlist);
            if (!verdict.ok()) {
                LOG.info("promise propose guard rejected maid={} reason={}", maidId, verdict.reason());
                LlmGateway.reportGuardFailure("promise.propose");
                return;
            }
            String line = parsed.getOrDefault("line", "").strip();
            if (line.isEmpty()) return;
            CompoundTag book = PromiseBridge.book(m, true);
            if (book == null) return;
            long now = m.level().getGameTime();
            boolean nowOffer = chosen.now();
            int days = nowOffer ? 1 : 3;
            // Right-now offers start immediately after confirmation, so conditionTrueNow is false to skip the 1200-tick anti-rush wait.
            boolean trueNow = !nowOffer && PromisePredicates.holds(chosen.condition(), PromiseSense.snapshot(m, p));
            Optional<Promise> proposed = PromiseBook.propose(book, PromiseParty.MAID, chosen.category(), chosen.condition(), days, now, trueNow);
            if (proposed.isEmpty()) {
                LOG.info("promise propose skipped state changed maid={}", maidId);
                return;
            }
            Promise promise = proposed.get();
            if (nowOffer) NOW_OFFERS.add(maidId + ":" + promise.threadId());
            String described = PromiseText.describe(promise.category(), promise.condition(), chosen.label());
            LOG.info("promise offered maid={} thread={} category={} cond={}:{}", maidId, promise.threadId(),
                    promise.category().name(), promise.condition().type(), promise.condition().value());
            PromiseBridge.bubble(m, line);
            String tail = nowOffer ? "（现在答应，她就过来一起看）" : "";
            PromiseBridge.tell(p, "[" + m.getName().getString() + "] " + line + "（约定：" + PromiseText.withDays(described, days)
                    + "。直接说“好呀”或“下次吧”，也可回复 ---约定+ / ---约定-）" + tail);
        } catch (RuntimeException ex) {
            LOG.warn("promise propose callback failed: {}", ex.toString());
        }
    }
}
