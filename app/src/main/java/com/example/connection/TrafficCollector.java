package com.example.connection;

import android.net.TrafficStats;

import org.json.JSONException;
import org.json.JSONObject;

public class TrafficCollector {

    private long lastMobileRx = TrafficStats.getMobileRxBytes();
    private long lastMobileTx = TrafficStats.getMobileTxBytes();

    private long lastTotalRx = TrafficStats.getTotalRxBytes();
    private long lastTotalTx = TrafficStats.getTotalTxBytes();

    public JSONObject collect() throws JSONException {

        JSONObject json = new JSONObject();

        long mobileRx = TrafficStats.getMobileRxBytes();
        long mobileTx = TrafficStats.getMobileTxBytes();

        long totalRx = TrafficStats.getTotalRxBytes();
        long totalTx = TrafficStats.getTotalTxBytes();

        JsonUtils.putSafe(json, "mobile_rx_bytes", mobileRx);
        JsonUtils.putSafe(json, "mobile_tx_bytes", mobileTx);

        JsonUtils.putSafe(json, "mobile_rx_delta", mobileRx - lastMobileRx);
        JsonUtils.putSafe(json, "mobile_tx_delta", mobileTx - lastMobileTx);

        JsonUtils.putSafe(json, "total_rx_bytes", totalRx);
        JsonUtils.putSafe(json, "total_tx_bytes", totalTx);

        JsonUtils.putSafe(json, "total_rx_delta", totalRx - lastTotalRx);
        JsonUtils.putSafe(json, "total_tx_delta", totalTx - lastTotalTx);

        JsonUtils.putSafe(json,
                "uid_rx_bytes",
                TrafficStats.getUidRxBytes(android.os.Process.myUid()));

        JsonUtils.putSafe(json,
                "uid_tx_bytes",
                TrafficStats.getUidTxBytes(android.os.Process.myUid()));

        lastMobileRx = mobileRx;
        lastMobileTx = mobileTx;

        lastTotalRx = totalRx;
        lastTotalTx = totalTx;

        return json;
    }
}