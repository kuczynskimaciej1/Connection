package com.example.connection;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.location.Location;
import android.location.LocationManager;
import android.net.TrafficStats;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.PowerManager;
import android.telephony.CellIdentityGsm;
import android.telephony.CellIdentityLte;
import android.telephony.CellIdentityNr;
import android.telephony.CellIdentityWcdma;
import android.telephony.CellInfo;
import android.telephony.CellInfoGsm;
import android.telephony.CellInfoLte;
import android.telephony.CellInfoNr;
import android.telephony.CellInfoWcdma;
import android.telephony.CellSignalStrengthGsm;
import android.telephony.CellSignalStrengthLte;
import android.telephony.CellSignalStrengthNr;
import android.telephony.CellSignalStrengthWcdma;
import android.telephony.TelephonyCallback;
import android.telephony.TelephonyDisplayInfo;
import android.telephony.TelephonyManager;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.ActivityCompat;
import androidx.core.app.NotificationCompat;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executor;

public class NetworkCollectionService extends Service {

    private static final String TAG = "NetworkService";
    private static final String CHANNEL_ID = "NetworkMonitorChannel";
    private static final int NOTIFICATION_ID = 1;
    private static final long POLL_INTERVAL_MS = 1000;

    private TelephonyManager telephonyManager;
    private LocationManager locationManager;
    private SensorManager sensorManager;
    private PowerManager.WakeLock wakeLock;
    private TelephonyCallback telephonyCallback;

    private HandlerThread workerThread;
    private Handler workerHandler;
    private Runnable pollerTask;

    private FileOutputStream fileOutputStream;
    private boolean isLogging = false;
    private int currentDisplayNetworkType = TelephonyManager.NETWORK_TYPE_UNKNOWN;

    private float currentLightLux = -1.0f;
    private long lastRxBytes = 0;
    private long lastTxBytes = 0;

    private static final long LOG_FILE_SIZE_LIMIT = 10 * 1024 * 1024; // 10 MB
    private File currentLogFile; // Przechowujmy referencję do aktualnego pliku

    private Integer hiddenCsiRsrp = null;
    private Integer hiddenCsiRsrq = null;
    private Integer hiddenCsiSinr = null;

    private final SensorEventListener lightListener = new SensorEventListener() {
        @Override
        public void onSensorChanged(SensorEvent event) {
            currentLightLux = event.values[0];
        }
        @Override
        public void onAccuracyChanged(Sensor sensor, int accuracy) { }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        Log.d(TAG, "Inicjalizacja kombajnu pomiarowego...");

        setupNotificationChannel();
        setupPowerManagement();
        setupThreads();
        setupSystemServices();
        setupLogFile();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && "STOP".equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }

        startForeground(NOTIFICATION_ID, buildNotification());

