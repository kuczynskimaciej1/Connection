package com.example.connection;

import android.content.Context;
import android.os.Build;
import android.os.PowerManager;
import android.os.Process;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.nio.file.Files;
import java.nio.file.Paths;

/**
 * Obliczenia i temperatura (przeniesione z FmlPhone MeasureLogger, 2026-11-08): taktowanie rdzeni z sysfs, stan
 * termiczny, zapas termiczny (10 s), czas CPU procesu, licznik operacji obciążenia. Sekcja "compute" rekordu (schemat 4).
 */
public class ComputeCollector {
    private final PowerManager pm;
    private final int cores = Runtime.getRuntime().availableProcessors();

    public ComputeCollector(Context ctx) {
        pm = ctx.getSystemService(PowerManager.class);
    }

    public JSONObject collectStatic() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("soc", Build.SOC_MODEL).put("cores", cores);
        JSONArray max = new JSONArray();
        for (int c = 0; c < cores; c++) max.put(readLong("/sys/devices/system/cpu/cpu" + c + "/cpufreq/cpuinfo_max_freq"));
        o.put("max_khz", max);
        return o;
    }

    public JSONObject collect(long workOps) throws JSONException {
        JSONObject o = new JSONObject();
        o.put("thermal_status", pm.getCurrentThermalStatus());
        float head = pm.getThermalHeadroom(10);
        if (!Float.isNaN(head)) o.put("headroom_10s", (double) head);
        o.put("proc_cpu_ms", Process.getElapsedCpuTime());
        o.put("work_ops", workOps);
        JSONArray f = new JSONArray();
        for (int c = 0; c < cores; c++) f.put(readLong("/sys/devices/system/cpu/cpu" + c + "/cpufreq/scaling_cur_freq"));
        o.put("freq_khz", f);
        return o;
    }

    /** Odczyt sysfs; −1, gdy SELinux lub urządzenie go nie pozwala. */
    private static long readLong(String path) {
        try {
            return Long.parseLong(new String(Files.readAllBytes(Paths.get(path))).trim());
        } catch (Exception e) {
            return -1;
        }
    }
}
