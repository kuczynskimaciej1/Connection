package com.example.connection;

import android.content.Context;
import android.content.SharedPreferences;

/** Ustawienia aplikacji (etykieta telefonu, generator ruchu) w SharedPreferences. */
public final class CollectorSettings {

    private static final String PREFS = "collector_settings";

    private CollectorSettings() {}

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static String getLabel(Context c) {
        return prefs(c).getString("label", "");
    }

    public static void setLabel(Context c, String label) {
        prefs(c).edit().putString("label", label == null ? "" : label.trim()).apply();
    }

    public static String getNote(Context c) {
        return prefs(c).getString("note", "");
    }

    public static void setNote(Context c, String note) {
        prefs(c).edit().putString("note", note == null ? "" : note.trim()).apply();
    }

    public static TrafficGenerator.Config getTrafficConfig(Context c) {
        SharedPreferences p = prefs(c);
        TrafficGenerator.Config cfg = new TrafficGenerator.Config();
        cfg.latencyEnabled = p.getBoolean("tg_latency", false);
        cfg.host = p.getString("tg_host", cfg.host);
        cfg.port = p.getInt("tg_port", cfg.port);
        cfg.latencyIntervalS = p.getInt("tg_latency_interval", cfg.latencyIntervalS);
        cfg.downloadEnabled = p.getBoolean("tg_download", false);
        cfg.downloadUrl = p.getString("tg_url", cfg.downloadUrl);
        cfg.downloadIntervalS = p.getInt("tg_download_interval", cfg.downloadIntervalS);
        cfg.downloadMaxS = p.getInt("tg_download_max", cfg.downloadMaxS);
        cfg.downloadMaxBytes = p.getLong("tg_download_max_bytes", cfg.downloadMaxBytes);
        cfg.budgetBytes = p.getLong("tg_budget", cfg.budgetBytes);
        cfg.preset = p.getString("tg_preset", cfg.preset);
        return cfg;
    }

    public static void setTrafficConfig(Context c, TrafficGenerator.Config cfg) {
        prefs(c).edit()
                .putBoolean("tg_latency", cfg.latencyEnabled)
                .putString("tg_host", cfg.host)
                .putInt("tg_port", cfg.port)
                .putInt("tg_latency_interval", cfg.latencyIntervalS)
                .putBoolean("tg_download", cfg.downloadEnabled)
                .putString("tg_url", cfg.downloadUrl)
                .putInt("tg_download_interval", cfg.downloadIntervalS)
                .putInt("tg_download_max", cfg.downloadMaxS)
                .putLong("tg_download_max_bytes", cfg.downloadMaxBytes)
                .putLong("tg_budget", cfg.budgetBytes)
                .putString("tg_preset", cfg.preset)
                .apply();
    }
}
