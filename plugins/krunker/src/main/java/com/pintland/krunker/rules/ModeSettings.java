package com.pintland.krunker.rules;

import java.util.HashMap;
import java.util.Map;

/** A mode's numbers. {@code seconds} 0 = no time limit, {@code target} 0 = no score limit. */
public record ModeSettings(int seconds, int target, Map<String, Integer> extra) {

    public ModeSettings {
        extra = Map.copyOf(extra);
    }

    public static ModeSettings of(int seconds, int target) {
        return new ModeSettings(seconds, target, Map.of());
    }

    public ModeSettings with(String key, int value) {
        Map<String, Integer> copy = new HashMap<>(extra);
        copy.put(key, value);
        return new ModeSettings(seconds, target, copy);
    }

    public int get(String key) {
        Integer value = extra.get(key);
        if (value == null) throw new IllegalArgumentException("Mode setting '" + key + "' is missing");
        return value;
    }
}
