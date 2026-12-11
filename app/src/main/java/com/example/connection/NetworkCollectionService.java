package com.example.connection;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.net.ConnectivityManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.SystemClock;
import android.telephony.BarringInfo;
import android.telephony.CellIdentity;
import android.telephony.CellInfo;
import android.telephony.PhysicalChannelConfig;
import android.telephony.PreciseDataConnectionState;
import android.telephony.ServiceState;
import android.telephony.SignalStrength;
import android.telephony.TelephonyCallback;
import android.telephony.TelephonyDisplayInfo;
import android.telephony.TelephonyManager;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.ActivityCompat;
import androidx.core.app.NotificationCompat;

import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.time.DateTimeException;
import java.util.List;
import java.util.Objects;
import java.util.TimeZone;
import java.util.UUID;
import java.util.concurrent.Executor;

/**
 * Serwis zbierający dane radiowe.
 *
 * Model wątków: wszystkie callbacki (telefonia, lokalizacja, czujniki, łączność) oraz zapis
 * wykonywane są na jednym wątku roboczym - bez wyścigów i rozerwanych odczytów.
 *
 * Harmonogram: rekord "sample" (heartbeat) co 1 s, wyrównany do pełnej sekundy zegara
 * systemowego (wcześniej postDelayed dryfował do ~1,02 s, a telefony nie były zsynchronizowane).
 * Zmiany stanu między rekordami trafiają do tablicy "events" z własnym znacznikiem czasu.
 */
public class NetworkCollectionService extends Service {

    public static final String ACTION_START = "START";
    public static final String ACTION_STOP = "STOP";
    public static final int SCHEMA_VERSION = 4; // 2026-11-08: + profile, compute, workload/fl, sonda UL

    private static final String TAG = "NetworkService";
    private static final String CHANNEL_ID = "NetworkMonitorChannel";
    private static final int NOTIFICATION_ID = 1;
    private static final long HEARTBEAT_MS = 1000;
    private static final long NOTIFICATION_UPDATE_MS = 30_000;

    /** Stan do podglądu w aktywności. */
    public static volatile boolean running = false;
    public static volatile String liveStatus = "";
    public static volatile String currentFilePath = null;

    private PowerManager.WakeLock wakeLock;
    private TelephonyManager tm;
    private HandlerThread workerThread;
    private Handler worker;
    private Executor workerExecutor;

    private String sessionId;
    private SessionWriter writer;
    private long seq = 0;
    private long nextTickWallMs;
    private long lastNotificationElapsed = 0;
    private boolean sessionActive = false;

    private final EventLog events = new EventLog();
    private CellInfoCollector cells;
    private SignalStrengthCollector signal;
    private ServiceStateCollector serviceState;
    private DataConnectionCollector dataConnection;
    private PrivilegedCollector privileged;
    private SimCollector sim;
    private ConnectivityCollector connectivity;
    private LocationCollector location;
    private SensorCollector sensors;
    private BatteryCollector battery;
    private DeviceStateCollector deviceState;
    private TrafficCollector traffic;
    private TrafficGenerator trafficGenerator;
    private ComputeCollector compute;
    private Workload workload;
    private String profile = "teren";
    private Workload.Config workloadConfig = new Workload.Config();

    private BasicCallback basicCallback;
    private PrivilegedCallback privilegedCallback;
    private CarrierCallback carrierCallback;
    private final JSONObject callbackStatus = new JSONObject();

    private String lastServingKey;
    private String lastServiceSignature;
    private int cellUpdatesAtLastRecord = 0;
    private int cellNewAtLastRecord = 0;
    private Boolean lastScreenOn;

    private final Runnable tick = this::tick;