        if (!isLogging) {
            registerCallbacks();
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
        if (sensorManager != null) sensorManager.unregisterListener(lightListener);
        if (telephonyCallback != null) telephonyManager.unregisterTelephonyCallback(telephonyCallback);
        if (workerThread != null) workerThread.quitSafely();

        if (wakeLock != null && wakeLock.isHeld()) {
            wakeLock.release();
        }

        try {
            if (fileOutputStream != null) fileOutputStream.close();
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void setupNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    "Network Data Harvester",
                    NotificationManager.IMPORTANCE_LOW
            );
            getSystemService(NotificationManager.class).createNotificationChannel(channel);
        }
    }

    private void setupPowerManagement() {
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "NetworkCollectionService::Wakelock");
        wakeLock.acquire();
    }

    private void setupThreads() {
        workerThread = new HandlerThread("NetworkCollectorWorker");
        workerThread.start();
        workerHandler = new Handler(workerThread.getLooper());
    }

    private void setupSystemServices() {
        telephonyManager = (TelephonyManager) getSystemService(Context.TELEPHONY_SERVICE);
        locationManager = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
        sensorManager = (SensorManager) getSystemService(Context.SENSOR_SERVICE);

        if (sensorManager != null) {
            Sensor lightSensor = sensorManager.getDefaultSensor(Sensor.TYPE_LIGHT);
            if (lightSensor != null) {
                // 0 na końcu wymusza natychmiastowe przerwanie (interrupt) i wyłącza buforowanie sprzętowe
                sensorManager.registerListener(lightListener, lightSensor, SensorManager.SENSOR_DELAY_NORMAL, 0);
            }
        }

        lastRxBytes = TrafficStats.getMobileRxBytes();
        lastTxBytes = TrafficStats.getMobileTxBytes();
    }

    private void setupLogFile() {
        try {
            File dir = getExternalFilesDir(null);
            if (dir == null) return;

            // Jeśli plik już istnieje i przekroczył limit, zmień nazwę / utwórz nowy
            if (currentLogFile != null && currentLogFile.exists() && currentLogFile.length() > LOG_FILE_SIZE_LIMIT) {
                try {
                    if (fileOutputStream != null) fileOutputStream.close();
                } catch (IOException e) {
                    Log.e(TAG, "Błąd zamykania starego strumienia", e);
                }
                // Opcjonalnie: Możesz tu dodać logikę archiwizacji (np. kompresja zip)
                Log.d(TAG, "Limit pliku osiągnięty. Tworzenie nowego logu.");
            }

            String filename = "telemetry_" + System.currentTimeMillis() + ".jsonl";
            currentLogFile = new File(dir, filename);
            fileOutputStream = new FileOutputStream(currentLogFile, true);

            Log.d(TAG, "Zapisuję logi do: " + currentLogFile.getAbsolutePath());
        } catch (IOException e) {
            Log.e(TAG, "Błąd tworzenia pliku logów", e);
        }
    }

    private void registerCallbacks() {
        if (!hasPermissions()) return;

        telephonyCallback = new MyTelephonyCallback();
        Executor serviceExecutor = command -> {
            if (workerHandler != null) workerHandler.post(command);
        };
        telephonyManager.registerTelephonyCallback(serviceExecutor, telephonyCallback);
    }

    private void startActivePolling() {
        pollerTask = new Runnable() {
            @Override
            public void run() {
                forceModemUpdate();
                if (workerHandler != null) {
                    workerHandler.postDelayed(this, POLL_INTERVAL_MS);
                }
            }
        };
        workerHandler.post(pollerTask);
    }

    private void forceModemUpdate() {
        if (!hasPermissions()) return;

        Executor executor = command -> {
            if (workerHandler != null) workerHandler.post(command);
        };

        try {
            if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                // TODO: Consider calling
                //    ActivityCompat#requestPermissions
                // here to request the missing permissions, and then overriding
                //   public void onRequestPermissionsResult(int requestCode, String[] permissions,
                //                                          int[] grantResults)
                // to handle the case where the user grants the permission. See the documentation
                // for ActivityCompat#requestPermissions for more details.
                return;
            }
            telephonyManager.requestCellInfoUpdate(executor, new TelephonyManager.CellInfoCallback() {
                @Override
                public void onCellInfo(@NonNull List<CellInfo> cellInfo) {
                    processAndSaveData(cellInfo, "ActivePoll");
                }
                @Override
                public void onError(int errorCode, @Nullable Throwable detail) {
                    Log.w(TAG, "Błąd modemu: " + errorCode);
                }
            });
        } catch (Exception e) {
            Log.e(TAG, "Wyjątek przy requestCellInfoUpdate", e);
        }
    }

    private void processAndSaveData(List<CellInfo> cellInfoList, String trigger) {
        if (!hasPermissions()) return;

        try {
            JSONObject json = new JSONObject();
            long now = System.currentTimeMillis();

            json.put("timestamp_epoch", now);
            json.put("timestamp_human", new SimpleDateFormat("HH:mm:ss.SSS", Locale.getDefault()).format(new Date(now)));
            json.put("trigger", trigger);

            gatherGlobalTelemetry(json);

            if (cellInfoList != null) {
                processCells(cellInfoList, json, now);
            }

            writeToJsonFile(json);

        } catch (Exception e) {
            Log.e(TAG, "Błąd w pętli przetwarzania danych", e);
        }
    }

    @android.annotation.SuppressLint("MissingPermission")
    private void gatherGlobalTelemetry(JSONObject json) throws JSONException {
        // --- Zasilanie i Temperatura ---
        BatteryManager bm = (BatteryManager) getSystemService(BATTERY_SERVICE);
        if (bm != null) {
            json.put("battery_level", bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY));
        }

        Intent batteryStatus = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (batteryStatus != null) {
            int tempDeciCelsius = batteryStatus.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1);
            json.put("device_temp_celsius", tempDeciCelsius > 0 ? (tempDeciCelsius / 10.0f) : JSONObject.NULL);
        } else {
            json.put("device_temp_celsius", JSONObject.NULL);
        }

        // --- Globalne stany sieciowe ---
        json.put("network_type_raw", telephonyManager.getDataNetworkType());
        json.put("network_type_refined", getRefinedNetworkType(telephonyManager.getDataNetworkType(), currentDisplayNetworkType));
        json.put("is_5g_nsa", currentDisplayNetworkType == TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_NSA);
        json.put("is_roaming", telephonyManager.isNetworkRoaming());
        json.put("operator_name", telephonyManager.getNetworkOperatorName());
        json.put("sim_operator", telephonyManager.getSimOperatorName());

        // --- Sensory i Lokacja ---
        json.put("light_lux", currentLightLux);

        Location loc = locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER);
        if (loc == null) loc = locationManager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER);

        if (loc != null) {
            json.put("speed_kmh", loc.getSpeed() * 3.6);
            json.put("gps_lat", loc.getLatitude());
            json.put("gps_lng", loc.getLongitude());
            json.put("gps_acc", loc.getAccuracy());
        } else {
            json.put("speed_kmh", JSONObject.NULL);
            json.put("gps_lat", JSONObject.NULL);
            json.put("gps_lng", JSONObject.NULL);
            json.put("gps_acc", JSONObject.NULL);
        }

        // --- Ruch sieciowy ---
        long currentRx = TrafficStats.getMobileRxBytes();
        long currentTx = TrafficStats.getMobileTxBytes();

        long deltaRx = (currentRx != TrafficStats.UNSUPPORTED && currentRx >= lastRxBytes) ? (currentRx - lastRxBytes) : 0;
        long deltaTx = (currentTx != TrafficStats.UNSUPPORTED && currentTx >= lastTxBytes) ? (currentTx - lastTxBytes) : 0;

        json.put("traffic_rx_bytes", deltaRx);
        json.put("traffic_tx_bytes", deltaTx);

        json.put("hidden_5g_csi_rsrp", hiddenCsiRsrp == null ? JSONObject.NULL : hiddenCsiRsrp);
        json.put("hidden_5g_csi_rsrq", hiddenCsiRsrq == null ? JSONObject.NULL : hiddenCsiRsrq);
        json.put("hidden_5g_csi_sinr", hiddenCsiSinr == null ? JSONObject.NULL : hiddenCsiSinr);

        lastRxBytes = currentRx != TrafficStats.UNSUPPORTED ? currentRx : lastRxBytes;
        lastTxBytes = currentTx != TrafficStats.UNSUPPORTED ? currentTx : lastTxBytes;
    }

    private void processCells(List<CellInfo> cellInfoList, JSONObject json, long now) throws JSONException {
        org.json.JSONArray cellsArray = new org.json.JSONArray();

        for (CellInfo cell : cellInfoList) {
            JSONObject cellData = new JSONObject();

            // Ujednolicenie schematu - wypełniamy wszystkie możliwe klucze nullami
            preFillUnifiedKeys(cellData);

            cellData.put("is_registered", cell.isRegistered());
            cellData.put("timestamp", now);

            if (cell instanceof CellInfoNr) {
                CellInfoNr nr = (CellInfoNr) cell;
                CellSignalStrengthNr sig = (CellSignalStrengthNr) nr.getCellSignalStrength();
                cellData.put("type", "5G_NR");

                if (nr.getCellIdentity() instanceof CellIdentityNr) {
                    CellIdentityNr id = (CellIdentityNr) nr.getCellIdentity();
                    putSafe(cellData, "pci", id.getPci());
                    putSafe(cellData, "earfcn", id.getNrarfcn());
                    putSafe(cellData, "nci", (int) id.getNci());
                    putSafe(cellData, "tac", id.getTac());
                    cellData.put("mcc", id.getMccString() != null ? id.getMccString() : JSONObject.NULL);
                    cellData.put("mnc", id.getMncString() != null ? id.getMncString() : JSONObject.NULL);
                }

                putSafe(cellData, "rsrp", sig.getSsRsrp());
                putSafe(cellData, "rsrq", sig.getSsRsrq());
                putSafe(cellData, "sinr", sig.getSsSinr());
                putSafe(cellData, "csi_rsrp", sig.getCsiRsrp());
                putSafe(cellData, "csi_rsrq", sig.getCsiRsrq());
                putSafe(cellData, "csi_sinr", sig.getCsiSinr());
            }
            else if (cell instanceof CellInfoLte) {
                CellInfoLte lte = (CellInfoLte) cell;
                CellIdentityLte id = lte.getCellIdentity();
                CellSignalStrengthLte sig = lte.getCellSignalStrength();
                cellData.put("type", "LTE");

                putSafe(cellData, "pci", id.getPci());
                putSafe(cellData, "earfcn", id.getEarfcn());
                putSafe(cellData, "tac", id.getTac());

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    putSafe(cellData, "bandwidth", id.getBandwidth());
                    cellData.put("mcc", id.getMccString() != null ? id.getMccString() : JSONObject.NULL);
                    cellData.put("mnc", id.getMncString() != null ? id.getMncString() : JSONObject.NULL);
                }

                putSafe(cellData, "rsrp", sig.getRsrp());
                putSafe(cellData, "rsrq", sig.getRsrq());
                putSafe(cellData, "rssnr", sig.getRssnr());
                putSafe(cellData, "cqi", sig.getCqi());
                putSafe(cellData, "timing_advance", sig.getTimingAdvance());

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    putSafe(cellData, "rssi", sig.getRssi());
                }
            }
            else if (cell instanceof CellInfoWcdma) {
                CellInfoWcdma wcdma = (CellInfoWcdma) cell;
                CellSignalStrengthWcdma sig = wcdma.getCellSignalStrength();
                cellData.put("type", "3G_WCDMA");
                putSafe(cellData, "pci", wcdma.getCellIdentity().getPsc());
                putSafe(cellData, "earfcn", wcdma.getCellIdentity().getUarfcn());
                putSafe(cellData, "rsrp", sig.getDbm()); // Fallback do dBm
            }
            else if (cell instanceof CellInfoGsm) {
                CellInfoGsm gsm = (CellInfoGsm) cell;
                CellSignalStrengthGsm sig = gsm.getCellSignalStrength();
                cellData.put("type", "2G_GSM");
                putSafe(cellData, "pci", gsm.getCellIdentity().getCid());
                putSafe(cellData, "earfcn", gsm.getCellIdentity().getArfcn());
                putSafe(cellData, "rsrp", sig.getDbm()); // Fallback do dBm
            }

            cellsArray.put(cellData);
        }
        json.put("cells", cellsArray);
    }

    /**
     * Zapewnia, że plik JSON będzie zawsze miał ten sam format kluczy dla ułatwienia analizy.
     */
    private void preFillUnifiedKeys(JSONObject cellData) throws JSONException {
        String[] allKeys = {
                "type", "pci", "earfcn", "nci", "tac", "mcc", "mnc", "bandwidth",
                "rsrp", "rsrq", "sinr", "rssnr", "rssi", "cqi", "timing_advance",
                "csi_rsrp", "csi_rsrq", "csi_sinr"
        };
        for (String key : allKeys) {
            cellData.put(key, JSONObject.NULL);
        }
    }

    private void writeToJsonFile(JSONObject json) throws IOException {
        // Sprawdź czy plik nie jest za duży przed zapisem
        if (currentLogFile != null && currentLogFile.length() > LOG_FILE_SIZE_LIMIT) {
            setupLogFile(); // Utwórz nowy plik
        }

        if (fileOutputStream != null) {
            fileOutputStream.write((json.toString() + "\n").getBytes());
            fileOutputStream.flush();
        }
    }

    private boolean hasPermissions() {
        return ActivityCompat.checkSelfPermission(this, android.Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED &&
                ActivityCompat.checkSelfPermission(this, android.Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    private void putSafe(JSONObject json, String key, int value) throws JSONException {
        if (value == Integer.MAX_VALUE || value == 2147483647) {
            json.put(key, JSONObject.NULL);
        } else {
            json.put(key, value);
        }
    }

    private String getRefinedNetworkType(int rawType, int overrideType) {
        if (rawType == TelephonyManager.NETWORK_TYPE_LTE) {
            if (overrideType == TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_NSA) return "5G_NSA";
            if (overrideType == TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_ADVANCED) return "5G_MMWAVE";
        }
        if (rawType == TelephonyManager.NETWORK_TYPE_NR) return "5G_SA";
        return "OTHER";
    }

    private Notification buildNotification() {
        Intent stopIntent = new Intent(this, NetworkCollectionService.class);
        stopIntent.setAction("STOP");
        PendingIntent stopPendingIntent = PendingIntent.getService(this, 0, stopIntent, PendingIntent.FLAG_IMMUTABLE);

        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle("Data Harvester")
                .setContentText("Agresywne zbieranie danych telemetrycznych...")
                .setSmallIcon(android.R.drawable.ic_menu_info_details)
                .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Zatrzymaj", stopPendingIntent)
                .build();
    }

    private class MyTelephonyCallback extends TelephonyCallback implements
            TelephonyCallback.DisplayInfoListener,
            TelephonyCallback.SignalStrengthsListener { // <-- DODANE

        @Override
        public void onDisplayInfoChanged(@NonNull TelephonyDisplayInfo displayInfo) {
            currentDisplayNetworkType = displayInfo.getOverrideNetworkType();
        }

        // <-- NOWA METODA -->
        @Override
        public void onSignalStrengthsChanged(@NonNull android.telephony.SignalStrength signalStrength) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                boolean found5G = false;
                for (android.telephony.CellSignalStrength css : signalStrength.getCellSignalStrengths()) {
                    if (css instanceof android.telephony.CellSignalStrengthNr) {
                        android.telephony.CellSignalStrengthNr nrSig = (android.telephony.CellSignalStrengthNr) css;

                        hiddenCsiRsrp = nrSig.getCsiRsrp() != 2147483647 ? nrSig.getCsiRsrp() : null;
                        hiddenCsiRsrq = nrSig.getCsiRsrq() != 2147483647 ? nrSig.getCsiRsrq() : null;
                        hiddenCsiSinr = nrSig.getCsiSinr() != 2147483647 ? nrSig.getCsiSinr() : null;
                        found5G = true;
                    }
                }
                // Resetuj, jeśli modem zgubił 5G
                if (!found5G) {
                    hiddenCsiRsrp = null;
                    hiddenCsiRsrq = null;
                    hiddenCsiSinr = null;
                }
            }
        }
    }
}