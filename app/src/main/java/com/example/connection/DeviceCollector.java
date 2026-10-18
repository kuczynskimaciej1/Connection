package com.example.connection;

import android.os.Build;

import org.json.JSONException;
import org.json.JSONObject;

/** Statyczne informacje o urządzeniu - zapisywane raz, w nagłówku pliku sesji. */
public class DeviceCollector {

    public JSONObject collect() throws JSONException {

        JSONObject json = new JSONObject();

        JsonUtils.putSafe(json, "manufacturer", Build.MANUFACTURER);
        JsonUtils.putSafe(json, "brand", Build.BRAND);
        JsonUtils.putSafe(json, "model", Build.MODEL);
        JsonUtils.putSafe(json, "device", Build.DEVICE);
        JsonUtils.putSafe(json, "product", Build.PRODUCT);
        JsonUtils.putSafe(json, "board", Build.BOARD);
        JsonUtils.putSafe(json, "hardware", Build.HARDWARE);
        JsonUtils.putSafe(json, "host", Build.HOST);
        JsonUtils.putSafe(json, "id", Build.ID);
        JsonUtils.putSafe(json, "display", Build.DISPLAY);
        JsonUtils.putSafe(json, "fingerprint", Build.FINGERPRINT);
        JsonUtils.putSafe(json, "bootloader", Build.BOOTLOADER);
        JsonUtils.putSafe(json, "radio", Build.getRadioVersion());
        JsonUtils.putSafe(json, "soc_manufacturer", Build.SOC_MANUFACTURER);
        JsonUtils.putSafe(json, "soc_model", Build.SOC_MODEL);

        JsonUtils.putSafe(json, "sdk_int", Build.VERSION.SDK_INT);
        JsonUtils.putSafe(json, "release", Build.VERSION.RELEASE);
        JsonUtils.putSafe(json, "codename", Build.VERSION.CODENAME);
        JsonUtils.putSafe(json, "incremental", Build.VERSION.INCREMENTAL);

        JsonUtils.putSafe(json, "base_os", Build.VERSION.BASE_OS);
        JsonUtils.putSafe(json, "security_patch", Build.VERSION.SECURITY_PATCH);

        JsonUtils.putSafe(json, "supported_abis", Build.SUPPORTED_ABIS);
        JsonUtils.putSafe(json, "supported_32bit_abis", Build.SUPPORTED_32_BIT_ABIS);
        JsonUtils.putSafe(json, "supported_64bit_abis", Build.SUPPORTED_64_BIT_ABIS);

        JsonUtils.putSafe(json, "type", Build.TYPE);
        JsonUtils.putSafe(json, "tags", Build.TAGS);
        JsonUtils.putSafe(json, "user", Build.USER);
        JsonUtils.putSafe(json, "time", Build.TIME);

        return json;
    }
}