package com.miao.maidtools;

import com.miao.maidtools.promise.Promise;
import com.miao.maidtools.promise.PromiseBook;
import com.miao.maidtools.promise.PromiseCategory;
import com.miao.maidtools.promise.PromiseCondition;
import com.miao.maidtools.promise.PromiseMemo;
import com.miao.maidtools.promise.PromiseMemo.Echo;
import com.miao.maidtools.promise.PromisePredicates;
import com.miao.maidtools.promise.PromiseState;
import com.miao.maidtools.promise.PromiseWorld;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;

public class PromiseMemoCheck {
    private static int checks = 0;

    private static void ok(boolean condition, String what) {
        checks++;
        if (!condition) throw new AssertionError(what);
    }

    private static PromiseCondition cond(String type, String value) {
        return PromiseCondition.parse(type, value).orElseThrow();
    }

    private static CompoundTag roundTrip(CompoundTag tag) throws Exception {
        var bytes = new ByteArrayOutputStream();
        NbtIo.write(tag, new DataOutputStream(bytes));
        return NbtIo.read(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())));
    }

    public static void main(String[] args) throws Exception {
        var rain = cond("weather", "rain");
        var dusk = cond("time", "dusk");
        var apple = cond("item", "minecraft:apple");
        var place = cond("place", "9");

        // ---- 4. markBonded ----
        var book = new CompoundTag();
        book.putString("events", "untouched");
        ok(PromiseMemo.markBonded(book, PromiseCategory.DO_TOGETHER, 71), "first bond of the day returns true");
        ok(!PromiseMemo.markBonded(book, PromiseCategory.DO_TOGETHER, 71), "second bond same category same day returns false");
        ok(PromiseMemo.markBonded(book, PromiseCategory.DO_TOGETHER, 72), "next day returns true");
        ok(PromiseMemo.markBonded(book, PromiseCategory.GIVE_ITEM, 72), "other category same day is independent");
        ok(!PromiseMemo.markBonded(book, null, 72) && !PromiseMemo.markBonded(null, PromiseCategory.GO_PLACE, 1), "null args safe");
        ok(book.getString("events").equals("untouched") && book.contains("promiseMemo", Tag.TAG_COMPOUND), "memo lives in its own key, other keys untouched");
        ok(book.getCompound("promiseMemo").getInt("v") == 1, "memo stores v=1");

        // ---- 5. declined / declineCooling ----
        var cool = new CompoundTag();
        ok(!PromiseMemo.declineCooling(cool, PromiseCategory.GO_PLACE, 100), "no cooldown by default");
        PromiseMemo.declined(cool, PromiseCategory.GO_PLACE, 1000);
        ok(PromiseMemo.declineCooling(cool, PromiseCategory.GO_PLACE, 1000) && PromiseMemo.declineCooling(cool, PromiseCategory.GO_PLACE, 1000 + 23999), "cooldown lasts 24000 ticks");
        ok(!PromiseMemo.declineCooling(cool, PromiseCategory.GO_PLACE, 1000 + 24000), "cooldown expires at exactly 24000");
        ok(!PromiseMemo.declineCooling(cool, PromiseCategory.DO_TOGETHER, 1000), "other category unaffected by cooldown");
        ok(PromiseMemo.declineCooling(cool, PromiseCategory.GO_PLACE, 0), "a clock before the decline is still inside the cooldown window");

        // ---- 6. markProposed ----
        ok(PromiseMemo.markProposed(cool, 71), "first proposal of the day returns true");
        ok(!PromiseMemo.markProposed(cool, 71), "second proposal same day returns false");
        ok(PromiseMemo.markProposed(cool, 72), "next day proposal allowed again");

        // ---- 6b. daily offer quota, spacing, refund, legacy proposedDay ----
        var offers = new CompoundTag();
        ok(PromiseMemo.offerAllowed(offers, 70, 1000, 2) && PromiseMemo.offerCount(offers, 70) == 0, "fresh book allows the first offer and counts zero");
        ok(!PromiseMemo.offerAllowed(offers, 70, 1000, 0), "perDay 0 disables offers");
        ok(PromiseMemo.markOffer(offers, 70, 1000) && PromiseMemo.offerCount(offers, 70) == 1, "markOffer records one offer for the day");
        ok(!PromiseMemo.offerAllowed(offers, 70, 1000, 2) && !PromiseMemo.offerAllowed(offers, 70, 6999, 4), "same-time and <6000 tick offers are blocked");
        ok(PromiseMemo.offerAllowed(offers, 70, 7000, 2), "offer allowed again at exactly 6000 ticks when quota remains");
        ok(PromiseMemo.markOffer(offers, 70, 7000) && PromiseMemo.offerCount(offers, 70) == 2, "second offer same day counted");
        ok(!PromiseMemo.offerAllowed(offers, 70, 13000, 2), "quota 2 blocks the third offer that day even after the gap");
        ok(PromiseMemo.offerAllowed(offers, 70, 13000, 3), "higher perDay allows a third after the gap");
        ok(PromiseMemo.offerCount(offers, 71) == 0 && PromiseMemo.offerAllowed(offers, 71, 13000, 2), "next day starts with a fresh count");
        ok(PromiseMemo.markOffer(offers, 71, 13000) && PromiseMemo.offerCount(offers, 71) == 1 && PromiseMemo.offerCount(offers, 70) == 0, "day rollover resets the count before incrementing");
        ok(!PromiseMemo.offerAllowed(offers, 71, 13000, 2) && PromiseMemo.offerAllowed(offers, 71, 19000, 2), "day rollover still keeps the 6000 gap");
        var refund = new CompoundTag();
        PromiseMemo.markOffer(refund, 5, 100);
        PromiseMemo.markOffer(refund, 5, 6200);
        PromiseMemo.refundOffer(refund, 6, 6200);
        ok(PromiseMemo.offerCount(refund, 5) == 2, "refund on another day changes nothing");
        PromiseMemo.refundOffer(refund, 5, 6200);
        ok(PromiseMemo.offerCount(refund, 5) == 1 && !PromiseMemo.offerAllowed(refund, 5, 6799, 2)
                && PromiseMemo.offerAllowed(refund, 5, 6800, 2), "refund returns a slot; retry blocked for 599 ticks, allowed at 600");
        ok(!PromiseMemo.offerAllowed(refund, 5, 6800, 1), "refunded slot still respects the daily quota");
        PromiseMemo.refundOffer(refund, 5, 6800);
        PromiseMemo.refundOffer(refund, 5, 6800);
        ok(PromiseMemo.offerCount(refund, 5) == 0 && !PromiseMemo.offerAllowed(refund, 5, 6800, 1)
                && !PromiseMemo.offerAllowed(refund, 5, 7399, 1) && PromiseMemo.offerAllowed(refund, 5, 7400, 1),
                "refund never goes below zero and the next retry is 600 ticks after the latest refund");
        var refundTimeout = new CompoundTag();
        PromiseMemo.markOffer(refundTimeout, 5, 1000);
        PromiseMemo.refundOffer(refundTimeout, 5, 1240); // timeout 240 ticks after the offer
        ok(PromiseMemo.offerCount(refundTimeout, 5) == 0 && !PromiseMemo.offerAllowed(refundTimeout, 5, 1839, 1)
                && PromiseMemo.offerAllowed(refundTimeout, 5, 1840, 1),
                "timeout refund allows a retry at exactly 600 ticks after the refund, not 599");
        var refundCrossDay = new CompoundTag();
        PromiseMemo.markOffer(refundCrossDay, 5, 1000);
        PromiseMemo.refundOffer(refundCrossDay, 6, 20000);
        ok(PromiseMemo.offerCount(refundCrossDay, 5) == 1 && !PromiseMemo.offerAllowed(refundCrossDay, 5, 6999, 2)
                && PromiseMemo.offerAllowed(refundCrossDay, 5, 7000, 2),
                "refunding another day leaves the original offerLast untouched");
        ok(PromiseMemo.markOffer(refundTimeout, 6, 20000) && PromiseMemo.offerCount(refundTimeout, 6) == 1
                && !PromiseMemo.offerAllowed(refundTimeout, 6, 20000, 2) && PromiseMemo.offerAllowed(refundTimeout, 6, 26000, 2),
                "day rollover after a refund still resets the quota and keeps the 6000 gap");
        PromiseMemo.refundOffer(null, 1, 0);
        ok(!PromiseMemo.offerAllowed(null, 1, 0, 2) && !PromiseMemo.markOffer(null, 1, 0) && PromiseMemo.offerCount(null, 1) == 0, "offer methods are null safe");
        var legacy = new CompoundTag();
        var lroot = new CompoundTag();
        lroot.putInt("v", 1);
        lroot.putLong("proposedDay", 70);
        legacy.put("promiseMemo", lroot);
        ok(PromiseMemo.offerCount(legacy, 70) == 1 && !PromiseMemo.offerAllowed(legacy, 70, 0, 1) && PromiseMemo.offerAllowed(legacy, 70, 0, 2), "legacy proposedDay==today counts as one offer today");
        ok(PromiseMemo.offerCount(legacy, 71) == 0 && PromiseMemo.offerAllowed(legacy, 71, 0, 1), "legacy proposedDay on another day does not block");
        ok(PromiseMemo.markOffer(legacy, 70, 1000) && PromiseMemo.offerCount(legacy, 70) == 2, "legacy day can still receive a second offer");
        ok(PromiseMemo.markProposed(legacy, 71) && PromiseMemo.offerCount(legacy, 71) == 0, "proposedDay keeps its old write behavior but no longer limits offers");

        // ---- 6c. cumulative kept / return gift / warmth counters ----
        var rewardBook = new CompoundTag();
        ok(PromiseMemo.keptTotal(rewardBook) == 0 && PromiseMemo.giftsToday(rewardBook, 70) == 0
                && !PromiseMemo.buffUsedToday(rewardBook, 70), "fresh reward counters default to zero");
        ok(PromiseMemo.addKept(rewardBook) == 1 && PromiseMemo.addKept(rewardBook) == 2 && PromiseMemo.keptTotal(rewardBook) == 2,
                "addKept increments and returns the cumulative total");
        ok(PromiseMemo.giftsToday(rewardBook, 70) == 0 && PromiseMemo.markGift(rewardBook, 70)
                && PromiseMemo.giftsToday(rewardBook, 70) == 1, "markGift records the first gift of the day");
        ok(PromiseMemo.markGift(rewardBook, 70) && PromiseMemo.giftsToday(rewardBook, 70) == 2, "second gift same day counted");
        ok(PromiseMemo.giftsToday(rewardBook, 71) == 0 && PromiseMemo.markGift(rewardBook, 71)
                && PromiseMemo.giftsToday(rewardBook, 70) == 0 && PromiseMemo.giftsToday(rewardBook, 71) == 1,
                "new day resets the gift counter");
        ok(!PromiseMemo.buffUsedToday(rewardBook, 0) && PromiseMemo.markBuff(rewardBook, 0)
                && PromiseMemo.buffUsedToday(rewardBook, 0), "warmth can be marked on day 0 without colliding with legacy default");
        ok(!PromiseMemo.markBuff(rewardBook, 0), "second markBuff on the same day returns false");
        ok(PromiseMemo.markBuff(rewardBook, 71) && PromiseMemo.buffUsedToday(rewardBook, 71)
                && !PromiseMemo.buffUsedToday(rewardBook, 0) && !PromiseMemo.buffUsedToday(rewardBook, 72),
                "day rollover moves the warmth marker");
        ok(PromiseMemo.keptTotal(null) == 0 && PromiseMemo.addKept(null) == 0 && PromiseMemo.giftsToday(null, 0) == 0
                && !PromiseMemo.markGift(null, 0) && !PromiseMemo.buffUsedToday(null, 0) && !PromiseMemo.markBuff(null, 0),
                "reward counter methods are null safe");
        var rewardLegacy = new CompoundTag();
        var rewardLegacyRoot = new CompoundTag();
        rewardLegacyRoot.putInt("v", 1);
        rewardLegacy.put("promiseMemo", rewardLegacyRoot);
        ok(PromiseMemo.keptTotal(rewardLegacy) == 0 && PromiseMemo.giftsToday(rewardLegacy, 0) == 0
                && PromiseMemo.giftsToday(rewardLegacy, 70) == 0 && !PromiseMemo.buffUsedToday(rewardLegacy, 0),
                "old saves without reward fields read as zero / unused");
        ok(PromiseMemo.markGift(rewardLegacy, 0) && PromiseMemo.giftsToday(rewardLegacy, 0) == 1
                && PromiseMemo.markBuff(rewardLegacy, 0) && PromiseMemo.buffUsedToday(rewardLegacy, 0),
                "old saves can still record gifts and warmth on day 0");

        // ---- 7. addEcho types, durations, dedupe ----
        var echo = new CompoundTag();
        long now = 10000;
        PromiseMemo.addEcho(echo, 1, Echo.RECALL, PromiseCategory.DO_TOGETHER, rain, now);
        PromiseMemo.addEcho(echo, 2, Echo.PROPOSE_AGAIN, PromiseCategory.GO_PLACE, place, now);
        PromiseMemo.addEcho(echo, 3, Echo.KEEPSAKE, PromiseCategory.GIVE_ITEM, apple, now);
        PromiseMemo.addEcho(echo, 4, Echo.QUIET, PromiseCategory.GO_PLACE, place, now);
        var list = PromiseMemo.echoes(echo, now);
        ok(list.size() == 3 && list.stream().noneMatch(e -> e.echo() == Echo.QUIET), "QUIET is not stored");
        ok(list.get(0).until() == now + 720000 && list.get(0).lastUsed() == 0 && list.get(0).createdAt() == now, "RECALL lasts 30 game days");
        ok(list.get(1).until() == now + 72000, "PROPOSE_AGAIN lasts 3 game days");
        ok(list.get(2).until() == Long.MAX_VALUE, "KEEPSAKE never expires");
        PromiseMemo.addEcho(echo, 1, Echo.RECALL, PromiseCategory.DO_TOGETHER, rain, now + 500);
        var deduped = PromiseMemo.echoes(echo, now + 500);
        ok(deduped.stream().filter(e -> e.echo() == Echo.RECALL).count() == 1, "same threadId+echo overwritten, not duplicated");
        var recallEntry = deduped.stream().filter(e -> e.echo() == Echo.RECALL).findFirst().orElseThrow();
        ok(recallEntry.createdAt() == now && recallEntry.until() == now + 500 + 720000, "overwrite keeps createdAt and refreshes until");
        ok(PromiseMemo.echoes(echo, now + 720000 + 500).stream().noneMatch(e -> e.echo() == Echo.RECALL), "expired echoes filtered out");
        ok(PromiseMemo.echoes(echo, now + 500 + 72000).stream().anyMatch(e -> e.echo() == Echo.KEEPSAKE), "KEEPSAKE survives long after PROPOSE_AGAIN expiry");
        PromiseMemo.addEcho(null, 1, Echo.RECALL, PromiseCategory.DO_TOGETHER, rain, now);
        ok(PromiseMemo.echoes(null, now).isEmpty() && PromiseMemo.echoes(echo, now + 500).size() == 3, "null book safe and unrelated writes keep echoes");

        // ---- 8. limits: KEEPSAKE 4, total 8 removing oldest non-keepsake first ----
        var lim = new CompoundTag();
        for (int i = 1; i <= 6; i++) PromiseMemo.addEcho(lim, i, Echo.KEEPSAKE, PromiseCategory.GIVE_ITEM, apple, 100 + i);
        var keeps = PromiseMemo.echoes(lim, 1000);
        ok(keeps.size() == 4, "keepsakes capped at 4");
        ok(keeps.stream().mapToInt(PromiseMemo.EchoEntry::threadId).toArray()[0] == 3 && keeps.get(3).threadId() == 6, "oldest keepsakes dropped first");
        for (int i = 10; i < 20; i++) PromiseMemo.addEcho(lim, i, Echo.RECALL, PromiseCategory.DO_TOGETHER, rain, 200 + i);
        var mixed = PromiseMemo.echoes(lim, 1000);
        ok(mixed.size() == PromiseMemo.MAX_ECHOES, "total echoes capped at 8");
        ok(mixed.stream().filter(e -> e.echo() == Echo.KEEPSAKE).count() == 4, "non-keepsake trimming never removes keepsakes");
        ok(mixed.stream().filter(e -> e.echo() == Echo.RECALL).mapToInt(PromiseMemo.EchoEntry::threadId).min().orElse(0) == 16, "oldest RECALLs dropped first");

        // ---- 9. recallReady / usedRecall ----
        var rec = new CompoundTag();
        PromiseMemo.addEcho(rec, 5, Echo.RECALL, PromiseCategory.DO_TOGETHER, rain, 1000);
        PromiseMemo.addEcho(rec, 6, Echo.RECALL, PromiseCategory.DO_TOGETHER, dusk, 1100);
        PromiseMemo.addEcho(rec, 7, Echo.PROPOSE_AGAIN, PromiseCategory.DO_TOGETHER, rain, 1200);
        ok(PromiseMemo.recallReady(rec, rain, 2000).map(PromiseMemo.EchoEntry::threadId).orElse(-1) == 5, "recallReady matches exact condition, ignores PROPOSE_AGAIN");
        ok(PromiseMemo.recallReady(rec, dusk, 2000).map(PromiseMemo.EchoEntry::threadId).orElse(-1) == 6, "recallReady for second condition");
        ok(PromiseMemo.recallReady(rec, apple, 2000).isEmpty() && PromiseMemo.recallReady(rec, null, 2000).isEmpty() && PromiseMemo.recallReady(null, rain, 2000).isEmpty(), "recallReady empty on other condition/nulls");
        PromiseMemo.addEcho(rec, 4, Echo.RECALL, PromiseCategory.DO_TOGETHER, rain, 900);
        ok(PromiseMemo.recallReady(rec, rain, 2000).map(PromiseMemo.EchoEntry::threadId).orElse(-1) == 4, "earliest RECALL chosen when several match");
        PromiseMemo.usedRecall(rec, 4, 5000);
        var used = PromiseMemo.echoes(rec, 5000).stream().filter(e -> e.threadId() == 4).findFirst().orElseThrow();
        ok(used.lastUsed() == 5000 && used.echo() == Echo.RECALL, "usedRecall records lastUsed");
        ok(PromiseMemo.recallReady(rec, rain, 5000 + 23999).map(PromiseMemo.EchoEntry::threadId).orElse(-1) == 5, "used RECALL suppressed for 24000 ticks, next candidate returned");
        ok(PromiseMemo.recallReady(rec, rain, 5000 + 24000).map(PromiseMemo.EchoEntry::threadId).orElse(-1) == 4, "used RECALL available again after 24000 ticks");
        ok(PromiseMemo.recallReady(rec, rain, 1000 + 720000).isEmpty() || PromiseMemo.recallReady(rec, rain, 1000 + 720000).get().threadId() != 5, "expired RECALL never returned");

        // ---- 10. weight ----
        ok(PromiseMemo.weight(rec, PromiseCategory.DO_TOGETHER, 2000) == 2, "PROPOSE_AGAIN doubles weight of its category");
        ok(PromiseMemo.weight(rec, PromiseCategory.GO_PLACE, 2000) == 1 && PromiseMemo.weight(rec, null, 2000) == 1 && PromiseMemo.weight(null, PromiseCategory.GO_PLACE, 1) == 1, "other categories and nulls default to 1");
        ok(PromiseMemo.weight(rec, PromiseCategory.DO_TOGETHER, 1200 + 72000) == 1, "weight bonus ends after 3 game days");
        ok(PromiseMemo.weight(rec, PromiseCategory.DO_TOGETHER, 1200 + 71999) == 2, "weight bonus active just before expiry");

        // ---- 11. lapse mention queue and renewal window ----
        var men = new CompoundTag();
        ok(PromiseMemo.nextMention(men).isEmpty() && PromiseMemo.renewable(men, 100).isEmpty(), "empty memo has no mention or renewal");
        for (int i = 1; i <= 8; i++) PromiseMemo.lapsed(men, i);
        PromiseMemo.lapsed(men, 5);
        ok(men.getCompound("promiseMemo").getIntArray("mentions").length == 6, "mention queue capped at 6");
        ok(PromiseMemo.nextMention(men).orElse(-1) == 3, "oldest mentions dropped, front is 3");
        PromiseMemo.mentioned(men, 3, 50000);
        ok(PromiseMemo.nextMention(men).orElse(-1) == 4, "mentioned thread removed from queue");
        ok(PromiseMemo.renewable(men, 50000).orElse(-1) == 3 && PromiseMemo.renewable(men, 50000 + 1200).orElse(-1) == 3, "renewal window open for 1200 ticks");
        ok(PromiseMemo.renewable(men, 50000 + 1201).isEmpty(), "renewal window closes after 1200 ticks");
        PromiseMemo.mentioned(men, 3, 60000);
        ok(men.getCompound("promiseMemo").getIntArray("mentions").length == 5, "duplicate mention is not re-queued");
        PromiseMemo.clearRenew(men);
        ok(PromiseMemo.renewable(men, 60010).isEmpty(), "clearRenew closes the window");

        // ---- 12. missing key, corrupt entries, read-only v>1 ----
        var plain = new CompoundTag();
        ok(!PromiseMemo.declineCooling(plain, PromiseCategory.GO_PLACE, 5), "missing memo key has no cooldown");
        ok(PromiseMemo.markProposed(plain, 1), "first markProposed on a fresh book returns true");
        ok(PromiseMemo.echoes(plain, 0).isEmpty() && PromiseMemo.nextMention(plain).isEmpty() && PromiseMemo.weight(plain, PromiseCategory.GO_PLACE, 0) == 1, "missing key reads defaults");
        var bad = new CompoundTag();
        PromiseMemo.addEcho(bad, 2, Echo.RECALL, PromiseCategory.DO_TOGETHER, rain, 100);
        var broot = bad.getCompound("promiseMemo");
        var blist = broot.getList("echoes", Tag.TAG_COMPOUND);
        var unknownEcho = new CompoundTag();
        unknownEcho.putInt("threadId", 9); unknownEcho.putString("echo", "DANCE"); unknownEcho.putString("category", "DO_TOGETHER");
        unknownEcho.putString("condType", "weather"); unknownEcho.putString("condValue", "rain");
        unknownEcho.putLong("createdAt", 1); unknownEcho.putLong("lastUsed", 0); unknownEcho.putLong("until", Long.MAX_VALUE);
        unknownEcho.putLong("createdAt", 1 + 0); unknownEcho.putInt("threadId", 9);
        blist.add(unknownEcho);
        var missingField = unknownEcho.copy(); missingField.putString("echo", "RECALL"); missingField.remove("until"); blist.add(missingField);
        var badCond = unknownEcho.copy(); badCond.putString("echo", "KEEPSAKE"); badCond.putString("condValue", "storm"); blist.add(badCond);
        var nonPositive = unknownEcho.copy(); nonPositive.putString("echo", "KEEPSAKE"); nonPositive.putInt("threadId", 0); nonPositive.putString("condValue", "rain"); blist.add(nonPositive);
        broot.put("echoes", blist);
        blist = broot.getList("echoes", Tag.TAG_COMPOUND); // same list instance; values were added above
        var valid = PromiseMemo.echoes(bad, 50);
        ok(valid.size() == 1 && valid.get(0).threadId() == 2 && valid.get(0).echo() == Echo.RECALL, "corrupt echo entries skipped, valid kept");

        var future = new CompoundTag();
        PromiseMemo.markBonded(future, PromiseCategory.DO_TOGETHER, 71);
        PromiseMemo.declined(future, PromiseCategory.GO_PLACE, 1000);
        PromiseMemo.markProposed(future, 71);
        PromiseMemo.addEcho(future, 1, Echo.RECALL, PromiseCategory.DO_TOGETHER, rain, 100);
        PromiseMemo.lapsed(future, 7);
        PromiseMemo.mentioned(future, 7, 5000);
        future.getCompound("promiseMemo").putInt("v", 2);
        String before = future.getCompound("promiseMemo").toString();
        ok(PromiseMemo.echoes(future, 6000).size() == 1 && PromiseMemo.weight(future, PromiseCategory.DO_TOGETHER, 6000) == 1 && PromiseMemo.nextMention(future).isEmpty() && PromiseMemo.declineCooling(future, PromiseCategory.GO_PLACE, 6000) && PromiseMemo.renewable(future, 6001).orElse(-1) == 7, "v>1 still readable");
        ok(!PromiseMemo.markBonded(future, PromiseCategory.GO_PLACE, 72) && !PromiseMemo.markProposed(future, 72), "v>1 boolean writes return false");
        PromiseMemo.declined(future, PromiseCategory.GIVE_ITEM, 7000);
        PromiseMemo.addEcho(future, 2, Echo.KEEPSAKE, PromiseCategory.GIVE_ITEM, apple, 7000);
        PromiseMemo.usedRecall(future, 1, 7000);
        PromiseMemo.lapsed(future, 8);
        PromiseMemo.mentioned(future, 7, 7000);
        PromiseMemo.clearRenew(future);
        ok(!PromiseMemo.offerAllowed(future, 71, 100000, 2), "v>1 offerAllowed returns false even when legacy proposedDay counted one offer");
        ok(!PromiseMemo.markOffer(future, 72, 1000), "v>1 markOffer returns false");
        PromiseMemo.refundOffer(future, 71, 100000);
        ok(PromiseMemo.offerCount(future, 72) == 0 && future.getCompound("promiseMemo").toString().equals(before) && future.getCompound("promiseMemo").getInt("v") == 2, "v>1 every write leaves tag untouched");
        var futureRewards = new CompoundTag();
        var fr = new CompoundTag();
        fr.putInt("v", 2);
        fr.putInt("keptTotal", 5);
        fr.putLong("giftDay", 70);
        fr.putInt("giftCount", 1);
        fr.putLong("buffDay", 70);
        futureRewards.put("promiseMemo", fr);
        String beforeRewards = futureRewards.getCompound("promiseMemo").toString();
        ok(PromiseMemo.keptTotal(futureRewards) == 5 && PromiseMemo.giftsToday(futureRewards, 70) == 1
                && PromiseMemo.buffUsedToday(futureRewards, 70) && !PromiseMemo.buffUsedToday(futureRewards, 71),
                "v>1 reward counters are still readable");
        ok(PromiseMemo.addKept(futureRewards) == 5 && !PromiseMemo.markGift(futureRewards, 71)
                && !PromiseMemo.markBuff(futureRewards, 71), "v>1 reward writes return false / unchanged total");
        ok(futureRewards.getCompound("promiseMemo").toString().equals(beforeRewards)
                && futureRewards.getCompound("promiseMemo").getInt("keptTotal") == 5, "v>1 reward writes leave tag untouched");

        // ---- edge 1: clock rollback and negative times ----
        var back = new CompoundTag();
        PromiseMemo.declined(back, PromiseCategory.GO_PLACE, 50000);
        ok(PromiseMemo.declineCooling(back, PromiseCategory.GO_PLACE, 40000) && PromiseMemo.declineCooling(back, PromiseCategory.GO_PLACE, -5), "rollback keeps cooldown active, no crash");
        PromiseMemo.declined(back, PromiseCategory.GIVE_ITEM, -10);
        ok(PromiseMemo.declineCooling(back, PromiseCategory.GIVE_ITEM, -5), "negative now stays comparable");
        PromiseMemo.mentioned(back, 9, -9000);
        ok(PromiseMemo.renewable(back, -8000).orElse(-1) == 9 && PromiseMemo.renewable(back, -9000 + 1201).isEmpty(), "negative renewal window behaves");
        PromiseMemo.addEcho(back, 1, Echo.RECALL, PromiseCategory.DO_TOGETHER, rain, -100);
        ok(PromiseMemo.echoes(back, -50).size() == 1 && PromiseMemo.echoes(back, -100 + 720000).isEmpty(), "negative start time still yields a finite expiry");
        PromiseMemo.addEcho(back, 2, Echo.RECALL, PromiseCategory.DO_TOGETHER, rain, Long.MAX_VALUE - 5);
        ok(PromiseMemo.echoes(back, Long.MAX_VALUE - 1).stream().anyMatch(e -> e.threadId() == 2 && e.until() == Long.MAX_VALUE), "saturating add on overflow");

        // ---- edge 4: NBT round trip ----
        var trip = new CompoundTag();
        PromiseMemo.markBonded(trip, PromiseCategory.DO_TOGETHER, 71);
        PromiseMemo.declined(trip, PromiseCategory.WAIT_RETURN, 5000);
        PromiseMemo.markProposed(trip, 71);
        PromiseMemo.addEcho(trip, 3, Echo.RECALL, PromiseCategory.DO_TOGETHER, rain, 1000);
        PromiseMemo.addEcho(trip, 4, Echo.PROPOSE_AGAIN, PromiseCategory.GO_PLACE, place, 1100);
        PromiseMemo.addEcho(trip, 5, Echo.KEEPSAKE, PromiseCategory.GIVE_ITEM, apple, 1200);
        PromiseMemo.lapsed(trip, 2);
        PromiseMemo.lapsed(trip, 5);
        PromiseMemo.mentioned(trip, 2, 7000);
        PromiseMemo.usedRecall(trip, 3, 7100);
        PromiseMemo.markOffer(trip, 72, 50000);
        PromiseMemo.markOffer(trip, 72, 56000);
        PromiseMemo.addKept(trip);
        PromiseMemo.addKept(trip);
        PromiseMemo.markGift(trip, 72);
        PromiseMemo.markBuff(trip, 72);
        var copy = roundTrip(trip);
        ok(copy.getCompound("promiseMemo").toString().equals(trip.getCompound("promiseMemo").toString()), "NBT round trip preserves promiseMemo tag");
        ok(PromiseMemo.echoes(copy, 7200).equals(PromiseMemo.echoes(trip, 7200)), "echoes equal after round trip");
        ok(PromiseMemo.declineCooling(copy, PromiseCategory.WAIT_RETURN, 7200) && !PromiseMemo.markProposed(copy, 71) && PromiseMemo.nextMention(copy).orElse(-1) == 5 && PromiseMemo.renewable(copy, 7201).orElse(-1) == 2 && PromiseMemo.weight(copy, PromiseCategory.GO_PLACE, 7200) == 2, "cooldown, quota, queue, renewal and weight survive round trip");
        ok(PromiseMemo.offerCount(copy, 72) == 2 && !PromiseMemo.offerAllowed(copy, 72, 61999, 3) && !PromiseMemo.offerAllowed(copy, 72, 62000, 2) && PromiseMemo.offerAllowed(copy, 72, 62000, 3), "offer quota and 6000 gap survive round trip");
        ok(PromiseMemo.keptTotal(copy) == 2 && PromiseMemo.giftsToday(copy, 72) == 1 && PromiseMemo.buffUsedToday(copy, 72)
                && !PromiseMemo.buffUsedToday(copy, 73), "keptTotal, gift and warmth counters survive round trip");

        // ---- performance: 1000 delta + recallReady calls ----
        var perfBook = new CompoundTag();
        PromiseMemo.addEcho(perfBook, 1, Echo.RECALL, PromiseCategory.DO_TOGETHER, rain, 100);
        PromiseMemo.addEcho(perfBook, 2, Echo.RECALL, PromiseCategory.DO_TOGETHER, dusk, 100);
        PromiseMemo.addEcho(perfBook, 3, Echo.PROPOSE_AGAIN, PromiseCategory.GO_PLACE, place, 100);
        PromiseMemo.addEcho(perfBook, 4, Echo.KEEPSAKE, PromiseCategory.GIVE_ITEM, apple, 100);
        Promise p = new Promise(1, com.miao.maidtools.promise.PromiseParty.OWNER, PromiseCategory.DO_TOGETHER, rain, 0, 0, 24000, PromiseState.ACTIVE, 0, 0);
        PromiseWorld w = new PromiseWorld("rain", "night", true, 3, "");
        int acc = 0;
        long start = System.nanoTime();
        for (int i = 0; i < 1000; i++) {
            acc += PromisePredicates.delta(p, w, 20);
            acc += PromiseMemo.recallReady(perfBook, rain, 5000 + i).map(PromiseMemo.EchoEntry::threadId).orElse(0);
        }
        double elapsedMs = (System.nanoTime() - start) / 1_000_000.0;
        ok(acc > 0 && elapsedMs < 20, "1000 delta+recallReady calls under 20 ms, was " + elapsedMs);

        System.out.println("PromiseMemo: " + checks + " assertions passed; bonded/cooldown/quota, offer quota/day reset/6000 gap/refund/legacy proposedDay, echo durations/dedupe/caps, recallReady/usedRecall, weight, mention queue, renewal, tolerance, read-only v>1, rollback, NBT round trip; 1000 delta+recallReady in " + String.format("%.2f", elapsedMs) + " ms");
    }
}
