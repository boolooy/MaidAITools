package com.miao.maidtools;

import com.miao.maidtools.promise.PromiseBook;
import com.miao.maidtools.promise.PromiseCategory;
import com.miao.maidtools.promise.PromiseCondition;
import com.miao.maidtools.promise.PromiseHandbook;
import com.miao.maidtools.promise.PromiseMemo;
import com.miao.maidtools.promise.PromiseParty;
import com.miao.maidtools.promise.PromiseState;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

public class PromiseHandbookCheck {
    private static int checks = 0;

    private static void ok(boolean condition, String what) {
        checks++;
        if (!condition) throw new AssertionError(what);
    }

    private static PromiseCondition cond(String type, String value) {
        return PromiseCondition.parse(type, value).orElseThrow();
    }

    private static String[] block(List<String[]> blocks, String title) {
        for (String[] b : blocks) if (b[0].equals(title)) return b;
        return null;
    }

    private static boolean hasBlock(List<String[]> blocks, String title) {
        return block(blocks, title) != null;
    }

    private static PromiseCondition rain() { return cond("weather", "rain"); }
    private static PromiseCondition ret() { return cond("return", "-"); }
    private static PromiseCondition apple() { return cond("item", "minecraft:apple"); }

    private static int confirmed(CompoundTag book, PromiseCategory category, PromiseCondition condition, int days, long now) {
        int id = PromiseBook.propose(book, PromiseParty.OWNER, category, condition, days, now, false).orElseThrow().threadId();
        if (!PromiseBook.confirm(book, id, now)) throw new AssertionError("confirm failed");
        return id;
    }

    private static void addKeepsakeEvent(CompoundTag book, String itemName, long day, long time) {
        ListTag events = book.getList("events", Tag.TAG_COMPOUND);
        var ev = new CompoundTag();
        ev.putString("kind", "约定信物");
        ev.putString("detail", itemName);
        ev.putLong("day", day);
        ev.putLong("time", time);
        events.add(ev);
        book.put("events", events);
    }

