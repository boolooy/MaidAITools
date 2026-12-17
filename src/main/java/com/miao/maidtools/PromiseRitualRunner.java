package com.miao.maidtools;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.miao.maidtools.llm.FactSheet;
import com.miao.maidtools.llm.LlmCall;
import com.miao.maidtools.llm.LlmGateway;
import com.miao.maidtools.llm.LlmPriority;
import com.miao.maidtools.promise.Promise;
import com.miao.maidtools.promise.PromiseBook;
import com.miao.maidtools.promise.PromiseCategory;
import com.miao.maidtools.promise.PromiseCondition;
import com.miao.maidtools.promise.PromiseLoop;
import com.miao.maidtools.promise.PromiseMemo;
import com.miao.maidtools.promise.PromiseMoment;
import com.miao.maidtools.promise.PromisePredicates;
import com.miao.maidtools.promise.PromiseRitual;
import com.miao.maidtools.promise.PromiseSense;
import com.miao.maidtools.promise.PromiseState;
import com.miao.maidtools.promise.PromiseText;
import com.miao.maidtools.promise.PromiseWorld;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/** In-memory runner for DO_TOGETHER rituals: movement, facing, beats and the local model request. */
public final class PromiseRitualRunner {
    private static final Logger LOG = LogManager.getLogger("maid_ai_tools");
    private static final Set<String> PRECIOUS = Set.of("钻石", "下界合金", "附魔金苹果", "金苹果", "绿宝石", "鞘翅", "不死图腾", "信标");
    private static final int MAX_OWNER_SESSIONS = 2;
    private static final int RETRY_PATH = 12;
    private static final int RETRY_STEP = 3;
    private static final int HOLD_RADIUS = 3;
    private static final int STEP_RADIUS = 3;
    private static final Map<UUID, Session> SESSIONS = new HashMap<>();

    private PromiseRitualRunner() {}

    private static final class Session {
        final EntityMaid maid;
        final UUID maidId;
        final UUID ownerId;
        final int threadId;
        final PromiseCondition condition;
        final String described;
        final PromiseRitual machine;
        final String conditionValue;
        List<PromiseMoment.Beat> modelBeats;
        boolean modelSettled;
        int retry;
        Path path;
        WalkTarget memory;
        int lookOwnerUntil;

        Session(EntityMaid maid, ServerPlayer owner, int threadId, PromiseCondition condition, PromiseRitual.Trigger trigger) {
            this.maid = maid;
            this.maidId = maid.getUUID();
            this.ownerId = owner.getUUID();
            this.threadId = threadId;
            this.condition = condition;
            this.described = PromiseText.describe(PromiseCategory.DO_TOGETHER, condition, "");
            this.conditionValue = condition == null || condition.value() == null ? "" : condition.value();
            this.machine = new PromiseRitual(trigger);
        }
    }

    public static boolean active(EntityMaid maid) {
        return maid != null && SESSIONS.containsKey(maid.getUUID());
    }

    /** Current ritual description and held percentage for chat context; null when none is active. */
    static PromiseBridge.RitualProgress progress(EntityMaid maid) {
        if (maid == null) return null;
        Session session = SESSIONS.get(maid.getUUID());
        if (session == null) return null;
        int percent = Math.max(0, Math.min(100, session.machine.holdTicks() * 100 / PromiseRitual.HOLD_TICKS));
        return new PromiseBridge.RitualProgress(session.described, percent);
    }

    public static void reset() {
        SESSIONS.clear();
        PromiseCelebrate.reset();
    }

    public static void cancel(UUID id) {
        if (id == null) return;
        Session s = SESSIONS.remove(id);
        if (s != null) cleanup(s, s.maid);
        PromiseCelebrate.cancel(id);
    }

