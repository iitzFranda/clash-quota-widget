package com.fangda.bwhwidget;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;

import androidx.annotation.NonNull;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import java.net.HttpURLConnection;
import java.net.Proxy;

public final class RefreshWorker extends Worker {
    static final String WIDGET_TOKEN = "widget-refresh";
    private static final Object FETCH_LOCK = new Object();

    public RefreshWorker(@NonNull Context context, @NonNull WorkerParameters parameters) {
        super(context, parameters);
    }

    @NonNull
    @Override
    public Result doWork() {
        Context context = getApplicationContext();
        synchronized (FETCH_LOCK) {
            if (!isStopped()) {
                boolean success = QuotaStore.configured(context) && refresh(context);
                WidgetRefreshFeedback.reportResult(context, getInputData().getString(WIDGET_TOKEN), success);
            }
        }
        return Result.success();
    }

    private boolean refresh(Context context) {
        String revision = QuotaStore.revision(context);
        try {
            QuotaStore.Config config = QuotaStore.config(context);
            if (config == null || !config.revision().equals(revision)) {
                return false;
            }
            Network network = availableNetwork(context, config.vpnOnly());
            if (network == null) {
                QuotaStore.finish(context, revision, null, waiting(config.vpnOnly()));
                return false;
            }
            Snapshot snapshot = SubscriptionClient.fetch(config.url(), url ->
                    (HttpURLConnection) (config.vpnOnly() ? network.openConnection(url, Proxy.NO_PROXY)
                            : network.openConnection(url)));
            if (!isStopped()) {
                QuotaStore.finish(context, revision, snapshot, "");
                return revision.equals(QuotaStore.revision(context));
            }
        } catch (Exception unavailable) {
            if (!isStopped()) {
                boolean vpnOnly = QuotaStore.vpnOnly(context);
                String status = availableNetwork(context, vpnOnly) == null ? waiting(vpnOnly) :
                        unavailable instanceof SubscriptionClient.MissingQuota
                                ? QuotaStore.NO_QUOTA : QuotaStore.FAILED;
                QuotaStore.finish(context, revision, null, status);
            }
        }
        return false;
    }

    static Network availableNetwork(Context context, boolean vpnOnly) {
        ConnectivityManager manager = context.getSystemService(ConnectivityManager.class);
        Network network = manager.getActiveNetwork();
        if (network == null || !vpnOnly) {
            return network;
        }
        NetworkCapabilities capabilities = manager.getNetworkCapabilities(network);
        return capabilities != null && capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
                ? network : null;
    }

    private static String waiting(boolean vpnOnly) {
        return vpnOnly ? QuotaStore.WAITING : QuotaStore.OFFLINE;
    }
}
