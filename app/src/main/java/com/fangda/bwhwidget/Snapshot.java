package com.fangda.bwhwidget;

final class Snapshot {
    final long used;
    final long total;
    final long expires;
    final long reset;
    final long fetched;

    Snapshot(long used, long total, long expires, long reset, long fetched) {
        this.used = used;
        this.total = total;
        this.expires = expires;
        this.reset = reset;
        this.fetched = fetched;
    }
}
