package com.fangda.bwhwidget;

import java.time.Instant;
import java.time.ZonedDateTime;

final class CycleProgress {
    private CycleProgress() { }

    static String label(Snapshot snapshot, ZonedDateTime now) {
        long current = now.toEpochSecond();
        if (snapshot == null || snapshot.reset <= 0 || snapshot.reset > QuotaHeaders.MAX_EPOCH
                || current >= snapshot.reset) {
            return "";
        }
        boolean estimated = snapshot.cycleStart == 0;
        long start = estimated
                ? Instant.ofEpochSecond(snapshot.reset).atZone(now.getZone()).minusMonths(1).toEpochSecond()
                : snapshot.cycleStart;
        if (start < 0 || current < start || start >= snapshot.reset) {
            return "";
        }
        // Count completed percent so the widget never reaches 100% ahead of the reset.
        long percent = (current - start) * 100 / (snapshot.reset - start);
        return (estimated ? "已过约" : "已过") + percent + "%";
    }
}
