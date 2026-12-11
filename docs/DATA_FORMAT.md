# Connection – session file format (schema v4)

App version 4.x (schema 4). The v3 description below is still valid for all common fields;
additions of schema 4 are listed in "Changes in v4" at the end. One measurement session = one or more files in
`/sdcard/Android/data/com.example.connection/files/sessions/`:

```
<label>_<yyyyMMdd_HHmmss>_partNNN.jsonl
```

JSON Lines, UTF-8. A new part starts after 256 MB. **The first line of every part is a
`header` record**, all following lines are `sample` records (one per second).

## Timing model

| Field | Meaning |
|---|---|
| `time.scheduled_wall_ms` | Heartbeat slot, aligned to full seconds of the system clock |
| `time.wall_ms` | Actual write time (system clock, UTC ms) |
| `time.lateness_ms` | `wall_ms - scheduled_wall_ms` (scheduler jitter) |
| `time.elapsed_ms` | `SystemClock.elapsedRealtime()` – monotonic, ms since boot |
| `time.gnss_time_ms` | `SystemClock.currentGnssTimeClock()` if a GNSS fix is known, else null |
| `location.gnss_clock_offset_ms` | GNSS time − system clock, from the last GPS fix (positive = phone clock behind) |
| `events[].wall_ms / elapsed_ms` | Exact time of each state change between heartbeats |
| `cells[].timestamp_ms_since_boot` | Modem measurement time (same base as `elapsed_ms`) |
| `cells[].cell_age_ms` | Age of the cell measurement when the record was written |

To align phones: `t_true ≈ wall_ms + gnss_clock_offset_ms` (use offsets whose
`gnss_clock_offset_age_ms` is small).

**Cell-info freshness.** Android caches CellInfo for 10 s when the screen is off
(2 s with screen on and no Wi-Fi, or while charging) – see AOSP `DeviceStateMonitor`
(`CELL_INFO_INTERVAL_LONG_MS = 10000`). The heartbeat is 1 s, so consecutive records repeat the
same cell measurement. Deduplicate on `cells[].timestamp_ms_since_boot` (or use
`cell_info_meta.new_measurements_since_last_record`). With the screen off and no charger, unsolicited
`SignalStrength` reports are also disabled; `signal_strength.source`/`age_ms` show this.

## `header` record

| Field | Content |
|---|---|
| `schema_version` | 4 (3 in files from app 3.0) |
| `session_id` | UUID, also in every sample |
| `label`, `note` | Phone label (e.g. "Różowy") and free-text note entered in the app |
| `start_wall_ms`, `start_elapsed_ms`, `timezone`, `timezone_offset_ms` | Session start |
| `app` | `version_name`, `version_code`, `build_type` |
| `signing_cert_sha256` | APK signing certificate hash (for an ARA-M carrier-privilege rule on a programmable SIM) |
| `device` | `Build.*` (model, firmware, radio/baseband version, SoC…) |
| `sim` | SIM / subscription identity: `sim_plmn`, `sim_operator_name`, `sim_carrier_id(_name)`, `sim_state`, `has_carrier_privileges`, `subscriptions[]` (slot, carrier name, PLMN, data_roaming…). No IMSI/ICCID |
| `device_state` | `ignoring_battery_optimizations`, `exempt_from_low_power_standby`, `nr_nsa_tracking_screen_off_mode` (0 off, 1 extended, 2 always on; null = unreadable) |
| `permissions` | Granted runtime permissions |
| `telephony_callbacks` | `basic` / `privileged` / `carrier_network`: `registered` or `denied: …` |
| `settings` | `heartbeat_ms`, `traffic_generator` configuration |
| `part` | Part number of this file |

## `sample` record

