package com.miao.maidtools;

import com.miao.maidtools.llm.LlmCall;
import com.miao.maidtools.llm.LlmGateway;
import com.miao.maidtools.llm.LlmPriority;
import com.miao.maidtools.llm.LlmTransport;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Function;

public class LlmGatewayCheck {
    private static int checks = 0;
    private static final UUID MAID_A = new UUID(1, 1);
    private static final UUID MAID_B = new UUID(2, 2);
    private static final UUID OWNER_A = new UUID(11, 11);
    private static final UUID OWNER_B = new UUID(22, 22);
    private static final Function<String, Optional<String>> TEXT = raw -> raw.startsWith("ok:") ? Optional.of(raw.substring(3)) : Optional.empty();

    private static void ok(boolean condition, String what) {
        checks++;
        if (!condition) throw new AssertionError(what);
    }

    private static final class Req {
        final LlmCall call;
        final Consumer<String> onText;
        final Consumer<String> onError;
        Req(LlmCall call, Consumer<String> onText, Consumer<String> onError) { this.call = call; this.onText = onText; this.onError = onError; }
        void text(String text) { onText.accept(text); }
        void error(String error) { onError.accept(error); }
    }

    private static final class Fake implements LlmTransport {
        final List<Req> requests = new ArrayList<>();
        boolean throwSync;
        @Override public void send(LlmCall call, Consumer<String> onText, Consumer<String> onError) {
            if (throwSync) throw new IllegalStateException("sync boom");
            requests.add(new Req(call, onText, onError));
        }
        Req last() { return requests.get(requests.size() - 1); }
    }

    private static final class Sink<T> implements Consumer<T> {
        final List<T> values = new ArrayList<>();
        final List<String> fallbacks = new ArrayList<>();
        int fallbackCalls;
        @Override public void accept(T value) { values.add(value); }
        Runnable fallback() { return () -> { fallbackCalls++; fallbacks.add("fallback"); }; }
    }

    private static Fake fresh(int calls, int interactive) {
        LlmGateway.reset();
        Fake fake = new Fake();
        LlmGateway.setTransport(fake);
        LlmGateway.setEnabled(() -> true);
        LlmGateway.setLimits(calls, interactive);
        return fake;
    }

    private static LlmCall call(UUID maid, UUID owner, String kind, LlmPriority priority, String prompt, int timeout) {
        return new LlmCall(maid, owner, kind, priority, prompt, timeout);
    }

