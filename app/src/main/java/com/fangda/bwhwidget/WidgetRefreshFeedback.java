package com.fangda.bwhwidget;

import android.animation.ValueAnimator;
import android.content.BroadcastReceiver.PendingResult;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.util.UUID;

final class WidgetRefreshFeedback {
    private static final long SPIN_MILLIS = 960;
    private static final long FILL_MILLIS = 560;
    private static final long CONFIRM_MILLIS = 1300;
    private static final long WAIT_MILLIS = 5000;
    private static final long FRAME_MILLIS = 64;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Visual IDLE = new Visual(0, 1, false, false);
    private static WidgetRefreshFeedback active;

    record Visual(float rotation, float fill, boolean refreshing, boolean justUpdated) { }

    private final Context context;
    private final PendingResult broadcast;
    private final String token = UUID.randomUUID().toString();
    private final long start = SystemClock.uptimeMillis();
    private final boolean animate = ValueAnimator.areAnimatorsEnabled();
    private final Runnable frame = this::drawFrame;
    private Visual visual = new Visual(0, 1, true, false);
    private Boolean refreshSucceeded;
    private long fillStart = -1;

    private WidgetRefreshFeedback(Context context, PendingResult broadcast) {
        this.context = context.getApplicationContext();
        this.broadcast = broadcast;
    }

    static boolean isActive() {
        return active != null;
    }

    static Visual currentVisual() {
        return active == null ? IDLE : active.visual;
    }

    static void start(Context context, PendingResult broadcast) {
        active = new WidgetRefreshFeedback(context, broadcast);
        active.drawFrame();
        RefreshScheduler.refresh(context, active.token);
    }

    static void reportResult(Context context, String token, boolean success) {
        MAIN.post(() -> {
            if (active != null && active.token.equals(token)) {
                active.refreshSucceeded = success;
                MAIN.removeCallbacks(active.frame);
                active.drawFrame();
            } else if (active == null && token != null && success) {
                // WorkManager may finish after the tap broadcast's bounded wait.
                active = new WidgetRefreshFeedback(context, null);
                active.refreshSucceeded = true;
                active.drawFrame();
            } else if (active == null) {
                QuotaWidget.updateAll(context);
            }
        });
    }

    private void drawFrame() {
        long now = SystemClock.uptimeMillis();
        long elapsed = now - start;
        long nextDelay;
        if (broadcast != null && animate && elapsed < SPIN_MILLIS) {
            visual = new Visual((elapsed * 720f / SPIN_MILLIS) % 360f, 1, true, false);
            nextDelay = FRAME_MILLIS;
        } else if (refreshSucceeded == null && elapsed < WAIT_MILLIS) {
            visual = new Visual(0, 1, true, false);
            nextDelay = WAIT_MILLIS - elapsed;
        } else if (Boolean.TRUE.equals(refreshSucceeded)) {
            if (fillStart < 0) {
                fillStart = now;
            }
            long fillDuration = animate ? FILL_MILLIS : 0;
            long sinceResult = now - fillStart;
            if (sinceResult >= fillDuration + CONFIRM_MILLIS) {
                finish();
                return;
            }
            if (sinceResult < fillDuration) {
                float progress = sinceResult / (float) FILL_MILLIS;
                visual = new Visual(0, 1 - (1 - progress) * (1 - progress), false, true);
                nextDelay = FRAME_MILLIS;
            } else {
                visual = new Visual(0, 1, false, true);
                nextDelay = fillDuration + CONFIRM_MILLIS - sinceResult;
            }
        } else {
            finish();
            return;
        }
        QuotaWidget.updateAll(context);
        MAIN.postDelayed(frame, nextDelay);
    }

    private void finish() {
        active = null;
        MAIN.removeCallbacks(frame);
        try {
            QuotaWidget.updateAll(context);
        } finally {
            if (broadcast != null) {
                broadcast.finish();
            }
        }
    }
}
