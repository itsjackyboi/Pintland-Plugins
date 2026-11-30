package com.pintland.regiontool.client.screen;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import net.minecraft.network.chat.Component;

/**
 * The last few chat lines, so the editor can show them tidily while the game's own chat is hidden
 * (WorldGuard answers in chat, and its messages matter when defining).
 */
public final class ChatLog {
    private ChatLog() {}

    record Line(Component text, long at) {}

    private static final Deque<Line> lines = new ArrayDeque<>();

    public static synchronized void add(Component text) {
        lines.addLast(new Line(text, System.currentTimeMillis()));
        while (lines.size() > 8) lines.removeFirst();
    }

    /** Lines newer than {@code maxAgeMs}, oldest first. */
    static synchronized List<Line> recent(long maxAgeMs) {
        long now = System.currentTimeMillis();
        List<Line> out = new ArrayList<>();
        for (Line l : lines) {
            if (now - l.at() <= maxAgeMs) out.add(l);
        }
        return out;
    }
}
