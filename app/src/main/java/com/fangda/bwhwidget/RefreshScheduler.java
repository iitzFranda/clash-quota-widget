package com.fangda.bwhwidget;

import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Context;

import androidx.work.Data;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.ExistingWorkPolicy;
import androidx.work.OneTimeWorkRequest;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;

import java.util.UUID;
import java.util.concurrent.TimeUnit;

final class RefreshScheduler {
    private static final String PERIODIC = "quota-periodic";
    private static final String IMMEDIATE = "quota-immediate";

    private RefreshScheduler() {}

    static void reconcile(Context context) {
        WorkManager manager = WorkManager.getInstance(context);
        if (hasWidgets(context) && QuotaStore.configured(context)) {
            manager.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP,
                    new PeriodicWorkRequest.Builder(RefreshWorker.class, 30, TimeUnit.MINUTES)
                            .setInitialDelay(30, TimeUnit.MINUTES).build());
        } else {
            manager.cancelUniqueWork(PERIODIC);
        }
    }

    static UUID refresh(Context context) {
        return refresh(context, null);
    }

    static UUID refresh(Context context, String widgetToken) {
        OneTimeWorkRequest.Builder request = new OneTimeWorkRequest.Builder(RefreshWorker.class);
        if (widgetToken != null) {
            request.setInputData(new Data.Builder().putString(RefreshWorker.WIDGET_TOKEN, widgetToken).build());
        }
        OneTimeWorkRequest work = request.build();
        WorkManager.getInstance(context).enqueueUniqueWork(IMMEDIATE, ExistingWorkPolicy.REPLACE, work);
        return work.getId();
    }

    private static boolean hasWidgets(Context context) {
        return AppWidgetManager.getInstance(context)
                .getAppWidgetIds(new ComponentName(context, QuotaWidget.class)).length != 0;
    }
}
