package com.pintland.regiontool.client.render;

import com.pintland.regiontool.client.ToolClient;
import com.pintland.regiontool.common.net.Messages;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * A colour for every region nearby, for "highlight all regions".
 *
 * <p>Regions are sorted by id and each one steps the hue round the colour wheel by the golden ratio,
 * so neighbours in the list always land far apart in colour. Sorting by id (not by distance) keeps a
 * region's colour steady while you walk about; colours only shift when a region comes into or goes
 * out of range.
 */
public final class RegionColours {
    private RegionColours() {}

    private static final double GOLDEN = 0.6180339887498949;
    private static List<Messages.Region> source;
    private static Map<String, Integer> colours = Map.of();

    /** The region's colour, fully opaque ARGB. */
    public static int of(String id) {
        refresh();
        Integer c = colours.get(id.toLowerCase(Locale.ROOT));
        return c == null ? 0xFFFFFFFF : c;
    }

    private static List<Messages.Arena> arenaSource;
    private static Map<String, Integer> arenaColours = Map.of();

    /** The same for a play area. */
    public static int ofArena(String id) {
        List<Messages.Arena> arenas = ToolClient.get().arenaList();
        if (arenas != arenaSource) {
            arenaSource = arenas;
            arenaColours = spread(new ArrayList<>(arenas.stream().map(Messages.Arena::id).toList()));
        }
        return arenaColours.getOrDefault(id, 0xFFFFFFFF);
    }

    private static void refresh() {
        List<Messages.Region> regions = ToolClient.get().regions();
        if (regions == source) return; // a new list arrives as a new object
        source = regions;
        List<String> ids = new ArrayList<>();
        for (Messages.Region r : regions) ids.add(r.id().toLowerCase(Locale.ROOT));
        colours = spread(ids);
    }

    private static Map<String, Integer> spread(List<String> ids) {
        ids.sort(null);
        Map<String, Integer> map = new HashMap<>();
        for (int i = 0; i < ids.size(); i++) {
            double hue = (0.07 + i * GOLDEN) % 1.0;
            // alternate the brightness a little too, so even many regions stay easy to tell apart
            map.put(ids.get(i), hsv(hue, i % 2 == 0 ? 0.72 : 0.55, i % 3 == 2 ? 0.86 : 1.0));
        }
        return map;
    }

    static int hsv(double h, double s, double v) {
        double c = v * s, x = c * (1 - Math.abs((h * 6) % 2 - 1)), m = v - c;
        double r, g, b;
        switch ((int) (h * 6) % 6) {
            case 0 -> { r = c; g = x; b = 0; }
            case 1 -> { r = x; g = c; b = 0; }
            case 2 -> { r = 0; g = c; b = x; }
            case 3 -> { r = 0; g = x; b = c; }
            case 4 -> { r = x; g = 0; b = c; }
            default -> { r = c; g = 0; b = x; }
        }
        return 0xFF000000 | ((int) Math.round((r + m) * 255) << 16) | ((int) Math.round((g + m) * 255) << 8) | (int) Math.round((b + m) * 255);
    }
}