    public static void main(String[] args) throws Exception {
        // 1. success, thread confinement, exactly once, late duplicate ignored
        var fake = fresh(30, 20);
        var sink = new Sink<String>();
        LlmGateway.tick(0);
        ok(LlmGateway.submit(call(MAID_A, OWNER_A, "ping", LlmPriority.P0_INTERACTIVE, "p1", 100), TEXT, sink, sink.fallback()), "submit success accepted");
        ok(fake.requests.size() == 1, "one transport call");
        ok(sink.values.isEmpty() && sink.fallbackCalls == 0, "no callback before tick");
        final Req threadReq = fake.last();
        Thread thread = new Thread(() -> threadReq.text("ok:hi"));
        thread.start();
        thread.join();
        ok(sink.values.isEmpty(), "callback from another thread is only enqueued");
        LlmGateway.tick(1);
        ok(sink.values.equals(List.of("hi")) && sink.fallbackCalls == 0, "tick delivers parsed result");
        fake.last().text("ok:again");
        fake.last().error("late error");
        LlmGateway.tick(2);
        ok(sink.values.size() == 1 && sink.fallbackCalls == 0, "duplicate/late callbacks ignored");
        String report = LlmGateway.report(OWNER_A);
        ok(report.contains("ping 发送1 成功1 格式失败0 校验失败0 超时0 错误0 缓存0 预算拒绝0 去重拒绝0"), "report counts success: " + report);

        // 2. format failure -> fallback, not cached
        fake = fresh(30, 20);
        sink = new Sink<>();
        ok(LlmGateway.submit(call(MAID_A, OWNER_A, "fmt", LlmPriority.P1_REACTION, "same", 100), TEXT, sink, sink.fallback()), "submit fmt");
        fake.last().text("invalid output");
        LlmGateway.tick(1);
        ok(sink.values.isEmpty() && sink.fallbackCalls == 1, "format failure goes to fallback once");
        ok(LlmGateway.report(OWNER_A).contains("fmt 发送1 成功0 格式失败1"), "format failure counted");
        ok(LlmGateway.submit(call(MAID_A, OWNER_A, "fmt", LlmPriority.P1_REACTION, "same", 100), TEXT, sink, sink.fallback()), "resubmit after format failure");
        ok(fake.requests.size() == 2, "failed parse is not cached");

        // 3. parser throws / returns null / returns empty
        fake = fresh(30, 20);
        sink = new Sink<>();
        ok(LlmGateway.submit(call(MAID_A, OWNER_A, "throw", LlmPriority.P1_REACTION, "p", 100), raw -> { throw new IllegalStateException("parser"); }, sink, sink.fallback()), "submit parser throw");
        fake.last().text("ok:x");
        LlmGateway.tick(1);
        ok(sink.values.isEmpty() && sink.fallbackCalls == 1, "throwing parser falls back");
        ok(LlmGateway.submit(call(MAID_A, OWNER_A, "nullparse", LlmPriority.P1_REACTION, "p", 100), raw -> null, sink, sink.fallback()), "submit null parse result");
        fake.last().text("ok:x");
        LlmGateway.tick(2);
        ok(sink.fallbackCalls == 2, "null Optional treated as format failure");
        ok(LlmGateway.report(OWNER_A).contains("throw 发送1 成功0 格式失败1") && LlmGateway.report(OWNER_A).contains("nullparse 发送1 成功0 格式失败1"), "parser failures counted");

        // 4. transport error
        fake = fresh(30, 20);
        sink = new Sink<>();
        ok(LlmGateway.submit(call(MAID_A, OWNER_A, "err", LlmPriority.P1_REACTION, "p", 100), TEXT, sink, sink.fallback()), "submit err");
        fake.last().error("503");
        LlmGateway.tick(1);
        ok(sink.fallbackCalls == 1 && sink.values.isEmpty(), "transport error falls back");
        ok(LlmGateway.report(OWNER_A).contains("err 发送1 成功0 格式失败0 校验失败0 超时0 错误1"), "transport error counted");

        // 5. synchronous throw from transport
        fake = fresh(30, 20);
        fake.throwSync = true;
        sink = new Sink<>();
        ok(LlmGateway.submit(call(MAID_A, OWNER_A, "sync", LlmPriority.P1_REACTION, "p", 100), TEXT, sink, sink.fallback()), "submit sync throw accepted");
        ok(sink.fallbackCalls == 0, "sync throw not handled before tick");
        LlmGateway.tick(1);
        ok(sink.fallbackCalls == 1 && fake.requests.isEmpty(), "sync throw falls back on next tick");
        ok(LlmGateway.report(OWNER_A).contains("sync 发送1 成功0 格式失败0 校验失败0 超时0 错误1"), "sync throw counted as error");

        // 6. timeout, late result ignored, key freed, default timeout
        fake = fresh(30, 20);
        sink = new Sink<>();
        LlmGateway.tick(10);
        ok(LlmGateway.submit(call(MAID_A, OWNER_A, "slow", LlmPriority.P1_REACTION, "p", 10), TEXT, sink, sink.fallback()), "submit slow");
        Req slowReq = fake.last();
        LlmGateway.tick(19);
        ok(sink.fallbackCalls == 0, "not yet timed out");
        LlmGateway.tick(20);
        ok(sink.fallbackCalls == 1 && sink.values.isEmpty(), "timeout at deadline");
        ok(LlmGateway.report(OWNER_A).contains("slow 发送1 成功0 格式失败0 校验失败0 超时1 错误0"), "timeout counted");
        slowReq.text("ok:late");
        LlmGateway.tick(21);
        ok(sink.fallbackCalls == 1 && sink.values.isEmpty(), "late result after timeout ignored");
        ok(LlmGateway.submit(call(MAID_A, OWNER_A, "slow", LlmPriority.P1_REACTION, "p", 0), TEXT, sink, sink.fallback()), "same key resubmitted after timeout, default timeout");
        Req defaultReq = fake.last();
        LlmGateway.tick(21 + 239);
        ok(sink.values.isEmpty() && sink.fallbackCalls == 1, "default timeout 240 not elapsed at 239");
        LlmGateway.tick(21 + 240);
        ok(sink.fallbackCalls == 2, "default timeout 240 elapsed");
        defaultReq.error("too late");

        // 7. arrival wins when it is processed in the same tick as timeout
        fake = fresh(30, 20);
        sink = new Sink<>();
        LlmGateway.tick(100);
        ok(LlmGateway.submit(call(MAID_A, OWNER_A, "race", LlmPriority.P1_REACTION, "p", 10), TEXT, sink, sink.fallback()), "submit race");
        fake.last().text("ok:winner");
        LlmGateway.tick(110);
        ok(sink.values.equals(List.of("winner")) && sink.fallbackCalls == 0, "arrival wins over timeout");
        String raceReport = LlmGateway.report(OWNER_A);
        ok(raceReport.contains("race 发送1 成功1") && raceReport.contains("超时0"), "race counted as success only: " + raceReport);

        // 8. dedupe per maid+kind
        fake = fresh(30, 20);
        sink = new Sink<>();
        ok(LlmGateway.submit(call(MAID_A, OWNER_A, "dup", LlmPriority.P1_REACTION, "p1", 100), TEXT, sink, sink.fallback()), "first dup accepted");
        ok(!LlmGateway.submit(call(MAID_A, OWNER_A, "dup", LlmPriority.P1_REACTION, "p2", 100), TEXT, sink, sink.fallback()), "duplicate rejected");
        ok(fake.requests.size() == 1, "duplicate not sent");
        ok(LlmGateway.submit(call(MAID_B, OWNER_A, "dup", LlmPriority.P1_REACTION, "p1", 100), TEXT, sink, sink.fallback()), "same kind other maid allowed");
        ok(LlmGateway.submit(call(MAID_A, OWNER_A, "other", LlmPriority.P1_REACTION, "p1", 100), TEXT, sink, sink.fallback()), "same maid other kind allowed");
        ok(fake.requests.size() == 3, "three distinct keys sent");
        ok(LlmGateway.report(OWNER_A).contains("去重拒绝1"), "dedupe denial counted");
        Req dupReq = fake.requests.get(0);
        dupReq.text("ok:first");
        LlmGateway.tick(1);
        ok(LlmGateway.submit(call(MAID_A, OWNER_A, "dup", LlmPriority.P1_REACTION, "p3", 100), TEXT, sink, sink.fallback()), "key freed after completion");

        // 9. budgets: P1-P3 share one bucket, P0 has its own; owners are isolated; sliding window
        fake = fresh(2, 2);
        sink = new Sink<>();
        ok(LlmGateway.submit(call(MAID_A, OWNER_A, "k1", LlmPriority.P1_REACTION, "a", 100), TEXT, sink, sink.fallback()), "P1 1 accepted");
        ok(LlmGateway.submit(call(MAID_A, OWNER_A, "k2", LlmPriority.P2_INTROSPECTION, "a", 100), TEXT, sink, sink.fallback()), "P2 2 accepted (shares P1 bucket)");
        ok(!LlmGateway.submit(call(MAID_A, OWNER_A, "k3", LlmPriority.P3_NARRATIVE, "a", 100), TEXT, sink, sink.fallback()), "P3 3 rejected by P1-P3 bucket");
        ok(LlmGateway.submit(call(MAID_A, OWNER_A, "p1", LlmPriority.P0_INTERACTIVE, "a", 100), TEXT, sink, sink.fallback()), "P0 1 accepted despite P1 bucket full");
        ok(LlmGateway.submit(call(MAID_A, OWNER_A, "p2", LlmPriority.P0_INTERACTIVE, "a", 100), TEXT, sink, sink.fallback()), "P0 2 accepted");
        ok(!LlmGateway.submit(call(MAID_A, OWNER_A, "p3", LlmPriority.P0_INTERACTIVE, "a", 100), TEXT, sink, sink.fallback()), "P0 3 rejected");
        ok(LlmGateway.submit(call(MAID_B, OWNER_B, "k1", LlmPriority.P1_REACTION, "a", 100), TEXT, sink, sink.fallback()), "other owner has own budget");
        String budgetReport = LlmGateway.report(OWNER_A);
        ok(budgetReport.contains("k3 发送0 成功0 格式失败0 校验失败0 超时0 错误0 缓存0 预算拒绝1 去重拒绝0"), "P1 budget denial counted: " + budgetReport);
        ok(budgetReport.contains("p3 发送0 成功0 格式失败0 校验失败0 超时0 错误0 缓存0 预算拒绝1 去重拒绝0"), "P0 budget denial counted");
        LlmGateway.tick(72001);
        ok(LlmGateway.submit(call(MAID_A, OWNER_A, "k4", LlmPriority.P1_REACTION, "a", 100), TEXT, sink, sink.fallback()), "window slide frees first P1 slot");
        ok(LlmGateway.submit(call(MAID_A, OWNER_A, "k5", LlmPriority.P1_REACTION, "a", 100), TEXT, sink, sink.fallback()), "window slide frees second P1 slot");
        ok(!LlmGateway.submit(call(MAID_A, OWNER_A, "k6", LlmPriority.P1_REACTION, "a", 100), TEXT, sink, sink.fallback()), "new window now full again");
        var zero = fresh(0, 0);
        LlmGateway.reset(); // keep transport/limits but clear stats for clarity
        ok(!LlmGateway.submit(call(MAID_A, OWNER_A, "zero", LlmPriority.P1_REACTION, "a", 100), TEXT, sink, sink.fallback()), "zero limit rejects P1");
        ok(!LlmGateway.submit(call(MAID_A, OWNER_A, "zero0", LlmPriority.P0_INTERACTIVE, "a", 100), TEXT, sink, sink.fallback()), "zero limit rejects P0");
        String zeroReport = LlmGateway.report(OWNER_A);
        ok(zero.requests.isEmpty() && zeroReport.contains("zero 发送0") && zeroReport.contains("zero0 发送0")
                && zeroReport.split("预算拒绝1", -1).length - 1 == 2, "zero limit denials counted: " + zeroReport);

        // 10. cache: bypasses transport and budget, TTL, format-invalid not cached
        fake = fresh(1, 1);
        sink = new Sink<>();
        LlmGateway.tick(1);
        ok(LlmGateway.submit(call(MAID_A, OWNER_A, "c1", LlmPriority.P1_REACTION, "same", 100), TEXT, sink, sink.fallback()), "cache seed sent");
        fake.last().text("ok:one");
        LlmGateway.tick(1);
        ok(sink.values.equals(List.of("one")), "cache seed delivered");
        ok(LlmGateway.submit(call(MAID_A, OWNER_A, "c1", LlmPriority.P1_REACTION, "same", 100), TEXT, sink, sink.fallback()), "cache hit accepted even though budget full");
        ok(fake.requests.size() == 1, "cache hit does not call transport");
        ok(sink.values.size() == 1, "cache hit delivered on next tick only");
        LlmGateway.tick(2);
        ok(sink.values.equals(List.of("one", "one")), "cache hit delivered from cache");
        String cacheReport = LlmGateway.report(OWNER_A);
        ok(cacheReport.contains("c1 发送1 成功2 格式失败0 校验失败0 超时0 错误0 缓存1 预算拒绝0 去重拒绝0"), "cache report: " + cacheReport);
        ok(!LlmGateway.submit(call(MAID_A, OWNER_A, "c1", LlmPriority.P1_REACTION, "other", 100), TEXT, sink, sink.fallback()), "different prompt still hits budget limit");
        LlmGateway.tick(72002);
        ok(LlmGateway.submit(call(MAID_A, OWNER_A, "c1", LlmPriority.P1_REACTION, "same", 100), TEXT, sink, sink.fallback()), "after TTL and window, resubmit accepted");
        ok(fake.requests.size() == 2, "expired cache sends again");
        ok(!LlmGateway.submit(call(MAID_A, OWNER_A, "c1", LlmPriority.P1_REACTION, "same", 100), TEXT, sink, sink.fallback()), "resubmitted same request deduped");

        // 11. cache eviction beyond 256 entries
        fake = fresh(1000, 1000);
        sink = new Sink<>();
        for (int i = 0; i < 257; i++) {
            ok(LlmGateway.submit(call(MAID_A, OWNER_A, "many", LlmPriority.P1_REACTION, "p" + i, 100), TEXT, sink, sink.fallback()), "eviction seed " + i);
            fake.last().text("ok:v" + i);
            LlmGateway.tick(i + 1);
        }
        int before = fake.requests.size();
        ok(LlmGateway.submit(call(MAID_A, OWNER_A, "many", LlmPriority.P1_REACTION, "p256", 100), TEXT, sink, sink.fallback()), "recent cached entry accepted");
        LlmGateway.tick(300);
        ok(fake.requests.size() == before, "most recent entry still cached");
        ok(LlmGateway.submit(call(MAID_A, OWNER_A, "many", LlmPriority.P1_REACTION, "p0", 100), TEXT, sink, sink.fallback()), "oldest evicted entry accepted");
        LlmGateway.tick(301);
        ok(fake.requests.size() == before + 1, "oldest entry was evicted and sent again");

        // 12. callback and fallback exceptions stay isolated
        fake = fresh(30, 20);
        var first = new AtomicInteger();
        var second = new AtomicInteger();
        ok(LlmGateway.submit(call(MAID_A, OWNER_A, "iso1", LlmPriority.P1_REACTION, "p", 100), TEXT, raw -> { first.incrementAndGet(); throw new RuntimeException("callback boom"); }, () -> {}), "submit iso1");
        Req iso1 = fake.last();
        ok(LlmGateway.submit(call(MAID_A, OWNER_A, "iso2", LlmPriority.P1_REACTION, "p", 100), TEXT, raw -> second.incrementAndGet(), () -> {}), "submit iso2");
        Req iso2 = fake.last();
        iso1.text("ok:a");
        iso2.text("ok:b");
        LlmGateway.tick(1);
        ok(first.get() == 1 && second.get() == 1, "callback exception does not stop other callbacks");
        var fbFirst = new AtomicInteger();
        var fbSecond = new AtomicInteger();
        ok(LlmGateway.submit(call(MAID_A, OWNER_A, "iso3", LlmPriority.P1_REACTION, "p", 100), TEXT, v -> {}, () -> { fbFirst.incrementAndGet(); throw new RuntimeException("fallback boom"); }), "submit iso3");
        Req iso3 = fake.last();
        ok(LlmGateway.submit(call(MAID_A, OWNER_A, "iso4", LlmPriority.P1_REACTION, "p", 100), TEXT, v -> {}, () -> fbSecond.incrementAndGet()), "submit iso4");
        Req iso4 = fake.last();
        iso3.error("e1");
        iso4.error("e2");
        LlmGateway.tick(2);
        ok(fbFirst.get() == 1 && fbSecond.get() == 1, "fallback exception does not stop other fallbacks");

        // 13. reset clears in-flight/queue/cache/budget/stats; late callback and late tick ignored; transport kept
        fake = fresh(30, 20);
        sink = new Sink<>();
        ok(LlmGateway.submit(call(MAID_A, OWNER_A, "reset", LlmPriority.P1_REACTION, "p", 100), TEXT, sink, sink.fallback()), "submit before reset");
        Req oldReq = fake.last();
        LlmGateway.reset();
        oldReq.text("ok:late");
        LlmGateway.tick(5);
        ok(sink.values.isEmpty() && sink.fallbackCalls == 0, "callbacks after reset ignored");
        ok(LlmGateway.report(OWNER_A).equals("网关：暂无请求"), "reset clears report");
        ok(LlmGateway.submit(call(MAID_A, OWNER_A, "afterreset", LlmPriority.P1_REACTION, "p", 100), TEXT, sink, sink.fallback()), "transport remains configured after reset");
        ok(LlmGateway.report(OWNER_A).contains("afterreset 发送1"), "new request works after reset");

        // 14. disabled / missing transport / invalid calls
        fake = fresh(30, 20);
        sink = new Sink<>();
        LlmGateway.setEnabled(() -> false);
        ok(!LlmGateway.submit(call(MAID_A, OWNER_A, "off", LlmPriority.P1_REACTION, "p", 100), TEXT, sink, sink.fallback()), "disabled rejects");
        ok(fake.requests.isEmpty(), "disabled does not send");
        LlmGateway.setEnabled(null);
        ok(LlmGateway.submit(call(MAID_A, OWNER_A, "nulltoggle", LlmPriority.P1_REACTION, "p", 100), TEXT, sink, sink.fallback()), "null toggle means enabled");
        LlmGateway.reset();
        LlmGateway.setTransport(null);
        ok(!LlmGateway.submit(call(MAID_A, OWNER_A, "notransport", LlmPriority.P1_REACTION, "p", 100), TEXT, sink, sink.fallback()), "no transport rejects");
        LlmGateway.setTransport(fake);
        ok(!LlmGateway.submit(null, TEXT, sink, sink.fallback()), "null call rejected");
        ok(!LlmGateway.submit(new LlmCall(MAID_A, OWNER_A, "bad", null, "p", 100), TEXT, sink, sink.fallback()), "null priority rejected");
        ok(!LlmGateway.submit(call(MAID_A, OWNER_A, " ", LlmPriority.P1_REACTION, "p", 100), TEXT, sink, sink.fallback()), "blank kind rejected");
        ok(!LlmGateway.submit(call(MAID_A, OWNER_A, "bad", LlmPriority.P1_REACTION, "   ", 100), TEXT, sink, sink.fallback()), "blank prompt rejected");

        // 15. guard failure and multiple kinds in report
        fake = fresh(30, 20);
        sink = new Sink<>();
        LlmGateway.reportGuardFailure("guardkind");
        LlmGateway.reportGuardFailure("guardkind");
        String guardReport = LlmGateway.report(OWNER_A);
        ok(guardReport.contains("guardkind 发送0 成功0 格式失败0 校验失败2"), "guard failures counted: " + guardReport);
        ok(LlmGateway.submit(call(MAID_A, OWNER_A, "A", LlmPriority.P1_REACTION, "pa", 100), TEXT, sink, sink.fallback()), "submit A");
        Req reqA = fake.last();
        ok(LlmGateway.submit(call(MAID_A, OWNER_A, "B", LlmPriority.P1_REACTION, "pb", 100), TEXT, sink, sink.fallback()), "submit B");
        Req reqB = fake.last();
        reqA.text("ok:a");
        reqB.text("ok:b");
        LlmGateway.tick(1);
        String multi = LlmGateway.report(OWNER_A);
        ok(multi.contains("A 发送1 成功1") && multi.contains("B 发送1 成功1") && multi.contains("guardkind") && multi.contains("；"), "multiple kinds joined in one report: " + multi);
        String otherReport = LlmGateway.report(OWNER_B);
        ok(otherReport.contains("guardkind 发送0 成功0 格式失败0 校验失败2") && !otherReport.contains("A 发送1") && !otherReport.contains("B 发送1"),
                "guard global shown without leaking other owner's calls: " + otherReport);

        LlmGateway.reset();
        LlmGateway.setTransport(null);
        System.out.println("LlmGateway: " + checks + " assertions passed; success, thread queue, parse/transport/sync failures, timeout, race, dedupe, budgets, cache+TTL+eviction, isolation, reset, guards and report");
    }
}
