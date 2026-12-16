package com.gathin.tvhome;

import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Context;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The apps last in front, newest first, for the App library's Recent row (library_recent_apps). Read from Android's
 * usage history, so an app counts however it was started: a remote's own app button, Cast or the library. That needs
 * usage access (adb shell appops set com.gathin.tvhome GET_USAGE_STATS allow); without it Android hands back an empty
 * history and the row stays hidden.
 */
final class RecentApps {
    /** How far back the first read goes. Later reads add only what happened since the read before. */
    static final long WINDOW_MS = 14L * 24 * 60 * 60 * 1000;

    private final Map<String, Long> lastInFront = new HashMap<>();
    private long readUntil;

    /**
     * Up to limit packages of the catalogue, newest first. Blocks on the usage service: call it off the UI thread.
     * MOVE_TO_FOREGROUND is ACTIVITY_RESUMED from API 29 on, the same value; that name does not exist on API 26.
     */
    @SuppressWarnings("deprecation")
    List<String> read(Context context, Set<String> catalogue, int limit) {
        long now = System.currentTimeMillis();
        UsageStatsManager usage = context.getSystemService(UsageStatsManager.class);
        if (usage != null) {
            UsageEvents events = usage.queryEvents(readFrom(readUntil, now), now);
            UsageEvents.Event event = new UsageEvents.Event();
            boolean any = false;
            while (events.hasNextEvent()) {
                events.getNextEvent(event);
                any = true;
                if (event.getEventType() == UsageEvents.Event.MOVE_TO_FOREGROUND)
                    record(lastInFront, event.getPackageName(), event.getTimeStamp());
            }
            // An empty answer is also what a launcher without usage access gets: read the whole window again next
            // time, so granting access later still brings the history from before the grant.
            if (any) readUntil = now;
        }
        return newestFirst(lastInFront, catalogue, limit);
    }

    /** Where the next read starts: the end of the last one, or the whole window when there was none or the clock moved back. */
    static long readFrom(long readUntil, long now) {
        long windowStart = now - WINDOW_MS;
        return readUntil <= windowStart || readUntil > now ? windowStart : readUntil;
    }

    static void record(Map<String, Long> lastInFront, String pkg, long time) {
        if (pkg == null) return;
        Long known = lastInFront.get(pkg);
        if (known == null || time > known) lastInFront.put(pkg, time);
    }

    /** Packages still in the catalogue, last in front first; ties by package so the row does not shuffle. */
    static List<String> newestFirst(Map<String, Long> lastInFront, Set<String> catalogue, int limit) {
        List<Map.Entry<String, Long>> used = new ArrayList<>();
        for (Map.Entry<String, Long> entry : lastInFront.entrySet()) {
            if (catalogue.contains(entry.getKey())) used.add(entry);
        }
        used.sort((a, b) -> {
            int byTime = Long.compare(b.getValue(), a.getValue());
            return byTime != 0 ? byTime : a.getKey().compareTo(b.getKey());
        });
        List<String> row = new ArrayList<>();
        for (int i = 0; i < used.size() && i < limit; i++) row.add(used.get(i).getKey());
        return row;
    }

    /**
     * The Recent card focused when the library opens. Over an app, the first card is that app, so focus goes to the
     * one before it and Apps then OK switches back, as Alt-Tab does. From Home it is the first card, the app last left.
     */
    static int focusIndex(int count, boolean overApp) {
        return overApp && count > 1 ? 1 : 0;
    }
}