    /** Ritual start criteria shared by invitation and owner calls (task §1). */
    static boolean free(EntityMaid maid, ServerPlayer owner) {
        if (maid == null || owner == null) return false;
        if (!maid.isAlive() || maid.isRemoved() || !owner.isAlive() || owner.isSpectator() || maid.level() != owner.level()) return false;
        if (maid.isSleeping() || maid.isMaidInSittingPose() || maid.isLeashed() || LifeVisits.active(maid)) return false;
        return MaidEnvironment.canGesture(maid, owner);
    }

    static boolean start(EntityMaid maid, ServerPlayer owner, int threadId, PromiseCondition condition, String plan, String trigger) {
        try {
            if (maid == null || owner == null || condition == null) return false;
            if (!maid.isOwnedBy(owner) || SESSIONS.containsKey(maid.getUUID()) || PromiseCelebrate.active(maid)) return false;
            int owned = 0;
            for (Session other : SESSIONS.values()) if (other.ownerId.equals(owner.getUUID())) owned++;
            if (owned >= MAX_OWNER_SESSIONS) return false;
            if (!free(maid, owner)) return false;
            CompoundTag book = PromiseBridge.book(maid, false);
            if (book == null) return false;
            Promise promise = null;
            for (Promise p : PromiseBook.active(book)) {
                if (p.threadId() == threadId && p.state() == PromiseState.ACTIVE
                        && p.category() == PromiseCategory.DO_TOGETHER && condition.equals(p.condition())) {
                    promise = p;
                    break;
                }
            }
            if (promise == null) return false;
            long now = maid.level().getGameTime();
            if (now < promise.activeFrom() || now > promise.deadline()) return false;
            if (!PromisePredicates.holds(condition, PromiseSense.snapshot(maid, owner))) return false;
            PromiseRitual.Trigger kind = "INVITE".equalsIgnoreCase(trigger) ? PromiseRitual.Trigger.INVITE : PromiseRitual.Trigger.OWNER;
            Session session = new Session(maid, owner, threadId, condition, kind);
            SESSIONS.put(maid.getUUID(), session);
            LifeDirector.cancel(maid);
            LOG.info("promise ritual start maid={} thread={} trigger={} cond={}:{}", maid.getUUID(), threadId,
                    kind.name(), condition.type(), condition.value());
            submitMoment(owner, session);
            return true;
        } catch (RuntimeException ex) {
            LOG.warn("promise ritual start failed: {}", ex.toString());
            return false;
        }
    }

    /** Owner said a NO phrase while she was approaching or holding. */
    static boolean dismiss(EntityMaid maid, String reason) {
        if (maid == null) return false;
        Session session = SESSIONS.get(maid.getUUID());
        if (session == null || session.machine.terminal()) return false;
        List<PromiseRitual.Event> events = session.machine.dismiss(reason);
        applyEvents(maid.level().getServer(), session, maid, events);
        return true;
    }

    static void celebrate(EntityMaid maid, ServerPlayer owner, int threadId, PromiseCategory category, PromiseCondition condition) {
        PromiseCelebrate.start(maid, owner, threadId, category, condition);
    }

    public static void tick(MinecraftServer server) {
        if (server == null) return;
        if (!SESSIONS.isEmpty()) {
            for (Session session : new ArrayList<>(SESSIONS.values())) {
                try {
                    tickOne(server, session);
                } catch (RuntimeException ex) {
                    LOG.warn("promise ritual skipped maid={}: {}", session.maidId, ex.toString());
                    try { abort(server, session, "error"); } catch (RuntimeException ignored) { }
                }
            }
        }
        PromiseCelebrate.tick(server);
    }

