package com.pintland.log.client.screen;

import com.google.gson.JsonObject;
import com.pintland.log.client.ImageCache;
import com.pintland.log.client.LogClient;
import com.pintland.log.client.PintlandLogClient;
import com.pintland.log.client.custom.BookTabs;
import com.pintland.log.common.Messages;
import com.pintland.log.common.RichText;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;

/**
 * New entries to review. Everything the book would once have written by itself waits here: the
 * player decides whether they want it, which tab it goes in, and how it's laid out. Accepting moves
 * it into the book; declining puts it in the Trash (nothing is ever thrown away); "Later" leaves it.
 *
 * <p>Also draws the hint over the game: a bobbing book with "3 new entries to review".
 */
public final class InboxScreen extends Screen {

    private static final String[] FORMATS = {"entry", "titled", "card", "margin-note"};
    private static final String[] FORMAT_NAMES = {"Plain entry", "Titled page", "Card", "Margin note"};
    private static final String[] PICTURE_FORMATS = {"polaroid", "tape", "corners"};
    private static final String[] PICTURE_NAMES = {"Polaroid", "Taped in", "Photo corners"};
    private static boolean hintInstalled;

    private final String back;
    private final Map<String, String> tabFor = new HashMap<>();
    private final Map<String, Integer> formatFor = new HashMap<>();
    private int first;

    public InboxScreen(String back) {
        super(Component.literal("New entries"));
        this.back = back;
    }

