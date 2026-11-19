package com.example.connection;

import android.net.Network;
import android.os.SystemClock;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URL;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * Opcjonalny generator ruchu (domyślnie WYŁĄCZONY).
 *
 * Po co: w 5G NSA warstwa NR jest zestawiana dopiero przy przesyle danych w trybie połączonym,
 * a pomiary jakości usługi (RTT, przepływność) wymagają ruchu. W sieci laboratoryjnej (USRP +
 * własny rdzeń) ruch jest darmowy; na kartach komercyjnych bez pakietu danych zostaw wyłączony.
 *
 * Ruch jest zawsze wiązany z siecią komórkową (nie z Wi-Fi), a łączna liczba bajtów
 * jest ograniczona budżetem sesji - po jego wyczerpaniu generator się zatrzymuje.
 *
 *  - RTT: czas zestawienia połączenia TCP (SYN/SYN-ACK) do host:port co N s (~0,3 kB/próbę),
 *  - pobieranie: HTTP GET pod wskazany URL co M s, do X s lub Y bajtów; liczona przepływność.
 */
public class TrafficGenerator {

    public static final class Config {
        public boolean latencyEnabled;
        public String host = "8.8.8.8";
        public int port = 443;
        public int latencyIntervalS = 1;
        public boolean downloadEnabled;
        public String downloadUrl = "";
        public int downloadIntervalS = 300;
        public int downloadMaxS = 10;
        public long downloadMaxBytes = 10L * 1024 * 1024;
        public long budgetBytes = 50L * 1024 * 1024;
        public String preset = "custom";
        // 2026-11-08: sonda wysyłania „jak FL” (POST na /probe mostu FML_sim; rozmiary rotacyjnie)
        public boolean uploadEnabled;
        public String uploadUrl = "";      // np. https://serwer/fml/probe
        public String uploadToken = "";    // nie trafia do nagłówka sesji
        public String uploadPhone = "";    // etykieta telefonu (ustawiana przy starcie sesji)
        public int uploadIntervalS = 30;
        public String uploadSizes = "51200,1048576,5242880";
        public int uploadMaxS = 5;

        /**
         * "Utrzymuj połączenie (5G)": RTT co 2 s utrzymuje RRC_CONNECTED (timer nieaktywności
         * sieci to zwykle 5-20 s), a co 60 s pobieranie do 5 s / 8 MB daje bufor danych w dół,
         * po którym sieć NSA dodaje warstwę NR (SCG). Pomiędzy seriami widać, po jakim czasie
         * sieć zwalnia NR. Maks. ~0,5 GB/h; limit sesji 3 GB (~6 h) - potem generator się zatrzymuje.
         * Plik testowy Cloudflare zwraca dokładnie zadaną liczbę bajtów.
         */
        public static Config keepConnected5g() {
            Config c = new Config();
            c.preset = "keep_connected_5g";
            c.latencyEnabled = true;
            c.host = "1.1.1.1";
            c.port = 443;
            c.latencyIntervalS = 2;
            c.downloadEnabled = true;
            c.downloadUrl = "https://speed.cloudflare.com/__down?bytes=8000000";
            c.downloadIntervalS = 60;
            c.downloadMaxS = 5;
            c.downloadMaxBytes = 8_000_000L;
            c.budgetBytes = 3L * 1024 * 1024 * 1024;
            return c;
        }

        /**
         * "Teren – FL" (2026-11-08, plan terenowy 4.3): RTT co 2 s, pobieranie co 60 s (do 5 s / 8 MB),
         * wysyłanie co 30 s rotacyjnie 50 KB / 1 MB / 5 MB (do 5 s) na serwer FL. Adres i token sondy UL
         * trzeba wpisać. Limit sesji 3 GB.
         */
        public static Config fieldFl() {
            Config c = keepConnected5g();
            c.preset = "field_fl";
            c.uploadEnabled = true;
            return c;
        }

        public static Config off() {
            Config c = new Config();
            c.preset = "off";
            return c;
        }

        /** Górne oszacowanie zużycia danych na godzinę (MB) przy pełnych seriach. */
        public double worstCaseMbPerHour() {
            double mb = 0;
            if (latencyEnabled) mb += 3600.0 / Math.max(1, latencyIntervalS) * TCP_PROBE_COST_BYTES / 1e6;
            if (downloadEnabled && !downloadUrl.isEmpty()) {
                mb += 3600.0 / Math.max(30, downloadIntervalS) * downloadMaxBytes / 1e6;
            }
            if (uploadEnabled && !uploadUrl.isEmpty()) {
                long[] sz = sizes();
                double mean = 0;
                for (long v : sz) mean += v;
                mean /= Math.max(1, sz.length);
                mb += 3600.0 / Math.max(5, uploadIntervalS) * mean / 1e6;
            }
            return mb;
        }

