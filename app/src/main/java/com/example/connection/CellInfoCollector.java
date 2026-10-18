package com.example.connection;

import android.os.SystemClock;
import android.telephony.CellIdentity;
import android.telephony.CellIdentityGsm;
import android.telephony.CellIdentityLte;
import android.telephony.CellIdentityNr;
import android.telephony.CellIdentityWcdma;
import android.telephony.CellInfo;
import android.telephony.CellInfoGsm;
import android.telephony.CellInfoLte;
import android.telephony.CellInfoNr;
import android.telephony.CellInfoWcdma;
import android.telephony.CellSignalStrengthGsm;
import android.telephony.CellSignalStrengthLte;
import android.telephony.CellSignalStrengthNr;
import android.telephony.CellSignalStrengthWcdma;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.List;

/**
 * Lista komórek z TelephonyManager.requestCellInfoUpdate() / CellInfoListener.
 *
 * Uwaga: Android buforuje CellInfo - przy wyłączonym ekranie modem odpytywany jest najwyżej
 * co 10 s (2 s przy włączonym ekranie bez Wi-Fi lub podczas ładowania). Pole cell_age_ms
 * mówi, jak stary jest pomiar w chwili zapisu.
 *
 * Komórki sąsiednie (niezarejestrowane) w modemach Samsung/Exynos mają rssnr/cqi/ta/ci/tac = 0
 * zamiast UNAVAILABLE - te zera są tu zamieniane na null (pomiar nie istnieje).
 */
public class CellInfoCollector {

    private List<CellInfo> lastCells;
    private long lastUpdateElapsedMs = -1;
    private int updateCount = 0;
    private int newMeasurementCount = 0;
    private long lastServingTimestamp = -1;

    public void update(List<CellInfo> cells) {
        lastCells = cells;
        lastUpdateElapsedMs = SystemClock.elapsedRealtime();
        updateCount++;
        // Callback przychodzi co sekundę, ale zwykle z buforowaną listą - nowy pomiar to nowy znacznik czasu
        long ts = servingTimestampMs();
        if (ts < 0) {
            for (CellInfo c : cells) ts = Math.max(ts, c.getTimestampMillis());
        }
        if (ts != lastServingTimestamp) {
            newMeasurementCount++;
            lastServingTimestamp = ts;
        }
    }

    /** Liczba faktycznie nowych pomiarów (zmiana znacznika czasu modemu). */
    public int getNewMeasurementCount() {
        return newMeasurementCount;
    }

    public List<CellInfo> getLastCells() {
        return lastCells;
    }

    /** Ile razy przyszła lista (callback lub odpytanie, także z bufora) - do diagnostyki. */
    public int getUpdateCount() {
        return updateCount;
    }

    public long getLastUpdateElapsedMs() {
        return lastUpdateElapsedMs;
    }

    /** Najstarszy znacznik czasu komórki zarejestrowanej (ms od startu systemu) lub -1. */
    public long servingTimestampMs() {
        if (lastCells == null) return -1;
        for (CellInfo c : lastCells) if (c.isRegistered()) return c.getTimestampMillis();
        return -1;
    }

    /**
     * Klucz tożsamości komórek obsługujących (technologia, PLMN, TAC, CI/NCI, PCI, kanał).
     * Zmiana klucza = przełączenie komórki (handover / reselekcja) albo zmiana sieci.
     */
    public String servingKey() {
        if (lastCells == null) return null;
        StringBuilder sb = new StringBuilder();
        for (CellInfo c : lastCells) {
            if (!c.isRegistered()) continue;
            if (sb.length() > 0) sb.append('|');
            sb.append(identityKey(c));
        }
        return sb.length() == 0 ? null : sb.toString();
    }

    public JSONArray collect() throws JSONException {
        JSONArray array = new JSONArray();
        if (lastCells == null) return array;

        long nowElapsed = SystemClock.elapsedRealtime();

        for (CellInfo cell : lastCells) {
            JSONObject json = new JSONObject();
            boolean serving = cell.isRegistered();

            json.put("registered", serving);
            JsonUtils.putSafe(json, "connection_status", cell.getCellConnectionStatus());
            json.put("timestamp_ms_since_boot", cell.getTimestampMillis());
            json.put("cell_age_ms", nowElapsed - cell.getTimestampMillis());

            if (cell instanceof CellInfoNr) {
                json.put("technology", "NR");
                CellInfoNr nr = (CellInfoNr) cell;
                dumpNrIdentity(json, (CellIdentityNr) nr.getCellIdentity(), serving);
                dumpNrSignal(json, (CellSignalStrengthNr) nr.getCellSignalStrength(), serving);
            } else if (cell instanceof CellInfoLte) {
                json.put("technology", "LTE");
                CellInfoLte lte = (CellInfoLte) cell;
                dumpLteIdentity(json, lte.getCellIdentity(), serving);
                dumpLteSignal(json, lte.getCellSignalStrength(), serving);
            } else if (cell instanceof CellInfoWcdma) {
                json.put("technology", "WCDMA");
                CellInfoWcdma w = (CellInfoWcdma) cell;
                dumpWcdmaIdentity(json, w.getCellIdentity(), serving);
                dumpWcdmaSignal(json, w.getCellSignalStrength());
            } else if (cell instanceof CellInfoGsm) {
                json.put("technology", "GSM");
                CellInfoGsm gsm = (CellInfoGsm) cell;
                dumpGsmIdentity(json, gsm.getCellIdentity(), serving);
                dumpGsmSignal(json, gsm.getCellSignalStrength(), serving);
            } else {
                json.put("technology", "OTHER");
                json.put("class", cell.getClass().getSimpleName());
            }

            array.put(json);
        }
        return array;
    }

