package com.example.connection;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.os.BatteryManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.telephony.TelephonyManager;
import android.view.WindowManager;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.Spinner;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;

import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;

public class FullNetworkActivity extends AppCompatActivity {

    private static final int PERMISSION_REQUEST_CODE = 101;
    private static final long REFRESH_MS = 1000;

    private TextView statusText, environmentText, certText, trafficEstimateText;
    private Button batteryButton;
    private EditText labelEdit, noteEdit;
    private CheckBox latencyCheck, downloadCheck;
    private EditText hostEdit, portEdit, latencyIntervalEdit, urlEdit, downloadIntervalEdit, downloadMaxEdit, downloadMaxMbEdit, budgetEdit;
    // 2026-11-08: sonda UL, profil, scenariusz i klient FL (ujednolicenie z FmlPhone)
    private CheckBox uploadCheck, flCellularCheck;
    private EditText uploadUrlEdit, uploadIntervalEdit, uploadSizesEdit, uploadMaxEdit, modeEdit, flUrlEdit, flTokenEdit, flThreadsEdit;
    private Spinner profileSpinner, protocolSpinner;
    private static final String[] PROFILES = {"teren", "energia", "fl"};
    private static final String[] PROTOCOLS = {"none", "rest", "load", "throttle", "noservice", "flower"};

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable refresher = new Runnable() {
        @Override
        public void run() {
            refresh();
            handler.postDelayed(this, REFRESH_MS);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        statusText = findViewById(R.id.statusText);
        environmentText = findViewById(R.id.environmentText);
        certText = findViewById(R.id.certText);
        labelEdit = findViewById(R.id.labelEdit);
        noteEdit = findViewById(R.id.noteEdit);
        latencyCheck = findViewById(R.id.latencyCheck);
        downloadCheck = findViewById(R.id.downloadCheck);
        hostEdit = findViewById(R.id.hostEdit);
        portEdit = findViewById(R.id.portEdit);
        latencyIntervalEdit = findViewById(R.id.latencyIntervalEdit);
        urlEdit = findViewById(R.id.urlEdit);
        downloadIntervalEdit = findViewById(R.id.downloadIntervalEdit);
        downloadMaxEdit = findViewById(R.id.downloadMaxEdit);
        downloadMaxMbEdit = findViewById(R.id.downloadMaxMbEdit);
        budgetEdit = findViewById(R.id.budgetEdit);
        trafficEstimateText = findViewById(R.id.trafficEstimateText);
        uploadCheck = findViewById(R.id.uploadCheck);
        uploadUrlEdit = findViewById(R.id.uploadUrlEdit);
        uploadIntervalEdit = findViewById(R.id.uploadIntervalEdit);
        uploadSizesEdit = findViewById(R.id.uploadSizesEdit);
        uploadMaxEdit = findViewById(R.id.uploadMaxEdit);
        profileSpinner = findViewById(R.id.profileSpinner);
        protocolSpinner = findViewById(R.id.protocolSpinner);
        modeEdit = findViewById(R.id.modeEdit);
        flUrlEdit = findViewById(R.id.flUrlEdit);
        flTokenEdit = findViewById(R.id.flTokenEdit);
        flThreadsEdit = findViewById(R.id.flThreadsEdit);
        flCellularCheck = findViewById(R.id.flCellularCheck);
        profileSpinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, PROFILES));
        protocolSpinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, PROTOCOLS));

        loadSettings();

        Button startButton = findViewById(R.id.startButton);
        Button stopButton = findViewById(R.id.stopButton);
        Button shareButton = findViewById(R.id.shareButton);
        batteryButton = findViewById(R.id.batteryButton);

        startButton.setOnClickListener(v -> onStartClicked());
        stopButton.setOnClickListener(v -> stopNetworkService());
        shareButton.setOnClickListener(v -> shareSessions());
        batteryButton.setOnClickListener(v -> toggleBatteryOptimization());
        findViewById(R.id.presetKeepButton).setOnClickListener(v -> applyPreset(TrafficGenerator.Config.keepConnected5g()));
        findViewById(R.id.presetOffButton).setOnClickListener(v -> applyPreset(TrafficGenerator.Config.off()));
        findViewById(R.id.presetFieldButton).setOnClickListener(v -> {
            TrafficGenerator.Config c = TrafficGenerator.Config.fieldFl();
            String fl = flUrlEdit.getText().toString().trim().replaceAll("/+$", "");
            if (!fl.isEmpty()) c.uploadUrl = fl + "/probe";
            applyPreset(c);
        });

        // Uruchomienie z adb (jak w FmlPhone): am start -n com.example.connection/.FullNetworkActivity
        //   --es profile energia --es protocol load --es label Rozowy --el seed 1 [--es url … --es token … --es net cellular]
        // Tylko w buildzie debug (adb): aktywność jest eksportowana, więc w wydaniu inne aplikacje nie mogą
        // uruchomić sesji ani zmienić adresu serwera FL.
        Intent i = getIntent();
        if (BuildConfig.DEBUG && i != null && i.hasExtra("profile")) {
            if (i.hasExtra("label")) labelEdit.setText(i.getStringExtra("label"));
            if (i.hasExtra("note")) noteEdit.setText(i.getStringExtra("note"));
            select(profileSpinner, PROFILES, i.getStringExtra("profile"));
            if (i.hasExtra("protocol")) select(protocolSpinner, PROTOCOLS, i.getStringExtra("protocol"));
            if (i.hasExtra("mode")) modeEdit.setText(i.getStringExtra("mode"));
            if (i.hasExtra("url")) flUrlEdit.setText(i.getStringExtra("url"));
            if (i.hasExtra("token")) flTokenEdit.setText(i.getStringExtra("token"));
            // Nowy adres bez tokenu: nie wysyłać zapisanego tokenu na adres podany z zewnątrz
            else if (i.hasExtra("url")) flTokenEdit.setText("");
            if (i.hasExtra("threads")) flThreadsEdit.setText(String.valueOf(i.getIntExtra("threads", 0)));
            if (i.hasExtra("net")) flCellularCheck.setChecked("cellular".equals(i.getStringExtra("net")));
            launchSeed = i.getLongExtra("seed", 0);
            onStartClicked();
        }

        certText.setText("SHA-256 certyfikatu (reguła ARA-M dla karty programowalnej):\n"
                + AppInfo.signingCertSha256(this));
    }

    @Override
    protected void onResume() {
        super.onResume();
        handler.post(refresher);
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(refresher);
        saveSettings();
    }

    private void onStartClicked() {
        saveSettings();
        if (CollectorSettings.getLabel(this).isEmpty()) {
            Toast.makeText(this, "Podaj etykietę telefonu (nazwa pliku i nagłówek sesji).", Toast.LENGTH_LONG).show();
            return;
        }
        if (!checkPermissions()) {
            ActivityCompat.requestPermissions(this, AppInfo.REQUIRED_PERMISSIONS, PERMISSION_REQUEST_CODE);
            return;
        }
        if (NetworkCollectionService.running) {
            Toast.makeText(this, "Serwis już działa.", Toast.LENGTH_SHORT).show();
            return;
        }
        String profile = (String) profileSpinner.getSelectedItem();
        Intent serviceIntent = new Intent(this, NetworkCollectionService.class).setAction(NetworkCollectionService.ACTION_START)
                .putExtra("profile", profile)
                .putExtra("protocol", (String) protocolSpinner.getSelectedItem())
                .putExtra("mode", modeEdit.getText().toString().trim())
                .putExtra("seed", launchSeed != 0 ? launchSeed : System.currentTimeMillis())
                .putExtra("url", flUrlEdit.getText().toString().trim())
                .putExtra("token", flTokenEdit.getText().toString().trim())
                .putExtra("threads", parseInt(flThreadsEdit, 0))
                .putExtra("net", flCellularCheck.isChecked() ? "cellular" : "default");
        launchSeed = 0;
        ContextCompat.startForegroundService(this, serviceIntent);
        applyScreenPolicy(profile);
        Toast.makeText(this, "Uruchomiono zbieranie danych", Toast.LENGTH_SHORT).show();
    }

    private long launchSeed;

    /** Profile energia i FL: ekran włączony ze stałą jasnością (jak FmlPhone), żeby ekran nie zmieniał wyniku. */
    private void applyScreenPolicy(String profile) {
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        if ("teren".equals(profile)) {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
        } else {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            lp.screenBrightness = 0.5f;
        }
        getWindow().setAttributes(lp);
    }

    private static void select(Spinner sp, String[] items, String value) {
        for (int k = 0; k < items.length; k++) if (items[k].equals(value)) sp.setSelection(k);
    }

    private void stopNetworkService() {
        stopService(new Intent(this, NetworkCollectionService.class));
        Toast.makeText(this, "Zatrzymano zbieranie danych", Toast.LENGTH_SHORT).show();
    }

    private boolean checkPermissions() {
        for (String p : AppInfo.REQUIRED_PERMISSIONS) {
            if (ContextCompat.checkSelfPermission(this, p) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                return false;
            }
        }
        return true;
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != PERMISSION_REQUEST_CODE) return;
        if (AppInfo.hasCriticalPermissions(this)) {
            Toast.makeText(this, "Uprawnienia przyznane. Naciśnij Start.", Toast.LENGTH_SHORT).show();
        } else {
            Toast.makeText(this, "Brak uprawnień do stanu telefonu lub lokalizacji - zbieranie niemożliwe.",
                    Toast.LENGTH_LONG).show();
        }
    }

    @SuppressLint("BatteryLife")
    /**
     * Wyłączenie optymalizacji: systemowe okno z prośbą o wyjątek.
     * Ponowne włączenie: Android nie pozwala aplikacji zrobić tego samodzielnie - otwieramy
     * ustawienia aplikacji, gdzie użytkownik wybiera Bateria -> "Zoptymalizowane".
     * Stan jest zawsze odczytywany z systemu (PowerManager), nie zapamiętywany przez aplikację.
     */
    private void toggleBatteryOptimization() {
        PowerManager pm = getSystemService(PowerManager.class);
        if (!pm.isIgnoringBatteryOptimizations(getPackageName())) {
            startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:" + getPackageName())));
            return;
        }
        Toast.makeText(this, "Aby włączyć optymalizację: Bateria → „Zoptymalizowane”.", Toast.LENGTH_LONG).show();
        try {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + getPackageName())));
        } catch (android.content.ActivityNotFoundException e) {
            startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
        }
    }

    private void updateBatteryButton() {
        boolean exempt = getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName());
        batteryButton.setText(exempt ? R.string.battery_opt_enable : R.string.battery_opt_disable);
    }

    private void shareSessions() {
        File dir = new File(getExternalFilesDir(null), "sessions");
        File[] files = dir.listFiles((d, name) -> name.endsWith(".jsonl"));
        if (files == null || files.length == 0) {
            Toast.makeText(this, "Brak plików sesji.", Toast.LENGTH_SHORT).show();
            return;
        }
        Arrays.sort(files);
        ArrayList<Uri> uris = new ArrayList<>();
        for (File f : files) uris.add(FileProvider.getUriForFile(this, getPackageName() + ".files", f));
        Intent send = new Intent(Intent.ACTION_SEND_MULTIPLE);
        send.setType("application/x-ndjson");
        send.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(send, "Udostępnij pliki sesji (" + files.length + ")"));
    }

    // ---------------------------------------------------------------------------------------

    private void refresh() {
        String status = NetworkCollectionService.running ? "STATUS: zbieranie w toku\n" : "STATUS: zatrzymany\n";
        status += NetworkCollectionService.liveStatus;
        if (NetworkCollectionService.currentFilePath != null) {
            status += "\nPlik: " + new File(NetworkCollectionService.currentFilePath).getName();
        }
        statusText.setText(status);
        environmentText.setText(environmentSummary());
        updateBatteryButton();
        TrafficGenerator.Config c = trafficConfigFromUi();
        trafficEstimateText.setText(c.anyEnabled()
                ? String.format(java.util.Locale.US,
                "Maks. zużycie: ~%.0f MB/h (limit sesji %d MB). Do pomiarów NR podłącz ładowarkę - "
                        + "przy wyłączonym ekranie bez ładowania Android wyłącza raporty sygnału i kanałów fizycznych.",
                c.worstCaseMbPerHour(), c.budgetBytes / (1024 * 1024))
                : "Generator ruchu wyłączony.");
    }

    /** Ostrzeżenia o warunkach, które zmieniają charakter pomiaru. */
    @SuppressLint("MissingPermission")
    private String environmentSummary() {
        StringBuilder sb = new StringBuilder();
        try {
            JSONObject perms = AppInfo.permissions(this);
            sb.append("Uprawnienia: ");
            for (Iterator<String> it = perms.keys(); it.hasNext(); ) {
                String k = it.next();
                sb.append(k).append(perms.getBoolean(k) ? " ✓ " : " ✗ ");
            }
        } catch (Exception ignored) {
        }
        PowerManager pm = getSystemService(PowerManager.class);
        sb.append("\nOptymalizacja baterii: ")
                .append(pm.isIgnoringBatteryOptimizations(getPackageName()) ? "wyłączona ✓" : "WŁĄCZONA (może przerywać sesję)");
        BatteryManager bm = getSystemService(BatteryManager.class);
        android.content.Intent bat = registerReceiver(null,
                new android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED));
        boolean plugged = bat != null && bat.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
        if (bm.isCharging()) {
            sb.append("\nŁadowanie: TAK (system traktuje telefon jako ładowany - raporty sygnału/NR włączone)");
        } else if (plugged) {
            sb.append("\nŁadowanie: podłączony, ale system NIE uznaje go za ładowany (zbyt słaba ładowarka, np. port USB "
                    + "komputera, lub ochrona baterii) - raporty sygnału/NR mogą być wyłączone. Użyj ładowarki sieciowej.");
        } else {
            sb.append("\nŁadowanie: nie");
        }
        WifiManager wifi = getApplicationContext().getSystemService(WifiManager.class);
        if (wifi != null && wifi.isWifiEnabled()) {
            sb.append("\nWi-Fi WŁĄCZONE: CellInfo co 10 s nawet przy włączonym ekranie, dane komórkowe rozłączone "
                    + "(generator ruchu wymusza sieć komórkową). Do pomiarów wyłącz Wi-Fi.");
        }
        try {
            TelephonyManager tm = getSystemService(TelephonyManager.class);
            sb.append("\nSIM: ").append(tm.getSimOperatorName()).append(" (")
                    .append(TextUtilsPure.normalizePlmn(tm.getSimOperator())).append("), stan ").append(tm.getSimState());
            sb.append("\nDane mobilne: ").append(tm.isDataEnabled() ? "wł." : "wył.")
                    .append(", roaming danych: ").append(tm.isDataRoamingEnabled() ? "wł." : "wył.");
            sb.append("\nCarrier privileges: ").append(tm.hasCarrierPrivileges() ? "TAK" : "nie");
        } catch (Exception e) {
            sb.append("\nSIM: brak dostępu (").append(e.getClass().getSimpleName()).append(")");
        }
        return sb.toString();
    }

    // ---------------------------------------------------------------------------------------

    private void loadSettings() {
        labelEdit.setText(CollectorSettings.getLabel(this));
        noteEdit.setText(CollectorSettings.getNote(this));
        fillTrafficUi(CollectorSettings.getTrafficConfig(this));
        select(profileSpinner, PROFILES, CollectorSettings.getProfile(this));
        flUrlEdit.setText(CollectorSettings.getFlUrl(this));
        flTokenEdit.setText(CollectorSettings.getFlToken(this));
    }

    private void applyPreset(TrafficGenerator.Config c) {
        fillTrafficUi(c);
        CollectorSettings.setTrafficConfig(this, c);
        Toast.makeText(this, "Ustawiono preset: " + c.preset + " (od następnego startu)", Toast.LENGTH_SHORT).show();
    }

    private void fillTrafficUi(TrafficGenerator.Config c) {
        latencyCheck.setChecked(c.latencyEnabled);
        hostEdit.setText(c.host);
        portEdit.setText(String.valueOf(c.port));
        latencyIntervalEdit.setText(String.valueOf(c.latencyIntervalS));
        downloadCheck.setChecked(c.downloadEnabled);
        urlEdit.setText(c.downloadUrl);
        downloadIntervalEdit.setText(String.valueOf(c.downloadIntervalS));
        downloadMaxEdit.setText(String.valueOf(c.downloadMaxS));
        downloadMaxMbEdit.setText(String.valueOf(c.downloadMaxBytes / 1_000_000L));
        budgetEdit.setText(String.valueOf(c.budgetBytes / (1024 * 1024)));
        uploadCheck.setChecked(c.uploadEnabled);
        uploadUrlEdit.setText(c.uploadUrl);
        uploadIntervalEdit.setText(String.valueOf(c.uploadIntervalS));
        uploadSizesEdit.setText(c.uploadSizes);
        uploadMaxEdit.setText(String.valueOf(c.uploadMaxS));
    }

    private void saveSettings() {
        CollectorSettings.setLabel(this, labelEdit.getText().toString());
        CollectorSettings.setNote(this, noteEdit.getText().toString());
        CollectorSettings.setTrafficConfig(this, trafficConfigFromUi());
        CollectorSettings.setProfile(this, (String) profileSpinner.getSelectedItem());
        CollectorSettings.setFlUrl(this, flUrlEdit.getText().toString());
        CollectorSettings.setFlToken(this, flTokenEdit.getText().toString());
    }

    /** Konfiguracja z pól formularza; nazwa presetu zostaje tylko, jeśli wartości się zgadzają. */
    private TrafficGenerator.Config trafficConfigFromUi() {
        TrafficGenerator.Config c = new TrafficGenerator.Config();
        c.latencyEnabled = latencyCheck.isChecked();
        c.host = hostEdit.getText().toString().trim();
        c.port = parseInt(portEdit, c.port);
        c.latencyIntervalS = Math.max(1, parseInt(latencyIntervalEdit, c.latencyIntervalS));
        c.downloadEnabled = downloadCheck.isChecked();
        c.downloadUrl = urlEdit.getText().toString().trim();
        c.downloadIntervalS = Math.max(30, parseInt(downloadIntervalEdit, c.downloadIntervalS));
        c.downloadMaxS = Math.max(1, parseInt(downloadMaxEdit, c.downloadMaxS));
        c.downloadMaxBytes = Math.max(1, parseInt(downloadMaxMbEdit, 10)) * 1_000_000L;
        c.budgetBytes = Math.max(1, parseInt(budgetEdit, 50)) * 1024L * 1024L;
        c.uploadEnabled = uploadCheck.isChecked();
        c.uploadUrl = uploadUrlEdit.getText().toString().trim();
        c.uploadIntervalS = Math.max(5, parseInt(uploadIntervalEdit, c.uploadIntervalS));
        c.uploadSizes = uploadSizesEdit.getText().toString().trim();
        c.uploadMaxS = Math.max(1, parseInt(uploadMaxEdit, c.uploadMaxS));
        c.preset = "custom";
        for (TrafficGenerator.Config p : new TrafficGenerator.Config[]{
                TrafficGenerator.Config.keepConnected5g(), TrafficGenerator.Config.off(), TrafficGenerator.Config.fieldFl()}) {
            if (sameValues(c, p)) c.preset = p.preset;
        }
        return c;
    }

    private static boolean sameValues(TrafficGenerator.Config a, TrafficGenerator.Config b) {
        try {
            org.json.JSONObject ja = a.toJson(), jb = b.toJson();
            ja.remove("preset");
            jb.remove("preset");
            ja.remove("upload_url"); // adres sondy zależy od serwera, nie od presetu
            jb.remove("upload_url");
            return ja.toString().equals(jb.toString());
        } catch (org.json.JSONException e) {
            return false;
        }
    }

    private static int parseInt(EditText e, int fallback) {
        try {
            return Integer.parseInt(e.getText().toString().trim());
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }
}