        public boolean anyEnabled() {
            return latencyEnabled || downloadEnabled || uploadEnabled;
        }

        public long[] sizes() {
            String[] p = uploadSizes.split(",");
            long[] r = new long[p.length];
            int n = 0;
            for (String v : p) {
                try {
                    long x = Long.parseLong(v.trim());
                    if (x > 0) r[n++] = x;
                } catch (NumberFormatException ignored) {
                }
            }
            return java.util.Arrays.copyOf(r, n);
        }

        public JSONObject toJson() throws JSONException {
            JSONObject o = new JSONObject();
            o.put("latency_enabled", latencyEnabled);
            o.put("host", host);
            o.put("port", port);
            o.put("latency_interval_s", latencyIntervalS);
            o.put("download_enabled", downloadEnabled);
            o.put("download_url", downloadUrl);
            o.put("download_interval_s", downloadIntervalS);
            o.put("download_max_s", downloadMaxS);
            o.put("download_max_bytes", downloadMaxBytes);
            o.put("budget_bytes", budgetBytes);
            o.put("preset", preset);
            o.put("upload_enabled", uploadEnabled);
            o.put("upload_url", uploadUrl);
            o.put("upload_interval_s", uploadIntervalS);
            o.put("upload_sizes", uploadSizes);
            o.put("upload_max_s", uploadMaxS);
            return o;
        }
    }

    /** Szacowany koszt jednej próby TCP (nagłówki IP/TCP w obie strony, z zapasem). */
    private static final int TCP_PROBE_COST_BYTES = 320;
    private static final int CONNECT_TIMEOUT_MS = 3000;

    private final Config config;
    private final Supplier<Network> cellular;
    private final EventLog events;
    private final Object lock = new Object();
    private ScheduledExecutorService executor;

    // Okno bieżące (zerowane przy collect)
    private int probes, probeOk;
    private double rttSum;
    private double rttMin = Double.NaN, rttMax = Double.NaN;
    private String lastError;
    // Sumy sesji
    private long bytesUsed;
    private boolean budgetExhausted;
    private JSONObject lastDownload;
    private final java.util.ArrayDeque<JSONObject> pendingEvents = new java.util.ArrayDeque<>();

    public TrafficGenerator(Config config, Supplier<Network> cellular, EventLog events) {
        this.config = config;
        this.cellular = cellular;
        this.events = events;
    }

    public void start() {
        if (!config.anyEnabled()) return;
        executor = Executors.newScheduledThreadPool(2);
        if (config.latencyEnabled) {
            executor.scheduleWithFixedDelay(this::latencyProbe, 2, Math.max(1, config.latencyIntervalS), TimeUnit.SECONDS);
        }
        if (config.downloadEnabled && !config.downloadUrl.isEmpty()) {
            executor.scheduleWithFixedDelay(this::download, 15, Math.max(30, config.downloadIntervalS), TimeUnit.SECONDS);
        }
        if (config.uploadEnabled && !config.uploadUrl.isEmpty() && config.sizes().length > 0) {
            executor.scheduleWithFixedDelay(this::upload, 25, Math.max(5, config.uploadIntervalS), TimeUnit.SECONDS);
        }
    }

    public void stop() {
        if (executor != null) executor.shutdownNow();
    }

    private boolean reserve(long bytes) {
        synchronized (lock) {
            if (bytesUsed + bytes > config.budgetBytes) {
                if (!budgetExhausted) {
                    budgetExhausted = true;
                    pendingEvents.add(simpleEvent("traffic_budget_exhausted"));
                }
                return false;
            }
            return true;
        }
    }

