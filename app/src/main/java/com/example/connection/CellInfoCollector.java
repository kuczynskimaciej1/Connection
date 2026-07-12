package com.example.connection;

import android.os.Build;
import android.telephony.BarringInfo;
import android.telephony.CellIdentity;
import android.telephony.CellIdentityCdma;
import android.telephony.CellIdentityGsm;
import android.telephony.CellIdentityLte;
import android.telephony.CellIdentityNr;
import android.telephony.CellIdentityTdscdma;
import android.telephony.CellIdentityWcdma;
import android.telephony.CellInfo;
import android.telephony.CellInfoCdma;
import android.telephony.CellInfoGsm;
import android.telephony.CellInfoLte;
import android.telephony.CellInfoNr;
import android.telephony.CellInfoTdscdma;
import android.telephony.CellInfoWcdma;
import android.telephony.CellSignalStrengthCdma;
import android.telephony.CellSignalStrengthGsm;
import android.telephony.CellSignalStrengthLte;
import android.telephony.CellSignalStrengthNr;
import android.telephony.CellSignalStrengthTdscdma;
import android.telephony.CellSignalStrengthWcdma;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.List;

public class CellInfoCollector {

    private volatile List<CellInfo> lastCells;

    public void update(List<CellInfo> cells) {
        lastCells = cells;
    }

    public JSONArray collect() throws JSONException {

        JSONArray array = new JSONArray();

        if (lastCells == null)
            return array;

        for (CellInfo cell : lastCells) {

            JSONObject json = new JSONObject();

            JsonUtils.putSafe(json, "registered", cell.isRegistered());

            JsonUtils.putSafe(json,
                    "connection_status",
                    cell.getCellConnectionStatus());

            JsonUtils.putSafe(json,
                    "timestamp_ns",
                    cell.getTimestampMillis());

            if (cell instanceof CellInfoNr) {

                json.put("technology", "NR");

                CellInfoNr nr = (CellInfoNr) cell;

                dumpNrIdentity(json, (CellIdentityNr) nr.getCellIdentity());

                dumpNrSignal(json,
                        (CellSignalStrengthNr) nr.getCellSignalStrength());

            } else if (cell instanceof CellInfoLte) {

                json.put("technology", "LTE");

                CellInfoLte lte = (CellInfoLte) cell;

                dumpLteIdentity(json, lte.getCellIdentity());

                dumpLteSignal(json, lte.getCellSignalStrength());

            } else if (cell instanceof CellInfoWcdma) {

                json.put("technology", "WCDMA");

                CellInfoWcdma w = (CellInfoWcdma) cell;

                dumpWcdmaIdentity(json, w.getCellIdentity());

                dumpWcdmaSignal(json, w.getCellSignalStrength());

            } else if (cell instanceof CellInfoGsm) {

                json.put("technology", "GSM");

                CellInfoGsm gsm = (CellInfoGsm) cell;

                dumpGsmIdentity(json, gsm.getCellIdentity());

                dumpGsmSignal(json, gsm.getCellSignalStrength());

            } else if (cell instanceof CellInfoTdscdma) {

                json.put("technology", "TDSCDMA");

                CellInfoTdscdma td = (CellInfoTdscdma) cell;

                dumpTdscdmaIdentity(json, td.getCellIdentity());

                dumpTdscdmaSignal(json, td.getCellSignalStrength());

            } else if (cell instanceof CellInfoCdma) {

                json.put("technology", "CDMA");

                CellInfoCdma cdma = (CellInfoCdma) cell;

                dumpCdmaIdentity(json, cdma.getCellIdentity());

                dumpCdmaSignal(json, cdma.getCellSignalStrength());

            }

            array.put(json);
        }

        return array;
    }

    private void dumpNrIdentity(JSONObject json,
                                CellIdentityNr id) throws JSONException {

        JsonUtils.putSafe(json, "pci", id.getPci());
        JsonUtils.putSafe(json, "tac", id.getTac());
        JsonUtils.putSafe(json, "nci", id.getNci());
        JsonUtils.putSafe(json, "nrarfcn", id.getNrarfcn());
        JsonUtils.putSafe(json, "bands", id.getBands());
        JsonUtils.putSafe(json, "mcc", id.getMccString());
        JsonUtils.putSafe(json, "mnc", id.getMncString());

        JsonUtils.putSafe(json,
                "additional_plmns",
                id.getAdditionalPlmns());
    }

    private void dumpNrSignal(JSONObject json,
                              CellSignalStrengthNr s) throws JSONException {

        JsonUtils.putSafe(json, "dbm", s.getDbm());
        JsonUtils.putSafe(json, "asu", s.getAsuLevel());
        JsonUtils.putSafe(json, "level", s.getLevel());

        JsonUtils.putSafe(json, "ss_rsrp", s.getSsRsrp());
        JsonUtils.putSafe(json, "ss_rsrq", s.getSsRsrq());
        JsonUtils.putSafe(json, "ss_sinr", s.getSsSinr());

        JsonUtils.putSafe(json, "csi_rsrp", s.getCsiRsrp());
        JsonUtils.putSafe(json, "csi_rsrq", s.getCsiRsrq());
        JsonUtils.putSafe(json, "csi_sinr", s.getCsiSinr());
    }

