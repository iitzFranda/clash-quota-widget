package com.fangda.bwhwidget;

import android.app.Activity;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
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
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

public final class MainActivity extends Activity {
    private static final int INK = Color.rgb(18, 39, 65);
    private static final int MUTED = Color.rgb(67, 91, 114);
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("MM.dd HH:mm");

    private EditText name;
    private EditText address;
    private TextView status;
    private Switch vpnOnly;
    private PopupWindow subscriptionHelp;
    private SharedPreferences store;
    private boolean hadNetwork;

    private final SharedPreferences.OnSharedPreferenceChangeListener storeListener =
            (preferences, key) -> updateStatus();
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
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setFocusableInTouchMode(true);
        form.setBackgroundColor(Color.rgb(247, 250, 254));
        form.setOnApplyWindowInsetsListener((view, insets) -> {
            var bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            var keyboard = insets.getInsets(WindowInsets.Type.ime());
            view.setPadding(dp(24) + bars.left, dp(22) + bars.top,
                    dp(24) + bars.right, dp(24) + Math.max(bars.bottom, keyboard.bottom));
            return insets;
        });

        TextView title = text(getString(R.string.app_name), 24, INK);
        title.setTypeface(null, Typeface.BOLD);
        form.addView(title);
        form.addView(text("在桌面查看 Clash 订阅的已用流量", 14, MUTED), margins(5, 26));
        TextView nameLabel = text("订阅名称", 14, INK);
        form.addView(nameLabel);
        name = new EditText(this);
        name.setId(View.generateViewId());
        nameLabel.setLabelFor(name.getId());
        name.setSingleLine();
        name.setFilters(new InputFilter[]{new InputFilter.LengthFilter(48)});
        name.setHint(QuotaStore.DEFAULT_NAME);
        if (QuotaStore.configured(this)) {
            name.setText(QuotaStore.name(this));
        }
        form.addView(name, margins(0, 15));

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
        var helpSize = new LinearLayout.LayoutParams(dp(44), dp(44));
        helpSize.setMarginStart(dp(2));
        addressHeading.addView(help, helpSize);
        form.addView(addressHeading);
        address = new EditText(this);
        address.setId(View.generateViewId());
        addressLabel.setLabelFor(address.getId());
        address.setSingleLine();
        address.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD |
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        address.setSaveEnabled(false);
        address.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        address.setFilters(new InputFilter[]{new InputFilter.LengthFilter(4096)});
        form.addView(address, margins(0, 8));

        vpnOnly = new Switch(this);
        vpnOnly.setText("仅通过 VPN 刷新");
        vpnOnly.setChecked(QuotaStore.vpnOnly(this));
        form.addView(vpnOnly, margins(4, 0));
        form.addView(text("关闭后可使用手机当前网络。", 12, MUTED), margins(3, 9));

        Button save = new Button(this);
        save.setText("保存并测试刷新");
        save.setOnClickListener(view -> save());
        form.addView(save, margins(8, 10));

        status = text("", 14, MUTED);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        form.addView(status, margins(0, 16));
        AppWidgetManager widgets = AppWidgetManager.getInstance(this);
        if (widgets.isRequestPinAppWidgetSupported()) {
            Button pin = new Button(this);
            pin.setText("添加桌面小组件");
            pin.setOnClickListener(view -> widgets.requestPinAppWidget(
                    new ComponentName(this, QuotaWidget.class), null, null));
            form.addView(pin, margins(0, 0));
        }

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.addView(form);
        setContentView(scroll);
        form.requestFocus();
        store = getSharedPreferences("quota", Context.MODE_PRIVATE);
        updateStatus();
    }

    @Override
    protected void onStart() {
        super.onStart();
        store.registerOnSharedPreferenceChangeListener(storeListener);
        hadNetwork = RefreshWorker.availableNetwork(this, QuotaStore.vpnOnly(this)) != null;
        getSystemService(ConnectivityManager.class).registerDefaultNetworkCallback(networkCallback);
        updateStatus();
    }

    @Override
    protected void onStop() {
        if (subscriptionHelp != null) {
            subscriptionHelp.dismiss();
        }
        getSystemService(ConnectivityManager.class).unregisterNetworkCallback(networkCallback);
        store.unregisterOnSharedPreferenceChangeListener(storeListener);
        super.onStop();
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
        boolean hasNetwork = RefreshWorker.availableNetwork(this, QuotaStore.vpnOnly(this)) != null;
        if (hasNetwork && !hadNetwork && QuotaStore.configured(this)) {
            RefreshScheduler.refresh(this);
        }
        hadNetwork = hasNetwork;
        updateStatus();
    }

    private void save() {
        String newName = name.getText().toString().strip();
        String newAddress = address.getText().toString().strip();
        if (newAddress.isEmpty() && !QuotaStore.configured(this)) {
            address.setError("请粘贴以 https:// 开头的订阅链接");
            return;
        }
        try {
            QuotaStore.save(this, newName, newAddress, vpnOnly.isChecked());
            address.setText("");
            hadNetwork = RefreshWorker.availableNetwork(this, vpnOnly.isChecked()) != null;
        } catch (Exception invalid) {
            address.setError("无法保存，请检查订阅链接是否以 https:// 开头");
            return;
        }
        updateStatus();
        QuotaWidget.updateAll(this);
        RefreshScheduler.reconcile(this);
        RefreshScheduler.refresh(this);
    }

    private void updateStatus() {
        boolean configured = QuotaStore.configured(this);
        address.setHint(configured ? "已保存，留空继续使用" : "粘贴私有订阅地址");
        if (!configured) {
            status.setText("填写后即可测试刷新");
            return;
        }
        Snapshot snapshot = QuotaStore.read(this);
        String message;
        boolean vpnRequired = QuotaStore.vpnOnly(this);
        if (RefreshWorker.availableNetwork(this, vpnRequired) == null) {
            message = vpnRequired ? QuotaStore.WAITING : QuotaStore.OFFLINE;
        } else if (snapshot != null && snapshot.reset > 0 &&
                Instant.now().getEpochSecond() >= snapshot.reset) {
            message = "流量已到重置时间，待同步";
        } else {
            message = QuotaStore.status(this);
        }
        if (snapshot != null) {
            String updated = "上次更新 " + STAMP.format(
                    Instant.ofEpochSecond(snapshot.fetched).atZone(ZoneId.systemDefault()));
            message = message.isEmpty() ? updated : message + " · " + updated;
        } else if (message.isEmpty()) {
            message = "已保存，等待刷新结果";
        }
        status.setText(message);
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
