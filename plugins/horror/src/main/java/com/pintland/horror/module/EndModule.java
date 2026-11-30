package com.pintland.horror.module;

import com.pintland.horror.HorrorPlugin;
import com.pintland.horror.config.Messages;
import com.pintland.horror.roster.RosterEntry;
import java.time.Duration;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

/** The loss and win titles, shown to every tagged player, after which effects switch off. */
public final class EndModule extends ListenerModule {

    public enum Outcome { LOSS, WIN }

    public EndModule(HorrorPlugin plugin) {
        super(plugin);
    }

    @Override
    public String key() {
        return "end-titles";
    }

    /** Shows the title for this outcome and schedules effects to switch off when it fades. */
    public void show(Outcome outcome) {
        Title title = title(outcome);
        for (RosterEntry e : plugin.roster().all()) {
            Player p = Bukkit.getPlayer(e.uuid());
            if (p != null) {
                p.showTitle(title);
            }
        }
        double seconds = plugin.getConfig().getDouble("end.title-seconds", 8);
        later(Math.round(seconds * 20) + plugin.getConfig().getInt("end.fade-in-ticks", 10), () -> plugin.session().stop());
    }

    /** The end title for an outcome, with the configured timings. */
    public Title title(Outcome outcome) {
        Messages msg = plugin.messages();
        String base = outcome == Outcome.LOSS ? "end.loss" : "end.win";
        double seconds = plugin.getConfig().getDouble("end.title-seconds", 8);
        int fadeIn = plugin.getConfig().getInt("end.fade-in-ticks", 10);
        int fadeOut = plugin.getConfig().getInt("end.fade-out-ticks", 20);
        return Title.title(msg.get(base + ".title"), msg.get(base + ".subtitle"),
                Title.Times.times(Duration.ofMillis(fadeIn * 50L), Duration.ofMillis((long) (seconds * 1000)),
                        Duration.ofMillis(fadeOut * 50L)));
    }
}
