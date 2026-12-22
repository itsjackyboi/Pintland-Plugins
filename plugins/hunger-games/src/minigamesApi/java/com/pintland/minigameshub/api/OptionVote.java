package com.pintland.minigameshub.api;

import org.bukkit.Material;

import java.util.List;

/**
 * Something players vote on before a game starts, such as a mode or a style. Two or three choices are shown,
 * drawn at random if there are more. Read the result with {@link MinigameMatch#option(String)}.
 *
 * @param id      permanent id, e.g. "mode"
 * @param title   shown in the pop-up, e.g. "Mode"
 * @param choices everything players could be offered
 * @param popup   votes with the same number share one pop-up (two at most)
 */
public record OptionVote(String id, String title, List<Choice> choices, int popup) {

    /** @param minPlayers the choice is only offered with at least this many players */
    public record Choice(String id, String name, List<String> description, Material icon, int minPlayers) {

        public Choice {
            description = List.copyOf(description);
        }

        public Choice(String id, String name, Material icon, String... description) {
            this(id, name, List.of(description), icon, 1);
        }

        public Choice needs(int players) {
            return new Choice(id, name, description, icon, players);
        }
    }

    public OptionVote {
        choices = List.copyOf(choices);
    }

    public OptionVote(String id, String title, Choice... choices) {
        this(id, title, List.of(choices), 1);
    }

    /** The same vote in another pop-up. */
    public OptionVote inPopup(int number) {
        return new OptionVote(id, title, choices, number);
    }
}
