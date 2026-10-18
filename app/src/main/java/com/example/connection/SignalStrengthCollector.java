package com.example.connection;

import android.os.SystemClock;
import android.telephony.CellSignalStrength;
import android.telephony.CellSignalStrengthGsm;
import android.telephony.CellSignalStrengthLte;
import android.telephony.CellSignalStrengthNr;
import android.telephony.CellSignalStrengthWcdma;
import android.telephony.SignalStrength;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * SignalStrength z SignalStrengthsListener lub TelephonyManager.getSignalStrength().
 * W trybie 5G NSA to jedyne publiczne źródło pomiarów NR (SS-RSRP/RSRQ/SINR) -
 * CellInfoNr zwykle nie jest wtedy raportowane.
 * Przy wyłączonym ekranie i bez ładowania Android wyłącza niezamówione raporty siły sygnału,
 * dlatego wartość jest dodatkowo odczytywana co sekundę z TelephonyManager (bufor, bez budzenia modemu).
 */
public class SignalStrengthCollector {

    private SignalStrength last;
    private String source;

    public void update(SignalStrength s, String source) {
        if (s == null) return;
        this.last = s;
        this.source = source;
    }

    public SignalStrength getLast() {
        return last;
    }

    public JSONObject collect() throws JSONException {
        JSONObject json = new JSONObject();
        if (last == null) return json;

        json.put("source", source);
        JsonUtils.putSafe(json, "level", last.getLevel());
        long ts = last.getTimestampMillis();
        json.put("timestamp_ms_since_boot", ts);
        json.put("age_ms", SystemClock.elapsedRealtime() - ts);

        JSONArray arr = new JSONArray();
        for (CellSignalStrength css : last.getCellSignalStrengths()) {
            JSONObject o = new JSONObject();
            if (css instanceof CellSignalStrengthNr) {
                CellSignalStrengthNr s = (CellSignalStrengthNr) css;
                o.put("technology", "NR");
                JsonUtils.putSafe(o, "ss_rsrp", s.getSsRsrp());
                JsonUtils.putSafe(o, "ss_rsrq", s.getSsRsrq());
                JsonUtils.putSafe(o, "ss_sinr", s.getSsSinr());
                JsonUtils.putSafe(o, "csi_rsrp", s.getCsiRsrp());
                JsonUtils.putSafe(o, "csi_rsrq", s.getCsiRsrq());
                JsonUtils.putSafe(o, "csi_sinr", s.getCsiSinr());
                JsonUtils.putSafe(o, "csi_cqi_table_index", s.getCsiCqiTableIndex());
                JsonUtils.putSafe(o, "csi_cqi_report", s.getCsiCqiReport());
                JsonUtils.putSafe(o, "timing_advance_us", s.getTimingAdvanceMicros());
            } else if (css instanceof CellSignalStrengthLte) {
                CellSignalStrengthLte s = (CellSignalStrengthLte) css;
                o.put("technology", "LTE");
                JsonUtils.putSafe(o, "rssi", s.getRssi());
                JsonUtils.putSafe(o, "rsrp", s.getRsrp());
                JsonUtils.putSafe(o, "rsrq", s.getRsrq());
                JsonUtils.putSafe(o, "rssnr", s.getRssnr());
                JsonUtils.putSafe(o, "cqi", s.getCqi());
                JsonUtils.putSafe(o, "cqi_table_index", s.getCqiTableIndex());
                JsonUtils.putSafe(o, "timing_advance", s.getTimingAdvance());
            } else if (css instanceof CellSignalStrengthWcdma) {
                CellSignalStrengthWcdma s = (CellSignalStrengthWcdma) css;
                o.put("technology", "WCDMA");
                JsonUtils.putSafe(o, "ecno", s.getEcNo());
            } else if (css instanceof CellSignalStrengthGsm) {
                CellSignalStrengthGsm s = (CellSignalStrengthGsm) css;
                o.put("technology", "GSM");
                JsonUtils.putSafe(o, "rssi", s.getRssi());
                JsonUtils.putSafe(o, "ber", s.getBitErrorRate());
                JsonUtils.putSafe(o, "timing_advance", s.getTimingAdvance());
            } else {
                o.put("technology", "OTHER");
                o.put("class", css.getClass().getSimpleName());
            }
            JsonUtils.putSafe(o, "dbm", css.getDbm());
            JsonUtils.putSafe(o, "asu", css.getAsuLevel());
            JsonUtils.putSafe(o, "level", css.getLevel());
            arr.put(o);
        }
        json.put("cells", arr);
        return json;
    }
}