    public static void main(String[] args) {
        // ---- old saves and nulls ----
        ok(PromiseHandbook.blocks(null, 100).isEmpty(), "null book gives no blocks");
        ok(PromiseHandbook.blocks(new CompoundTag(), 100).isEmpty(), "old save without promises/memo shows no promise block");
        var other = new CompoundTag();
        other.putString("events", "x");
        ok(PromiseHandbook.blocks(other, 100).isEmpty(), "book with only unrelated keys shows no promise block");

        // ---- 1. active: DO_TOGETHER proposed -> confirmed with progress, days countdown ----
        var book = new CompoundTag();
        long t0 = 1000;
        var first = PromiseBook.propose(book, PromiseParty.OWNER, PromiseCategory.DO_TOGETHER, rain(), 3, t0, false).orElseThrow();
        var b = PromiseHandbook.blocks(book, t0);
        ok(b.size() == 1 && hasBlock(b, "进行中的约定"), "proposed promise gives only the active block");
        ok(b.get(0)[1].equals("#1 下雨时一起看雨（剩3天｜待确认）"), "proposed line format: " + b.get(0)[1]);
        ok(b.get(0)[2].equals("good"), "active block tone is good");
        ok(PromiseBook.confirm(book, first.threadId(), t0), "confirm first");
        ok(!PromiseBook.addProgress(book, first.threadId(), 300, t0), "half progress does not reach the threshold yet");
        ok(block(PromiseHandbook.blocks(book, t0), "进行中的约定")[1].equals("#1 下雨时一起看雨（剩3天｜进度50%）"), "confirmed DO_TOGETHER shows 50% progress");
        PromiseBook.addProgress(book, first.threadId(), 300, t0);
        ok(block(PromiseHandbook.blocks(book, t0), "进行中的约定")[1].equals("#1 下雨时一起看雨（剩3天｜进度100%）"), "progress reaches 100%");
        ok(block(PromiseHandbook.blocks(book, t0 + 24000), "进行中的约定")[1].contains("剩2天｜进度100%"), "one day later shows 2 days left");
        ok(block(PromiseHandbook.blocks(book, t0 + 3 * 24000 + 10), "进行中的约定")[1].contains("剩0天｜进度100%"), "past deadline clamps to 0 days left");

        // ---- 2. WAIT_RETURN states ----
        var waitBook = new CompoundTag();
        int waitId = PromiseBook.propose(waitBook, PromiseParty.OWNER, PromiseCategory.WAIT_RETURN, ret(), 2, 5000, false).orElseThrow().threadId();
        ok(block(PromiseHandbook.blocks(waitBook, 5000), "进行中的约定")[1].equals("#1 等主人回来（剩2天｜待确认）"), "wait proposal shows pending");
        PromiseBook.confirm(waitBook, waitId, 5000);
        ok(block(PromiseHandbook.blocks(waitBook, 5000), "进行中的约定")[1].equals("#1 等主人出发（剩2天）"), "wait active with no progress shows 等主人出发");
        PromiseBook.addProgress(waitBook, waitId, 1, 5100);
        ok(block(PromiseHandbook.blocks(waitBook, 5100), "进行中的约定")[1].equals("#1 等主人回来（已出发｜剩2天）"), "wait after leaving shows 等主人回来（已出发）");

        // ---- 3. labels for place and item ----
        var placeBook = new CompoundTag();
        int placeId = confirmed(placeBook, PromiseCategory.GO_PLACE, cond("place", "777"), 3, 100);
        ok(block(PromiseHandbook.blocks(placeBook, 100), "进行中的约定")[1].equals("#1 一起去那个地方（剩3天）"), "GO_PLACE without resolver falls back to 那个地方");
        var withLabels = PromiseHandbook.blocks(placeBook, 100, (category, value) -> value.equals("777") ? "南方约40格、去过1次、上次在1天前的地方" : "");
        ok(block(withLabels, "进行中的约定")[1].equals("#1 一起去南方约40格、去过1次、上次在1天前的地方（剩3天）"), "GO_PLACE uses the label resolver");
        var giftBook = new CompoundTag();
        int giftId = confirmed(giftBook, PromiseCategory.GIVE_ITEM, apple(), 1, 100);
        ok(block(PromiseHandbook.blocks(giftBook, 100), "进行中的约定")[1].equals("#1 主人带一份minecraft:apple给我（剩1天）"), "GIVE_ITEM without resolver falls back to the id");
        var giftNamed = PromiseHandbook.blocks(giftBook, 100, (category, value) -> "钻石");
        ok(block(giftNamed, "进行中的约定")[1].equals("#1 主人带一份钻石给我（剩1天）"), "GIVE_ITEM uses the label resolver");
        ok(placeId == 1 && giftId == 1, "ids start at 1 per book");

        // ---- 4. several open promises in threadId order ----
        var multi = new CompoundTag();
        long now = 1000;
        confirmed(multi, PromiseCategory.GO_PLACE, cond("place", "1"), 3, now); now += 10;
        confirmed(multi, PromiseCategory.GO_PLACE, cond("place", "2"), 3, now); now += 10;
        confirmed(multi, PromiseCategory.GIVE_ITEM, apple(), 3, now); now += 10;
        confirmed(multi, PromiseCategory.DO_TOGETHER, cond("time", "dusk"), 3, now); now += 10;
        int proposedId = PromiseBook.propose(multi, PromiseParty.OWNER, PromiseCategory.WAIT_RETURN, ret(), 3, now, false).orElseThrow().threadId();
        var multiBody = block(PromiseHandbook.blocks(multi, now), "进行中的约定")[1].split("\n");
        ok(multiBody.length == 5, "five open promises are listed");
        ok(multiBody[0].startsWith("#1 ") && multiBody[1].startsWith("#2 ") && multiBody[4].startsWith("#5 等主人回来（剩3天｜待确认）"), "lines are ordered by thread id and include the pending wait: " + multiBody[4]);
        ok(multiBody[3].equals("#4 一起看日落（剩3天｜进度0%）"), "confirmed time-based DO_TOGETHER starts at 0%: " + multiBody[3]);
        ok(proposedId == 5, "fifth promise id");

        // ---- 5. keepsakes ----
        var keep = new CompoundTag();
        long keptAt = 5000;
        PromiseMemo.addEcho(keep, 12, PromiseMemo.Echo.KEEPSAKE, PromiseCategory.GIVE_ITEM, cond("item", "minecraft:diamond"), keptAt);
        ok(hasBlock(PromiseHandbook.blocks(keep, keptAt + 100, (c, v) -> "钻石"), "约定信物"), "KEEPSAKE echo gives the keepsake block");
        ok(block(PromiseHandbook.blocks(keep, keptAt + 100, (c, v) -> "钻石"), "约定信物")[1].equals("钻石"), "without a journal event the keepsake shows the name only");
        addKeepsakeEvent(keep, "钻石", 72, keptAt);
        ok(block(PromiseHandbook.blocks(keep, keptAt + 100, (c, v) -> "钻石"), "约定信物")[1].equals("钻石（第73天）"), "keepsake date comes from the journal event day + 1");
        var keepBlocks = PromiseHandbook.blocks(keep, keptAt + 100, (c, v) -> "钻石");
        ok(keepBlocks.size() == 1 && keepBlocks.get(0)[0].equals("约定信物") && keepBlocks.get(0)[1].equals("钻石（第73天）") && keepBlocks.get(0)[2].equals("note"), "keepsake block: title, item + 第N天, tone note");
        var keepNoResolver = PromiseHandbook.blocks(keep, keptAt + 100);
        ok(block(keepNoResolver, "约定信物")[1].equals("钻石（第73天）"), "journal detail provides the item name even without a resolver");
        var keepFallbackName = new CompoundTag();
        PromiseMemo.addEcho(keepFallbackName, 21, PromiseMemo.Echo.KEEPSAKE, PromiseCategory.GIVE_ITEM, cond("item", "minecraft:cake"), 8000);
        addKeepsakeEvent(keepFallbackName, "蛋糕", 80, 7999); // different tick: match by detail
        ok(block(PromiseHandbook.blocks(keepFallbackName, 8100, (c, v) -> "蛋糕"), "约定信物")[1].equals("蛋糕（第81天）"), "keepsake event matches by item detail when the tick differs");
        var keepNoEvent = new CompoundTag();
        PromiseMemo.addEcho(keepNoEvent, 30, PromiseMemo.Echo.KEEPSAKE, PromiseCategory.GIVE_ITEM, cond("item", "minecraft:apple"), 9000);
        ok(block(PromiseHandbook.blocks(keepNoEvent, 9100, (c, v) -> "苹果"), "约定信物")[1].equals("苹果"), "keepsake without a journal event shows the name only");
        var noKeep = new CompoundTag();
        PromiseMemo.addEcho(noKeep, 31, PromiseMemo.Echo.RECALL, PromiseCategory.DO_TOGETHER, rain(), 9000);
        ok(!hasBlock(PromiseHandbook.blocks(noKeep, 9100), "约定信物"), "RECALL echo alone gives no keepsake block");
        ok(PromiseMemo.echoes(keep, Long.MAX_VALUE / 2).stream().anyMatch(e -> e.echo() == PromiseMemo.Echo.KEEPSAKE), "keepsake never expires");

        // ---- 5b. cumulative reward title block ----
        var titled = new CompoundTag();
        for (int i = 0; i < 1; i++) PromiseMemo.addKept(titled);
        var titledBlocks1 = PromiseHandbook.blocks(titled, 1000);
        ok(titledBlocks1.size() == 1 && titledBlocks1.get(0)[0].equals("约定称号")
                && titledBlocks1.get(0)[1].equals("累计兑现1次（3 次后获得称号）") && titledBlocks1.get(0)[2].equals("good"),
                "one kept promise shows the countdown title block");
        PromiseMemo.addKept(titled);
        ok(block(PromiseHandbook.blocks(titled, 1000), "约定称号")[1].equals("累计兑现2次（3 次后获得称号）"), "two kept promises still show the countdown");
        PromiseMemo.addKept(titled);
        ok(block(PromiseHandbook.blocks(titled, 1000), "约定称号")[1].equals("说到做到的人 · 累计兑现3次"), "three kept promises show the first title");
        for (int i = 0; i < 4; i++) PromiseMemo.addKept(titled);
        ok(block(PromiseHandbook.blocks(titled, 1000), "约定称号")[1].equals("约定的常客 · 累计兑现7次"), "seven kept promises show the second title");
        for (int i = 0; i < 8; i++) PromiseMemo.addKept(titled);
        ok(block(PromiseHandbook.blocks(titled, 1000), "约定称号")[1].equals("一辈子的约定 · 累计兑现15次"), "fifteen kept promises show the third title");
        var titleOrder = new CompoundTag();
        int titleActive = PromiseBook.propose(titleOrder, PromiseParty.OWNER, PromiseCategory.DO_TOGETHER, rain(), 3, 1000, false).orElseThrow().threadId();
        PromiseBook.confirm(titleOrder, titleActive, 1000);
        for (int i = 0; i < 3; i++) PromiseMemo.addKept(titleOrder);
        int titleHist = PromiseBook.propose(titleOrder, PromiseParty.OWNER, PromiseCategory.WAIT_RETURN, ret(), 3, 1000, false).orElseThrow().threadId();
        PromiseBook.confirm(titleOrder, titleHist, 1000);
        PromiseBook.resolve(titleOrder, titleHist, PromiseState.KEPT, 1100);
        var titleOrderBlocks = PromiseHandbook.blocks(titleOrder, 1500);
        ok(titleOrderBlocks.size() == 3 && titleOrderBlocks.get(0)[0].equals("进行中的约定")
                && titleOrderBlocks.get(1)[0].equals("约定称号") && titleOrderBlocks.get(2)[0].equals("最近的约定"),
                "title block sits before recent results and after active promises");
        ok(!hasBlock(PromiseHandbook.blocks(new CompoundTag(), 1000), "约定称号"), "old save without promise data shows no title block");
        var zeroMemo = new CompoundTag();
        PromiseMemo.addEcho(zeroMemo, 5, PromiseMemo.Echo.KEEPSAKE, PromiseCategory.GIVE_ITEM, apple(), 100);
        ok(!hasBlock(PromiseHandbook.blocks(zeroMemo, 200), "约定称号"), "memo without any kept promise shows no title block");

        // ---- 6. recent history: latest five, state text and echo suffix ----
        var hist = new CompoundTag();
        long clock = 1000;
        int h1 = PromiseBook.propose(hist, PromiseParty.OWNER, PromiseCategory.GO_PLACE, cond("place", "5"), 3, clock, false).orElseThrow().threadId(); clock += 10;
        PromiseBook.confirm(hist, h1, clock); PromiseBook.resolve(hist, h1, PromiseState.KEPT, clock); clock += 10; // oldest, should drop out of the five
        int h2 = PromiseBook.propose(hist, PromiseParty.OWNER, PromiseCategory.DO_TOGETHER, rain(), 3, clock, false).orElseThrow().threadId(); clock += 10;
        PromiseBook.confirm(hist, h2, clock); PromiseBook.resolve(hist, h2, PromiseState.KEPT, clock);
        PromiseMemo.addEcho(hist, h2, PromiseMemo.Echo.RECALL, PromiseCategory.DO_TOGETHER, rain(), clock); clock += 10;
        int h3 = PromiseBook.propose(hist, PromiseParty.OWNER, PromiseCategory.WAIT_RETURN, ret(), 3, clock, false).orElseThrow().threadId(); clock += 10;
        PromiseBook.confirm(hist, h3, clock); PromiseBook.resolve(hist, h3, PromiseState.LAPSED, clock); clock += 10;
        int h4 = PromiseBook.propose(hist, PromiseParty.OWNER, PromiseCategory.DO_TOGETHER, cond("time", "dusk"), 3, clock, false).orElseThrow().threadId(); clock += 10;
        PromiseBook.decline(hist, h4, clock); clock += 10;
        int h5 = PromiseBook.propose(hist, PromiseParty.OWNER, PromiseCategory.GO_PLACE, cond("place", "6"), 3, clock, false).orElseThrow().threadId(); clock += 10;
        PromiseBook.confirm(hist, h5, clock); PromiseBook.resolve(hist, h5, PromiseState.CANCELLED, clock); clock += 10;
        int h6 = PromiseBook.propose(hist, PromiseParty.OWNER, PromiseCategory.GIVE_ITEM, apple(), 3, clock, false).orElseThrow().threadId(); clock += 10;
        PromiseBook.confirm(hist, h6, clock); PromiseBook.resolve(hist, h6, PromiseState.KEPT, clock);
        PromiseMemo.addEcho(hist, h6, PromiseMemo.Echo.PROPOSE_AGAIN, PromiseCategory.GIVE_ITEM, apple(), clock); clock += 10;
        int h7 = PromiseBook.propose(hist, PromiseParty.OWNER, PromiseCategory.GIVE_ITEM, cond("item", "minecraft:cake"), 3, clock, false).orElseThrow().threadId(); clock += 10;
        PromiseBook.confirm(hist, h7, clock); PromiseBook.resolve(hist, h7, PromiseState.KEPT, clock);
        PromiseMemo.addEcho(hist, h7, PromiseMemo.Echo.KEEPSAKE, PromiseCategory.GIVE_ITEM, cond("item", "minecraft:cake"), clock); clock += 10;
        int h8 = PromiseBook.propose(hist, PromiseParty.OWNER, PromiseCategory.GO_PLACE, cond("place", "9"), 3, 200000, false).orElseThrow().threadId();
        PromiseBook.expire(hist, 200000 + 1201); // times out as an unconfirmed proposal -> CANCELLED
        long renderAt = clock + 500;
        var histBlocks = PromiseHandbook.blocks(hist, renderAt, (category, value) -> switch (value) {
            case "5" -> "第一个地方";
            case "6" -> "南方约40格的地方";
            case "9" -> "太远的地方";
            case "minecraft:apple" -> "苹果";
            case "minecraft:cake" -> "蛋糕";
            default -> "";
        });
        var histories = block(histBlocks, "最近的约定");
        ok(histories != null && histories[2].equals("note"), "recent promises block exists with tone note");
        var lines = histories[1].split("\n");
        ok(lines.length == 5, "recent promises are capped at five: " + lines.length);
        ok(lines[0].equals("一起去太远的地方 · 取消"), "newest first; a timed-out proposal is stored as CANCELLED: " + lines[0]);
        ok(lines[1].equals("主人带一份蛋糕给我 · 兑现 · 信物"), "kept gift shows the keepsake echo: " + lines[1]);
        ok(lines[2].equals("主人带一份苹果给我 · 兑现 · 想再约"), "kept promise shows 想再约 echo: " + lines[2]);
        ok(lines[3].equals("一起去南方约40格的地方 · 取消"), "cancelled promise shows 取消: " + lines[3]);
        ok(lines[4].equals("一起看日落 · 婉拒"), "declined promise shows 婉拒: " + lines[4]);
        ok(lines[0].indexOf("第一个地方") < 0 && lines[0].indexOf("下雨时一起看雨") < 0, "the two oldest results drop out (no echo for expired ones either)");
        ok(PromiseMemo.echoes(hist, renderAt).size() == 3, "three live echoes at render time");
        var late = PromiseHandbook.blocks(hist, renderAt + 720000 + 50000, (category, value) -> switch (value) {
            case "minecraft:apple" -> "苹果";
            case "minecraft:cake" -> "蛋糕";
            case "6" -> "南方约40格的地方";
            case "9" -> "太远的地方";
            default -> "";
        });
        var lateLines = block(late, "最近的约定")[1].split("\n");
        ok(lateLines[2].equals("主人带一份苹果给我 · 兑现"), "expired echoes are no longer appended: " + lateLines[2]);
        ok(lateLines[1].equals("主人带一份蛋糕给我 · 兑现 · 信物"), "KEEPSAKE echo still appended much later");
        // the LAPSED entry has moved out of the five by then? no: only echoes expire, history order is unchanged
        ok(lateLines[4].equals("一起看日落 · 婉拒") && lateLines[3].equals("一起去南方约40格的地方 · 取消"), "history order stable over time");

        // ---- 7. block order with active + keepsake + history; keepsake-only book ----
        var full = new CompoundTag();
        int a1 = PromiseBook.propose(full, PromiseParty.OWNER, PromiseCategory.DO_TOGETHER, rain(), 3, 1000, false).orElseThrow().threadId();
        PromiseBook.confirm(full, a1, 1000);
        int p2 = PromiseBook.propose(full, PromiseParty.OWNER, PromiseCategory.GO_PLACE, cond("place", "3"), 3, 1000, false).orElseThrow().threadId();
        PromiseBook.confirm(full, p2, 1000); PromiseBook.resolve(full, p2, PromiseState.KEPT, 1100);
        PromiseMemo.addEcho(full, p2, PromiseMemo.Echo.KEEPSAKE, PromiseCategory.GO_PLACE, cond("place", "3"), 1100);
        var fullBlocks = PromiseHandbook.blocks(full, 1500);
        ok(fullBlocks.size() == 3 && fullBlocks.get(0)[0].equals("进行中的约定") && fullBlocks.get(1)[0].equals("约定信物") && fullBlocks.get(2)[0].equals("最近的约定"), "block order: active, keepsake, recent");
        ok(fullBlocks.get(0)[1].indexOf('\n') < 0 && fullBlocks.get(0)[1].startsWith("#1 下雨时一起看雨（剩3天｜进度0%）"), "single active line with 0% progress");
        var memoOnly = new CompoundTag();
        PromiseMemo.addEcho(memoOnly, 5, PromiseMemo.Echo.KEEPSAKE, PromiseCategory.GIVE_ITEM, apple(), 100);
        var memoBlocks = PromiseHandbook.blocks(memoOnly, 200, (c, v) -> "苹果");
        ok(memoBlocks.size() == 1 && memoBlocks.get(0)[0].equals("约定信物") && !hasBlock(memoBlocks, "最近的约定") && !hasBlock(memoBlocks, "进行中的约定"), "memo-only book shows only the keepsake block");

        // ---- 8. future version: read-only notice, still readable ----
        var future = new CompoundTag();
        int f1 = PromiseBook.propose(future, PromiseParty.OWNER, PromiseCategory.GO_PLACE, cond("place", "1"), 3, 1000, false).orElseThrow().threadId();
        PromiseBook.confirm(future, f1, 1000);
        future.getCompound("promises").putInt("v", 2);
        var futureBlocks = PromiseHandbook.blocks(future, 1000);
        ok(futureBlocks.size() == 2 && futureBlocks.get(0)[0].equals("约定") && futureBlocks.get(0)[1].equals("约定数据来自更新的版本，只读。") && futureBlocks.get(0)[2].equals("note"), "future promises version shows the read-only notice first");
        ok(hasBlock(futureBlocks, "进行中的约定") && block(futureBlocks, "进行中的约定")[1].startsWith("#1 一起去那个地方"), "future promises are still shown read-only");
        var futureMemo = new CompoundTag();
        PromiseMemo.addEcho(futureMemo, 9, PromiseMemo.Echo.KEEPSAKE, PromiseCategory.GIVE_ITEM, apple(), 100);
        PromiseMemo.markProposed(futureMemo, 5);
        futureMemo.getCompound("promiseMemo").putInt("v", 3);
        var fmBlocks = PromiseHandbook.blocks(futureMemo, 200, (c, v) -> "苹果");
        ok(fmBlocks.size() == 2 && fmBlocks.get(0)[1].equals("约定数据来自更新的版本，只读。") && fmBlocks.get(1)[0].equals("约定信物"), "future memo version shows the notice and keepsakes");

        // ---- 9. no coordinates, no UUIDs, no model text ----
        boolean clean = true;
        for (String[] blk : histBlocks) {
            if (blk[1].matches("(?s).*(1934539|cc79d3de|-\\d{3},).*")) clean = false;
        }
        ok(clean, "handbook text carries no coordinates or UUIDs");
        ok(!block(histBlocks, "最近的约定")[1].contains("· 满足"), "QUIET echoes are not stored and therefore never shown (no model text either)");

        // ---- 10. line caps: addKeepsake event and many active entries stay bounded ----
        var many = new CompoundTag();
        for (int i = 0; i < 6; i++) {
            PromiseBook.propose(many, PromiseParty.OWNER, PromiseCategory.GO_PLACE, cond("place", String.valueOf(i)), 3, 1000 + i, false).orElseThrow();
            PromiseBook.confirm(many, i + 1, 1000 + i);
        }
        ok(block(PromiseHandbook.blocks(many, 2000), "进行中的约定")[1].split("\n").length == 6, "six active promises listed (within the 12-line cap)");
        for (int i = 0; i < 3; i++) PromiseMemo.addEcho(full, 100 + i, PromiseMemo.Echo.KEEPSAKE, PromiseCategory.GIVE_ITEM, apple(), 2000 + i);
        ok(block(PromiseHandbook.blocks(full, 3000), "约定信物")[1].split("\n").length == 4, "four keepsakes listed");

        // ---- performance: 1000 projections stay under 0.2 ms each ----
        int sink = 0;
        for (int i = 0; i < 200; i++) sink += PromiseHandbook.blocks(hist, renderAt).size();
        long start = System.nanoTime();
        for (int i = 0; i < 1000; i++) sink += PromiseHandbook.blocks(hist, renderAt).size();
        double perMs = (System.nanoTime() - start) / 1_000_000.0 / 1000.0;
        ok(sink > 0 && perMs <= 0.2, "PromiseHandbook.blocks within 0.2 ms, was " + perMs + " ms");

        System.out.printf("PromiseHandbook: %d assertions passed; active lines (pending/progress/wait), place+item labels, keepsakes with 第N天, latest-5 history with state+echo, block order, old saves, v>1 read-only, clean text, 1000 projections avg %.4f ms%n", checks, perMs);
    }
}