    private static void tickOne(MinecraftServer server, Session session) {
        EntityMaid maid = MaidRegistry.liveEntity(server, session.maidId);
        ServerPlayer owner = server.getPlayerList().getPlayer(session.ownerId);
        if (maid == null) {
            abort(server, session, "maid_gone");
            return;
        }
        boolean ownerReady = owner != null && owner.isAlive() && !owner.isSpectator() && owner.level() == maid.level();
        double distance = ownerReady ? Math.sqrt(maid.distanceToSqr(owner)) : Double.POSITIVE_INFINITY;
        boolean conditionHolds = PromisePredicates.holds(session.condition, PromiseSense.snapshot(maid, ownerReady ? owner : null));
        Promise active = activePromise(maid, session.threadId);
        long now = maid.level().getGameTime();
        if (active == null || active.state() != PromiseState.ACTIVE || active.category() != PromiseCategory.DO_TOGETHER
                || now > active.deadline()) {
            applyEvents(server, session, maid, session.machine.forceAbort(PromiseRitual.AbortReason.PROMISE_GONE, "promise_gone"));
            return;
        }
        String block = null;
        if (maid.hurtTime > 0) block = "hurt";
        else if (maid.isSleeping()) block = "sleeping";
        else if (maid.isLeashed()) block = "leashed";
        else if (maid.isMaidInSittingPose()) block = "sitting";
        else if (BusyRegistry.isBusy(maid.getUUID())) block = "busy";
        boolean atSide = ownerReady && distance <= 2.6 && Math.abs(maid.getY() - owner.getY()) <= 1.5 && maid.onGround();
        var obs = new PromiseRitual.Observation(ownerReady, distance, block == null, block == null ? "" : block,
                atSide, conditionHolds);
        List<PromiseRitual.Event> events = session.machine.tick(obs);
        applyEvents(server, session, maid, events);
        if (session.machine.terminal() || SESSIONS.get(session.maidId) != session) return;
        if (ownerReady) advanceBody(session, maid, owner, distance, conditionHolds);
    }

    private static void applyEvents(MinecraftServer server, Session session, EntityMaid maid, List<PromiseRitual.Event> events) {
        if (events == null || events.isEmpty()) return;
        ServerPlayer owner = server == null ? null : server.getPlayerList().getPlayer(session.ownerId);
        for (PromiseRitual.Event event : events) {
            if (event instanceof PromiseRitual.Invite) {
                String line = PromiseText.inviteLine(session.condition);
                PromiseBridge.ritualBubble(maid, line);
                if (owner != null) {
                    owner.sendSystemMessage(net.minecraft.network.chat.Component.literal(
                            PromiseText.inviteChatLine(maid.getName().getString(), session.condition)));
                }
            } else if (event instanceof PromiseRitual.HoldStart) {
                release(session, maid);
            } else if (event instanceof PromiseRitual.Progress progress) {
                long now = maid.level().getGameTime();
                if (!PromiseLoop.ritualProgress(maid, session.threadId, progress.ticks(), now)) {
                    abort(server, session, "promise_gone");
                    return;
                }
            } else if (event instanceof PromiseRitual.Beat beat) {
                playBeat(session, maid, owner, beat.n());
            } else if (event instanceof PromiseRitual.Pause pause) {
                LOG.info("promise ritual pause maid={} thread={} reason={}", maid.getUUID(), session.threadId, pause.reason());
            } else if (event instanceof PromiseRitual.Resume) {
                LOG.info("promise ritual resume maid={} thread={} reason=ok", maid.getUUID(), session.threadId);
            } else if (event instanceof PromiseRitual.Done) {
                try {
                    LOG.info("promise ritual done maid={} thread={}", maid.getUUID(), session.threadId);
                    SESSIONS.remove(session.maidId, session);
                    cleanup(session, maid);
                    PromiseLoop.ritualDone(owner, maid, session.threadId);
                } catch (RuntimeException ex) {
                    LOG.warn("promise ritual done callback failed: {}", ex.toString());
                }
                return;
            } else if (event instanceof PromiseRitual.Abort abort) {
                abort(server, session, PromiseRitual.logReason(abort));
                return;
            }
        }
    }

    private static void abort(MinecraftServer server, Session session, String reason) {
        if (SESSIONS.remove(session.maidId, session)) {
            EntityMaid maid = session.maid;
            LOG.info("promise ritual abort maid={} thread={} reason={}", session.maidId, session.threadId, reason);
            try {
                PromiseBridge.change(maid, "约定", session.described, "作罢", PromiseText.ritualAbortNote(), "note");
            } catch (RuntimeException ex) {
                LOG.warn("promise ritual abort note failed: {}", ex.toString());
            }
            cleanup(session, maid);
        }
    }

