package com.example.connection;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.Network;
import android.os.BatteryManager;
import android.os.SystemClock;

import com.example.connection.fl.BridgeLoop;
import com.example.connection.fl.ClientData;
import com.example.connection.fl.LoadGenerator;
import com.example.connection.fl.Protocols;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayDeque;
import java.util.List;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

/**
 * Obciążenie sesji (2026-11-08, przeniesione z FmlPhone MeasureService): scenariusze 5.1 / 5.2 / 5.2b / 5.5
 * albo klient FL przez most. Działa w osobnym wątku; stan (krok, faza, rundy) trafia do sekcji "workload"
 * i "fl" rekordu co 1 s, zdarzenia – do tablicy "events" (przez kolejkę, bo EventLog używany jest z wątku roboczego).
 */
public class Workload {

    public static final class Config {
        public String protocol = "none";   // none | rest | load | throttle | noservice | flower
        public String mode = "";           // etykieta trybu sieci w 5.1 / 5.5 (samolot, wifi, lte, 5g, bez_uslugi)
        public long seed;
        public String url = "", token = "";
        public int threads;
        public String net = "cellular";    // cellular | default (sieć domyślna, np. Wi-Fi)
        public int deferDbm = -100, deferMaxS = 0;

        public static Config fromIntent(Intent i) {
            Config c = new Config();
            if (i == null) return c;
            if (i.hasExtra("protocol")) c.protocol = i.getStringExtra("protocol");
            if (i.hasExtra("mode")) c.mode = i.getStringExtra("mode");
            c.seed = i.getLongExtra("seed", 0);
            if (i.hasExtra("url")) c.url = i.getStringExtra("url");
            if (i.hasExtra("token")) c.token = i.getStringExtra("token");
            c.threads = i.getIntExtra("threads", 0);
            if (i.hasExtra("net")) c.net = i.getStringExtra("net");
            c.deferDbm = i.getIntExtra("defer_dbm", c.deferDbm);
            c.deferMaxS = i.getIntExtra("defer_max_s", 0);
            return c;
        }

        public JSONObject toJson() throws JSONException {
            // token celowo pomijany
            return new JSONObject().put("protocol", protocol).put("mode", mode).put("seed", seed).put("url", url)
                    .put("threads", threads).put("net", net).put("defer_dbm", deferDbm).put("defer_max_s", deferMaxS);
        }
    }

    private static final int MIN_LEVEL = 20;
    private static final double COOL_MARGIN_C = 0.5;

    private final Context ctx;
    private final Config cfg;
    private final Supplier<Network> cellular;
    private final IntSupplier rsrp;
    private final LoadGenerator load = new LoadGenerator();
    private final ArrayDeque<JSONObject[]> pending = new ArrayDeque<>(); // {typ zdarzenia jako JSON z polem "type"}
    private final ArrayDeque<JSONObject> rounds = new ArrayDeque<>();
    private volatile boolean stop;
    private volatile String step = "", phase = "", status = "";
    private volatile int threadsNow;
    private volatile double dutyNow;
    private int roundsOk, roundsFailed;
    private Thread worker;

    public Workload(Context ctx, Config cfg, Supplier<Network> cellular, IntSupplier rsrp) {
        this.ctx = ctx.getApplicationContext();
        this.cfg = cfg;
        this.cellular = cellular;
        this.rsrp = rsrp;
    }

    public boolean active() {
        return !"none".equals(cfg.protocol);
    }

    public long workOps() {
        return load.ops.get();
    }

    public void start() {
        if (!active()) return;
        worker = new Thread(this::execute, "workload");
        worker.start();
    }

    public void stop() {
        stop = true;
        if (worker != null) worker.interrupt();
        load.stop();
    }

    private void event(String type, String value) {
        try {
            synchronized (pending) {
                pending.add(new JSONObject[]{new JSONObject().put("type", type).put("value", value)});
            }
        } catch (JSONException ignored) {
        }
    }

    private void execute() {
        try {
            event("workload_started", cfg.protocol);
            if ("flower".equals(cfg.protocol)) flower();
            else run(steps());
            status = stop ? "przerwano" : "gotowe";
        } catch (InterruptedException e) {
            status = "przerwano";
        } catch (Exception e) {
            status = "błąd: " + e;
            event("workload_error", e.toString());
        } finally {
            load.stop();
            event("workload_finished", status);
        }
    }

