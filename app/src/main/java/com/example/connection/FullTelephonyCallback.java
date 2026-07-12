package com.example.connection;

import android.telephony.BarringInfo;
import android.telephony.CellIdentity;
import android.telephony.CellInfo;
import android.telephony.PhysicalChannelConfig;
import android.telephony.PreciseDataConnectionState;
import android.telephony.ServiceState;
import android.telephony.SignalStrength;
import android.telephony.TelephonyCallback;
import android.telephony.TelephonyDisplayInfo;

import androidx.annotation.NonNull;

import java.util.List;

public abstract class FullTelephonyCallback extends TelephonyCallback
        implements

        TelephonyCallback.ServiceStateListener,

        TelephonyCallback.SignalStrengthsListener,

        TelephonyCallback.CellInfoListener,

        TelephonyCallback.DisplayInfoListener,

        TelephonyCallback.DataConnectionStateListener,

        TelephonyCallback.DataActivityListener,

        TelephonyCallback.PhysicalChannelConfigListener,

        TelephonyCallback.BarringInfoListener,

        TelephonyCallback.RegistrationFailedListener,

        TelephonyCallback.PreciseDataConnectionStateListener {

    public interface Listener {
        void onServiceState(ServiceState serviceState);
        void onSignalStrength(SignalStrength signalStrength);
        void onCellInfo(List<CellInfo> cellInfo);
        void onDisplayInfo(TelephonyDisplayInfo info);
        void onDataConnectionState(int state, int networkType);
        void onPreciseDataConnectionState(PreciseDataConnectionState state);
        void onPhysicalChannelConfig(List<PhysicalChannelConfig> configs);
        void onBarringInfo(BarringInfo barringInfo);

        // POPRAWIONA LINIJKA:
        void onRegistrationFailed(CellIdentity cellIdentity, String chosenPlmn, int domain, int causeCode, int additionalCauseCode);
        void onDataActivity(int direction);
    }

    private final Listener listener;

    public FullTelephonyCallback(@NonNull Listener listener) {
        this.listener = listener;
    }

    @Override
    public void onServiceStateChanged(@NonNull ServiceState serviceState) {
        listener.onServiceState(serviceState);
    }

    @Override
    public void onSignalStrengthsChanged(@NonNull SignalStrength signalStrength) {
        listener.onSignalStrength(signalStrength);
    }

    @Override
    public void onCellInfoChanged(@NonNull List<CellInfo> cellInfo) {
        listener.onCellInfo(cellInfo);
    }

    @Override
    public void onDisplayInfoChanged(@NonNull TelephonyDisplayInfo telephonyDisplayInfo) {
        listener.onDisplayInfo(telephonyDisplayInfo);
    }

    @Override
    public void onDataConnectionStateChanged(int state, int networkType) {
        listener.onDataConnectionState(state, networkType);
    }

    @Override
    public void onPreciseDataConnectionStateChanged(
            @NonNull PreciseDataConnectionState state) {

        listener.onPreciseDataConnectionState(state);
    }

    @Override
    public void onPhysicalChannelConfigChanged(
            @NonNull List<PhysicalChannelConfig> configs) {

        listener.onPhysicalChannelConfig(configs);
    }

    @Override
    public void onBarringInfoChanged(@NonNull BarringInfo barringInfo) {
        listener.onBarringInfo(barringInfo);
    }

    // POPRAWIONA METODA OVERRIDE:
    @Override
    public void onRegistrationFailed(@NonNull CellIdentity cellIdentity, @NonNull String chosenPlmn, int domain, int causeCode, int additionalCauseCode) {
        listener.onRegistrationFailed(cellIdentity, chosenPlmn, domain, causeCode, additionalCauseCode);
    }

    @Override
    public void onDataActivity(int direction) {
        listener.onDataActivity(direction);
    }
}