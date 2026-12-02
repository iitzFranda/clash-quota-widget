package com.fangda.bwhwidget;

import android.animation.ValueAnimator;
import android.content.BroadcastReceiver.PendingResult;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.animation.PathInterpolator;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.Observer;
import androidx.work.WorkInfo;
import androidx.work.WorkManager;

import java.util.UUID;

final class WidgetRefreshFeedback {
    private static final long PRESS_MILLIS = 120;
    private static final long SETTLE_MILLIS = 160;
    private static final long WAIT_MILLIS = 5000;
    private static final long CONFIRM_MILLIS = 1300;
    private static final int SETTLE_STEPS = 4;
    private static final float PRESSED_ANGLE = 18f;
    private static final PathInterpolator EASE_OUT = new PathInterpolator(.23f, 1f, .32f, 1f);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Visual IDLE = new Visual(0, -1, false, State.IDLE);
    private static WidgetRefreshFeedback active;

    enum State { IDLE, REQUESTED, QUEUED, CONFIRMED }

    record Visual(float rotation, int barLevel, boolean spinning, State state) {
        boolean refreshing() { return state == State.REQUESTED || state == State.QUEUED; }
        boolean justUpdated() { return state == State.CONFIRMED; }
    }

    private final Context context;
    private final String token = UUID.randomUUID().toString();
    private final String revision;
    private final boolean animate = ValueAnimator.areAnimatorsEnabled();
    private final long start = SystemClock.uptimeMillis();
    private final int previousLevel;
    private final Observer<WorkInfo> workObserver = this::workChanged;
    private final Runnable spin = this::startSpinner;
    private final Runnable timeout = this::releaseTap;
    private final Runnable advance = this::advanceSettle;
    private final Runnable dismiss = this::finish;
    private PendingResult broadcast;
    private LiveData<WorkInfo> observation;
    private Visual visual;
    private boolean running;
    private long spinStart;
    private long settleStart;
    private int targetLevel;
    private float fromAngle;
    private float toAngle;
    private boolean success;

    private WidgetRefreshFeedback(Context context, PendingResult broadcast, int previousLevel) {
        this.context = context.getApplicationContext();
        this.broadcast = broadcast;
        this.previousLevel = previousLevel;
        revision = QuotaStore.revision(context);
        visual = new Visual(animate ? PRESSED_ANGLE : 0f, previousLevel, false, State.REQUESTED);
    }

    static boolean isActive() {
        // A second tap during confirmation is a new request. A delayed job may be retried.
        return active != null && active.visual.refreshing()
                && SystemClock.uptimeMillis() - active.start < WAIT_MILLIS;
    }

    static Visual currentVisual() {
        return active == null ? IDLE : active.visual;
    }

    static void start(Context context, PendingResult broadcast) {
        int oldLevel = active == null ? -1 : active.visual.barLevel();
        if (active != null) {
            active.clear();
        }
        if (oldLevel < 0) {
            oldLevel = QuotaMotion.level(QuotaStore.read(context));
        }
        WidgetRefreshFeedback tap = new WidgetRefreshFeedback(context, broadcast, oldLevel);
        active = tap;
        try {
            QuotaWidget.updateAll(context);
            MAIN.postDelayed(tap.timeout, WAIT_MILLIS);
            if (tap.animate) {
                MAIN.postDelayed(tap.spin, PRESS_MILLIS);
            }
            UUID work = RefreshScheduler.refresh(context, tap.token);
            tap.observation = WorkManager.getInstance(context).getWorkInfoByIdLiveData(work);
            tap.observation.observeForever(tap.workObserver);
        } catch (RuntimeException error) {
            tap.finish();
            throw error;
        }
    }

    static void reportResult(Context context, String token, boolean success) {
        MAIN.post(() -> {
            if (active != null && active.token.equals(token) && active.visual.refreshing()) {
                active.complete(success);
            } else if (active == null || !active.revision.equals(QuotaStore.revision(context))) {
                // A worker surviving a process restart can always restore the real readings.
                if (active != null) {
                    active.finish();
                } else {
                    QuotaWidget.updateAll(context);
                }
            }
        });
    }