    private List<Protocols.Step> steps() {
        String m = cfg.mode == null || cfg.mode.isEmpty() ? "nieznany" : cfg.mode;
        switch (cfg.protocol) {
            case "rest":
                return Protocols.rest(m);
            case "noservice":
                return Protocols.restLong(m, 900);
            case "load":
                return Protocols.load(cfg.seed);
            case "throttle":
                return Protocols.throttle();
            default:
                throw new IllegalArgumentException("nieznany scenariusz: " + cfg.protocol);
        }
    }

    private void run(List<Protocols.Step> steps) throws InterruptedException {
        double startTemp = batteryTemp();
        for (int k = 0; k < steps.size() && !stop; k++) {
            Protocols.Step s = steps.get(k);
            if (batteryLevel() < MIN_LEVEL) {
                event("abort", "bateria poniżej " + MIN_LEVEL + "%");
                status = "przerwano: bateria";
                return;
            }
            if (plugged()) event("warning", "ładowarka podłączona, próbki nie posłużą do pomiaru mocy");
            status = (k + 1) + "/" + steps.size() + " " + s.name;
            setStep(s.name, s.threads, s.duty);
            if (s.threads > 0) load.start(s.threads, s.duty);
            Thread.sleep(s.seconds * 1000L);
            load.stop();
            if (s.maxCooldown > 0 && !stop) {
                setStep("cool_" + s.name, 0, 0);
                long end = SystemClock.elapsedRealtime() + s.maxCooldown * 1000L;
                Thread.sleep(60_000);
                while (!stop && SystemClock.elapsedRealtime() < end && batteryTemp() > startTemp + COOL_MARGIN_C) Thread.sleep(5_000);
            }
        }
    }

    private void flower() throws Exception {
        File f = new File(ctx.getExternalFilesDir("fl"), "client.bin");
        ClientData d = ClientData.load(f.getPath());
        setStep("flower", cfg.threads, 0);
        status = "klient FL: " + d.n + " próbek, sieć " + cfg.net;
        Supplier<Network> net = "cellular".equals(cfg.net) ? cellular : null;
        new BridgeLoop(cfg.url, CollectorSettings.getLabel(ctx), cfg.token, d, cfg.threads, net, cfg.net, rsrp,
                cfg.deferDbm, cfg.deferMaxS, new BridgeLoop.Phases() {
            @Override
            public void phase(String name) {
                if (!name.equals(phase)) {
                    phase = name;
                    event("fl_phase", name);
                }
            }

            @Override
            public boolean stopped() {
                return stop;
            }

            @Override
            public void log(String line) {
                status = line;
            }

            @Override
            public void round(JSONObject stats) {
                synchronized (pending) {
                    rounds.add(stats);
                    if (stats.optBoolean("ok")) roundsOk++;
                    else roundsFailed++;
                }
            }
        }).run();
    }

    private void setStep(String name, int threads, double duty) {
        step = name;
        threadsNow = threads;
        dutyNow = duty;
        event("step", name);
    }

    private Intent batteryIntent() {
        return ctx.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
    }

    private double batteryTemp() {
        Intent b = batteryIntent();
        return b == null ? -100 : b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1000) / 10.0;
    }

    private int batteryLevel() {
        return ctx.getSystemService(BatteryManager.class).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
    }

    private boolean plugged() {
        Intent b = batteryIntent();
        return b != null && b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
    }

    public String status() {
        return status;
    }

    /** Sekcja "workload" (i "fl" z rundami zakończonymi od poprzedniego rekordu); zdarzenia do `events`. */
    public JSONObject collect(EventLog events) throws JSONException {
        JSONObject o = new JSONObject();
        o.put("protocol", cfg.protocol).put("step", step).put("phase", phase).put("threads", threadsNow)
                .put("duty", dutyNow).put("status", status);
        synchronized (pending) {
            while (!pending.isEmpty()) {
                JSONObject e = pending.poll()[0];
                String type = e.optString("type");
                e.remove("type");
                events.add(type, e);
            }
            if ("flower".equals(cfg.protocol)) {
                JSONObject fl = new JSONObject().put("rounds_ok", roundsOk).put("rounds_failed", roundsFailed);
                org.json.JSONArray a = new org.json.JSONArray();
                while (!rounds.isEmpty()) a.put(rounds.poll());
                fl.put("rounds_finished", a);
                o.put("fl", fl);
            }
        }
        return o;
    }
}