    /** The hint over the game while entries are waiting. */
    public static void installHint() {
        if (hintInstalled) {
            return;
        }
        hintInstalled = true;
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(PintlandLogClient.MOD_ID, "inbox_hint"), (g, tick) -> {
            Minecraft mc = Minecraft.getInstance();
            int n = LogClient.get().inbox().size();
            if (n == 0 || mc.screen != null || mc.options.hideGui || ViewfinderScreen.active()) {
                return;
            }
            double t = System.currentTimeMillis() / 1000.0;
            int alpha = (int) (170 + 85 * Math.sin(t * 2.2)); // breathes in and out
            int bob = (int) Math.round(Math.sin(t * 3) * 2);
            int x = g.guiWidth() - 150, y = 6 + bob;
            g.fill(x - 4, y - 3, x + 144, y + 15, (alpha / 2 << 24) | 0x201410);
            int ink = (alpha << 24) | 0xE6D6B4;
            g.blit(RenderPipelines.GUI_TEXTURED, Identifier.fromNamespaceAndPath("pintland_log", "textures/gui/icon_journal.png"),
                    x, y + 1, 0, 0, 9, 9, 9, 9, ink);
            String key = PintlandLogClient.openKey.getTranslatedKeyMessage().getString();
            g.drawString(mc.font, n + (n == 1 ? " new entry" : " new entries") + " to review (" + key + ")", x + 13, y + 2, ink, true);
        });
    }

    private List<Messages.Entry> items() {
        return LogClient.get().inbox();
    }

    private static boolean picture(Messages.Entry e) {
        return e.meta() != null && e.meta().has("image") && e.meta().get("image").getAsBoolean();
    }

    private String suggested(Messages.Entry e) {
        JsonObject m = e.meta();
        return m != null && m.has("suggestedTab") ? m.get("suggestedTab").getAsString() : "journal";
    }

    private String tab(Messages.Entry e) {
        return tabFor.computeIfAbsent(e.id(), k -> {
            // Everything starts in the Scratch Pad; the player moves it on from there if they like.
            String s = "quotes";
            return BookTabs.get(s) != null && !BookTabs.get(s).removed() ? s : "journal";
        });
    }

    private String title(String id) {
        BookTabs.Tab t = BookTabs.get(id);
        return t == null ? id : t.title();
    }

    private int rows() {
        return Math.max(1, (height - 80) / 46);
    }

    @Override
    protected void init() {
        List<Messages.Entry> list = items();
        if (list.isEmpty()) {
            minecraft.setScreen(LogClient.get().resumeScreen(back));
            return;
        }
        first = Math.max(0, Math.min(first, list.size() - 1));
        int x = width / 2 - 200, y = 34;
        List<BookTabs.Tab> dests = BookTabs.destinations();
        for (int i = first; i < Math.min(list.size(), first + rows()); i++) {
            Messages.Entry e = list.get(i);
            int ry = y + (i - first) * 46;
            boolean pic = picture(e);
            String[] names = pic ? PICTURE_NAMES : FORMAT_NAMES;
            int fi = formatFor.getOrDefault(e.id(), 0) % names.length;
            addRenderableWidget(Button.builder(Component.literal("Into: " + title(tab(e))), b -> {
                int k = 0;
                for (int j = 0; j < dests.size(); j++) {
                    if (dests.get(j).id().equals(tab(e))) {
                        k = j;
                    }
                }
                tabFor.put(e.id(), dests.get((k + 1) % dests.size()).id());
                rebuildWidgets();
            }).bounds(x + 230, ry, 100, 18).build());
            addRenderableWidget(Button.builder(Component.literal(names[fi]), b -> {
                formatFor.put(e.id(), fi + 1);
                rebuildWidgets();
            }).bounds(x + 332, ry, 70, 18).build());
            addRenderableWidget(Button.builder(Component.literal("Keep"), b -> {
                LogClient.get().inboxAction("accept", e, tab(e), (pic ? PICTURE_FORMATS : FORMATS)[fi]);
                rebuildWidgets();
            }).bounds(x + 230, ry + 20, 56, 18).build());
            addRenderableWidget(Button.builder(Component.literal("Later"), b -> {
                first++;
                rebuildWidgets();
            }).bounds(x + 288, ry + 20, 56, 18).build());
            addRenderableWidget(Button.builder(Component.literal("Toss"), b -> {
                LogClient.get().inboxAction("decline", e, null, null);
                rebuildWidgets();
            }).bounds(x + 346, ry + 20, 56, 18).build());
        }
        addRenderableWidget(Button.builder(Component.literal("Keep all"), b -> {
            for (Messages.Entry e : List.copyOf(items())) {
                LogClient.get().inboxAction("accept", e, tab(e), picture(e) ? "polaroid" : "entry");
            }
            minecraft.setScreen(LogClient.get().resumeScreen(back));
        }).bounds(x, height - 28, 150, 18).build());
        addRenderableWidget(Button.builder(Component.literal("Open the book"), b -> minecraft.setScreen(LogClient.get().resumeScreen(back)))
                .bounds(x + 252, height - 28, 150, 18).build());
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        minecraft.setScreen(LogClient.get().resumeScreen(back));
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        g.fill(0, 0, width, height, 0xE8201410);
        List<Messages.Entry> list = items();
        g.drawString(font, "New entries to review (" + list.size() + ")", width / 2 - 200, 12, 0xFFE6D6B4, false);
        g.drawString(font, "Keep what's worth keeping, choose its tab and look. Tossed entries are gone for good.", width / 2 - 200, 22, 0xFFB8A888, false);
        int x = width / 2 - 200, y = 34;
        for (int i = first; i < Math.min(list.size(), first + rows()); i++) {
            Messages.Entry e = list.get(i);
            int ry = y + (i - first) * 46;
            g.fill(x - 2, ry - 2, x + 404, ry + 42, 0xFFE8D6AC);
            JsonObject m = e.meta() == null ? new JsonObject() : e.meta();
            int tx = x + 2;
            if (picture(e)) {
                String ref = m.has("ref") ? m.get("ref").getAsString() : e.id();
                int rev = m.has("ref") ? m.get("refRev").getAsInt() : e.rev();
                Identifier tex = ImageCache.get().texture(ref, rev);
                if (tex != null) {
                    g.blit(RenderPipelines.GUI_TEXTURED, tex, x + 2, ry + 2, 0, 0, 48, 36, 48, 36);
                }
                tx += 52;
            } else if (m.has("item")) {
                g.renderItem(new net.minecraft.world.item.ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(
                        Identifier.parse(m.get("item").getAsString()))), x + 4, ry + 4);
                tx += 22;
            }
            String head = m.has("title") ? m.get("title").getAsString() : kind(e.type());
            g.drawString(font, head, tx, ry + 2, 0xFF5E1E14, false);
            int ly = ry + 13;
            for (FormattedCharSequence l : font.split(Component.literal(RichText.plain(e.text() == null ? "" : e.text())), 222 - (tx - x))) {
                if (ly > ry + 32) {
                    break;
                }
                g.drawString(font, l, tx, ly, 0xFF3A2414, false);
                ly += 10;
            }
        }
        super.render(g, mouseX, mouseY, delta);
    }

    private static String kind(String type) {
        return switch (type) {
            case "first-visit" -> "A new place";
            case "death" -> "A brush with death";
            case "notable-item" -> "Something notable";
            case "duckets-in" -> "Duckets in";
            case "duckets-out" -> "Duckets out";
            case "npc-met" -> "Someone new";
            case "specimen" -> "For the Field Guide";
            case "achievement" -> "Achievement";
            case "letter" -> "A letter";
            default -> "New entry";
        };
    }
}
