package com.example.connection;

import android.annotation.SuppressLint;
import android.telephony.CellIdentity;
import android.telephony.CellIdentityGsm;
import android.telephony.CellIdentityLte;
import android.telephony.CellIdentityNr;
import android.telephony.CellIdentityWcdma;
import android.telephony.NetworkRegistrationInfo;
import android.telephony.ServiceState;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.List;
import java.util.Map;

/**
 * ServiceState + NetworkRegistrationInfo (rejestracja CS/PS, kody odrzucenia, roaming).
 *
 * Część istotnych pól (nrState, isUsingCarrierAggregation, emergencyOnly, registrationState
 * z DENIED itp.) nie ma publicznych getterów - są odczytywane z toString(), które Android
 * udostępnia bez uprawnień uprzywilejowanych. Nazwy pól mogą różnić się między wersjami
 * Androida, dlatego brak klucza jest normalny.
 */
public class ServiceStateCollector {

    static final String[] SERVICE_STATE_HIDDEN_KEYS = {
            "isEmergencyOnly", "nrFrequencyRange", "isUsingCarrierAggregation",
            "dataRegState", "voiceRegState", "dataRoamingType", "voiceRoamingType",
            "isDataRoamingFromRegistration", "isIwlanPreferred", "arfcnRsrpBoost"
    };

    static final String[] NRI_HIDDEN_KEYS = {
            "registrationState", "initialRegistrationState", "nrState", "emergencyEnabled",
            "isUsingCarrierAggregation", "isEndcAvailable", "isNrAvailable", "isDcNrRestricted",
            "roamingType", "rplmn", "isNonTerrestrialNetwork"
    };

    private ServiceState serviceState;

    public void update(ServiceState state) {
        this.serviceState = state;
    }

    public ServiceState getServiceState() {
        return serviceState;
    }

    /** Krótki podpis stanu - zmiana generuje zdarzenie w logu. */
    @SuppressLint("MissingPermission") // serwis nie startuje bez ACCESS_FINE_LOCATION
    public String signature() {
        if (serviceState == null) return null;
        StringBuilder sb = new StringBuilder();
        sb.append(serviceState.getState()).append('/').append(serviceState.getOperatorNumeric())
                .append('/').append(serviceState.getRoaming());
        List<NetworkRegistrationInfo> list = serviceState.getNetworkRegistrationInfoList();
        if (list != null) {
            for (NetworkRegistrationInfo nri : list) {
                Map<String, String> h = TextUtilsPure.extractFields(nri.toString(), "registrationState", "nrState");
                sb.append(';').append(nri.getDomain()).append(',').append(nri.getTransportType())
                        .append(',').append(nri.getAccessNetworkTechnology())
                        .append(',').append(h.get("registrationState"))
                        .append(',').append(nri.getRejectCause())
                        .append(',').append(h.get("nrState"));
            }
        }
        return sb.toString();
    }

    @SuppressLint("MissingPermission") // serwis nie startuje bez ACCESS_FINE_LOCATION
    public JSONObject collect() throws JSONException {
        JSONObject json = new JSONObject();
        if (serviceState == null) return json;

        JsonUtils.putSafe(json, "state", serviceState.getState());
        JsonUtils.putSafe(json, "operator_alpha_long", serviceState.getOperatorAlphaLong());
        JsonUtils.putSafe(json, "operator_alpha_short", serviceState.getOperatorAlphaShort());
        JsonUtils.putSafe(json, "operator_numeric", serviceState.getOperatorNumeric());
        JsonUtils.putSafe(json, "plmn", TextUtilsPure.normalizePlmn(serviceState.getOperatorNumeric()));
        JsonUtils.putSafe(json, "roaming", serviceState.getRoaming());
        JsonUtils.putSafe(json, "is_searching", serviceState.isSearching());
        JsonUtils.putSafe(json, "is_manual_selection", serviceState.getIsManualSelection());
        JsonUtils.putSafe(json, "channel_number", serviceState.getChannelNumber());
        JsonUtils.putSafe(json, "duplex_mode", serviceState.getDuplexMode());
        JsonUtils.putSafe(json, "cell_bandwidths_khz", serviceState.getCellBandwidths());
        JsonUtils.putSafe(json, "is_using_ntn", serviceState.isUsingNonTerrestrialNetwork());

        Map<String, String> hidden = TextUtilsPure.extractFields(serviceState.toString(), SERVICE_STATE_HIDDEN_KEYS);
        json.put("hidden", new JSONObject(hidden));

        JSONArray registrations = new JSONArray();
        List<NetworkRegistrationInfo> list = serviceState.getNetworkRegistrationInfoList();
        if (list != null) {
            for (NetworkRegistrationInfo nri : list) {
                JSONObject item = new JSONObject();
                JsonUtils.putSafe(item, "domain", nri.getDomain());
                JsonUtils.putSafe(item, "transport_type", nri.getTransportType());
                JsonUtils.putSafe(item, "access_network_technology", nri.getAccessNetworkTechnology());
                JsonUtils.putSafe(item, "reject_cause", nri.getRejectCause());
                JsonUtils.putSafe(item, "is_registered", nri.isNetworkRegistered());
                JsonUtils.putSafe(item, "is_roaming", nri.isNetworkRoaming());
                JsonUtils.putSafe(item, "is_searching", nri.isNetworkSearching());
                JsonUtils.putSafe(item, "is_ntn", nri.isNonTerrestrialNetwork());
                JsonUtils.putSafe(item, "registered_plmn", nri.getRegisteredPlmn());
                JsonUtils.putSafe(item, "available_services", nri.getAvailableServices());
                CellIdentity ci = nri.getCellIdentity();
                if (ci != null) item.put("cell_identity", dumpIdentity(ci));
                item.put("hidden", new JSONObject(TextUtilsPure.extractFields(nri.toString(), NRI_HIDDEN_KEYS)));
                registrations.put(item);
            }
        }
        json.put("network_registration_info", registrations);
        return json;
    }

