package com.pintland.lastorders.match;

import com.pintland.minigameshub.api.MinigameMatch;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.TextDisplay;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import net.kyori.adventure.text.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Everything a match shows in the world: only displays, never blocks. All of it is known to the hub too, for crashes. */
final class Props {

    private final Plugin plugin;
    private final MinigameMatch match;
    private final List<Entity> round = new ArrayList<>();

    Props(Plugin plugin, MinigameMatch match) {
        this.plugin = plugin;
        this.match = match;
    }

    /** Gone at the end of the round at the latest. */
    <T extends Entity> T forRound(T entity) {
        round.removeIf(e -> !e.isValid());
        round.add(entity);
        return entity;
    }

    void clearRound() {
        round.forEach(Entity::remove);
        round.clear();
    }

    /** A block of this size with its middle at the spot. */
    BlockDisplay block(Location at, Material m, float x, float y, float z) {
        Location l = at.clone();
        l.setPitch(0);
        l.setYaw(0);
        return match.track(l.getWorld().spawn(l, BlockDisplay.class, d -> {
            d.setPersistent(false);
            d.setBlock(m.createBlockData());
            d.setTransformation(sized(x, y, z));
            d.setBrightness(new Display.Brightness(12, 15));
            d.setViewRange(4);
        }));
    }

    static Transformation sized(float x, float y, float z) {
        return new Transformation(new Vector3f(-x / 2, -y / 2, -z / 2), new Quaternionf(), new Vector3f(x, y, z), new Quaternionf());
    }

    TextDisplay text(Location at, Component text, float scale, boolean throughWalls) {
        return match.track(at.getWorld().spawn(at, TextDisplay.class, d -> {
            d.setPersistent(false);
            d.text(text);
            d.setBillboard(Display.Billboard.CENTER);
            d.setBackgroundColor(org.bukkit.Color.fromARGB(0, 0, 0, 0));
            d.setSeeThrough(throughWalls);
            d.setBrightness(new Display.Brightness(15, 15));
            d.setTransformation(new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(scale), new Quaternionf()));
            d.setViewRange(4);
        }));
    }

    /** Only these players see it. */
    void onlyFor(Entity e, Iterable<Member> who) {
        e.setVisibleByDefault(false);
        for (Member m : who) m.player.showEntity(plugin, e);
    }

    void hideFrom(Entity e, Member who) {
        who.player.hideEntity(plugin, e);
    }

    static void smooth(Display d, Consumer<Display> change, int ticks) {
        d.setInterpolationDelay(0);
        d.setInterpolationDuration(ticks);
        change.accept(d);
    }
}
