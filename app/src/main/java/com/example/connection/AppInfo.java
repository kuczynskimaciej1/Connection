package com.example.connection;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;

import androidx.core.content.ContextCompat;

import org.json.JSONException;
import org.json.JSONObject;

import java.security.MessageDigest;

/** Informacje o aplikacji: wersja, uprawnienia, skrót certyfikatu (do reguły ARA-M na karcie SIM). */
public final class AppInfo {

    public static final String[] REQUIRED_PERMISSIONS = {
            Manifest.permission.READ_PHONE_STATE,
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.POST_NOTIFICATIONS,
    };

    /** Bez tych uprawnień zbieranie nie ma sensu (brak stanu rejestracji lub listy komórek). */
    public static final String[] CRITICAL_PERMISSIONS = {
            Manifest.permission.READ_PHONE_STATE,
            Manifest.permission.ACCESS_FINE_LOCATION,
    };

    private AppInfo() {}

    public static boolean hasCriticalPermissions(Context c) {
        for (String p : CRITICAL_PERMISSIONS) {
            if (ContextCompat.checkSelfPermission(c, p) != PackageManager.PERMISSION_GRANTED) return false;
        }
        return true;
    }

    public static JSONObject permissions(Context c) throws JSONException {
        JSONObject o = new JSONObject();
        for (String p : REQUIRED_PERMISSIONS) {
            o.put(p.substring(p.lastIndexOf('.') + 1),
                    ContextCompat.checkSelfPermission(c, p) == PackageManager.PERMISSION_GRANTED);
        }
        return o;
    }

    /** SHA-256 certyfikatu podpisu APK (hex, wielkie litery) - wpisywany do reguły ARA-M karty SIM. */
    public static String signingCertSha256(Context c) {
        try {
            PackageInfo pi = c.getPackageManager().getPackageInfo(c.getPackageName(),
                    PackageManager.GET_SIGNING_CERTIFICATES);
            Signature[] sigs = pi.signingInfo.getApkContentsSigners();
            if (sigs == null || sigs.length == 0) return null;
            byte[] d = MessageDigest.getInstance("SHA-256").digest(sigs[0].toByteArray());
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02X", b));
            return sb.toString();
        } catch (Exception e) {
            return null;
        }
    }

    public static JSONObject version() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("version_name", BuildConfig.VERSION_NAME);
        o.put("version_code", BuildConfig.VERSION_CODE);
        o.put("build_type", BuildConfig.BUILD_TYPE);
        return o;
    }
}
