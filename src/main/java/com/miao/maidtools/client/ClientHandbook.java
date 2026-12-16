package com.miao.maidtools.client;

import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;

/** Client-only bridge: the common packet handler calls this only when running on a physical client. */
public final class ClientHandbook {
    private ClientHandbook() {}

    public static void open(CompoundTag data) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof HandbookScreen screen) screen.update(data);
        else mc.setScreen(new HandbookScreen(data));
    }
}