    @Override
    public void onCreate() {
        super.onCreate();
        setupNotificationChannel();
        tm = getSystemService(TelephonyManager.class);
        workerThread = new HandlerThread("NetworkCollectorWorker");
        workerThread.start();
        worker = new Handler(workerThread.getLooper());
        workerExecutor = worker::post;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        startForeground(NOTIFICATION_ID, buildNotification("Uruchamianie..."),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);

        if (!AppInfo.hasCriticalPermissions(this)) {
            liveStatus = "BŁĄD: brak uprawnień (telefon/lokalizacja) - serwis zatrzymany.";
            stopSelf();
            return START_NOT_STICKY;
        }
        if (!running) {
            running = true;
            // Profil i obciążenie z intencji (adb / ekran); bez nich – profil z ustawień, bez obciążenia
            if (intent != null && intent.hasExtra("profile")) profile = intent.getStringExtra("profile");
            else profile = CollectorSettings.getProfile(this);
            if (intent != null && intent.hasExtra("label")) CollectorSettings.setLabel(this, intent.getStringExtra("label"));
            workloadConfig = Workload.Config.fromIntent(intent);
            // Zapisany token tylko razem z zapisanym adresem – nigdy na adres podany w intencji
            if (workloadConfig.url.isEmpty()) {
                workloadConfig.url = CollectorSettings.getFlUrl(this);
                if (workloadConfig.token.isEmpty()) workloadConfig.token = CollectorSettings.getFlToken(this);
            }
            worker.post(this::startSession);
        }
        // Bez automatycznego wznawiania: restart przez system dałby nową sesję bez wiedzy użytkownika.
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        worker.post(this::stopSession);
        workerThread.quitSafely();
        super.onDestroy();
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    // =====================================================================================
    // Sesja
    // =====================================================================================

    /** Uprawnienia telefonu i lokalizacji sprawdzane są w onStartCommand (AppInfo.hasCriticalPermissions). */
    @SuppressLint({"WakelockTimeout", "MissingPermission"})
    private void startSession() {
        try {
            PowerManager pm = getSystemService(PowerManager.class);
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "NetworkCollectionService::Wakelock");
            wakeLock.acquire();

            sessionId = UUID.randomUUID().toString();
            cells = new CellInfoCollector();
            signal = new SignalStrengthCollector();
            serviceState = new ServiceStateCollector();
            dataConnection = new DataConnectionCollector();
            privileged = new PrivilegedCollector();
            sim = new SimCollector(this, tm);
            battery = new BatteryCollector(this);
            deviceState = new DeviceStateCollector(this);
            traffic = new TrafficCollector();
            sensors = new SensorCollector(this);
            location = new LocationCollector(this);
            connectivity = new ConnectivityCollector(getSystemService(ConnectivityManager.class),
                    new ConnectivityCollector.Listener() {
                        @Override
                        public void onDefaultNetworkChanged(String what, JSONObject details) {
                            events.add("default_network_" + what, details);
                        }

                        @Override
                        public void onCellularNetworkChanged(boolean available) {
                            events.add(available ? "cellular_network_available" : "cellular_network_lost", null);
                        }
                    });
            TrafficGenerator.Config tgConfig = CollectorSettings.getTrafficConfig(this);
            compute = new ComputeCollector(this);
            boolean light = isLight();

            registerTelephonyCallbacks();
            // Profil lekki (energia, FL): bez czujników i GNSS – ich pobór zaburzałby pomiar energii
            if (!light) {
                sensors.start(worker);
                location.start(workerThread.getLooper());
            }
            boolean flCellular = "flower".equals(workloadConfig.protocol) && "cellular".equals(workloadConfig.net);
            connectivity.start(worker, tgConfig.anyEnabled() || flCellular);

            // Stan początkowy (callbacki zwykle przychodzą od razu, ale nie zawsze)
            ServiceState ss = tm.getServiceState();
            if (ss != null) serviceState.update(ss);
            SignalStrength sst = tm.getSignalStrength();
            if (sst != null) signal.update(sst, "initial");

            trafficGenerator = new TrafficGenerator(tgConfig, connectivity::getCellularNetwork, events);

            long startWall = System.currentTimeMillis();
            String label = CollectorSettings.getLabel(this);
            File dir = new File(getExternalFilesDir(null), "sessions");
            writer = new SessionWriter(dir, label, startWall);
            writer.open(buildHeader(label, startWall, tgConfig));
            currentFilePath = writer.getCurrentFile().getAbsolutePath();

            trafficGenerator.start();
            workload = new Workload(this, workloadConfig, connectivity::getCellularNetwork, this::currentRsrp);
            workload.start();
            sessionActive = true;
            events.add("session_started", null);

            nextTickWallMs = (System.currentTimeMillis() / HEARTBEAT_MS + 1) * HEARTBEAT_MS;
            scheduleNextTick();
        } catch (Exception e) {
            Log.e(TAG, "Nie udało się uruchomić sesji", e);
            liveStatus = "BŁĄD uruchomienia: " + e.getMessage();
            stopSelf();
        }
    }

