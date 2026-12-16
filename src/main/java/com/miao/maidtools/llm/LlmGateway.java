package com.miao.maidtools.llm;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Single exit for all new LLM requests. Pure Java: transport is injected, callbacks arrive on any thread
 * and are only enqueued until tick(serverTick) runs on the server thread.
 */
public final class LlmGateway {
    private LlmGateway() {}

    private static final Logger LOGGER = LogManager.getLogger("maid_ai_tools");
    private static final int DEFAULT_TIMEOUT_TICKS = 240;
    private static final long HOUR_TICKS = 72000L;
    private static final long CACHE_TTL_TICKS = 12000L;
    private static final int CACHE_MAX = 256;
    private static final UUID SHARED = new UUID(0L, 0L);

    private record Key(UUID maid, String kind) {}
    private record CacheKey(String kind, String prompt) {}
    private record CacheEntry(String text, long at) {}
    private record Arrival(Pending<?> pending, String text, String error, boolean cached) {}

    private static final class Pending<T> {
        final LlmCall call;
        final Key key;
        final long deadline;
        final Function<String, Optional<T>> parse;
        final Consumer<T> onResult;
        final Runnable onFallback;

        Pending(LlmCall call, Key key, long deadline, Function<String, Optional<T>> parse, Consumer<T> onResult, Runnable onFallback) {
            this.call = call;
            this.key = key;
            this.deadline = deadline;
            this.parse = parse;
            this.onResult = onResult;
            this.onFallback = onFallback;
        }
    }

    private static final class Budget {
        final ArrayDeque<Long> normal = new ArrayDeque<>();
        final ArrayDeque<Long> interactive = new ArrayDeque<>();
    }

    private static volatile LlmTransport transport;
    private static volatile BooleanSupplier enabled = () -> true;
    private static volatile int callsPerHour = 30;
    private static volatile int interactivePerHour = 20;

    private static long currentTick;
    private static final Map<Key, Pending<?>> inFlight = new LinkedHashMap<>();
    private static final ConcurrentLinkedQueue<Arrival> arrivals = new ConcurrentLinkedQueue<>();
    private static final Map<CacheKey, CacheEntry> cache = new LinkedHashMap<>();
    private static final Map<UUID, Budget> budgets = new HashMap<>();
    private static final LlmLedger ledger = new LlmLedger();

    public static void setTransport(LlmTransport newTransport) {
        transport = newTransport;
    }

    public static void setEnabled(BooleanSupplier toggle) {
        enabled = toggle == null ? () -> true : toggle;
    }

    public static void setLimits(int calls, int interactive) {
        callsPerHour = Math.clamp(calls, 0, 10000);
        interactivePerHour = Math.clamp(interactive, 0, 10000);
    }

    private static int timeoutOf(LlmCall call) {
        return call.timeoutTicks() <= 0 ? DEFAULT_TIMEOUT_TICKS : call.timeoutTicks();
    }

    /**
     * Called on the server thread. Returns false when nothing was scheduled (disabled, no transport,
     * duplicate in-flight request for the same maid+kind, or budget denied); callers must fall back locally.
     * When true, exactly one of onResult/onFallback is invoked during a future tick().
     */
    public static <T> boolean submit(LlmCall call, Function<String, Optional<T>> parse, Consumer<T> onResult, Runnable onFallback) {
        if (call == null || call.priority() == null || call.kind().isBlank() || call.prompt().isBlank()) return false;
        var activeTransport = transport;
        var toggle = enabled;
        if (activeTransport == null || toggle == null || !toggle.getAsBoolean()) return false;
        UUID owner = call.owner();
        String kind = call.kind();
        long now = currentTick;
        Key key = new Key(call.maid() == null ? SHARED : call.maid(), kind);

        CacheKey cacheKey = new CacheKey(kind, call.prompt());
        CacheEntry cached = cache.get(cacheKey);
        if (cached != null) {
            long age = now - cached.at();
            if (age < 0 || age >= CACHE_TTL_TICKS) {
                cache.remove(cacheKey);
                cached = null;
            }
        }
        if (cached != null) {
            var pending = new Pending<T>(call, key, now + timeoutOf(call), parse, onResult, onFallback);
            ledger.cacheHit(owner, kind);
            arrivals.add(new Arrival(pending, cached.text(), null, true));
            return true;
        }

        if (inFlight.containsKey(key)) {
            ledger.dedupeDenied(owner, kind);
            return false;
        }
        boolean interactive = call.priority() == LlmPriority.P0_INTERACTIVE;
        if (!consumeBudget(owner, interactive, now)) {
            ledger.budgetDenied(owner, kind);
            return false;
        }

        var pending = new Pending<T>(call, key, now + timeoutOf(call), parse, onResult, onFallback);
        inFlight.put(key, pending);
        ledger.sent(owner, kind);
        try {
            activeTransport.send(call,
                    text -> arrivals.add(new Arrival(pending, text, null, false)),
                    error -> arrivals.add(new Arrival(pending, null, error == null ? "transport error" : error, false)));
        } catch (RuntimeException ex) {
            arrivals.add(new Arrival(pending, null, "transport threw: " + ex.getClass().getSimpleName(), false));
        }
        return true;
    }

