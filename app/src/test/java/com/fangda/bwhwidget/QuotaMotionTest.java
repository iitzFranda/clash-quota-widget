package com.fangda.bwhwidget;

import org.junit.Test;
import static org.junit.Assert.assertEquals;

public final class QuotaMotionTest {
    @Test public void unchangedOrUnavailableBaselineDoesNotInventTraffic() {
        assertEquals(-1, QuotaMotion.level(null));
        assertEquals(386, QuotaMotion.interpolate(386, 386, .5f));
        assertEquals(386, QuotaMotion.interpolate(-1, 386, 0f));
        assertEquals(-1, QuotaMotion.interpolate(386, -1, .5f));
    }

    @Test public void interpolatesBetweenActualAmountsInEitherDirection() {
        assertEquals(385, QuotaMotion.interpolate(385, 389, 0));
        assertEquals(387, QuotaMotion.interpolate(385, 389, .5f));
        assertEquals(389, QuotaMotion.interpolate(385, 389, 1));
        assertEquals(200, QuotaMotion.interpolate(398, 2, .5f));
        assertEquals(2, QuotaMotion.interpolate(398, 2, 1));
    }

    @Test public void widgetLevelsRespectQuotaBounds() {
        assertEquals(385, QuotaMotion.level(new Snapshot(385, 1000, 0, 0, 0, 0)));
        assertEquals(1000, QuotaMotion.level(new Snapshot(1002, 1000, 0, 0, 0, 0)));
        assertEquals(-1, QuotaMotion.level(new Snapshot(0, 0, 0, 0, 0, 0)));
    }
}