    private void stopSession() {
        if (!sessionActive) {
            releaseWakeLock();
            return;
        }
        sessionActive = false;
        worker.removeCallbacks(tick);
        try {
            events.add("session_stopped", null);
            writeRecord(System.currentTimeMillis(), "final");
        } catch (Exception e) {
            Log.e(TAG, "Błąd zapisu rekordu końcowego", e);
        }
        if (tm != null) {
            if (basicCallback != null) tm.unregisterTelephonyCallback(basicCallback);
            if (privilegedCallback != null) tm.unregisterTelephonyCallback(privilegedCallback);
            if (carrierCallback != null) tm.unregisterTelephonyCallback(carrierCallback);
        }
        if (trafficGenerator != null) trafficGenerator.stop();
        if (workload != null) workload.stop();
        if (sensors != null) sensors.stop();
        if (location != null) location.stop();
        if (connectivity != null) connectivity.stop();
        if (writer != null) writer.close();
        releaseWakeLock();
        liveStatus = "Zatrzymano. Zapisano " + (writer != null ? writer.getRecords() : 0) + " rekordów.";
    }

    private boolean isLight() {
        return !"teren".equals(profile);
    }

    /** RSRP komórki obsługującej (LTE lub NR SS-RSRP) z ostatniego SignalStrength; Integer.MIN_VALUE, gdy brak. */
    private int currentRsrp() {
        SignalStrength ss = signal == null ? null : signal.getLast();
        if (ss == null) return Integer.MIN_VALUE;
        for (android.telephony.CellSignalStrength c : ss.getCellSignalStrengths()) {
            int v = Integer.MAX_VALUE;
            if (c instanceof android.telephony.CellSignalStrengthNr) v = ((android.telephony.CellSignalStrengthNr) c).getSsRsrp();
            else if (c instanceof android.telephony.CellSignalStrengthLte) v = ((android.telephony.CellSignalStrengthLte) c).getRsrp();
            if (v != Integer.MAX_VALUE && v != android.telephony.CellInfo.UNAVAILABLE) return v;
        }
        return Integer.MIN_VALUE;
    }

    private void releaseWakeLock() {
        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
    }

    private JSONObject buildHeader(String label, long startWall, TrafficGenerator.Config tg) throws Exception {
        JSONObject h = new JSONObject();
        h.put("record_type", "header");
        h.put("schema_version", SCHEMA_VERSION);
        h.put("session_id", sessionId);
        h.put("label", label);
        h.put("note", CollectorSettings.getNote(this));
        h.put("start_wall_ms", startWall);
        h.put("start_elapsed_ms", SystemClock.elapsedRealtime());
        TimeZone tz = TimeZone.getDefault();
        h.put("timezone", tz.getID());
        h.put("timezone_offset_ms", tz.getOffset(startWall));
        h.put("app", AppInfo.version());
        h.put("signing_cert_sha256", AppInfo.signingCertSha256(this));
        h.put("device", new DeviceCollector().collect());
        h.put("sim", sim.collectStatic());
        h.put("device_state", deviceState.collectStatic());
        h.put("permissions", AppInfo.permissions(this));
        h.put("profile", profile);
        h.put("light_logging", isLight());
        h.put("workload", workloadConfig.toJson());
        h.put("compute_static", compute.collectStatic());
        h.put("telephony_callbacks", callbackStatus);
        JSONObject settings = new JSONObject();
        settings.put("heartbeat_ms", HEARTBEAT_MS);
        settings.put("traffic_generator", tg.toJson());
        h.put("settings", settings);
        return h;
    }

