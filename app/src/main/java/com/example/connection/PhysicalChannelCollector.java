package com.example.connection;

import android.os.Build;
import android.telephony.BarringInfo;
import android.telephony.PhysicalChannelConfig;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.List;

public class PhysicalChannelCollector {

    private volatile List<PhysicalChannelConfig> channels;
    private volatile BarringInfo barringInfo;

    public void update(List<PhysicalChannelConfig> channels) {
        this.channels = channels;
    }

    public void update(BarringInfo barringInfo) {
        this.barringInfo = barringInfo;
    }

    public JSONObject collect() throws JSONException {

        JSONObject json = new JSONObject();

        JSONArray array = new JSONArray();

        if (channels != null) {

            for (PhysicalChannelConfig channel : channels) {
                JSONObject item = new JSONObject();

                JsonUtils.putSafe(item, "network_type", channel.getNetworkType());
                JsonUtils.putSafe(item, "connection_status", channel.getConnectionStatus());
                JsonUtils.putSafe(item, "band", channel.getBand());
                JsonUtils.putSafe(item, "physical_cell_id", channel.getPhysicalCellId());
                JsonUtils.putSafe(item, "downlink_frequency", channel.getDownlinkChannelNumber());
                JsonUtils.putSafe(item, "uplink_frequency", channel.getUplinkChannelNumber());
                JsonUtils.putSafe(item, "cell_bandwidth_downlink_khz", channel.getCellBandwidthDownlinkKhz());
                JsonUtils.putSafe(item, "cell_bandwidth_uplink_khz", channel.getCellBandwidthUplinkKhz());

                array.put(item);
            }
        }

        json.put("physical_channels", array);

        if (barringInfo != null) {

            JsonUtils.putSafe(json,
                    "barring_info",
                    barringInfo.toString());
        }

        return json;
    }
}