    private void latencyProbe() {
        if (!reserve(TCP_PROBE_COST_BYTES)) return;
        Network net = cellular.get();
        if (net == null) {
            record(false, Double.NaN, "no_cellular_network", 0);
            return;
        }
        long t0 = SystemClock.elapsedRealtimeNanos();
        try (Socket s = net.getSocketFactory().createSocket()) {
            InetAddress addr = net.getByName(config.host);
            long t1 = SystemClock.elapsedRealtimeNanos();
            s.connect(new InetSocketAddress(addr, config.port), CONNECT_TIMEOUT_MS);
            long t2 = SystemClock.elapsedRealtimeNanos();
            record(true, (t2 - t1) / 1e6, null, TCP_PROBE_COST_BYTES);
            if ((t1 - t0) > 50_000_000L) {
                // wolne DNS warto odnotować osobno
                JSONObject e = simpleEvent("dns_slow");
                try {
                    e.put("dns_ms", (t1 - t0) / 1e6);
                } catch (JSONException ignored) {
                }
                synchronized (lock) {
                    pendingEvents.add(e);
                }
            }
        } catch (Exception e) {
            record(false, Double.NaN, e.getClass().getSimpleName(), TCP_PROBE_COST_BYTES);
        }
    }

    private void record(boolean ok, double rttMs, String error, long cost) {
        synchronized (lock) {
            probes++;
            bytesUsed += cost;
            if (ok) {
                probeOk++;
                rttSum += rttMs;
                if (Double.isNaN(rttMin) || rttMs < rttMin) rttMin = rttMs;
                if (Double.isNaN(rttMax) || rttMs > rttMax) rttMax = rttMs;
            } else {
                lastError = error;
            }
        }
    }

