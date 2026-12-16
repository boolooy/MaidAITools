package com.miao.maidtools.mixin;

import net.minecraft.client.resources.sounds.EntityBoundSoundInstance;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = EntityBoundSoundInstance.class, remap = false)
public interface EntityBoundSoundAccessor {
    @Accessor("entity")
    Entity maidAiTools$getSoundEntity();
}
