package com.miao.maidtools.client;

import com.miao.maidtools.About;
import com.miao.maidtools.HandbookRequest;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Read-only "growth handbook": a warm paper journal with seven tabs, wrapped cards, scrolling,
 * keyboard shortcuts and buttons to cycle loaded maids / refresh / close.
 */
public final class HandbookScreen extends Screen {
    private static final int INK = 0xFF3F3229;
    private static final int MUTED = 0xFF806C5A;
    private static final int PAPER = 0xFFF6EDDB;
    private static final int PAPER_LIGHT = 0xFFFFFCF6;
    private static final int PAPER_LINE = 0xFFE3D2B8;
    private static final int HEADER = 0xFF4B3A2F;
    private static final int HEADER_GOLD = 0xFFD9A85C;
    private static final int HEADER_TEXT = 0xFFFFF5E4;
    private static final int HEADER_SUB = 0xFFDCC8AA;
    private static final int TAB_IDLE = 0xFFE8D8BE;
    private static final int TAB_HOVER = 0xFFF2E4CD;
    private static final int TAB_ACTIVE = 0xFF5B4434;

    private record Card(int y, int height, String title, List<String> body, String tone) {}
    private record Hot(int x, int y, int w, int h) { boolean hit(double mx, double my) { return mx >= x && mx < x + w && my >= y && my < y + h; } }

    private final List<Hot> tabHots = new ArrayList<>();
    private CompoundTag data;
    private ListTag tabs = new ListTag();
    private final List<Card> cards = new ArrayList<>();
    private int tab;
    private double scroll, maxScroll;
    private int panelX, panelY, panelW, panelH, headerH, tabsY, tabH, contentTop, contentBottom, footerY;
    private int contentX, contentW, visibleH;
    private int titleX;

    public HandbookScreen(CompoundTag data) {
        super(Component.literal("女仆成长手账"));
        this.data = data == null ? new CompoundTag() : data.copy();
        this.tabs = this.data.getList("tabs", 10);
    }

    public void update(CompoundTag snapshot) {
        this.data = snapshot == null ? new CompoundTag() : snapshot.copy();
        this.tabs = data.getList("tabs", 10);
        if (tab >= tabs.size()) tab = Math.max(0, tabs.size() - 1);
        scroll = 0;
        layout();
    }

    @Override
    protected void init() {
        panelW = Math.min(width - 16, 560);
        panelH = Math.min(height - 12, 332);
        panelW = Math.max(280, panelW);
        panelH = Math.max(180, panelH);
        panelX = (width - panelW) / 2;
        panelY = (height - panelH) / 2;
        headerH = 42;
        tabsY = panelY + headerH + 6;
        tabH = 20;
        contentTop = tabsY + tabH + 8;
        footerY = panelY + panelH - 25;
        contentBottom = footerY - 4;
        contentX = panelX + 10;
        contentW = panelW - 20 - 10;
        visibleH = Math.max(20, contentBottom - contentTop);
        titleX = panelX + 23;
        layout();
    }

    private ListTag currentBlocks() {
        if (tab < 0 || tab >= tabs.size()) return new ListTag();
        return tabs.getCompound(tab).getList("blocks", 10);
    }

    private void layout() {
        cards.clear();
        tabHots.clear();
        if (panelW <= 0) return;
        int n = Math.max(1, tabs.size());
        int inner = panelW - 20;
        int tabW = inner / n;
        for (int i = 0; i < tabs.size(); i++) tabHots.add(new Hot(panelX + 10 + i * tabW, tabsY, tabW - 2, tabH));
        int bodyWidth = Math.max(40, contentW - 20);
        int y = 0;
        for (var tag : currentBlocks()) {
            var b = (CompoundTag) tag;
            String title = b.getString("title");
            String body = b.getString("body");
            List<String> lines = new ArrayList<>();
            for (String paragraph : body.split("\n", -1)) wrap(paragraph, bodyWidth, lines);
            if (title.length() > 0) title = font.plainSubstrByWidth(title, bodyWidth);
            int h = 7 + (title.isEmpty() ? 0 : 11) + lines.size() * 10 + 6;
            cards.add(new Card(y, h, title, lines, b.getString("tone")));
            y += h + 6;
        }
        int total = y + 2;
        maxScroll = Math.max(0, total - visibleH);
        scroll = Math.clamp(scroll, 0, maxScroll);
    }

    private void wrap(String paragraph, int maxWidth, List<String> out) {
        if (paragraph.isEmpty()) { out.add(""); return; }
        StringBuilder line = new StringBuilder();
        paragraph.codePoints().forEach(cp -> {
            String ch = new String(Character.toChars(cp));
            if (line.length() > 0 && font.width(line.toString() + ch) > maxWidth) {
                out.add(line.toString());
                line.setLength(0);
            }
            line.append(ch);
        });
        if (line.length() > 0) out.add(line.toString());
    }

