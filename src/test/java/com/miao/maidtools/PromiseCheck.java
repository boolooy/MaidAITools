package com.miao.maidtools;

import com.miao.maidtools.promise.Promise;
import com.miao.maidtools.promise.PromiseBook;
import com.miao.maidtools.promise.PromiseCategory;
import com.miao.maidtools.promise.PromiseCondition;
import com.miao.maidtools.promise.PromiseParty;
import com.miao.maidtools.promise.PromiseState;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;

public class PromiseCheck {
    private static int checks = 0;

    private static void ok(boolean condition, String what) {
        checks++;
        if (!condition) throw new AssertionError(what);
    }

    private static PromiseCondition cond(String type, String value) {
        return PromiseCondition.parse(type, value).orElseThrow(() -> new AssertionError("condition " + type + ":" + value));
    }

    private static boolean parseFails(String type, String value) {
        return PromiseCondition.parse(type, value).isEmpty();
    }

    private static CompoundTag roundTrip(CompoundTag tag) throws Exception {
        var bytes = new ByteArrayOutputStream();
        NbtIo.write(tag, new DataOutputStream(bytes));
        return NbtIo.read(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())));
    }

    public static void main(String[] args) throws Exception {
        // ---- 1. PromiseCondition.parse ----
        ok(cond("weather", "rain").equals(new PromiseCondition("weather", "rain")), "weather rain");
        ok(cond("weather", "snow").type().equals("weather") && cond("weather", "clear").value().equals("clear"), "weather snow/clear");
        ok(parseFails("weather", "storm") && parseFails("weather", "RAIN"), "weather rejects other values");
        ok(cond("time", "dawn").value().equals("dawn") && cond("time", "dusk").value().equals("dusk") && cond("time", "night").value().equals("night"), "time values");
        ok(parseFails("time", "day") && parseFails("time", "noon"), "time rejects day/noon");
        ok(cond("place", "0").value().equals("0") && cond("place", "2030646").value().equals("2030646") && cond("place", "9223372036854775807").value().equals("9223372036854775807"), "place keys");
        ok(parseFails("place", "-1") && parseFails("place", "p1") && parseFails("place", "12a") && parseFails("place", ""), "place rejects non-keys");
        ok(parseFails("place", "9223372036854775808") && parseFails("place", "12345678901234567890"), "place rejects overflow keys");
        ok(cond("item", "minecraft:apple").value().equals("minecraft:apple") && cond("item", "miao:red_flower").value().equals("miao:red_flower"), "item ids");
        ok(cond("item", "a.b-c:d/e.f_g").value().equals("a.b-c:d/e.f_g"), "item id full charset");
        ok(parseFails("item", "apple") && parseFails("item", "Minecraft:Apple") && parseFails("item", "minecraft:") && parseFails("item", ":apple") && parseFails("item", "minecraft:a b"), "item rejects malformed ids");
        ok(cond("return", "-").value().equals("-") && parseFails("return", "x") && parseFails("return", ""), "return accepts only dash");
        ok(parseFails("other", "rain") && parseFails(null, "rain") && parseFails("weather", null) && parseFails(null, null), "unknown type and nulls");
        ok(!PromiseCondition.parse("weather", "rain").get().equals(new PromiseCondition("time", "rain")), "type is part of equality");

        // ---- 2. fits ----
        ok(cond("weather", "rain").fits(PromiseCategory.DO_TOGETHER) && cond("time", "night").fits(PromiseCategory.DO_TOGETHER), "DO_TOGETHER fits weather/time");
        ok(!cond("place", "0").fits(PromiseCategory.DO_TOGETHER) && !cond("item", "minecraft:apple").fits(PromiseCategory.DO_TOGETHER) && !cond("return", "-").fits(PromiseCategory.DO_TOGETHER), "DO_TOGETHER rejects others");
        ok(cond("place", "12").fits(PromiseCategory.GO_PLACE) && !cond("weather", "rain").fits(PromiseCategory.GO_PLACE) && !cond("return", "-").fits(PromiseCategory.GO_PLACE), "GO_PLACE fits place only");
        ok(cond("item", "minecraft:apple").fits(PromiseCategory.GIVE_ITEM) && !cond("place", "1").fits(PromiseCategory.GIVE_ITEM), "GIVE_ITEM fits item only");
        ok(cond("return", "-").fits(PromiseCategory.WAIT_RETURN) && !cond("item", "minecraft:apple").fits(PromiseCategory.WAIT_RETURN), "WAIT_RETURN fits return only");
        ok(!cond("weather", "rain").fits(null), "fits null category is false");

        // ---- 3. propose ----
        var book = new CompoundTag();
        ok(PromiseBook.active(book).isEmpty() && PromiseBook.history(book).isEmpty(), "empty book reads empty");
        ok(PromiseBook.active(null).isEmpty() && PromiseBook.history(null).isEmpty() && PromiseBook.expire(null, 1).isEmpty(), "null book is safe");
        ok(PromiseBook.propose(book, PromiseParty.OWNER, PromiseCategory.DO_TOGETHER, cond("item", "minecraft:apple"), 3, 100, false).isEmpty(), "mismatched condition rejected");
        ok(PromiseBook.propose(null, PromiseParty.OWNER, PromiseCategory.DO_TOGETHER, cond("weather", "rain"), 3, 100, false).isEmpty(), "null book propose empty");
        ok(PromiseBook.active(book).isEmpty() && !book.contains("promises"), "failed propose does not touch book");

        long now = 1000;
        var first = PromiseBook.propose(book, PromiseParty.OWNER, PromiseCategory.DO_TOGETHER, cond("weather", "rain"), 3, now, false).orElseThrow();
        ok(first.threadId() == 1, "threadId starts at 1");
        ok(first.by() == PromiseParty.OWNER && first.category() == PromiseCategory.DO_TOGETHER && first.condition().equals(cond("weather", "rain")), "fields copied");
        ok(first.createdAt() == now && first.activeFrom() == now && first.deadline() == now + 3 * 24000L, "times for condition-not-true");
        ok(first.state() == PromiseState.PROPOSED && first.progressTicks() == 0 && first.resolvedAt() == 0, "proposed defaults");
        var trueNow = PromiseBook.propose(book, PromiseParty.MAID, PromiseCategory.DO_TOGETHER, cond("time", "dusk"), 2, 2000, true).orElseThrow();
        ok(trueNow.threadId() == 2 && trueNow.activeFrom() == 3200, "DO_TOGETHER true now waits 1200 ticks");
        ok(trueNow.by() == PromiseParty.MAID, "by MAID");
        ok(PromiseBook.active(book).size() == 1 && PromiseBook.active(book).get(0).threadId() == 2, "new PROPOSED replaced the old one");
        ok(PromiseBook.history(book).size() == 1 && PromiseBook.history(book).get(0).threadId() == 1, "old PROPOSED moved to history");
        ok(PromiseBook.history(book).get(0).state() == PromiseState.CANCELLED && PromiseBook.history(book).get(0).resolvedAt() == 2000, "old PROPOSED is CANCELLED at the new propose time");
        var giftNow = PromiseBook.propose(book, PromiseParty.OWNER, PromiseCategory.GIVE_ITEM, cond("item", "minecraft:apple"), 2, 3000, true).orElseThrow();
        ok(giftNow.activeFrom() == 3000, "only DO_TOGETHER gets the 1200 tick delay");
        ok(PromiseBook.active(book).size() == 1 && PromiseBook.active(book).get(0).threadId() == 3, "still a single PROPOSED in active");
        ok(PromiseBook.history(book).size() == 2 && PromiseBook.history(book).get(1).threadId() == 2 && PromiseBook.history(book).get(1).state() == PromiseState.CANCELLED, "second superseded PROPOSED is CANCELLED");

        var clampBook = new CompoundTag();
        var shortP = PromiseBook.propose(clampBook, PromiseParty.OWNER, PromiseCategory.WAIT_RETURN, cond("return", "-"), 0, 10, false).orElseThrow();
        ok(shortP.deadline() == 10 + 24000, "days clamped up to 1");
        ok(PromiseBook.resolve(clampBook, shortP.threadId(), PromiseState.CANCELLED, 20), "cleanup short");
        var longP = PromiseBook.propose(clampBook, PromiseParty.OWNER, PromiseCategory.GO_PLACE, cond("place", "77"), 99, 10, false).orElseThrow();
        ok(longP.deadline() == 10 + 7 * 24000L, "days clamped down to 7");
        ok(PromiseBook.resolve(clampBook, longP.threadId(), PromiseState.CANCELLED, 20), "cleanup long");

        // active cap 6
        var capBook = new CompoundTag();
        for (int i = 0; i < 6; i++) {
            PromiseBook.propose(capBook, PromiseParty.OWNER, PromiseCategory.GIVE_ITEM, cond("item", "minecraft:stone"), 3, 100 + i, false).orElseThrow();
            ok(PromiseBook.confirm(capBook, i + 1, 110 + i), "confirm cap promise " + (i + 1));
        }
        ok(PromiseBook.active(capBook).size() == 6, "six active promises allowed");
        ok(PromiseBook.propose(capBook, PromiseParty.OWNER, PromiseCategory.GIVE_ITEM, cond("item", "minecraft:apple"), 3, 200, false).isEmpty(), "seventh open promise rejected");
        ok(PromiseBook.active(capBook).size() == 6 && PromiseBook.history(capBook).isEmpty(), "rejected promise leaves state untouched");

        // ---- 4. confirm ----
        var confirmBook = new CompoundTag();
        var c1 = PromiseBook.propose(confirmBook, PromiseParty.OWNER, PromiseCategory.GIVE_ITEM, cond("item", "minecraft:bread"), 3, 5000, false).orElseThrow();
        ok(PromiseBook.confirm(confirmBook, c1.threadId(), 5000 + 1200), "confirm allowed at exact window edge");
        ok(PromiseBook.active(confirmBook).get(0).state() == PromiseState.ACTIVE, "confirmed is ACTIVE");
        ok(!PromiseBook.confirm(confirmBook, c1.threadId(), 5100), "confirm ACTIVE returns false");
        var c2 = PromiseBook.propose(confirmBook, PromiseParty.OWNER, PromiseCategory.GIVE_ITEM, cond("item", "minecraft:bread"), 3, 6000, false).orElseThrow();
        ok(!PromiseBook.confirm(confirmBook, c2.threadId(), 6000 + 1201), "confirm after window returns false");
        ok(PromiseBook.active(confirmBook).stream().noneMatch(p -> p.threadId() == c2.threadId()), "timed-out PROPOSED leaves active");
        ok(PromiseBook.history(confirmBook).stream().anyMatch(p -> p.threadId() == c2.threadId() && p.state() == PromiseState.CANCELLED && p.resolvedAt() == 7201), "timed-out PROPOSED recorded CANCELLED");
        ok(!PromiseBook.confirm(confirmBook, 999, 6000), "confirm unknown id false");

        // ---- 5. decline ----
        var c3 = PromiseBook.propose(confirmBook, PromiseParty.MAID, PromiseCategory.DO_TOGETHER, cond("weather", "snow"), 3, 8000, false).orElseThrow();
        ok(PromiseBook.decline(confirmBook, c3.threadId(), 8100), "decline PROPOSED true");
        ok(PromiseBook.history(confirmBook).stream().anyMatch(p -> p.threadId() == c3.threadId() && p.state() == PromiseState.DECLINED && p.resolvedAt() == 8100), "declined goes to history");
        ok(!PromiseBook.decline(confirmBook, c3.threadId(), 8200) && !PromiseBook.decline(confirmBook, c1.threadId(), 8200), "decline only works on PROPOSED");

        // ---- 6. addProgress ----
        var progBook = new CompoundTag();
        var tog = PromiseBook.propose(progBook, PromiseParty.OWNER, PromiseCategory.DO_TOGETHER, cond("weather", "rain"), 3, 10000, true).orElseThrow();
        ok(PromiseBook.confirm(progBook, tog.threadId(), 10100), "confirm together");
        ok(!PromiseBook.addProgress(progBook, tog.threadId(), 20, 11199), "progress blocked before activeFrom");
        ok(PromiseBook.active(progBook).get(0).progressTicks() == 0, "blocked progress did not accumulate");
        ok(!PromiseBook.addProgress(progBook, tog.threadId(), 20, 11200), "first allowed chunk not reaching threshold");
        ok(PromiseBook.active(progBook).get(0).progressTicks() == 20, "progress accumulates after activeFrom");
        ok(!PromiseBook.addProgress(progBook, tog.threadId(), 0, 11220) && !PromiseBook.addProgress(progBook, tog.threadId(), -5, 11220), "non-positive ticks ignored");
        ok(PromiseBook.active(progBook).get(0).progressTicks() == 20, "non-positive ticks did not change progress");
        for (int i = 0; i < 28; i++) ok(!PromiseBook.addProgress(progBook, tog.threadId(), 20, 11240 + i * 20L), "progress step " + i);
        ok(PromiseBook.active(progBook).get(0).progressTicks() == 580, "580 after 29 chunks");
        ok(PromiseBook.addProgress(progBook, tog.threadId(), 20, 12000), "600 reaches DO_TOGETHER threshold");
        ok(PromiseBook.active(progBook).get(0).state() == PromiseState.ACTIVE, "reaching threshold does not auto-resolve");
        ok(PromiseBook.addProgress(progBook, tog.threadId(), 999, 12020) && PromiseBook.active(progBook).get(0).progressTicks() == 600, "progress capped at threshold");

        var waitP = PromiseBook.propose(progBook, PromiseParty.OWNER, PromiseCategory.WAIT_RETURN, cond("return", "-"), 3, 13000, false).orElseThrow();
        ok(!PromiseBook.addProgress(progBook, waitP.threadId(), 1, 13100), "PROPOSED rejects progress");
        ok(PromiseBook.confirm(progBook, waitP.threadId(), 13100), "confirm wait");
        ok(!PromiseBook.addProgress(progBook, waitP.threadId(), 1, 13100), "WAIT_RETURN first step not yet kept");
        ok(PromiseBook.addProgress(progBook, waitP.threadId(), 1, 13200), "WAIT_RETURN second step reaches threshold 2");
        var placeP = PromiseBook.propose(progBook, PromiseParty.OWNER, PromiseCategory.GO_PLACE, cond("place", "42"), 3, 14000, false).orElseThrow();
        PromiseBook.confirm(progBook, placeP.threadId(), 14000);
        ok(PromiseBook.addProgress(progBook, placeP.threadId(), 1, 14100), "GO_PLACE threshold is 1");
        var giftP = PromiseBook.propose(progBook, PromiseParty.OWNER, PromiseCategory.GIVE_ITEM, cond("item", "minecraft:apple"), 3, 15000, false).orElseThrow();
        PromiseBook.confirm(progBook, giftP.threadId(), 15000);
        ok(PromiseBook.addProgress(progBook, giftP.threadId(), 5, 15100), "GIVE_ITEM threshold is 1 and single event settles progress");
        ok(PromiseBook.threshold(PromiseCategory.DO_TOGETHER) == 600 && PromiseBook.threshold(PromiseCategory.WAIT_RETURN) == 2 && PromiseBook.threshold(PromiseCategory.GO_PLACE) == 1 && PromiseBook.threshold(PromiseCategory.GIVE_ITEM) == 1 && PromiseBook.threshold(null) == 1, "threshold table");
        ok(!PromiseBook.addProgress(progBook, 999, 10, 16000), "progress on unknown id false");

        // ---- 7. resolve ----
        var resBook = new CompoundTag();
        var r1 = PromiseBook.propose(resBook, PromiseParty.OWNER, PromiseCategory.GO_PLACE, cond("place", "1"), 3, 100, false).orElseThrow();
        ok(!PromiseBook.resolve(resBook, r1.threadId(), PromiseState.KEPT, 200), "PROPOSED cannot be KEPT");
        ok(!PromiseBook.resolve(resBook, r1.threadId(), PromiseState.DECLINED, 200) && !PromiseBook.resolve(resBook, r1.threadId(), PromiseState.PROPOSED, 200) && !PromiseBook.resolve(resBook, r1.threadId(), PromiseState.ACTIVE, 200), "invalid end states rejected");
        ok(PromiseBook.resolve(resBook, r1.threadId(), PromiseState.CANCELLED, 200), "PROPOSED can be CANCELLED");
        ok(PromiseBook.active(resBook).isEmpty() && PromiseBook.history(resBook).get(0).resolvedAt() == 200, "resolved PROPOSED moved to history with resolvedAt");
        ok(!PromiseBook.resolve(resBook, r1.threadId(), PromiseState.KEPT, 300), "history entries cannot resolve again");
        var r2 = PromiseBook.propose(resBook, PromiseParty.OWNER, PromiseCategory.GO_PLACE, cond("place", "2"), 3, 300, false).orElseThrow();
        PromiseBook.confirm(resBook, r2.threadId(), 300);
        ok(!PromiseBook.resolve(resBook, r2.threadId(), PromiseState.DECLINED, 400) && !PromiseBook.resolve(resBook, r2.threadId(), null, 400), "ACTIVE cannot be DECLINED or null");
        ok(PromiseBook.resolve(resBook, r2.threadId(), PromiseState.KEPT, 500), "ACTIVE can be KEPT");
        ok(PromiseBook.history(resBook).stream().anyMatch(p -> p.threadId() == r2.threadId() && p.state() == PromiseState.KEPT && p.resolvedAt() == 500), "KEPT recorded in history");
        var r3 = PromiseBook.propose(resBook, PromiseParty.MAID, PromiseCategory.GO_PLACE, cond("place", "3"), 3, 600, false).orElseThrow();
        PromiseBook.confirm(resBook, r3.threadId(), 600);
        ok(PromiseBook.resolve(resBook, r3.threadId(), PromiseState.LAPSED, 700), "ACTIVE can be LAPSED");
        var r4 = PromiseBook.propose(resBook, PromiseParty.MAID, PromiseCategory.GO_PLACE, cond("place", "4"), 3, 800, false).orElseThrow();
        PromiseBook.confirm(resBook, r4.threadId(), 800);
        ok(PromiseBook.resolve(resBook, r4.threadId(), PromiseState.CANCELLED, 900), "ACTIVE can be CANCELLED");
        ok(PromiseBook.active(resBook).isEmpty() && PromiseBook.history(resBook).size() == 4, "all resolved into history");
        ok(!PromiseBook.resolve(resBook, 999, PromiseState.KEPT, 1000), "resolve unknown id false");

        // ---- 8. expire ----
        var expBook = new CompoundTag();
        var eActive = PromiseBook.propose(expBook, PromiseParty.OWNER, PromiseCategory.GIVE_ITEM, cond("item", "minecraft:apple"), 1, 1000, false).orElseThrow();
        PromiseBook.confirm(expBook, eActive.threadId(), 1000);
        var eProposed = PromiseBook.propose(expBook, PromiseParty.OWNER, PromiseCategory.GIVE_ITEM, cond("item", "minecraft:bread"), 1, 1000, false).orElseThrow();
        ok(PromiseBook.expire(expBook, 1000 + 1200).isEmpty(), "nothing expires at the exact boundaries");
        ok(PromiseBook.active(expBook).size() == 2, "both still open at boundary");
        var changed = PromiseBook.expire(expBook, 1000 + 1201);
        ok(changed.size() == 1 && changed.get(0).threadId() == eProposed.threadId() && changed.get(0).state() == PromiseState.CANCELLED, "PROPOSED beyond window expires CANCELLED");
        ok(PromiseBook.active(expBook).size() == 1 && PromiseBook.active(expBook).get(0).threadId() == eActive.threadId(), "ACTIVE stays before deadline");
        ok(PromiseBook.expire(expBook, 1000 + 24000).isEmpty(), "ACTIVE not lapsed at exact deadline");
        changed = PromiseBook.expire(expBook, 1000 + 24001);
        ok(changed.size() == 1 && changed.get(0).threadId() == eActive.threadId() && changed.get(0).state() == PromiseState.LAPSED, "ACTIVE past deadline expires LAPSED");
        ok(PromiseBook.active(expBook).isEmpty() && PromiseBook.history(expBook).size() == 2, "expired entries are in history");
        ok(PromiseBook.expire(expBook, 1000 + 50000).isEmpty(), "second expire changes nothing");

        // ---- 9. bounds: 30 propose + resolve keeps history at 24 and next monotonic ----
        var loopBook = new CompoundTag();
        int lastId = 0;
        boolean monotonic = true;
        for (int i = 0; i < 30; i++) {
            var p = PromiseBook.propose(loopBook, PromiseParty.OWNER, PromiseCategory.GO_PLACE, cond("place", String.valueOf(i)), 3, 1000 + i * 100L, false).orElseThrow();
            if (p.threadId() != lastId + 1) monotonic = false;
            lastId = p.threadId();
            PromiseBook.confirm(loopBook, p.threadId(), 1000 + i * 100L);
            ok(PromiseBook.resolve(loopBook, p.threadId(), PromiseState.KEPT, 1050 + i * 100L), "loop resolve " + i);
        }
        ok(monotonic && lastId == 30, "threadId monotonic 1..30");
        var loopHistory = PromiseBook.history(loopBook);
        ok(loopHistory.size() == PromiseBook.MAX_HISTORY, "history capped at 24");
        ok(loopHistory.get(0).threadId() == 7 && loopHistory.get(23).threadId() == 30, "oldest history entries dropped first");
        var afterLoop = PromiseBook.propose(loopBook, PromiseParty.OWNER, PromiseCategory.GO_PLACE, cond("place", "99"), 3, 9000, false).orElseThrow();
        ok(afterLoop.threadId() == 31, "next keeps increasing after history trimming");
        ok(PromiseBook.MAX_ACTIVE == 6 && PromiseBook.MAX_HISTORY == 24, "public bounds");

        // ---- 10. storage format ----
        var fmtBook = new CompoundTag();
        fmtBook.putString("other", "keep me");
        var fp = PromiseBook.propose(fmtBook, PromiseParty.MAID, PromiseCategory.DO_TOGETHER, cond("time", "dawn"), 2, 500, true).orElseThrow();
        ok(fmtBook.getString("other").equals("keep me"), "other book keys untouched");
        ok(fmtBook.contains("promises", Tag.TAG_COMPOUND), "promises is a compound");
        var root = fmtBook.getCompound("promises");
        ok(root.getInt("v") == 1 && root.getInt("next") == 2, "v and next stored");
        ok(root.getList("active", Tag.TAG_COMPOUND).size() == 1 && root.getList("history", Tag.TAG_COMPOUND).size() == 0, "active and history lists stored");
        var stored = root.getList("active", Tag.TAG_COMPOUND).getCompound(0);
        ok(stored.getInt("threadId") == 1 && stored.getString("by").equals("MAID") && stored.getString("category").equals("DO_TOGETHER"), "ids and enums stored as name()");
        ok(stored.getString("condType").equals("time") && stored.getString("condValue").equals("dawn"), "condition stored in condType/condValue");
        ok(stored.getLong("createdAt") == 500 && stored.getLong("activeFrom") == 1700 && stored.getLong("deadline") == 500 + 48000L && stored.getLong("resolvedAt") == 0, "time fields stored");
        ok(stored.getString("state").equals("PROPOSED") && stored.getInt("progressTicks") == 0, "state and progress stored");
        ok(fp.equals(PromiseBook.active(fmtBook).get(0)), "read back equals propose result");

        // ---- 11. tolerant reading, corrupt entries, read-only future version ----
        var corrupt = new CompoundTag();
        PromiseBook.propose(corrupt, PromiseParty.OWNER, PromiseCategory.GIVE_ITEM, cond("item", "minecraft:apple"), 3, 100, false);
        PromiseBook.confirm(corrupt, 1, 100);
        var croot = corrupt.getCompound("promises");
        var clist = croot.getList("active", Tag.TAG_COMPOUND);
        var unknownEnum = stored.copy(); unknownEnum.putString("category", "TELEPORT"); clist.add(unknownEnum);
        var missing = stored.copy(); missing.remove("deadline"); clist.add(missing);   // missing field
        var badCond = stored.copy(); badCond.putString("condValue", "storm"); clist.add(badCond);
        var emptyEntry = new CompoundTag(); clist.add(emptyEntry);   // empty compound: all fields missing
        var negativeId = stored.copy(); negativeId.putInt("threadId", -3); clist.add(negativeId);
        corrupt.getCompound("promises").put("active", clist);
        var validRead = PromiseBook.active(corrupt);
        ok(validRead.size() == 1 && validRead.get(0).threadId() == 1, "corrupt entries skipped, valid ones kept");
        var corruptHistory = corrupt.getCompound("promises").getList("history", Tag.TAG_COMPOUND);
        var badState = stored.copy(); badState.putString("state", "NOPE"); corruptHistory.add(badState);
        corrupt.getCompound("promises").put("history", corruptHistory);
        ok(PromiseBook.history(corrupt).isEmpty(), "corrupt history entry skipped");
        var nextAfterCorrupt = PromiseBook.propose(corrupt, PromiseParty.OWNER, PromiseCategory.GIVE_ITEM, cond("item", "minecraft:stone"), 3, 200, false).orElseThrow();
        ok(nextAfterCorrupt.threadId() == 2, "next survives corrupt entries");
        ok(PromiseBook.addProgress(corrupt, 1, 1, 300) && PromiseBook.resolve(corrupt, 1, PromiseState.KEPT, 400), "valid entry still writable");

        var wrongType = new CompoundTag();
        wrongType.putString("promises", "not a compound");
        ok(PromiseBook.active(wrongType).isEmpty(), "wrong tag type reads as empty");
        ok(PromiseBook.propose(wrongType, PromiseParty.OWNER, PromiseCategory.GIVE_ITEM, cond("item", "minecraft:apple"), 3, 1, false).isPresent(), "wrong tag type can be rewritten");

        var future = new CompoundTag();
        PromiseBook.propose(future, PromiseParty.OWNER, PromiseCategory.GIVE_ITEM, cond("item", "minecraft:apple"), 3, 100, false);
        PromiseBook.confirm(future, 1, 100);
        PromiseBook.propose(future, PromiseParty.OWNER, PromiseCategory.GO_PLACE, cond("place", "5"), 3, 200, false);
        future.getCompound("promises").putInt("v", 2);
        String before = future.getCompound("promises").toString();
        ok(PromiseBook.active(future).size() == 2 && PromiseBook.active(future).get(1).threadId() == 2, "v>1 still readable");
        ok(PromiseBook.propose(future, PromiseParty.OWNER, PromiseCategory.GIVE_ITEM, cond("item", "minecraft:apple"), 3, 300, false).isEmpty(), "v>1 propose returns empty");
        ok(!PromiseBook.confirm(future, 2, 300) && !PromiseBook.decline(future, 2, 300) && !PromiseBook.addProgress(future, 1, 5, 400) && !PromiseBook.resolve(future, 1, PromiseState.CANCELLED, 400) && PromiseBook.expire(future, 999999).isEmpty(), "v>1 every write refused");
        ok(future.getCompound("promises").toString().equals(before) && future.getCompound("promises").getInt("v") == 2, "v>1 tag byte-for-byte untouched");

        // ---- edge 1: clock going backwards ----
        var backBook = new CompoundTag();
        var bp = PromiseBook.propose(backBook, PromiseParty.OWNER, PromiseCategory.GIVE_ITEM, cond("item", "minecraft:apple"), 1, 50000, false).orElseThrow();
        PromiseBook.confirm(backBook, bp.threadId(), 50100);
        ok(PromiseBook.expire(backBook, 10).isEmpty() && PromiseBook.active(backBook).size() == 1, "clock rollback does not expire ACTIVE");
        ok(!PromiseBook.confirm(backBook, 999, -5) && PromiseBook.expire(backBook, -99999).isEmpty(), "negative times are safe");
        var backProposal = PromiseBook.propose(backBook, PromiseParty.OWNER, PromiseCategory.GO_PLACE, cond("place", "7"), 1, 60000, false).orElseThrow();
        ok(PromiseBook.expire(backBook, 10).isEmpty(), "clock rollback does not expire PROPOSED");
        ok(PromiseBook.confirm(backBook, backProposal.threadId(), 60100), "rollback does not break confirm");
        ok(!PromiseBook.confirm(backBook, backProposal.threadId() + 100, 60100), "rollback confirm unknown id safe");

        // ---- edge 3: NBT round trip ----
        var tripBook = new CompoundTag();
        PromiseBook.propose(tripBook, PromiseParty.OWNER, PromiseCategory.DO_TOGETHER, cond("weather", "snow"), 3, 7000, true);
        PromiseBook.propose(tripBook, PromiseParty.MAID, PromiseCategory.WAIT_RETURN, cond("return", "-"), 5, 8000, false);
        PromiseBook.confirm(tripBook, 2, 8100);
        PromiseBook.addProgress(tripBook, 2, 1, 8200);
        PromiseBook.decline(tripBook, 1, 8300);
        var copy = roundTrip(tripBook);
        ok(copy.getCompound("promises").toString().equals(tripBook.getCompound("promises").toString()), "NBT round trip preserves promises tag");
        ok(PromiseBook.active(copy).equals(PromiseBook.active(tripBook)) && PromiseBook.history(copy).equals(PromiseBook.history(tripBook)), "round trip lists equal");
        var postTrip = PromiseBook.propose(copy, PromiseParty.OWNER, PromiseCategory.GO_PLACE, cond("place", "3"), 3, 9000, false).orElseThrow();
        ok(postTrip.threadId() == 3, "next survives round trip");

        // ---- performance: 1000 operations over a full book stay well under budget ----
        var perfBook = new CompoundTag();
        for (int i = 0; i < 5; i++) {
            PromiseBook.propose(perfBook, PromiseParty.OWNER, PromiseCategory.GO_PLACE, cond("place", String.valueOf(i)), 3, 100 + i, false);
            PromiseBook.confirm(perfBook, i + 1, 100 + i);
        }
        for (int i = 5; i < 29; i++) {
            PromiseBook.propose(perfBook, PromiseParty.OWNER, PromiseCategory.GO_PLACE, cond("place", String.valueOf(i)), 3, 100 + i, false);
            PromiseBook.confirm(perfBook, i + 1, 100 + i);
            PromiseBook.resolve(perfBook, i + 1, PromiseState.KEPT, 200 + i);
        }
        PromiseBook.propose(perfBook, PromiseParty.OWNER, PromiseCategory.GO_PLACE, cond("place", "50"), 3, 500, false);
        // Warm up JIT, then take the best average of three 1000-op batches so host CPU load cannot turn this into a flaky failure.
        for (int i = 0; i < 500; i++) {
            PromiseBook.active(perfBook);
            PromiseBook.addProgress(perfBook, 1, 1, 600 + i);
            PromiseBook.expire(perfBook, 600 + i);
        }
        double perOpMs = Double.MAX_VALUE;
        for (int batch = 0; batch < 3; batch++) {
            long start = System.nanoTime();
            for (int i = 0; i < 1000; i++) {
                PromiseBook.active(perfBook);
                PromiseBook.addProgress(perfBook, 1, 1, 600 + i);
                PromiseBook.expire(perfBook, 600 + i);
            }
            perOpMs = Math.min(perOpMs, (System.nanoTime() - start) / 1_000_000.0 / 1000.0);
        }
        ok(perOpMs < 0.05, "single operation within 0.05 ms budget (best of 3 batches), was " + perOpMs);

        System.out.println("PromiseBook: " + checks + " assertions passed; condition parse/fits, propose/confirm/decline, progress thresholds, resolve, expire, caps, storage, tolerance, read-only v>1; 1000 ops avg " + String.format("%.4f", perOpMs) + " ms");
    }
}
