package tfmadminpanel.ui;

import org.jspecify.annotations.Nullable;

import java.util.List;

/** Where a list with the newest entry on top is scrolled to, and which entry is chosen. New entries don't move either. */
final class SteadyList<T> {
    /** The first row drawn. */
    int offset;
    private @Nullable T selected, top;
    /** If the list only isn't at its top because the mouse is on the box. */
    private boolean held;

    void reset() {
        offset = 0;
        selected = null;
        top = null;
        held = false;
    }

    /** Keeps the rows where they are when an entry came in on top, while the list is scrolled or the mouse is on the box. */
    void anchor(List<T> entries, boolean hovering) {
        if (held && !hovering) {
            held = false;
            offset = 0;
        } else if (top != null && (offset > 0 || hovering)) {
            int at = entries.indexOf(top);
            if (at > offset) {
                if (offset == 0) held = true;
                offset = at;
            }
        }
    }

    /**
     * @param last the first row from which the rest of the list fits
     */
    void clamp(List<T> entries, int last) {
        offset = Math.clamp(offset, 0, held ? Math.max(0, entries.size() - 1) : last);
        top = entries.isEmpty() ? null : entries.get(offset);
    }

    void scroll(List<T> entries, int rows) {
        anchor(entries, true);
        offset = Math.clamp(offset + rows, 0, Math.max(0, entries.size() - 1));
        top = entries.isEmpty() ? null : entries.get(offset);
        held = false;
    }

    void select(T entry) {
        selected = entry;
    }

    /** The clicked entry, or else the newest one. */
    @Nullable T selection(List<T> entries) {
        if (entries.isEmpty()) return null;
        if (selected != null && entries.contains(selected)) return selected;
        return entries.get(held ? Math.min(offset, entries.size() - 1) : 0);
    }
}
