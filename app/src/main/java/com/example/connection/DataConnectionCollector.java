package com.example.connection;

import android.telephony.TelephonyDisplayInfo;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * Stan połączenia danych i "ikony" sieci z callbacków TelephonyCallback (wymagają READ_PHONE_STATE).
 * Wartość -1 oznacza, że callback jeszcze nie został wywołany (np. brak uprawnienia).
 *
 * override_network_type: 0 NONE, 1 LTE_CA, 2 LTE_ADVANCED_PRO, 3 NR_NSA, 5 NR_ADVANCED.
 * Uwaga: NR_NSA oznacza dostępność 5G NSA w komórce LTE (ikona "5G"), a nie aktywne połączenie NR.
 */
public class DataConnectionCollector {

    private int dataState = -1;
    private int dataNetworkType = -1;
    private int dataActivity = -1;
    private int callState = -1;
    private int activeDataSubId = -1;
    private Boolean userMobileDataEnabled;
    private Boolean carrierNetworkChange;
    private TelephonyDisplayInfo displayInfo;

    public void updateDataState(int state, int networkType) {
        dataState = state;
        dataNetworkType = networkType;
    }

    public void updateDataActivity(int activity) {
        dataActivity = activity;
    }

    public void updateDisplayInfo(TelephonyDisplayInfo info) {
        displayInfo = info;
    }

    public void updateCallState(int state) {
        callState = state;
    }

    public void updateActiveDataSubId(int subId) {
        activeDataSubId = subId;
    }

    public void updateUserMobileData(boolean enabled) {
        userMobileDataEnabled = enabled;
    }

    public void updateCarrierNetworkChange(boolean active) {
        carrierNetworkChange = active;
    }

    public JSONObject collect() throws JSONException {
        JSONObject json = new JSONObject();
        json.put("data_state", dataState);
        json.put("data_network_type", dataNetworkType);
        json.put("data_activity", dataActivity);
        json.put("call_state", callState);
        json.put("active_data_subscription_id", activeDataSubId);
        JsonUtils.putSafe(json, "user_mobile_data_enabled", userMobileDataEnabled);
        JsonUtils.putSafe(json, "carrier_network_change", carrierNetworkChange);
        if (displayInfo != null) {
            json.put("display_network_type", displayInfo.getNetworkType());
            json.put("override_network_type", displayInfo.getOverrideNetworkType());
            json.put("display_is_roaming", displayInfo.isRoaming());
        }
        return json;
    }
}
