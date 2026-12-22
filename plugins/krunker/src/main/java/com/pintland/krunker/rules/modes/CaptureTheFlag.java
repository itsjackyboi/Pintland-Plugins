package com.pintland.krunker.rules.modes;

import com.pintland.krunker.rules.Kill;
import com.pintland.krunker.rules.Match;
import com.pintland.krunker.rules.Mode;
import com.pintland.krunker.rules.ModeSettings;
import com.pintland.krunker.rules.ModeType;
import com.pintland.krunker.rules.Objective;
import com.pintland.krunker.rules.Side;
import com.pintland.krunker.rules.MatchEvents.FlagState;

import java.util.EnumMap;
import java.util.Map;
import java.util.UUID;

public final class CaptureTheFlag implements Mode {

    public static final ModeType TYPE = new ModeType("ctf", "Capture the Flag", "Bring their flag to your base.",
            4, ModeType.TEAMS, true, ModeSettings.of(300, 3).with("return-seconds", 15), CaptureTheFlag::new);

    private static final class Flag {
        FlagState state = FlagState.HOME;
        UUID carrier;
        int returnIn;
    }

    private final Map<Side.Team, Flag> flags = new EnumMap<>(Side.Team.class);
    private Match match;

    @Override
    public void start(Match match) {
        this.match = match;
        for (Side.Team t : Side.Team.values()) {
            flags.put(t, new Flag());
            match.events().flag(t, FlagState.HOME, null);
        }
    }

    @Override
    public void touched(UUID player, Objective objective) {
        Side.Team own = (Side.Team) match.side(player);
        if (objective instanceof Objective.Flag(Side.Team owner)) {
            Flag flag = flags.get(owner);
            if (owner != own && flag.state != FlagState.CARRIED) {
                set(owner, FlagState.CARRIED, player);
            } else if (owner == own && flag.state == FlagState.DROPPED) {
                set(owner, FlagState.HOME, player);
            }
        } else if (objective instanceof Objective.Base(Side.Team owner) && owner == own
                && isCarrier(player) && flags.get(own).state == FlagState.HOME) {
            set(own.other(), FlagState.HOME, player);
            match.countObjective(player);
            match.award(own, player, 1);
        }
    }

    @Override
    public void killed(Kill kill) {
        drop(kill.victim());
    }

    @Override
    public void left(UUID player, Side side) {
        drop(player);
    }

    private void drop(UUID player) {
        flags.forEach((owner, flag) -> {
            if (player.equals(flag.carrier)) set(owner, FlagState.DROPPED, player);
        });
    }

    @Override
    public void second() {
        flags.forEach((owner, flag) -> {
            if (flag.state == FlagState.DROPPED && --flag.returnIn <= 0) set(owner, FlagState.HOME, null);
        });
    }

    private void set(Side.Team owner, FlagState state, UUID player) {
        Flag flag = flags.get(owner);
        flag.state = state;
        flag.carrier = state == FlagState.CARRIED ? player : null;
        flag.returnIn = match.settings().get("return-seconds");
        match.events().flag(owner, state, player);
    }

    /** Carriers glow and can't double jump, throw pearls or lunge. */
    public boolean isCarrier(UUID player) {
        return flags.values().stream().anyMatch(f -> player.equals(f.carrier));
    }

    public FlagState state(Side.Team owner) {
        return flags.get(owner).state;
    }
}
