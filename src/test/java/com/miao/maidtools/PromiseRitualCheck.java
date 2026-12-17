package com.miao.maidtools;

import com.miao.maidtools.promise.PromiseCondition;
import com.miao.maidtools.promise.PromiseRitual;
import com.miao.maidtools.promise.PromiseRitual.AbortReason;
import com.miao.maidtools.promise.PromiseRitual.Phase;
import com.miao.maidtools.promise.PromiseRitual.Trigger;
import com.miao.maidtools.promise.PromiseText;
import java.util.List;

public class PromiseRitualCheck {
    private static int checks = 0;

    private static void ok(boolean condition, String what) {
        checks++;
        if (!condition) throw new AssertionError(what);
    }

    private static PromiseRitual.Observation obs(boolean ownerReady, double dist, boolean maidReady,
                                                 String block, boolean atSide, boolean holds) {
        return new PromiseRitual.Observation(ownerReady, dist, maidReady, block, atSide, holds);
    }

    private static PromiseRitual.Observation hold() {
        return obs(true, 2.0, true, "", true, true);
    }

    private static boolean has(List<PromiseRitual.Event> events, Class<?> type) {
        for (PromiseRitual.Event e : events) if (type.isInstance(e)) return true;
        return false;
    }

    private static PromiseRitual.Beat beat(List<PromiseRitual.Event> events, int n) {
        for (PromiseRitual.Event e : events) {
            if (e instanceof PromiseRitual.Beat b && b.n() == n) return b;
        }
        return null;
    }

    private static PromiseRitual.Abort abort(List<PromiseRitual.Event> events) {
        for (PromiseRitual.Event e : events) if (e instanceof PromiseRitual.Abort a) return a;
        return null;
    }

    private static PromiseRitual.Pause pause(List<PromiseRitual.Event> events) {
        for (PromiseRitual.Event e : events) if (e instanceof PromiseRitual.Pause p) return p;
        return null;
    }

    private static PromiseRitual.Progress progress(List<PromiseRitual.Event> events) {
        for (PromiseRitual.Event e : events) if (e instanceof PromiseRitual.Progress p) return p;
        return null;
    }

