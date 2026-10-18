package com.example.connection;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Handler;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * Czujniki agregowane w oknie między rekordami (zwykle 1 s): średnia / odchylenie / maksimum
 * modułu przyspieszenia i prędkości kątowej, min/średnia/max natężenia światła.
 * Wcześniej zapisywana była tylko ostatnia próbka z SENSOR_DELAY_FASTEST - przypadkowa
 * i kosztowna energetycznie. Teraz ~50 Hz (SENSOR_DELAY_GAME).
 */
public class SensorCollector implements SensorEventListener {

    private static final float GRAVITY = SensorManager.STANDARD_GRAVITY;

    private final SensorManager sensorManager;

    private final Stats accel = new Stats();   // |a| - g  [m/s^2]
    private final Stats gyro = new Stats();    // |omega| [rad/s]
    private final Stats light = new Stats();   // lux

    private float lastLux = Float.NaN;
    private float lastPressure = Float.NaN;
    private float lastProximity = Float.NaN;
    private float maxProximityRange = Float.NaN;

    public SensorCollector(Context context) {
        sensorManager = context.getSystemService(SensorManager.class);
    }

    public void start(Handler handler) {
        register(Sensor.TYPE_ACCELEROMETER, SensorManager.SENSOR_DELAY_GAME, handler);
        register(Sensor.TYPE_GYROSCOPE, SensorManager.SENSOR_DELAY_GAME, handler);
        register(Sensor.TYPE_LIGHT, SensorManager.SENSOR_DELAY_NORMAL, handler);
        register(Sensor.TYPE_PRESSURE, SensorManager.SENSOR_DELAY_NORMAL, handler);
        Sensor prox = sensorManager.getDefaultSensor(Sensor.TYPE_PROXIMITY);
        if (prox != null) maxProximityRange = prox.getMaximumRange();
        register(Sensor.TYPE_PROXIMITY, SensorManager.SENSOR_DELAY_NORMAL, handler);
    }

    public void stop() {
        sensorManager.unregisterListener(this);
    }

    private void register(int type, int delay, Handler handler) {
        Sensor sensor = sensorManager.getDefaultSensor(type);
        if (sensor != null) sensorManager.registerListener(this, sensor, delay, handler);
    }

    /** Zwraca statystyki okna i rozpoczyna nowe okno. Wywoływane z tego samego wątku co onSensorChanged. */
    public JSONObject collect() throws JSONException {
        JSONObject json = new JSONObject();
        json.put("accel_dyn", accel.toJson());
        json.put("gyro", gyro.toJson());
        json.put("light_lux", light.toJson());
        JsonUtils.putSafe(json, "light_lux_last", lastLux);
        JsonUtils.putSafe(json, "pressure_hpa", lastPressure);
        JsonUtils.putSafe(json, "proximity_cm", lastProximity);
        // Zbliżeniowy często jest binarny: wartość < zakresu = coś blisko (kieszeń, uchwyt)
        if (!Float.isNaN(lastProximity) && !Float.isNaN(maxProximityRange)) {
            json.put("proximity_near", lastProximity < maxProximityRange);
        }
        accel.reset();
        gyro.reset();
        light.reset();
        return json;
    }

    @Override
    public void onSensorChanged(SensorEvent e) {
        float[] v = e.values;
        switch (e.sensor.getType()) {
            case Sensor.TYPE_ACCELEROMETER:
                accel.add(Math.abs((float) Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]) - GRAVITY));
                break;
            case Sensor.TYPE_GYROSCOPE:
                gyro.add((float) Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]));
                break;
            case Sensor.TYPE_LIGHT:
                lastLux = v[0];
                light.add(v[0]);
                break;
            case Sensor.TYPE_PRESSURE:
                lastPressure = v[0];
                break;
            case Sensor.TYPE_PROXIMITY:
                lastProximity = v[0];
                break;
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
    }

    /** Statystyki strumieniowe (Welford). */
    static final class Stats {
        int n;
        double mean, m2;
        float min = Float.NaN, max = Float.NaN;

        void add(float x) {
            n++;
            double d = x - mean;
            mean += d / n;
            m2 += d * (x - mean);
            if (Float.isNaN(min) || x < min) min = x;
            if (Float.isNaN(max) || x > max) max = x;
        }

        void reset() {
            n = 0;
            mean = 0;
            m2 = 0;
            min = Float.NaN;
            max = Float.NaN;
        }

        JSONObject toJson() throws JSONException {
            JSONObject o = new JSONObject();
            o.put("n", n);
            if (n == 0) return o;
            o.put("mean", mean);
            JsonUtils.putSafe(o, "std", n > 1 ? Math.sqrt(m2 / (n - 1)) : null);
            JsonUtils.putSafe(o, "min", min);
            JsonUtils.putSafe(o, "max", max);
            return o;
        }
    }
}
