package com.pintland.krunker.game;

import com.pintland.krunker.rules.Side;
import com.pintland.minigameshub.api.MinigameMatch;
import net.kyori.adventure.text.Component;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/** Flags, tags and the hill's ring. All of them are display entities: nothing is ever placed in the world. */
final class Props {

    private static final int DOTS = 24;

    private final MinigameMatch match;

    Props(MinigameMatch match) {
        this.match = match;
    }

    static Color colour(Side.Team team) {
        return team == Side.Team.RED ? Color.fromRGB(0xFF5555) : Color.fromRGB(0x5555FF);
    }

    private <T extends Entity> T spawn(Location at, Class<T> type, java.util.function.Consumer<T> setup) {
        Location flat = at.clone();
        flat.setYaw(0);
        flat.setPitch(0);
        return match.track(flat.getWorld().spawn(flat, type, e -> {
            e.setPersistent(false);
            if (e instanceof Display d) d.setBrightness(new Display.Brightness(15, 15));
            setup.accept(e);
        }));
    }

    private static Transformation shape(float x, float y, float z, float sx, float sy, float sz) {
        return new Transformation(new Vector3f(x, y, z), new Quaternionf(), new Vector3f(sx, sy, sz), new Quaternionf());
    }

    ItemDisplay flag(Location at, Side.Team team) {
        return spawn(at.clone().add(0, 1.2, 0), ItemDisplay.class, d -> {
            d.setItemStack(new ItemStack(team == Side.Team.RED ? Material.RED_BANNER : Material.BLUE_BANNER));
            d.setTransformation(shape(0, 0, 0, 1.8f, 1.8f, 1.8f));
            d.setGlowing(true);
            d.setGlowColorOverride(colour(team));
            d.setTeleportDuration(2);
        });
    }

    /** A coloured plate on the ground with the base's name above it. */
    void base(Location at, Side.Team team, Component name) {
        spawn(at, BlockDisplay.class, d -> {
            d.setBlock((team == Side.Team.RED ? Material.RED_CONCRETE : Material.BLUE_CONCRETE).createBlockData());
            d.setTransformation(shape(-1.5f, 0.01f, -1.5f, 3, 0.05f, 3));
        });
        label(at.clone().add(0, 3.6, 0), name);
    }

    TextDisplay label(Location at, Component text) {
        return spawn(at, TextDisplay.class, d -> {
            d.text(text);
            d.setBillboard(Display.Billboard.CENTER);
        });
    }

    ItemDisplay tag(Location at, Side.Team team) {
        return spawn(at.clone().add(0, 0.7, 0), ItemDisplay.class, d -> {
            d.setItemStack(new ItemStack(Material.NAME_TAG));
            d.setBillboard(Display.Billboard.VERTICAL);
            d.setTransformation(shape(0, 0, 0, 0.9f, 0.9f, 0.9f));
            d.setGlowing(true);
            d.setGlowColorOverride(colour(team));
        });
    }

    /** The edge of a hill zone, following the ground. */
    final class Ring {
        private final List<BlockDisplay> dots = new ArrayList<>();
        private final TextDisplay label;
        private Material shown;

        Ring(Location middle, double radius, Component name, java.util.function.UnaryOperator<Location> ground) {
            for (int i = 0; i < DOTS; i++) {
                double angle = Math.PI * 2 * i / DOTS;
                Location at = ground.apply(middle.clone().add(Math.cos(angle) * radius, 0, Math.sin(angle) * radius));
                dots.add(spawn(at, BlockDisplay.class, d -> {
                    d.setBlock(Material.WHITE_CONCRETE.createBlockData());
                    d.setTransformation(shape(-0.2f, 0.01f, -0.2f, 0.4f, 0.35f, 0.4f));
                }));
            }
            label = label(middle.clone().add(0, 3, 0), name);
        }

        void colour(Material block) {
            if (block == shown) return;
            shown = block;
            for (BlockDisplay d : dots) d.setBlock(block.createBlockData());
        }

        void remove() {
            dots.forEach(Entity::remove);
            label.remove();
        }
    }
}