    // =====================================================================================
    // Heartbeat
    // =====================================================================================

    private void scheduleNextTick() {
        long now = System.currentTimeMillis();
        // Po uśpieniu / opóźnieniu pomijamy zaległe sekundy zamiast nadrabiać serią rekordów
        while (nextTickWallMs <= now) nextTickWallMs += HEARTBEAT_MS;
        worker.postAtTime(tick, SystemClock.uptimeMillis() + (nextTickWallMs - now));
    }

    private void tick() {
        if (!sessionActive) return;
        long scheduled = nextTickWallMs;
        nextTickWallMs += HEARTBEAT_MS;
        try {
            // Najnowszy zbuforowany SignalStrength (bez budzenia modemu)
            SignalStrength polled = tm.getSignalStrength();
            SignalStrength last = signal.getLast();
            if (polled != null && (last == null || polled.getTimestampMillis() > last.getTimestampMillis())) {
                signal.update(polled, "poll");
            }
            writeRecord(scheduled, "heartbeat");
            if (!isLight()) requestCellInfo(); // profil lekki: tylko wywołania zwrotne, bez wymuszania pomiaru
            maybeUpdateNotification();
        } catch (Exception e) {
            Log.e(TAG, "Błąd rekordu", e);
            events.add("record_error", errorJson(e));
        }
        scheduleNextTick();
    }

    private void writeRecord(long scheduledWallMs, String trigger) throws Exception {
        long wall = System.currentTimeMillis();
        long elapsed = SystemClock.elapsedRealtime();

        JSONObject r = new JSONObject();
        r.put("record_type", "sample");
        r.put("schema_version", SCHEMA_VERSION);
        r.put("session_id", sessionId);
        r.put("seq", seq++);
        r.put("trigger", trigger);

        JSONObject t = new JSONObject();
        t.put("wall_ms", wall);
        t.put("scheduled_wall_ms", scheduledWallMs);
        t.put("lateness_ms", wall - scheduledWallMs);
        t.put("elapsed_ms", elapsed);
        try {
            t.put("gnss_time_ms", SystemClock.currentGnssTimeClock().millis());
        } catch (DateTimeException e) {
            t.put("gnss_time_ms", JSONObject.NULL);
        }
        r.put("time", t);

        JSONObject ds = deviceState.collect();
        boolean screenOn = ds.optBoolean("screen_interactive");
        if (lastScreenOn != null && lastScreenOn != screenOn) {
            JSONObject e = new JSONObject();
            e.put("screen_interactive", screenOn);
            events.add("screen_changed", e);
        }
        lastScreenOn = screenOn;
        r.put("device_state", ds);
        r.put("battery", battery.collect());
        r.put("telephony", sim.collectDynamic());
        r.put("service_state", serviceState.collect());
        r.put("data_connection", dataConnection.collect());
        r.put("signal_strength", signal.collect());

        JSONObject cellMeta = new JSONObject();
        cellMeta.put("callbacks_since_last_record", cells.getUpdateCount() - cellUpdatesAtLastRecord);
        cellUpdatesAtLastRecord = cells.getUpdateCount();
        cellMeta.put("new_measurements_since_last_record", cells.getNewMeasurementCount() - cellNewAtLastRecord);
        cellNewAtLastRecord = cells.getNewMeasurementCount();
        long servingTs = cells.servingTimestampMs();
        cellMeta.put("serving_age_ms", servingTs < 0 ? JSONObject.NULL : elapsed - servingTs);
        long lastUpd = cells.getLastUpdateElapsedMs();
        cellMeta.put("last_update_age_ms", lastUpd < 0 ? JSONObject.NULL : elapsed - lastUpd);
        r.put("cell_info_meta", cellMeta);
        r.put("cells", cells.collect());

        r.put("privileged", privileged.collect());
        r.put("connectivity", connectivity.collect());
        r.put("location", location.collect());
        r.put("sensors", sensors.collect());
        r.put("traffic", traffic.collect());
        r.put("traffic_generator", trafficGenerator.collect());
        r.put("profile", profile);
        r.put("compute", compute.collect(workload == null ? 0 : workload.workOps()));
        if (workload != null && workload.active()) r.put("workload", workload.collect(events));
        r.put("events", events.drain());

        writer.write(r);
        currentFilePath = writer.getCurrentFile().getAbsolutePath();
        updateLiveStatus(r);
    }