    private static void cleanup(Session session, EntityMaid maid) {
        if (maid != null && !maid.isRemoved()) {
            release(session, maid);
            try { MaidActionManager.endVisit(maid); } catch (RuntimeException ignored) { }
        }
    }

    private static Promise activePromise(EntityMaid maid, int threadId) {
        CompoundTag book = PromiseBridge.book(maid, false);
        if (book == null) return null;
        for (Promise p : PromiseBook.active(book)) if (p.threadId() == threadId) return p;
        return null;
    }

    private static void submitMoment(ServerPlayer owner, Session session) {
        MinecraftServer server = owner.server;
        EntityMaid maid = session.maid;
        String maidName = maid.getName().getString();
        String persona = PromiseBridge.persona(maid, 600);
        PromiseWorld world = PromiseSense.snapshot(maid, owner);
        Set<String> watchlist = new HashSet<>(PromiseBridge.watchlist(owner, maid));
        watchlist.addAll(PRECIOUS);
        FactSheet facts = new FactSheet();
        facts.event("和主人说好" + session.described + "，现在正一起看");
        facts.event("此刻天气：" + weatherLabel(world.weather()));
        facts.event("此刻时段：" + timeLabel(world.timeOfDay()));
        String site = PromiseBridge.siteLabel(maid, owner, world.siteKey());
        if (!site.isBlank()) facts.event("此刻地点：" + site);
        List<String> memories = PromiseRitual.relevantMemories(PromiseBridge.recentMemories(maid, 12), session.conditionValue, session.described, 2);
        for (String memory : memories) if (facts.event(memory) == null) break;
        facts.allowName(maidName);
        facts.allowName("主人");
        for (String name : watchlist) facts.allowName(name);
        CompoundTag momentBook = PromiseBridge.book(maid, false);
        int keptTotal = momentBook == null ? 0 : PromiseMemo.keptTotal(momentBook);
        String prompt = PromiseMoment.momentV1(maidName, persona, facts, session.conditionValue, keptTotal);
        int timeout = Math.max(20, MaidConfig.LLM_TIMEOUT_SECONDS.get() * 20);
        var call = new LlmCall(session.maidId, session.ownerId, "promise.moment", LlmPriority.P1_REACTION, prompt, timeout);
        final FactSheet sheet = facts;
        final Set<String> watch = watchlist;
        boolean sent = LlmGateway.submit(call, raw -> PromiseMoment.parseOutput(raw, session.conditionValue, keptTotal),
                parsed -> onMoment(session, parsed, sheet, watch),
                () -> {
                    if (SESSIONS.get(session.maidId) == session) session.modelSettled = true;
                    LOG.debug("promise moment fallback maid={} thread={}", session.maidId, session.threadId);
                });
        if (!sent) {
            session.modelSettled = true;
            LOG.debug("promise moment not sent maid={} thread={}", session.maidId, session.threadId);
        }
    }

    private static void onMoment(Session session, Map<String, String> parsed, FactSheet facts, Set<String> watchlist) {
        try {
            if (SESSIONS.get(session.maidId) != session) return;
            PromiseMoment.Guarded guarded = PromiseMoment.guard(parsed, facts, watchlist);
            session.modelSettled = true;
            if (!guarded.ok()) {
                LOG.info("promise moment guard rejected maid={} thread={} reason={}", session.maidId, session.threadId, guarded.reason());
                LlmGateway.reportGuardFailure("promise.moment");
                return;
            }
            session.modelBeats = guarded.beats();
            LOG.debug("promise moment ready maid={} thread={}", session.maidId, session.threadId);
        } catch (RuntimeException ex) {
            LOG.warn("promise moment callback failed: {}", ex.toString());
        }
    }

