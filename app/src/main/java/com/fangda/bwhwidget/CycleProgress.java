package com.fangda.bwhwidget;

import java.time.Instant;
import java.time.ZonedDateTime;

final class CycleProgress {
    private CycleProgress() { }

    static int elapsedPercent(Snapshot snapshot, ZonedDateTime now) {
        long current = now.toEpochSecond();
        if (snapshot == null || snapshot.reset <= 0 || snapshot.reset > QuotaHeaders.MAX_EPOCH
                || current >= snapshot.reset) {
            return -1;
        }
        boolean estimated = snapshot.cycleStart == 0;
        long start = estimated
                ? Instant.ofEpochSecond(snapshot.reset).atZone(now.getZone()).minusMonths(1).toEpochSecond()
                : snapshot.cycleStart;
        if (start < 0 || current < start || start >= snapshot.reset) {
            return -1;
        }
        // Count completed percent so the widget never reaches 100% ahead of the reset.
        return (int) ((current - start) * 100 / (snapshot.reset - start));
    }
    static boolean withinPace(int elapsedPercent, double usageRatio) {
        // Compare the numbers shown on the widget (whole percent vs. tenths of a percent).
        return elapsedPercent * 10L >= Math.round(usageRatio * 100 * 10);
    }
}