| Section | Content |
|---|---|
| `seq`, `trigger` | Sequence number in the session; `heartbeat` or `final` |
| `time` | See timing model |
| `device_state` | `screen_interactive`, `power_save_mode`, `device_idle_mode`, `device_light_idle_mode`, `low_power_standby`, `thermal_status` (0–6), `thermal_headroom_10s`, `airplane_mode`, `wifi_enabled` |
| `battery` | `level_pct`, `current_now_ua`, `current_average_ua` (**unit is vendor-specific despite the name**: Galaxy A17 reports µA, Galaxy S24 Ultra mA; positive = charging on both — compare only within one model), `charge_counter_uah`, `energy_nwh`, `is_charging`, `status`, `plugged`, `voltage_mv`, `temperature_c` |
| `telephony` | Per-second polled: `sim_state`, `network_plmn`, `network_operator_name`, `network_country_iso`, `is_network_roaming`, `data_enabled`, `data_roaming_enabled`, `data_connection_allowed`, `data_network_type`, `voice_network_type`, `data_state`, `data_activity`, `call_state`, `has_carrier_privileges`; `_errors` lists getters that threw |
| `service_state` | `state` (0 in service, 1 out of service, 2 emergency only, 3 power off), operator names, `plmn`, `roaming`, `is_searching`, `channel_number`, `duplex_mode`, `cell_bandwidths_khz` (carrier aggregation), `is_using_ntn`, `hidden` (parsed from `toString()`: `isEmergencyOnly`, `nrFrequencyRange`, `isUsingCarrierAggregation`, …), `network_registration_info[]` |
| `network_registration_info[]` | `domain` (1 CS, 2 PS), `transport_type` (1 WWAN, 2 WLAN), `access_network_technology`, `is_registered`, `is_roaming`, `is_searching`, `reject_cause` (3GPP EMM/MM cause), `registered_plmn`, `available_services`, `cell_identity` (full serving-cell identity), `hidden` (`registrationState` incl. DENIED, `nrState` NONE/RESTRICTED/NOT_RESTRICTED/CONNECTED, `isNrAvailable`, `isEndcAvailable`, `isDcNrRestricted`, …). Values masked by Android on user builds (`****`, e.g. `nrState` on Android 16) are omitted |
| `data_connection` | From callbacks: `data_state`, `data_network_type`, `data_activity`, `display_network_type`, `override_network_type` (0 none, 1 LTE_CA, 2 LTE_ADV_PRO, 3 NR_NSA, 5 NR_ADVANCED), `display_is_roaming`, `user_mobile_data_enabled`, `call_state`, `carrier_network_change`. −1 = callback never fired |
| `signal_strength` | `source` (callback/poll/initial), `age_ms`, `level`, `cells[]` per RAT: NR `ss_rsrp/ss_rsrq/ss_sinr/csi_*`, `csi_cqi_report`, `timing_advance_us`; LTE `rsrp/rsrq/rssi/rssnr/cqi/cqi_table_index/timing_advance`; WCDMA `ecno`; GSM `rssi/ber/timing_advance`. **In 5G NSA this is the only public source of NR SS-RSRP** |
| `cell_info_meta` | `new_measurements_since_last_record` (modem timestamp changed), `callbacks_since_last_record` (lists delivered, mostly cached copies), `serving_age_ms`, `last_update_age_ms` |
| `cells[]` | Full cell list: `registered`, `technology`, `plmn` (normalised), identity (NR `nci/tac/pci/nrarfcn/bands`, LTE `ci/tac/pci/earfcn/bandwidth_khz/bands`, …), signal fields as above, `cell_age_ms` |
| `privileged` | `available` + (only with READ_PRECISE_PHONE_STATE / carrier privileges) `physical_channels[]`, `barring_info`, `precise_data_connection` |
| `connectivity` | `default` and `cellular` network: `transport`, `capabilities[]`, `validated`, `not_roaming`, `not_congested`, `downstream_kbps`, `upstream_kbps`, `mtu`, `has_ipv4/has_ipv6`; `restrict_background_status` (data saver). No IP addresses |
| `location` | `gps`, `fused`, `network` – each with `age_ms`, position, `accuracy_m`, `speed_ms`, `bearing_deg`, … ; `gnss_status` (satellites visible/used, mean/max C/N0 of used, per constellation, `ttff_ms`); `gnss_clock_offset_ms` |
| `sensors` | Window statistics since the previous record: `accel_dyn` (\|a\|−g), `gyro` (\|ω\|), `light_lux` (n/mean/std/min/max), `pressure_hpa`, `proximity_cm`, `proximity_near` |
| `traffic` | TrafficStats totals + deltas over `interval_ms` (mobile, total, this app). null = unsupported or counter reset |
| `traffic_generator` | `enabled`; when on: `probes`, `probes_ok`, `tcp_rtt_mean/min/max_ms`, `last_error`, `session_bytes_used`, `budget_exhausted`, `last_download` |
| `events[]` | State changes since the previous record (see below) |

