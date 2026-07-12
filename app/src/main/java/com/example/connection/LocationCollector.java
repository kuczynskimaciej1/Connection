package com.example.connection;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;

import androidx.core.app.ActivityCompat;

import org.json.JSONException;
import org.json.JSONObject;

public class LocationCollector implements LocationListener {

    private final Context context;
    private final LocationManager locationManager;

    private volatile Location lastLocation;

    public LocationCollector(Context context) {
        this.context = context.getApplicationContext();
        this.locationManager =
                (LocationManager) context.getSystemService(Context.LOCATION_SERVICE);
    }

    @SuppressLint("MissingPermission")
    public void start() {

        if (ActivityCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            return;
        }

        if (locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {

            locationManager.requestLocationUpdates(
                    LocationManager.GPS_PROVIDER,
                    0L,
                    0.0f,
                    this
            );

            Location gps = locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER);
            if (gps != null)
                lastLocation = gps;
        }

        if (locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {

            locationManager.requestLocationUpdates(
                    LocationManager.NETWORK_PROVIDER,
                    0L,
                    0.0f,
                    this
            );

            Location net = locationManager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER);
            if (net != null && lastLocation == null)
                lastLocation = net;
        }

        if (locationManager.isProviderEnabled(LocationManager.FUSED_PROVIDER)) {

            locationManager.requestLocationUpdates(
                    LocationManager.FUSED_PROVIDER,
                    0L,
                    0.0f,
                    this
            );

            Location fused = locationManager.getLastKnownLocation(LocationManager.FUSED_PROVIDER);
            if (fused != null)
                lastLocation = fused;
        }
    }

    public void stop() {
        locationManager.removeUpdates(this);
    }

    public JSONObject collect() throws JSONException {

        JSONObject json = new JSONObject();

        if (lastLocation == null)
            return json;

        JsonUtils.putSafe(json, "provider", lastLocation.getProvider());

        JsonUtils.putSafe(json, "latitude", lastLocation.getLatitude());
        JsonUtils.putSafe(json, "longitude", lastLocation.getLongitude());

        JsonUtils.putSafe(json, "altitude_m", lastLocation.hasAltitude()
                ? lastLocation.getAltitude()
                : null);

        JsonUtils.putSafe(json, "speed_ms", lastLocation.hasSpeed()
                ? lastLocation.getSpeed()
                : null);

        JsonUtils.putSafe(json, "speed_kmh", lastLocation.hasSpeed()
                ? lastLocation.getSpeed() * 3.6
                : null);

        JsonUtils.putSafe(json, "bearing_deg", lastLocation.hasBearing()
                ? lastLocation.getBearing()
                : null);

        JsonUtils.putSafe(json, "accuracy_m", lastLocation.hasAccuracy()
                ? lastLocation.getAccuracy()
                : null);

        JsonUtils.putSafe(json, "vertical_accuracy_m",
                lastLocation.hasVerticalAccuracy()
                        ? lastLocation.getVerticalAccuracyMeters()
                        : null);

        JsonUtils.putSafe(json, "speed_accuracy_ms",
                lastLocation.hasSpeedAccuracy()
                        ? lastLocation.getSpeedAccuracyMetersPerSecond()
                        : null);

        JsonUtils.putSafe(json, "bearing_accuracy_deg",
                lastLocation.hasBearingAccuracy()
                        ? lastLocation.getBearingAccuracyDegrees()
                        : null);

        JsonUtils.putSafe(json, "elapsed_realtime_ns",
                lastLocation.getElapsedRealtimeNanos());

        JsonUtils.putSafe(json, "location_time_ms", lastLocation.getTime());

        JsonUtils.putSafe(json, "is_mock",
                lastLocation.isMock());

        return json;
    }

    @Override
    public void onLocationChanged(Location location) {
        lastLocation = location;
    }

    @Override
    public void onProviderEnabled(String provider) {
    }

    @Override
    public void onProviderDisabled(String provider) {
    }

    @Override
    public void onStatusChanged(String provider, int status, Bundle extras) {
    }
}