    private static boolean consumeBudget(UUID owner, boolean interactive, long now) {
        int limit = interactive ? interactivePerHour : callsPerHour;
        if (limit <= 0) return false;
        Budget budget = budgets.computeIfAbsent(owner == null ? SHARED : owner, k -> new Budget());
        ArrayDeque<Long> window = interactive ? budget.interactive : budget.normal;
        while (!window.isEmpty() && now - window.peekFirst() >= HOUR_TICKS) window.removeFirst();
        if (window.size() >= limit) return false;
        window.addLast(now);
        return true;
    }

    /** Processes arrivals first (even if their deadline has passed), then expires overdue in-flight requests. */
    public static void tick(long serverTick) {
        currentTick = serverTick;
        Arrival arrival;
        while ((arrival = arrivals.poll()) != null) {
            Pending<?> pending = arrival.pending();
            if (!arrival.cached()) {
                if (inFlight.get(pending.key) != pending) continue;
                inFlight.remove(pending.key);
            }
            deliver(pending, arrival.text(), arrival.error(), arrival.cached());
        }
        if (inFlight.isEmpty()) return;
        var expired = new ArrayList<Pending<?>>();
        for (var pending : inFlight.values()) {
            if (serverTick >= pending.deadline) expired.add(pending);
        }
        for (var pending : expired) {
            if (inFlight.get(pending.key) != pending) continue;
            inFlight.remove(pending.key);
            ledger.timeout(pending.call.owner(), pending.call.kind());
            fallback(pending);
        }
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static void deliver(Pending pending, String text, String error, boolean cached) {
        String kind = pending.call.kind();
        UUID owner = pending.call.owner();
        if (error != null || text == null) {
            ledger.error(owner, kind);
            fallback(pending);
            return;
        }
        Object parsed;
        try {
            parsed = pending.parse == null ? null : pending.parse.apply(text);
        } catch (RuntimeException ex) {
            parsed = null;
        }
        if (!(parsed instanceof Optional result) || result.isEmpty() || result.get() == null) {
            ledger.formatFail(owner, kind);
            if (cached) cache.remove(new CacheKey(kind, pending.call.prompt()));
            fallback(pending);
            return;
        }
        ledger.ok(owner, kind);
        if (!cached) putCache(kind, pending.call.prompt(), text);
        try {
            if (pending.onResult != null) pending.onResult.accept(result.get());
        } catch (RuntimeException ex) {
            LOGGER.warn("llm result callback failed kind={} error={}", kind, ex.toString());
        }
    }

    private static void fallback(Pending<?> pending) {
        try {
            if (pending.onFallback != null) pending.onFallback.run();
        } catch (RuntimeException ex) {
            LOGGER.warn("llm fallback callback failed kind={} error={}", pending.call.kind(), ex.toString());
        }
    }

    private static void putCache(String kind, String prompt, String text) {
        CacheKey key = new CacheKey(kind, prompt);
        cache.remove(key);
        cache.put(key, new CacheEntry(text, currentTick));
        while (cache.size() > CACHE_MAX) cache.remove(cache.keySet().iterator().next());
    }

    public static void reportGuardFailure(String kind) {
        ledger.guardFail(kind);
    }

    public static String report(UUID owner) {
        return ledger.report(owner);
    }

    /** Clears runtime state only; transport, enabled toggle and limits remain configured. */
    public static void reset() {
        arrivals.clear();
        inFlight.clear();
        cache.clear();
        budgets.clear();
        ledger.reset();
        currentTick = 0;
    }
}
