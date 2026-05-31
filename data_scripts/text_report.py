#!/usr/bin/env python3
import json
import argparse
from pathlib import Path


def load_summary(summary_path):
    with open(summary_path, 'r', encoding='utf-8') as f:
        return json.load(f)


def pct(x):
    if x is None:
        return 'n/a'
    return f'{100 * x:.2f}%'


def fmt_num(x, digits=3):
    if x is None:
        return 'n/a'
    if isinstance(x, int):
        return str(x)
    return f'{x:.{digits}f}'


def fmt_bytes(n):
    if n is None:
        return 'n/a'
    units = ['B', 'KB', 'MB', 'GB', 'TB']
    x = float(n)
    i = 0
    while x >= 1024 and i < len(units) - 1:
        x /= 1024.0
        i += 1
    return f'{x:.2f} {units[i]}'


def render_basic(summary):
    lines = []
    lines.append('=== BASIC SESSION SUMMARY ===')
    lines.append(f"Samples: {summary.get('samples')}")
    lines.append(f"Duration [s]: {fmt_num(summary.get('duration_seconds'), 2)}")
    lines.append(f"Mean sampling interval [s]: {fmt_num(summary.get('sampling_interval_mean_seconds'), 3)}")
    lines.append(f"Mean AI score: {fmt_num(summary.get('ai_score_mean'), 6)}")
    lines.append(f"Min AI score: {fmt_num(summary.get('ai_score_min'), 6)}")
    lines.append(f"Max AI score: {fmt_num(summary.get('ai_score_max'), 6)}")
    lines.append(f"AI score p95: {fmt_num(summary.get('ai_score_p95'), 6)}")
    lines.append(f"AI score p99: {fmt_num(summary.get('ai_score_p99'), 6)}")
    lines.append(f"Anomaly threshold: {fmt_num(summary.get('anomaly_threshold'), 3)}")
    lines.append(f"Anomaly count: {summary.get('anomaly_count')}")
    lines.append(f"Anomaly ratio: {pct(summary.get('anomaly_ratio'))}")
    lines.append(f"Mean speed [km/h]: {fmt_num(summary.get('speed_mean_kmh'), 3)}")
    lines.append(f"Max speed [km/h]: {fmt_num(summary.get('speed_max_kmh'), 3)}")
    lines.append(f"Battery start [%]: {summary.get('battery_start')}")
    lines.append(f"Battery end [%]: {summary.get('battery_end')}")
    lines.append(f"Mean light [lux]: {fmt_num(summary.get('light_mean_lux'), 3)}")
    lines.append(f"Darkness records (lux <= 1): {summary.get('records_with_darkness_lux_le_1')}")
    lines.append(f"Mean cells per record: {fmt_num(summary.get('mean_cells_per_record'), 3)}")
    lines.append(f"Traffic RX total: {fmt_bytes(summary.get('traffic_rx_total_bytes'))}")
    lines.append(f"Traffic TX total: {fmt_bytes(summary.get('traffic_tx_total_bytes'))}")
    lines.append('')
    lines.append('Network type counts:')
    for k, v in sorted((summary.get('network_type_counts') or {}).items(), key=lambda x: (-x[1], x[0])):
        lines.append(f'  - {k}: {v}')
    return '\n'.join(lines)


def render_segment_block(title, block):
    lines = []
    lines.append(f'=== {title} ===')
    for seg, vals in block.items():
        lines.append(f'[{seg}]')
        lines.append(f"  samples: {vals.get('samples')}")
        lines.append(f"  score_mean: {fmt_num(vals.get('score_mean'), 6)}")
        lines.append(f"  score_max: {fmt_num(vals.get('score_max'), 6)}")
        lines.append(f"  anomalies: {vals.get('anomalies')}")
        lines.append(f"  speed_mean: {fmt_num(vals.get('speed_mean'), 3)}")
        lines.append(f"  primary_rsrp_mean: {fmt_num(vals.get('primary_rsrp_mean'), 3)}")
        lines.append(f"  primary_rsrq_mean: {fmt_num(vals.get('primary_rsrq_mean'), 3)}")
        lines.append(f"  primary_rssnr_mean: {fmt_num(vals.get('primary_rssnr_mean'), 3)}")
        lines.append('')
    return '\n'.join(lines).rstrip()


