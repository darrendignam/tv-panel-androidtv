package com.gathin.tvhome;

import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

public class HomeWidgetTest {
    @Test public void theBandSitsClearOfTheClockAndTheDock() {
        // A 1920 x 1080 TV at density 2: the clock ends at 203 px, the dock row starts at 764 px.
        int[] band = HomeWidget.band(203, 764, 2f);
        assertArrayEquals("top and height: " + Arrays.toString(band), new int[]{213, 541}, band);
    }

    @Test public void tooLittleRoomLeavesTheBandEmpty() {
        int[] band = HomeWidget.band(203, 203 + 2 * (HomeWidget.MIN_HEIGHT_DP + 2 * HomeWidget.GAP_DP) - 1, 2f);
        assertEquals("one pixel short of the minimum: " + Arrays.toString(band), 0, band[1]);
        assertEquals("exactly the minimum", 2 * HomeWidget.MIN_HEIGHT_DP,
                HomeWidget.band(203, 203 + 2 * (HomeWidget.MIN_HEIGHT_DP + 2 * HomeWidget.GAP_DP), 2f)[1]);
        assertEquals("the dock above the clock", 0, HomeWidget.band(500, 300, 1f)[1]);
    }

    @Test public void theBandFadesOverItsDistance() {
        assertEquals(1f, HomeWidget.fade(0, 180), 1e-6);
        assertEquals(0.5f, HomeWidget.fade(90, 180), 1e-6);
        assertEquals(0f, HomeWidget.fade(466, 180), 1e-6);
        assertEquals("not laid out yet: gone at the first pixel of scroll", 0f, HomeWidget.fade(1, 0), 1e-6);
    }
}
