package com.example.connection;

import android.net.TrafficStats;
import android.os.Process;
import android.os.SystemClock;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * Liczniki ruchu. Delty liczone są względem poprzedniego rekordu, z faktycznym odstępem czasu
 * (interval_ms), więc przepływność = delta / interval niezależnie od dryfu harmonogramu.
 * TrafficStats.UNSUPPORTED (-1) i ujemne delty (reset licznika) zapisywane są jako null.
 */
public class TrafficCollector {

    private long lastElapsed = -1;
    private long lastMobileRx, lastMobileTx, lastTotalRx, lastTotalTx, lastUidRx, lastUidTx;

    public JSONObject collect() throws JSONException {
        long now = SystemClock.elapsedRealtime();
        long mobileRx = TrafficStats.getMobileRxBytes();
        long mobileTx = TrafficStats.getMobileTxBytes();
        long totalRx = TrafficStats.getTotalRxBytes();
        long totalTx = TrafficStats.getTotalTxBytes();
        int uid = Process.myUid();
        long uidRx = TrafficStats.getUidRxBytes(uid);
        long uidTx = TrafficStats.getUidTxBytes(uid);

        JSONObject json = new JSONObject();
        JsonUtils.putSafe(json, "mobile_rx_bytes", valid(mobileRx));
        JsonUtils.putSafe(json, "mobile_tx_bytes", valid(mobileTx));
        JsonUtils.putSafe(json, "total_rx_bytes", valid(totalRx));
        JsonUtils.putSafe(json, "total_tx_bytes", valid(totalTx));
        JsonUtils.putSafe(json, "app_rx_bytes", valid(uidRx));
        JsonUtils.putSafe(json, "app_tx_bytes", valid(uidTx));

        if (lastElapsed >= 0) {
            json.put("interval_ms", now - lastElapsed);
            JsonUtils.putSafe(json, "mobile_rx_delta", delta(mobileRx, lastMobileRx));
            JsonUtils.putSafe(json, "mobile_tx_delta", delta(mobileTx, lastMobileTx));
            JsonUtils.putSafe(json, "total_rx_delta", delta(totalRx, lastTotalRx));
            JsonUtils.putSafe(json, "total_tx_delta", delta(totalTx, lastTotalTx));
            JsonUtils.putSafe(json, "app_rx_delta", delta(uidRx, lastUidRx));
            JsonUtils.putSafe(json, "app_tx_delta", delta(uidTx, lastUidTx));
        }

        lastElapsed = now;
        lastMobileRx = mobileRx;
        lastMobileTx = mobileTx;
        lastTotalRx = totalRx;
        lastTotalTx = totalTx;
        lastUidRx = uidRx;
        lastUidTx = uidTx;
        return json;
    }

    private static Long valid(long v) {
        return v == TrafficStats.UNSUPPORTED ? null : v;
    }

    private static Long delta(long now, long before) {
        if (now == TrafficStats.UNSUPPORTED || before == TrafficStats.UNSUPPORTED) return null;
        long d = now - before;
        return d < 0 ? null : d;
    }
}