    private void dumpLteIdentity(JSONObject json,
                                 CellIdentityLte id) throws JSONException {

        JsonUtils.putSafe(json, "ci", id.getCi());
        JsonUtils.putSafe(json, "pci", id.getPci());
        JsonUtils.putSafe(json, "tac", id.getTac());
        JsonUtils.putSafe(json, "earfcn", id.getEarfcn());
        JsonUtils.putSafe(json, "bandwidth", id.getBandwidth());
        JsonUtils.putSafe(json, "bands", id.getBands());
        JsonUtils.putSafe(json, "mcc", id.getMccString());
        JsonUtils.putSafe(json, "mnc", id.getMncString());

        JsonUtils.putSafe(json,
                "additional_plmns",
                id.getAdditionalPlmns());
    }

    private void dumpLteSignal(JSONObject json,
                               CellSignalStrengthLte s) throws JSONException {

        JsonUtils.putSafe(json, "dbm", s.getDbm());
        JsonUtils.putSafe(json, "asu", s.getAsuLevel());
        JsonUtils.putSafe(json, "level", s.getLevel());

        JsonUtils.putSafe(json, "rssi", s.getRssi());
        JsonUtils.putSafe(json, "rsrp", s.getRsrp());
        JsonUtils.putSafe(json, "rsrq", s.getRsrq());
        JsonUtils.putSafe(json, "rssnr", s.getRssnr());
        JsonUtils.putSafe(json, "cqi", s.getCqi());
        JsonUtils.putSafe(json, "timing_advance", s.getTimingAdvance());
    }

    private void dumpWcdmaIdentity(JSONObject json,
                                   CellIdentityWcdma id) throws JSONException {

        JsonUtils.putSafe(json, "cid", id.getCid());
        JsonUtils.putSafe(json, "lac", id.getLac());
        JsonUtils.putSafe(json, "psc", id.getPsc());
        JsonUtils.putSafe(json, "uarfcn", id.getUarfcn());
        JsonUtils.putSafe(json, "mcc", id.getMccString());
        JsonUtils.putSafe(json, "mnc", id.getMncString());
    }

    private void dumpWcdmaSignal(JSONObject json,
                                 CellSignalStrengthWcdma s) throws JSONException {

        JsonUtils.putSafe(json, "dbm", s.getDbm());
        JsonUtils.putSafe(json, "asu", s.getAsuLevel());
        JsonUtils.putSafe(json, "level", s.getLevel());

        JsonUtils.putSafe(json, "ecno", s.getEcNo());
    }

    private void dumpGsmIdentity(JSONObject json,
                                 CellIdentityGsm id) throws JSONException {

        JsonUtils.putSafe(json, "cid", id.getCid());
        JsonUtils.putSafe(json, "lac", id.getLac());
        JsonUtils.putSafe(json, "arfcn", id.getArfcn());
        JsonUtils.putSafe(json, "bsic", id.getBsic());
        JsonUtils.putSafe(json, "mcc", id.getMccString());
        JsonUtils.putSafe(json, "mnc", id.getMncString());
    }

    private void dumpGsmSignal(JSONObject json,
                               CellSignalStrengthGsm s) throws JSONException {

        JsonUtils.putSafe(json, "dbm", s.getDbm());
        JsonUtils.putSafe(json, "asu", s.getAsuLevel());
        JsonUtils.putSafe(json, "level", s.getLevel());
        JsonUtils.putSafe(json, "ber", s.getBitErrorRate());
        JsonUtils.putSafe(json, "timing_advance", s.getTimingAdvance());
    }

    private void dumpTdscdmaIdentity(JSONObject json,
                                     CellIdentityTdscdma id) throws JSONException {

        JsonUtils.putSafe(json, "cid", id.getCid());
        JsonUtils.putSafe(json, "lac", id.getLac());
        JsonUtils.putSafe(json, "cpid", id.getCpid());
        JsonUtils.putSafe(json, "uarfcn", id.getUarfcn());
    }

    private void dumpTdscdmaSignal(JSONObject json,
                                   CellSignalStrengthTdscdma s) throws JSONException {

        JsonUtils.putSafe(json, "dbm", s.getDbm());
        JsonUtils.putSafe(json, "asu", s.getAsuLevel());
        JsonUtils.putSafe(json, "level", s.getLevel());
        JsonUtils.putSafe(json, "rscp", s.getRscp());
    }

    private void dumpCdmaIdentity(JSONObject json,
                                  CellIdentityCdma id) throws JSONException {

        JsonUtils.putSafe(json, "network_id", id.getNetworkId());
        JsonUtils.putSafe(json, "system_id", id.getSystemId());
        JsonUtils.putSafe(json, "basestation_id", id.getBasestationId());
        JsonUtils.putSafe(json, "longitude", id.getLongitude());
        JsonUtils.putSafe(json, "latitude", id.getLatitude());
    }

    private void dumpCdmaSignal(JSONObject json,
                                CellSignalStrengthCdma s) throws JSONException {

        JsonUtils.putSafe(json, "dbm", s.getDbm());
        JsonUtils.putSafe(json, "asu", s.getAsuLevel());
        JsonUtils.putSafe(json, "level", s.getLevel());
        JsonUtils.putSafe(json, "cdma_dbm", s.getCdmaDbm());
        JsonUtils.putSafe(json, "cdma_ecio", s.getCdmaEcio());
        JsonUtils.putSafe(json, "evdo_dbm", s.getEvdoDbm());
        JsonUtils.putSafe(json, "evdo_ecio", s.getEvdoEcio());
        JsonUtils.putSafe(json, "evdo_snr", s.getEvdoSnr());
    }
}