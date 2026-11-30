package com.pintland.seasons;

import java.util.List;
import java.util.Random;

/**
 * A list of lines to pick from at random, never giving the same line twice in a row.
 *
 * <p>Pure Java with no Bukkit types, so the picking rule can be unit-tested without a server.
 */
public final class MessagePool {

    private final List<String> lines;
    private int last = -1;

    public MessagePool(List<String> lines) {
        this.lines = lines.stream()
                .filter(line -> line != null && !line.isBlank())
                .toList();
    }

    public boolean isEmpty() {
        return lines.isEmpty();
    }

    public int size() {
        return lines.size();
    }

    /** A random line, or {@code null} if the pool is empty. */
    public String pick(Random random) {
        if (lines.isEmpty()) {
            return null;
        }
        if (lines.size() == 1) {
            return lines.get(0);
        }
        // Draw from every index except the last one used: shift anything at or past it up by one.
        int index = random.nextInt(lines.size() - (last < 0 ? 0 : 1));
        if (last >= 0 && index >= last) {
            index++;
        }
        last = index;
        return lines.get(index);
    }
}
