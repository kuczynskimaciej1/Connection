#!/usr/bin/env python3
import json
import argparse
from pathlib import Path
import pandas as pd
import matplotlib.pyplot as plt


def resolve_inputs(csv_path, summary_path):
    csv_path = Path(csv_path)
    summary_path = Path(summary_path)
    if not csv_path.exists():
        raise FileNotFoundError(f'CSV not found: {csv_path}')
    if not summary_path.exists():
        raise FileNotFoundError(f'Summary JSON not found: {summary_path}')
    return csv_path, summary_path


def save_json(path, data):
    with open(path, 'w', encoding='utf-8') as f:
        json.dump(data, f, ensure_ascii=False, indent=2)


def style_ax(ax):
    ax.spines['top'].set_visible(False)
    ax.spines['right'].set_visible(False)
    ax.grid(True, alpha=0.25)


def main():
    parser = argparse.ArgumentParser(description='Generate paper-ready charts without Kaleido using matplotlib.')
    parser.add_argument('csv_file', help='Path to log_segments_flat.csv')
    parser.add_argument('summary_json', help='Path to log_summary_extended.json')
    parser.add_argument('--output-dir', default='output_plots_v3', help='Directory for PNG charts')
    args = parser.parse_args()

    csv_path, summary_path = resolve_inputs(args.csv_file, args.summary_json)
    output_dir = Path(args.output_dir)
    output_dir.mkdir(parents=True, exist_ok=True)

    with open(summary_path, 'r', encoding='utf-8') as f:
        summary = json.load(f)

    df = pd.read_csv(csv_path)
    numeric_cols = ['timestamp_epoch','speed_kmh','light_lux','battery_level','ai_anomaly_score','primary_rsrp','traffic_rx_bytes','traffic_tx_bytes']
    for col in numeric_cols:
        if col in df.columns:
            df[col] = pd.to_numeric(df[col], errors='coerce')

    df['ts'] = pd.to_datetime(df['timestamp_epoch'], unit='ms', errors='coerce')
    df = df.sort_values('ts').reset_index(drop=True)

    timeline = df.set_index('ts')[['ai_anomaly_score','speed_kmh','light_lux','battery_level','primary_rsrp']].resample('5min').mean().reset_index()
    timeline.to_csv(output_dir / 'timeline_5min.csv', index=False)

    spd = pd.DataFrame(summary.get('speed_segment_stats', {})).T.reset_index().rename(columns={'index': 'segment'})
    vis = pd.DataFrame(summary.get('visibility_segment_stats', {})).T.reset_index().rename(columns={'index': 'segment'})
    chg = pd.DataFrame(summary.get('charging_segment_stats', {})).T.reset_index().rename(columns={'index': 'segment'})
    net = pd.DataFrame({'network': list(summary.get('network_type_counts', {}).keys()), 'samples': list(summary.get('network_type_counts', {}).values())})

    spd.to_csv(output_dir / 'speed_segment_stats.csv', index=False)
    vis.to_csv(output_dir / 'visibility_segment_stats.csv', index=False)
    chg.to_csv(output_dir / 'charging_segment_stats.csv', index=False)
    net.to_csv(output_dir / 'network_type_counts.csv', index=False)

    # Fig 1: multi-panel timeline without manual overlay scaling
    fig, axs = plt.subplots(4, 1, figsize=(14, 10), sharex=True, constrained_layout=True)
    axs[0].plot(timeline['ts'], timeline['ai_anomaly_score'], linewidth=1.5)
    axs[0].axhline(0.15, linestyle='--', linewidth=1)
    axs[0].set_ylabel('MSE')
    axs[0].set_title('Fig. 1. Reconstruction error and trip context over time')
    style_ax(axs[0])

    axs[1].plot(timeline['ts'], timeline['speed_kmh'], linewidth=1.2)
    axs[1].set_ylabel('km/h')
    style_ax(axs[1])

    axs[2].plot(timeline['ts'], timeline['light_lux'], linewidth=1.2, label='Light [lux]')
    axs[2].set_ylabel('Lux')
    style_ax(axs[2])

    axs[3].plot(timeline['ts'], timeline['battery_level'], linewidth=1.2, label='Battery [%]')
    axs[3].set_ylabel('%')
    axs[3].set_xlabel('Time')
    style_ax(axs[3])

    fig.savefig(output_dir / 'fig1_timeline_panels.png', dpi=220, bbox_inches='tight')
    save_json(output_dir / 'fig1_timeline_panels.png.meta.json', {
        'caption': 'Fig. 1. Reconstruction error and trip context over time',
        'description': 'Four-panel timeline with MSE, speed, light level, and battery level aggregated into 5-minute windows.'
    })
    plt.close(fig)

    # Fig 2: MSE histogram
    fig, ax = plt.subplots(figsize=(9, 5.5), constrained_layout=True)
    mse = df['ai_anomaly_score'].dropna()
    ax.hist(mse, bins=40)
    if summary.get('ai_score_mean') is not None:
        ax.axvline(summary['ai_score_mean'], linestyle='-', linewidth=1.2, label='mean')
    if summary.get('ai_score_p95') is not None:
        ax.axvline(summary['ai_score_p95'], linestyle='--', linewidth=1.2, label='p95')
    ax.axvline(0.15, linestyle=':', linewidth=1.2, label='thr')
    ax.set_title('Fig. 2. Distribution of reconstruction error')
    ax.set_xlabel('MSE score')
    ax.set_ylabel('Records')
    ax.legend()
    style_ax(ax)
    fig.savefig(output_dir / 'fig2_hist_mse.png', dpi=220, bbox_inches='tight')
    save_json(output_dir / 'fig2_hist_mse.png.meta.json', {
        'caption': 'Fig. 2. Distribution of reconstruction error',
        'description': 'Histogram of anomaly scores with mean, p95, and anomaly threshold markers.'
    })
    plt.close(fig)

    # Fig 3: speed segments
    fig, ax = plt.subplots(figsize=(8.5, 5), constrained_layout=True)
    ax.bar(spd['segment'], spd['score_mean'])
    ax.set_title('Fig. 3. Mean MSE by speed segment')
    ax.set_xlabel('Segment')
    ax.set_ylabel('Mean MSE')
    style_ax(ax)
    fig.savefig(output_dir / 'fig3_mse_by_speed.png', dpi=220, bbox_inches='tight')
    save_json(output_dir / 'fig3_mse_by_speed.png.meta.json', {
        'caption': 'Fig. 3. Mean MSE by speed segment',
        'description': 'Bar chart comparing mean anomaly score across stop, urban, regional, and highway segments.'
    })
    plt.close(fig)

    # Fig 4: visibility segments
    fig, ax = plt.subplots(figsize=(8.5, 5), constrained_layout=True)
    ax.bar(vis['segment'], vis['score_mean'])
    ax.set_title('Fig. 4. Mean MSE by visibility state')
    ax.set_xlabel('State')
    ax.set_ylabel('Mean MSE')
    style_ax(ax)
    fig.savefig(output_dir / 'fig4_mse_by_visibility.png', dpi=220, bbox_inches='tight')
    save_json(output_dir / 'fig4_mse_by_visibility.png.meta.json', {
        'caption': 'Fig. 4. Mean MSE by visibility state',
        'description': 'Bar chart comparing mean anomaly score across dark pocket, low-light, and exposed conditions.'
    })
    plt.close(fig)

    # Fig 5: MSE vs RSRP scatter
    scatter_df = df[['primary_rsrp', 'ai_anomaly_score']].dropna()
    if len(scatter_df) > 8000:
        scatter_df = scatter_df.sample(8000, random_state=42)
    fig, ax = plt.subplots(figsize=(8, 5.5), constrained_layout=True)
    ax.scatter(scatter_df['primary_rsrp'], scatter_df['ai_anomaly_score'], s=10, alpha=0.3)
    ax.set_title('Fig. 5. MSE versus RSRP')
    ax.set_xlabel('RSRP [dBm]')
    ax.set_ylabel('MSE score')
    style_ax(ax)
    fig.savefig(output_dir / 'fig5_mse_vs_rsrp.png', dpi=220, bbox_inches='tight')
    save_json(output_dir / 'fig5_mse_vs_rsrp.png.meta.json', {
        'caption': 'Fig. 5. MSE versus RSRP',
        'description': 'Scatter plot of anomaly score versus primary-cell RSRP.'
    })
    plt.close(fig)

    # Fig 6: charging states
    fig, ax = plt.subplots(figsize=(8.5, 5), constrained_layout=True)
    ax.bar(chg['segment'], chg['score_mean'].fillna(0))
    ax.set_title('Fig. 6. Mean MSE by charging state')
    ax.set_xlabel('State')
    ax.set_ylabel('Mean MSE')
    style_ax(ax)
    fig.savefig(output_dir / 'fig6_mse_by_charging.png', dpi=220, bbox_inches='tight')
    save_json(output_dir / 'fig6_mse_by_charging.png.meta.json', {
        'caption': 'Fig. 6. Mean MSE by charging state',
        'description': 'Bar chart comparing mean anomaly score across charging states.'
    })
    plt.close(fig)

    # Fig 7: sample share by speed segment
    fig, ax = plt.subplots(figsize=(8.5, 5), constrained_layout=True)
    ax.bar(spd['segment'], spd['samples'])
    ax.set_title('Fig. 7. Sample count by speed segment')
    ax.set_xlabel('Segment')
    ax.set_ylabel('Samples')
    style_ax(ax)
    fig.savefig(output_dir / 'fig7_speed_share.png', dpi=220, bbox_inches='tight')
    save_json(output_dir / 'fig7_speed_share.png.meta.json', {
        'caption': 'Fig. 7. Sample count by speed segment',
        'description': 'Bar chart showing how many records belong to each speed segment.'
    })
    plt.close(fig)

    # Fig 8: network types
    fig, ax = plt.subplots(figsize=(7.5, 5), constrained_layout=True)
    ax.bar(net['network'], net['samples'])
    ax.set_title('Fig. 8. Network type composition')
    ax.set_xlabel('Type')
    ax.set_ylabel('Samples')
    style_ax(ax)
    fig.savefig(output_dir / 'fig8_network_types.png', dpi=220, bbox_inches='tight')
    save_json(output_dir / 'fig8_network_types.png.meta.json', {
        'caption': 'Fig. 8. Network type composition',
        'description': 'Bar chart showing counts of records by network type.'
    })
    plt.close(fig)

    print(f'Wrote charts to: {output_dir}')


if __name__ == '__main__':
    main()