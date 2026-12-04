package com.fangda.bwhwidget;

import java.util.Locale;

final class QuotaHeaders {
    static final long MAX_EPOCH = 253402300799L;
    static final String RESET = "X-Subscription-Next-Reset";

    static final String CYCLE_START = "X-Subscription-Cycle-Start";

    private QuotaHeaders() {}

    static Snapshot parse(String usage, String reset, String cycleStart, long now) {
        if (usage == null) {
            throw new IllegalArgumentException("Missing quota");
        }
        long upload = -1;
        long download = -1;
        long total = -1;
        long expires = 0;
        for (String field : usage.split(";")) {
            String[] pair = field.split("=", 2);
            if (pair.length != 2) {
                continue;
            }
            switch (pair[0].trim().toLowerCase(Locale.ROOT)) {
                case "upload" -> upload = Long.parseLong(pair[1].trim());
                case "download" -> download = Long.parseLong(pair[1].trim());
                case "total" -> total = Long.parseLong(pair[1].trim());
                case "expire" -> expires = epoch(pair[1]);
                default -> { }
            }
        }
        if (upload < 0 || download < 0 || total <= 0) {
            throw new IllegalArgumentException("Invalid quota");
        }
        return new Snapshot(Math.addExact(upload, download), total, expires, epoch(reset), epoch(cycleStart), now);
    }

    private static long epoch(String value) {
        if (value == null) {
            return 0;
        }
        try {
            long epoch = Long.parseLong(value.trim());
            return epoch > 0 && epoch <= MAX_EPOCH ? epoch : 0;
        } catch (NumberFormatException invalid) {
            return 0;
        }
    }
}
