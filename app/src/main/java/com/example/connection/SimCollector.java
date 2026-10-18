package com.example.connection;

import android.annotation.SuppressLint;
import android.content.Context;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.List;
import java.util.concurrent.Callable;

/**
 * Tożsamość karty SIM / subskrypcji i ustawienia danych (bez IMSI/ICCID - te wymagają uprawnień
 * uprzywilejowanych). Każde wywołanie jest osobno zabezpieczone - brak uprawnienia lub
 * nieobsługiwana metoda daje null zamiast przerwania całego rekordu.
 */
public class SimCollector {

    private final TelephonyManager tm;
    private final SubscriptionManager sm;

    public SimCollector(Context context, TelephonyManager tm) {
        this.tm = tm;
        this.sm = context.getSystemService(SubscriptionManager.class);
    }

    /** Dane zmienne - zapisywane w każdym rekordzie. */
    @SuppressLint("MissingPermission")
    public JSONObject collectDynamic() throws JSONException {
        JSONObject json = new JSONObject();
        put(json, "sim_state", tm::getSimState);
        put(json, "network_operator", tm::getNetworkOperator);
        put(json, "network_plmn", () -> TextUtilsPure.normalizePlmn(tm.getNetworkOperator()));
        put(json, "network_operator_name", tm::getNetworkOperatorName);
        put(json, "network_country_iso", tm::getNetworkCountryIso);
        put(json, "is_network_roaming", tm::isNetworkRoaming);
        put(json, "data_enabled", tm::isDataEnabled);
        put(json, "data_roaming_enabled", tm::isDataRoamingEnabled);
        put(json, "data_connection_allowed", tm::isDataConnectionAllowed);
        put(json, "data_network_type", tm::getDataNetworkType);
        put(json, "voice_network_type", tm::getVoiceNetworkType);
        put(json, "data_state", tm::getDataState);
        put(json, "data_activity", tm::getDataActivity);
        put(json, "call_state", tm::getCallStateForSubscription);
        put(json, "has_carrier_privileges", tm::hasCarrierPrivileges);
        return json;
    }

    /** Dane statyczne - zapisywane w nagłówku pliku sesji. */
    @SuppressLint("MissingPermission")
    public JSONObject collectStatic() throws JSONException {
        JSONObject json = new JSONObject();
        put(json, "active_modem_count", tm::getActiveModemCount);
        put(json, "subscription_id", tm::getSubscriptionId);
        put(json, "sim_operator", tm::getSimOperator);
        put(json, "sim_plmn", () -> TextUtilsPure.normalizePlmn(tm.getSimOperator()));
        put(json, "sim_operator_name", tm::getSimOperatorName);
        put(json, "sim_country_iso", tm::getSimCountryIso);
        put(json, "sim_carrier_id", tm::getSimCarrierId);
        put(json, "sim_carrier_id_name", () -> CellInfoCollector.charSeq(tm.getSimCarrierIdName()));
        put(json, "sim_specific_carrier_id", tm::getSimSpecificCarrierId);
        put(json, "sim_specific_carrier_id_name", () -> CellInfoCollector.charSeq(tm.getSimSpecificCarrierIdName()));
        put(json, "carrier_id_from_sim_mcc_mnc", tm::getCarrierIdFromSimMccMnc);
        put(json, "supported_radio_access_family", tm::getSupportedRadioAccessFamily);
        put(json, "has_carrier_privileges", tm::hasCarrierPrivileges);
        put(json, "sim_state", tm::getSimState);

        JSONArray subs = new JSONArray();
        try {
            List<SubscriptionInfo> list = sm != null ? sm.getActiveSubscriptionInfoList() : null;
            if (list != null) {
                for (SubscriptionInfo si : list) {
                    JSONObject o = new JSONObject();
                    o.put("subscription_id", si.getSubscriptionId());
                    o.put("sim_slot_index", si.getSimSlotIndex());
                    JsonUtils.putSafe(o, "display_name", CellInfoCollector.charSeq(si.getDisplayName()));
                    JsonUtils.putSafe(o, "carrier_name", CellInfoCollector.charSeq(si.getCarrierName()));
                    JsonUtils.putSafe(o, "mcc", si.getMccString());
                    JsonUtils.putSafe(o, "mnc", si.getMncString());
                    JsonUtils.putSafe(o, "plmn", TextUtilsPure.normalizePlmn(si.getMccString(), si.getMncString()));
                    JsonUtils.putSafe(o, "country_iso", si.getCountryIso());
                    JsonUtils.putSafe(o, "carrier_id", si.getCarrierId());
                    JsonUtils.putSafe(o, "is_embedded", si.isEmbedded());
                    JsonUtils.putSafe(o, "is_opportunistic", si.isOpportunistic());
                    JsonUtils.putSafe(o, "data_roaming", si.getDataRoaming());
                    JsonUtils.putSafe(o, "subscription_type", si.getSubscriptionType());
                    subs.put(o);
                }
            }
        } catch (RuntimeException e) {
            json.put("subscriptions_error", e.getClass().getSimpleName());
        }
        json.put("subscriptions", subs);
        return json;
    }

    static void put(JSONObject json, String key, Callable<Object> getter) throws JSONException {
        try {
            JsonUtils.putSafe(json, key, getter.call());
        } catch (Exception e) {
            json.put(key, JSONObject.NULL);
            JSONObject errors = json.optJSONObject("_errors");
            if (errors == null) {
                errors = new JSONObject();
                json.put("_errors", errors);
            }
            errors.put(key, e.getClass().getSimpleName());
        }
    }
}
