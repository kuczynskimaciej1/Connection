package com.example.connection;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.GnssStatus;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import androidx.core.app.ActivityCompat;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * Lokalizacja z osobnymi kanałami GPS / fused / network (dotychczas wszystkie nadpisywały
 * jedną zmienną, przez co gorsza poprawka sieciowa zastępowała GPS).
 * Każda poprawka ma wiek w chwili zapisu (age_ms).
 *
 * Dodatkowo:
 *  - status GNSS (satelity widoczne/użyte, średnie C/N0) - wskaźnik jakości lokalizacji,
 *  - przesunięcie zegara systemowego względem czasu GNSS z ostatniej poprawki GPS,
 *    potrzebne do synchronizacji danych z wielu telefonów (różnice rzędu 1-2 s).
 */
public class LocationCollector {

    private static final String[] PROVIDERS = {
            LocationManager.GPS_PROVIDER, LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER
    };

    private final Context context;
    private final LocationManager lm;

    private Location gps, fused, network;
    private Long gnssClockOffsetMs;
    private long gnssClockOffsetElapsedMs = -1;

    private int satVisible = 0, satUsed = 0;
    private float cn0MeanUsed = Float.NaN, cn0MaxUsed = Float.NaN;
    private final int[] usedPerConstellation = new int[8];
    private long gnssStatusElapsedMs = -1;
    private Integer ttffMs;

    private final LocationListener listener = this::onLocation;

    private final GnssStatus.Callback gnssCallback = new GnssStatus.Callback() {
        @Override
        public void onSatelliteStatusChanged(GnssStatus status) {
            int visible = status.getSatelliteCount();
            int used = 0;
            float sum = 0, max = Float.NaN;
            java.util.Arrays.fill(usedPerConstellation, 0);
            for (int i = 0; i < visible; i++) {
                if (!status.usedInFix(i)) continue;
                used++;
                float cn0 = status.getCn0DbHz(i);
                sum += cn0;
                if (Float.isNaN(max) || cn0 > max) max = cn0;
                int c = status.getConstellationType(i);
                if (c >= 0 && c < usedPerConstellation.length) usedPerConstellation[c]++;
            }
            satVisible = visible;
            satUsed = used;
            cn0MeanUsed = used > 0 ? sum / used : Float.NaN;
            cn0MaxUsed = max;
            gnssStatusElapsedMs = SystemClock.elapsedRealtime();
        }

        @Override
        public void onFirstFix(int ttff) {
            ttffMs = ttff;
        }
    };

    public LocationCollector(Context context) {
        this.context = context.getApplicationContext();
        this.lm = context.getSystemService(LocationManager.class);
    }

    @SuppressLint("MissingPermission")
    public void start(Looper looper) {
        if (ActivityCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) return;

        for (String p : PROVIDERS) {
            try {
                if (lm.isProviderEnabled(p)) lm.requestLocationUpdates(p, 1000L, 0f, listener, looper);
            } catch (RuntimeException ignored) {
                // dostawca niedostępny na urządzeniu
            }
        }
        // Celowo bez getLastKnownLocation: stara poprawka z innego miejsca psuła początek sesji.
        lm.registerGnssStatusCallback(gnssCallback, new Handler(looper));
    }

    public void stop() {
        lm.removeUpdates(listener);
        lm.unregisterGnssStatusCallback(gnssCallback);
    }

    private void onLocation(Location loc) {
        String p = loc.getProvider();
        if (LocationManager.GPS_PROVIDER.equals(p)) {
            gps = loc;
            // Czas GNSS poprawki vs. zegar systemowy w chwili poprawki
            long ageMs = (SystemClock.elapsedRealtimeNanos() - loc.getElapsedRealtimeNanos()) / 1_000_000L;
            long systemAtFix = System.currentTimeMillis() - ageMs;
            gnssClockOffsetMs = loc.getTime() - systemAtFix;
            gnssClockOffsetElapsedMs = SystemClock.elapsedRealtime();
        } else if (LocationManager.FUSED_PROVIDER.equals(p)) {
            fused = loc;
        } else if (LocationManager.NETWORK_PROVIDER.equals(p)) {
            network = loc;
        }
    }

