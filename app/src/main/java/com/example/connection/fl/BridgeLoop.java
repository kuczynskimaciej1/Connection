package com.example.connection.fl;

import android.net.Network;
import android.os.SystemClock;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

/**
 * Klient mostu (FML_sim tools/phone_bridge.py): pobiera polecenie treningu, liczy i odsyła wynik.
 * Przeniesiony z FmlPhone 0.1 (2026-11-08). Zmiany względem FmlPhone:
 *  - połączenia otwierane przez wskazaną sieć (`network`), np. komórkową, a nie domyślną – przy włączonym
 *    Wi-Fi runda nie ucieka na Wi-Fi; null = sieć domyślna;
 *  - statystyki każdej rundy (bajty, czasy faz, sieć) przekazywane do `Phases.round` (zapis w rekordzie sesji);
 *  - opcjonalne odroczenie wysyłki (seria 5.6a): czekaj, aż RSRP ≥ `deferDbm`, najdłużej `deferMaxS` sekund.
 * Fazy zgłaszane do `Phases` pozwalają rozdzielić energię na czekanie, pobranie, trening i wysłanie.
 */
public final class BridgeLoop {
    public interface Phases {
        void phase(String name);

        boolean stopped();

        void log(String line);

        void round(JSONObject stats);
    }

    private final String base, phone, token;
    private final ClientData data;
    private final Phases ph;
    private final int threads;
    private final Supplier<Network> network;
    private final String networkName;
    private final IntSupplier rsrp;
    private final int deferDbm, deferMaxS;

    public BridgeLoop(String url, String phone, String token, ClientData data, int threads, Supplier<Network> network,
                      String networkName, IntSupplier rsrp, int deferDbm, int deferMaxS, Phases ph) throws IOException {
        this.base = url.replaceAll("/+$", "");
        this.phone = URLEncoder.encode(phone, StandardCharsets.UTF_8.name());
        this.token = token;
        this.data = data;
        this.threads = threads;
        this.network = network;
        this.networkName = networkName;
        this.rsrp = rsrp;
        this.deferDbm = deferDbm;
        this.deferMaxS = deferMaxS;
        this.ph = ph;
    }

    public void run() {
        int errors = 0;
        while (!ph.stopped()) {
            JSONObject st = new JSONObject();
            boolean reported = false;
            long tWait = SystemClock.elapsedRealtime();
            try {
                ph.phase("fl_wait");
                HttpURLConnection c = open("/task?phone=" + phone + "&wait=20", "GET");
                c.setReadTimeout(40_000);
                int code = c.getResponseCode();
                if (code == 204) {
                    c.disconnect();
                    continue;
                }
                if (code != 200) throw new IOException("GET /task: HTTP " + code);
                long tDl = SystemClock.elapsedRealtime();
                ph.phase("fl_download");
                byte[] in = Wire.readAll(c.getInputStream());
                c.disconnect();
                Wire task = Wire.decode(in);
                if (threads > 0) task.meta.put("threads", Integer.toString(threads));
                ph.log("polecenie " + task.meta.get("task") + ", runda " + task.meta.get("round") + ", " + in.length + " B");
                long tTr = SystemClock.elapsedRealtime();
                ph.phase("fl_train");
                Wire res = Trainer.run(task, data);
                long tDef = SystemClock.elapsedRealtime();
                int rsrpBefore = rsrp == null ? Integer.MIN_VALUE : rsrp.getAsInt();
                if (deferMaxS > 0 && rsrp != null) {
                    ph.phase("fl_defer");
                    long end = tDef + deferMaxS * 1000L;
                    while (!ph.stopped() && SystemClock.elapsedRealtime() < end && rsrp.getAsInt() < deferDbm) Thread.sleep(1000);
                }
                long tUp = SystemClock.elapsedRealtime();
                ph.phase("fl_upload");
                byte[] out = res.encode();
                c = open("/result?phone=" + phone + "&task=" + task.meta.get("task"), "POST");
                c.setDoOutput(true);
                c.setFixedLengthStreamingMode(out.length);
                try (OutputStream os = c.getOutputStream()) {
                    os.write(out);
                }
                code = c.getResponseCode();
                c.disconnect();
                long tEnd = SystemClock.elapsedRealtime();
                st.put("task", task.meta.get("task")).put("round", task.meta.get("round")).put("network", networkName)
                        .put("bytes_down", in.length).put("bytes_up", out.length).put("http_up", code)
                        .put("wait_ms", tDl - tWait).put("download_ms", tTr - tDl).put("train_ms", tDef - tTr)
                        .put("defer_ms", tUp - tDef).put("upload_ms", tEnd - tUp)
                        .put("train_loss", res.meta.get("train-loss"))
                        .put("rsrp_before_upload", rsrpBefore == Integer.MIN_VALUE ? JSONObject.NULL : rsrpBefore)
                        .put("ok", code == 200);
                ph.round(st);
                reported = true;
                if (code != 200) throw new IOException("POST /result: HTTP " + code);
                ph.log("wysłano " + out.length + " B, trening " + res.meta.get("wall-s") + " s, strata " + res.meta.get("train-loss"));
                errors = 0;
            } catch (InterruptedException ie) {
                return;
            } catch (Exception e) {
                ph.log("błąd: " + e);
                ph.phase("fl_error");
                // Runda zgłaszana dokładnie raz: gdy już trafiła do statystyk (błąd HTTP przy wysyłce), nie dublujemy jej
                if (!reported) {
                    try {
                        st.put("ok", false).put("error", e.toString()).put("network", networkName)
                                .put("failed_after_ms", SystemClock.elapsedRealtime() - tWait);
                        ph.round(st);
                    } catch (JSONException ignored) {
                    }
                }
                try {
                    Thread.sleep(Math.min(30_000, 2_000L << Math.min(errors++, 4)));
                } catch (InterruptedException ie) {
                    return;
                }
            }
        }
    }

    private HttpURLConnection open(String path, String method) throws IOException {
        URL u = new URL(base + path);
        Network n = network == null ? null : network.get();
        if (network != null && n == null) throw new IOException("brak sieci: " + networkName);
        HttpURLConnection c = (HttpURLConnection) (n != null ? n.openConnection(u) : u.openConnection());
        c.setRequestMethod(method);
        c.setConnectTimeout(10_000);
        c.setReadTimeout(120_000);
        c.setRequestProperty("X-FML-Token", token);
        return c;
    }
}
