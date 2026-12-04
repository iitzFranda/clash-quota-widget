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
        assertEquals("已过0%", label(weekly, 200, SINGAPORE));
        assertEquals("已过50%", label(weekly, 302600, SINGAPORE));
        assertEquals("已过99%", label(weekly, 604999, SINGAPORE));
        assertEquals("", label(weekly, 605000, SINGAPORE));
    }

    @Test public void existingSnapshotWithOnlyResetUsesMonthlyEstimate() {
        ZonedDateTime reset = ZonedDateTime.of(2027, 1, 19, 18, 25, 33, 0, SINGAPORE);
        Snapshot legacy = new Snapshot(20, 100, 0, reset.toEpochSecond(), 0, 1);
        long midpoint = (reset.toEpochSecond() + reset.minusMonths(1).toEpochSecond()) / 2;
        assertEquals("已过约50%", label(legacy, midpoint, SINGAPORE));
        assertEquals("", label(legacy, reset.minusMonths(1).toEpochSecond() - 1, SINGAPORE));
    }

    @Test public void monthEndUsesCalendarMonthAndActualSecondsAcrossDst() {
        ZoneId zone = ZoneId.of("America/New_York");
        ZonedDateTime reset = ZonedDateTime.of(2024, 3, 31, 12, 0, 0, 0, zone);
        ZonedDateTime start = ZonedDateTime.of(2024, 2, 29, 12, 0, 0, 0, zone);
        long middle = start.toEpochSecond() + (reset.toEpochSecond() - start.toEpochSecond()) / 2;
        Snapshot snapshot = new Snapshot(20, 100, 0, reset.toEpochSecond(), 0, 1);
        assertEquals("已过约0%", CycleProgress.label(snapshot, start));
        assertEquals("已过约49%", label(snapshot, middle - 1, zone));
        assertEquals("已过约50%", label(snapshot, middle, zone));
    }

    @Test public void hidesUnavailableExpiredAndInconsistentCycles() {
        assertEquals("", label(null, 500, SINGAPORE));
        for (Snapshot unavailable : new Snapshot[]{
                new Snapshot(0, 100, 0, 0, 0, 1),
                new Snapshot(0, 100, 0, 499, 100, 1),
                new Snapshot(0, 100, 0, 600, 550, 1),
                new Snapshot(0, 100, 0, 550, 600, 1),
                new Snapshot(0, 100, 0, Long.MAX_VALUE, 1, 1)}) {
            assertEquals("", label(unavailable, 500, SINGAPORE));
        }
    }

    private static String label(Snapshot snapshot, long epoch, ZoneId zone) {
        return CycleProgress.label(snapshot, Instant.ofEpochSecond(epoch).atZone(zone));
    }
}