    /** Najlepsza bieżąca pozycja do podglądu w UI (GPS jeśli świeży, w przeciwnym razie fused). */
    public Location best() {
        long now = SystemClock.elapsedRealtimeNanos();
        if (gps != null && now - gps.getElapsedRealtimeNanos() < 5_000_000_000L) return gps;
        return fused != null ? fused : gps;
    }

    public JSONObject collect() throws JSONException {
        JSONObject json = new JSONObject();
        long nowNs = SystemClock.elapsedRealtimeNanos();
        json.put("gps", dump(gps, nowNs));
        json.put("fused", dump(fused, nowNs));
        json.put("network", dump(network, nowNs));

        JSONObject g = new JSONObject();
        g.put("satellites_visible", satVisible);
        g.put("satellites_used", satUsed);
        JsonUtils.putSafe(g, "cn0_mean_used_dbhz", cn0MeanUsed);
        JsonUtils.putSafe(g, "cn0_max_used_dbhz", cn0MaxUsed);
        JSONObject per = new JSONObject();
        per.put("gps", usedPerConstellation[GnssStatus.CONSTELLATION_GPS]);
        per.put("glonass", usedPerConstellation[GnssStatus.CONSTELLATION_GLONASS]);
        per.put("galileo", usedPerConstellation[GnssStatus.CONSTELLATION_GALILEO]);
        per.put("beidou", usedPerConstellation[GnssStatus.CONSTELLATION_BEIDOU]);
        per.put("qzss", usedPerConstellation[GnssStatus.CONSTELLATION_QZSS]);
        per.put("sbas", usedPerConstellation[GnssStatus.CONSTELLATION_SBAS]);
        g.put("used_per_constellation", per);
        g.put("status_age_ms", gnssStatusElapsedMs < 0 ? JSONObject.NULL
                : SystemClock.elapsedRealtime() - gnssStatusElapsedMs);
        JsonUtils.putSafe(g, "ttff_ms", ttffMs);
        json.put("gnss_status", g);

        JsonUtils.putSafe(json, "gnss_clock_offset_ms", gnssClockOffsetMs);
        json.put("gnss_clock_offset_age_ms", gnssClockOffsetElapsedMs < 0 ? JSONObject.NULL
                : SystemClock.elapsedRealtime() - gnssClockOffsetElapsedMs);
        return json;
    }

    private static JSONObject dump(Location l, long nowNs) throws JSONException {
        JSONObject json = new JSONObject();
        if (l == null) return json;
        json.put("age_ms", (nowNs - l.getElapsedRealtimeNanos()) / 1_000_000L);
        json.put("latitude", l.getLatitude());
        json.put("longitude", l.getLongitude());
        JsonUtils.putSafe(json, "altitude_m", l.hasAltitude() ? l.getAltitude() : null);
        JsonUtils.putSafe(json, "msl_altitude_m", l.hasMslAltitude() ? l.getMslAltitudeMeters() : null);
        JsonUtils.putSafe(json, "speed_ms", l.hasSpeed() ? l.getSpeed() : null);
        JsonUtils.putSafe(json, "bearing_deg", l.hasBearing() ? l.getBearing() : null);
        JsonUtils.putSafe(json, "accuracy_m", l.hasAccuracy() ? l.getAccuracy() : null);
        JsonUtils.putSafe(json, "vertical_accuracy_m", l.hasVerticalAccuracy() ? l.getVerticalAccuracyMeters() : null);
        JsonUtils.putSafe(json, "speed_accuracy_ms", l.hasSpeedAccuracy() ? l.getSpeedAccuracyMetersPerSecond() : null);
        JsonUtils.putSafe(json, "bearing_accuracy_deg", l.hasBearingAccuracy() ? l.getBearingAccuracyDegrees() : null);
        json.put("fix_time_ms", l.getTime());
        json.put("is_mock", l.isMock());
        return json;
    }
}
