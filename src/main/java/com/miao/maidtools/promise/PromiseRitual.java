package com.miao.maidtools.promise;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Pure state machine for a DO_TOGETHER promise ritual. It never touches entities: the runner feeds one
 * observation per tick and reacts to the returned events. All timing is in ticks.
 */
public final class PromiseRitual {
    public enum Trigger { INVITE, OWNER }
    public enum Phase { APPROACH, HOLD, PAUSED, DONE, ABORTED }
    public enum AbortReason {
        OWNER_GONE, TOO_FAR, MAID_BLOCKED, APPROACH_TIMEOUT, INVITE_TIMEOUT,
        PAUSE_TIMEOUT, CONDITION_LOST, DISMISSED, PROMISE_GONE
    }

    /** One tick of world observations. Distance is in blocks (may be +Infinity when the owner is gone). */
    public record Observation(boolean ownerReady, double distance, boolean maidReady, String maidBlock,
                              boolean atSide, boolean conditionHolds) {
        public Observation {
            maidBlock = maidBlock == null ? "" : maidBlock;
        }

        public static Observation of(boolean ownerReady, double distance, boolean maidReady, boolean atSide,
                                     boolean conditionHolds) {
            return new Observation(ownerReady, distance, maidReady, maidReady ? "" : "unavailable", atSide, conditionHolds);
        }
    }

    public interface Event {}

    public record Invite() implements Event {}
    public record HoldStart() implements Event {}
    public record Beat(int n) implements Event {}
    public record Progress(int ticks, int totalTicks) implements Event {}
    public record Pause(String reason) implements Event {}
    public record Resume() implements Event {}
    public record Done() implements Event {}
    public record Abort(AbortReason reason, String detail) implements Event {}

    public static final int APPROACH_TIMEOUT = 400;
    public static final int INVITE_TIMEOUT = 1200;
    public static final int PAUSE_TIMEOUT = 1200;
    public static final int HOLD_TICKS = 600;
    public static final int PROGRESS_INTERVAL = 20;
    public static final int INVITE_FIRST_BEAT = 60;
    public static final int OWNER_FIRST_BEAT = 20;
    public static final int BEAT_GAP = 200;
    public static final double PAUSE_DISTANCE = 8.0;
    public static final double ABORT_DISTANCE = 24.0;
    public static final double INVITE_START_DISTANCE = 6.0;

    private final Trigger trigger;
    private Phase phase = Phase.APPROACH;
    private int approachTicks;
    private boolean invited;
    private int inviteTicks;
    private int holdTicks;
    private int pausedTicks;
    private int progressWrites;
    private String pauseReason = "";

    public PromiseRitual(Trigger trigger) {
        this.trigger = trigger == null ? Trigger.OWNER : trigger;
    }

    public Trigger trigger() { return trigger; }
    public Phase phase() { return phase; }
    public int approachTicks() { return approachTicks; }
    public int holdTicks() { return holdTicks; }
    public int pausedTicks() { return pausedTicks; }
    public int progressWrites() { return progressWrites; }
    public boolean invited() { return invited; }
    public boolean terminal() { return phase == Phase.DONE || phase == Phase.ABORTED; }
    public String pauseReason() { return pauseReason; }

    public List<Event> tick(Observation obs) {
        if (terminal() || obs == null) return Collections.emptyList();
        List<Event> out = null;
        if (!obs.ownerReady()) return abort(out, AbortReason.OWNER_GONE, "owner_gone");
        if (!(obs.distance() <= ABORT_DISTANCE)) return abort(out, AbortReason.TOO_FAR, "too_far");
        if (!obs.maidReady()) {
            String detail = obs.maidBlock().isBlank() ? "unavailable" : obs.maidBlock();
            return abort(out, AbortReason.MAID_BLOCKED, detail);
        }
        if (phase == Phase.APPROACH) {
            if (!obs.conditionHolds()) return abort(out, AbortReason.CONDITION_LOST, "condition_lost");
            if (trigger == Trigger.INVITE) {
                if (!invited) {
                    if (obs.atSide()) {
                        invited = true;
                        inviteTicks = 0;
                        out = add(out, new Invite());
                        if (obs.distance() <= INVITE_START_DISTANCE) enterHold(out = ensure(out));
                        return out == null ? Collections.emptyList() : out;
                    }
                    approachTicks++;
                    if (approachTicks >= APPROACH_TIMEOUT) return abort(out, AbortReason.APPROACH_TIMEOUT, "approach_timeout");
                    return Collections.emptyList();
                }
                inviteTicks++;
                if (obs.distance() <= INVITE_START_DISTANCE) {
                    out = ensure(out);
                    enterHold(out);
                } else if (inviteTicks >= INVITE_TIMEOUT) {
                    return abort(out, AbortReason.INVITE_TIMEOUT, "invite_timeout");
                }
                return out == null ? Collections.emptyList() : out;
            }
            if (obs.atSide() && obs.distance() <= INVITE_START_DISTANCE) {
                out = ensure(out);
                enterHold(out);
                return out;
            }
            approachTicks++;
            if (approachTicks >= APPROACH_TIMEOUT) return abort(out, AbortReason.APPROACH_TIMEOUT, "approach_timeout");
            return Collections.emptyList();
        }
        // HOLD / PAUSED
        boolean pausedNow = !obs.conditionHolds() || obs.distance() > PAUSE_DISTANCE;
        if (phase == Phase.HOLD) {
            if (pausedNow) {
                phase = Phase.PAUSED;
                pauseReason = !obs.conditionHolds() ? "condition" : "distance";
                out = add(out, new Pause(pauseReason));
                pausedTicks++;
                if (pausedTicks > PAUSE_TIMEOUT) return abort(out, AbortReason.PAUSE_TIMEOUT, "pause_timeout");
                return out;
            }
            return advanceHold(out);
        }
        // PAUSED
        if (!pausedNow) {
            phase = Phase.HOLD;
            out = add(out, new Resume());
            return advanceHold(out);
        }
        pausedTicks++;
        if (pausedTicks > PAUSE_TIMEOUT) return abort(out, AbortReason.PAUSE_TIMEOUT, "pause_timeout");
        return Collections.emptyList();
    }

