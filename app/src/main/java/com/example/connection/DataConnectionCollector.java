package com.example.connection;

import android.telephony.PreciseDataConnectionState;
import android.telephony.TelephonyDisplayInfo;

import org.json.JSONException;
import org.json.JSONObject;

public class DataConnectionCollector {

    private volatile int dataState = -1;
    private volatile int dataNetworkType = -1;

    private volatile int dataActivity = -1;

    private volatile TelephonyDisplayInfo displayInfo;

    private volatile PreciseDataConnectionState preciseState;

    public void updateDataState(int state, int networkType) {
        dataState = state;
        dataNetworkType = networkType;
    }

    public void updateDisplayInfo(TelephonyDisplayInfo info) {
        displayInfo = info;
    }

    public void updatePreciseState(PreciseDataConnectionState state) {
        preciseState = state;
    }

    public void updateDataActivity(int activity) {
        dataActivity = activity;
    }

    public JSONObject collect() throws JSONException {

        JSONObject json = new JSONObject();

        JsonUtils.putSafe(json,
                "data_state",
                dataState);

        JsonUtils.putSafe(json,
                "data_network_type",
                dataNetworkType);

        JsonUtils.putSafe(json,
                "data_activity",
                dataActivity);

        if (displayInfo != null) {

            JsonUtils.putSafe(json,
                    "display_network_type",
                    displayInfo.getNetworkType());

            JsonUtils.putSafe(json,
                    "override_network_type",
                    displayInfo.getOverrideNetworkType());
        }

        if (preciseState != null) {

            JsonUtils.putSafe(json,
                    "precise_transport_type",
                    preciseState.getTransportType());

            JsonUtils.putSafe(json,
                    "precise_network_type",
                    preciseState.getNetworkType());

            JsonUtils.putSafe(json,
                    "precise_state",
                    preciseState.getState());

            JsonUtils.putSafe(json,
                    "fail_cause",
                    preciseState.getLastCauseCode());

            JsonUtils.putSafe(json,
                    "apn_setting",
                    preciseState.getApnSetting());

            JsonUtils.putSafe(json,
                    "link_properties",
                    preciseState.getLinkProperties());
        }

        return json;
    }
}