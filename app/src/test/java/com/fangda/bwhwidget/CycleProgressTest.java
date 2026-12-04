package com.fangda.bwhwidget;

import org.junit.Test;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;

import static org.junit.Assert.assertEquals;

public class CycleProgressTest {
    private static final ZoneId SINGAPORE = ZoneId.of("Asia/Singapore");

    @Test public void providerCanUseAnArbitraryPeriod() {
        Snapshot weekly = new Snapshot(20, 100, 0, 605000, 200, 300);
        assertEquals(0, elapsed(weekly, 200, SINGAPORE));
        assertEquals(50, elapsed(weekly, 302600, SINGAPORE));
        assertEquals(99, elapsed(weekly, 604999, SINGAPORE));
        assertEquals(-1, elapsed(weekly, 605000, SINGAPORE));
    }

    @Test public void existingSnapshotWithOnlyResetUsesMonthlyEstimate() {
        ZonedDateTime reset = ZonedDateTime.of(2027, 1, 19, 18, 25, 33, 0, SINGAPORE);
        Snapshot legacy = new Snapshot(20, 100, 0, reset.toEpochSecond(), 0, 1);
        long midpoint = (reset.toEpochSecond() + reset.minusMonths(1).toEpochSecond()) / 2;
        assertEquals(50, elapsed(legacy, midpoint, SINGAPORE));
        assertEquals(-1, elapsed(legacy, reset.minusMonths(1).toEpochSecond() - 1, SINGAPORE));
    }

    @Test public void monthEndUsesCalendarMonthAndActualSecondsAcrossDst() {
        ZoneId zone = ZoneId.of("America/New_York");
        ZonedDateTime reset = ZonedDateTime.of(2024, 3, 31, 12, 0, 0, 0, zone);
        ZonedDateTime start = ZonedDateTime.of(2024, 2, 29, 12, 0, 0, 0, zone);
        long middle = start.toEpochSecond() + (reset.toEpochSecond() - start.toEpochSecond()) / 2;
        Snapshot snapshot = new Snapshot(20, 100, 0, reset.toEpochSecond(), 0, 1);
        assertEquals(0, CycleProgress.elapsedPercent(snapshot, start));
        assertEquals(49, elapsed(snapshot, middle - 1, zone));
        assertEquals(50, elapsed(snapshot, middle, zone));
    }

    @Test public void hidesUnavailableExpiredAndInconsistentCycles() {
        assertEquals(-1, elapsed(null, 500, SINGAPORE));
        for (Snapshot unavailable : new Snapshot[]{
                new Snapshot(0, 100, 0, 0, 0, 1),
                new Snapshot(0, 100, 0, 499, 100, 1),
                new Snapshot(0, 100, 0, 600, 550, 1),
                new Snapshot(0, 100, 0, 550, 600, 1),
                new Snapshot(0, 100, 0, Long.MAX_VALUE, 1, 1)}) {
            assertEquals(-1, elapsed(unavailable, 500, SINGAPORE));
        }
    }

    @Test public void colorComparesTheDisplayedPercentagesIncludingEquality() {
        assertEquals(true, CycleProgress.withinPace(49, 0.444));
        assertEquals(true, CycleProgress.withinPace(49, 0.49));
        assertEquals(true, CycleProgress.withinPace(49, 0.4901));
        assertEquals(false, CycleProgress.withinPace(49, 0.491));
    }

    private static int elapsed(Snapshot snapshot, long epoch, ZoneId zone) {
        return CycleProgress.elapsedPercent(snapshot, Instant.ofEpochSecond(epoch).atZone(zone));
    }
}