    private static void playBeat(Session session, EntityMaid maid, ServerPlayer owner, int n) {
        if (n < 1 || n > 3) return;
        PromiseMoment.Beat beat;
        String source;
        if (session.modelBeats != null) {
            beat = session.modelBeats.get(n - 1);
            source = "model";
        } else {
            beat = PromiseMoment.fallback(session.conditionValue).get(n - 1);
            source = "fallback";
        }
        LOG.info("promise ritual beat maid={} thread={} n={} action={} source={} line={}", maid.getUUID(),
                session.threadId, n, beat.action(), source, beat.line());
        if ("LOOK_OWNER".equals(beat.action())) {
            session.lookOwnerUntil = maid.tickCount + 40;
            MaidActionManager.ritual(maid, owner, MaidMotion.TILT, MaidExpression.forMotion(MaidMotion.TILT));
        } else if (!"QUIET".equals(beat.action())) {
            MaidMotion motion = motionFor(beat.action());
            if (motion != null) MaidActionManager.ritual(maid, owner, motion, MaidExpression.forMotion(motion));
        }
        if (!PromiseBridge.ritualBubble(maid, beat.line())) {
            PromiseBridge.tell(owner, "[" + maid.getName().getString() + "] " + beat.line());
        }
    }

    private static MaidMotion motionFor(String action) {
        if (action == null) return null;
        return switch (action) {
            case "POINT" -> MaidMotion.POINT;
            case "WAVE" -> MaidMotion.WAVE;
            case "WAG" -> MaidMotion.WAG;
            case "NOD" -> MaidMotion.NOD;
            case "STRETCH" -> MaidMotion.STRETCH;
            case "SHELTER" -> MaidMotion.SHELTER;
            case "THINK" -> MaidMotion.THINK;
            case "BECKON" -> MaidMotion.BECKON;
            case "CURTSY" -> MaidMotion.CURTSY;
            default -> null;
        };
    }

    private static void advanceBody(Session session, EntityMaid maid, ServerPlayer owner, double distance, boolean conditionHolds) {
        PromiseRitual.Phase phase = session.machine.phase();
        if (phase == PromiseRitual.Phase.PAUSED) {
            release(session, maid);
            faceOwner(maid, owner);
            return;
        }
        if (phase == PromiseRitual.Phase.APPROACH) {
            maid.getLookControl().setLookAt(owner, 40, 30);
            if (distance > 2.6 || Math.abs(maid.getY() - owner.getY()) > 1.5) walkToOwner(session, maid, owner);
            else release(session, maid);
            return;
        }
        if (phase != PromiseRitual.Phase.HOLD) return;
        if (distance > HOLD_RADIUS) {
            maid.getLookControl().setLookAt(owner, 40, 30);
            walkToOwner(session, maid, owner);
        } else {
            release(session, maid);
        }
        if (session.lookOwnerUntil > 0) {
            if (maid.tickCount < session.lookOwnerUntil || distance > HOLD_RADIUS) {
                faceOwner(maid, owner);
                return;
            }
            session.lookOwnerUntil = 0;
        }
        if (distance <= HOLD_RADIUS) maintainFacing(session, maid, owner);
    }

    private static void faceOwner(EntityMaid maid, ServerPlayer owner) {
        maid.getLookControl().setLookAt(owner, 40, 30);
    }

    private static void maintainFacing(Session session, EntityMaid maid, ServerPlayer owner) {
        Vec3 aim = lookTarget(session, maid, owner);
        maid.getLookControl().setLookAt(aim.x, aim.y, aim.z, 40, 30);
        float yaw = (float) Math.toDegrees(Math.atan2(maid.getZ() - aim.z, maid.getX() - aim.x)) + 90;
        maid.setYRot(Mth.approachDegrees(maid.getYRot(), yaw, 18));
        maid.setYBodyRot(maid.getYRot());
    }

