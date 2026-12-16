package com.gathin.tvhome;

import android.appwidget.AppWidgetHost;
import android.appwidget.AppWidgetHostView;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

/**
 * home_widget (config.xml or a theme): one app widget, named by its provider component, in the band between the
 * clock and the dock. The widget's own app fetches and draws; the launcher only shows its views and stays
 * offline. Hosting needs the owner's one-time grant, {@code adb shell appwidget grantbind --package
 * com.gathin.tvhome}; without it, or with the provider not installed, Home stays as it is.
 */
final class HomeWidget {
    private static final String TAG = "HomeWidget";
    /** Any number, the same on every start, so Android hands the bound widget back to this host. */
    static final int HOST_ID = 0x686f6d65;
    private static final String PREFS = "home_widget";
    private static final String KEY_ID = "id";
    /** Clear of the clock above and the dock below. */
    static final int GAP_DP = 5;
    /** Less room than this (a theme with more rows under the dock) and the band is left empty. */
    static final int MIN_HEIGHT_DP = 160;

    private final AppWidgetHost host;
    private final AppWidgetManager manager;
    private final int id;
    private final FrameLayout container;
    private int placedTop = -1;
    private int placedHeight = -1;

    private HomeWidget(AppWidgetHost host, AppWidgetManager manager, int id, FrameLayout container) {
        this.host = host;
        this.manager = manager;
        this.id = id;
        this.container = container;
    }

    /** Null when the key is empty, the provider is not installed, or the bind was never granted. */
    static HomeWidget create(Context ctx, String component, FrameLayout container) {
        if (component == null || component.trim().isEmpty()) return null;
        ComponentName provider = ComponentName.unflattenFromString(component.trim());
        AppWidgetManager manager = AppWidgetManager.getInstance(ctx);
        if (provider == null || manager == null) return null;
        AppWidgetProviderInfo info = null;
        for (AppWidgetProviderInfo installed : manager.getInstalledProviders()) {
            if (provider.equals(installed.provider)) info = installed;
        }
        if (info == null) return null;
        AppWidgetHost host = new AppWidgetHost(ctx.getApplicationContext(), HOST_ID);
        SharedPreferences prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        int id = prefs.getInt(KEY_ID, AppWidgetManager.INVALID_APPWIDGET_ID);
        AppWidgetProviderInfo bound = id == AppWidgetManager.INVALID_APPWIDGET_ID ? null : manager.getAppWidgetInfo(id);
        if (bound == null || !provider.equals(bound.provider)) {
            if (id != AppWidgetManager.INVALID_APPWIDGET_ID) host.deleteAppWidgetId(id);
            id = host.allocateAppWidgetId();
            boolean allowed;
            try {
                allowed = manager.bindAppWidgetIdIfAllowed(id, provider);
            } catch (IllegalArgumentException | SecurityException e) {
                allowed = false;
            }
            if (!allowed) {
                host.deleteAppWidgetId(id);
                prefs.edit().remove(KEY_ID).apply();
                Log.w(TAG, "home_widget " + component + " needs: adb shell appwidget grantbind --package " + ctx.getPackageName());
                return null;
            }
            prefs.edit().putInt(KEY_ID, id).apply();
        }
        AppWidgetHostView view = host.createView(ctx, id, info);
        // Edge to edge: the widget draws its own margins, and the default padding would scale its pictures.
        view.setPadding(0, 0, 0, 0);
        // Only something to look at: the remote never lands in it.
        view.setFocusable(false);
        view.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        container.addView(view, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return new HomeWidget(host, manager, id, container);
    }

    /** Home is on screen: the widget's app may update it. */
    void start() {
        host.startListening();
    }

    /** Home is off screen: updates wait until it is back. */
    void stop() {
        host.stopListening();
    }

    /**
     * Fits the widget between the clock's bottom and the dock's top (window pixels), and tells its app the size
     * so it draws for exactly that. Hidden when the room is under {@link #MIN_HEIGHT_DP}.
     */
    void place(int clockBottom, int dockTop, float density) {
        int[] band = band(clockBottom, dockTop, density);
        if (band[0] == placedTop && band[1] == placedHeight) return;
        placedTop = band[0];
        placedHeight = band[1];
        if (band[1] == 0) {
            container.setVisibility(View.GONE);
            return;
        }
        ViewGroup.MarginLayoutParams params = (ViewGroup.MarginLayoutParams) container.getLayoutParams();
        params.topMargin = band[0];
        params.height = band[1];
        container.setLayoutParams(params);
        container.setVisibility(View.VISIBLE);
        int width = container.getWidth() > 0 ? container.getWidth() : container.getResources().getDisplayMetrics().widthPixels
                - params.leftMargin - params.rightMargin;
        Bundle options = manager.getAppWidgetOptions(id);
        options.putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, dp(width, density));
        options.putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, dp(width, density));
        options.putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, dp(band[1], density));
        options.putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, dp(band[1], density));
        manager.updateAppWidgetOptions(id, options);
    }

    /**
     * Rides up with the grid's scroll, like the race panel, and is gone within a third of its height: it starts
     * just under the clock, so a slower fade would leave it showing through the clock's text.
     */
    void scrolled(int shift) {
        container.setTranslationY(-shift);
        container.setAlpha(fade(shift, container.getHeight() / 3));
    }

    /** The band's top and height in pixels; a height of 0 when there is too little room. */
    static int[] band(int clockBottom, int dockTop, float density) {
        int gap = Math.round(GAP_DP * density);
        int top = clockBottom + gap;
        int height = dockTop - gap - top;
        return new int[]{top, height < MIN_HEIGHT_DP * density ? 0 : height};
    }

    /** Opaque at rest, clear once shifted by {@code distance}. */
    static float fade(int shift, int distance) {
        return Math.max(0f, 1f - shift / (float) Math.max(1, distance));
    }

    /** Rounded down: a widget drawn for a pixel less than its view stays sharp; one a pixel more is scaled. */
    private static int dp(int px, float density) {
        return (int) (px / density);
    }
}
