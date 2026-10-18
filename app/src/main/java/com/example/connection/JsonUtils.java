package com.example.connection;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.lang.reflect.Array;
import java.util.Collection;

public final class JsonUtils {

    private JsonUtils() {}

    public static void putSafe(JSONObject json, String key, Object value) throws JSONException {

        if (value == null) {
            json.put(key, JSONObject.NULL);
            return;
        }

        if (value instanceof Integer) {
            int v = (Integer) value;
            if (v == Integer.MAX_VALUE) {
                json.put(key, JSONObject.NULL);
            } else {
                json.put(key, v);
            }
            return;
        }

        if (value instanceof Long) {
            long v = (Long) value;
            // MAX_VALUE = CellInfo.UNAVAILABLE_LONG, MIN_VALUE = brak wsparcia (np. BATTERY_PROPERTY_ENERGY_COUNTER)
            if (v == Long.MAX_VALUE || v == Long.MIN_VALUE) {
                json.put(key, JSONObject.NULL);
            } else {
                json.put(key, v);
            }
            return;
        }

        if (value instanceof Float) {
            float v = (Float) value;

            if (Float.isNaN(v) || Float.isInfinite(v)) {
                json.put(key, JSONObject.NULL);
            } else {
                json.put(key, v);
            }
            return;
        }

        if (value instanceof Double) {

            double v = (Double) value;

            if (Double.isNaN(v) || Double.isInfinite(v)) {
                json.put(key, JSONObject.NULL);
            } else {
                json.put(key, v);
            }
            return;
        }

        if (value instanceof Boolean) {
            json.put(key, value);
            return;
        }

        if (value instanceof String) {

            String s = (String) value;

            if (s.isEmpty()) {
                json.put(key, JSONObject.NULL);
            } else {
                json.put(key, s);
            }

            return;
        }

        if (value instanceof Enum<?>) {
            json.put(key, ((Enum<?>) value).name());
            return;
        }

        if (value instanceof JSONObject) {
            json.put(key, value);
            return;
        }

        if (value instanceof JSONArray) {
            json.put(key, value);
            return;
        }

        if (value instanceof Collection<?>) {

            JSONArray array = new JSONArray();

            for (Object o : (Collection<?>) value) {
                array.put(convertValue(o));
            }

            json.put(key, array);

            return;
        }

        if (value.getClass().isArray()) {

            JSONArray array = new JSONArray();

            int len = Array.getLength(value);

            for (int i = 0; i < len; i++) {
                array.put(convertValue(Array.get(value, i)));
            }

            json.put(key, array);

            return;
        }

        json.put(key, value.toString());
    }

    private static Object convertValue(Object value) {

        if (value == null)
            return JSONObject.NULL;

        if (value instanceof Integer && ((Integer) value) == Integer.MAX_VALUE)
            return JSONObject.NULL;

        if (value instanceof Long && (((Long) value) == Long.MAX_VALUE || ((Long) value) == Long.MIN_VALUE))
            return JSONObject.NULL;

        if (value instanceof Float) {

            float f = (Float) value;

            if (Float.isInfinite(f) || Float.isNaN(f))
                return JSONObject.NULL;

            return f;
        }

        if (value instanceof Double) {

            double d = (Double) value;

            if (Double.isInfinite(d) || Double.isNaN(d))
                return JSONObject.NULL;

            return d;
        }

        if (value instanceof Enum<?>)
            return ((Enum<?>) value).name();

        return value;
    }
}