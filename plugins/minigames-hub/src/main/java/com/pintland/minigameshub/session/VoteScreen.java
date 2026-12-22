package com.pintland.minigameshub.session;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.nbt.api.BinaryTagHolder;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

/**
 * A vote with a framed picture per choice, side by side over their buttons. The picture can be clicked too. Used for
 * votes of one question whose choices all have a picture; {@link VoteMenu} does the rest.
 *
 * <p>The server is never told what a client does with a dialog, except for clicks. Escape counts as a click on the
 * Close button.
 */
final class VoteScreen {

    private static final String NAMESPACE = "minigameshub";
    private static final BinaryTagHolder NO_DATA = BinaryTagHolder.binaryTagHolder("{}");
    private static final Component FRAME = Picture.tile("dark_oak_planks");
    private static final Component MY_FRAME = Picture.tile("lime_concrete");
    /** Two spaces, as wide as one tile. */
    private static final Component GAP = Component.text("  ");
    private static final int PICTURE_WIDTH = (Picture.WIDTH + 2) * Picture.TILE;

    private VoteScreen() {}

    static boolean suits(Vote v) {
        return v.questions.size() == 1 && v.questions.getFirst().choices.stream().allMatch(c -> c.picture() != null);
    }

    /** Also used to redraw: the new dialog takes the place of the old one. */
    static void show(Player p, Vote v, Component title) {
        Vote.Question q = v.questions.getFirst();
        Integer mine = q.votes.get(p.getUniqueId());
        int n = q.choices.size();
        List<ActionButton> buttons = new ArrayList<>();
        for (int c = 0; c < n; c++) {
            Vote.Choice choice = q.choices.get(c);
            int votes = q.count(c);
            boolean chosen = mine != null && mine == c;
            Component label = Component.text((chosen ? "✔ " : "") + choice.name(), chosen ? NamedTextColor.GREEN : NamedTextColor.WHITE);
            if (votes > 0) label = label.append(Component.text(" · " + votes, NamedTextColor.YELLOW));
            buttons.add(ActionButton.create(label, tooltip(choice), PICTURE_WIDTH + 6, DialogAction.staticAction(click(v, c))));
        }
        int s = Math.max(0, v.secondsLeft);
        Component status = VoteMenu.line(s + (s == 1 ? " second left" : " seconds left"), s <= 5 ? NamedTextColor.RED : NamedTextColor.YELLOW)
                .append(VoteMenu.line("  ·  " + v.votedCount() + " of " + v.voters.size() + " voted", NamedTextColor.GRAY));
        int width = n * PICTURE_WIDTH + (n - 1) * Picture.TILE;
        DialogBase base = DialogBase.builder(title)
                .canCloseWithEscape(true)
                .pause(false)
                .afterAction(DialogBase.DialogAfterAction.NONE)
                .body(List.of(DialogBody.plainMessage(status), DialogBody.plainMessage(pictures(v, q, mine), width + 8)))
                .build();
        ActionButton close = ActionButton.create(Component.text("Close"), null, 100,
                DialogAction.staticAction(ClickEvent.custom(key(v, "close"), NO_DATA)));
        p.showDialog(Dialog.create(f -> f.empty().base(base).type(DialogType.multiAction(buttons, close, n))));
    }

    private static Component pictures(Vote v, Vote.Question q, Integer mine) {
        // The shadow is drawn in full colour one pixel down, which closes the gap between two lines of text.
        TextComponent.Builder out = Component.text().color(NamedTextColor.WHITE).shadowColor(ShadowColor.shadowColor(0xFFFFFFFF));
        for (int y = -1; y <= Picture.HEIGHT; y++) {
            if (y >= 0) out.append(Component.newline());
            for (int c = 0; c < q.choices.size(); c++) {
                Vote.Choice choice = q.choices.get(c);
                Component frame = mine != null && mine == c ? MY_FRAME : FRAME;
                TextComponent.Builder part = Component.text().clickEvent(click(v, c)).hoverEvent(tooltip(choice));
                for (int x = -1; x <= Picture.WIDTH; x++) {
                    boolean edge = y < 0 || y == Picture.HEIGHT || x < 0 || x == Picture.WIDTH;
                    part.append(edge ? frame : choice.picture().rows().get(y).get(x));
                }
                if (c > 0) out.append(GAP);
                out.append(part);
            }
        }
        return out.build();
    }

    private static Component tooltip(Vote.Choice choice) {
        Component out = choice.title();
        for (Component line : choice.lore()) out = out.appendNewline().append(line);
        return Component.empty().append(out);
    }

    // ------------------------------------------------------------------ clicks

    private static ClickEvent click(Vote v, int choice) {
        return ClickEvent.custom(key(v, String.valueOf(choice)), NO_DATA);
    }

    private static Key key(Vote v, String what) {
        return Key.key(NAMESPACE, "vote/" + v.number + "/" + what);
    }

    /** What a click on this vote's screen means: a choice, -1 for Close, or null if it isn't about this vote. */
    static Integer clicked(Vote v, Key key) {
        String start = "vote/" + v.number + "/";
        if (!key.namespace().equals(NAMESPACE) || !key.value().startsWith(start)) return null;
        String what = key.value().substring(start.length());
        if (what.equals("close")) return -1;
        // The client decides what it sends, so anything can be in here.
        for (int c = 0; c < v.questions.getFirst().choices.size(); c++) if (what.equals(String.valueOf(c))) return c;
        return null;
    }
}
