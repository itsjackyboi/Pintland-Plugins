package com.pintland.log.server.scrap;

import java.util.List;
import java.util.Locale;

/** Display names and mock-Latin names for field guide plates. Pure, so it is unit tested. */
public final class SpecimenNames {
    private SpecimenNames() {}

    private static final List<String> EPITHETS = List.of("vulgaris", "maritimus", "ebrius", "horribilis", "grogensis",
            "nocturnus", "minor", "major", "putridus", "pintlandica", "insolens", "sobrius", "saltatrix", "fumosus");

    public static String pretty(String key) {
        StringBuilder sb = new StringBuilder();
        for (String w : key.split("_")) {
            if (!w.isEmpty()) {
                sb.append(sb.isEmpty() ? "" : " ").append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
            }
        }
        return sb.toString();
    }

    /** A mock-Latin name, the same every time for the same creature. */
    public static String latin(String key) {
        String base = key.replace("_", "");
        String genus = Character.toUpperCase(base.charAt(0)) + base.substring(1).toLowerCase(Locale.ROOT);
        genus = genus.endsWith("e") ? genus.substring(0, genus.length() - 1) + "us" : genus.endsWith("a") ? genus : genus + "us";
        return genus + " " + EPITHETS.get(Math.floorMod(key.hashCode(), EPITHETS.size()));
    }
}
