package com.fangda.bwhwidget;

final class Snapshot {
    final long used;
    final long total;
    final long expires;
    final long reset;
    final long cycleStart;
    final long fetched;

    Snapshot(long used, long total, long expires, long reset, long cycleStart, long fetched) {
        this.used = used;
        this.total = total;
        this.expires = expires;
        this.reset = reset;
        this.cycleStart = cycleStart;
        this.fetched = fetched;
    }
}
