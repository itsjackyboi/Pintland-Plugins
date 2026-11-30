package com.pintland.log.server.command;

import com.pintland.log.server.db.LogRepository;
import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.inventory.Book;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;

/**
 * The read-only written book that /log opens for players without the mod. One entry per page,
 * newest log entries first, then the journal front to back. Sketches show as "[sketch]".
 */
public final class VanillaBook {
    private VanillaBook() {}

    /** A vanilla book page holds about 14 lines of 19 characters. */
    private static final int PAGE_CHARS = 230;

    public static Book build(String player, List<LogRepository.ItemView> items) {
        List<Component> pages = new ArrayList<>();
        pages.add(Component.text("Captain's Log\n\n", NamedTextColor.DARK_RED, TextDecoration.BOLD)
                .append(Component.text(player + "\n\n", NamedTextColor.BLACK).decoration(TextDecoration.BOLD, false))
                .append(Component.text("Get the Captain's Log mod for the full book: sketches, the journal and more.",
                        NamedTextColor.DARK_GRAY).decoration(TextDecoration.BOLD, false)));
        if (items.isEmpty()) {
            pages.add(Component.text("Nothing written yet. Go somewhere new.", NamedTextColor.DARK_GRAY));
        }
        for (LogRepository.ItemView v : items) {
            if (pages.size() >= 100) {
                break; // vanilla books stop at 100 pages
            }
            String head = v.pintlandText() == null ? "" : v.pintlandText();
            String body = v.text() == null ? "[sketch]" : com.pintland.log.common.RichText.plain(v.text());
            if (body.isBlank()) {
                body = "(a blank page)";
            }
            String room = PAGE_CHARS - head.length() > 40 ? body : "";
            if (room.length() > PAGE_CHARS - head.length()) {
                room = room.substring(0, PAGE_CHARS - head.length() - 3) + "...";
            }
            pages.add(Component.text(head + "\n\n", NamedTextColor.DARK_RED).append(Component.text(room, NamedTextColor.BLACK)));
        }
        return Book.book(Component.text("Captain's Log"), Component.text(player), pages);
    }
}
