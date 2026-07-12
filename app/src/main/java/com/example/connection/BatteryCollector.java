package com.example.connection;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;

import org.json.JSONException;
import org.json.JSONObject;

public class BatteryCollector {

    private final Context context;
    private final BatteryManager batteryManager;

    public BatteryCollector(Context context) {
        this.context = context.getApplicationContext();
        this.batteryManager = (BatteryManager) context.getSystemService(Context.BATTERY_SERVICE);
    }

    public JSONObject collect() throws JSONException {

        JSONObject json = new JSONObject();

        Intent batteryStatus = context.registerReceiver(
                null,
                new IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        );

        if (batteryStatus == null)
            return json;

        JsonUtils.putSafe(json, "battery_level",
                batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY));

        JsonUtils.putSafe(json, "battery_charge_counter_uah",
                batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER));

        JsonUtils.putSafe(json, "battery_current_now_ua",
                batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW));

        JsonUtils.putSafe(json, "battery_current_average_ua",
                batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_AVERAGE));

        JsonUtils.putSafe(json, "battery_energy_nwh",
                batteryManager.getLongProperty(BatteryManager.BATTERY_PROPERTY_ENERGY_COUNTER));

        JsonUtils.putSafe(json, "battery_status",
                batteryStatus.getIntExtra(BatteryManager.EXTRA_STATUS, -1));

        JsonUtils.putSafe(json, "battery_health",
                batteryStatus.getIntExtra(BatteryManager.EXTRA_HEALTH, -1));

        JsonUtils.putSafe(json, "battery_plugged",
                batteryStatus.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1));

        JsonUtils.putSafe(json, "battery_present",
                batteryStatus.getBooleanExtra(BatteryManager.EXTRA_PRESENT, false));

        JsonUtils.putSafe(json, "battery_voltage_mv",
                batteryStatus.getIntExtra(BatteryManager.EXTRA_VOLTAGE, Integer.MAX_VALUE));

        int temp = batteryStatus.getIntExtra(
                BatteryManager.EXTRA_TEMPERATURE,
                Integer.MAX_VALUE
        );

        if (temp != Integer.MAX_VALUE) {
            JsonUtils.putSafe(json, "battery_temperature_c", temp / 10.0f);
        } else {
            JsonUtils.putSafe(json, "battery_temperature_c", null);
        }

        JsonUtils.putSafe(json, "battery_technology",
                batteryStatus.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY));

        JsonUtils.putSafe(json, "battery_scale",
                batteryStatus.getIntExtra(BatteryManager.EXTRA_SCALE, Integer.MAX_VALUE));

        JsonUtils.putSafe(json, "battery_icon_small",
                batteryStatus.getIntExtra(BatteryManager.EXTRA_ICON_SMALL, Integer.MAX_VALUE));

        return json;
    }
}