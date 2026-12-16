package com.miao.maidtools.mixin;

import com.google.common.collect.ImmutableList;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Reorder existing seats without dismounting either rider or firing a second mount event. */
@Mixin(value=Entity.class,remap=false)
public interface BoatSeats {
    @Accessor("passengers") void maidTools$seats(ImmutableList<Entity> riders);
}
