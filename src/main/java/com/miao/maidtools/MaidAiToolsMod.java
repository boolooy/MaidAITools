package com.miao.maidtools;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.entity.task.TaskManager;
import com.miao.maidtools.llm.LlmGateway;
import com.miao.maidtools.llm.LlmWiring;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

@Mod(MaidAiToolsMod.MOD_ID)
public class MaidAiToolsMod {
    public static final String MOD_ID = "maid_ai_tools";
    public static final Logger LOGGER = LogManager.getLogger("maid_ai_tools");

    public MaidAiToolsMod(net.neoforged.bus.api.IEventBus modBus) {
        modBus.addListener(FarmPreview::register);
        modBus.addListener(MotionSignal::register);
        modBus.addListener(VoiceRequest::register);
        modBus.addListener(GrowthHandbook::registerPayloads);
        NeoForge.EVENT_BUS.addListener(FarmPlots::mark);
        MaidConfig.register();
        // Tools are registered through MaidExtension (@LittleMaidExtension).
        // Placement tracking lets mine_block avoid tearing down player builds.
        NeoForge.EVENT_BUS.addListener(PromiseRewardGiver::onPlayerLogin);
        NeoForge.EVENT_BUS.addListener(PlacedBlockTracker::onEntityPlace);
        NeoForge.EVENT_BUS.addListener(PlacedBlockTracker::onBreak);
        NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.LOWEST,LifeJournal::mined);
        // Timed, player-like mining runs on the server tick loop.
        NeoForge.EVENT_BUS.addListener(MaidAiToolsMod::onServerTick);
        NeoForge.EVENT_BUS.addListener(MaidHealing::onConstruct);
        NeoForge.EVENT_BUS.addListener(MaidHealing::onMealFinished);
        NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.LOWEST,PersonalTaste::fished);
        NeoForge.EVENT_BUS.addListener(MaidHealing::onDamage);
        NeoForge.EVENT_BUS.addListener(MaidSocial::hurt);
        NeoForge.EVENT_BUS.addListener(MaidCompanions::hurt);
        NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.LOWEST,LifeEvents::tame);
        NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.LOWEST,LifeEvents::death);
        NeoForge.EVENT_BUS.addListener(LifeEvents::respawn);
        NeoForge.EVENT_BUS.addListener(MaidEnvironment::jump);
        // Also when cancelled: stacks she was holding for a full box must not vanish with her.
        NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.LOWEST, true, TaskOutput::onDrops);
        NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.LOWEST, TaskOutput::onWorkPickup);
        // /maidtools clearhistory - wipe broken AI chat history
        NeoForge.EVENT_BUS.addListener(MaidToolsCommand::register);
        // Static job maps must not outlive the world (single player re-joining in the same JVM).
        NeoForge.EVENT_BUS.addListener(MaidAiToolsMod::onServerStopping);
        // Player-build protection is persisted per world; load it when the world comes up.
        NeoForge.EVENT_BUS.addListener(MaidAiToolsMod::onServerStarted);
        // "--message" in chat talks to a maid at any distance (loaded chunks only).
        NeoForge.EVENT_BUS.addListener(RemoteMaidChat::onServerChat);
        NeoForge.EVENT_BUS.addListener(BoxInteraction::select);
        NeoForge.EVENT_BUS.addListener(BoxInteraction::apply);
        // Remember where each maid is, even after her chunk unloads.
        NeoForge.EVENT_BUS.addListener(MaidRegistry::onLeaveLevel);
        NeoForge.EVENT_BUS.addListener(MaidRegistry::onToItem);
        // Order matters: a parked solo dig must see that she was away on a supply visit (so it keeps
        // the worksite it recorded) before the visit itself is closed.
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent event) -> {
            MiningManager.onLeave(event);
            FoodVisit.onLeave(event);
            if(!event.getLevel().isClientSide() && event.getEntity() instanceof net.minecraft.world.entity.LivingEntity living) {
                LifeVisits.cancel(living.getUUID());
                PromiseRitualRunner.cancel(living.getUUID());
            }
        });
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent event) -> {
            if (!event.getLevel().isClientSide && event.getEntity() instanceof EntityMaid maid) MaidSocial.stopGuide(maid);
        });
    }

    private static void onServerStarted(net.neoforged.neoforge.event.server.ServerStartedEvent event) {
        PlacedBlockTracker.init(event.getServer());
        LlmWiring.init(event.getServer());
        MaidRegistry.onServerStarted(event.getServer());
        JobStateGuardStore.init(event.getServer());
        SoloMineOrders.open(event.getServer());
    }

    private static void onServerStopping(net.neoforged.neoforge.event.server.ServerStoppingEvent event) {
        var server = event.getServer();
        String reason = "服务器关闭了，先停下。";
        // One failing manager must not leave the others' jobs or state behind for the next world.
        onStop("mining", () -> MiningManager.shutdown(server, reason));
        onStop("llm", LlmGateway::reset);
        onStop("promise", com.miao.maidtools.promise.PromiseIntake::reset);
        onStop("promise loop", com.miao.maidtools.promise.PromiseLoop::reset);
        onStop("promise ritual", PromiseRitualRunner::reset);
        onStop("travel",MountedTravel::reset);
        onStop("combat", () -> CombatManager.cancelAll(reason));
        onStop("collect", () -> CollectManager.cancelAll(server, reason));
        onStop("smelt", () -> SmeltManager.cancelAll(server, reason));
        onStop("brew", () -> StationManager.cancelAll(server, reason));
        onStop("social", MaidSocial::shutdown);
        onStop("environment", MaidEnvironment::reset);
        onStop("motions", MaidActionManager::reset);
        onStop("companions", MaidCompanions::reset);
        onStop("life", LifeEvents::reset);
        onStop("idle-mind", IdleMind::reset);
        onStop("water", WaterRoute::reset);
        onStop("farm", FarmPlots::clear);
        onStop("busy", BusyRegistry::clearAll);
        onStop("placed blocks", PlacedBlockTracker::reset);
        onStop("registry", MaidRegistry::onServerStopping);
        onStop("guards", JobStateGuardStore::reset);
        onStop("solo orders", SoloMineOrders::close);
        onStop("healing", MaidHealing::reset);
        onStop("teleport watch", TeleportWatcher::reset);
        onStop("summon", MaidSummon::reset);
        onStop("history", HistorySanitizer::reset);
    }

    private static void onStop(String what, Runnable step) {
        try {
            step.run();
        } catch (Exception exception) {
            LOGGER.warn("shutdown step failed: {}", what, exception);
        }
    }

    private static long promiseWarnTick = Long.MIN_VALUE / 2;

    private static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        LlmWiring.tick(server);
        try { com.miao.maidtools.promise.PromiseLoop.tick(server); }
        catch (RuntimeException ex) {
            if (server.getTickCount() - promiseWarnTick >= 200) { promiseWarnTick = server.getTickCount(); LOGGER.warn("promise loop tick failed: {}", ex.toString()); }
        }
        try { PromiseRitualRunner.tick(server); }
        catch (RuntimeException ex) {
            if (server.getTickCount() - promiseWarnTick >= 200) { promiseWarnTick = server.getTickCount(); LOGGER.warn("promise ritual tick failed: {}", ex.toString()); }
        }
        if (server.getTickCount()%60==0) SoloMineOrders.wakeWorksites(server);
        if(server.getTickCount()%20==0)FarmPlots.refresh();
        FarmPlots.tick(server);
        MiningManager.onServerTick(server);
        CombatManager.onServerTick(server);
        HistorySanitizer.onServerTick(server);
        FarmAssist.onServerTick(server);
        TeleportWatcher.onServerTick(server);
        StationManager.onServerTick(server);
        CollectManager.onServerTick(server);
        SmeltManager.onServerTick(server);
        if (server.getTickCount() % 20 == 0) TeamOrder.tick(server);
        // Satiety: decay hunger over time and eat when hungry (max-favour slows the decay).
        MaidHealing.onServerTick(server);
        MaidActionManager.tick(server);
        LifeEvents.tick(server);
        MaidCompanions.tick(server);
        OwnerCare.tick(server);
        IdleMind.tick(server);
        MountedTravel.tick(server);
        // Keep the location registry fresh during play (it was previously only updated on load).
        MaidRegistry.onServerTick(server);
        // Restore any maid left mid-job by a hard crash (Home mode stuck on, schedule pinned).
        if (!JobStateGuardStore.isEmpty()) {
            recoverOrphanedGuards(server);
        }
    }

    /** Restores maids left mid-job by a hard crash (Home mode stuck on, schedule pinned, idle). */
    private static void recoverOrphanedGuards(MinecraftServer server) {
        for (ServerLevel level : server.getAllLevels()) {
            for (EntityMaid maid : level.getEntities(EntityTypeTest.forClass(EntityMaid.class), m -> true)) {
                JobStateGuardStore.Snapshot snap = JobStateGuardStore.get(maid.getUUID());
                if (snap == null || !maid.isAlive() || BusyRegistry.isBusy(maid.getUUID()) || (SoloMineOrders.holdsGuard(maid) && !SoloMineOrders.paused(maid))) {
                    continue;
                }
                restoreGuard(maid,snap);
            }
        }
    }

    static void restoreGuard(EntityMaid maid, JobStateGuardStore.Snapshot snap) {
                try {
                    JobStateGuard.restoreMovement(maid, snap.homeMode(), snap.restrictCenter(), snap.restrictRadius());
                    ResourceLocation scheduleDim = snap.scheduleDimension() == null ? null
                            : ResourceLocation.tryParse(snap.scheduleDimension());
                    SchedulePosGuard.restore(maid, snap.workPos(), snap.idlePos(), snap.sleepPos(),
                            scheduleDim);
                    if (snap.taskUid() != null) {
                        ResourceLocation taskId = ResourceLocation.tryParse(snap.taskUid());
                        if (taskId != null) {
                            TaskManager.findTask(taskId).ifPresent(maid::setTask);
                        }
                    }
                    if (snap.sitting()) {
                        maid.setInSittingPose(true);
                    }
                    LOGGER.info("restored orphaned job state for maid={}", maid.getUUID());
                    JobStateGuardStore.remove(maid.getUUID());
                } catch (Exception exception) {
                    LOGGER.warn("could not restore orphaned job state for maid={}: {}",
                            maid.getUUID(), exception.getMessage());
                }
    }
}