    @SuppressLint("MissingPermission")
    private void requestCellInfo() {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) return;
        tm.requestCellInfoUpdate(workerExecutor, new TelephonyManager.CellInfoCallback() {
            @Override
            public void onCellInfo(@NonNull List<CellInfo> cellInfo) {
                onCells(cellInfo, "request");
            }

            @Override
            public void onError(int errorCode, @Nullable Throwable detail) {
                JSONObject e = new JSONObject();
                try {
                    e.put("error_code", errorCode);
                    if (detail != null) e.put("detail", detail.toString());
                } catch (Exception ignored) {
                }
                events.add("cell_info_request_error", e);
            }
        });
    }

    private void onCells(List<CellInfo> list, String source) {
        if (!sessionActive || list == null) return;
        cells.update(list);
        String key = cells.servingKey();
        if (!Objects.equals(key, lastServingKey)) {
            JSONObject e = new JSONObject();
            try {
                e.put("from", lastServingKey == null ? JSONObject.NULL : lastServingKey);
                e.put("to", key == null ? JSONObject.NULL : key);
                e.put("source", source);
            } catch (Exception ignored) {
            }
            events.add("serving_cell_changed", e);
            lastServingKey = key;
        }
    }

    // =====================================================================================
    // Callbacki telefonii
    // =====================================================================================

    /** Wymaga READ_PHONE_STATE (+ lokalizacji dla CellInfo). Działa na każdej karcie SIM. */
    private class BasicCallback extends TelephonyCallback implements
            TelephonyCallback.ServiceStateListener,
            TelephonyCallback.SignalStrengthsListener,
            TelephonyCallback.CellInfoListener,
            TelephonyCallback.DisplayInfoListener,
            TelephonyCallback.DataConnectionStateListener,
            TelephonyCallback.DataActivityListener,
            TelephonyCallback.UserMobileDataStateListener,
            TelephonyCallback.CallStateListener,
            TelephonyCallback.ActiveDataSubscriptionIdListener {

        @Override
        public void onServiceStateChanged(@NonNull ServiceState state) {
            serviceState.update(state);
            String sig = serviceState.signature();
            if (!Objects.equals(sig, lastServiceSignature)) {
                lastServiceSignature = sig;
                try {
                    JSONObject e = serviceState.collect();
                    e.put("raw", serviceState.rawString());
                    events.add("service_state_changed", e);
                } catch (Exception ex) {
                    events.add("service_state_changed", errorJson(ex));
                }
            }
        }

        @Override
        public void onSignalStrengthsChanged(@NonNull SignalStrength s) {
            signal.update(s, "callback");
        }

        @Override
        public void onCellInfoChanged(@NonNull List<CellInfo> list) {
            onCells(list, "callback");
        }

        @Override
        public void onDisplayInfoChanged(@NonNull TelephonyDisplayInfo info) {
            dataConnection.updateDisplayInfo(info);
            JSONObject e = new JSONObject();
            try {
                e.put("network_type", info.getNetworkType());
                e.put("override_network_type", info.getOverrideNetworkType());
                e.put("is_roaming", info.isRoaming());
            } catch (Exception ignored) {
            }
            events.add("display_info_changed", e);
        }

        @Override
        public void onDataConnectionStateChanged(int state, int networkType) {
            dataConnection.updateDataState(state, networkType);
            JSONObject e = new JSONObject();
            try {
                e.put("state", state);
                e.put("network_type", networkType);
            } catch (Exception ignored) {
            }
            events.add("data_connection_state_changed", e);
        }

        @Override
        public void onDataActivity(int direction) {
            dataConnection.updateDataActivity(direction);
        }

        @Override
        public void onUserMobileDataStateChanged(boolean enabled) {
            dataConnection.updateUserMobileData(enabled);
            JSONObject e = new JSONObject();
            try {
                e.put("enabled", enabled);
            } catch (Exception ignored) {
            }
            events.add("user_mobile_data_changed", e);
        }

        @Override
        public void onCallStateChanged(int state) {
            dataConnection.updateCallState(state);
            JSONObject e = new JSONObject();
            try {
                e.put("state", state);
            } catch (Exception ignored) {
            }
            events.add("call_state_changed", e);
        }

        @Override
        public void onActiveDataSubscriptionIdChanged(int subId) {
            dataConnection.updateActiveDataSubId(subId);
        }
    }

    /**
     * Wymaga READ_PRECISE_PHONE_STATE lub uprawnień operatora (carrier privileges).
     * Na zwykłych kartach rejestracja kończy się SecurityException i jest pomijana.
     */
    private class PrivilegedCallback extends TelephonyCallback implements
            TelephonyCallback.PhysicalChannelConfigListener,
            TelephonyCallback.BarringInfoListener,
            TelephonyCallback.PreciseDataConnectionStateListener,
            TelephonyCallback.RegistrationFailedListener {

        @Override
        public void onPhysicalChannelConfigChanged(@NonNull List<PhysicalChannelConfig> configs) {
            privileged.update(configs);
        }

        @Override
        public void onBarringInfoChanged(@NonNull BarringInfo barringInfo) {
            privileged.update(barringInfo);
            JSONObject e = new JSONObject();
            try {
                e.put("barring_info", barringInfo.toString());
            } catch (Exception ignored) {
            }
            events.add("barring_info_changed", e);
        }

        @Override
        public void onPreciseDataConnectionStateChanged(@NonNull PreciseDataConnectionState state) {
            privileged.update(state);
            JSONObject e = new JSONObject();
            try {
                e.put("state", state.getState());
                e.put("network_type", state.getNetworkType());
                e.put("last_cause_code", state.getLastCauseCode());
            } catch (Exception ignored) {
            }
            events.add("precise_data_connection_changed", e);
        }

        @Override
        public void onRegistrationFailed(@NonNull CellIdentity cellIdentity, @NonNull String chosenPlmn,
                                         int domain, int causeCode, int additionalCauseCode) {
            try {
                events.add("registration_failed", PrivilegedCollector.registrationFailed(
                        cellIdentity, chosenPlmn, domain, causeCode, additionalCauseCode));
            } catch (Exception ex) {
                events.add("registration_failed", errorJson(ex));
            }
        }
    }

    private class CarrierCallback extends TelephonyCallback implements TelephonyCallback.CarrierNetworkListener {
        @Override
        public void onCarrierNetworkChange(boolean active) {
            dataConnection.updateCarrierNetworkChange(active);
            JSONObject e = new JSONObject();
            try {
                e.put("active", active);
            } catch (Exception ignored) {
            }
            events.add("carrier_network_change", e);
        }
    }

    private void registerTelephonyCallbacks() {
        basicCallback = (BasicCallback) tryRegister("basic", new BasicCallback());
        privilegedCallback = (PrivilegedCallback) tryRegister("privileged", new PrivilegedCallback());
        privileged.setRegistered(privilegedCallback != null);
        carrierCallback = (CarrierCallback) tryRegister("carrier_network", new CarrierCallback());
    }

    private TelephonyCallback tryRegister(String name, TelephonyCallback cb) {
        try {
            tm.registerTelephonyCallback(workerExecutor, cb);
            callbackStatus.put(name, "registered");
            return cb;
        } catch (SecurityException e) {
            try {
                callbackStatus.put(name, "denied: " + e.getMessage());
            } catch (Exception ignored) {
            }
            Log.w(TAG, "Callback " + name + " niedostępny: " + e.getMessage());
            return null;
        } catch (Exception e) {
            try {
                callbackStatus.put(name, "error: " + e);
            } catch (Exception ignored) {
            }
            return null;
        }
    }

    // =====================================================================================
    // UI / powiadomienie
    // =====================================================================================

    private void updateLiveStatus(JSONObject r) {
        StringBuilder sb = new StringBuilder();
        sb.append("Rekordy: ").append(writer.getRecords());
        JSONObject ss = r.optJSONObject("service_state");
        if (ss != null && ss.length() > 0) {
            sb.append("\nSieć: ").append(ss.optString("operator_alpha_long", "-"))
                    .append(" (").append(ss.optString("plmn", "-")).append(")")
                    .append(ss.optBoolean("roaming") ? " ROAMING" : "");
            JSONObject hidden = ss.optJSONObject("hidden");
            if (hidden != null && hidden.has("isEmergencyOnly")) {
                sb.append("  emergencyOnly=").append(hidden.optString("isEmergencyOnly"));
            }
        }
        JSONObject dc = r.optJSONObject("data_connection");
        if (dc != null) {
            sb.append("\nDane: state=").append(dc.optInt("data_state"))
                    .append(" override=").append(dc.optInt("override_network_type", -1));
        }
        org.json.JSONArray arr = r.optJSONArray("cells");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject c = arr.optJSONObject(i);
                if (c == null || !c.optBoolean("registered")) continue;
                sb.append("\nKomórka: ").append(c.optString("technology")).append(" ")
                        .append(c.optString("plmn")).append(" PCI ").append(c.opt("pci"));
                Object rsrp = c.has("ss_rsrp") ? c.opt("ss_rsrp") : c.opt("rsrp");
                sb.append(" RSRP ").append(rsrp)
                        .append(" (wiek ").append(c.optLong("cell_age_ms") / 1000).append(" s)");
            }
            sb.append("\nKomórek na liście: ").append(arr.length());
        }
        JSONObject meta = r.optJSONObject("device_state");
        if (meta != null) {
            sb.append("\nEkran: ").append(meta.optBoolean("screen_interactive") ? "ON" : "OFF");
        }
        if (workload != null && workload.active()) sb.append("\nObciążenie: ").append(workload.status());
        sb.append("\nProfil: ").append(profile);
        liveStatus = sb.toString();
    }

    private void maybeUpdateNotification() {
        long now = SystemClock.elapsedRealtime();
        if (now - lastNotificationElapsed < NOTIFICATION_UPDATE_MS) return;
        lastNotificationElapsed = now;
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) nm.notify(NOTIFICATION_ID, buildNotification("Rekordy: " + writer.getRecords()));
    }

    private static JSONObject errorJson(Exception e) {
        JSONObject o = new JSONObject();
        try {
            o.put("error", e.toString());
        } catch (Exception ignored) {
        }
        return o;
    }

    private void setupNotificationChannel() {
        NotificationChannel channel = new NotificationChannel(CHANNEL_ID, "Zbieranie danych sieci",
                NotificationManager.IMPORTANCE_LOW);
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) nm.createNotificationChannel(channel);
    }

    private Notification buildNotification(String text) {
        Intent stopIntent = new Intent(this, NetworkCollectionService.class).setAction(ACTION_STOP);
        PendingIntent stopPending = PendingIntent.getService(this, 0, stopIntent, PendingIntent.FLAG_IMMUTABLE);
        Intent openIntent = new Intent(this, FullNetworkActivity.class);
        PendingIntent openPending = PendingIntent.getActivity(this, 1, openIntent, PendingIntent.FLAG_IMMUTABLE);

        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle("Zbieranie danych 5G (v" + BuildConfig.VERSION_NAME + ")")
                .setContentText(text)
                .setSmallIcon(android.R.drawable.ic_menu_info_details)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(openPending)
                .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Zatrzymaj", stopPending)
                .build();
    }
}