    private static Vec3 lookTarget(Session session, EntityMaid maid, ServerPlayer owner) {
        String value = session.conditionValue;
        if ("dawn".equals(value)) return maid.position().add(12, 3, 0);
        if ("dusk".equals(value)) return maid.position().add(-12, 3, 0);
        Vec3 forward = Vec3.directionFromRotation(0, owner.getYRot());
        return new Vec3(owner.getX() + forward.x * 6, owner.getEyeY() + 6, owner.getZ() + forward.z * 6);
    }

    private static void walkToOwner(Session session, EntityMaid maid, ServerPlayer owner) {
        int now = maid.tickCount;
        if (now < session.retry) return;
        ServerLevel level = (ServerLevel) maid.level();
        BlockPos center = owner.blockPosition();
        Vec3 forward = Vec3.directionFromRotation(0, owner.getYRot());
        record Goal(BlockPos pos, double score) {}
        List<Goal> goals = new ArrayList<>();
        for (BlockPos pos : BlockPos.betweenClosed(center.offset(-3, -1, -3), center.offset(3, 1, 3))) {
            if (!WaterRoute.dry(level, pos)) continue;
            if (maid.isHomeModeEnable() && !maid.isWithinRestriction(pos)) continue;
            Vec3 at = Vec3.atBottomCenterOf(pos);
            double dx = at.x - owner.getX();
            double dz = at.z - owner.getZ();
            double horiz = Math.hypot(dx, dz);
            if (horiz < 1.5 || horiz > 2.5 || Math.abs(at.y - owner.getY()) > 1.5) continue;
            AABB box = maid.getBoundingBox().move(at.subtract(maid.position()));
            if (box.intersects(owner.getBoundingBox()) || !level.noCollision(maid, box)) continue;
            double front = Math.abs(dx * forward.x + dz * forward.z);
            double toMaid = Math.hypot(at.x - maid.getX(), at.z - maid.getZ());
            goals.add(new Goal(pos.immutable(), front * 4 + toMaid));
        }
        if (goals.isEmpty()) {
            session.retry = now + RETRY_PATH;
            return;
        }
        goals.sort(Comparator.comparingDouble(Goal::score));
        Vec3 best = Vec3.atBottomCenterOf(goals.get(0).pos());
        double ownerDist = Math.sqrt(maid.distanceToSqr(owner));
        if (ownerDist <= STEP_RADIUS) {
            release(session, maid);
            maid.getMoveControl().setWantedPosition(best.x, best.y, best.z, 0.55);
            session.retry = now + RETRY_STEP;
            return;
        }
        Set<BlockPos> targets = new HashSet<>();
        for (int i = 0; i < Math.min(8, goals.size()); i++) targets.add(goals.get(i).pos());
        Path route = WaterRoute.landPath(maid, targets);
        if (route == null || !maid.getNavigation().moveTo(route, 1.05)) {
            session.retry = now + RETRY_PATH;
            return;
        }
        session.path = maid.getNavigation().getPath();
        session.memory = new WalkTarget(route.getTarget(), 1.05f, 0);
        maid.getBrain().setMemory(MemoryModuleType.WALK_TARGET, session.memory);
        session.retry = now + RETRY_PATH;
    }

    private static void release(Session session, EntityMaid maid) {
        if (session.path != null && maid.getNavigation().getPath() == session.path) maid.getNavigation().stop();
        if (session.memory != null && maid.getBrain().getMemory(MemoryModuleType.WALK_TARGET).orElse(null) == session.memory) {
            maid.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
        }
        session.path = null;
        session.memory = null;
    }

    private static String weatherLabel(String weather) {
        if (weather == null) return "晴";
        return switch (weather) {
            case "rain" -> "雨";
            case "snow" -> "雪";
            default -> "晴";
        };
    }

    private static String timeLabel(String time) {
        if (time == null) return "白天";
        return switch (time) {
            case "dawn" -> "清晨";
            case "dusk" -> "黄昏";
            case "night" -> "夜晚";
            default -> "白天";
        };
    }
}
