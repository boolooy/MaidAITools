package com.miao.maidtools;

import com.miao.maidtools.llm.FactSheet;
import com.miao.maidtools.promise.Promise;
import com.miao.maidtools.promise.PromiseBook;
import com.miao.maidtools.promise.PromiseCategory;
import com.miao.maidtools.promise.PromiseCondition;
import com.miao.maidtools.promise.PromiseMoment;
import com.miao.maidtools.promise.PromiseParty;
import com.miao.maidtools.promise.PromisePredicates;
import com.miao.maidtools.promise.PromiseRitualCall;
import com.miao.maidtools.promise.PromiseState;
import com.miao.maidtools.promise.PromiseText;
import com.miao.maidtools.promise.PromiseWorld;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.nbt.CompoundTag;

public class PromiseMomentCheck {
    private static int checks = 0;

    private static void ok(boolean condition, String what) {
        checks++;
        if (!condition) throw new AssertionError(what);
    }

    private static PromiseCondition cond(String type, String value) {
        return PromiseCondition.parse(type, value).orElseThrow();
    }

    private static int cp(String text) {
        return text.codePointCount(0, text.length());
    }

    private static void yes(String raw, PromiseCondition c) {
        ok(PromiseRitualCall.matches(raw, c, false), "call should match: " + raw + " / " + c);
    }

    private static void no(String raw, PromiseCondition c, boolean single) {
        ok(!PromiseRitualCall.matches(raw, c, single), "call should not match: " + raw + " / " + c + " single=" + single);
    }

