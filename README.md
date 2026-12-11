# Connection – cellular measurement and on-device federated learning client for Android

Connection is a research app that records what a smartphone knows about its cellular link – serving
and neighbouring cells, signal quality, service and registration state, data-connection state – once per
second, and can act as an on-device **federated learning (FL) client** while measuring energy, CPU
frequency and temperature during training rounds.

It is developed as part of a doctoral project at Częstochowa University of Technology (Poland) on
federated learning over mobile and non-terrestrial (NTN) networks.

## What it records

One session = JSON Lines files (`<label>_<yyyyMMdd_HHmmss>_partNNN.jsonl`): a `header` record
(device, SIM operator, permissions, settings) followed by one `sample` record per second, aligned to
full seconds of the system clock. Each sample contains:

* **Cells** – all `CellInfo` entries (LTE, NR, WCDMA, GSM): identity (PCI, EARFCN/NR-ARFCN, CI, TAC, PLMN),
  RSRP/RSRQ/RSSNR/CQI/TA (LTE), SS-/CSI-RSRP/RSRQ/SINR (NR), measurement age;
* **Service and registration** – `ServiceState` (in service / out of service / emergency only, roaming,
  operator), data-connection state, display info (e.g. NR NSA), barring and registration failures when the
  app has carrier privileges;
* **Signal strength** reports, **connectivity** (default and cellular network, capabilities),
  **traffic counters**, **battery**, **device state** (screen, power save), **compute** (CPU frequencies,
  thermal status, thermal headroom);
* **Location and motion** (GNSS fix, speed, accelerometer, gyroscope, light, pressure) in the field profile only;
* **Events** between samples (service changes, handovers, data-connection changes) with exact timestamps.

The full field-by-field description is in [`docs/DATA_FORMAT.md`](docs/DATA_FORMAT.md) (schema 4).

**Privacy.** The app does not record IMEI, IMSI, ICCID or the phone number. It does record precise
location in the field profile – treat raw session files as personal data and publish only aggregated or
location-coarsened data.

## Profiles and workloads

| Profile | Use | Logging |
|---|---|---|
| `teren` (field) | drive / walk tests | everything incl. GNSS and sensors, forced cell-info update every second |
| `energia` (energy) | battery and thermal measurements | light logging: no GNSS / sensors / forced cell scans (their own power would bias the measurement) |
| `fl` | federated learning rounds on the phone | light logging + per-round statistics |

Optional workloads (`protocol`): `rest` (idle reference), `load` (CPU threads × duty-cycle grid),
`throttle` (sustained load until thermal throttling), `noservice` (idle without service), `flower`
(FL client). An optional **traffic generator** downloads files and measures RTT, and an **upload probe**
periodically POSTs 50 KB / 1 MB / 5 MB over the cellular network to estimate uplink throughput.

## On-device federated learning

The `flower` workload connects to a small HTTP bridge (`/task`, `/result`) that relays Flower rounds from a
simulation/server to the phone. The phone trains a 3-layer MLP (the `KpiMLP` model of the FML_sim
simulator) in pure Java: SGD with momentum, weight decay and an optional FedProx proximal term, matching the
PyTorch implementation (checked by unit tests with a finite-difference gradient check). Each round is
logged with its phases (`fl_wait`, `fl_download`, `fl_train`, `fl_defer`, `fl_upload`), bytes and network,
so energy can be attributed to communication vs. computation. Uploads can be deferred until RSRP exceeds a
threshold (`defer_dbm`, `defer_max_s`). Client data: `Android/data/<package>/files/fl/client.bin`
(format `FMLD`, see `fl/ClientData.java`).

## Build and install

Requirements: a recent Android Studio (the project uses AGP 8.13) or JDK 17+ with the Android SDK; device with
**Android 15 (API 35) or newer**.

```bash
./gradlew assembleDebug          # app/build/outputs/apk/debug/app-debug.apk
./gradlew testDebugUnitTest      # unit tests (wire format, trainer, utilities)
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Grant the phone, location (precise, "all the time" for screen-off sessions) and notification permissions,
and exclude the app from battery optimisation for long sessions.

## Running

From the UI: enter a phone label, choose profile/workload, press start; the session runs as a foreground
service until stopped from the notification.

From a computer (**debug build only**):

```bash
adb shell am start -n com.example.connection/.FullNetworkActivity \
    --es profile energia --es protocol load --es label PhoneA --el seed 1
# FL client over the cellular network:
adb shell am start -n com.example.connection/.FullNetworkActivity \
    --es profile fl --es protocol flower --es label PhoneA \
    --es url https://<bridge> --es token <token> --es net cellular
adb pull /sdcard/Android/data/com.example.connection/files/sessions/
```

Plain HTTP to the FL bridge is allowed only in the debug build (for an isolated lab server); the release
build accepts HTTPS only. The bridge token is kept in private app settings and is never written to session
files.

## Repository layout

```
app/src/main/java/com/example/connection/      collectors, session writer, service, UI
app/src/main/java/com/example/connection/fl/   FL client: bridge loop, wire format, trainer, client data
app/src/test/                                  unit tests
docs/DATA_FORMAT.md                            session file format (schema 4)
```

## Status and limitations

* Research software, tested on Samsung Galaxy A17 phones with Polish operators' SIM cards.
* Fields that need carrier privileges (`PhysicalChannelConfig`, barring, precise data-connection state)
  are recorded only with a SIM whose ARA-M rule grants privileges to the app's signing certificate
  (shown in the app).
* Android caches cell information (up to 10 s with the screen off); consecutive samples may repeat the
  same measurement – deduplicate on the measurement timestamp (see `docs/DATA_FORMAT.md`).
* UI labels and code comments are partly in Polish.

## Citation

If you use the app or its data format, please cite it as:

> M. Kuczyński, *Connection: cellular measurement and on-device federated learning client for Android*,
> Częstochowa University of Technology, 2026. https://github.com/kuczynskimaciej1/Connection

## License

Apache License 2.0 – see [`LICENSE`](LICENSE).
