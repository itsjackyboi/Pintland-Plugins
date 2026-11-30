package com.pintland.log.client.screen;

import com.pintland.log.client.LogClient;
import com.pintland.log.client.custom.BookTabs;
import com.pintland.log.client.custom.JournalStyle;
import com.pintland.log.common.Palettes;
import com.pintland.log.common.Protocol;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/**
 * The book's tabs: reorder, rename, recolour, give any icon (or the item in your hand), hide,
 * add your own, or delete one. Deleting asks where its pages go, another tab or the Trash, and
 * nothing is thrown away. Deleted tabs wait under "Removed" and come back with one click. The
 * Trash itself can't be hidden or deleted.
 */
public final class TabsScreen extends Screen {

    private static final String[] ICONS = {"icon_log", "icon_journal", "icon_sketch", "icon_place", "icon_people", "icon_quote", "icon_ledger",
            "icon_leaf", "icon_ship", "icon_star", "icon_skull", "icon_letter", "tool_camera"};

    private final String back;
    private final List<BookTabs.Tab> tabs = new ArrayList<>();
    private int selected = 0;
    private EditBox name, newTab;
    private String nameText, newText = "";
    private boolean deleting;
    private int into = -1; // -1 = the Trash

    public TabsScreen(String back) {
        super(Component.literal("Tabs"));
        this.back = back;
        tabs.addAll(BookTabs.all());
    }

    private boolean locked() {
        return Cfg.arr(LogClient.get().config(), "customization.locks").toString().contains("\"tabs\"");
    }

    private BookTabs.Tab sel() {
        return selected >= 0 && selected < tabs.size() ? tabs.get(selected) : null;
    }

    private void replace(BookTabs.Tab t) {
        tabs.set(selected, t);
        BookTabs.save(tabs, null);
        rebuildWidgets();
    }

    @Override
    protected void init() {
        int x = width / 2 - 200, y = 30;
        for (int i = 0; i < tabs.size(); i++) {
            BookTabs.Tab t = tabs.get(i);
            int k = i;
            String mark = t.removed() ? " (removed)" : t.hidden() ? " (hidden)" : "";
            addRenderableWidget(Button.builder(Component.literal((selected == i ? "> " : "") + t.title() + mark), b -> {
                selected = k;
                nameText = null;
                deleting = false;
                rebuildWidgets();
            }).bounds(x + 16, y + i * 18, 150, 16).build());
        }
        BookTabs.Tab t = sel();
        int rx = width / 2 - 20, ry = 30;
        addRenderableWidget(Button.builder(Component.literal("Back to the book"), b -> onClose()).bounds(rx, height - 26, 150, 18).build());
        if (t == null) {
            return;
        }
        if (locked()) {
            return; // the admin keeps tabs fixed; the list is shown for reference
        }
        boolean trash = "trash".equals(t.id());
        addRenderableWidget(Button.builder(Component.literal("Move up"), b -> move(-1)).bounds(rx, ry, 74, 18).build());
        addRenderableWidget(Button.builder(Component.literal("Move down"), b -> move(1)).bounds(rx + 76, ry, 74, 18).build());
        name = new EditBox(font, rx, ry + 24, 150, 16, Component.literal("Name"));
        name.setMaxLength(24);
        name.setValue(nameText == null ? t.title() : nameText);
        name.setResponder(v -> nameText = v);
        addRenderableWidget(name);
        addRenderableWidget(Button.builder(Component.literal("Rename"), b -> {
            if (nameText != null && !nameText.isBlank()) {
                replace(new BookTabs.Tab(t.id(), nameText.strip(), t.color(), t.icon(), t.iconItem(), t.hidden(), t.removed(), t.into(), t.custom(), t.kind()));
            }
        }).bounds(rx + 152, ry + 23, 50, 18).build());
        int[] colors = colors();
        for (int i = 0; i < colors.length; i++) {
            int c = colors[i];
            addRenderableWidget(Button.builder(Component.literal(""), b -> replace(new BookTabs.Tab(t.id(), t.title(), c, t.icon(), t.iconItem(),
                    t.hidden(), t.removed(), t.into(), t.custom(), t.kind()))).bounds(rx + (i % 11) * 17, ry + 46 + (i / 11) * 17, 15, 15).build());
        }
        for (int i = 0; i < ICONS.length; i++) {
            String icon = "pintland_log:gui/" + ICONS[i];
            addRenderableWidget(Button.builder(Component.literal(""), b -> replace(new BookTabs.Tab(t.id(), t.title(), t.color(), icon, null,
                    t.hidden(), t.removed(), t.into(), t.custom(), t.kind()))).bounds(rx + (i % 11) * 17, ry + 84 + (i / 11) * 17, 15, 15).build());
        }
        addRenderableWidget(Button.builder(Component.literal("Use the item in my hand as the icon"), b -> {
            ItemStack held = minecraft.player == null ? ItemStack.EMPTY : minecraft.player.getMainHandItem();
            if (!held.isEmpty()) {
                replace(new BookTabs.Tab(t.id(), t.title(), t.color(), t.icon(), BuiltInRegistries.ITEM.getKey(held.getItem()).toString(),
                        t.hidden(), t.removed(), t.into(), t.custom(), t.kind()));
            }
        }).bounds(rx, ry + 120, 202, 18).build());
        if (!trash) {
            if (t.removed()) {
                addRenderableWidget(Button.builder(Component.literal("Bring this tab back"), b -> replace(new BookTabs.Tab(t.id(), t.title(), t.color(),
                        t.icon(), t.iconItem(), false, false, null, t.custom(), t.kind()))).bounds(rx, ry + 144, 202, 18).build());
            } else {
                addRenderableWidget(Button.builder(Component.literal(t.hidden() ? "Show on the book" : "Hide from the book"), b -> replace(
                        new BookTabs.Tab(t.id(), t.title(), t.color(), t.icon(), t.iconItem(), !t.hidden(), false, null, t.custom(), t.kind())))
                        .bounds(rx, ry + 144, 100, 18).build());
                addRenderableWidget(Button.builder(Component.literal(deleting ? "Cancel delete" : "Delete tab..."), b -> {
                    deleting = !deleting;
                    rebuildWidgets();
                }).bounds(rx + 102, ry + 144, 100, 18).build());
                if (deleting) {
                    List<BookTabs.Tab> dests = tabs.stream().filter(d -> !d.removed() && !d.id().equals(t.id()) && !"trash".equals(d.id())).toList();
                    String target = into < 0 || into >= dests.size() ? "the Trash" : dests.get(into).title();
                    addRenderableWidget(Button.builder(Component.literal("Its pages go to: " + target), b -> {
                        into = into + 1 >= dests.size() ? -1 : into + 1;
                        rebuildWidgets();
                    }).bounds(rx, ry + 166, 202, 18).build());
                    addRenderableWidget(Button.builder(Component.literal("Delete \"" + t.title() + "\""), b -> {
                        String dest = into < 0 || into >= dests.size() ? null : dests.get(into).id();
                        LogClient.get().deleteTab(t.id(), dest);
                        deleting = false;
                        replace(new BookTabs.Tab(t.id(), t.title(), t.color(), t.icon(), t.iconItem(), false, true, dest, t.custom(), t.kind()));
                    }).bounds(rx, ry + 188, 202, 18).build());
                }
            }
        }
        // add a tab of your own
        int maxCustom = Cfg.i(LogClient.get().config(), "customization.max-custom-tabs", 12);
        long custom = tabs.stream().filter(BookTabs.Tab::custom).count();
        newTab = new EditBox(font, rx, height - 70, 150, 16, Component.literal("New tab"));
        newTab.setHint(Component.literal("a tab of your own..."));
        newTab.setMaxLength(24);
        newTab.setValue(newText);
        newTab.setResponder(v -> newText = v);
        addRenderableWidget(newTab);
        addRenderableWidget(Button.builder(Component.literal("Add"), b -> {
            if (newText.isBlank() || custom >= maxCustom) {
                LogClient.get().showNotice(custom >= maxCustom ? "You have the most tabs this server allows (" + maxCustom + ")." : "Name it first.");
                return;
            }
            String id = Protocol.CUSTOM_TAB_PREFIX + newText.strip().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
            if (tabs.stream().anyMatch(x2 -> x2.id().equals(id))) {
                LogClient.get().showNotice("You already have a tab called that.");
                return;
            }
            int at = Math.max(0, tabs.size() - 1); // before the Trash
            tabs.add(at, new BookTabs.Tab(id, newText.strip(), 0xFF5A4A3A, "pintland_log:gui/icon_journal", null, false, false, null, true, "journal"));
            selected = at;
            newText = "";
            BookTabs.save(tabs, null);
            rebuildWidgets();
        }).bounds(rx + 152, height - 71, 50, 18).build());
    }