### Event types

`session_started`, `session_stopped`, `service_state_changed` (full parsed state + `raw` toString),
`serving_cell_changed` (`from`/`to` identity keys `RAT:PLMN:TAC:CI:PCI:channel`, `source`),
`display_info_changed`, `data_connection_state_changed`, `user_mobile_data_changed`,
`call_state_changed`, `carrier_network_change`, `default_network_available` / `default_network_lost`,
`screen_changed`, `cell_info_request_error`, `registration_failed` / `barring_info_changed` /
`precise_data_connection_changed` (privileged only), `download_finished`, `dns_slow`,
`traffic_budget_exhausted`, `record_error`, `events_dropped`.

## Cleaning rules applied in the app

* `Integer.MAX_VALUE` / `Long.MAX_VALUE` (`CellInfo.UNAVAILABLE`) and `Long.MIN_VALUE`
  (unsupported battery property) → `null`; NaN/Inf → `null`.
* **Neighbour (non-registered) cells**: Samsung/Exynos modems report `0` instead of UNAVAILABLE for
  `rssnr`, `cqi`, `cqi_table_index`, `timing_advance`, `ci`, `tac`, `nci`, `cid`, `lac` → `null`.
  RSRP/RSRQ of neighbours are real measurements.
* `plmn` = `MCC-MNC`; for MCC 2xx a 3-digit MNC with leading zero is shortened
  (`260-002` → `260-02`); `000-000` → `null`. Raw `mcc`/`mnc` are kept.

## Traffic generator

Off by default. When enabled, the app *requests* the cellular network (`requestNetwork`, permission
`CHANGE_NETWORK_STATE`), so Android keeps mobile data up even while Wi-Fi is connected (it normally
tears it down); events `cellular_network_available` / `cellular_network_lost`. Binds all probes to the
**cellular** network (never Wi-Fi) and stops at the
per-session byte budget. Modes: TCP-connect RTT to `host:port` every N s (~0.3 kB per probe),
periodic HTTP download (`download_url`, every M s, max X s) with throughput and time-to-first-byte.
**Preset "keep connected (5G)"** (`preset = keep_connected_5g`): TCP RTT to 1.1.1.1:443 every 2 s
(keeps the radio in RRC_CONNECTED; network inactivity timers are typically 5–20 s) plus a download
burst every 60 s of at most 5 s / 8 MB from `speed.cloudflare.com/__down?bytes=8000000`. The burst
fills the downlink buffer so a 5G NSA network adds the NR leg (SCG); between bursts the records show
when the network releases it. Worst case ~0.5 GB/h, session cap 3 GB (~6 h). **For NR measurements
keep the phone charging**: with the screen off and no charger Android disables unsolicited signal-strength
and physical-channel/NR-state reports (unless `device_state.nr_nsa_tracking_screen_off_mode` in the
header is 1 or 2), so NR could be active without being logged. Charging alone (screen off) re-enables
them; CellInfo stays at the 10 s rate. "Charging" means `battery.is_charging = true`: a weak source (PC
USB port, battery protection) can give `plugged = 2`, `status = 2` while the system does not treat the
phone as charging. Use a wall charger, and switch Wi-Fi off (Wi-Fi forces the 10 s CellInfo rate even with
the screen on).