    private static int toneAccent(String tone) {
        return switch (tone) {
            case "good" -> 0xFF3E8E6A;
            case "bad" -> 0xFFC05A48;
            case "note" -> 0xFFC4923E;
            default -> 0xFF95806A;
        };
    }

    private static int toneTitle(String tone) {
        return switch (tone) {
            case "good" -> 0xFF2B6B50;
            case "bad" -> 0xFFA24031;
            case "note" -> 0xFF8B5D16;
            default -> 0xFF5B4636;
        };
    }

    private static boolean inside(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics, mouseX, mouseY, partialTick);
        // journal shadow + frame + paper
        graphics.fill(panelX + 4, panelY + 5, panelX + panelW + 4, panelY + panelH + 5, 0x66000000);
        graphics.fill(panelX - 1, panelY - 1, panelX + panelW + 1, panelY + panelH + 1, 0xFF33261E);
        graphics.fill(panelX, panelY, panelX + panelW, panelY + panelH, PAPER);
        graphics.fill(panelX + 1, panelY + 1, panelX + panelW - 1, panelY + headerH, HEADER);
        graphics.fill(panelX + 1, panelY + headerH, panelX + panelW - 1, panelY + headerH + 2, HEADER_GOLD);

        // binding stitches
        for (int i = 0; i < 4; i++) graphics.fill(panelX + 11, panelY + 10 + i * 7, panelX + 14, panelY + 13 + i * 7, 0xFFB98B4B);

        String name = data.getString("name");
        if (name.isBlank()) name = "女仆成长手账";
        var pose = graphics.pose();
        pose.pushPose();
        try {
            pose.translate(titleX, panelY + 9, 0);
            pose.scale(1.32f, 1.32f, 1f);
            graphics.drawString(font, font.plainSubstrByWidth(name, Math.round((panelW - 120) / 1.32f)), 0, 0, HEADER_TEXT, true);
        } finally {
            pose.popPose();
        }
        String subtitle = data.getString("subtitle");
        graphics.drawString(font, font.plainSubstrByWidth(subtitle, panelW - 46), titleX, panelY + 28, HEADER_SUB, false);
        if (panelW >= 430) {
            String mark = "女仆成长手账";
            graphics.drawString(font, mark, panelX + panelW - 13 - font.width(mark), panelY + 15, HEADER_GOLD, false);
        }

        // tabs
        for (int i = 0; i < tabs.size(); i++) {
            Hot hot = tabHots.get(i);
            boolean active = i == tab, hover = hot.hit(mouseX, mouseY);
            int bg = active ? TAB_ACTIVE : hover ? TAB_HOVER : TAB_IDLE;
            graphics.fill(hot.x, hot.y, hot.x + hot.w, hot.y + hot.h, bg);
            if (active) graphics.fill(hot.x, hot.y + hot.h - 2, hot.x + hot.w, hot.y + hot.h, HEADER_GOLD);
            String label = tabs.getCompound(i).getString("label");
            graphics.drawCenteredString(font, label, hot.x + hot.w / 2, hot.y + 6, active ? HEADER_TEXT : 0xFF5B4636);
        }

        // content cards, clipped to the paper viewport
        graphics.enableScissor(panelX + 4, contentTop, panelX + panelW - 4, contentBottom);
        try {
            for (var card : cards) {
                int y = (int) Math.round(contentTop + card.y - scroll);
                if (y + card.height < contentTop - 2 || y > contentBottom + 2) continue;
                int x = contentX;
                graphics.fill(x + 1, y + 1, x + contentW + 1, y + card.height + 1, 0x12000000);
                graphics.fill(x, y, x + contentW, y + card.height, PAPER_LIGHT);
                graphics.fill(x, y, x + contentW, y + 1, PAPER_LINE);
                graphics.fill(x, y + card.height - 1, x + contentW, y + card.height, PAPER_LINE);
                graphics.fill(x, y, x + 1, y + card.height, PAPER_LINE);
                graphics.fill(x + contentW - 1, y, x + contentW, y + card.height, PAPER_LINE);
                graphics.fill(x, y, x + 3, y + card.height, toneAccent(card.tone));
                int textX = x + 11, textY = y + 6;
                if (!card.title.isEmpty()) {
                    graphics.drawString(font, card.title, textX, textY, toneTitle(card.tone), false);
                    textY += 11;
                }
                for (int i = 0; i < card.body.size(); i++) {
                    String line = card.body.get(i);
                    if (!line.isEmpty()) graphics.drawString(font, line, textX, textY + i * 10, INK, false);
                }
            }
        } finally {
            graphics.disableScissor();
        }

        // scrollbar
        if (maxScroll > 0) {
            int trackX = panelX + panelW - 8, trackY = contentTop, trackH = visibleH;
            graphics.fill(trackX, trackY, trackX + 4, trackY + trackH, 0xFFE0CEB2);
            int knobH = Math.max(18, (int) Math.round(trackH * trackH / (trackH + maxScroll)));
            int knobY = trackY + (int) Math.round((trackH - knobH) * (scroll / maxScroll));
            graphics.fill(trackX, knobY, trackX + 4, knobY + knobH, 0xFF9B7B58);
        }