    private void move(int dir) {
        int to = selected + dir;
        if (to < 0 || to >= tabs.size()) {
            return;
        }
        BookTabs.Tab t = tabs.remove(selected);
        tabs.add(to, t);
        selected = to;
        BookTabs.save(tabs, null);
        rebuildWidgets();
    }

    private static int[] colors() {
        int[] out = new int[Palettes.INKS.length + Palettes.DYES.length];
        System.arraycopy(Palettes.INKS, 0, out, 0, Palettes.INKS.length);
        System.arraycopy(Palettes.DYES, 0, out, Palettes.INKS.length, Palettes.DYES.length);
        return out;
    }

    @Override
    public void onClose() {
        minecraft.setScreen(new SettingsScreen(back));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        g.fill(0, 0, width, height, 0xF0201410);
        g.drawString(font, "Your tabs" + (locked() ? " (fixed on this server)" : ""), width / 2 - 200, 12, 0xFFE6D6B4, false);
        int x = width / 2 - 200, y = 30;
        for (int i = 0; i < tabs.size(); i++) {
            BookTabs.Tab t = tabs.get(i);
            g.fill(x, y + i * 18 + 2, x + 12, y + i * 18 + 14, t.color());
        }
        super.render(g, mouseX, mouseY, delta);
        BookTabs.Tab t = sel();
        if (t != null && !locked()) {
            int rx = width / 2 - 20, ry = 30;
            int[] colors = colors();
            for (int i = 0; i < colors.length; i++) {
                g.fill(rx + (i % 11) * 17 + 2, ry + 46 + (i / 11) * 17 + 2, rx + (i % 11) * 17 + 13, ry + 46 + (i / 11) * 17 + 13, colors[i]);
            }
            if (LogClient.get().bundle().isActive()) {
                for (int i = 0; i < ICONS.length; i++) {
                    g.blit(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED, Cfg.texture("pintland_log:gui/" + ICONS[i]),
                            rx + (i % 11) * 17 + 3, ry + 84 + (i / 11) * 17 + 3, 0, 0, 9, 9, 9, 9, 0xFFF2E6C8);
                }
            }
        }
        String n = LogClient.get().notice();
        if (n != null) {
            g.drawString(font, n, width / 2 - 200, height - 14, 0xFFE0C890, false);
        }
    }

    static int hexColor(String s) {
        return JournalStyle.parseColor(s, 0xFF5A4A3A);
    }
}