    public static void main(String[] args) {
        // ---- 1. normal OWNER completion: beat ticks (hold+20/220/420), 30 progress writes, done at 600 ----
        PromiseRitual normal = new PromiseRitual(Trigger.OWNER);
        List<PromiseRitual.Event> first = normal.tick(hold());
        ok(normal.phase() == Phase.HOLD, "owner enters hold immediately at side");
        ok(has(first, PromiseRitual.HoldStart.class), "hold start event");
        ok(beat(first, 1) == null, "beat 1 is delayed after hold entry (OWNER)");
        ok(normal.holdTicks() == 0, "hold tick 0 after entry");
        int progressEvents = 0;
        int progressTicks = 0;
        int beat1At = -1, beat2At = -1, beat3At = -1, doneAt = -1;
        for (int t = 1; t <= 600; t++) {
            List<PromiseRitual.Event> events = normal.tick(hold());
            PromiseRitual.Progress p = progress(events);
            if (p != null) {
                progressEvents++;
                progressTicks += p.ticks();
                ok(t % 20 == 0, "progress only every 20 ticks, got " + t);
                ok(p.ticks() == 20, "progress delta is 20");
            }
            if (beat(events, 1) != null) beat1At = t;
            if (beat(events, 2) != null) beat2At = t;
            if (beat(events, 3) != null) beat3At = t;
            if (has(events, PromiseRitual.Done.class)) doneAt = t;
            if (t < 600) {
                ok(!has(events, PromiseRitual.Done.class), "not done early at " + t);
                ok(normal.phase() == Phase.HOLD, "still holding at " + t);
            }
        }
        ok(beat1At == 20, "OWNER beat 1 at hold+20, got " + beat1At);
        ok(beat2At == 220, "OWNER beat 2 at hold+220, got " + beat2At);
        ok(beat3At == 420, "OWNER beat 3 at hold+420, got " + beat3At);
        ok(doneAt == 600, "done at hold tick 600, got " + doneAt);
        ok(progressEvents == 30, "30 progress writes, got " + progressEvents);
        ok(progressTicks == 600, "600 total progress ticks, got " + progressTicks);
        ok(normal.progressWrites() == 30, "progress write counter");
        ok(normal.phase() == Phase.DONE && normal.terminal(), "normal done terminal");
        ok(normal.tick(hold()).isEmpty(), "terminal returns no events");

        // ---- 2. INVITE approach -> invite -> hold (delayed beat 1 at hold+60; beats +60/260/460) ----
        PromiseRitual invite = new PromiseRitual(Trigger.INVITE);
        List<PromiseRitual.Event> approaching = invite.tick(obs(true, 4.0, true, "", false, true));
        ok(approaching.isEmpty() && invite.phase() == Phase.APPROACH, "invite approaches silently");
        List<PromiseRitual.Event> arrived = invite.tick(obs(true, 2.0, true, "", true, true));
        ok(has(arrived, PromiseRitual.Invite.class), "invite event on arrival");
        ok(has(arrived, PromiseRitual.HoldStart.class), "invite enters hold when owner close");
        ok(beat(arrived, 1) == null && invite.invited(), "invite does not play beat 1 on the invite tick");
        ok(invite.firstBeatTick() == 60, "invite first beat delay is 60");
        int invBeat1 = -1, invBeat2 = -1, invBeat3 = -1, invDone = -1, repeatInvites = 0;
        for (int t = 1; t <= 600; t++) {
            List<PromiseRitual.Event> events = invite.tick(hold());
            if (has(events, PromiseRitual.Invite.class)) repeatInvites++;
            if (beat(events, 1) != null) invBeat1 = t;
            if (beat(events, 2) != null) invBeat2 = t;
            if (beat(events, 3) != null) invBeat3 = t;
            if (has(events, PromiseRitual.Done.class)) invDone = t;
        }
        ok(repeatInvites == 0, "INVITE event is emitted only once, not repeated with the beats");
        ok(invBeat1 == 60, "INVITE beat 1 at hold+60, got " + invBeat1);
        ok(invBeat2 == 260, "INVITE beat 2 at hold+260, got " + invBeat2);
        ok(invBeat3 == 460, "INVITE beat 3 at hold+460, got " + invBeat3);
        ok(invDone == 600, "INVITE still done at hold+600, got " + invDone);
        ok(invite.holdTicks() == 600 && invite.phase() == Phase.DONE, "INVITE holds 600 ticks total");

        // ---- T-M1-14a: invite bubble line + one-time chat hint ----
        PromiseCondition rainCond = PromiseCondition.parse("weather", "rain").orElseThrow();
        ok(PromiseText.inviteHint().equals("（站到她身边就开始；说“下次吧”可以作罢）"), "invite chat hint exact");
        ok(PromiseText.inviteChatLine("新春酒狐", rainCond).equals("[新春酒狐] 说好一起看雨的，就是现在！（站到她身边就开始；说“下次吧”可以作罢）"),
                "invite chat line has maid name, invite line and hint");
        ok(!PromiseText.inviteLine(rainCond).contains("站到她身边"), "bubble invite line stays clean without the chat hint");
        ok(PromiseText.inviteChatLine("  ", null).equals("[女仆] 说好的事，就是现在！（站到她身边就开始；说“下次吧”可以作罢）"),
                "invite chat line handles blank name and null condition");

        // ---- 3. invite timeout after 1200 ticks ----
        PromiseRitual inviteWait = new PromiseRitual(Trigger.INVITE);
        List<PromiseRitual.Event> invited = inviteWait.tick(obs(true, 10.0, true, "", true, true));
        ok(has(invited, PromiseRitual.Invite.class), "invite emitted at side regardless of distance in pure input");
        ok(!has(invited, PromiseRitual.HoldStart.class) && inviteWait.phase() == Phase.APPROACH, "waits for owner to approach");
        boolean timedOut = false;
        for (int t = 1; t <= 1200; t++) {
            List<PromiseRitual.Event> events = inviteWait.tick(obs(true, 10.0, true, "", true, true));
            PromiseRitual.Abort a = abort(events);
            if (a != null) {
                timedOut = true;
                ok(a.reason() == AbortReason.INVITE_TIMEOUT, "invite timeout reason");
                ok(t == 1200, "invite timeout at 1200 ticks, got " + t);
                break;
            }
        }
        ok(timedOut && inviteWait.phase() == Phase.ABORTED, "invite timeout aborts");

        // ---- 4. pause/resume keeps hold progress and does not accumulate paused ticks ----
        PromiseRitual paused = new PromiseRitual(Trigger.OWNER);
        paused.tick(hold());
        for (int i = 0; i < 100; i++) paused.tick(hold());
        ok(paused.holdTicks() == 100, "100 held ticks before pause");
        for (int i = 0; i < 10; i++) {
            List<PromiseRitual.Event> events = paused.tick(obs(true, 9.0, true, "", false, true));
            if (i == 0) {
                PromiseRitual.Pause p = pause(events);
                ok(p != null && "distance".equals(p.reason()), "distance pause event");
            } else {
                ok(events.isEmpty(), "paused ticks produce no hold events");
            }
        }
        ok(paused.phase() == Phase.PAUSED, "phase paused");
        ok(paused.holdTicks() == 100, "hold progress frozen while paused");
        ok(paused.pausedTicks() == 10, "paused ticks counted");
        List<PromiseRitual.Event> resumed = paused.tick(hold());
        ok(has(resumed, PromiseRitual.Resume.class), "resume event");
        ok(paused.phase() == Phase.HOLD && paused.holdTicks() == 101, "resume advances hold tick immediately");
        int resumedBeat2 = -1, resumedBeat3 = -1, resumedDone = -1;
        for (int t = 102; t <= 600; t++) {
            List<PromiseRitual.Event> events = paused.tick(hold());
            if (beat(events, 2) != null) resumedBeat2 = t;
            if (beat(events, 3) != null) resumedBeat3 = t;
            if (has(events, PromiseRitual.Done.class)) resumedDone = t;
        }
        ok(resumedBeat2 == 220, "beat 2 still at absolute hold tick 220, got " + resumedBeat2);
        ok(resumedBeat3 == 420, "beat 3 still at absolute hold tick 420, got " + resumedBeat3);
        ok(resumedDone == 600, "done still at absolute hold tick 600, got " + resumedDone);

        // ---- 5. pause timeout after more than 1200 paused ticks ----
        PromiseRitual pauseOut = new PromiseRitual(Trigger.OWNER);
        pauseOut.tick(hold());
        boolean pauseAborted = false;
        for (int t = 1; t <= 1201; t++) {
            List<PromiseRitual.Event> events = pauseOut.tick(obs(true, 9.0, true, "", false, true));
            PromiseRitual.Abort a = abort(events);
            if (a != null) {
                pauseAborted = true;
                ok(a.reason() == AbortReason.PAUSE_TIMEOUT, "pause timeout reason");
                ok(t == 1201, "pause timeout after >1200, got " + t);
                break;
            }
        }
        ok(pauseAborted, "pause timeout aborts");

        // ---- 6. condition lost: abort during approach, pause during hold ----
        PromiseRitual lostApproach = new PromiseRitual(Trigger.OWNER);
        PromiseRitual.Abort lostA = abort(lostApproach.tick(obs(true, 5.0, true, "", false, false)));
        ok(lostA != null && lostA.reason() == AbortReason.CONDITION_LOST, "condition lost during approach aborts");
        PromiseRitual lostHold = new PromiseRitual(Trigger.OWNER);
        lostHold.tick(hold());
        List<PromiseRitual.Event> lostPause = lostHold.tick(obs(true, 2.0, true, "", true, false));
        PromiseRitual.Pause lp = pause(lostPause);
        ok(lp != null && "condition".equals(lp.reason()) && lostHold.phase() == Phase.PAUSED,
                "condition lost during hold pauses");
        ok(lostHold.holdTicks() == 0, "condition-lost pause does not advance hold");
        boolean lostTimeout = false;
        for (int t = 1; t <= 1201; t++) {
            PromiseRitual.Abort a = abort(lostHold.tick(obs(true, 2.0, true, "", true, false)));
            if (a != null) {
                lostTimeout = a.reason() == AbortReason.PAUSE_TIMEOUT;
                break;
            }
        }
        ok(lostTimeout, "condition-lost pause eventually times out");

        // ---- 7. approach timeout at 400 ticks ----
        PromiseRitual slow = new PromiseRitual(Trigger.OWNER);
        boolean slowAborted = false;
        for (int t = 1; t <= 400; t++) {
            List<PromiseRitual.Event> events = slow.tick(obs(true, 5.0, true, "", false, true));
            PromiseRitual.Abort a = abort(events);
            if (t < 400) ok(a == null, "no approach timeout before 400 at " + t);
            if (a != null) {
                slowAborted = a.reason() == AbortReason.APPROACH_TIMEOUT;
                ok(t == 400, "approach timeout at tick 400, got " + t);
            }
        }
        ok(slowAborted && slow.phase() == Phase.ABORTED, "approach timeout aborts at 400");

        // ---- 8. other abort reasons ----
        PromiseRitual ownerGone = new PromiseRitual(Trigger.OWNER);
        PromiseRitual.Abort og = abort(ownerGone.tick(obs(false, Double.POSITIVE_INFINITY, true, "", false, false)));
        ok(og != null && og.reason() == AbortReason.OWNER_GONE && "owner_gone".equals(og.detail()), "owner gone aborts");
        PromiseRitual tooFar = new PromiseRitual(Trigger.OWNER);
        PromiseRitual.Abort tf = abort(tooFar.tick(obs(true, 24.1, true, "", false, true)));
        ok(tf != null && tf.reason() == AbortReason.TOO_FAR, "beyond 24 blocks aborts");
        PromiseRitual exactlyFar = new PromiseRitual(Trigger.OWNER);
        ok(abort(exactlyFar.tick(obs(true, 24.0, true, "", false, true))) == null, "exactly 24 blocks not aborted");

        for (String block : new String[]{"hurt", "sleeping", "leashed", "sitting", "busy"}) {
            PromiseRitual blocked = new PromiseRitual(Trigger.OWNER);
            PromiseRitual.Abort b = abort(blocked.tick(obs(true, 2.0, false, block, true, true)));
            ok(b != null && b.reason() == AbortReason.MAID_BLOCKED && block.equals(b.detail()),
                    "maid block aborts: " + block);
        }

        PromiseRitual dismiss = new PromiseRitual(Trigger.INVITE);
        dismiss.tick(obs(true, 4.0, true, "", false, true));
        List<PromiseRitual.Event> dismissed = dismiss.dismiss("declined");
        PromiseRitual.Abort d = abort(dismissed);
        ok(d != null && d.reason() == AbortReason.DISMISSED && "declined".equals(d.detail()), "dismiss aborts");
        ok(dismiss.phase() == Phase.ABORTED && dismiss.dismiss(null).isEmpty(), "terminal dismiss ignored");

        PromiseRitual forced = new PromiseRitual(Trigger.OWNER);
        forced.tick(hold());
        PromiseRitual.Abort gone = abort(forced.forceAbort(AbortReason.PROMISE_GONE, "promise_gone"));
        ok(gone != null && gone.reason() == AbortReason.PROMISE_GONE, "promise gone force abort");
        ok("promise_gone".equals(PromiseRitual.logReason(gone)), "log reason uses detail");
        ok("owner_gone".equals(PromiseRitual.logReason(og)), "log reason owner gone");
        ok(PromiseRitual.logReason(null).equals("unknown"), "null abort log reason fallback");

        // ---- 9. 10000 steps performance (<= 0.05 ms per step) ----
        for (int warm = 0; warm < 2000; warm++) perfStep();
        long start = System.nanoTime();
        for (int i = 0; i < 10000; i++) perfStep();
        long elapsed = System.nanoTime() - start;
        double msPerStep = elapsed / 1_000_000.0 / 10000.0;
        ok(msPerStep <= 0.05, "ritual decision <= 0.05 ms/step, got " + msPerStep);
        ok(true, "perf measured " + String.format(java.util.Locale.ROOT, "%.5f", msPerStep) + " ms/step");

        // ---- 10. constants and short-celebration duration bound (150-250 ticks) ----
        ok(PromiseRitual.APPROACH_TIMEOUT == 400, "approach timeout constant");
        ok(PromiseRitual.INVITE_TIMEOUT == 1200 && PromiseRitual.PAUSE_TIMEOUT == 1200, "invite/pause timeout constants");
        ok(PromiseRitual.HOLD_TICKS == 600 && PromiseRitual.PROGRESS_INTERVAL == 20, "hold progress constants");
        ok(PromiseRitual.INVITE_FIRST_BEAT == 60 && PromiseRitual.OWNER_FIRST_BEAT == 20 && PromiseRitual.BEAT_GAP == 200,
                "delayed and spaced beat constants");
        ok(new PromiseRitual(Trigger.OWNER).firstBeatTick() == 20, "OWNER first beat tick");
        ok(new PromiseRitual(Trigger.INVITE).firstBeatTick() == 60, "INVITE first beat tick");
        ok(PromiseRitual.PAUSE_DISTANCE == 8.0 && PromiseRitual.ABORT_DISTANCE == 24.0
                && PromiseRitual.INVITE_START_DISTANCE == 6.0, "distance constants");

        // ---- 11. ritual moment memories: only related ones, at most 2 ----
        List<String> recent = List.of(
                "主人送给我一份面包",
                "昨夜的雨下得很大",
                "出门时带了伞，回来还在下雨",
                "和主人说好的事做到了：一起看夜空",
                "主人夸今天的星星很好看",
                "约定兑现：晴天时一起晒太阳");
        List<String> rainMem = PromiseRitual.relevantMemories(recent, "rain", "下雨时一起看雨", 2);
        ok(rainMem.size() == 2 && rainMem.get(0).contains("雨") && rainMem.get(1).contains("雨"), "rain memories filtered");
        ok(PromiseRitual.relevantMemories(recent, "snow", "下雪时一起看雪", 2).isEmpty(), "no snow memory -> none");
        List<String> nightMem = PromiseRitual.relevantMemories(recent, "night", "一起看夜空", 2);
        ok(nightMem.size() == 2 && nightMem.get(0).contains("夜空") && nightMem.get(1).contains("星"), "night keywords");
        List<String> clearMem = PromiseRitual.relevantMemories(recent, "clear", "晴天时一起晒太阳", 5);
        ok(clearMem.size() == 1 && clearMem.get(0).contains("太阳"), "clear keywords, bread ignored");
        ok(PromiseRitual.relevantMemories(List.of("清晨很安静", "看日出的时候", "午后"), "dawn", "一起看日出", 2).size() == 2, "dawn keywords");
        ok(PromiseRitual.relevantMemories(List.of("黄昏的风", "看日落去", "正午"), "dusk", "一起看日落", 2).size() == 2, "dusk keywords");
        ok(PromiseRitual.relevantMemories(List.of("约定的事情：一起看焰火", "无关"), "other", "一起看焰火", 2).size() == 1,
                "agreed description matched when memory contains 约定");
        ok(PromiseRitual.relevantMemories(List.of("约定的事情：别的事"), "other", "一起看焰火", 2).isEmpty(),
                "agreed description mismatch is ignored");
        ok(PromiseRitual.relevantMemories(null, "rain", "", 2).isEmpty(), "null recent list");
        ok(!PromiseRitual.memoryRelevant(null, "rain", "") && !PromiseRitual.memoryRelevant("  ", "rain", ""),
                "blank memory ignored");

        System.out.println("PromiseRitualCheck OK: " + checks + " assertions");
    }

    private static PromiseRitual perfRitual;
    private static int perfTick;

    private static void perfStep() {
        if (perfRitual == null || perfRitual.terminal() || perfTick > 700) {
            perfRitual = new PromiseRitual(Trigger.OWNER);
            perfTick = 0;
        }
        PromiseRitual.Observation o = (perfTick % 137 == 0)
                ? obs(true, 9.0, true, "", false, true)
                : hold();
        perfRitual.tick(o);
        perfTick++;
    }
}
