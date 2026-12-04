package com.fangda.bwhwidget;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.RelativeSizeSpan;
import android.util.SizeF;
import android.util.TypedValue;
import android.view.View;
import android.widget.RemoteViews;

import androidx.core.os.BundleCompat;

import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class QuotaWidget extends AppWidgetProvider {
    private static final String ACTION_REFRESH = "com.fangda.bwhwidget.REFRESH";
    private static final int DETAIL_WIDTH = 178;
    private static final int DETAIL_HEIGHT = 108;
    private static final int WIDE_WIDTH = 320;
    private static final int PORTRAIT_HEIGHT = 175;

    private enum Layout { COMPACT, PORTRAIT, DETAIL, WIDE }

    private static final DateTimeFormatter MONTH_DAY = DateTimeFormatter.ofPattern("MM月dd日");
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("MM月dd日 HH:mm");
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm");

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] widgetIds) {
        renderAll(context, manager, widgetIds);
        RefreshScheduler.reconcile(context);
    }

    @Override
    public void onAppWidgetOptionsChanged(Context context, AppWidgetManager manager,
                                          int appWidgetId, Bundle options) {
        renderAll(context, manager, new int[]{appWidgetId});
    }

    @Override
    public void onDisabled(Context context) {
        RefreshScheduler.reconcile(context);
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        if (ACTION_REFRESH.equals(intent.getAction())) {
            if (QuotaStore.configured(context) && !WidgetRefreshFeedback.isActive()) {
                WidgetRefreshFeedback.start(context, goAsync());
            }
            return;
        }
        super.onReceive(context, intent);
    }

    public static void updateAll(Context context) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        int[] widgetIds = manager.getAppWidgetIds(new ComponentName(context, QuotaWidget.class));
        renderAll(context, manager, widgetIds);
    }

    private static void renderAll(Context context, AppWidgetManager manager, int[] widgetIds) {
        if (widgetIds.length == 0) {
            return;
        }

        boolean configured = QuotaStore.configured(context);
        Snapshot snapshot = configured ? QuotaStore.read(context) : null;
        String name = QuotaStore.name(context);
        String state = configured ? QuotaStore.status(context) : context.getString(R.string.widget_setup);
        ZonedDateTime now = ZonedDateTime.now();
        if (state.isEmpty() && snapshot != null && snapshot.reset > 0 && snapshot.reset <= now.toEpochSecond()) {
            state = context.getString(R.string.widget_pending);
        }

        WidgetRefreshFeedback.Visual visual = WidgetRefreshFeedback.currentVisual();
        for (int widgetId : widgetIds) {
            Bundle options = manager.getAppWidgetOptions(widgetId);
            List<SizeF> sizes = BundleCompat.getParcelableArrayList(options,
                    AppWidgetManager.OPTION_APPWIDGET_SIZES, SizeF.class);
            RemoteViews views;
            if (sizes == null || sizes.isEmpty()) {
                int width = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, WIDE_WIDTH);
                int height = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, DETAIL_HEIGHT);
                views = render(context, name, snapshot, state, now, width, height, configured, visual);
            } else if (sizes.size() == 1) {
                SizeF size = sizes.get(0);
                views = render(context, name, snapshot, state, now,
                        size.getWidth(), size.getHeight(), configured, visual);
            } else {
                Map<SizeF, RemoteViews> responsive = new LinkedHashMap<>();
                for (SizeF size : sizes) {
                    responsive.put(size, render(context, name, snapshot, state, now,
                            size.getWidth(), size.getHeight(), configured, visual));
                }
                views = new RemoteViews(responsive);
            }
            manager.updateAppWidget(widgetId, views);
        }
    }

    static void updateMotion(Context context, float angle, int level) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        int[] ids = manager.getAppWidgetIds(new ComponentName(context, QuotaWidget.class));
        RemoteViews patch = new RemoteViews(context.getPackageName(), R.layout.quota_widget_compact);
        patch.setFloat(R.id.quota_refresh_glyph, "setRotation", angle);
        patch.setInt(R.id.quota_progress, "setProgress", Math.max(0, level));
        for (int id : ids) {
            List<SizeF> sizes = BundleCompat.getParcelableArrayList(manager.getAppWidgetOptions(id),
                    AppWidgetManager.OPTION_APPWIDGET_SIZES, SizeF.class);
            if (sizes != null && sizes.size() > 1) {
                // A size-mapped RemoteViews owns actions on its children, not its root.
                renderAll(context, manager, new int[]{id});
            } else {
                manager.partiallyUpdateAppWidget(id, patch);
            }
        }
    }

    private static Layout layoutFor(float width, float height) {
        if (height >= PORTRAIT_HEIGHT && (width < DETAIL_WIDTH || height >= width * 1.2f)) {
            return Layout.PORTRAIT;
        }
        if (width < DETAIL_WIDTH || height < DETAIL_HEIGHT) {
            return Layout.COMPACT;
        }
        return width < WIDE_WIDTH ? Layout.DETAIL : Layout.WIDE;
    }

    private static RemoteViews render(Context context, String name, Snapshot snapshot, String state,
                                      ZonedDateTime now, float width, float height, boolean configured,
                                      WidgetRefreshFeedback.Visual visual) {
        Layout layout = layoutFor(width, height);
        boolean compact = layout == Layout.COMPACT;
        int resource = switch (layout) {
            case COMPACT -> R.layout.quota_widget_compact;
            case PORTRAIT -> R.layout.quota_widget_portrait;
            case DETAIL, WIDE -> R.layout.quota_widget_detail;
        };
        RemoteViews views = new RemoteViews(context.getPackageName(), resource);
        // Reserve the measured height for the text rows before growing the touch target.
        int textHeight = switch (layout) {
            case COMPACT -> 73; // Reserve two full date rows inside the rounded corners.
            case PORTRAIT -> 190; // Leave room for a wrapped reset time and status on 2×2.
            case DETAIL, WIDE -> 115;
        };
        float headerHeight = Math.max(compact ? 20 : 26, Math.min(48, height - textHeight));
        views.setViewLayoutHeight(R.id.quota_header, headerHeight, TypedValue.COMPLEX_UNIT_DIP);
        if (layout == Layout.PORTRAIT && height < 250) {
            views.setTextViewTextSize(R.id.quota_percent, TypedValue.COMPLEX_UNIT_SP, 29);
        } else if (layout == Layout.WIDE) {
            views.setTextViewTextSize(R.id.quota_percent, TypedValue.COMPLEX_UNIT_SP, 37);
            views.setTextViewTextSize(R.id.quota_name, TypedValue.COMPLEX_UNIT_SP, 19);
        }

        String empty = context.getString(R.string.widget_placeholder);
        boolean hasReadings = snapshot != null && snapshot.total > 0 && snapshot.used >= 0;
        double ratio = hasReadings ? (double) snapshot.used / snapshot.total : 0;
        String percentage = hasReadings
                ? String.format(java.util.Locale.US, "%.1f%%", ratio * 100) : empty;
        String volume = empty;
        if (hasReadings) {
            volume = formatGiB(snapshot.used);
            if (!compact) {
                volume += " / " + formatGiB(snapshot.total);
            }
            volume += " GiB";
        }

        String missingDate = hasReadings && !compact
                ? context.getString(R.string.widget_date_unavailable) : empty;
        String expiry = snapshot != null && snapshot.expires > 0
                ? MONTH_DAY.format(Instant.ofEpochSecond(snapshot.expires - 1).atZone(now.getZone())) : missingDate;
        String reset = snapshot != null && snapshot.reset > 0
                ? (compact ? MONTH_DAY : DATE_TIME).format(Instant.ofEpochSecond(snapshot.reset).atZone(now.getZone())) : missingDate;
        int elapsedPercent = CycleProgress.elapsedPercent(snapshot, now);
        String status = state;
        String lastUpdate = "";
        if (snapshot != null && snapshot.fetched > 0) {
            ZonedDateTime fetched = Instant.ofEpochSecond(snapshot.fetched).atZone(now.getZone());
            DateTimeFormatter format = fetched.toLocalDate().equals(now.toLocalDate())
                    ? CLOCK : DATE_TIME;
            lastUpdate = context.getString(R.string.widget_updated, format.format(fetched));
        }
        if (visual.refreshing()) {
            status = context.getString(visual.state() == WidgetRefreshFeedback.State.QUEUED
                    ? R.string.widget_refresh_queued : R.string.widget_refreshing);
        } else if (compact) {
            if (state.isEmpty() && visual.justUpdated()) {
                status = context.getString(R.string.widget_recent_success);
            } else {
                status = switch (state) {
                    case QuotaStore.WAITING -> context.getString(R.string.widget_waiting_vpn);
                    case QuotaStore.OFFLINE -> context.getString(R.string.widget_waiting_network);
                    case QuotaStore.FAILED -> context.getString(R.string.widget_refresh_failed);
                    case QuotaStore.NO_QUOTA -> context.getString(R.string.widget_no_quota);
                    default -> state;
                };
            }
        } else if (!lastUpdate.isEmpty()) {
            status = status.isEmpty() ? lastUpdate : status + " · " + lastUpdate;
        }

        views.setTextViewText(R.id.quota_name, name);
        SpannableString metric = new SpannableString(percentage);
        if (hasReadings) {
            metric.setSpan(new RelativeSizeSpan(compact ? 0.76f : 0.65f),
                    metric.length() - 1, metric.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        views.setTextViewText(R.id.quota_percent, metric);
        views.setTextViewText(R.id.quota_volume, volume);
        views.setTextViewText(R.id.quota_expiry, compact
                ? context.getString(R.string.widget_expiry_short, expiry) : expiry);
        views.setTextViewText(R.id.quota_reset, compact
                ? context.getString(R.string.widget_reset_short, reset) : reset);
        views.setViewVisibility(R.id.quota_cycle, elapsedPercent < 0 ? View.GONE : View.VISIBLE);
        if (elapsedPercent >= 0) {
            String cycle = elapsedPercent + "%";
            boolean withinPace = CycleProgress.withinPace(elapsedPercent, ratio);
            views.setTextViewText(R.id.quota_cycle, cycle);
            views.setTextColor(R.id.quota_cycle, context.getColor(withinPace
                    ? R.color.cycle_within_pace : R.color.cycle_over_pace));
            int description = snapshot.cycleStart > 0
                    ? R.string.widget_cycle_description : R.string.widget_estimated_cycle_description;
            String pace = context.getString(withinPace ? R.string.widget_cycle_within : R.string.widget_cycle_over);
            views.setContentDescription(R.id.quota_cycle, context.getString(description, cycle, pace));
        }
        views.setTextViewText(R.id.quota_status, status);
        views.setViewVisibility(R.id.quota_status, status.isEmpty() ? View.GONE : View.VISIBLE);
        int level = visual.barLevel() >= 0 ? visual.barLevel() : QuotaMotion.level(snapshot);
        views.setProgressBar(R.id.quota_progress, QuotaMotion.MAX_LEVEL, Math.max(0, level), false);
        views.setViewVisibility(R.id.quota_refresh_glyph, visual.spinning() ? View.INVISIBLE : View.VISIBLE);
        views.setViewVisibility(R.id.quota_refresh_spinner, visual.spinning() ? View.VISIBLE : View.GONE);
        views.setFloat(R.id.quota_refresh_glyph, "setRotation", visual.rotation());
        views.setContentDescription(R.id.quota_refresh, context.getString(
                !configured ? R.string.widget_setup : visual.state() == WidgetRefreshFeedback.State.QUEUED
                        ? R.string.widget_refresh_queued : visual.refreshing()
                                ? R.string.widget_refreshing : R.string.widget_refresh));
        String progress = hasReadings ? context.getString(R.string.widget_progress, percentage)
                : context.getString(R.string.widget_progress_empty);
        if (compact && !lastUpdate.isEmpty()) {
            progress += " · " + lastUpdate;
        }
        views.setContentDescription(R.id.quota_progress, progress);

        Intent settings = new Intent(context, MainActivity.class);
        PendingIntent openSettings = PendingIntent.getActivity(
                context, 0, settings, PendingIntent.FLAG_IMMUTABLE);
        views.setOnClickPendingIntent(android.R.id.background, openSettings);
        Intent refresh = new Intent(context, QuotaWidget.class).setAction(ACTION_REFRESH);
        views.setOnClickPendingIntent(R.id.quota_refresh, configured ? PendingIntent.getBroadcast(
                context, 0, refresh, PendingIntent.FLAG_IMMUTABLE) : openSettings);
        return views;
    }

    static String formatGiB(long bytes) {
        double gib = bytes / 1_073_741_824.0;
        String value = String.format(java.util.Locale.US, "%,.1f", gib);
        return value.endsWith(".0") ? value.substring(0, value.length() - 2) : value;
    }
}
