package com.example.connection;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * Stan baterii. current_*_ua: jednostka zależy od modelu mimo nazwy (Galaxy A17: µA, Galaxy S24 Ultra: mA),
 * ujemne = rozładowanie - porównywać tylko w obrębie jednego modelu.
 */
public class BatteryCollector {

    private final Context context;
    private final BatteryManager batteryManager;

    public BatteryCollector(Context context) {
        this.context = context.getApplicationContext();
        this.batteryManager = context.getSystemService(BatteryManager.class);
    }

    public JSONObject collect() throws JSONException {
        JSONObject json = new JSONObject();

        Intent status = context.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));

        JsonUtils.putSafe(json, "level_pct", batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY));
        JsonUtils.putSafe(json, "charge_counter_uah", positiveOrNull(
                batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)));
        JsonUtils.putSafe(json, "current_now_ua", batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW));
        JsonUtils.putSafe(json, "current_average_ua", batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_AVERAGE));
        JsonUtils.putSafe(json, "energy_nwh", batteryManager.getLongProperty(BatteryManager.BATTERY_PROPERTY_ENERGY_COUNTER));
        JsonUtils.putSafe(json, "is_charging", batteryManager.isCharging());

        if (status != null) {
            JsonUtils.putSafe(json, "status", status.getIntExtra(BatteryManager.EXTRA_STATUS, -1));
            JsonUtils.putSafe(json, "health", status.getIntExtra(BatteryManager.EXTRA_HEALTH, -1));
            JsonUtils.putSafe(json, "plugged", status.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1));
            JsonUtils.putSafe(json, "voltage_mv", status.getIntExtra(BatteryManager.EXTRA_VOLTAGE, Integer.MAX_VALUE));
            int temp = status.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Integer.MAX_VALUE);
            JsonUtils.putSafe(json, "temperature_c", temp != Integer.MAX_VALUE ? temp / 10.0 : null);
        }
        return json;
    }

    private static Integer positiveOrNull(int v) {
        return (v <= 0 || v == Integer.MIN_VALUE) ? null : v;
    }
}
