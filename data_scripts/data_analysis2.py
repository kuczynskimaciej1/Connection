#!/usr/bin/env python3
import json
import csv
import argparse
from pathlib import Path
from statistics import mean

THRESHOLD = 0.15
STOP_SPEED_MAX = 5.0
CITY_SPEED_MAX = 60.0
HIGHWAY_SPEED_MIN = 90.0
DARK_LUX_THRESHOLD = 1.0
CHARGING_RXTX_THRESHOLD = 50000


def safe_mean(values):
    vals = [v for v in values if isinstance(v, (int, float))]
    return round(mean(vals), 6) if vals else None


def safe_max(values):
    vals = [v for v in values if isinstance(v, (int, float))]
    return max(vals) if vals else None


def percentile(values, p):
    vals = sorted(v for v in values if isinstance(v, (int, float)))
    if not vals:
        return None
    idx = min(len(vals) - 1, max(0, round((p / 100) * (len(vals) - 1))))
    return vals[idx]


def pick_primary_cell(cells):
    if not cells:
        return None
    for cell in cells:
        if cell.get('is_registered') is True:
            return cell
    return cells[0]


def classify_speed(speed):
    if speed is None:
        return 'unknown'
    if speed <= STOP_SPEED_MAX:
        return 'stop_or_jam'
    if speed < CITY_SPEED_MAX:
        return 'urban'
    if speed >= HIGHWAY_SPEED_MIN:
        return 'highway'
    return 'regional'


def classify_visibility(lux):
    if lux is None:
        return 'unknown'
    if lux <= DARK_LUX_THRESHOLD:
        return 'dark_or_pocket'
    if lux < 50:
        return 'low_light'
    return 'exposed'


def parse_jsonl_record(line):
    rec = json.loads(line)
    cells = rec.get('cells', []) or []
    primary = pick_primary_cell(cells)

    out = {
        'timestamp_epoch': rec.get('timestamp_epoch'),
        'timestamp_human': rec.get('timestamp_human'),
        'trigger': rec.get('trigger'),
        'battery_level': rec.get('battery_level'),
        'network_type_raw': rec.get('network_type_raw'),
        'network_type_refined': rec.get('network_type_refined'),
        'is_5g_nsa': rec.get('is_5g_nsa'),
        'light_lux': rec.get('light_lux'),
        'speed_kmh': rec.get('speed_kmh'),
        'gps_lat': rec.get('gps_lat'),
        'gps_lng': rec.get('gps_lng'),
        'traffic_rx_bytes': rec.get('traffic_rx_bytes'),
        'traffic_tx_bytes': rec.get('traffic_tx_bytes'),
        'num_cells': len(cells),
        'registered_cells': sum(1 for c in cells if c.get('is_registered') is True),
        'unique_earfcn_in_record': len({c.get('earfcn') for c in cells if c.get('earfcn') is not None}),
        'cells': cells,
    }

    if primary:
        out.update({
            'primary_type': primary.get('type'),
            'primary_pci': primary.get('pci'),
            'primary_earfcn': primary.get('earfcn'),
            'primary_rsrp': primary.get('rsrp'),
            'primary_rsrq': primary.get('rsrq'),
            'primary_rssnr': primary.get('rssnr', primary.get('sinr')),
            'ai_anomaly_score': primary.get('ai_anomaly_score', primary.get('ai_inference_loss')),
            'ai_status': primary.get('ai_status'),
            'ai_is_anomaly': primary.get('ai_is_anomaly'),
            'ai_train_loss': primary.get('ai_train_loss'),
        })
    else:
        out.update({
            'primary_type': None,
            'primary_pci': None,
            'primary_earfcn': None,
            'primary_rsrp': None,
            'primary_rsrq': None,
            'primary_rssnr': None,
            'ai_anomaly_score': None,
            'ai_status': None,
            'ai_is_anomaly': None,
            'ai_train_loss': None,
        })

    out['speed_segment'] = classify_speed(out.get('speed_kmh'))
    out['visibility_state'] = classify_visibility(out.get('light_lux'))
    return out


