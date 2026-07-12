package com.example.connection;

import android.Manifest;
import android.content.pm.PackageManager;
import android.os.Build;
import android.telephony.NetworkRegistrationInfo;
import android.telephony.ServiceState;

import androidx.core.app.ActivityCompat;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.List;

public class ServiceStateCollector {

    private volatile ServiceState serviceState;

    public void update(ServiceState state) {
        this.serviceState = state;
    }

    public JSONObject collect() throws JSONException {
        JSONObject json = new JSONObject();

        if (serviceState == null) return json;

        // Publiczne metody stanu usług
        JsonUtils.putSafe(json, "voice_reg_state", serviceState.getState());
        JsonUtils.putSafe(json, "channel_number", serviceState.getChannelNumber());
        JsonUtils.putSafe(json, "duplex_mode", serviceState.getDuplexMode());
        JsonUtils.putSafe(json, "is_manual_selection", serviceState.getIsManualSelection());
        JsonUtils.putSafe(json, "roaming", serviceState.getRoaming());

        // Rejestracja w konkretnych warstwach sieci (NetworkRegistrationInfo)
        JSONArray registrations = new JSONArray();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            List<NetworkRegistrationInfo> list = serviceState.getNetworkRegistrationInfoList();
            if (list != null) {
                for (NetworkRegistrationInfo nri : list) {
                    JSONObject item = new JSONObject();
                    JsonUtils.putSafe(item, "domain", nri.getDomain());
                    JsonUtils.putSafe(item, "transport_type", nri.getTransportType());
                    JsonUtils.putSafe(item, "access_network_technology", nri.getAccessNetworkTechnology());
                    JsonUtils.putSafe(item, "reject_cause", nri.getRejectCause());
                    JsonUtils.putSafe(item, "is_registered", nri.isRegistered());
                    JsonUtils.putSafe(item, "is_roaming", nri.isRoaming());

                    if (nri.getCellIdentity() != null) {
                        JsonUtils.putSafe(item, "cell_identity_class", nri.getCellIdentity().getClass().getSimpleName());
                    }
                    registrations.put(item);
                }
            }
        }
        json.put("network_registration_info", registrations);

        return json;
    }
}