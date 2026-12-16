package com.gathin.tvhome;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;

public class RecentAppsTest {
    private static final long NOW = 1_800_000_000_000L;

    private static Set<String> catalogue(String... packages) {
        return new HashSet<>(Arrays.asList(packages));
    }

    @Test public void newestFirstKeepsOnlyCatalogueAppsUpToTheLimit() {
        Map<String, Long> seen = new HashMap<>();
        seen.put("com.netflix.ninja", NOW - 60_000);
        seen.put("com.google.android.youtube.tv", NOW - 1_000);
        seen.put("com.plexapp.android", NOW - 3_600_000);
        seen.put("home.tv.appskey", NOW - 500);          // the Apps key's trampoline: not a library app
        seen.put("com.mubi", NOW - 86_400_000);
        List<String> row = RecentApps.newestFirst(seen,
                catalogue("com.netflix.ninja", "com.google.android.youtube.tv", "com.plexapp.android", "com.mubi"), 3);
        assertEquals("newest first, trampoline left out, cut at the limit: " + row,
                Arrays.asList("com.google.android.youtube.tv", "com.netflix.ninja", "com.plexapp.android"), row);
    }

    @Test public void tiesAreOrderedByPackageSoTheRowDoesNotShuffle() {
        Map<String, Long> seen = new HashMap<>();
        seen.put("tv.b", NOW);
        seen.put("tv.a", NOW);
        seen.put("tv.c", NOW - 1);
        List<String> row = RecentApps.newestFirst(seen, catalogue("tv.a", "tv.b", "tv.c"), 8);
        assertEquals("same time sorts by package: " + row, Arrays.asList("tv.a", "tv.b", "tv.c"), row);
    }

    @Test public void anUninstalledAppDropsOutAndAnEmptyHistoryGivesNoRow() {
        Map<String, Long> seen = new HashMap<>();
        seen.put("com.removed.app", NOW);
        assertEquals(Collections.emptyList(), RecentApps.newestFirst(seen, catalogue("com.mubi"), 8));
        assertEquals(Collections.emptyList(), RecentApps.newestFirst(new HashMap<>(), catalogue("com.mubi"), 8));
    }

    @Test public void recordKeepsTheLatestTimeAndIgnoresAMissingPackage() {
        Map<String, Long> seen = new HashMap<>();
        RecentApps.record(seen, "com.mubi", 200);
        RecentApps.record(seen, "com.mubi", 100);     // an older event read later must not win
        RecentApps.record(seen, "com.mubi", 300);
        RecentApps.record(seen, null, 400);
        assertEquals("latest time kept, null package ignored: " + seen,
                Collections.singletonMap("com.mubi", 300L), seen);
    }

    @Test public void theFirstReadCoversTheWindowAndLaterReadsStartWhereTheLastEnded() {
        long windowStart = NOW - RecentApps.WINDOW_MS;
        assertEquals("never read", windowStart, RecentApps.readFrom(0, NOW));
        assertEquals("read 5 min ago", NOW - 300_000, RecentApps.readFrom(NOW - 300_000, NOW));
        assertEquals("last read older than the window", windowStart, RecentApps.readFrom(windowStart - 1, NOW));
        assertEquals("clock set back since the last read", windowStart, RecentApps.readFrom(NOW + 60_000, NOW));
    }

    @Test public void focusSkipsTheAppYouCameFromOnlyWhenOpenedOverIt() {
        assertEquals("over an app: the one before it", 1, RecentApps.focusIndex(5, true));
        assertEquals("from Home: the app last left", 0, RecentApps.focusIndex(5, false));
        assertEquals("over the only recent app: nothing else to switch to", 0, RecentApps.focusIndex(1, true));
        assertEquals("no history", 0, RecentApps.focusIndex(0, true));
    }
}