def flag_charging(records):
    for i, r in enumerate(records):
        if i == 0:
            r['charging_state'] = 'unknown'
            continue
        prev = records[i - 1]
        b_now = r.get('battery_level')
        b_prev = prev.get('battery_level')
        rx = r.get('traffic_rx_bytes') or 0
        tx = r.get('traffic_tx_bytes') or 0
        if isinstance(b_now, (int, float)) and isinstance(b_prev, (int, float)):
            if b_now > b_prev:
                r['charging_state'] = 'charging'
            elif (b_now == b_prev) and (rx + tx > CHARGING_RXTX_THRESHOLD):
                r['charging_state'] = 'possibly_charging'
            else:
                r['charging_state'] = 'discharging'
        else:
            r['charging_state'] = 'unknown'


def pearson(xs, ys):
    pairs = [(x, y) for x, y in zip(xs, ys) if isinstance(x, (int, float)) and isinstance(y, (int, float))]
    if len(pairs) < 3:
        return None
    xs = [p[0] for p in pairs]
    ys = [p[1] for p in pairs]
    mx = mean(xs)
    my = mean(ys)
    num = sum((x - mx) * (y - my) for x, y in zip(xs, ys))
    denx = sum((x - mx) ** 2 for x in xs) ** 0.5
    deny = sum((y - my) ** 2 for y in ys) ** 0.5
    if denx == 0 or deny == 0:
        return None
    return round(num / (denx * deny), 6)


def build_segment_stats(records, key):
    groups = {}
    for r in records:
        g = r.get(key, 'unknown')
        groups.setdefault(g, []).append(r)

    result = {}
    for g, rows in groups.items():
        scores = [r.get('ai_anomaly_score') for r in rows]
        result[g] = {
            'samples': len(rows),
            'score_mean': safe_mean(scores),
            'score_max': safe_max(scores),
            'anomalies': sum(1 for s in scores if isinstance(s, (int, float)) and s >= THRESHOLD),
            'speed_mean': safe_mean([r.get('speed_kmh') for r in rows]),
            'primary_rsrp_mean': safe_mean([r.get('primary_rsrp') for r in rows]),
            'primary_rsrq_mean': safe_mean([r.get('primary_rsrq') for r in rows]),
            'primary_rssnr_mean': safe_mean([r.get('primary_rssnr') for r in rows]),
        }
    return result


def summarize(records):
    timestamps = [r['timestamp_epoch'] for r in records if isinstance(r.get('timestamp_epoch'), (int, float))]
    scores = [r['ai_anomaly_score'] for r in records if isinstance(r.get('ai_anomaly_score'), (int, float))]
    speeds = [r['speed_kmh'] for r in records if isinstance(r.get('speed_kmh'), (int, float))]
    battery = [r['battery_level'] for r in records if isinstance(r.get('battery_level'), (int, float))]
    light = [r['light_lux'] for r in records if isinstance(r.get('light_lux'), (int, float))]
    rx = [r['traffic_rx_bytes'] for r in records if isinstance(r.get('traffic_rx_bytes'), (int, float))]
    tx = [r['traffic_tx_bytes'] for r in records if isinstance(r.get('traffic_tx_bytes'), (int, float))]

    network_counts = {}
    for r in records:
        nt = r.get('network_type_refined')
        if nt is not None:
            network_counts[str(nt)] = network_counts.get(str(nt), 0) + 1

    summary = {
        'samples': len(records),
        'duration_seconds': round((max(timestamps) - min(timestamps)) / 1000, 2) if len(timestamps) >= 2 else None,
        'sampling_interval_mean_seconds': round(mean([(timestamps[i] - timestamps[i-1]) / 1000 for i in range(1, len(timestamps))]), 3) if len(timestamps) > 1 else None,
        'anomaly_threshold': THRESHOLD,
        'anomaly_count': sum(1 for s in scores if s >= THRESHOLD),
        'anomaly_ratio': round(sum(1 for s in scores if s >= THRESHOLD) / len(scores), 6) if scores else None,
        'ai_score_mean': safe_mean(scores),
        'ai_score_p95': percentile(scores, 95),
        'ai_score_p99': percentile(scores, 99),
        'speed_mean_kmh': safe_mean(speeds),
        'speed_p95_kmh': percentile(speeds, 95),
        'speed_max_kmh': safe_max(speeds),
        'battery_start': battery[0] if battery else None,
        'battery_end': battery[-1] if battery else None,
        'battery_delta': (battery[-1] - battery[0]) if len(battery) >= 2 else None,
        'light_mean_lux': safe_mean(light),
        'dark_or_pocket_ratio': round(sum(1 for r in records if r.get('visibility_state') == 'dark_or_pocket') / len(records), 6) if records else None,
        'mean_cells_per_record': safe_mean([r.get('num_cells') for r in records]),
        'traffic_rx_total_bytes': int(sum(rx)) if rx else 0,
        'traffic_tx_total_bytes': int(sum(tx)) if tx else 0,
        'traffic_total_bytes': int(sum(rx) + sum(tx)) if (rx or tx) else 0,
        'network_type_counts': network_counts,
        'correlation_mse_speed': pearson([r.get('ai_anomaly_score') for r in records], [r.get('speed_kmh') for r in records]),
        'correlation_mse_light': pearson([r.get('ai_anomaly_score') for r in records], [r.get('light_lux') for r in records]),
        'correlation_mse_rsrp': pearson([r.get('ai_anomaly_score') for r in records], [r.get('primary_rsrp') for r in records]),
        'speed_segment_stats': build_segment_stats(records, 'speed_segment'),
        'visibility_segment_stats': build_segment_stats(records, 'visibility_state'),
        'charging_segment_stats': build_segment_stats(records, 'charging_state'),
    }
    return summary


