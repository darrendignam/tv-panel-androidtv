package com.gathin.tvhome;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class LibraryGridTest {
    /** Recent heading, 3 recent apps, All apps heading, 10 apps: positions 0 to 14. */
    private static final int RECENT = 3;
    private static final int SIZE = 15;

    private static List<String> cells(List<String> recent, List<String> apps) {
        List<String> cells = new ArrayList<>();
        if (!recent.isEmpty()) {
            cells.add(null);
            cells.addAll(recent);
            cells.add(null);
        }
        cells.addAll(apps);
        return cells;
    }

    private static final List<String> APPS = Arrays.asList(
            "tv.arte", "tv.kodi", "tv.mubi", "tv.netflix", "tv.plex", "tv.stremio", "tv.tv7", "tv.vlc", "tv.youtube", "tv.zdf");
    private static final List<String> RECENT_APPS = Arrays.asList("tv.youtube", "tv.plex", "tv.netflix");

    @Test public void sectionsStartAfterTheirHeadings() {
        assertEquals("A to Z after 2 headings and 3 recent apps", 5, LibraryGrid.firstApp(RECENT));
        assertEquals("no Recent row: no headings", 0, LibraryGrid.firstApp(0));
        for (int position = 1; position <= RECENT; position++) {
            assertEquals("recent card " + position, 1, LibraryGrid.sectionStart(position, RECENT));
            assertEquals("recent card " + position, RECENT + 1, LibraryGrid.sectionEnd(position, RECENT, SIZE));
        }
        assertEquals(5, LibraryGrid.sectionStart(9, RECENT));
        assertEquals(SIZE, LibraryGrid.sectionEnd(9, RECENT, SIZE));
        assertEquals(0, LibraryGrid.sectionStart(4, 0));
        assertEquals(10, LibraryGrid.sectionEnd(4, 0, 10));
    }

    @Test public void onlyTheTwoHeadingCellsAreHeadings() {
        List<String> cells = cells(RECENT_APPS, APPS);
        for (int position = 0; position < cells.size(); position++) {
            assertEquals("cell " + position + " = " + cells.get(position),
                    cells.get(position) == null, LibraryGrid.heading(position, RECENT));
        }
        assertFalse("without a Recent row nothing is a heading", LibraryGrid.heading(0, 0));
    }

    @Test public void theLibraryOpensOnTheAppBeforeTheOneYouLeft() {
        assertEquals("over an app: second recent card", 2, LibraryGrid.initialFocus(RECENT, true));
        assertEquals("from Home: first recent card", 1, LibraryGrid.initialFocus(RECENT, false));
        assertEquals("no Recent row: first app", 0, LibraryGrid.initialFocus(0, true));
    }

    @Test public void leftAndRightStopAtTheEndsOfEachRow() {
        int columns = 4;   // A to Z rows: 5-8, 9-12, 13-14
        assertTrue("first recent card, Left", LibraryGrid.rowEdge(1, RECENT, SIZE, columns, false));
        assertFalse("first recent card, Right", LibraryGrid.rowEdge(1, RECENT, SIZE, columns, true));
        assertTrue("last recent card in a short row, Right", LibraryGrid.rowEdge(3, RECENT, SIZE, columns, true));
        assertTrue("first A to Z card, Left", LibraryGrid.rowEdge(5, RECENT, SIZE, columns, false));
        assertTrue("end of the first A to Z row, Right", LibraryGrid.rowEdge(8, RECENT, SIZE, columns, true));
        assertFalse("middle of a row, Left", LibraryGrid.rowEdge(10, RECENT, SIZE, columns, false));
        assertFalse("middle of a row, Right", LibraryGrid.rowEdge(10, RECENT, SIZE, columns, true));
        assertTrue("start of the second A to Z row, Left", LibraryGrid.rowEdge(9, RECENT, SIZE, columns, false));
        assertTrue("last card of a short last row, Right", LibraryGrid.rowEdge(14, RECENT, SIZE, columns, true));
        assertTrue("no Recent row: column 0, Left", LibraryGrid.rowEdge(4, 0, 10, columns, false));
        assertTrue("no Recent row: column 3, Right", LibraryGrid.rowEdge(3, 0, 10, columns, true));
    }

    @Test public void upAndDownKeepTheColumnAcrossTheAllAppsHeading() {
        int columns = 4;   // Recent: 1-3; A to Z rows: 5-8, 9-12, 13-14
        assertEquals("Recent Plex (column 1) down to A to Z column 1", 6, LibraryGrid.vertical(2, RECENT, SIZE, columns, true));
        assertEquals("A to Z column 1 up to Recent Plex", 2, LibraryGrid.vertical(6, RECENT, SIZE, columns, false));
        assertEquals("A to Z column 3 up: the short Recent row's last card", 3,
                LibraryGrid.vertical(8, RECENT, SIZE, columns, false));
        assertEquals("one row down in A to Z", 10, LibraryGrid.vertical(6, RECENT, SIZE, columns, true));
        assertEquals("one row up in A to Z", 6, LibraryGrid.vertical(10, RECENT, SIZE, columns, false));
        assertEquals("down into the short last row: its last card", 14, LibraryGrid.vertical(12, RECENT, SIZE, columns, true));
        assertEquals("down into the short last row, same column", 13, LibraryGrid.vertical(9, RECENT, SIZE, columns, true));
        assertEquals("last row: Down stays", -1, LibraryGrid.vertical(13, RECENT, SIZE, columns, true));
        assertEquals("Recent row: Up stays", -1, LibraryGrid.vertical(1, RECENT, SIZE, columns, false));
    }

    @Test public void withoutARecentRowTheGridStopsAtItsTopAndBottom() {
        int columns = 4;   // rows 0-3, 4-7, 8-9
        assertEquals("first row: Up stays", -1, LibraryGrid.vertical(2, 0, 10, columns, false));
        assertEquals(6, LibraryGrid.vertical(2, 0, 10, columns, true));
        assertEquals("into the short last row: its last card", 9, LibraryGrid.vertical(7, 0, 10, columns, true));
        assertEquals("last row: Down stays", -1, LibraryGrid.vertical(9, 0, 10, columns, true));
        assertEquals("a single short row: Down stays", -1, LibraryGrid.vertical(1, 0, 3, columns, true));
    }

    @Test public void aRebuildFindsTheSameAppInTheSameSection() {
        List<String> cells = cells(RECENT_APPS, APPS);
        assertEquals("Plex in Recent", 2, LibraryGrid.restore(cells, RECENT, "tv.plex", true, 2));
        assertEquals("Plex in A to Z", 9, LibraryGrid.restore(cells, RECENT, "tv.plex", false, 9));
    }

    @Test public void aRebuildFallsBackToTheAppElsewhereThenToTheSameCell() {
        List<String> recentGone = cells(Collections.emptyList(), APPS);
        assertEquals("Recent row gone: Plex in A to Z", 4, LibraryGrid.restore(recentGone, 0, "tv.plex", true, 2));
        List<String> cells = cells(RECENT_APPS, APPS);
        assertEquals("Kodi never was recent: its A to Z card", 6, LibraryGrid.restore(cells, RECENT, "tv.kodi", true, 1));
        assertEquals("app uninstalled: same cell", 7, LibraryGrid.restore(cells, RECENT, "tv.gone", false, 7));
        assertEquals("app uninstalled and the cell is the All apps heading: the card after it", 5,
                LibraryGrid.restore(cells, RECENT, "tv.gone", false, 4));
        assertEquals("cell past the end: the last card", 14, LibraryGrid.restore(cells, RECENT, "tv.gone", false, 40));
        assertEquals("nothing left", -1, LibraryGrid.restore(Collections.emptyList(), 0, "tv.plex", false, 0));
    }
}
