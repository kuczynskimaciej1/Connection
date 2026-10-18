package com.example.connection;

import android.content.Context;
import android.net.wifi.WifiManager;
import android.os.PowerManager;
import android.provider.Settings;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * Stan urządzenia wpływający na pomiary:
 *  - ekran włączony/wyłączony i ładowanie decydują o częstotliwości odświeżania CellInfo
 *    (10 s przy wyłączonym ekranie, 2 s przy włączonym bez Wi-Fi lub przy ładowaniu)
 *    oraz o niezamówionych raportach siły sygnału,
 *  - Doze / oszczędzanie energii / stan termiczny mogą ograniczać modem i CPU,
 *  - Wi-Fi i tryb samolotowy zmieniają ścieżkę danych.
 */
public class DeviceStateCollector {

    private final Context context;
    private final PowerManager pm;
    private final WifiManager wifi;

    public DeviceStateCollector(Context context) {
        this.context = context.getApplicationContext();
        this.pm = context.getSystemService(PowerManager.class);
        this.wifi = context.getApplicationContext().getSystemService(WifiManager.class);
    }

    public boolean isInteractive() {
        return pm.isInteractive();
    }

    public JSONObject collect() throws JSONException {
        JSONObject json = new JSONObject();
        json.put("screen_interactive", pm.isInteractive());
        json.put("power_save_mode", pm.isPowerSaveMode());
        json.put("device_idle_mode", pm.isDeviceIdleMode());
        json.put("device_light_idle_mode", pm.isDeviceLightIdleMode());
        json.put("low_power_standby", pm.isLowPowerStandbyEnabled());
        json.put("thermal_status", pm.getCurrentThermalStatus());
        JsonUtils.putSafe(json, "thermal_headroom_10s", pm.getThermalHeadroom(10));
        json.put("airplane_mode", Settings.Global.getInt(context.getContentResolver(),
                Settings.Global.AIRPLANE_MODE_ON, 0) == 1);
        JsonUtils.putSafe(json, "wifi_enabled", wifi != null ? wifi.isWifiEnabled() : null);
        return json;
    }

    public JSONObject collectStatic() throws JSONException {
        JSONObject json = new JSONObject();
        json.put("ignoring_battery_optimizations", pm.isIgnoringBatteryOptimizations(context.getPackageName()));
        json.put("exempt_from_low_power_standby", pm.isExemptFromLowPowerStandby());
        // Ukryte ustawienie AOSP: czy przy wyłączonym ekranie modem raportuje konfigurację kanałów
        // fizycznych / stan NR (0 OFF, 1 EXTENDED, 2 ALWAYS_ON). Może być nieczytelne (null).
        Integer nrTracking = null;
        try {
            nrTracking = Settings.Global.getInt(context.getContentResolver(), "nr_nsa_tracking_screen_off_mode", -1);
            if (nrTracking == -1) nrTracking = null;
        } catch (RuntimeException ignored) {
        }
        JsonUtils.putSafe(json, "nr_nsa_tracking_screen_off_mode", nrTracking);
        return json;
    }
}
