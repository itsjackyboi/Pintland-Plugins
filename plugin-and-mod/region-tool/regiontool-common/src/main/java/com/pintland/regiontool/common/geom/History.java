package com.pintland.regiontool.common.geom;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Undo and redo for selection edits. Call {@link #record} with the state <i>before</i> each change.
 * A whole drag counts as one change. Any new change clears the redo list.
 */
public final class History<T> {
    private final Deque<T> undo = new ArrayDeque<>();
    private final Deque<T> redo = new ArrayDeque<>();
    private final int limit;

    public History(int limit) {
        this.limit = limit;
    }

    public void record(T before) {
        undo.push(before);
        while (undo.size() > limit) undo.removeLast();
        redo.clear();
    }

    /** @return the state to go back to, or null when there is nothing to undo */
    public T undo(T current) {
        if (undo.isEmpty()) return null;
        redo.push(current);
        return undo.pop();
    }

    public T redo(T current) {
        if (redo.isEmpty()) return null;
        undo.push(current);
        return redo.pop();
    }

    public boolean canUndo() {
        return !undo.isEmpty();
    }

    public boolean canRedo() {
        return !redo.isEmpty();
    }

    public void clear() {
        undo.clear();
        redo.clear();
    }
}
