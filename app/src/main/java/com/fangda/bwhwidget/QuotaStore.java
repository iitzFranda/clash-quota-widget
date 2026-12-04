package com.fangda.bwhwidget;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

final class QuotaStore {
    static final String WAITING = "等待 VPN";
    static final String OFFLINE = "等待网络";
    static final String NO_QUOTA = "订阅未提供用量响应头";
    static final String DEFAULT_NAME = "Clash 订阅";
    static final String FAILED = "更新失败，保留上次读数";
    private static final String KEY_ALIAS = "bwh-widget-address-v1";

    record Config(String revision, URL url, boolean vpnOnly) {}

    private QuotaStore() {}

    static synchronized void save(Context context, String name, String address, boolean vpnOnly)
            throws Exception {
        SharedPreferences store = prefs(context);
        Config current = config(context);
        URL validated = address.isEmpty() && current != null
                ? current.url() : SubscriptionClient.validatedUrl(address);
        boolean addressChanged = current == null ||
                !current.url().toExternalForm().equals(validated.toExternalForm());
        SharedPreferences.Editor edit = store.edit()
                .putString("name", name.isBlank() ? DEFAULT_NAME : name)
                .putBoolean("vpn_only", vpnOnly);
        if (addressChanged) {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, secretKey());
            edit.putString("address", encode(cipher.getIV()) + ":" +
                    encode(cipher.doFinal(validated.toExternalForm().getBytes(StandardCharsets.UTF_8))));
            clearSnapshot(edit);
        }
        if (addressChanged || current.vpnOnly() != vpnOnly) {
            edit.putString("revision", UUID.randomUUID().toString()).remove("status");
        }
        if (!edit.commit()) {
            throw new IllegalStateException("Could not persist configuration");
        }
    }

    static synchronized Config config(Context context) throws Exception {
        SharedPreferences store = prefs(context);
        String sealed = store.getString("address", "");
        if (sealed.isEmpty()) {
            return null;
        }
        String[] parts = sealed.split(":", 2);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, secretKey(),
                new GCMParameterSpec(128, Base64.decode(parts[0], Base64.NO_WRAP)));
        String clear = new String(cipher.doFinal(Base64.decode(parts[1], Base64.NO_WRAP)),
                StandardCharsets.UTF_8);
        return new Config(store.getString("revision", ""), SubscriptionClient.validatedUrl(clear),
                store.getBoolean("vpn_only", true));
    }

    static synchronized boolean configured(Context context) {
        return prefs(context).contains("address");
    }

    static synchronized String name(Context context) {
        return prefs(context).getString("name", DEFAULT_NAME);
    }

    static synchronized boolean vpnOnly(Context context) {
        return prefs(context).getBoolean("vpn_only", true);
    }

    static synchronized String status(Context context) {
        return prefs(context).getString("status", "");
    }

    static synchronized Snapshot read(Context context) {
        SharedPreferences store = prefs(context);
        long total = store.getLong("total", 0);
        return total > 0 ? new Snapshot(store.getLong("used", 0), total,
                store.getLong("expires", 0), store.getLong("reset", 0),
                store.getLong("cycle_start", 0), store.getLong("fetched", 0)) : null;
    }

    static synchronized void finish(Context context, String revision, Snapshot result, String status) {
        SharedPreferences store = prefs(context);
        if (!revision.equals(store.getString("revision", ""))) {
            return;
        }
        SharedPreferences.Editor edit = store.edit().putString("status", status);
        if (result != null) {
            edit.putLong("used", result.used).putLong("total", result.total)
                    .putLong("expires", result.expires).putLong("reset", result.reset)
                    .putLong("cycle_start", result.cycleStart).putLong("fetched", result.fetched);
        }
        edit.apply();
    }

    static synchronized String revision(Context context) {
        return prefs(context).getString("revision", "");
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("quota", Context.MODE_PRIVATE);
    }

    private static void clearSnapshot(SharedPreferences.Editor edit) {
        edit.remove("used").remove("total").remove("expires").remove("reset")
                .remove("cycle_start").remove("fetched").remove("status");
    }

    private static SecretKey secretKey() throws Exception {
        KeyStore keys = KeyStore.getInstance("AndroidKeyStore");
        keys.load(null);
        if (keys.containsAlias(KEY_ALIAS)) {
            return (SecretKey) keys.getKey(KEY_ALIAS, null);
        }
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,
                "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build());
        return generator.generateKey();
    }

    private static String encode(byte[] bytes) {
        return Base64.encodeToString(bytes, Base64.NO_WRAP);
    }
}
