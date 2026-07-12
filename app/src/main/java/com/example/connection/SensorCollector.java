package com.example.connection;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;

import org.json.JSONException;
import org.json.JSONObject;

public class SensorCollector implements SensorEventListener {

    private final SensorManager sensorManager;

    private volatile Float lightLux;

    private volatile Float accelX;
    private volatile Float accelY;
    private volatile Float accelZ;

    private volatile Float gyroX;
    private volatile Float gyroY;
    private volatile Float gyroZ;

    private volatile Float magX;
    private volatile Float magY;
    private volatile Float magZ;

    private volatile Float pressure;

    private volatile Float ambientTemperature;

    private volatile Float relativeHumidity;

    private volatile Float proximity;

    public SensorCollector(Context context) {
        sensorManager =
                (SensorManager) context.getSystemService(Context.SENSOR_SERVICE);
    }

    public void start() {

        register(Sensor.TYPE_LIGHT);

        register(Sensor.TYPE_ACCELEROMETER);

        register(Sensor.TYPE_GYROSCOPE);

        register(Sensor.TYPE_MAGNETIC_FIELD);

        register(Sensor.TYPE_PRESSURE);

        register(Sensor.TYPE_AMBIENT_TEMPERATURE);

        register(Sensor.TYPE_RELATIVE_HUMIDITY);

        register(Sensor.TYPE_PROXIMITY);
    }

    public void stop() {
        sensorManager.unregisterListener(this);
    }

    private void register(int sensorType) {

        Sensor sensor = sensorManager.getDefaultSensor(sensorType);

        if (sensor != null) {

            sensorManager.registerListener(
                    this,
                    sensor,
                    SensorManager.SENSOR_DELAY_FASTEST,
                    0
            );

        }
    }

    public JSONObject collect() throws JSONException {

        JSONObject json = new JSONObject();

        JsonUtils.putSafe(json, "light_lux", lightLux);

        JsonUtils.putSafe(json, "accelerometer_x", accelX);
        JsonUtils.putSafe(json, "accelerometer_y", accelY);
        JsonUtils.putSafe(json, "accelerometer_z", accelZ);

        JsonUtils.putSafe(json, "gyroscope_x", gyroX);
        JsonUtils.putSafe(json, "gyroscope_y", gyroY);
        JsonUtils.putSafe(json, "gyroscope_z", gyroZ);

        JsonUtils.putSafe(json, "magnetic_field_x", magX);
        JsonUtils.putSafe(json, "magnetic_field_y", magY);
        JsonUtils.putSafe(json, "magnetic_field_z", magZ);

        JsonUtils.putSafe(json, "pressure_hpa", pressure);

        JsonUtils.putSafe(json, "ambient_temperature_c", ambientTemperature);

        JsonUtils.putSafe(json, "relative_humidity", relativeHumidity);

        JsonUtils.putSafe(json, "proximity_cm", proximity);

        return json;
    }

    @Override
    public void onSensorChanged(SensorEvent event) {

        switch (event.sensor.getType()) {

            case Sensor.TYPE_LIGHT:
                lightLux = event.values[0];
                break;

            case Sensor.TYPE_ACCELEROMETER:
                accelX = event.values[0];
                accelY = event.values[1];
                accelZ = event.values[2];
                break;

            case Sensor.TYPE_GYROSCOPE:
                gyroX = event.values[0];
                gyroY = event.values[1];
                gyroZ = event.values[2];
                break;

            case Sensor.TYPE_MAGNETIC_FIELD:
                magX = event.values[0];
                magY = event.values[1];
                magZ = event.values[2];
                break;

            case Sensor.TYPE_PRESSURE:
                pressure = event.values[0];
                break;

            case Sensor.TYPE_AMBIENT_TEMPERATURE:
                ambientTemperature = event.values[0];
                break;

            case Sensor.TYPE_RELATIVE_HUMIDITY:
                relativeHumidity = event.values[0];
                break;

            case Sensor.TYPE_PROXIMITY:
                proximity = event.values[0];
                break;
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {

    }
}