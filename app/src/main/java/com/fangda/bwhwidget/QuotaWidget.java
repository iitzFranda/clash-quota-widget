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
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.EnumMap;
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

    private static final DateTimeFormatter SHORT_DATE = DateTimeFormatter.ofPattern("MM.dd");
    private static final DateTimeFormatter FULL_DATE = DateTimeFormatter.ofPattern("uuuu.MM.dd");
    private static final DateTimeFormatter RESET_TIME = DateTimeFormatter.ofPattern("MM.dd · HH:mm");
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
        if (snapshot != null && snapshot.reset > 0 && snapshot.reset <= now.toEpochSecond()) {
            state = context.getString(R.string.widget_pending);
        }

        WidgetRefreshFeedback.Visual visual = WidgetRefreshFeedback.currentVisual();
        Map<Layout, RemoteViews> layouts = new EnumMap<>(Layout.class);
        for (Layout layout : Layout.values()) {
            layouts.put(layout, render(context, name, snapshot, state, now, layout, visual));
        }

        for (int widgetId : widgetIds) {
            Bundle options = manager.getAppWidgetOptions(widgetId);
            List<SizeF> sizes = BundleCompat.getParcelableArrayList(options,
                    AppWidgetManager.OPTION_APPWIDGET_SIZES, SizeF.class);
            RemoteViews views;
            if (sizes == null || sizes.isEmpty()) {
                int width = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, WIDE_WIDTH);
                int height = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, DETAIL_HEIGHT);
                views = layouts.get(layoutFor(width, height));
            } else {
                Map<SizeF, RemoteViews> responsive = new LinkedHashMap<>();
                for (SizeF size : sizes) {
                    responsive.put(size, layouts.get(layoutFor(size.getWidth(), size.getHeight())));
                }
                views = new RemoteViews(responsive);
            }
            manager.updateAppWidget(widgetId, views);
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
                                      ZonedDateTime now, Layout layout,
                                      WidgetRefreshFeedback.Visual visual) {
        boolean compact = layout == Layout.COMPACT;
        int resource = switch (layout) {
            case COMPACT -> R.layout.quota_widget_compact;
            case PORTRAIT -> R.layout.quota_widget_portrait;
            case DETAIL, WIDE -> R.layout.quota_widget_detail;
        };
        RemoteViews views = new RemoteViews(context.getPackageName(), resource);
        if (layout == Layout.WIDE) {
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

        ZoneId zone = now.getZone();
        String missingDate = hasReadings && !compact
                ? context.getString(R.string.widget_date_unavailable) : empty;
        String expiry = snapshot != null && snapshot.expires > 0
                ? dateAt(snapshot.expires - 1, zone, compact ? SHORT_DATE : FULL_DATE) : missingDate;
        String reset = snapshot != null && snapshot.reset > 0
                ? dateAt(snapshot.reset, zone, compact ? SHORT_DATE : RESET_TIME) : missingDate;
        String status = state == null ? "" : state;
        String lastUpdate = "";
        if (snapshot != null && snapshot.fetched > 0) {
            ZonedDateTime fetched = Instant.ofEpochSecond(snapshot.fetched).atZone(zone);
            DateTimeFormatter format = fetched.toLocalDate().equals(now.toLocalDate())
                    ? CLOCK : RESET_TIME;
            lastUpdate = context.getString(R.string.widget_updated, format.format(fetched));
        }
        if (visual.refreshing()) {
            status = context.getString(R.string.widget_refreshing);
        } else if (!compact && !lastUpdate.isEmpty()) {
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
        views.setTextViewText(R.id.quota_status, status);
        views.setViewVisibility(R.id.quota_status, status.isEmpty() ? View.GONE : View.VISIBLE);
        int progressLevel = (int) Math.round(Math.min(ratio, 1.0) * 1000 * visual.fill());
        views.setProgressBar(R.id.quota_progress, 1000, progressLevel, false);
        views.setFloat(R.id.quota_refresh, "setRotation", visual.rotation());
        views.setContentDescription(R.id.quota_refresh, context.getString(
                visual.refreshing() ? R.string.widget_refreshing : R.string.widget_refresh));
        String progress = hasReadings ? context.getString(R.string.widget_progress, percentage)
                : context.getString(R.string.widget_progress_empty);
        if (compact && !lastUpdate.isEmpty()) {
            progress += " · " + lastUpdate;
        }
        views.setContentDescription(R.id.quota_progress, progress);

        Intent settings = new Intent(context, MainActivity.class);
        views.setOnClickPendingIntent(R.id.quota_name, PendingIntent.getActivity(
                context, 0, settings, PendingIntent.FLAG_IMMUTABLE));
        Intent refresh = new Intent(context, QuotaWidget.class).setAction(ACTION_REFRESH);
        views.setOnClickPendingIntent(R.id.quota_refresh, PendingIntent.getBroadcast(
                context, 0, refresh, PendingIntent.FLAG_IMMUTABLE));
        return views;
    }

    private static String dateAt(long timestamp, ZoneId zone, DateTimeFormatter format) {
        return format.format(Instant.ofEpochSecond(timestamp).atZone(zone));
    }

    private static String formatGiB(long bytes) {
        double gib = bytes / 1_073_741_824.0;
        String value = String.format(java.util.Locale.US, "%,.1f", gib);
        return value.endsWith(".0") ? value.substring(0, value.length() - 2) : value;
    }
}
