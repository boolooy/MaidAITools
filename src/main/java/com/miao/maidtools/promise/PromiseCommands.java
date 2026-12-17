package com.miao.maidtools.promise;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.miao.maidtools.PromiseBridge;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * ---约定 [女仆名] / ---约定+ [女仆名] / ---约定- [女仆名] / ---约定 取消 编号 [女仆名] / ---约定 历史 [女仆名].
 * Available to every player, but only over her own loaded maids. Only touches promise state; never changes stats.
 */
public final class PromiseCommands {
    private static final Logger LOG = LogManager.getLogger("maid_ai_tools");
    private static final String USAGE = "用法：---约定 [女仆名] 查看；---约定+ 确认；---约定- 婉拒；---约定 取消 编号 [女仆名]；---约定 历史 [女仆名]。";

    private PromiseCommands() {}

    /** body is the chat line without the leading "---" (starts with "约定"). Returns the reply text. */
    public static String handle(ServerPlayer p, String body) {
        try {
            if (p == null || body == null) return USAGE;
            String rest = body.strip();
            if (!rest.startsWith("约定")) return USAGE;
            rest = rest.substring(2).strip();
            if (rest.startsWith("+")) return confirm(p, rest.substring(1).strip());
            if (rest.startsWith("-")) return decline(p, rest.substring(1).strip());
            if (rest.isEmpty()) return list(p, "");
            String[] parts = rest.split("\\s+", 3);
            if (parts[0].equals("取消")) return cancel(p, parts.length > 1 ? parts[1] : "", parts.length > 2 ? parts[2].strip() : "");
            if (parts[0].equals("历史")) return history(p, parts.length > 1 ? rest.substring(2).strip() : "");
            return list(p, rest);
        } catch (RuntimeException ex) {
            LOG.warn("promise command failed: {}", ex.toString());
            return "约定指令出错了，请稍后再试。";
        }
    }

    private record Pending(EntityMaid maid, CompoundTag book, Promise promise) {}

    private static EntityMaid defaultTarget(ServerPlayer p, List<EntityMaid> owned) {
        return owned.size() == 1 ? owned.getFirst() : null;
    }

    private static String notUnique(String name) {
        return "没有找到唯一已加载的女仆：" + name + "。请用全名（---list 查看）。";
    }

    private static String list(ServerPlayer p, String name) {
        List<EntityMaid> owned = PromiseBridge.ownedLoaded(p);
        EntityMaid m;
        if (name.isEmpty()) {
            if (owned.isEmpty()) return "没有已加载的女仆。";
            if (owned.size() > 1) return "你有" + owned.size() + "位已加载的女仆，请用 ---约定 女仆名 指定一位。";
            m = defaultTarget(p, owned);
        } else {
            m = PromiseBridge.unique(owned, name);
            if (m == null) return notUnique(name);
        }
        CompoundTag book = PromiseBridge.book(m, false);
        List<Promise> active = book == null ? List.of() : PromiseBook.active(book);
        if (active.isEmpty()) return "现在没有约定。";
        long now = m.level().getGameTime();
        StringBuilder sb = new StringBuilder("[" + m.getName().getString() + "] 的约定：");
        for (Promise promise : active) sb.append("\n#").append(promise.threadId()).append(" ").append(line(p, m, promise, now));
        return sb.toString();
    }

    private static String line(ServerPlayer p, EntityMaid m, Promise promise, long now) {
        String described = PromiseText.describe(promise.category(), promise.condition(), label(p, m, promise));
        long left = Math.max(0, promise.deadline() - now);
        int daysLeft = (int) ((left + 23999) / 24000);
        return described + "（剩" + daysLeft + "天" + (promise.state() == PromiseState.PROPOSED ? "｜待确认" : "") + "）";
    }

    private static String label(ServerPlayer p, EntityMaid m, Promise promise) {
        return switch (promise.category()) {
            case GO_PLACE -> {
                String site = PromiseBridge.siteLabel(m, p, promise.condition().value());
                yield site.isEmpty() ? "那个地方" : site;
            }
            case GIVE_ITEM -> {
                String item = PromiseBridge.itemName(promise.condition().value());
                yield item.isEmpty() ? promise.condition().value() : item;
            }
            default -> "";
        };
    }

    private static int daysOf(Promise promise) {
        return (int) Math.max(1, Math.round((promise.deadline() - promise.createdAt()) / 24000.0));
    }