def render_extended(summary):
    lines = []
    lines.append('=== EXTENDED SESSION SUMMARY ===')
    lines.append(f"Samples: {summary.get('samples')}")
    lines.append(f"Duration [s]: {fmt_num(summary.get('duration_seconds'), 2)}")
    lines.append(f"Mean sampling interval [s]: {fmt_num(summary.get('sampling_interval_mean_seconds'), 3)}")
    lines.append(f"Mean AI score: {fmt_num(summary.get('ai_score_mean'), 6)}")
    lines.append(f"AI score p95: {fmt_num(summary.get('ai_score_p95'), 6)}")
    lines.append(f"AI score p99: {fmt_num(summary.get('ai_score_p99'), 6)}")
    lines.append(f"Anomaly threshold: {fmt_num(summary.get('anomaly_threshold'), 3)}")
    lines.append(f"Anomaly count: {summary.get('anomaly_count')}")
    lines.append(f"Anomaly ratio: {pct(summary.get('anomaly_ratio'))}")
    lines.append(f"Mean speed [km/h]: {fmt_num(summary.get('speed_mean_kmh'), 3)}")
    lines.append(f"Speed p95 [km/h]: {fmt_num(summary.get('speed_p95_kmh'), 3)}")
    lines.append(f"Max speed [km/h]: {fmt_num(summary.get('speed_max_kmh'), 3)}")
    lines.append(f"Battery start [%]: {summary.get('battery_start')}")
    lines.append(f"Battery end [%]: {summary.get('battery_end')}")
    lines.append(f"Battery delta [pp]: {summary.get('battery_delta')}")
    lines.append(f"Mean light [lux]: {fmt_num(summary.get('light_mean_lux'), 3)}")
    lines.append(f"Dark/pocket ratio: {pct(summary.get('dark_or_pocket_ratio'))}")
    lines.append(f"Mean cells per record: {fmt_num(summary.get('mean_cells_per_record'), 3)}")
    lines.append(f"Traffic RX total: {fmt_bytes(summary.get('traffic_rx_total_bytes'))}")
    lines.append(f"Traffic TX total: {fmt_bytes(summary.get('traffic_tx_total_bytes'))}")
    lines.append(f"Traffic total: {fmt_bytes(summary.get('traffic_total_bytes'))}")
    lines.append(f"Correlation MSE-speed: {fmt_num(summary.get('correlation_mse_speed'), 6)}")
    lines.append(f"Correlation MSE-light: {fmt_num(summary.get('correlation_mse_light'), 6)}")
    lines.append(f"Correlation MSE-RSRP: {fmt_num(summary.get('correlation_mse_rsrp'), 6)}")
    lines.append('')
    lines.append('Network type counts:')
    for k, v in sorted((summary.get('network_type_counts') or {}).items(), key=lambda x: (-x[1], x[0])):
        lines.append(f'  - {k}: {v}')
    lines.append('')
    lines.append(render_segment_block('SPEED SEGMENTS', summary.get('speed_segment_stats', {})))
    lines.append('')
    lines.append(render_segment_block('VISIBILITY SEGMENTS', summary.get('visibility_segment_stats', {})))
    lines.append('')
    lines.append(render_segment_block('CHARGING SEGMENTS', summary.get('charging_segment_stats', {})))
    return '\n'.join(lines)


def main():
    parser = argparse.ArgumentParser(description='Create a readable text report from log summary JSON files.')
    parser.add_argument('summary_json', help='Path to log_summary.json or log_summary_extended.json')
    parser.add_argument('--output-file', default=None, help='Optional output text file path')
    args = parser.parse_args()

    summary = load_summary(args.summary_json)
    if 'speed_segment_stats' in summary or 'visibility_segment_stats' in summary or 'charging_segment_stats' in summary:
        report = render_extended(summary)
    else:
        report = render_basic(summary)

    print(report)

    if args.output_file:
        output_path = Path(args.output_file)
        output_path.parent.mkdir(parents=True, exist_ok=True)
        output_path.write_text(report, encoding='utf-8')
        print(f'\nWrote: {output_path}')


if __name__ == '__main__':
    main()