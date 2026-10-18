package com.example.connection;

import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.os.Handler;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;

/**
 * Sieć domyślna (Wi-Fi / komórkowa / brak) oraz sieć komórkowa (o ile istnieje).
 * Adresy IP nie są zapisywane - tylko informacja o rodzinach adresów.
 */
public class ConnectivityCollector {

    public interface Listener {
        void onDefaultNetworkChanged(String what, JSONObject details);

        void onCellularNetworkChanged(boolean available);
    }

    private final ConnectivityManager cm;
    private final Listener listener;

    private Network defaultNetwork;
    private NetworkCapabilities defaultCaps;
    private LinkProperties defaultLp;

    private Network cellularNetwork;
    private NetworkCapabilities cellularCaps;
    private LinkProperties cellularLp;

    private boolean started = false;

    public ConnectivityCollector(ConnectivityManager cm, Listener listener) {
        this.cm = cm;
        this.listener = listener;
    }

    private final ConnectivityManager.NetworkCallback defaultCallback = new ConnectivityManager.NetworkCallback() {
        @Override
        public void onAvailable(Network network) {
            defaultNetwork = network;
            notifyChange("available");
        }

        @Override
        public void onLost(Network network) {
            if (network.equals(defaultNetwork)) {
                defaultNetwork = null;
                defaultCaps = null;
                defaultLp = null;
                notifyChange("lost");
            }
        }

        @Override
        public void onCapabilitiesChanged(Network network, NetworkCapabilities caps) {
            defaultNetwork = network;
            defaultCaps = caps;
        }

        @Override
        public void onLinkPropertiesChanged(Network network, LinkProperties lp) {
            defaultNetwork = network;
            defaultLp = lp;
        }
    };

    private final ConnectivityManager.NetworkCallback cellularCallback = new ConnectivityManager.NetworkCallback() {
        @Override
        public void onAvailable(Network network) {
            cellularNetwork = network;
            if (listener != null) listener.onCellularNetworkChanged(true);
        }

        @Override
        public void onLost(Network network) {
            if (network.equals(cellularNetwork)) {
                cellularNetwork = null;
                cellularCaps = null;
                cellularLp = null;
                if (listener != null) listener.onCellularNetworkChanged(false);
            }
        }

        @Override
        public void onUnavailable() {
            if (listener != null) listener.onCellularNetworkChanged(false);
        }

        @Override
        public void onCapabilitiesChanged(Network network, NetworkCapabilities caps) {
            cellularNetwork = network;
            cellularCaps = caps;
        }

        @Override
        public void onLinkPropertiesChanged(Network network, LinkProperties lp) {
            cellularNetwork = network;
            cellularLp = lp;
        }
    };

    /**
     * @param requestCellular true = aktywnie zażądaj sieci komórkowej (requestNetwork). Android
     *                        utrzymuje wtedy połączenie danych komórkowych nawet przy aktywnym Wi-Fi
     *                        (domyślnie rozłącza je po walidacji Wi-Fi). Potrzebne dla generatora ruchu.
     *                        false = tylko nasłuch, bez wpływu na stan sieci.
     */
    public void start(Handler handler, boolean requestCellular) {
        if (started) return;
        cm.registerDefaultNetworkCallback(defaultCallback, handler);
        NetworkRequest cellularRequest = new NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build();
        if (requestCellular) {
            cm.requestNetwork(cellularRequest, cellularCallback, handler);
        } else {
            cm.registerNetworkCallback(cellularRequest, cellularCallback, handler);
        }
        started = true;
    }

    public void stop() {
        if (!started) return;
        try {
            cm.unregisterNetworkCallback(defaultCallback);
            cm.unregisterNetworkCallback(cellularCallback);
        } catch (IllegalArgumentException ignored) {
        }
        started = false;
    }

    /** Sieć komórkowa (do związania z nią testów ruchu) lub null. */
    public Network getCellularNetwork() {
        return cellularNetwork;
    }

    public JSONObject collect() throws JSONException {
        JSONObject json = new JSONObject();
        json.put("default", describe(defaultNetwork, defaultCaps, defaultLp));
        json.put("cellular", describe(cellularNetwork, cellularCaps, cellularLp));
        JsonUtils.putSafe(json, "restrict_background_status", cm.getRestrictBackgroundStatus());
        return json;
    }

    private void notifyChange(String what) {
        if (listener == null) return;
        try {
            listener.onDefaultNetworkChanged(what, describe(defaultNetwork, defaultCaps, defaultLp));
        } catch (JSONException ignored) {
        }
    }

    private static JSONObject describe(Network n, NetworkCapabilities caps, LinkProperties lp) throws JSONException {
        JSONObject json = new JSONObject();
        json.put("available", n != null);
        if (n == null) return json;

        if (caps != null) {
            JsonUtils.putSafe(json, "transport", transport(caps));
            JsonUtils.putSafe(json, "capabilities", caps.getCapabilities());
            JsonUtils.putSafe(json, "validated", caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED));
            JsonUtils.putSafe(json, "internet", caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET));
            JsonUtils.putSafe(json, "not_roaming", caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_ROAMING));
            JsonUtils.putSafe(json, "not_metered", caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED));
            JsonUtils.putSafe(json, "not_congested", caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_CONGESTED));
            JsonUtils.putSafe(json, "not_suspended", caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_SUSPENDED));
            JsonUtils.putSafe(json, "downstream_kbps", caps.getLinkDownstreamBandwidthKbps());
            JsonUtils.putSafe(json, "upstream_kbps", caps.getLinkUpstreamBandwidthKbps());
            int ss = caps.getSignalStrength();
            JsonUtils.putSafe(json, "signal_strength", ss == NetworkCapabilities.SIGNAL_STRENGTH_UNSPECIFIED ? null : ss);
        }
        if (lp != null) {
            JsonUtils.putSafe(json, "interface_name", lp.getInterfaceName());
            JsonUtils.putSafe(json, "mtu", lp.getMtu());
            boolean v4 = false, v6 = false;
            for (android.net.LinkAddress la : lp.getLinkAddresses()) {
                InetAddress a = la.getAddress();
                if (a instanceof Inet4Address) v4 = true;
                if (a instanceof Inet6Address && !a.isLinkLocalAddress()) v6 = true;
            }
            json.put("has_ipv4", v4);
            json.put("has_ipv6", v6);
            json.put("dns_server_count", lp.getDnsServers().size());
            JsonUtils.putSafe(json, "private_dns_active", lp.isPrivateDnsActive());
        }
        return json;
    }

    private static JSONArray transport(NetworkCapabilities caps) {
        JSONArray a = new JSONArray();
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) a.put("cellular");
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) a.put("wifi");
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) a.put("ethernet");
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) a.put("vpn");
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH)) a.put("bluetooth");
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_SATELLITE)) a.put("satellite");
        return a;
    }
}
