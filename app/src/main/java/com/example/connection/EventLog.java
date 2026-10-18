package com.example.connection;

import android.os.SystemClock;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Zdarzenia (zmiany stanu) między kolejnymi rekordami heartbeat.
 * Każde zdarzenie ma własny znacznik czasu, więc zmiany krótsze niż 1 s nie giną.
 * Wszystkie metody wywoływane są z wątku roboczego serwisu.
 */
public class EventLog {

    private static final int MAX_EVENTS_PER_RECORD = 200;

    private final List<JSONObject> pending = new ArrayList<>();
    private int dropped = 0;

    public void add(String type, JSONObject data) {
        try {
            JSONObject e = new JSONObject();
            e.put("type", type);
            e.put("wall_ms", System.currentTimeMillis());
            e.put("elapsed_ms", SystemClock.elapsedRealtime());
            if (data != null) e.put("data", data);
            if (pending.size() >= MAX_EVENTS_PER_RECORD) {
                dropped++;
                return;
            }
            pending.add(e);
        } catch (JSONException ignored) {
        }
    }

    /** Zwraca zdarzenia od ostatniego wywołania i czyści bufor. */
    public JSONArray drain() {
        JSONArray arr = new JSONArray();
        for (JSONObject e : pending) arr.put(e);
        if (dropped > 0) {
            try {
                JSONObject e = new JSONObject();
                e.put("type", "events_dropped");
                e.put("count", dropped);
                arr.put(e);
            } catch (JSONException ignored) {
            }
        }
        pending.clear();
        dropped = 0;
        return arr;
    }
}