    // --- Tożsamość -------------------------------------------------------------------------

    static String identityKey(CellInfo c) {
        CellIdentity id = c.getCellIdentity();
        if (id instanceof CellIdentityNr) {
            CellIdentityNr n = (CellIdentityNr) id;
            return "NR:" + TextUtilsPure.normalizePlmn(n.getMccString(), n.getMncString()) + ":" + n.getTac()
                    + ":" + n.getNci() + ":" + n.getPci() + ":" + n.getNrarfcn();
        }
        if (id instanceof CellIdentityLte) {
            CellIdentityLte l = (CellIdentityLte) id;
            return "LTE:" + TextUtilsPure.normalizePlmn(l.getMccString(), l.getMncString()) + ":" + l.getTac()
                    + ":" + l.getCi() + ":" + l.getPci() + ":" + l.getEarfcn();
        }
        if (id instanceof CellIdentityWcdma) {
            CellIdentityWcdma w = (CellIdentityWcdma) id;
            return "WCDMA:" + TextUtilsPure.normalizePlmn(w.getMccString(), w.getMncString()) + ":" + w.getLac()
                    + ":" + w.getCid() + ":" + w.getPsc() + ":" + w.getUarfcn();
        }
        if (id instanceof CellIdentityGsm) {
            CellIdentityGsm g = (CellIdentityGsm) id;
            return "GSM:" + TextUtilsPure.normalizePlmn(g.getMccString(), g.getMncString()) + ":" + g.getLac()
                    + ":" + g.getCid() + ":" + g.getArfcn() + ":" + g.getBsic();
        }
        return id == null ? "?" : id.getClass().getSimpleName();
    }

    private static void putPlmn(JSONObject json, String mcc, String mnc) throws JSONException {
        JsonUtils.putSafe(json, "mcc", mcc);
        JsonUtils.putSafe(json, "mnc", mnc);
        JsonUtils.putSafe(json, "plmn", TextUtilsPure.normalizePlmn(mcc, mnc));
    }

    /** Zero w polu identyfikatora komórki sąsiedniej oznacza "brak danych". */
    private static Integer neighbourId(int value, boolean serving) {
        if (!serving && value == 0) return null;
        return value;
    }

    private static Integer neighbourMeas(int value, boolean serving) {
        if (!serving && value == 0) return null;
        return value;
    }

    private void dumpNrIdentity(JSONObject json, CellIdentityNr id, boolean serving) throws JSONException {
        JsonUtils.putSafe(json, "pci", id.getPci());
        JsonUtils.putSafe(json, "tac", neighbourId(id.getTac(), serving));
        long nci = id.getNci();
        JsonUtils.putSafe(json, "nci", (!serving && nci == 0) ? null : nci);
        JsonUtils.putSafe(json, "nrarfcn", id.getNrarfcn());
        JsonUtils.putSafe(json, "bands", id.getBands());
        putPlmn(json, id.getMccString(), id.getMncString());
        JsonUtils.putSafe(json, "additional_plmns", id.getAdditionalPlmns());
        JsonUtils.putSafe(json, "operator_alpha_long", charSeq(id.getOperatorAlphaLong()));
    }

    private void dumpNrSignal(JSONObject json, CellSignalStrengthNr s, boolean serving) throws JSONException {
        JsonUtils.putSafe(json, "dbm", s.getDbm());
        JsonUtils.putSafe(json, "asu", s.getAsuLevel());
        JsonUtils.putSafe(json, "level", s.getLevel());
        JsonUtils.putSafe(json, "ss_rsrp", s.getSsRsrp());
        JsonUtils.putSafe(json, "ss_rsrq", s.getSsRsrq());
        JsonUtils.putSafe(json, "ss_sinr", s.getSsSinr());
        JsonUtils.putSafe(json, "csi_rsrp", s.getCsiRsrp());
        JsonUtils.putSafe(json, "csi_rsrq", s.getCsiRsrq());
        JsonUtils.putSafe(json, "csi_sinr", s.getCsiSinr());
        JsonUtils.putSafe(json, "csi_cqi_table_index", s.getCsiCqiTableIndex());
        JsonUtils.putSafe(json, "csi_cqi_report", s.getCsiCqiReport());
        JsonUtils.putSafe(json, "timing_advance_us", neighbourMeas(s.getTimingAdvanceMicros(), serving));
    }

