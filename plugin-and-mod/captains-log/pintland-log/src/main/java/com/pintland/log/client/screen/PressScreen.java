package com.pintland.log.client.screen;

import com.pintland.log.client.LogClient;
import com.pintland.log.client.custom.PressedArt;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.ItemStack;

/**
 * The flower press: everything you carry that will press (flowers, saplings, leaves, ferns,
 * feathers, petals and more), shown fresh and as it will look pressed. Click one to put it between
 * the boards; it's ready after a while and lands in your field guide with a label in your hand.
 */
public final class PressScreen extends Screen {

    private static final Set<String> EXTRA = Set.of("fern", "large_fern", "short_grass", "tall_grass", "vine", "lily_pad", "seagrass", "kelp",
            "sea_pickle", "red_mushroom", "brown_mushroom", "feather", "glow_lichen", "azalea", "flowering_azalea", "pink_petals",
            "spore_blossom", "dead_bush", "hanging_roots", "moss_carpet", "wildflowers", "leaf_litter", "cactus_flower", "firefly_bush",
            "short_dry_grass", "tall_dry_grass", "bush", "sweet_berries", "glow_berries", "cocoa_beans", "wheat", "sugar_cane", "bamboo",
            "twisting_vines", "weeping_vines", "crimson_roots", "warped_roots", "nether_sprouts", "crimson_fungus", "warped_fungus",
            "pitcher_plant", "torchflower");

    private final String tab;
    private final List<String> items = new ArrayList<>();

    public PressScreen(String tab) {
        super(Component.literal("Flower press"));
        this.tab = tab;
    }

    private static boolean pressable(ItemStack s) {
        String path = BuiltInRegistries.ITEM.getKey(s.getItem()).getPath();
        return s.is(ItemTags.SMALL_FLOWERS) || s.is(ItemTags.FLOWERS) || s.is(ItemTags.SAPLINGS) || s.is(ItemTags.LEAVES) || EXTRA.contains(path);
    }

    @Override
    protected void init() {
        items.clear();
        Map<String, Integer> seen = new LinkedHashMap<>();
        if (minecraft.player != null) {
            for (ItemStack s : minecraft.player.getInventory().getNonEquipmentItems()) {
                if (!s.isEmpty() && pressable(s)) {
                    seen.merge(BuiltInRegistries.ITEM.getKey(s.getItem()).toString(), s.getCount(), Integer::sum);
                }
            }
        }
        items.addAll(seen.keySet());
        addRenderableWidget(Button.builder(Component.literal("Back"), b -> onClose()).bounds(width / 2 - 40, height - 30, 80, 18).build());
    }

    private int cellX(int i) {
        return width / 2 - 180 + (i % 6) * 60;
    }

    private int cellY(int i) {
        return 50 + (i / 6) * 64;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent e, boolean dbl) {
        if (super.mouseClicked(e, dbl)) {
            return true;
        }
        for (int i = 0; i < items.size(); i++) {
            if (e.x() >= cellX(i) && e.x() < cellX(i) + 56 && e.y() >= cellY(i) && e.y() < cellY(i) + 60) {
                LogClient.get().press(items.get(i));
                play();
                return true;
            }
        }
        return false;
    }

    private void play() {
        try {
            minecraft.getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
                    net.minecraft.sounds.SoundEvent.createVariableRangeEvent(Identifier.parse("minecraft:block.wood.place")), 0.8f));
        } catch (RuntimeException ignored) {
            // no sound, no matter
        }
    }

    @Override
    public void onClose() {
        minecraft.setScreen(new SettingsScreen(tab));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        g.fill(0, 0, width, height, 0xF0302014);
        g.drawCenteredString(font, "The flower press", width / 2, 12, 0xFFE6D6B4);
        int mins = Cfg.i(LogClient.get().config(), "customization.press-minutes", 20);
        g.drawCenteredString(font, "Click something you carry to press it. Ready in " + mins + " minute(s); it goes in your field guide.",
                width / 2, 26, 0xFFB8A888);
        if (items.isEmpty()) {
            g.drawCenteredString(font, "You aren't carrying anything that will press. Pick a flower, a leaf, a fern or a feather.", width / 2, 80, 0xFFE0C890);
        }
        for (int i = 0; i < items.size(); i++) {
            int x = cellX(i), y = cellY(i);
            boolean hover = mouseX >= x && mouseX < x + 56 && mouseY >= y && mouseY < y + 60;
            g.fill(x, y, x + 56, y + 60, hover ? 0xFFF0E2BC : 0xFFE8D6AC);
            g.renderItem(new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.parse(items.get(i)))), x + 4, y + 4);
            Identifier pressed = PressedArt.texture(items.get(i));
            if (pressed != null) {
                g.pose().pushMatrix();
                g.pose().translate(x + 4, y + 20);
                g.pose().scale(2, 2);
                g.blit(RenderPipelines.GUI_TEXTURED, pressed, 0, 0, 0, 0, 24, 20, 24, 20);
                g.pose().popMatrix();
            }
            g.fill(x + 22, y + 8, x + 52, y + 9, 0x60402010);
            g.drawString(font, "->", x + 26, y + 6, 0xFF7A5B3E, false);
        }
        String n = LogClient.get().notice();
        if (n != null) {
            g.drawCenteredString(font, n, width / 2, height - 44, 0xFFE0C890);
        }
        super.render(g, mouseX, mouseY, delta);
    }
}
