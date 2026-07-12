package com.example.connection;

import org.json.JSONException;
import org.json.JSONObject;

public class TelemetrySnapshot {

    public final DeviceCollector deviceCollector;
    public final BatteryCollector batteryCollector;
    public final LocationCollector locationCollector;
    public final SensorCollector sensorCollector;
    public final ConnectivityCollector connectivityCollector;
    public final ServiceStateCollector serviceStateCollector;
    public final CellInfoCollector cellInfoCollector;
    public final PhysicalChannelCollector physicalChannelCollector;
    public final DataConnectionCollector dataConnectionCollector;
    public final RegistrationFailedCollector registrationFailedCollector;
    public final TrafficCollector trafficCollector;

    public TelemetrySnapshot(
            DeviceCollector deviceCollector,
            BatteryCollector batteryCollector,
            LocationCollector locationCollector,
            SensorCollector sensorCollector,
            ConnectivityCollector connectivityCollector,
            ServiceStateCollector serviceStateCollector,
            CellInfoCollector cellInfoCollector,
            PhysicalChannelCollector physicalChannelCollector,
            DataConnectionCollector dataConnectionCollector,
            RegistrationFailedCollector registrationFailedCollector,
            TrafficCollector trafficCollector) {

        this.deviceCollector = deviceCollector;
        this.batteryCollector = batteryCollector;
        this.locationCollector = locationCollector;
        this.sensorCollector = sensorCollector;
        this.connectivityCollector = connectivityCollector;
        this.serviceStateCollector = serviceStateCollector;
        this.cellInfoCollector = cellInfoCollector;
        this.physicalChannelCollector = physicalChannelCollector;
        this.dataConnectionCollector = dataConnectionCollector;
        this.registrationFailedCollector = registrationFailedCollector;
        this.trafficCollector = trafficCollector;
    }

    public JSONObject collect() throws JSONException {

        JSONObject root = new JSONObject();

        root.put("device", deviceCollector.collect());
        root.put("battery", batteryCollector.collect());
        root.put("location", locationCollector.collect());
        root.put("sensors", sensorCollector.collect());
        root.put("connectivity", connectivityCollector.collect());
        root.put("service_state", serviceStateCollector.collect());
        root.put("cells", cellInfoCollector.collect());
        root.put("physical_channels", physicalChannelCollector.collect());
        root.put("data_connection", dataConnectionCollector.collect());
        root.put("registration_failed", registrationFailedCollector.collect());
        root.put("traffic", trafficCollector.collect());

        return root;
    }
}