    private void workChanged(WorkInfo work) {
        if (active != this || work == null) return;
        running = work.getState() == WorkInfo.State.RUNNING;
        if (work.getState() == WorkInfo.State.CANCELLED || work.getState() == WorkInfo.State.FAILED) {
            finish();
        } else if (running && visual.refreshing() && !visual.spinning()
                && SystemClock.uptimeMillis() - start >= PRESS_MILLIS) {
            startSpinner();
        } else if (work.getState() == WorkInfo.State.ENQUEUED
                && broadcast == null && visual.refreshing()) {
            showQueued();
        }
    }

    private void startSpinner() {
        if (!running || !visual.refreshing() || visual.spinning()) return;
        spinStart = SystemClock.uptimeMillis();
        visual = new Visual(0, previousLevel, animate, State.REQUESTED);
        // The launcher draws the indeterminate arrow. No per-frame IPC while waiting.
        QuotaWidget.updateAll(context);
    }

    private void releaseTap() {
        releaseBroadcast();
        if (!running && visual.refreshing()) {
            showQueued();
        }
    }

    private void showQueued() {
        if (visual.state() == State.QUEUED) return;
        visual = new Visual(0, previousLevel, false, State.QUEUED);
        QuotaWidget.updateAll(context);
    }

    private void complete(boolean received) {
        MAIN.removeCallbacks(spin);
        if (!revision.equals(QuotaStore.revision(context))) {
            finish();
            return;
        }
        success = received;
        settleStart = SystemClock.uptimeMillis();
        targetLevel = QuotaMotion.level(QuotaStore.read(context));
        int period = context.getResources().getInteger(R.integer.refresh_spin_period);
        fromAngle = visual.spinning() ? PRESSED_ANGLE +
                ((settleStart - spinStart) % period) * 360f / period : visual.rotation();
        // The two-arrow glyph has half-turn symmetry. Continue forward from a running spin.
        toAngle = visual.spinning() ? (float) Math.ceil(fromAngle / 180f) * 180f : 0f;
        int initial = previousLevel >= 0 && success && animate ? previousLevel : targetLevel;
        visual = new Visual(animate ? fromAngle : 0f, initial, false,
                success ? State.CONFIRMED : State.IDLE);
        QuotaWidget.updateAll(context);
        if (animate) {
            MAIN.postDelayed(advance, SETTLE_MILLIS / SETTLE_STEPS);
        } else {
            confirmOrFinish();
        }
    }

    private void advanceSettle() {
        if (!revision.equals(QuotaStore.revision(context))) {
            finish();
            return;
        }
        float time = Math.min(1f, (SystemClock.uptimeMillis() - settleStart) / (float) SETTLE_MILLIS);
        float eased = EASE_OUT.getInterpolation(time);
        int level = success ? QuotaMotion.interpolate(previousLevel, targetLevel, eased) : targetLevel;
        float angle = time >= 1 ? 0 : fromAngle + (toAngle - fromAngle) * eased;
        visual = new Visual(angle, level, false, visual.state());
        QuotaWidget.updateMotion(context, angle, level);
        if (time < 1) {
            MAIN.postDelayed(advance, SETTLE_MILLIS / SETTLE_STEPS);
        } else {
            confirmOrFinish();
        }
    }

    private void confirmOrFinish() {
        if (success) {
            MAIN.postDelayed(dismiss, CONFIRM_MILLIS);
        } else {
            finish();
        }
    }

    private void finish() {
        clear();
        active = null;
        QuotaWidget.updateAll(context);
    }

    private void clear() {
        MAIN.removeCallbacks(spin);
        MAIN.removeCallbacks(timeout);
        MAIN.removeCallbacks(advance);
        MAIN.removeCallbacks(dismiss);
        if (observation != null) {
            observation.removeObserver(workObserver);
        }
        releaseBroadcast();
    }

    private void releaseBroadcast() {
        if (broadcast != null) {
            broadcast.finish();
            broadcast = null;
        }
    }
}