Intended for the shielded-lab gNB (free traffic) or SIMs with a data plan; on prepaid SIMs without a
data package keep it off. Note: in 5G NSA the NR leg is only added while data flows, so NR
measurements on commercial networks require traffic.

## Changes from v2

Removed: TFLite / ML, per-second `device` block (now header only), always-empty `registration_failed`
and `physical_channels` sections (now `privileged`), top-level `hidden_5g_csi_*` (now in
`signal_strength`), `battery_icon_small`, `battery_scale`. Renamed: `cells[].timestamp_ns` →
`timestamp_ms_since_boot` (it was always milliseconds). Fixed: connectivity callback never registered,
location providers overwriting each other, stale `getLastKnownLocation` at start, scheduler drift,
callbacks racing on the main thread, no permission check before start.

## Changes in v4 (schema 4, 2026-11-08) – unified with FmlPhone

All v3 fields are unchanged (the `article/` pipeline keeps working on the common part). New:

* **Header:** `profile` (`teren` | `energia` | `fl`), `light_logging` (true for `energia`/`fl`),
  `workload` (protocol, mode, seed, bridge URL, threads, `net`, defer settings; the token is never written),
  `compute_static` (`soc`, `cores`, `max_khz[]`), `settings.traffic_generator` gains `upload_*` fields
  (URL, interval, sizes, max seconds; no token).
* **Every sample:** `profile`; `compute` (`thermal_status`, `headroom_10s`, `proc_cpu_ms`, `work_ops`,
  `freq_khz[]` per core from sysfs, −1 if unreadable); `workload` (only when a protocol runs:
  `protocol`, `step`, `phase`, `threads`, `duty`, `status`; for `flower` also `fl.rounds_ok`,
  `fl.rounds_failed`, `fl.rounds_finished[]` with per-round `bytes_down`, `bytes_up`, `wait_ms`,
  `download_ms`, `train_ms`, `defer_ms`, `upload_ms`, `network`, `rsrp_before_upload`, `ok`, `error`).
* **Light logging** (`energia`, `fl`): no GNSS, no motion sensors, no forced `requestCellInfoUpdate`
  every second (telephony callbacks only) – their own power draw would bias energy measurements.
  The screen is kept on at fixed brightness (as in FmlPhone), which also keeps signal reports enabled
  without a charger.
* **Upload probe** (traffic generator, preset `field_fl`): every N s a POST of rotating size
  (default 51200 / 1048576 / 5242880 B, random bytes) to `<bridge>/probe` over the **cellular** network,
  stopped after `upload_max_s`; event `upload_finished` with `bytes_planned`, `bytes_written`,
  `duration_ms`, `throughput_mbps`, `http_status`, `server.recv_s` (server-side receive time), `ok`, `error`.
* **Events:** `workload_started`, `workload_finished`, `workload_error`, `step`, `fl_phase`, `abort`,
  `warning`, `upload_finished`.
* **Protocols** (from FmlPhone): `rest` (5.1, 2 + 10 min), `noservice` (5.5, 2 + 15 min, mode label e.g.
  `bez_uslugi`), `load` (5.2, threads × duty grid, seeded order), `throttle` (5.2b), `flower`
  (FL client via the bridge; client data in `Android/data/com.example.connection/files/fl/client.bin`).
* **adb start (debug build only since 4.0.1):** `adb shell am start -n com.example.connection/.FullNetworkActivity --es profile energia
  --es protocol load --es label Rozowy --el seed 1` (FL: `--es profile fl --es protocol flower --es url
  https://… --es token … --es net cellular`).

## Changes in 4.0.1 (2026-12-11, no schema change)

* `fl.rounds_finished[]`: a round whose upload got an HTTP error is now reported **once** (earlier twice,
  so `fl.rounds_failed` and `rounds_finished` double-counted such rounds in files written by 4.0).
* Starting a session with intent extras (adb) works only in the debug build; an intent that sets `url`
  without `token` no longer reuses the stored token.
* Plain HTTP to the FL bridge is allowed only in the debug build (network security config).
