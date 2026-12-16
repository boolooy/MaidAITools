package com.miao.maidtools;

import java.io.*;
import java.util.*;
import net.minecraft.nbt.*;
import static com.miao.maidtools.Interests.bond;

public class GrowthChangesCheck {
    private static List<CompoundTag> all(CompoundTag book) { return GrowthChanges.recent(book, 1000); }

    public static void main(String[] args) throws Exception {
        var book = new CompoundTag();
        UUID id = UUID.randomUUID();

        // 1. A single taste change records old -> new with its cause; repeated samples fold into one row.
        int before = Interests.score(book, id, "食物:bread");
        int after = Interests.learn(book, id, "食物:bread", "面包", 100, "危急时补充体力", 1000);
        var changes = all(book);
        if (changes.size() != 1) throw new AssertionError("taste entry count");
        var taste = changes.getFirst();
        if (!taste.getString("domain").equals("喜恶") || !taste.getString("subject").contains("面包")
                || taste.getInt("from") != before || taste.getInt("to") != after || !taste.getBoolean("range")
                || !taste.getString("change").contains("→") || !taste.getString("reason").equals("危急时补充体力")) throw new AssertionError("taste detail " + taste);
        int second = Interests.learn(book, id, "食物:bread", "面包", 100, "危急时补充体力", 1500);
        if (second == after || GrowthChanges.size(book) != 1) throw new AssertionError("merge");
        var merged = all(book).getFirst();
        if (merged.getInt("from") != before || merged.getInt("to") != second || merged.getInt("delta") != second - before) throw new AssertionError("merged range " + merged);
        Interests.learn(book, id, "食物:bread", "面包", -80, "吃坏了肚子", 2000);
        if (GrowthChanges.size(book) != 2 || !all(book).getFirst().getString("tone").equals("bad")) throw new AssertionError("second cause");

        // 2. Owner bond logs only actual field changes and respects its cooldown.
        bond(book, "主人赠礼", 3000); bond(book, "主人赠礼", 3001);
        var gift = all(book).getFirst();
        if (!gift.getString("domain").equals("主人关系") || !gift.getString("change").contains("亲近+1")
                || !gift.getString("change").contains("信任+1") || !gift.getString("reason").equals("主人赠礼")) throw new AssertionError("bond " + gift);
        int n = GrowthChanges.size(book); bond(book, "主人赠礼", 3002);
        if (GrowthChanges.size(book) != n) throw new AssertionError("bond cooldown");
        bond(book, "被主人直接伤到", 4000);
        if (GrowthChanges.size(book) != n) throw new AssertionError("first single hurt has no false permanent penalty");
        bond(book, "被主人直接伤到", 5500);
        if (!all(book).getFirst().getString("tone").equals("bad") || !all(book).getFirst().getString("change").contains("信任-1")) throw new AssertionError("repeated hurt " + all(book).getFirst());

        // 3. Real practice logs skill growth only when the integer skill actually rises.
        var career = new CompoundTag();
        GrowthRecord.practice(career, "农耕", 1, 10);
        if (GrowthChanges.size(career) != 1 || all(career).getFirst().getInt("delta") != 1) throw new AssertionError("first real skill point should be recorded");
        GrowthRecord.practice(career, "农耕", 1, 20);
        if (GrowthChanges.size(career) != 1 || all(career).getFirst().getInt("delta") != 1) throw new AssertionError("unchanged skill must not claim growth");
        for (int i = 0; i < 10; i++) GrowthRecord.practice(career, "农耕", 1, 30 + i);
        var skill = all(career).getFirst();
        if (!skill.getString("domain").equals("职业") || skill.getInt("delta") != GrowthRecord.skill(career, "农耕")
                || !skill.getString("change").startsWith("+") || GrowthChanges.size(career) != 1) throw new AssertionError("skill " + skill);

        // 4. Wish lifecycle: formed -> fulfilled and dismissed are explicit, never invented.
        var wish = new CompoundTag();
        GrowthRecord.request(wish, "食物", "minecraft:bread", "面包", 100, "饿了，想起喜欢的食物");
        if (!all(wish).getFirst().getString("change").equals("想吃") || !all(wish).getFirst().getString("tone").equals("note")) throw new AssertionError("wish formed");
        if (GrowthRecord.fulfill(wish, "拥有", "minecraft:bread", 120) || GrowthChanges.size(wish) != 1) throw new AssertionError("false wish credit");
        if (!GrowthRecord.fulfill(wish, "食物", "minecraft:bread", 130)) throw new AssertionError("wish fulfill");
        if (GrowthRecord.fulfill(wish, "食物", "minecraft:bread", 131) || !all(wish).getFirst().getString("change").equals("已实现")) throw new AssertionError("wish duplicate or missing");
        GrowthRecord.request(wish, "拥有", "minecraft:lamp", "灯", 7000, "看到喜欢的东西");
        GrowthRecord.dismiss(wish, 7100);
        if (!all(wish).getFirst().getString("change").equals("已放下")) throw new AssertionError("wish dismissed");

        // 5. Reflection wish and memory preserve produce attributable rows.
        var life = new CompoundTag();
        LifeGrowth.event(life, "分给", 100, 0);
        if (!all(life).isEmpty() && !all(life).getFirst().getString("domain").equals("性格")) throw new AssertionError("event trait");
        int beforeTrait = GrowthChanges.size(life);
        LifeGrowth.learn(life, "体贴", "同伴闲聊", 200);
        if (GrowthChanges.size(life) != beforeTrait && !all(life).getFirst().getString("domain").equals("性格")) throw new AssertionError("trait");
        var page = life.getList("pages", 10).getCompound(0);
        if (!LifeGrowth.reflect(page, "分给|满足")) throw new AssertionError("reflection");
        LifeGrowth.consolidate(life, page, "分给|满足", 300);
        if (!all(life).getFirst().getString("domain").equals("心愿") || !all(life).getFirst().getString("reason").contains("分给")) throw new AssertionError("reflection wish");
        var mem = new CompoundTag();
        var e = new CompoundTag(); e.putString("kind", "应急进食"); e.putString("detail", "面包"); e.putLong("time", 400);
        JournalEntries.append(mem, e);
        if (!all(mem).getFirst().getString("domain").equals("记忆") || !all(mem).getFirst().getString("change").contains("重要度")) throw new AssertionError("memory preserve");

        // 6. Bounded size, newest-first order, round trip and formatting.
        var bounded = new CompoundTag();
        for (int i = 0; i < 120; i++) GrowthChanges.record(bounded, i * 1000L, "喜恶", "物品" + i, "+1", "测试原因" + i, "good");
        if (GrowthChanges.size(bounded) != GrowthChanges.LIMIT) throw new AssertionError("cap");
        var newest = all(bounded).getFirst();
        if (!newest.getString("subject").equals("物品119")) throw new AssertionError("order");
        var bytes = new ByteArrayOutputStream(); NbtIo.write(bounded, new DataOutputStream(bytes));
        var reload = NbtIo.read(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())));
        if (GrowthChanges.size(reload) != GrowthChanges.LIMIT || !GrowthChanges.ago(119400, 119000).equals("刚刚") || !GrowthChanges.ago(120000, 119000).equals("1分钟前")) throw new AssertionError("round trip or age");
        if (bytes.size() > 24576) throw new AssertionError("ledger too large: " + bytes.size());
        GrowthChanges.delta(bounded, 999999, "喜恶", "零", 0, 5, 5, true, "无变化", "neutral");
        if (GrowthChanges.size(bounded) != GrowthChanges.LIMIT) throw new AssertionError("zero change must not add");
        String clean = GrowthChanges.line(newest, 120000).replace('\n', ' ');
        if (clean.isBlank() || clean.contains("§")) throw new AssertionError("format");
        System.out.println("Growth ledger: causal entries, merge, cooldown, wish lifecycle, memory/trait/practice hooks, cap, reload and " + bytes.size() + " bytes passed");
    }
}