    /** Owner declined or otherwise dismissed the ritual; legal in any non-terminal phase. */
    public List<Event> dismiss(String detail) {
        if (terminal()) return Collections.emptyList();
        return abort(null, AbortReason.DISMISSED, detail == null || detail.isBlank() ? "declined" : detail);
    }

    /** Runner-side abort, e.g. when the promise disappeared from the book. */
    public List<Event> forceAbort(AbortReason reason, String detail) {
        if (terminal()) return Collections.emptyList();
        return abort(null, reason, detail);
    }

    public static String logReason(Abort event) {
        if (event == null) return "unknown";
        if (event.detail() != null && !event.detail().isBlank()) return event.detail();
        return event.reason().name().toLowerCase(Locale.ROOT);
    }

    /** Moment facts keep at most max recent memories that mention this condition or the same agreed description. */
    public static List<String> relevantMemories(List<String> recent, String conditionValue, String described, int max) {
        List<String> out = new ArrayList<>();
        if (recent == null || max <= 0) return out;
        for (String memory : recent) {
            if (!memoryRelevant(memory, conditionValue, described)) continue;
            out.add(memory);
            if (out.size() >= max) break;
        }
        return out;
    }

    public static boolean memoryRelevant(String memory, String conditionValue, String described) {
        if (memory == null || memory.isBlank()) return false;
        if (described != null && !described.isBlank() && memory.contains("约定") && memory.contains(described)) return true;
        return switch (conditionValue == null ? "" : conditionValue) {
            case "rain" -> memory.contains("雨");
            case "snow" -> memory.contains("雪");
            case "dawn" -> memory.contains("日出") || memory.contains("清晨");
            case "dusk" -> memory.contains("日落") || memory.contains("黄昏");
            case "night" -> memory.contains("夜空") || memory.contains("星");
            case "clear" -> memory.contains("太阳") || memory.contains("晴");
            default -> false;
        };
    }

    private void enterHold(List<Event> out) {
        phase = Phase.HOLD;
        holdTicks = 0;
        out.add(new HoldStart());
    }

    /** First beat is delayed after entering HOLD so an invitation bubble is not overwritten at once. */
    public int firstBeatTick() {
        return trigger == Trigger.INVITE ? INVITE_FIRST_BEAT : OWNER_FIRST_BEAT;
    }

    private List<Event> advanceHold(List<Event> out) {
        holdTicks++;
        if (holdTicks % PROGRESS_INTERVAL == 0) {
            progressWrites++;
            out = ensure(out);
            out.add(new Progress(PROGRESS_INTERVAL, Math.min(holdTicks, HOLD_TICKS)));
        }
        int first = firstBeatTick();
        if (holdTicks == first) {
            out = ensure(out);
            out.add(new Beat(1));
        } else if (holdTicks == first + BEAT_GAP) {
            out = ensure(out);
            out.add(new Beat(2));
        } else if (holdTicks == first + 2 * BEAT_GAP) {
            out = ensure(out);
            out.add(new Beat(3));
        }
        if (holdTicks >= HOLD_TICKS) {
            phase = Phase.DONE;
            out = ensure(out);
            out.add(new Done());
        }
        return out == null ? Collections.emptyList() : out;
    }

    private List<Event> abort(List<Event> out, AbortReason reason, String detail) {
        phase = Phase.ABORTED;
        out = ensure(out);
        out.add(new Abort(reason, detail));
        return out;
    }

    private static List<Event> ensure(List<Event> out) {
        return out == null ? new ArrayList<>(4) : out;
    }

    private static List<Event> add(List<Event> out, Event event) {
        out = ensure(out);
        out.add(event);
        return out;
    }
}