    private void download() {
        long remaining;
        synchronized (lock) {
            remaining = Math.min(config.budgetBytes - bytesUsed, config.downloadMaxBytes);
        }
        if (remaining <= 64 * 1024 || !reserve(remaining)) return;

        Network net = cellular.get();
        JSONObject result = new JSONObject();
        long bytes = 0;
        long startNs = SystemClock.elapsedRealtimeNanos();
        long firstByteNs = -1;
        long deadlineNs = startNs + config.downloadMaxS * 1_000_000_000L;
        try {
            result.put("start_wall_ms", System.currentTimeMillis());
            if (net == null) throw new IllegalStateException("no_cellular_network");
            HttpURLConnection c = (HttpURLConnection) net.openConnection(new URL(config.downloadUrl));
            c.setConnectTimeout(5000);
            c.setReadTimeout(5000);
            c.setUseCaches(false);
            c.setRequestProperty("User-Agent", "Connection-collector/" + BuildConfig.VERSION_NAME);
            try {
                result.put("http_status", c.getResponseCode());
                try (InputStream in = c.getInputStream()) {
                    byte[] buf = new byte[64 * 1024];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        if (firstByteNs < 0) firstByteNs = SystemClock.elapsedRealtimeNanos();
                        bytes += n;
                        if (SystemClock.elapsedRealtimeNanos() > deadlineNs || bytes >= remaining) break;
                    }
                }
            } finally {
                c.disconnect();
            }
            result.put("ok", true);
        } catch (Exception e) {
            try {
                result.put("ok", false);
                result.put("error", e.getClass().getSimpleName() + ": " + e.getMessage());
            } catch (JSONException ignored) {
            }
        }
        long endNs = SystemClock.elapsedRealtimeNanos();
        try {
            result.put("bytes", bytes);
            result.put("bytes_cap", remaining);
            result.put("duration_ms", (endNs - startNs) / 1e6);
            if (firstByteNs > 0) {
                result.put("time_to_first_byte_ms", (firstByteNs - startNs) / 1e6);
                double transferS = (endNs - firstByteNs) / 1e9;
                if (transferS > 0) result.put("throughput_mbps", bytes * 8 / 1e6 / transferS);
            }
        } catch (JSONException ignored) {
        }
        synchronized (lock) {
            bytesUsed += bytes;
            lastDownload = result;
            JSONObject e = simpleEvent("download_finished");
            try {
                e.put("result", result);
            } catch (JSONException ignored) {
            }
            pendingEvents.add(e);
        }
    }

    private int uploadSeq;
    private JSONObject lastUpload;
    private static final byte[] PAYLOAD = new byte[64 * 1024];

    static {
        new java.util.Random(20261108).nextBytes(PAYLOAD); // losowe – kompresja w sieci nie skraca przesyłu
    }

    /** Sonda wysyłania: POST N bajtów na /probe przez sieć komórkową, do uploadMaxS sekund. */
    private void upload() {
        long[] sz = config.sizes();
        long n = sz[uploadSeq % sz.length];
        int id = uploadSeq++;
        if (!reserve(n)) return;
        Network net = cellular.get();
        JSONObject r = new JSONObject();
        long sent = 0;
        long startNs = SystemClock.elapsedRealtimeNanos();
        long deadlineNs = startNs + config.uploadMaxS * 1_000_000_000L;
        boolean timedOut = false;
        try {
            r.put("id", id).put("bytes_planned", n).put("start_wall_ms", System.currentTimeMillis());
            if (net == null) throw new IllegalStateException("no_cellular_network");
            String sep = config.uploadUrl.contains("?") ? "&" : "?";
            URL u = new URL(config.uploadUrl + sep + "phone=" + java.net.URLEncoder.encode(config.uploadPhone, "UTF-8") + "&id=" + id);
            HttpURLConnection c = (HttpURLConnection) net.openConnection(u);
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setConnectTimeout(5000);
            c.setReadTimeout(Math.max(5000, config.uploadMaxS * 1000));
            c.setFixedLengthStreamingMode(n);
            c.setRequestProperty("X-FML-Token", config.uploadToken);
            c.setRequestProperty("Content-Type", "application/octet-stream");
            try {
                try (java.io.OutputStream os = c.getOutputStream()) {
                    while (sent < n) {
                        if (SystemClock.elapsedRealtimeNanos() > deadlineNs) {
                            timedOut = true;
                            break;
                        }
                        int k = (int) Math.min(PAYLOAD.length, n - sent);
                        os.write(PAYLOAD, 0, k);
                        sent += k;
                    }
                }
                if (!timedOut) {
                    r.put("http_status", c.getResponseCode());
                    try (InputStream in = c.getInputStream()) {
                        byte[] buf = new byte[512];
                        int len = in.read(buf);
                        if (len > 0) r.put("server", new JSONObject(new String(buf, 0, len, "UTF-8")));
                    } catch (Exception ignored) {
                    }
                }
            } finally {
                c.disconnect();
            }
            r.put("ok", !timedOut && r.optInt("http_status") == 200);
            if (timedOut) r.put("error", "timeout_" + config.uploadMaxS + "s");
        } catch (Exception e) {
            try {
                r.put("ok", false).put("error", e.getClass().getSimpleName() + ": " + e.getMessage());
            } catch (JSONException ignored) {
            }
        }
        long endNs = SystemClock.elapsedRealtimeNanos();
        try {
            r.put("bytes_written", sent).put("duration_ms", (endNs - startNs) / 1e6);
            if (r.optBoolean("ok") && endNs > startNs) r.put("throughput_mbps", sent * 8 / 1e6 / ((endNs - startNs) / 1e9));
        } catch (JSONException ignored) {
        }
        synchronized (lock) {
            bytesUsed += sent + 600;
            lastUpload = r;
            JSONObject e = simpleEvent("upload_finished");
            try {
                e.put("result", r);
            } catch (JSONException ignored) {
            }
            pendingEvents.add(e);
        }
    }

    private static JSONObject simpleEvent(String type) {
        JSONObject o = new JSONObject();
        try {
            o.put("type", type);
        } catch (JSONException ignored) {
        }
        return o;
    }

    /** Statystyki okna od poprzedniego rekordu + liczniki sesji. Wywoływane z wątku roboczego. */
    public JSONObject collect() throws JSONException {
        JSONObject json = new JSONObject();
        json.put("enabled", config.anyEnabled());
        if (!config.anyEnabled()) return json;
        synchronized (lock) {
            json.put("probes", probes);
            json.put("probes_ok", probeOk);
            if (probeOk > 0) {
                json.put("tcp_rtt_mean_ms", rttSum / probeOk);
                json.put("tcp_rtt_min_ms", rttMin);
                json.put("tcp_rtt_max_ms", rttMax);
            }
            JsonUtils.putSafe(json, "last_error", lastError);
            json.put("session_bytes_used", bytesUsed);
            json.put("budget_exhausted", budgetExhausted);
            if (lastDownload != null) json.put("last_download", lastDownload);
            if (lastUpload != null) json.put("last_upload", lastUpload);

            while (!pendingEvents.isEmpty()) {
                JSONObject e = pendingEvents.poll();
                String type = e.optString("type");
                e.remove("type");
                events.add(type, e);
            }
            probes = 0;
            probeOk = 0;
            rttSum = 0;
            rttMin = Double.NaN;
            rttMax = Double.NaN;
            lastError = null;
        }
        return json;
    }
}