    /** Loaded maids among the given ones that currently have a PROPOSED promise. */
    private static List<Pending> pending(List<EntityMaid> maids) {
        List<Pending> out = new ArrayList<>();
        for (EntityMaid m : maids) {
            CompoundTag book = PromiseBridge.book(m, false);
            if (book == null) continue;
            for (Promise promise : PromiseBook.active(book)) {
                if (promise.state() == PromiseState.PROPOSED) out.add(new Pending(m, book, promise));
            }
        }
        return out;
    }

    private static String confirm(ServerPlayer p, String name) {
        List<EntityMaid> owned = PromiseBridge.ownedLoaded(p);
        List<EntityMaid> targets = owned;
        if (!name.isEmpty()) {
            EntityMaid m = PromiseBridge.unique(owned, name);
            if (m == null) return notUnique(name);
            targets = List.of(m);
        }
        List<Pending> found = pending(targets);
        if (found.isEmpty()) return renew(p, targets);
        if (found.size() > 1) return "有多条待确认的约定，请用 ---约定+ 女仆名 指定。";
        return confirmPending(p, found.getFirst());
    }

    /**
     * A spoken answer ("好呀" / "算了") addressed to one maid. Empty when she has nothing waiting for an
     * answer, so ordinary chat is never answered with "没有待确认的约定".
     */
    public static Optional<String> answer(ServerPlayer p, EntityMaid m, boolean yes) {
        try {
            if (p == null || m == null) return Optional.empty();
            List<EntityMaid> one = List.of(m);
            List<Pending> found = pending(one);
            if (found.size() == 1) return Optional.of(yes ? confirmPending(p, found.getFirst()) : declinePending(p, found.getFirst()));
            if (found.isEmpty() && yes) {
                CompoundTag book = PromiseBridge.book(m, false);
                if (book != null && PromiseMemo.renewable(book, m.level().getGameTime()).isPresent()) return Optional.of(renew(p, one));
            }
            return Optional.empty();
        } catch (RuntimeException ex) {
            LOG.warn("promise spoken answer failed: {}", ex.toString());
            return Optional.empty();
        }
    }

    private static String confirmPending(ServerPlayer p, Pending pending) {
        long now = pending.maid().level().getGameTime();
        if (!PromiseBook.confirm(pending.book(), pending.promise().threadId(), now)) {
            LOG.info("promise confirm expired maid={} thread={}", pending.maid().getUUID(), pending.promise().threadId());
            return "这条约定已经过了确认时间。";
        }
        LOG.info("promise confirmed maid={} thread={} category={}", pending.maid().getUUID(), pending.promise().threadId(), pending.promise().category().name());
        String described = PromiseText.describe(pending.promise().category(), pending.promise().condition(), label(p, pending.maid(), pending.promise()));
        return "约定成立：" + PromiseText.withDays(described, daysOf(pending.promise())) + "。";
    }

    /** ---约定+ with no pending proposal: renew a lapsed promise she just mentioned (same by/category/condition, 3 days). */
    private static String renew(ServerPlayer p, List<EntityMaid> targets) {
        record Due(EntityMaid maid, CompoundTag book, int oldThread, Promise old) {}
        List<Due> due = new ArrayList<>();
        for (EntityMaid m : targets) {
            CompoundTag book = PromiseBridge.book(m, false);
            if (book == null) continue;
            long now = m.level().getGameTime();
            OptionalInt old = PromiseMemo.renewable(book, now);
            if (old.isEmpty()) continue;
            Promise prev = null;
            for (Promise h : PromiseBook.history(book)) if (h.threadId() == old.getAsInt()) prev = h;
            if (prev != null) due.add(new Due(m, book, old.getAsInt(), prev));
        }
        if (due.isEmpty()) return "没有待确认的约定。";
        if (due.size() > 1) return "有多条可以续约的约定，请用 ---约定+ 女仆名 指定。";
        Due d = due.getFirst();
        EntityMaid m = d.maid();
        long now = m.level().getGameTime();
        boolean trueNow = PromisePredicates.holds(d.old().condition(), PromiseSense.snapshot(m, p));
        Optional<Promise> renewed = PromiseBook.propose(d.book(), d.old().by(), d.old().category(), d.old().condition(), 3, now, trueNow);
        if (renewed.isEmpty()) return "我们已经有好多约定了，先完成几个吧。";
        Promise fresh = renewed.get();
        if (!PromiseBook.confirm(d.book(), fresh.threadId(), now)) return "没有待确认的约定。";
        PromiseMemo.clearRenew(d.book());
        LOG.info("promise renewed maid={} thread={} previous={} category={}", m.getUUID(), fresh.threadId(), d.oldThread(), fresh.category().name());
        String described = PromiseText.describe(fresh.category(), fresh.condition(), label(p, m, fresh));
        return "续约成立：" + PromiseText.withDays(described, 3) + "。";
    }