    private void dumpLteIdentity(JSONObject json, CellIdentityLte id, boolean serving) throws JSONException {
        JsonUtils.putSafe(json, "ci", neighbourId(id.getCi(), serving));
        JsonUtils.putSafe(json, "pci", id.getPci());
        JsonUtils.putSafe(json, "tac", neighbourId(id.getTac(), serving));
        JsonUtils.putSafe(json, "earfcn", id.getEarfcn());
        JsonUtils.putSafe(json, "bandwidth_khz", id.getBandwidth());
        JsonUtils.putSafe(json, "bands", id.getBands());
        putPlmn(json, id.getMccString(), id.getMncString());
        JsonUtils.putSafe(json, "additional_plmns", id.getAdditionalPlmns());
        JsonUtils.putSafe(json, "operator_alpha_long", charSeq(id.getOperatorAlphaLong()));
    }

    private void dumpLteSignal(JSONObject json, CellSignalStrengthLte s, boolean serving) throws JSONException {
        JsonUtils.putSafe(json, "dbm", s.getDbm());
        JsonUtils.putSafe(json, "asu", s.getAsuLevel());
        JsonUtils.putSafe(json, "level", s.getLevel());
        JsonUtils.putSafe(json, "rssi", s.getRssi());
        JsonUtils.putSafe(json, "rsrp", s.getRsrp());
        JsonUtils.putSafe(json, "rsrq", s.getRsrq());
        JsonUtils.putSafe(json, "rssnr", neighbourMeas(s.getRssnr(), serving));
        JsonUtils.putSafe(json, "cqi", neighbourMeas(s.getCqi(), serving));
        JsonUtils.putSafe(json, "cqi_table_index", neighbourMeas(s.getCqiTableIndex(), serving));
        JsonUtils.putSafe(json, "timing_advance", neighbourMeas(s.getTimingAdvance(), serving));
    }

    private void dumpWcdmaIdentity(JSONObject json, CellIdentityWcdma id, boolean serving) throws JSONException {
        JsonUtils.putSafe(json, "cid", neighbourId(id.getCid(), serving));
        JsonUtils.putSafe(json, "lac", neighbourId(id.getLac(), serving));
        JsonUtils.putSafe(json, "psc", id.getPsc());
        JsonUtils.putSafe(json, "uarfcn", id.getUarfcn());
        putPlmn(json, id.getMccString(), id.getMncString());
        JsonUtils.putSafe(json, "operator_alpha_long", charSeq(id.getOperatorAlphaLong()));
    }

    private void dumpWcdmaSignal(JSONObject json, CellSignalStrengthWcdma s) throws JSONException {
        JsonUtils.putSafe(json, "dbm", s.getDbm());
        JsonUtils.putSafe(json, "asu", s.getAsuLevel());
        JsonUtils.putSafe(json, "level", s.getLevel());
        JsonUtils.putSafe(json, "ecno", s.getEcNo());
    }

    private void dumpGsmIdentity(JSONObject json, CellIdentityGsm id, boolean serving) throws JSONException {
        JsonUtils.putSafe(json, "cid", neighbourId(id.getCid(), serving));
        JsonUtils.putSafe(json, "lac", neighbourId(id.getLac(), serving));
        JsonUtils.putSafe(json, "arfcn", id.getArfcn());
        JsonUtils.putSafe(json, "bsic", id.getBsic());
        putPlmn(json, id.getMccString(), id.getMncString());
        JsonUtils.putSafe(json, "operator_alpha_long", charSeq(id.getOperatorAlphaLong()));
    }

    private void dumpGsmSignal(JSONObject json, CellSignalStrengthGsm s, boolean serving) throws JSONException {
        JsonUtils.putSafe(json, "dbm", s.getDbm());
        JsonUtils.putSafe(json, "asu", s.getAsuLevel());
        JsonUtils.putSafe(json, "level", s.getLevel());
        JsonUtils.putSafe(json, "rssi", s.getRssi());
        JsonUtils.putSafe(json, "ber", s.getBitErrorRate());
        JsonUtils.putSafe(json, "timing_advance", neighbourMeas(s.getTimingAdvance(), serving));
    }

    static String charSeq(CharSequence cs) {
        return cs == null ? null : cs.toString();
    }
}
