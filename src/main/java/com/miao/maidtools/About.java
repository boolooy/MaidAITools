package com.miao.maidtools;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/** Author, license and source line used by ---关于, /maidtools about, --help and the handbook footer. */
public final class About {
    public static final String NAME = "Maid AI Tools";
    public static final String AUTHOR = "b00l00y";
    public static final String LICENSE = "MIT";
    public static final String REPO = "https://github.com/boolooy/MaidAITools";
    public static final String FOOTER = NAME + " · " + AUTHOR;
    public static final String HELP_LINE = NAME + " · 作者 " + AUTHOR + " · " + LICENSE + " 开源许可";

    private About() {}

    public static String text() {
        return NAME + " · 作者 " + AUTHOR + " · " + LICENSE + " 开源许可\n"
                + "源码与反馈：" + REPO + "\n"
                + "非官方附属模组，与 Touhou Little Maid 作者、Touhou Project、Mojang、NeoForge 无隶属关系。";
    }

    public static void tell(ServerPlayer player) {
        if (player != null) player.sendSystemMessage(Component.literal("[" + NAME + "] " + text()));
    }
}
