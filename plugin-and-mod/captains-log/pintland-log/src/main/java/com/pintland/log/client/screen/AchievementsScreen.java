package com.pintland.log.client.screen;

import com.pintland.log.client.LogClient;
import com.pintland.log.common.Messages;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

/**
 * Every Captain's Log achievement with its progress and what it unlocks for the scrapbook tray,
 * easiest first. Filter by tier; scroll for more.
 */
public final class AchievementsScreen extends Screen {

    private static final String[] TIERS = {"all", "easy", "medium", "hard", "dedicated"};
    private static final int[] TIER_COLORS = {0xFFE8D6AC, 0xFF8FCB7A, 0xFF7AB0E0, 0xFFE0A050, 0xFFD070D0};
    private final Screen back;
    private int tier, scroll;

    public AchievementsScreen(Screen back) {
        super(Component.literal("Achievements"));
        this.back = back;
    }

    @Override
    protected void init() {
        int x = 8;
        for (int i = 0; i < TIERS.length; i++) {
            int k = i;
            String label = (tier == i ? "> " : "") + Character.toUpperCase(TIERS[i].charAt(0)) + TIERS[i].substring(1);
            addRenderableWidget(Button.builder(Component.literal(label), b -> {
                tier = k;
                scroll = 0;
                rebuildWidgets();
            }).bounds(x, 22, 70, 16).build());
            x += 72;
        }
        addRenderableWidget(Button.builder(Component.literal("Done"), b -> onClose()).bounds(width - 68, height - 24, 60, 18).build());
    }

    private List<Messages.AchievementInfo> shown() {
        List<Messages.AchievementInfo> out = new ArrayList<>();
        for (Messages.AchievementInfo a : LogClient.get().scrapState().achievements()) {
            if (tier == 0 || TIERS[tier].equals(a.tier())) {
                out.add(a);
            }
        }
        return out;
    }

    private static int tierColor(String t) {
        for (int i = 1; i < TIERS.length; i++) {
            if (TIERS[i].equals(t)) {
                return TIER_COLORS[i];
            }
        }
        return TIER_COLORS[0];
    }

    @Override
    public boolean mouseScrolled(double x, double y, double sx, double sy) {
        scroll = Math.max(0, scroll + (sy > 0 ? -1 : 1));
        return true;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        g.fill(0, 0, width, height, 0xF0201410);
        List<Messages.AchievementInfo> all = LogClient.get().scrapState().achievements();
        long earned = all.stream().filter(Messages.AchievementInfo::earned).count();
        g.drawString(font, "Captain's Log achievements: " + earned + " of " + all.size() + " earned", 8, 8, 0xFFE8D6AC, false);
        super.render(g, mouseX, mouseY, delta);
        List<Messages.AchievementInfo> list = shown();
        if (list.isEmpty()) {
            g.drawString(font, all.isEmpty() ? "Waiting for the server..." : "None in this tier.", 8, 48, 0xFF9C8A6A, false);
            return;
        }
        int rowH = 34, top = 44, rows = Math.max(1, (height - top - 30) / rowH);
        scroll = Math.min(scroll, Math.max(0, list.size() - rows));
        int y = top, w = width - 16;
        for (int i = scroll; i < list.size() && y + rowH <= height - 28; i++) {
            Messages.AchievementInfo a = list.get(i);
            g.fill(8, y, 8 + w, y + rowH - 3, a.earned() ? 0x40508040 : 0x30000000);
            g.fill(8, y, 11, y + rowH - 3, tierColor(a.tier()));
            g.drawString(font, (a.earned() ? "✔ " : "") + a.name(), 16, y + 3, a.earned() ? 0xFFB8E0A0 : 0xFFE8D6AC, false);
            String right = a.tier() + (a.yours() ? " (owner's art)" : "");
            g.drawString(font, right, 8 + w - font.width(right) - 4, y + 3, tierColor(a.tier()), false);
            List<FormattedCharSequence> how = font.split(Component.literal(a.how()), w / 2 - 12);
            if (!how.isEmpty()) {
                g.drawString(font, how.get(0), 16, y + 14, 0xFFB8A888, false);
            }
            if (!a.reward().isEmpty()) {
                String r = "Unlocks: " + a.reward();
                g.drawString(font, font.plainSubstrByWidth(r, w / 2 - 20), 8 + w / 2, y + 14, 0xFFE0C070, false);
            }
            int bw = Math.min(160, w / 3), bx = 16, by = y + 25;
            g.fill(bx, by, bx + bw, by + 3, 0xFF100804);
            int have = Math.min(a.have(), a.need());
            g.fill(bx, by, bx + bw * have / Math.max(1, a.need()), by + 3, a.earned() ? 0xFF8FCB7A : 0xFFC09040);
            g.drawString(font, have + " / " + a.need(), bx + bw + 6, by - 3, 0xFF9C8A6A, false);
            y += rowH;
        }
    }

    @Override
    public void onClose() {
        minecraft.setScreen(back);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
