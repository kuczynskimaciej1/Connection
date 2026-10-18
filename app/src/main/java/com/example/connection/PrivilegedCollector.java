package com.example.connection;

import android.telephony.BarringInfo;
import android.telephony.CellIdentity;
import android.telephony.PhysicalChannelConfig;
import android.telephony.PreciseDataConnectionState;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.List;

/**
 * Dane dostępne tylko z uprawnieniem READ_PRECISE_PHONE_STATE lub z uprawnieniami operatora
 * (carrier privileges). Na zwykłych kartach SIM nie działa (bez roota).
 *
 * Karta programowalna (np. sysmoISIM) może nadać aplikacji carrier privileges regułą ARA-M
 * z hashem SHA-256 certyfikatu podpisu aplikacji (pokazywany w aplikacji i w nagłówku sesji).
 * Wtedy w sieci laboratoryjnej dostępne są konfiguracje kanałów fizycznych, BarringInfo
 * i dokładne przyczyny niepowodzeń rejestracji.
 */
public class PrivilegedCollector {

    private List<PhysicalChannelConfig> channels;
    private BarringInfo barringInfo;
    private PreciseDataConnectionState preciseState;
    private boolean registered;

    public void setRegistered(boolean registered) {
        this.registered = registered;
    }

    public void update(List<PhysicalChannelConfig> channels) {
        this.channels = channels;
    }

    public void update(BarringInfo barringInfo) {
        this.barringInfo = barringInfo;
    }

    public void update(PreciseDataConnectionState state) {
        this.preciseState = state;
    }

    public JSONObject collect() throws JSONException {
        JSONObject json = new JSONObject();
        json.put("available", registered);
        if (!registered) return json;

        JSONArray array = new JSONArray();
        if (channels != null) {
            for (PhysicalChannelConfig ch : channels) {
                JSONObject item = new JSONObject();
                JsonUtils.putSafe(item, "network_type", ch.getNetworkType());
                JsonUtils.putSafe(item, "connection_status", ch.getConnectionStatus());
                JsonUtils.putSafe(item, "band", ch.getBand());
                JsonUtils.putSafe(item, "pci", ch.getPhysicalCellId());
                JsonUtils.putSafe(item, "dl_channel_number", ch.getDownlinkChannelNumber());
                JsonUtils.putSafe(item, "ul_channel_number", ch.getUplinkChannelNumber());
                JsonUtils.putSafe(item, "dl_frequency_khz", ch.getDownlinkFrequencyKhz());
                JsonUtils.putSafe(item, "ul_frequency_khz", ch.getUplinkFrequencyKhz());
                JsonUtils.putSafe(item, "dl_bandwidth_khz", ch.getCellBandwidthDownlinkKhz());
                JsonUtils.putSafe(item, "ul_bandwidth_khz", ch.getCellBandwidthUplinkKhz());
                array.put(item);
            }
        }
        json.put("physical_channels", array);

        if (barringInfo != null) json.put("barring_info", barringInfo.toString());

        if (preciseState != null) {
            JSONObject p = new JSONObject();
            JsonUtils.putSafe(p, "transport_type", preciseState.getTransportType());
            JsonUtils.putSafe(p, "network_type", preciseState.getNetworkType());
            JsonUtils.putSafe(p, "state", preciseState.getState());
            JsonUtils.putSafe(p, "last_cause_code", preciseState.getLastCauseCode());
            JsonUtils.putSafe(p, "apn", preciseState.getApnSetting() != null
                    ? preciseState.getApnSetting().getApnName() : null);
            json.put("precise_data_connection", p);
        }
        return json;
    }

    /** Dane zdarzenia RegistrationFailedListener. */
    static JSONObject registrationFailed(CellIdentity cellIdentity, String chosenPlmn, int domain,
                                         int causeCode, int additionalCauseCode) throws JSONException {
        JSONObject o = new JSONObject();
        if (cellIdentity != null) o.put("cell_identity", ServiceStateCollector.dumpIdentity(cellIdentity));
        JsonUtils.putSafe(o, "chosen_plmn", chosenPlmn);
        JsonUtils.putSafe(o, "plmn", TextUtilsPure.normalizePlmn(chosenPlmn));
        o.put("domain", domain);
        o.put("cause_code", causeCode);
        o.put("additional_cause_code", additionalCauseCode);
        return o;
    }
}