    /** Pełny surowy opis (tylko do zdarzeń przy zmianie stanu - toString() bywa długi). */
    public String rawString() {
        return serviceState == null ? null : serviceState.toString();
    }

    static JSONObject dumpIdentity(CellIdentity ci) throws JSONException {
        JSONObject o = new JSONObject();
        o.put("class", ci.getClass().getSimpleName());
        JsonUtils.putSafe(o, "operator_alpha_long", CellInfoCollector.charSeq(ci.getOperatorAlphaLong()));
        if (ci instanceof CellIdentityNr) {
            CellIdentityNr n = (CellIdentityNr) ci;
            JsonUtils.putSafe(o, "plmn", TextUtilsPure.normalizePlmn(n.getMccString(), n.getMncString()));
            JsonUtils.putSafe(o, "tac", n.getTac());
            JsonUtils.putSafe(o, "nci", n.getNci());
            JsonUtils.putSafe(o, "pci", n.getPci());
            JsonUtils.putSafe(o, "nrarfcn", n.getNrarfcn());
            JsonUtils.putSafe(o, "bands", n.getBands());
        } else if (ci instanceof CellIdentityLte) {
            CellIdentityLte l = (CellIdentityLte) ci;
            JsonUtils.putSafe(o, "plmn", TextUtilsPure.normalizePlmn(l.getMccString(), l.getMncString()));
            JsonUtils.putSafe(o, "tac", l.getTac());
            JsonUtils.putSafe(o, "ci", l.getCi());
            JsonUtils.putSafe(o, "pci", l.getPci());
            JsonUtils.putSafe(o, "earfcn", l.getEarfcn());
            JsonUtils.putSafe(o, "bandwidth_khz", l.getBandwidth());
            JsonUtils.putSafe(o, "bands", l.getBands());
        } else if (ci instanceof CellIdentityWcdma) {
            CellIdentityWcdma w = (CellIdentityWcdma) ci;
            JsonUtils.putSafe(o, "plmn", TextUtilsPure.normalizePlmn(w.getMccString(), w.getMncString()));
            JsonUtils.putSafe(o, "lac", w.getLac());
            JsonUtils.putSafe(o, "cid", w.getCid());
            JsonUtils.putSafe(o, "psc", w.getPsc());
            JsonUtils.putSafe(o, "uarfcn", w.getUarfcn());
        } else if (ci instanceof CellIdentityGsm) {
            CellIdentityGsm g = (CellIdentityGsm) ci;
            JsonUtils.putSafe(o, "plmn", TextUtilsPure.normalizePlmn(g.getMccString(), g.getMncString()));
            JsonUtils.putSafe(o, "lac", g.getLac());
            JsonUtils.putSafe(o, "cid", g.getCid());
            JsonUtils.putSafe(o, "arfcn", g.getArfcn());
            JsonUtils.putSafe(o, "bsic", g.getBsic());
        }
        return o;
    }
}
