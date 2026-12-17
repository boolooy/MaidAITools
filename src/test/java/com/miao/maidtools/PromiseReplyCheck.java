package com.miao.maidtools;

import com.miao.maidtools.promise.PromiseBook;
import com.miao.maidtools.promise.PromiseCategory;
import com.miao.maidtools.promise.PromiseCondition;
import com.miao.maidtools.promise.PromiseContext;
import com.miao.maidtools.promise.PromiseMemo;
import com.miao.maidtools.promise.PromiseParty;
import com.miao.maidtools.promise.PromiseReply;
import com.miao.maidtools.promise.PromiseState;
import java.util.function.BiFunction;
import net.minecraft.nbt.CompoundTag;

public class PromiseReplyCheck {
    private static int checks = 0;

    private static void ok(boolean condition, String what) {
        checks++;
        if (!condition) throw new AssertionError(what);
    }

    private static void is(String text, PromiseReply.Kind expected) {
        PromiseReply.Kind got = PromiseReply.classify(text);
        ok(got == expected, "classify(\"" + text + "\") expected " + expected + " got " + got);
    }

    private static PromiseCondition cond(String type, String value) {
        return PromiseCondition.parse(type, value).orElseThrow();
    }

    public static void main(String[] args) {
        // ---- 1. spoken YES ----
        for (String s : new String[]{"好", "好呀", "好的", "好啊！", "好吧", "好嘞～", "行", "行吧", "可以", "可以呀", "当然", "当然可以！",
                "没问题", "一言为定", "说好了", "说定了！", "约好了", "就这么定了", "那就这么定了", "答应你", "我答应你", "嗯", "嗯嗯",
                "嗯，好", "那好吧", "好呀，一言为定", "走吧", "一起吧", "来吧！", "OK", "ok", "拉钩", "成交", "好好好", "听你的", "我愿意"})
            is(s, PromiseReply.Kind.YES);
        // ---- 2. spoken NO ----
        for (String s : new String[]{"不要", "不要了", "不用了", "算了", "算了吧", "还是算了吧", "那算了", "不了", "不约", "下次吧", "下次再说",
                "改天吧", "改天再说", "不行", "不去", "不想", "没空", "别了", "先不了", "不太想", "今天太累了，改天吧", "嗯，算了"})
            is(s, PromiseReply.Kind.NO);
        // ---- 3. ordinary chat is never an answer ----
        for (String s : new String[]{"好累", "不错", "好不好", "好吗？", "可以吗", "你好呀", "好久不见", "不要走", "改天带你去看日落",
                "我们来看日出吧，好不好", "好，但是今天不行", "行不行？", "", "   ", "明天下雨陪你看雨", "等我回来",
                "好呀好呀我特别想和你一起去看日出然后再去看日落", "谢谢你", "嗯？", "好饿", "不客气"})
            is(s, PromiseReply.Kind.NONE);
        ok(PromiseReply.classify(null) == PromiseReply.Kind.NONE, "null is NONE");

        // ---- 4. chat context ----
        BiFunction<PromiseCategory, String, String> labels = (c, v) -> c == PromiseCategory.GIVE_ITEM ? "苹果" : c == PromiseCategory.GO_PLACE ? "南方约700格的地方" : "";
        ok(PromiseContext.summary(null, 0, labels, false).isEmpty(), "no book, no hint -> empty");
        ok(PromiseContext.summary(new CompoundTag(), 0, labels, true).equals(PromiseContext.HINT), "no promises + likely -> hint only");
        ok(PromiseContext.summary(new CompoundTag(), 0, labels, false).isEmpty(), "no promises, not likely -> empty");

        var book = new CompoundTag();
        long t0 = 48000;
        var rain = PromiseBook.propose(book, PromiseParty.OWNER, PromiseCategory.DO_TOGETHER, cond("weather", "rain"), 3, t0, false).orElseThrow();
        String s1 = PromiseContext.summary(book, t0, labels, false);
        ok(s1.startsWith(PromiseContext.HEADER), "starts with header: " + s1);
        ok(s1.contains("等主人确认：下雨时一起看雨（主人提的，主人直接说“好”或“不要”就行）"), "pending owner proposal line: " + s1);
        ok(PromiseBook.confirm(book, rain.threadId(), t0), "confirm rain");
        PromiseBook.addProgress(book, rain.threadId(), 300, t0);
        String s2 = PromiseContext.summary(book, t0 + 24000, labels, true);
        ok(s2.contains("说好了还没做：下雨时一起看雨（还剩2天，已经一起待了50%）"), "active line with days and progress: " + s2);
        ok(!s2.contains(PromiseContext.HINT.strip()), "hint not added when promises exist");

        var apple = PromiseBook.propose(book, PromiseParty.MAID, PromiseCategory.GIVE_ITEM, cond("item", "minecraft:apple"), 1, t0, false).orElseThrow();
        String s3 = PromiseContext.summary(book, t0, labels, false);
        ok(s3.contains("等主人确认：主人带一份苹果给我（我提议的"), "maid proposal uses label and 我提议的: " + s3);
        ok(PromiseBook.confirm(book, apple.threadId(), t0), "confirm apple");
        PromiseBook.addProgress(book, apple.threadId(), 1, t0 + 100);
        ok(PromiseBook.resolve(book, apple.threadId(), PromiseState.KEPT, t0 + 100), "keep apple");
        String s4 = PromiseContext.summary(book, t0 + 200, labels, false);
        ok(s4.contains("最近：主人带一份苹果给我——已经做到了（今天）"), "kept result line: " + s4);
        ok(s4.indexOf("说好了还没做") < s4.indexOf("最近："), "active lines come before results");

        var ret = PromiseBook.propose(book, PromiseParty.OWNER, PromiseCategory.WAIT_RETURN, cond("return", "-"), 3, t0, false).orElseThrow();
        PromiseBook.confirm(book, ret.threadId(), t0);
        PromiseBook.resolve(book, ret.threadId(), PromiseState.LAPSED, t0 + 1000);
        String s5 = PromiseContext.summary(book, t0 + 2 * 24000 + 1000, labels, false);
        ok(s5.contains("最近：等主人回来——没赶上（2天前），不怪主人"), "lapsed line is gentle: " + s5);

        var dusk = PromiseBook.propose(book, PromiseParty.MAID, PromiseCategory.DO_TOGETHER, cond("time", "dusk"), 3, t0, false).orElseThrow();
        PromiseBook.decline(book, dusk.threadId(), t0 + 10);
        var cancelled = PromiseBook.propose(book, PromiseParty.OWNER, PromiseCategory.DO_TOGETHER, cond("time", "night"), 3, t0, false).orElseThrow();
        PromiseBook.resolve(book, cancelled.threadId(), PromiseState.CANCELLED, t0 + 20);
        String s6 = PromiseContext.summary(book, t0 + 30, labels, false);
        ok(s6.contains("一起看日落——这次没约成"), "declined result shown: " + s6);
        ok(!s6.contains("一起看夜空"), "cancelled promises are not mentioned: " + s6);
        ok(s6.codePointCount(0, s6.length()) <= PromiseContext.MAX_CODE_POINTS, "within cap");

        // ---- 5. cap and cleanliness with many promises ----
        var many = new CompoundTag();
        for (int i = 0; i < 6; i++) {
            var p = PromiseBook.propose(many, PromiseParty.OWNER, PromiseCategory.GO_PLACE, cond("place", String.valueOf(100 + i)), 3, t0, false);
            p.ifPresent(x -> PromiseBook.confirm(many, x.threadId(), t0));
        }
        String s7 = PromiseContext.summary(many, t0, labels, false);
        ok(s7.codePointCount(0, s7.length()) <= PromiseContext.MAX_CODE_POINTS, "many promises stay within " + PromiseContext.MAX_CODE_POINTS + " code points: " + s7.codePointCount(0, s7.length()));
        ok(s7.contains("南方约700格的地方") && !s7.matches("(?s).*-?\\d{3,}\\s*,.*"), "labels used, no coordinates");
        ok(!s7.contains("<") && !s7.contains("§"), "no markup characters");
        String s8 = PromiseContext.summary(many, t0, null, false);
        ok(s8.contains("那个地方"), "null labels fall back to 那个地方");

        // ---- 5b. active ritual in chat context ----
        var dawnRitual = new PromiseBridge.RitualProgress("一起看日出", 50);
        String r1 = PromiseContext.summary(new CompoundTag(), t0, labels, true, dawnRitual);
        ok(r1.equals("此刻：我正和主人一起看日出（已经50%），天正在亮起来。"), "ritual-only context: " + r1);
        ok(!r1.contains("约定提示"), "no hint while ritual is active");
        ok(r1.startsWith("此刻："), "ritual line comes first");
        var rainRitual = new PromiseBridge.RitualProgress("下雨时一起看雨", 10);
        ok(PromiseContext.summary(new CompoundTag(), t0, labels, false, rainRitual)
                .equals("此刻：我正和主人一起看雨（已经10%），正下着雨。"), "rain ritual context");
        ok(PromiseContext.summary(new CompoundTag(), t0, labels, false, new PromiseBridge.RitualProgress("下雪时一起看雪", 100))
                .contains("（已经100%），正下着雪。"), "snow ritual context");
        ok(PromiseContext.summary(new CompoundTag(), t0, labels, false, new PromiseBridge.RitualProgress("晴天时一起晒太阳", 35))
                .contains("我正和主人一起晒太阳（已经35%），阳光正好。"), "clear ritual context");
        ok(PromiseContext.summary(new CompoundTag(), t0, labels, false, new PromiseBridge.RitualProgress("一起看日落", 0))
                .contains("一起看日落（已经0%），天正慢慢暗下来。"), "dusk ritual context");
        ok(PromiseContext.summary(new CompoundTag(), t0, labels, false, new PromiseBridge.RitualProgress("一起看夜空", 77))
                .contains("一起看夜空（已经77%），夜空正好。"), "night ritual context");
        ok(PromiseContext.summary(new CompoundTag(), t0, labels, false, new PromiseBridge.RitualProgress("一起看日出", -5))
                .contains("（已经0%）"), "negative percent clamps to 0");
        ok(PromiseContext.summary(new CompoundTag(), t0, labels, false, new PromiseBridge.RitualProgress("一起看日出", 150))
                .contains("（已经100%）"), "percent above 100 clamps to 100");
        ok(PromiseContext.summary(new CompoundTag(), t0, labels, true, new PromiseBridge.RitualProgress(" ", 10))
                .equals(PromiseContext.HINT), "blank ritual description falls back to hint");
        String rBook = PromiseContext.summary(book, t0 + 24000, labels, true, dawnRitual);
        ok(rBook.startsWith("此刻：我正和主人一起看日出（已经50%），天正在亮起来。" + PromiseContext.HEADER),
                "ritual line precedes the promise header: " + rBook);
        ok(rBook.contains("说好了还没做"), "promise lines remain after ritual line");
        ok(!rBook.contains(PromiseContext.HINT.strip()), "no hint in ritual context with promises");
        String rMany = PromiseContext.summary(many, t0, labels, false, dawnRitual);
        ok(rMany.startsWith("此刻：我正和主人一起看日出"), "ritual line first even with many promises");
        ok(rMany.codePointCount(0, rMany.length()) <= PromiseContext.MAX_CODE_POINTS,
                "ritual + many promises within cap: " + rMany.codePointCount(0, rMany.length()));
        ok(PromiseContext.summary(new CompoundTag(), t0, labels, false, null).isEmpty(), "null ritual keeps old behavior");

        // ---- 5c. cumulative title sentence appended last, lowest priority ----
        var onlyTitle = new CompoundTag();
        for (int i = 0; i < 3; i++) PromiseMemo.addKept(onlyTitle);
        String onlyTitleText = PromiseContext.summary(onlyTitle, t0, labels, false);
        ok(onlyTitleText.equals(PromiseContext.HEADER + "我们已经一起完成了3个约定（称号：说到做到的人）"),
                "title-only book still gives the header and title sentence: " + onlyTitleText);
        var belowTitle = new CompoundTag();
        PromiseMemo.addKept(belowTitle);
        PromiseMemo.addKept(belowTitle);
        ok(PromiseContext.summary(belowTitle, t0, labels, false).isEmpty(), "no title sentence below three keeps");
        var titleBook = new CompoundTag();
        for (int i = 0; i < 7; i++) PromiseMemo.addKept(titleBook);
        ok(PromiseContext.summary(titleBook, t0, labels, false).endsWith("我们已经一起完成了7个约定（称号：约定的常客）"), "second title sentence at 7");
        for (int i = 0; i < 8; i++) PromiseMemo.addKept(titleBook);
        ok(PromiseContext.summary(titleBook, t0, labels, false).endsWith("我们已经一起完成了15个约定（称号：一辈子的约定）"), "third title sentence at 15");
        for (int i = 0; i < 3; i++) PromiseMemo.addKept(book);
        String titledSummary = PromiseContext.summary(book, t0 + 200, labels, false);
        ok(titledSummary.endsWith("；我们已经一起完成了3个约定（称号：说到做到的人）"),
                "title sentence is appended after the existing summary: " + titledSummary);
        ok(titledSummary.indexOf("最近：主人带一份苹果给我") < titledSummary.indexOf("我们已经一起完成了3个约定"),
                "title sentence comes after recent result items");
        var cappedBook = new CompoundTag();
        for (int i = 0; i < 6; i++) {
            var p = PromiseBook.propose(cappedBook, PromiseParty.OWNER, PromiseCategory.GO_PLACE,
                    cond("place", String.valueOf(200 + i)), 3, t0, false);
            p.ifPresent(x -> PromiseBook.confirm(cappedBook, x.threadId(), t0));
        }
        for (int i = 0; i < 3; i++) PromiseMemo.addKept(cappedBook);
        String cappedTitle = PromiseContext.summary(cappedBook, t0, (c, v) -> "很长的地点名称".repeat(12), false);
        ok(cappedTitle.codePointCount(0, cappedTitle.length()) <= PromiseContext.MAX_CODE_POINTS, "title summary stays within cap");
        ok(!cappedTitle.contains("称号："), "lowest-priority title sentence is omitted when it does not fit");

        // ---- 6. performance ----
        long start = System.nanoTime();
        int hits = 0;
        for (int i = 0; i < 1000; i++) {
            if (PromiseReply.classify("好呀，一言为定") == PromiseReply.Kind.YES) hits++;
            if (!PromiseContext.summary(book, t0, labels, false).isEmpty()) hits++;
        }
        double ms = (System.nanoTime() - start) / 1_000_000.0;
        ok(hits == 2000, "perf results");
        ok(ms < 300, "1000 classify + 1000 summary within budget, was " + ms + " ms");

        System.out.println("PromiseReply: " + checks + " assertions passed; spoken yes/no/none incl. edge phrases, chat context pending/active/kept/lapsed/declined, cap, labels, no markup; perf " + String.format("%.2f", ms) + " ms");
    }
}
