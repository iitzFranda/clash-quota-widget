package com.fangda.bwhwidget;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

public class QuotaHeadersTest {
    @Test public void readsQuotaAndOptionalDates() {
        Snapshot quota = QuotaHeaders.parse(
                "upload=1; download=41; total=100; expire=2000000000",
                "1900000000", "1880000000", 1890000000);
        assertEquals(42L, quota.used);
        assertEquals(100L, quota.total);
        assertEquals(2000000000L, quota.expires);
        assertEquals(1900000000L, quota.reset);
        assertEquals(1880000000L, quota.cycleStart);
        assertEquals(1890000000L, quota.fetched);
    }

    @Test public void acceptsLegacyHeaderAndAddsBothDirections() {
        Snapshot quota = QuotaHeaders.parse("UPLOAD = 15; download=4; total=100", null, null, 1);
        assertEquals(19, quota.used);
        assertEquals(0, quota.expires);
        assertEquals(0, quota.reset);
        assertEquals(0, quota.cycleStart);
    }

    @Test public void rejectsMissingInvalidAndOverflowingCounters() {
        assertThrows(IllegalArgumentException.class, () -> QuotaHeaders.parse(null, null, null, 1));
        assertThrows(IllegalArgumentException.class, () -> QuotaHeaders.parse("upload=1; total=2", null, null, 1));
        assertThrows(IllegalArgumentException.class, () -> QuotaHeaders.parse("upload=1; download=0; total=0", null, null, 1));
        assertThrows(ArithmeticException.class, () -> QuotaHeaders.parse(
                "upload=9223372036854775807; download=1; total=10", null, null, 1));
    }
}
