package com.fangda.bwhwidget;

final class QuotaMotion {
    static final int MAX_LEVEL = 1000;

    private QuotaMotion() { }

    static int level(Snapshot snapshot) {
        if (snapshot == null || snapshot.total <= 0 || snapshot.used < 0) {
            return -1;
        }
        return (int) Math.round(MAX_LEVEL * Math.min(1.0, (double) snapshot.used / snapshot.total));
    }

    static int interpolate(int from, int to, float fraction) {
        // First reading has no earlier amount from which to transition.
        return from < 0 || to < 0 ? to : Math.round(from + (to - from) * fraction);
    }
}
