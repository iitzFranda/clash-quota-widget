package com.fangda.bwhwidget;

import android.app.Activity;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Build;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.Observer;
import androidx.work.WorkInfo;
import androidx.work.WorkManager;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.UUID;

public final class MainActivity extends Activity {
    private static final int INK = Color.rgb(18, 39, 65);
    private static final int BLUE = Color.rgb(7, 92, 128);
    private static final int MUTED = Color.rgb(67, 91, 114);
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("MM.dd HH:mm");

    private static final DateTimeFormatter EXPIRY = DateTimeFormatter.ofPattern("uuuu.MM.dd");
    private LinearLayout page;
    private boolean editing;
    private boolean started;
    private boolean restoredWork;
    private Runnable removeEditorBackHandler;
    private UUID pending;
    private LiveData<WorkInfo> observation;
    private WorkInfo.State lastResult;
    private final Observer<WorkInfo> resultObserver = this::workChanged;
    private TextView subscription;
    private TextView percentage;
    private TextView capacity;
    private TextView reset;
    private TextView expiry;
    private TextView lastSuccess;
    private ProgressBar progress;
    private Button refresh;
    private EditText name;
    private EditText address;
    private TextView status;
    private Switch vpnOnly;
    private PopupWindow subscriptionHelp;
    private SharedPreferences store;
    private boolean hadNetwork;

    private final SharedPreferences.OnSharedPreferenceChangeListener storeListener =
            (preferences, key) -> updateHome();
    private final ConnectivityManager.NetworkCallback networkCallback =
            new ConnectivityManager.NetworkCallback() {
                @Override
                public void onCapabilitiesChanged(Network network, NetworkCapabilities capabilities) {
                    runOnUiThread(MainActivity.this::networkChanged);
                }

                @Override
                public void onLost(Network network) {
                    runOnUiThread(MainActivity.this::networkChanged);
                }
            };

    @Override
    protected void onCreate(Bundle savedState) {
        super.onCreate(savedState);
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setFocusableInTouchMode(true);
        page.setBackgroundColor(Color.rgb(247, 250, 254));
        page.setOnApplyWindowInsetsListener((view, insets) -> {
            var bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            var keyboard = insets.getInsets(WindowInsets.Type.ime());
            view.setPadding(dp(24) + bars.left, dp(22) + bars.top,
                    dp(24) + bars.right, dp(24) + Math.max(bars.bottom, keyboard.bottom));
            return insets;
        });

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.addView(page);
        setContentView(scroll);
        store = getSharedPreferences("quota", Context.MODE_PRIVATE);
        if (savedState != null && savedState.containsKey("pending")) {
            pending = UUID.fromString(savedState.getString("pending"));
            restoredWork = true;
        }
        if (!QuotaStore.configured(this) || (savedState != null && savedState.getBoolean("editing"))) {
            showEditor();
            if (savedState != null && savedState.getBoolean("editing")) {
                name.setText(savedState.getString("name", ""));
                vpnOnly.setChecked(savedState.getBoolean("vpn_only", QuotaStore.vpnOnly(this)));
            }
        } else {
            showHome();
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putBoolean("editing", editing);
        if (editing) {
            state.putString("name", name.getText().toString());
            state.putBoolean("vpn_only", vpnOnly.isChecked());
        }
        if (pending != null) {
            state.putString("pending", pending.toString());
        }
    }

    private void beginPage(String heading) {
        page.removeAllViews();
        ((ScrollView) page.getParent()).scrollTo(0, 0);
        TextView title = text(heading, 24, INK);
        title.setTypeface(null, Typeface.BOLD);
        page.addView(title, margins(0, 20));
    }

    private void showEditor() {
        editing = true;
        boolean configured = QuotaStore.configured(this);
        beginPage(configured ? "编辑订阅" : getString(R.string.app_name));
        TextView addressLabel = text(getString(R.string.subscription_url_label), 14, INK);
        LinearLayout addressHeading = new LinearLayout(this);
        addressHeading.setGravity(Gravity.CENTER_VERTICAL);
        addressHeading.addView(addressLabel);
        ImageButton help = new ImageButton(this);
        help.setImageResource(R.drawable.ic_subscription_info);
        help.setContentDescription(getString(R.string.subscription_help_button));
        var selectable = new TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, selectable, true);
        help.setBackgroundResource(selectable.resourceId);
        help.setOnClickListener(view -> showSubscriptionHelp(addressHeading));
        var helpSize = new LinearLayout.LayoutParams(dp(48), dp(48));
        helpSize.setMarginStart(dp(2));
        addressHeading.addView(help, helpSize);
        page.addView(addressHeading);
        address = new EditText(this);
        address.setId(View.generateViewId());
        addressLabel.setLabelFor(address.getId());
        address.setSingleLine();
        address.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD |
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        address.setSaveEnabled(false);
        address.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        address.setFilters(new InputFilter[]{new InputFilter.LengthFilter(4096)});
        address.setHint(configured ? "链接已保存，留空沿用" : "粘贴 HTTPS 订阅链接");
        page.addView(address, margins(0, 18));

        TextView nameLabel = text("订阅名称（选填）", 14, INK);
        page.addView(nameLabel);
        name = new EditText(this);
        name.setId(View.generateViewId());
        nameLabel.setLabelFor(name.getId());
        name.setSingleLine();
        name.setHint(QuotaStore.DEFAULT_NAME);
        name.setFilters(new InputFilter[]{new InputFilter.LengthFilter(48)});
        if (configured) {
            name.setText(QuotaStore.name(this));
        }
        page.addView(name, margins(0, 14));

        vpnOnly = new Switch(this);
        vpnOnly.setText("仅通过 VPN 刷新");
        vpnOnly.setChecked(QuotaStore.vpnOnly(this));
        page.addView(vpnOnly, margins(4, 0));
        page.addView(text("关闭后可使用手机当前网络。", 12, MUTED), margins(3, 9));

        Button save = action("保存并测试刷新", true);
        save.setOnClickListener(view -> save());
        page.addView(save, margins(12, 6));
        if (configured) {
            if (Build.VERSION.SDK_INT >= 33) {
                android.window.OnBackInvokedCallback callback = this::showHome;
                var dispatcher = getOnBackInvokedDispatcher();
                dispatcher.registerOnBackInvokedCallback(
                        android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback);
                removeEditorBackHandler = () -> dispatcher.unregisterOnBackInvokedCallback(callback);
            }
            Button cancel = action("取消", false);
            cancel.setOnClickListener(view -> showHome());
            page.addView(cancel, margins(4, 0));
        }
        page.requestFocus();
    }

