package com.gathin.tvhome;

import java.util.List;

/**
 * Cell arithmetic of the full-screen App library (library_grid_columns). With a Recent row the cells are a "Recent"
 * heading, the recent apps, an "All apps" heading, then every app; without one, only the apps. A heading spans the
 * whole width, so each section starts its own row.
 */
final class LibraryGrid {
    private LibraryGrid() { }

    /** Adapter position of the first card in the A to Z section. */
    static int firstApp(int recentCount) {
        return recentCount > 0 ? recentCount + 2 : 0;
    }

    /** Adapter position of the first card of the section the position belongs to. */
    static int sectionStart(int position, int recentCount) {
        return recentCount > 0 && position <= recentCount ? 1 : firstApp(recentCount);
    }

    /** One past the last card of the section the position belongs to. */
    static int sectionEnd(int position, int recentCount, int size) {
        return recentCount > 0 && position <= recentCount ? recentCount + 1 : size;
    }

    static boolean heading(int position, int recentCount) {
        return recentCount > 0 && (position == 0 || position == recentCount + 1);
    }

    /** The card focused when the library opens: a Recent card (see RecentApps.focusIndex), or the first app. */
    static int initialFocus(int recentCount, boolean overApp) {
        return recentCount > 0 ? 1 + RecentApps.focusIndex(recentCount, overApp) : 0;
    }

    /**
     * Whether Left (forward false) or Right (forward true) has to stay on this card: it starts or ends its row.
     * Android's focus search would otherwise take the nearest card on that side in any row, a diagonal jump into
     * the next section or row.
     */
    static boolean rowEdge(int position, int recentCount, int size, int columns, boolean forward) {
        int start = sectionStart(position, recentCount);
        int column = (position - start) % columns;
        return forward ? column == columns - 1 || position == sectionEnd(position, recentCount, size) - 1 : column == 0;
    }

    /**
     * The card Up (down false) or Down (down true) moves to, or -1 to stay. Same column a row away; Down into a short
     * last row takes its last card; across the All apps heading, the same column of the other section (or its last
     * card). Android's own focus search lost the column there, when the row it reached was not laid out yet.
     */
    static int vertical(int position, int recentCount, int size, int columns, boolean down) {
        int start = sectionStart(position, recentCount);
        int end = sectionEnd(position, recentCount, size);
        int column = (position - start) % columns;
        if (!down) {
            if (position - columns >= start) return position - columns;
            if (start == firstApp(recentCount) && recentCount > 0) return 1 + Math.min(column, recentCount - 1);
            return -1;
        }
        int lastRowStart = start + (end - 1 - start) / columns * columns;
        if (position < lastRowStart) return Math.min(position + columns, end - 1);
        int first = firstApp(recentCount);
        if (start < first && first < size) return first + Math.min(column, size - 1 - first);
        return -1;
    }

    /**
     * Where focus goes after the grid is rebuilt (an install, an app added to Home): the same app in the same section,
     * else that app anywhere, else the same cell, stepping off a heading. packages holds null for a heading.
     */
    static int restore(List<String> packages, int recentCount, String pkg, boolean inRecent, int position) {
        if (packages.isEmpty()) return -1;
        int elsewhere = -1;
        for (int i = 0; i < packages.size(); i++) {
            if (pkg == null || !pkg.equals(packages.get(i))) continue;
            boolean recent = recentCount > 0 && i <= recentCount;
            if (recent == inRecent) return i;
            if (elsewhere < 0) elsewhere = i;
        }
        if (elsewhere >= 0) return elsewhere;
        int cell = Math.max(0, Math.min(position, packages.size() - 1));
        if (packages.get(cell) != null) return cell;
        if (cell + 1 < packages.size()) return cell + 1;
        return cell > 0 ? cell - 1 : -1;
    }
}