    private static String decline(ServerPlayer p, String name) {
        List<EntityMaid> owned = PromiseBridge.ownedLoaded(p);
        List<EntityMaid> targets = owned;
        if (!name.isEmpty()) {
            EntityMaid m = PromiseBridge.unique(owned, name);
            if (m == null) return notUnique(name);
            targets = List.of(m);
        }
        List<Pending> found = pending(targets);
        if (found.isEmpty()) return "没有待确认的约定。";
        if (found.size() > 1) return "有多条待确认的约定，请用 ---约定- 女仆名 指定。";
        return declinePending(p, found.getFirst());
    }

    private static String declinePending(ServerPlayer p, Pending pending) {
        long now = pending.maid().level().getGameTime();
        if (!PromiseBook.decline(pending.book(), pending.promise().threadId(), now)) return "没有待确认的约定。";
        LOG.info("promise declined maid={} thread={} category={}", pending.maid().getUUID(), pending.promise().threadId(), pending.promise().category().name());
        if (pending.promise().by() == PromiseParty.MAID) {
            // Her own proposal was declined: no penalty, only one game day without proposals of that category.
            PromiseMemo.declined(pending.book(), pending.promise().category(), now);
            String described = PromiseText.describe(pending.promise().category(), pending.promise().condition(), label(p, pending.maid(), pending.promise()));
            PromiseBridge.change(pending.maid(), "约定", described, "婉拒", "主人很坦白地拒绝了（不扣关系）", "note");
        }
        return "好的，这次就不约了。";
    }

    private static String cancel(ServerPlayer p, String numberText, String name) {
        int id;
        try {
            id = Integer.parseInt(numberText.strip());
        } catch (NumberFormatException ex) {
            return "用法：---约定 取消 编号 [女仆名]。";
        }
        if (id <= 0) return "用法：---约定 取消 编号 [女仆名]。";
        List<EntityMaid> owned = PromiseBridge.ownedLoaded(p);
        List<EntityMaid> targets = owned;
        if (!name.isEmpty()) {
            EntityMaid m = PromiseBridge.unique(owned, name);
            if (m == null) return notUnique(name);
            targets = List.of(m);
        }
        for (EntityMaid m : targets) {
            CompoundTag book = PromiseBridge.book(m, false);
            if (book == null) continue;
            for (Promise promise : PromiseBook.active(book)) {
                if (promise.threadId() != id) continue;
                if (promise.state() == PromiseState.PROPOSED) return "约定 #" + id + " 还在等待确认，可以用 ---约定- 取消。";
                if (promise.state() != PromiseState.ACTIVE) continue;
                long now = m.level().getGameTime();
                if (!PromiseBook.resolve(book, id, PromiseState.CANCELLED, now)) continue;
                LOG.info("promise cancelled maid={} thread={} category={}", m.getUUID(), id, promise.category().name());
                return "已取消约定 #" + id + "。";
            }
        }
        return "没有找到进行中的约定 #" + id + "。";
    }

    private static String history(ServerPlayer p, String name) {
        List<EntityMaid> owned = PromiseBridge.ownedLoaded(p);
        EntityMaid m;
        if (name.isEmpty()) {
            if (owned.isEmpty()) return "没有已加载的女仆。";
            if (owned.size() > 1) return "你有" + owned.size() + "位已加载的女仆，请用 ---约定 历史 女仆名 指定一位。";
            m = defaultTarget(p, owned);
        } else {
            m = PromiseBridge.unique(owned, name);
            if (m == null) return notUnique(name);
        }
        CompoundTag book = PromiseBridge.book(m, false);
        List<Promise> all = book == null ? List.of() : PromiseBook.history(book);
        if (all.isEmpty()) return "还没有约定历史。";
        StringBuilder sb = new StringBuilder("[" + m.getName().getString() + "] 最近约定：");
        for (int i = all.size() - 1, shown = 0; i >= 0 && shown < 5; i--, shown++) {
            Promise promise = all.get(i);
            sb.append("\n#").append(promise.threadId()).append(" ")
                    .append(PromiseText.describe(promise.category(), promise.condition(), label(p, m, promise)))
                    .append(" · ").append(stateText(promise.state()));
        }
        return sb.toString();
    }

    private static String stateText(PromiseState state) {
        return switch (state) {
            case KEPT -> "兑现";
            case LAPSED -> "落空";
            case DECLINED -> "婉拒";
            case CANCELLED -> "取消";
            default -> "进行中";
        };
    }
}
