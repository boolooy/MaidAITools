package com.miao.maidtools.llm;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Bounded counters per owner and request kind. Never stores prompts or responses. */
final class LlmLedger {
    static final class Stat {
        long sent, ok, formatFail, timeout, error, cacheHit, budgetDenied, dedupeDenied;
    }

    private final Map<UUID, Map<String, Stat>> owners = new HashMap<>();
    private final Map<String, Long> guardFails = new LinkedHashMap<>();

    private Stat stat(UUID owner, String kind) {
        return owners.computeIfAbsent(owner, k -> new LinkedHashMap<>()).computeIfAbsent(kind == null ? "" : kind, k -> new Stat());
    }

    void sent(UUID owner, String kind) { stat(owner, kind).sent++; }
    void ok(UUID owner, String kind) { stat(owner, kind).ok++; }
    void formatFail(UUID owner, String kind) { stat(owner, kind).formatFail++; }
    void timeout(UUID owner, String kind) { stat(owner, kind).timeout++; }
    void error(UUID owner, String kind) { stat(owner, kind).error++; }
    void cacheHit(UUID owner, String kind) { stat(owner, kind).cacheHit++; }
    void budgetDenied(UUID owner, String kind) { stat(owner, kind).budgetDenied++; }
    void dedupeDenied(UUID owner, String kind) { stat(owner, kind).dedupeDenied++; }

    /** Guard failures are reported without an owner, so they are shown on every owner's report line for that kind. */
    void guardFail(String kind) {
        guardFails.merge(kind == null ? "" : kind, 1L, Long::sum);
    }

    String report(UUID owner) {
        var kinds = new LinkedHashMap<String, Stat>();
        var own = owners.get(owner);
        if (own != null) own.forEach((k, v) -> kinds.put(k, copy(v)));
        for (var kind : guardFails.keySet()) kinds.putIfAbsent(kind, new Stat());
        if (kinds.isEmpty()) return "网关：暂无请求";
        var parts = new ArrayList<String>();
        for (var entry : kinds.entrySet()) {
            String kind = entry.getKey();
            Stat s = entry.getValue();
            parts.add(kind + " 发送" + s.sent + " 成功" + s.ok + " 格式失败" + s.formatFail
                    + " 校验失败" + guardFails.getOrDefault(kind, 0L) + " 超时" + s.timeout + " 错误" + s.error
                    + " 缓存" + s.cacheHit + " 预算拒绝" + s.budgetDenied + " 去重拒绝" + s.dedupeDenied);
        }
        return "网关：" + String.join("；", parts);
    }

    private static Stat copy(Stat in) {
        Stat out = new Stat();
        out.sent = in.sent; out.ok = in.ok; out.formatFail = in.formatFail; out.timeout = in.timeout;
        out.error = in.error; out.cacheHit = in.cacheHit; out.budgetDenied = in.budgetDenied;
        out.dedupeDenied = in.dedupeDenied;
        return out;
    }

    void reset() {
        owners.clear();
        guardFails.clear();
    }
}