def main():
    parser = argparse.ArgumentParser(description='Parse JSONL Android network log and compute extended segment statistics.')
    parser.add_argument('input_file', help='Path to the JSONL log file')
    parser.add_argument('--output-dir', default='output', help='Directory for parsed outputs')
    parser.add_argument('--max-lines', type=int, default=None, help='Optional cap for number of lines to parse')
    args = parser.parse_args()

    input_path = Path(args.input_file)
    output_dir = Path(args.output_dir)
    output_dir.mkdir(parents=True, exist_ok=True)

    records = []
    with input_path.open('r', encoding='utf-8', errors='ignore') as f:
        for i, line in enumerate(f):
            if args.max_lines is not None and i >= args.max_lines:
                break
            line = line.strip()
            if not line:
                continue
            try:
                records.append(parse_jsonl_record(line))
            except json.JSONDecodeError:
                continue

    flag_charging(records)
    summary = summarize(records)

    parsed_json = output_dir / 'parsed_log_records_extended.json'
    summary_json = output_dir / 'log_summary_extended.json'
    sample_csv = output_dir / 'log_segments_flat.csv'

    with parsed_json.open('w', encoding='utf-8') as f:
        json.dump(records, f, ensure_ascii=False, indent=2)

    with summary_json.open('w', encoding='utf-8') as f:
        json.dump(summary, f, ensure_ascii=False, indent=2)

    headers = [
        'timestamp_epoch','timestamp_human','trigger','battery_level','network_type_raw','network_type_refined','is_5g_nsa',
        'light_lux','speed_kmh','gps_lat','gps_lng','traffic_rx_bytes','traffic_tx_bytes',
        'num_cells','registered_cells','unique_earfcn_in_record',
        'primary_type','primary_pci','primary_earfcn','primary_rsrp','primary_rsrq','primary_rssnr',
        'ai_anomaly_score','ai_status','ai_is_anomaly','ai_train_loss',
        'speed_segment','visibility_state','charging_state'
    ]

    with sample_csv.open('w', encoding='utf-8', newline='') as f:
        writer = csv.DictWriter(f, fieldnames=headers)
        writer.writeheader()
        for r in records:
            writer.writerow({h: r.get(h) for h in headers})

    print(json.dumps(summary, ensure_ascii=False, indent=2))
    print(f'Wrote: {parsed_json}')
    print(f'Wrote: {summary_json}')
    print(f'Wrote: {sample_csv}')

if __name__ == '__main__':
    main()