    private void showHome() {
        clearEditorBackHandler();
        editing = false;
        beginPage(getString(R.string.app_name));

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.quota_surface);
        card.setPadding(dp(20), dp(18), dp(20), dp(18));
        page.addView(card, margins(0, 12));

        subscription = text("", 19, INK);
        subscription.setTypeface(null, Typeface.BOLD);
        card.addView(subscription, margins(0, 14));
        card.addView(text("已使用", 13, MUTED));
        percentage = text("", 39, INK);
        percentage.setTypeface(null, Typeface.BOLD);
        percentage.setFontFeatureSettings("tnum");
        card.addView(percentage);
        capacity = text("", 16, INK);
        card.addView(capacity);
        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setProgressDrawable(getDrawable(R.drawable.quota_progress));
        progress.setMax(1000);
        progress.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        var bar = margins(10, 16);
        bar.height = dp(5);
        card.addView(progress, bar);

        LinearLayout dates = new LinearLayout(this);
        dates.setOrientation(LinearLayout.HORIZONTAL);
        card.addView(dates);
        reset = dateField(dates, "流量重置");
        expiry = dateField(dates, "订阅到期");
        lastSuccess = text("", 12, MUTED);
        card.addView(lastSuccess, margins(14, 0));

        status = text("", 15, INK);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        page.addView(status, margins(2, 14));

