package com.miao.maidtools.client;

import com.github.tartaricacid.touhoulittlemaid.client.sound.data.MaidAISoundInstance;
import com.github.tartaricacid.touhoulittlemaid.client.sound.data.MaidSoundInstance;
import com.miao.maidtools.mixin.EntityBoundSoundAccessor;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.world.entity.Entity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.sound.PlaySoundEvent;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

@EventBusSubscriber(modid = "maid_ai_tools", value = Dist.CLIENT)
public final class MaidVoicePriority {
    // The engine owns live instances. Finished voices must not retain entities or audio buffers.
    private static final Set<MaidAISoundInstance> speech = Collections.newSetFromMap(new WeakHashMap<>());
    private static final Set<MaidSoundInstance> automatic = Collections.newSetFromMap(new WeakHashMap<>());

    private MaidVoicePriority() {}

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onPlay(PlaySoundEvent event) {
        SoundInstance sound = event.getSound();
        SoundEngine engine = event.getEngine();
        if (sound instanceof MaidAISoundInstance line) {
            Entity speaker = speakerOf(line);
            automatic.removeIf(voice -> {
                if (!engine.isActive(voice)) return true;
                if (voice.getMaid() != speaker) return false;
                engine.stop(voice);
                return true;
            });
            speech.add(line);
        } else if (sound instanceof MaidSoundInstance voice && !voice.isTestSound()) {
            speech.removeIf(line -> !engine.isActive(line));
            if (speech.stream().anyMatch(line -> speakerOf(line) == voice.getMaid())) {
                event.setSound(null);
            } else {
                automatic.add(voice);
            }
        }
    }

    private static Entity speakerOf(MaidAISoundInstance line) {
        return ((EntityBoundSoundAccessor) line).maidAiTools$getSoundEntity();
    }
}
