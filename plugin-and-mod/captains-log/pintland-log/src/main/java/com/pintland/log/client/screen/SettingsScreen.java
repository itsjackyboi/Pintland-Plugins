package com.pintland.log.client.screen;

import com.pintland.log.client.LogClient;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * The way into everything a player can make their own: how the book looks, its tabs, what it
 * records, the flower press, stamps and seals, the camera and pictures, crews, and export.
 */
public final class SettingsScreen extends Screen {

    private static final String[][] SEALS = {{"#8C1E14", "Red"}, {"#1F3F6B", "Navy"}, {"#2F5A2A", "Green"},
            {"#2A1A10", "Black"}, {"#8A6414", "Gold"}, {"#5A3A6A", "Purple"}};

    private final String tab;

    public SettingsScreen(String tab) {
        super(Component.literal("Make it yours"));
        this.tab = tab;
    }

    @Override
    protected void init() {
        LogClient lc = LogClient.get();
        int x = width / 2 - 150, y = height / 2 - 100, w = 145, gap = 22;
        addRenderableWidget(Button.builder(Component.literal("Journal style..."), b -> minecraft.setScreen(new StyleScreen(tab))).bounds(x, y, w, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Tabs..."), b -> minecraft.setScreen(new TabsScreen(tab))).bounds(x + 155, y, w, 20).build());
        addRenderableWidget(Button.builder(Component.literal("What my book records..."), b -> minecraft.setScreen(new LoggingScreen(tab)))
                .bounds(x, y + gap, w, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Flower press..."), b -> minecraft.setScreen(new PressScreen(tab)))
                .bounds(x + 155, y + gap, w, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Stamp & seal designer..."), b -> minecraft.setScreen(new CosmeticScreen(tab)))
                .bounds(x, y + gap * 2, w, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Camera"), b -> {
            minecraft.setScreen(null);
            ViewfinderScreen.open("photos");
        }).bounds(x + 155, y + gap * 2, w, 20).build());
        Button add = addRenderableWidget(Button.builder(Component.literal("Add a picture from my computer..."), b -> PhotoScreen.choose("photos"))
                .bounds(x, y + gap * 3, w, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Achievements..."), b -> minecraft.setScreen(new AchievementsScreen(this)))
                .bounds(x + 155, y + gap * 3, w, 20).build());
        add.active = Cfg.b(lc.config(), "customization.allow-uploads", true);
        String seal = lc.setting("seal-color", "#8C1E14");
        int sealIdx = 0;
        for (int k = 0; k < SEALS.length; k++) {
            if (SEALS[k][0].equalsIgnoreCase(seal)) {
                sealIdx = k;
            }
        }
        int next = (sealIdx + 1) % SEALS.length;
        addRenderableWidget(Button.builder(Component.literal("Wax seal: " + SEALS[sealIdx][1]), b -> {
            lc.saveSetting("seal-color", SEALS[next][0]);
            rebuildWidgets();
        }).bounds(x, y + gap * 4, w, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Ship's log crews..."), b -> minecraft.setScreen(new CrewScreen(tab)))
                .bounds(x + 155, y + gap * 4, w, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Export my whole log"), b -> {
            lc.requestExport();
            lc.showNotice("Bundling your log... it will be saved in .minecraft/pintland-log/exports/");
        }).bounds(x, y + gap * 5, w, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Back to the book"), b -> onClose()).bounds(x + 155, y + gap * 5, w, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Replay the tour"), b -> {
            LogBookScreen book = new LogBookScreen(tab);
            minecraft.setScreen(book);
            minecraft.setScreen(new TourScreen(book));
        }).bounds(x, y + gap * 6, w, 20).build());
        addRenderableWidget(Button.builder(Component.literal("How to use your book"), b -> minecraft.setScreen(new LogBookScreen("journal")))
                .bounds(x + 155, y + gap * 6, w, 20).build());
    }

    @Override
    public void onClose() {
        minecraft.setScreen(new LogBookScreen(tab));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onFilesDrop(java.util.List<java.nio.file.Path> files) {
        if (!files.isEmpty()) {
            String err = PhotoScreen.fromFile(files.get(0), "photos");
            if (err != null) {
                LogClient.get().showNotice(err);
            }
        }
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        int x = width / 2 - 160, y = height / 2 - 122;
        g.fill(x, y, x + 320, y + 250, 0xF0402818);
        g.drawCenteredString(font, "Make it yours", width / 2, y + 8, 0xFFE6D6B4);
        g.drawCenteredString(font, "Tip: drop a picture file on this window to add it to your book.", width / 2, y + 236, 0xFFB8A888);
        String n = LogClient.get().notice();
        if (n != null) {
            g.drawCenteredString(font, n, width / 2, y + 224, 0xFFE0C890);
        }
        super.render(g, mouseX, mouseY, delta);
    }
}
