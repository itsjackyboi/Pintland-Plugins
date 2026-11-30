package com.pintland.seasons;

/**
 * The three Pintland seasons, plus the nine-day Holiday Keg that closes out each year.
 */
public enum Season {

    STORMTIDE("Stormtide", "stormtide", "§9", "The wet season. Dangerous seas."),
    GOLDSUN("Goldsun", "goldsun", "§e", "The dry, sunny season. Calm seas."),
    VEILFROST("Veilfrost", "veilfrost", "§d", "Days of night. Things best left alone tend to stir."),
    HOLIDAY_KEG("Holiday Keg", "holiday-keg", "§6", "The pirates gather at Sackbeard's tavern.");

    private final String displayName;
    private final String configKey;
    private final String colour;
    private final String flavour;

    Season(String displayName, String configKey, String colour, String flavour) {
        this.displayName = displayName;
        this.configKey = configKey;
        this.colour = colour;
        this.flavour = flavour;
    }

    public String displayName() {
        return displayName;
    }

    public String configKey() {
        return configKey;
    }

    public String colour() {
        return colour;
    }

    public String flavour() {
        return flavour;
    }

    /** Lenient lookup used by the admin override command. */
    public static Season fromInput(String input) {
        if (input == null) {
            return null;
        }
        String needle = input.trim().toLowerCase().replace('_', '-');
        for (Season season : values()) {
            if (season.configKey.equals(needle) || season.name().toLowerCase().equals(needle)) {
                return season;
            }
        }
        if (needle.equals("holiday") || needle.equals("keg")) {
            return HOLIDAY_KEG;
        }
        return null;
    }
}
