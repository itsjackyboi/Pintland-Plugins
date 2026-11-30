package com.pintland.horror.module;

import com.pintland.horror.HorrorPlugin;
import com.pintland.horror.effects.SanityRules;
import com.pintland.horror.session.HorrorSession;
import com.pintland.horror.session.PlayerState;
import com.pintland.horror.session.SurvivorCaughtEvent;
import java.util.List;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;

/**
 * Updates each survivor's hidden sanity once a second. Nothing about sanity is ever shown to the
 * player; it only changes what they hear and see (static lies, illusions).
 */
public final class SanityModule extends ListenerModule {

    private static final int PERIOD = 20;

    private SanityRules rules;

    public SanityModule(HorrorPlugin plugin) {
        super(plugin);
    }

    @Override
    public String key() {
        return "sanity";
    }

    @Override
    protected void onStart() {
        rules = plugin.sanityRules();
        every(PERIOD, this::tick);
    }

    private void tick() {
        HorrorSession session = plugin.session();
        List<Player> living = session.livingSurvivors();
        SanityRules.Tuning t = rules.tuning();
        double radiusSq = t.groupRadius() * t.groupRadius();
        for (Player p : living) {
            int group = 1;
            for (Player other : living) {
                if (other != p && other.getWorld().equals(p.getWorld())
                        && other.getLocation().distanceSquared(p.getLocation()) <= radiusSq) {
                    group++;
                }
            }
            PlayerState st = session.state(p.getUniqueId());
            st.sanity(rules.step(st.sanity(), group, st.threat().tier(), PERIOD / 20.0));
        }
    }

    @EventHandler
    public void onCatch(SurvivorCaughtEvent event) {
        for (Player p : plugin.session().livingSurvivors()) {
            if (p != event.victim() && p.getWorld().equals(event.location().getWorld())) {
                PlayerState st = plugin.session().state(p.getUniqueId());
                st.sanity(rules.afterCatch(st.sanity(), p.getLocation().distance(event.location())));
            }
        }
    }
}
