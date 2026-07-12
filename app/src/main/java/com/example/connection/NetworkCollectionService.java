package com.example.connection;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.PowerManager;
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
import java.io.FileOutputStream;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class NetworkCollectionService extends Service {

    private static final String TAG = "NetworkService";
    private static final String CHANNEL_ID = "NetworkMonitorChannel";
    private static final int NOTIFICATION_ID = 1;
    private static final long POLL_INTERVAL_MS = 1000;
    private static final long LOG_FILE_SIZE_LIMIT = 10 * 1024 * 1024; // 10 MB

    private PowerManager.WakeLock wakeLock;
    private TelephonyManager telephonyManager;
    private ConnectivityManager connectivityManager;
    private FileOutputStream fileOutputStream;
    private File currentLogFile;
    private boolean isLogging = false;

    // Zmienne globalne i stany 5G
    private int currentDisplayNetworkType = TelephonyManager.NETWORK_TYPE_UNKNOWN;
    private Integer hiddenCsiRsrp = null;
    private Integer hiddenCsiRsrq = null;
    private Integer hiddenCsiSinr = null;

    // Collectory
    private DeviceCollector deviceCollector;
    private BatteryCollector batteryCollector;
    private LocationCollector locationCollector;
    private SensorCollector sensorCollector;
    private ConnectivityCollector connectivityCollector;
    private ServiceStateCollector serviceStateCollector;
    private CellInfoCollector cellInfoCollector;
    private PhysicalChannelCollector physicalChannelCollector;
    private DataConnectionCollector dataConnectionCollector;
    private RegistrationFailedCollector registrationFailedCollector;
    private TrafficCollector trafficCollector;
    private TelemetrySnapshot telemetrySnapshot;

    // Niezależne obiekty nasłuchujące
    private BasicCallback basicTelephonyCallback;
    private PrivilegedCallback privilegedTelephonyCallback;

    private HandlerThread workerThread;
    private Handler workerHandler;
    private Runnable pollerTask;

    @Override
    public void onCreate() {
        super.onCreate();
        Log.d(TAG, "Inicjalizacja dyrygenta pomiarowego...");

        setupNotificationChannel();
        setupPowerManagement();
        setupThreads();

        telephonyManager = (TelephonyManager) getSystemService(Context.TELEPHONY_SERVICE);
        connectivityManager = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);

        initializeCollectors();
        setupLogFile();
    }

    private void initializeCollectors() {
        deviceCollector = new DeviceCollector();
        batteryCollector = new BatteryCollector(this);
        locationCollector = new LocationCollector(this);
        sensorCollector = new SensorCollector(this);
        connectivityCollector = new ConnectivityCollector(connectivityManager);
        serviceStateCollector = new ServiceStateCollector();
        cellInfoCollector = new CellInfoCollector();
        physicalChannelCollector = new PhysicalChannelCollector();
        dataConnectionCollector = new DataConnectionCollector();
        registrationFailedCollector = new RegistrationFailedCollector();
        trafficCollector = new TrafficCollector();

        telemetrySnapshot = new TelemetrySnapshot(
                deviceCollector, batteryCollector, locationCollector, sensorCollector,
                connectivityCollector, serviceStateCollector, cellInfoCollector,
                physicalChannelCollector, dataConnectionCollector, registrationFailedCollector,
                trafficCollector
        );
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && "STOP".equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }

        startForeground(NOTIFICATION_ID, buildNotification());

        if (!isLogging) {
            sensorCollector.start();
            locationCollector.start();
            registerTelephonyCallbacks();
            startActivePolling();
            isLogging = true;
        }

        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        Log.d(TAG, "Zatrzymywanie serwisu...");

        if (workerHandler != null && pollerTask != null) workerHandler.removeCallbacks(pollerTask);
        if (sensorCollector != null) sensorCollector.stop();

        // Bezpieczne odłączanie obu Listenerów
        if (telephonyManager != null) {
            if (basicTelephonyCallback != null) telephonyManager.unregisterTelephonyCallback(basicTelephonyCallback);
            if (privilegedTelephonyCallback != null) telephonyManager.unregisterTelephonyCallback(privilegedTelephonyCallback);
        }

        if (workerThread != null) workerThread.quitSafely();
        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();

        try {
            if (fileOutputStream != null) fileOutputStream.close();
        } catch (IOException e) {
            Log.e(TAG, "Błąd zamykania pliku", e);
        }
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) { return null; }

    // ========================================================================
    // WEWNĘTRZNE KLASY NASŁUCHUJĄCE (Zastępują FullTelephonyCallback)
    // ========================================================================

    // 1. Podstawowy zestaw parametrów - dostępny dla każdej karty SIM bez roota
    private class BasicCallback extends TelephonyCallback implements
            TelephonyCallback.ServiceStateListener,
            TelephonyCallback.SignalStrengthsListener,
            TelephonyCallback.CellInfoListener,
            TelephonyCallback.DisplayInfoListener,
            TelephonyCallback.DataConnectionStateListener,
            TelephonyCallback.DataActivityListener {

        @Override public void onServiceStateChanged(@NonNull ServiceState serviceState) { serviceStateCollector.update(serviceState); }
        @Override public void onCellInfoChanged(@NonNull List<CellInfo> cellInfo) { cellInfoCollector.update(cellInfo); }
        @Override public void onDataConnectionStateChanged(int state, int networkType) { dataConnectionCollector.updateDataState(state, networkType); }
        @Override public void onDataActivity(int direction) { dataConnectionCollector.updateDataActivity(direction); }

        @Override public void onDisplayInfoChanged(@NonNull TelephonyDisplayInfo info) {
            currentDisplayNetworkType = info.getOverrideNetworkType();
            dataConnectionCollector.updateDisplayInfo(info);
        }

        @Override public void onSignalStrengthsChanged(@NonNull SignalStrength signalStrength) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                boolean found5G = false;
                for (android.telephony.CellSignalStrength css : signalStrength.getCellSignalStrengths()) {
                    if (css instanceof android.telephony.CellSignalStrengthNr) {
                        android.telephony.CellSignalStrengthNr nrSig = (android.telephony.CellSignalStrengthNr) css;
                        hiddenCsiRsrp = nrSig.getCsiRsrp() != Integer.MAX_VALUE ? nrSig.getCsiRsrp() : null;
                        hiddenCsiRsrq = nrSig.getCsiRsrq() != Integer.MAX_VALUE ? nrSig.getCsiRsrq() : null;
                        hiddenCsiSinr = nrSig.getCsiSinr() != Integer.MAX_VALUE ? nrSig.getCsiSinr() : null;
                        found5G = true;
                    }
                }
                if (!found5G) {
                    hiddenCsiRsrp = null; hiddenCsiRsrq = null; hiddenCsiSinr = null;
                }
            }
        }
    }

    // 2. Zaawansowany zestaw PHY - Wymaga uprawnień Operatora (Carrier Privileges) lub roota
    private class PrivilegedCallback extends TelephonyCallback implements
            TelephonyCallback.PreciseDataConnectionStateListener,
            TelephonyCallback.PhysicalChannelConfigListener,
            TelephonyCallback.BarringInfoListener,
            TelephonyCallback.RegistrationFailedListener {

        @Override public void onPreciseDataConnectionStateChanged(@NonNull PreciseDataConnectionState state) { dataConnectionCollector.updatePreciseState(state); }
        @Override public void onPhysicalChannelConfigChanged(@NonNull List<PhysicalChannelConfig> configs) { physicalChannelCollector.update(configs); }
        @Override public void onBarringInfoChanged(@NonNull BarringInfo barringInfo) { physicalChannelCollector.update(barringInfo); }

        @Override public void onRegistrationFailed(@NonNull CellIdentity cellIdentity, @NonNull String chosenPlmn, int domain, int causeCode, int additionalCauseCode) {
            registrationFailedCollector.update(cellIdentity, chosenPlmn, domain, causeCode, additionalCauseCode);
        }
    }

    private void registerTelephonyCallbacks() {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) return;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {

            // Rejestracja klasycznego nasłuchu
            basicTelephonyCallback = new BasicCallback();
            telephonyManager.registerTelephonyCallback(getMainExecutor(), basicTelephonyCallback);

            // Rejestracja ukrytych parametrów PHY z łagodnym opadaniem
            privilegedTelephonyCallback = new PrivilegedCallback();
            try {
                telephonyManager.registerTelephonyCallback(getMainExecutor(), privilegedTelephonyCallback);
                Log.i(TAG, "API Operatora odblokowane. Pobieram dane PHY.");
            } catch (SecurityException e) {
                Log.w(TAG, "Brak uprawnień Operatora (Carrier Privileges). Zablokowano dostęp do PhysicalChannelConfig i PreciseData.");
                // Moduł PrivilegedCallback zostanie po prostu zignorowany, a reszta kombajnu pobierze dane dalej.
            }
        }
    }

    // ========================================================================
    // KONIEC MODUŁÓW NASŁUCHUJĄCYCH
    // ========================================================================

    private void startActivePolling() {
        pollerTask = new Runnable() {
            @Override
            public void run() {
                forceCellInfoUpdateAndSave();
                workerHandler.postDelayed(this, POLL_INTERVAL_MS);
            }
        };
        workerHandler.post(pollerTask);
    }

    private void forceCellInfoUpdateAndSave() {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            saveSnapshotToDisk("ActivePoll_NoLocationPerm");
            return;
        }

        telephonyManager.requestCellInfoUpdate(getMainExecutor(), new TelephonyManager.CellInfoCallback() {
            @Override public void onCellInfo(@NonNull List<CellInfo> cellInfo) {
                cellInfoCollector.update(cellInfo);
                saveSnapshotToDisk("ActivePoll");
            }
            @Override public void onError(int errorCode, @Nullable Throwable detail) {
                saveSnapshotToDisk("ActivePoll_Error_" + errorCode);
            }
        });
    }

    private void saveSnapshotToDisk(String trigger) {
        try {
            JSONObject snapshotJson = telemetrySnapshot.collect();
            long now = System.currentTimeMillis();

            snapshotJson.put("timestamp_epoch", now);
            snapshotJson.put("timestamp_human", new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.getDefault()).format(new Date(now)));
            snapshotJson.put("trigger", trigger);

            snapshotJson.put("display_network_type", currentDisplayNetworkType);
            snapshotJson.put("hidden_5g_csi_rsrp", hiddenCsiRsrp != null ? hiddenCsiRsrp : JSONObject.NULL);
            snapshotJson.put("hidden_5g_csi_rsrq", hiddenCsiRsrq != null ? hiddenCsiRsrq : JSONObject.NULL);
            snapshotJson.put("hidden_5g_csi_sinr", hiddenCsiSinr != null ? hiddenCsiSinr : JSONObject.NULL);

            writeToJsonFile(snapshotJson);
        } catch (Exception e) {
            Log.e(TAG, "Błąd zapisu zrzutu", e);
        }
    }

    private void setupLogFile() {
        try {
            File dir = getExternalFilesDir(null);
            if (dir == null) return;
            if (currentLogFile != null && currentLogFile.exists() && currentLogFile.length() > LOG_FILE_SIZE_LIMIT) {
                if (fileOutputStream != null) fileOutputStream.close();
            }
            String filename = "telemetry_v2_" + System.currentTimeMillis() + ".jsonl";
            currentLogFile = new File(dir, filename);
            fileOutputStream = new FileOutputStream(currentLogFile, true);
        } catch (IOException e) {
            Log.e(TAG, "Błąd logów", e);
        }
    }

    private void writeToJsonFile(JSONObject json) throws IOException {
        if (currentLogFile != null && currentLogFile.length() > LOG_FILE_SIZE_LIMIT) setupLogFile();
        if (fileOutputStream != null) {
            fileOutputStream.write((json.toString() + "\n").getBytes());
            fileOutputStream.flush();
        }
    }

    private void setupThreads() {
        workerThread = new HandlerThread("NetworkCollectorWorker");
        workerThread.start();
        workerHandler = new Handler(workerThread.getLooper());
    }

    private void setupPowerManagement() {
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        if (pm != null) {
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "NetworkCollectionService::Wakelock");
            wakeLock.acquire();
        }
    }

    private void setupNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(CHANNEL_ID, "Data Harvester", NotificationManager.IMPORTANCE_LOW);
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) nm.createNotificationChannel(channel);
        }
    }

    private Notification buildNotification() {
        Intent stopIntent = new Intent(this, NetworkCollectionService.class);
        stopIntent.setAction("STOP");
        PendingIntent stopPendingIntent = PendingIntent.getService(this, 0, stopIntent, PendingIntent.FLAG_IMMUTABLE);

        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle("Telemetry Harvester V2")
                .setContentText("Zbieranie pełnych danych w toku...")
                .setSmallIcon(android.R.drawable.ic_menu_info_details)
                .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Zatrzymaj", stopPendingIntent)
                .build();
    }
}