        AppWidgetManager widgets = AppWidgetManager.getInstance(this);
        ComponentName provider = new ComponentName(this, QuotaWidget.class);
        boolean canPin = widgets.isRequestPinAppWidgetSupported();
        boolean suggestPin = canPin && widgets.getAppWidgetIds(provider).length == 0;
        refresh = action("刷新用量", !suggestPin);
        refresh.setOnClickListener(view -> requestRefresh());
        page.addView(refresh, margins(0, 10));
        if (canPin) {
            Button pin = action("添加桌面小组件", suggestPin);
            pin.setOnClickListener(view -> widgets.requestPinAppWidget(provider, null, null));
            page.addView(pin, suggestPin ? page.indexOfChild(refresh) : page.getChildCount(), margins(0, 10));
        }
        Button edit = action("编辑订阅", false);
        edit.setOnClickListener(view -> showEditor());
        page.addView(edit, margins(0, 0));
        page.requestFocus();
        updateHome();
    }

    private TextView dateField(LinearLayout parent, String label) {
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        parent.addView(column, new LinearLayout.LayoutParams(0, -2, 1));
        column.addView(text(label, 12, MUTED));
        TextView value = text("", 15, INK);
        column.addView(value, margins(2, 0));
        return value;
    }

    @Override
    protected void onStart() {
        super.onStart();
        started = true;
        store.registerOnSharedPreferenceChangeListener(storeListener);
        hadNetwork = RefreshWorker.availableNetwork(this, QuotaStore.vpnOnly(this)) != null;
        getSystemService(ConnectivityManager.class).registerDefaultNetworkCallback(networkCallback);
        observePending();
        updateHome();
    }

    @Override
    protected void onStop() {
        started = false;
        if (subscriptionHelp != null) {
            subscriptionHelp.dismiss();
        }
        stopObserving();
        getSystemService(ConnectivityManager.class).unregisterNetworkCallback(networkCallback);
        store.unregisterOnSharedPreferenceChangeListener(storeListener);
        super.onStop();
    }

    // Android 12 fallback. The editor registers an OnBackInvokedCallback on API 33+.
    @android.annotation.SuppressLint("GestureBackNavigation")
    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (editing && QuotaStore.configured(this)) {
            showHome();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {
        clearEditorBackHandler();
        super.onDestroy();
    }

    private void clearEditorBackHandler() {
        if (removeEditorBackHandler != null) {
            removeEditorBackHandler.run();
            removeEditorBackHandler = null;
        }
    }

    private void showSubscriptionHelp(View anchor) {
        if (subscriptionHelp != null) {
            subscriptionHelp.dismiss();
        }

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(14), dp(16), dp(8));

        TextView title = text(getString(R.string.subscription_help_title), 16, INK);
        title.setTypeface(null, Typeface.BOLD);
        content.addView(title);
        TextView steps = text(getString(R.string.subscription_help_steps), 14, MUTED);
        steps.setLineSpacing(dp(4), 1);
        content.addView(steps, margins(8, 6));

        Button close = new Button(this, null, android.R.attr.borderlessButtonStyle);
        close.setText(R.string.subscription_help_close);
        var buttonLayout = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        buttonLayout.gravity = Gravity.END;
        content.addView(close, buttonLayout);

        GradientDrawable surface = new GradientDrawable();
        surface.setColor(Color.WHITE);
        surface.setCornerRadius(dp(14));
        surface.setStroke(dp(1), Color.rgb(218, 229, 239));

        PopupWindow popup = new PopupWindow(content, Math.min(anchor.getWidth(), dp(320)),
                ViewGroup.LayoutParams.WRAP_CONTENT, true);
        popup.setBackgroundDrawable(surface);
        popup.setElevation(dp(9));
        popup.setOutsideTouchable(true);
        popup.setInputMethodMode(PopupWindow.INPUT_METHOD_NOT_NEEDED);
        popup.setOnDismissListener(() -> subscriptionHelp = null);
        close.setOnClickListener(view -> popup.dismiss());
        subscriptionHelp = popup;
        popup.showAsDropDown(anchor, 0, dp(4), Gravity.START);
    }

    private void networkChanged() {
        if (!started) {
            return;
        }
        boolean hasNetwork = RefreshWorker.availableNetwork(this, QuotaStore.vpnOnly(this)) != null;
        if (hasNetwork && !hadNetwork && QuotaStore.configured(this)) {
            requestRefresh();
        }
        hadNetwork = hasNetwork;
        updateHome();
    }

    private void save() {
        String newName = name.getText().toString().strip();
        String newAddress = address.getText().toString().strip();
        if (newAddress.isEmpty() && !QuotaStore.configured(this)) {
            address.setError("请粘贴 HTTPS 订阅链接");
            return;
        }
        try {
            if (!newAddress.isEmpty()) {
                SubscriptionClient.validatedUrl(newAddress);
            }
        } catch (java.io.IOException invalid) {
            address.setError("请输入有效的 HTTPS 订阅链接");
            return;
        }
        try {
            QuotaStore.save(this, newName, newAddress, vpnOnly.isChecked());
        } catch (Exception failure) {
            address.setError("链接保存失败，请重新输入并重试");
            return;
        }
        address.setText("");
        var keyboard = getSystemService(android.view.inputmethod.InputMethodManager.class);
        keyboard.hideSoftInputFromWindow(address.getWindowToken(), 0);
        hadNetwork = RefreshWorker.availableNetwork(this, vpnOnly.isChecked()) != null;
        QuotaWidget.updateAll(this);
        RefreshScheduler.reconcile(this);
        showHome();
        requestRefresh();
    }

    private void requestRefresh() {
        stopObserving();
        lastResult = null;
        restoredWork = false;
        pending = RefreshScheduler.refresh(this);
        updateHome();
        observePending();
    }

    private void observePending() {
        if (started && pending != null && observation == null) {
            observation = WorkManager.getInstance(this).getWorkInfoByIdLiveData(pending);
            observation.observeForever(resultObserver);
        }
    }

    private void stopObserving() {
        if (observation != null) {
            observation.removeObserver(resultObserver);
            observation = null;
        }
    }

    private void workChanged(WorkInfo work) {
        if (work == null && restoredWork) {
            // A request saved with an old Activity may already have been pruned.
            pending = null;
            stopObserving();
            updateHome();
        } else if (work != null && work.getId().equals(pending) && work.getState().isFinished()) {
            lastResult = work.getState();
            pending = null;
            stopObserving();
            updateHome();
        }
    }

    private void updateHome() {
        if (editing || status == null) {
            return;
        }
        Snapshot snapshot = QuotaStore.read(this);
        subscription.setText(QuotaStore.name(this));
        String volume = snapshot == null ? "—" : QuotaWidget.formatGiB(snapshot.used) +
                " / " + QuotaWidget.formatGiB(snapshot.total) + " GiB";
        double ratio = snapshot == null ? 0 : (double) snapshot.used / snapshot.total;
        percentage.setText(snapshot == null ? "—" : String.format(Locale.US, "%.1f%%", ratio * 100));
        capacity.setText(volume);
        progress.setProgress((int) Math.round(1000 * Math.min(1, ratio)));
        if (snapshot == null) {
            expiry.setText("—");
            reset.setText("—");
        } else {
            expiry.setText(snapshot.expires > 0 ? formatDate(snapshot.expires - 1, EXPIRY) : "未提供");
            reset.setText(snapshot.reset > 0 ? formatDate(snapshot.reset, STAMP) : "未提供");
        }
        lastSuccess.setText(snapshot == null ? "尚无成功读数" :
                "上次成功 " + formatDate(snapshot.fetched, STAMP));
        refresh.setEnabled(pending == null);
        refresh.setAlpha(pending == null ? 1f : 0.65f);
        boolean vpnRequired = QuotaStore.vpnOnly(this);
        String message;
        if (RefreshWorker.availableNetwork(this, vpnRequired) == null) {
            message = vpnRequired ? "链接已保存，连接 VPN 后可刷新" : "链接已保存，联网后可刷新";
        } else if (pending != null) {
            message = "正在读取订阅…";
        } else {
            String outcome = QuotaStore.status(this);
            if (QuotaStore.NO_QUOTA.equals(outcome)) {
                message = "已连上订阅，服务商未提供用量";
            } else if (QuotaStore.FAILED.equals(outcome) || lastResult == WorkInfo.State.FAILED) {
                message = snapshot == null ? "读取失败，请检查链接或网络后重试" : "刷新失败，显示上次成功的读数";
            } else if (snapshot != null && snapshot.reset > 0 && Instant.now().getEpochSecond() >= snapshot.reset) {
                message = "已到流量重置时间，待同步";
            } else if (lastResult == WorkInfo.State.SUCCEEDED && outcome.isEmpty() && snapshot != null) {
                message = "读取成功 · 已用 " + volume;
            } else {
                message = snapshot == null ? "链接已保存，可刷新获取用量" : "";
            }
        }
        status.setText(message);
        status.setVisibility(message.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private String formatDate(long epoch, DateTimeFormatter formatter) {
        return formatter.format(Instant.ofEpochSecond(epoch).atZone(ZoneId.systemDefault()));
    }

    private Button action(String label, boolean primary) {
        Button button = new Button(this);
        button.setText(label);
        button.setAllCaps(false);
        button.setTextSize(16);
        button.setMinHeight(dp(48));
        button.setTextColor(primary ? Color.WHITE : BLUE);
        GradientDrawable shape = new GradientDrawable();
        shape.setCornerRadius(dp(12));
        shape.setColor(primary ? BLUE : Color.WHITE);
        if (!primary) {
            shape.setStroke(dp(1), Color.rgb(200, 216, 226));
        }
        int ripple = primary ? 0x32ffffff : 0x1f075c80;
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(ripple), shape, null));
        return button;
    }

    private TextView text(String value, int size, int color) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        return view;
    }

    private LinearLayout.LayoutParams margins(int top, int bottom) {
        var layout = new LinearLayout.LayoutParams(-1, -2);
        layout.setMargins(0, dp(top), 0, dp(bottom));
        return layout;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
