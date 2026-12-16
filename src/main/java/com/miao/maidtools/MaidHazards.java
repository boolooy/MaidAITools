package com.miao.maidtools;

import com.github.tartaricacid.touhoulittlemaid.ai.manager.entity.LLMCallback;
import com.github.tartaricacid.touhoulittlemaid.ai.manager.response.ResponseChat;
import com.github.tartaricacid.touhoulittlemaid.ai.service.llm.LLMClient;
import com.github.tartaricacid.touhoulittlemaid.ai.service.llm.LLMMessage;
import com.github.tartaricacid.touhoulittlemaid.ai.service.llm.openai.response.Message;
import com.github.tartaricacid.touhoulittlemaid.config.subconfig.AIConfig;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.init.InitDataAttachment;
import java.net.http.HttpRequest;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.attachment.IAttachmentHolder;

final class MaidHazards {
    private enum Risk {
        HURT("连续受伤"), FALL("持续下落"), STUCK("寻路卡住");
        final String label;
        Risk(String label) { this.label = label; }
    }

    private static final class Watch {
        Vec3 anchor;
        float health;
        int lastLoss, losses, still, falling, serial, deadline;
        Risk active, pending;
        final Map<Risk,Integer> cooldown = new EnumMap<>(Risk.class);
        Watch(EntityMaid maid) { anchor = maid.position(); health = maid.getHealth(); }
    }

    private static final Map<EntityMaid,Watch> watches = new WeakHashMap<>();

    static void tick(EntityMaid maid) {
        if (maid.tickCount % 5 != 0 || maid.getOwnerUUID() == null || !maid.isAlive()) return;
        Watch w = watches.computeIfAbsent(maid, Watch::new);
        int now = maid.tickCount;
        if (now - w.lastLoss > 50) w.losses = 0;
        if (maid.getHealth() < w.health) { w.losses++; w.lastLoss = now; }
        w.health = maid.getHealth();
        boolean dropping = !maid.onGround() && !maid.isPassenger() && !maid.isInWaterOrBubble() && !maid.isInLava()
                && !maid.isFallFlying() && !maid.onClimbable() && maid.getDeltaMovement().y < (w.active == Risk.FALL ? -0.01 : -0.1);
        w.falling = dropping ? w.falling + 5 : 0;
        var target = maid.getBrain().getMemory(MemoryModuleType.WALK_TARGET);
        boolean walking = target.map(t -> !maid.blockPosition().closerThan(t.getTarget().currentBlockPosition(), t.getCloseEnoughDist()+1.0)).orElse(!maid.getNavigation().isDone());
        if (!walking || maid.isMaidInSittingPose() || maid.isPassenger() || maid.isUsingItem() || maid.position().distanceToSqr(w.anchor) > 0.25) {
            w.anchor = maid.position(); w.still = 0;
        } else w.still += 5;

        Risk risk = w.falling >= 25 ? Risk.FALL : w.losses >= 3 ? Risk.HURT : w.still >= 120 ? Risk.STUCK : null;
        if (risk != w.active) {
            w.serial++; w.pending = null; w.active = risk;
            if (risk == null) return;
            switch (risk) {
                case FALL -> maid.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, 80, 0, false, false, false));
                case HURT -> MaidHealing.tick(maid);
                case STUCK -> maid.getNavigation().recomputePath();
            }
            if (now >= w.cooldown.getOrDefault(risk,0)) {
                w.cooldown.put(risk, now + 600);
                w.pending = risk; w.deadline = now + 40;
                decide(maid,w,risk);
            }
        } else if (w.pending != null && now >= w.deadline) finish(maid,w,w.serial,"");
    }

    private static void decide(EntityMaid maid, Watch w, Risk risk) {
        int serial = w.serial;
        var manager = maid.getAiChatManager();
        var site = manager.getLLMSite();
        var server = maid.getServer();
        if (!AIConfig.LLM_ENABLED.get() || site == null || !site.enabled() || !(maid.getOwner() instanceof ServerPlayer owner)
                || ((IAttachmentHolder)owner).getData(InitDataAttachment.CHAT_TOKENS).get() >= AIConfig.MAX_TOKENS_PER_PLAYER.get()) {
            finish(maid,w,serial,""); return;
        }
        String prompt = "女仆"+risk.label+"，已尝试自救。血量"+maid.getHealth()+"/"+maid.getMaxHealth()+"，下落距离"+(int)maid.fallDistance
                +"，受伤次数"+w.losses+"，有敌人："+(maid.getTarget()!=null)+"。需要主人援助只答 HELP，否则只答 SELF。";
        var callback = new LLMCallback(manager,List.of(LLMMessage.userChat(maid,prompt)),true) {
            private void answer(String text) { server.execute(() -> finish(maid,w,serial,text)); }
            @Override public boolean shouldCacheTokenUsage() { return false; }
            @Override public void onSuccess(ResponseChat response) { answer(response.getChatText().trim()); }
            @Override public void onFailure(HttpRequest request, Throwable error, int status) { answer(""); }
            @Override public void onFunctionCall(Message msg, LLMClient client) { answer(""); }
        };
        callback.needAddTools = false;
        try { site.client().chat(callback); }
        catch (RuntimeException e) { finish(maid,w,serial,""); }
    }

    private static void finish(EntityMaid maid, Watch w, int serial, String choice) {
        if (w.serial != serial || w.pending == null || maid.isRemoved() || !maid.isAlive()) return;
        Risk risk = w.pending;
        w.pending = null;
        if (maid.tickCount >= w.deadline) choice = "";
        boolean critical = risk == Risk.HURT && MaidHealing.tooHurtForCombat(maid);
        if (critical || "HELP".equals(choice) || (!"SELF".equals(choice) && risk != Risk.FALL)) {
            TaskStatus.askOwner(maid,"【需要援助】我在 "+maid.blockPosition().toShortString()+" "+risk.label+"了，主人能来看看吗？");
        }
    }
}