        // footer buttons
        int by = footerY + 2, bh = 17;
        drawButton(graphics, prevHot(), "‹ 上一位", mouseX, mouseY, true);
        drawButton(graphics, nextHot(), "下一位 ›", mouseX, mouseY, true);
        drawButton(graphics, refreshHot(), "刷新", mouseX, mouseY, true);
        drawButton(graphics, closeHot(), "关闭", mouseX, mouseY, true);
        String hint = "1-" + Math.max(1, tabs.size()) + " 切页 · 滚轮翻阅";
        int hintX = panelX + 10 + 48 + 48 + 40 + 8;
        int closeX = closeHot().x;
        if (hintX + font.width(hint) < closeX - 6) {
            graphics.drawString(font, hint, hintX, by + 5, MUTED, false);
        }
        // Author line under the panel, shown only when the screen has room for it.
        int creditY = panelY + panelH + 5;
        if (creditY + 9 <= height) {
            graphics.drawCenteredString(font, About.FOOTER, width / 2, creditY, 0xFFD8C8AE);
        }
    }

    private Hot prevHot() { return new Hot(panelX + 10, footerY + 2, 48, 17); }
    private Hot nextHot() { return new Hot(panelX + 60, footerY + 2, 48, 17); }
    private Hot refreshHot() { return new Hot(panelX + 110, footerY + 2, 36, 17); }
    private Hot closeHot() { return new Hot(panelX + panelW - 10 - 36, footerY + 2, 36, 17); }

    private void drawButton(GuiGraphics g, Hot hot, String label, int mx, int my, boolean enabled) {
        boolean hover = hot.hit(mx, my);
        int bg = hover ? 0xFFF2E1C8 : 0xFFE9D8BE;
        g.fill(hot.x, hot.y, hot.x + hot.w, hot.y + hot.h, bg);
        g.fill(hot.x, hot.y, hot.x + hot.w, hot.y + 1, 0xFFD4BE9E);
        g.fill(hot.x, hot.y + hot.h - 1, hot.x + hot.w, hot.y + hot.h, 0xFFB89E7C);
        g.drawCenteredString(font, label, hot.x + hot.w / 2, hot.y + 4, enabled ? 0xFF4B3A2F : 0xFFAA987F);
    }

    private void click() {
        if (minecraft != null) minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0f));
    }

    private UUID maidId() {
        try { return UUID.fromString(data.getString("id")); } catch (RuntimeException ignored) { return new UUID(0, 0); }
    }

    private void request(int direction) {
        UUID id = maidId();
        if (id.getMostSignificantBits() == 0 && id.getLeastSignificantBits() == 0) return;
        PacketDistributor.sendToServer(new HandbookRequest(id, direction));
    }

    private void selectTab(int next) {
        if (next < 0 || next >= tabs.size() || next == tab) return;
        tab = next; scroll = 0; click(); layout();
    }

    private void setScroll(double value) { scroll = Math.clamp(value, 0, maxScroll); }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (button == 0) {
            for (int i = 0; i < tabHots.size(); i++) if (tabHots.get(i).hit(mx, my)) { selectTab(i); return true; }
            if (prevHot().hit(mx, my)) { click(); request(-1); return true; }
            if (nextHot().hit(mx, my)) { click(); request(1); return true; }
            if (refreshHot().hit(mx, my)) { click(); request(0); return true; }
            if (closeHot().hit(mx, my)) { click(); onClose(); return true; }
            if (inside(mx, my, panelX + panelW - 12, contentTop, 12, visibleH) && maxScroll > 0) {
                double ratio = (my - contentTop) / Math.max(1, visibleH);
                setScroll(ratio * maxScroll); return true;
            }
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        if (inside(mx, my, panelX, contentTop, panelW, visibleH)) {
            setScroll(scroll - scrollY * 24);
            return true;
        }
        return super.mouseScrolled(mx, my, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == 256) { onClose(); return true; }
        if (keyCode >= 49 && keyCode <= 57) {
            int index = keyCode - 49;
            if (index < tabs.size()) { selectTab(index); return true; }
        }
        if (keyCode == 262 || keyCode == 68) { selectTab(tab + 1); return true; } // right / D
        if (keyCode == 263 || keyCode == 65) { selectTab(tab - 1); return true; } // left / A
        if (keyCode == 264 || keyCode == 83) { setScroll(scroll + 24); return true; } // down / S
        if (keyCode == 265 || keyCode == 87) { setScroll(scroll - 24); return true; } // up / W
        if (keyCode == 266) { setScroll(scroll - visibleH); return true; } // page up
        if (keyCode == 267) { setScroll(scroll + visibleH); return true; } // page down
        if (keyCode == 81) { request(-1); return true; } // Q
        if (keyCode == 69) { request(1); return true; } // E
        if (keyCode == 82) { request(0); return true; } // R
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