    public static void main(String[] args) {
        // ---- 1. prompt verbatim ----
        FactSheet facts = new FactSheet();
        facts.event("和主人说好一起看日出，现在正一起看");
        facts.event("此刻天气：晴");
        facts.event("此刻时段：清晨");
        String persona = "温柔又好奇的狐狸女仆";
        String prompt = PromiseMoment.momentV1("新春酒狐", persona, facts, "dawn");
        String expected = "你是新春酒狐。角色设定（节选）：" + persona + "\n"
                + facts.render() + "\n"
                + "任务：你正和主人一起完成约定。为接下来的三个时刻各选一个动作并说一句不超过30字的话。只输出一行：a1|l1|a2|l2|a3|l3\n"
                + "动作只能从这里选：POINT（指一指）、WAVE（挥手）、WAG（摇尾巴）、NOD（点头）、LOOK_OWNER（看向主人）、STRETCH（伸懒腰）、QUIET（安静看着）\n"
                + "三句话要连贯、符合你的性格，不要重复；只能提到上面事实里出现的人、物和数字，不要编造。";
        ok(prompt.equals(expected), "dawn prompt is verbatim:\n" + prompt);

        String rainPrompt = PromiseMoment.momentV1("新春酒狐", persona, facts, "rain");
        ok(rainPrompt.contains("动作只能从这里选：SHELTER（遮雨）、POINT（指一指）、LOOK_OWNER（看向主人）、WAG（摇尾巴）、NOD（点头）、QUIET（安静看着）\n"),
                "rain whitelist line");
        ok(rainPrompt.endsWith("三句话要连贯、符合你的性格，不要重复；只能提到上面事实里出现的人、物和数字，不要编造。"),
                "prompt tail");
        ok(cp(rainPrompt) <= 1800, "normal prompt within 1800 code points");

        // ---- 2. prompt length cap with long persona ----
        String longPersona = "狐".repeat(2000);
        String capped = PromiseMoment.momentV1("新春酒狐", longPersona, facts, "dawn");
        ok(cp(capped) <= 1800, "long persona prompt capped to 1800 code points, got " + cp(capped));
        ok(capped.startsWith("你是新春酒狐。角色设定（节选）："), "capped prompt still starts with header");
        ok(capped.contains("\n任务：你正和主人一起完成约定。"), "capped prompt keeps task line");
        ok(capped.endsWith("不要编造。"), "capped prompt keeps tail");
        String capped600 = capped.substring(capped.indexOf("：") + 1, capped.indexOf("\n"));
        ok(cp(capped600) <= 600, "persona excerpt <= 600 code points, got " + cp(capped600));

        // ---- 3. whitelists per condition ----
        ok(new java.util.HashSet<>(PromiseMoment.allowedActions("dawn")).equals(Set.of("POINT", "WAVE", "WAG", "NOD", "LOOK_OWNER", "STRETCH", "QUIET")), "dawn whitelist");
        ok(new java.util.HashSet<>(PromiseMoment.allowedActions("dusk")).equals(Set.of("POINT", "WAVE", "WAG", "NOD", "LOOK_OWNER", "STRETCH", "QUIET")), "dusk whitelist");
        ok(new java.util.HashSet<>(PromiseMoment.allowedActions("rain")).equals(Set.of("SHELTER", "POINT", "LOOK_OWNER", "WAG", "NOD", "QUIET")), "rain whitelist");
        ok(new java.util.HashSet<>(PromiseMoment.allowedActions("snow")).equals(Set.of("WAVE", "WAG", "LOOK_OWNER", "NOD", "STRETCH", "QUIET")), "snow whitelist");
        ok(new java.util.HashSet<>(PromiseMoment.allowedActions("night")).equals(Set.of("POINT", "LOOK_OWNER", "WAG", "THINK", "NOD", "QUIET")), "night whitelist");
        ok(new java.util.HashSet<>(PromiseMoment.allowedActions("clear")).equals(Set.of("STRETCH", "WAG", "LOOK_OWNER", "NOD", "WAVE", "QUIET")), "clear whitelist");
        ok(PromiseMoment.allowedActions("unknown").equals(List.of("QUIET")), "unknown condition falls back to QUIET only");
        ok(PromiseMoment.actionLabel("POINT").equals("指一指") && PromiseMoment.actionLabel("LOOK_OWNER").equals("看向主人"), "action labels");
        ok(PromiseMoment.actionLabel("NOPE").isEmpty(), "unknown action label empty");
        ok(PromiseMoment.actionLabel("CURTSY").equals("屈膝礼"), "CURTSY label is 屈膝礼");
        ok(!PromiseMoment.allowedActions("dawn", 6).contains("CURTSY")
                && PromiseMoment.allowedActions("dawn", 7).contains("CURTSY")
                && PromiseMoment.allowedActions("rain", 7).contains("CURTSY"), "CURTSY joins whitelists at keptTotal>=7");
        String richPrompt = PromiseMoment.momentV1("新春酒狐", persona, facts, "dawn", 7);
        ok(richPrompt.contains("动作只能从这里选：POINT（指一指）、WAVE（挥手）、WAG（摇尾巴）、NOD（点头）、LOOK_OWNER（看向主人）、STRETCH（伸懒腰）、QUIET（安静看着）、CURTSY（屈膝礼）\n"),
                "keptTotal>=7 prompt appends CURTSY to the action list only: " + richPrompt);
        ok(richPrompt.contains("任务：你正和主人一起完成约定。为接下来的三个时刻各选一个动作并说一句不超过30字的话。只输出一行：a1|l1|a2|l2|a3|l3\n")
                && richPrompt.endsWith("三句话要连贯、符合你的性格，不要重复；只能提到上面事实里出现的人、物和数字，不要编造。"),
                "prompt body template unchanged with CURTSY");
        var curtsyLow = PromiseMoment.parseOutput("CURTSY|行个礼|WAG|摇摇尾巴|NOD|点点头", "dawn").orElseThrow();
        ok(curtsyLow.get("a1").equals("QUIET"), "CURTSY becomes QUIET below keptTotal 7");
        var curtsyHigh = PromiseMoment.parseOutput("CURTSY|行个礼|WAG|摇摇尾巴|NOD|点点头", "dawn", 7).orElseThrow();
        ok(curtsyHigh.get("a1").equals("CURTSY") && curtsyHigh.get("l1").equals("行个礼"), "CURTSY stays allowed at keptTotal>=7");

        // ---- 4. strict parsing ----
        String strictRaw = "POINT|看，太阳要出来了！|WAG|天一点点亮起来了呢。|LOOK_OWNER|能和主人一起看到，真好。";
        var strict = PromiseMoment.parseOutput(strictRaw, "dawn");
        ok(strict.isPresent(), "strict parse succeeds");
        ok(strict.get().get("a1").equals("POINT") && strict.get().get("a2").equals("WAG") && strict.get().get("a3").equals("LOOK_OWNER"), "strict actions");
        ok(strict.get().get("l1").equals("看，太阳要出来了！") && strict.get().get("l3").equals("能和主人一起看到，真好。"), "strict lines");
        ok(PromiseMoment.parseOutput(strictRaw, "dawn").get().size() == 6, "six parsed fields");
        ok(PromiseMoment.MOMENT_V1.id().equals("promise.moment.v1"), "schema name");
        ok(PromiseMoment.MOMENT_V1.formatHint().equals("a1|l1|a2|l2|a3|l3"), "schema has six fields");

        // ---- 5. lenient parsing: fences, hint, literal prefix, full-width pipes ----
        String lenientRaw = "```text\na1|l1|a2|l2|a3|l3\n输出：POINT｜看，太阳要出来了！｜WAG｜天亮了。｜LOOK_OWNER｜真好。\n```";
        var lenient = PromiseMoment.parseOutput(lenientRaw, "dawn");
        ok(lenient.isPresent(), "lenient parse skips hint/prefix/fence/fullwidth");
        ok(lenient.get().get("a1").equals("POINT") && lenient.get().get("a2").equals("WAG") && lenient.get().get("a3").equals("LOOK_OWNER"), "lenient actions");
        var quoted = PromiseMoment.parseOutput("\"POINT|看|WAG|亮|LOOK_OWNER|好\"", "dawn");
        ok(quoted.isPresent() && quoted.get().get("a1").equals("POINT"), "lenient strips quotes");
        var wrapped = PromiseMoment.parseOutput("``````\n答案: POINT|看|WAG|亮|LOOK_OWNER|好\n``````", "dawn");
        ok(wrapped.isPresent() && wrapped.get().get("l1").equals("看"), "lenient handles label and fences");
        ok(PromiseMoment.parseOutput("POINT|只看两句|WAG|亮", "dawn").isEmpty(), "missing fields rejected");
        ok(PromiseMoment.parseOutput("NOT_ACTION|看|WAG|亮|LOOK_OWNER|好", "dawn").isEmpty(), "non-enum action rejected by schema");
        ok(PromiseMoment.parseOutput("POINT|坏|看|WAG|亮|LOOK_OWNER|好", "dawn").isEmpty(), "too many pipes rejected");
        ok(PromiseMoment.parseOutput("POINT|带|竖线|WAG|亮|LOOK_OWNER|好", "dawn").isEmpty(), "pipe inside text rejected");
        ok(PromiseMoment.parseOutput("POINT|带链接http://x|WAG|亮|LOOK_OWNER|好", "dawn").isEmpty(), "links rejected");
        ok(PromiseMoment.parseOutput(null, "dawn").isEmpty(), "null raw empty");
        ok(PromiseMoment.parseOutput("", "dawn").isEmpty(), "blank raw empty");

        // ---- 6. whitelist replacement: out-of-whitelist action becomes QUIET, line kept ----
        var replaced = PromiseMoment.parseOutput("SHELTER|想躲雨|WAG|尾巴摇摇|THINK|想事情", "dawn").orElseThrow();
        ok(replaced.get("a1").equals("QUIET") && replaced.get("l1").equals("想躲雨"), "SHELTER becomes QUIET under dawn");
        ok(replaced.get("a2").equals("WAG"), "allowed WAG kept");
        ok(replaced.get("a3").equals("QUIET") && replaced.get("l3").equals("想事情"), "THINK becomes QUIET under dawn");
        var keptStretch = PromiseMoment.parseOutput("STRETCH|伸个懒腰|QUIET|安静看着|NOD|点点头", "dawn").orElseThrow();
        ok(keptStretch.get("a1").equals("STRETCH") && keptStretch.get("a2").equals("QUIET") && keptStretch.get("a3").equals("NOD"),
                "dawn whitelist keeps STRETCH/QUIET/NOD");
        var rainReplaced = PromiseMoment.parseOutput("STRETCH|伸懒腰|SHELTER|遮雨|WAVE|挥手", "rain").orElseThrow();
        ok(rainReplaced.get("a1").equals("QUIET") && rainReplaced.get("a2").equals("SHELTER") && rainReplaced.get("a3").equals("QUIET"), "rain whitelist replacement");
        var allowed = PromiseMoment.parseOutput("POINT|看雨|LOOK_OWNER|主人|WAG|真好", "rain").orElseThrow();
        ok(allowed.get("a1").equals("POINT") && allowed.get("a2").equals("LOOK_OWNER") && allowed.get("a3").equals("WAG"), "rain allowed actions kept");

        // ---- 7. fallback beats for all conditions ----
        List<PromiseMoment.Beat> dawnFallback = PromiseMoment.fallback("dawn");
        ok(dawnFallback.size() == 3, "dawn fallback has 3 beats");
        ok(dawnFallback.get(0).action().equals("POINT") && dawnFallback.get(0).line().equals("看，太阳要出来了！"), "dawn fallback beat 1");
        ok(dawnFallback.get(1).action().equals("WAG") && dawnFallback.get(1).line().equals("天一点点亮起来了呢。"), "dawn fallback beat 2");
        ok(dawnFallback.get(2).action().equals("LOOK_OWNER") && dawnFallback.get(2).line().equals("能和主人一起看到，真好。"), "dawn fallback beat 3");
        ok(PromiseMoment.fallback("unknown").equals(dawnFallback), "unknown condition uses dawn fallback");
        for (String c : new String[]{"dawn", "dusk", "rain", "snow", "night", "clear"}) {
            List<PromiseMoment.Beat> beats = PromiseMoment.fallback(c);
            ok(beats.size() == 3, c + " fallback has 3 beats");
            List<String> white = PromiseMoment.allowedActions(c);
            for (PromiseMoment.Beat b : beats) {
                ok(white.contains(b.action()), c + " fallback action in whitelist: " + b.action());
                ok(!b.line().isBlank() && cp(b.line()) <= 30, c + " fallback line <=30 code points: " + b.line());
                ok(!b.line().matches(".*\\d.*"), c + " fallback line has no digits: " + b.line());
            }
        }

        // ---- 8. FactGuard rejects the whole group; allowed facts pass ----
        FactSheet guardFacts = new FactSheet();
        guardFacts.event("和主人说好一起看日出，现在正一起看");
        guardFacts.event("主人说下次要送我3颗钻石");
        guardFacts.allowName("新春酒狐");
        guardFacts.allowName("主人");
        guardFacts.allowName("钻石");
        Set<String> watch = Set.of("小樱", "钻石", "绿宝石");
        String good = "POINT|看，太阳要出来了！|WAG|有3颗钻石就很开心。|LOOK_OWNER|主人真好。";
        PromiseMoment.Guarded goodResult = PromiseMoment.parseAndGuard(good, "dawn", guardFacts, watch);
        ok(goodResult.ok() && goodResult.beats().size() == 3, "allowed number/name passes FactGuard");
        ok(goodResult.beats().get(0).line().equals("看，太阳要出来了！"), "guarded beats keep lines");
        String badNumber = "POINT|看，太阳要出来了！|WAG|等4颗钻石吧。|LOOK_OWNER|主人真好。";
        PromiseMoment.Guarded numberResult = PromiseMoment.parseAndGuard(badNumber, "dawn", guardFacts, watch);
        ok(!numberResult.ok() && numberResult.beats() == null, "unlisted number rejects whole group");
        ok(numberResult.reason().contains("unlisted number 4"), "bad number reason: " + numberResult.reason());
        String badName = "POINT|看，太阳要出来了！|WAG|小樱也来了。|LOOK_OWNER|主人真好。";
        PromiseMoment.Guarded nameResult = PromiseMoment.parseAndGuard(badName, "dawn", guardFacts, watch);
        ok(!nameResult.ok() && nameResult.beats() == null, "unlisted watchlist name rejects whole group");
        ok(nameResult.reason().contains("unlisted name 小樱"), "bad name reason: " + nameResult.reason());
        String badFormat = "POINT|只有一句";
        PromiseMoment.Guarded formatResult = PromiseMoment.parseAndGuard(badFormat, "dawn", guardFacts, watch);
        ok(!formatResult.ok() && "format".equals(formatResult.reason()), "format failure returns fallback marker");
        PromiseMoment.Guarded guardedMap = PromiseMoment.guard(Map.of(
                "a1", "POINT", "l1", "看", "a2", "WAG", "l2", "等5颗钻石", "a3", "QUIET", "l3", "好"),
                guardFacts, watch);
        ok(!guardedMap.ok(), "guard(Map) rejects unlisted number too");
        PromiseMoment.Guarded cleanMap = PromiseMoment.guard(Map.of(
                "a1", "QUIET", "l1", "看", "a2", "QUIET", "l2", "有3颗钻石", "a3", "QUIET", "l3", "好"),
                guardFacts, watch);
        ok(cleanMap.ok() && cleanMap.beats().get(0).action().equals("QUIET"), "guard(Map) accepts allowed facts");

        // ---- 9. PromiseText additions ----
        ok(PromiseText.inviteLine(cond("time", "dawn")).contains("看日出"), "invite line dawn");
        ok(PromiseText.inviteLine(cond("weather", "rain")).contains("看雨"), "invite line rain");
        ok(PromiseText.notYetLine(cond("time", "dawn")).contains("天还没亮"), "not yet line dawn");
        ok(PromiseText.notYetLine(cond("weather", "snow")).contains("还没下雪"), "not yet line snow");
        ok(PromiseText.ritualAbortNote().equals("这次没看成，下次再说"), "abort note exact");
        for (String v : new String[]{"rain", "snow", "clear", "dawn", "dusk", "night"}) {
            PromiseCondition c = v.equals("rain") || v.equals("snow") || v.equals("clear")
                    ? cond("weather", v) : cond("time", v);
            ok(!PromiseText.inviteLine(c).isBlank() && !PromiseText.notYetLine(c).isBlank(), "invite/notYet nonblank for " + v);
        }

        // ---- 10. owner call matcher: >= 30 positive and negative cases ----
        PromiseCondition dawn = cond("time", "dawn");
        PromiseCondition dusk = cond("time", "dusk");
        PromiseCondition night = cond("time", "night");
        PromiseCondition rain = cond("weather", "rain");
        PromiseCondition snow = cond("weather", "snow");
        PromiseCondition clear = cond("weather", "clear");
        for (String s : new String[]{"我们来看日出吧", "天要亮了，一起等天亮", "去看太阳升起来吧", "一起赏日出", "看，太阳升起来了"}) yes(s, dawn);
        for (String s : new String[]{"我们去看日落吧", "一起看夕阳", "去赏晚霞吧", "等日落吧"}) yes(s, dusk);
        for (String s : new String[]{"今晚一起看夜空吧", "去看星星", "赏月亮", "等星星出来"}) yes(s, night);
        for (String s : new String[]{"下雨了，一起看雨吧", "来看雨", "等雨", "赏雨"}) yes(s, rain);
        for (String s : new String[]{"下雪了，一起看雪吧", "来看雪", "等雪", "赏雪"}) yes(s, snow);
        for (String s : new String[]{"我们去晒太阳吧", "晴天一起晒太阳", "看太阳去", "等晴天晒太阳"}) yes(s, clear);
        for (String s : new String[]{"来吧", "开始吧！", "就现在", "现在就看", "走，去看", " 开 始 吧 ", "我们去看吧", "去看吧"}) {
            ok(PromiseRitualCall.matches(s, dawn, true), "short phrase with one startable: " + s);
        }
        no("我们来看日出吧？", dawn, true);
        no("一起看雨吗", rain, true);
        no("现在就看?", dawn, true);
        no("我们一起来看日出吧".repeat(4), dawn, true);
        no("我们来看日出吧", dusk, true);
        no("一起看雨吧", snow, true);
        no("看太阳", night, true);
        no("看日落", dawn, true);
        no("今天日出真美", dawn, true);
        no("外面下雨了", rain, true);
        no("下雪了", snow, true);
        no("太阳好大", clear, true);
        no("星星真亮", night, true);
        no("晚霞好红", dusk, true);
        no("来吧", dawn, false);
        no("开始吧", dawn, false);
        no("现在就看", dawn, false);
        no("走，去看", dawn, false);
        no("今天天气不错", dawn, true);
        no("等主人回来", dawn, true);
        no("我们一起玩吧", dayCondition(), true);
        no("好累", dawn, true);
        no("一起看日出吗", dawn, true);
        no("", dawn, true);
        no("   ", dawn, true);
        no(null, dawn, true);
        no("来看日出吧", null, true);
        ok(PromiseRitualCall.shortStart("开 始 吧！"), "shortStart normalises whitespace and punctuation");
        ok(!PromiseRitualCall.shortStart("我们来看日出吧"), "condition sentence is not a generic short phrase");
        ok(PromiseRitualCall.looksLikeCall("我们来看日出吧") && !PromiseRitualCall.looksLikeCall("今天天气不错"), "looksLikeCall");

        // ---- 11. startable checks: active/state/activeFrom/deadline/condition/order ----
        CompoundTag book = new CompoundTag();
        long t0 = 5000;
        Promise first = PromiseBook.propose(book, PromiseParty.OWNER, PromiseCategory.DO_TOGETHER, dawn, 3, t0, false).orElseThrow();
        ok(PromiseBook.confirm(book, first.threadId(), t0), "confirm first");
        Promise second = PromiseBook.propose(book, PromiseParty.OWNER, PromiseCategory.DO_TOGETHER, rain, 3, t0, true).orElseThrow();
        ok(PromiseBook.confirm(book, second.threadId(), t0), "confirm second");
        List<Promise> stored = PromiseBook.active(book);
        ok(stored.size() == 2, "two active promises stored");
        Promise activeFirst = stored.get(0);
        Promise activeSecond = stored.get(1);
        ok(activeFirst.state() == PromiseState.ACTIVE && activeSecond.state() == PromiseState.ACTIVE,
                "confirmations switch both to ACTIVE");
        PromiseWorld worldDawn = new PromiseWorld("clear", "dawn", true, 2.0, "");
        PromiseWorld worldDusk = new PromiseWorld("clear", "dusk", true, 2.0, "");
        PromiseWorld worldRain = new PromiseWorld("rain", "day", true, 2.0, "");
        ok(PromiseRitualCall.canStart(activeFirst, worldDawn, t0), "first startable now");
        ok(!PromiseRitualCall.canStart(activeFirst, worldDawn, t0 - 1), "not startable before activeFrom");
        ok(!PromiseRitualCall.canStart(activeFirst, worldDusk, t0), "not startable when condition fails");
        ok(!PromiseRitualCall.canStart(activeFirst, worldDawn, activeFirst.deadline() + 1), "not startable after deadline");
        ok(!PromiseRitualCall.canStart(activeSecond, worldRain, t0), "second waits 1200 ticks when condition true at propose");
        ok(!PromiseRitualCall.canStart(activeSecond, worldRain, t0 + 1199), "second not yet startable at 1199");
        ok(PromiseRitualCall.canStart(activeSecond, worldRain, t0 + 1200), "second startable at 1200");
        List<Promise> together = PromiseRitualCall.activeTogether(book, worldDawn, t0);
        ok(together.size() == 2 && together.get(0).threadId() == activeFirst.threadId() && together.get(1).threadId() == activeSecond.threadId(),
                "activeTogether sorted by threadId");
        List<Promise> startable = PromiseRitualCall.startable(book, worldDawn, t0);
        ok(startable.size() == 1 && startable.get(0).threadId() == activeFirst.threadId(), "startable filters condition and activeFrom");
        ok(PromiseRitualCall.firstStartable(book, worldDawn, t0).orElseThrow().threadId() == activeFirst.threadId(), "firstStartable picks earliest");
        ok(PromiseRitualCall.firstStartable(book, worldDusk, t0).isEmpty(), "firstStartable empty when condition fails");
        ok(PromiseRitualCall.startable(null, worldDawn, t0).isEmpty(), "null book gives empty startable");

        System.out.println("PromiseMomentCheck OK: " + checks + " assertions");
    }

    private static PromiseCondition dayCondition() {
        return cond("time", "dawn");
    }
}
