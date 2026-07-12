package com.example.connection;

import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.os.Build;

import org.json.JSONException;
import org.json.JSONObject;

public class ConnectivityCollector {

    private final ConnectivityManager connectivityManager;

    private volatile Network activeNetwork;
    private volatile NetworkCapabilities capabilities;
    private volatile LinkProperties linkProperties;

    public ConnectivityCollector(ConnectivityManager connectivityManager) {
        this.connectivityManager = connectivityManager;
    }

    private final ConnectivityManager.NetworkCallback callback =
            new ConnectivityManager.NetworkCallback() {

                @Override
                public void onAvailable(Network network) {
                    activeNetwork = network;
                }

                @Override
                public void onLost(Network network) {
                    if (network.equals(activeNetwork)) {
                        activeNetwork = null;
                        capabilities = null;
                        linkProperties = null;
                    }
                }

                @Override
                public void onCapabilitiesChanged(Network network,
                                                  NetworkCapabilities networkCapabilities) {

                    activeNetwork = network;
                    capabilities = networkCapabilities;
                }

                @Override
                public void onLinkPropertiesChanged(Network network,
                                                    LinkProperties lp) {

                    activeNetwork = network;
                    linkProperties = lp;
                }
            };

    public void start() {

        NetworkRequest request = new NetworkRequest.Builder()
                .build();

        connectivityManager.registerNetworkCallback(request, callback);

        activeNetwork = connectivityManager.getActiveNetwork();

        if (activeNetwork != null) {
            capabilities = connectivityManager.getNetworkCapabilities(activeNetwork);
            linkProperties = connectivityManager.getLinkProperties(activeNetwork);
        }
    }

    public void stop() {
        connectivityManager.unregisterNetworkCallback(callback);
    }

    public JSONObject collect() throws JSONException {

        JSONObject json = new JSONObject();

        JsonUtils.putSafe(json, "network_available", activeNetwork != null);

        if (capabilities != null) {

            JsonUtils.putSafe(json, "has_cellular",
                    capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR));

            JsonUtils.putSafe(json, "has_wifi",
                    capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI));

            JsonUtils.putSafe(json, "has_ethernet",
                    capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET));

            JsonUtils.putSafe(json, "has_vpn",
                    capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN));

            JsonUtils.putSafe(json, "internet",
                    capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET));

            JsonUtils.putSafe(json, "validated",
                    capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED));

            JsonUtils.putSafe(json, "not_metered",
                    capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED));

            JsonUtils.putSafe(json, "not_roaming",
                    capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_ROAMING));

            JsonUtils.putSafe(json, "not_restricted",
                    capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED));

            JsonUtils.putSafe(json, "foreground",
                    capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_FOREGROUND));

            JsonUtils.putSafe(json, "not_suspended",
                    capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_SUSPENDED));

            JsonUtils.putSafe(json, "temporarily_not_metered",
                    capabilities.hasCapability(
                            NetworkCapabilities.NET_CAPABILITY_TEMPORARILY_NOT_METERED));

            JsonUtils.putSafe(json,
                    "downstream_kbps",
                    capabilities.getLinkDownstreamBandwidthKbps());

            JsonUtils.putSafe(json,
                    "upstream_kbps",
                    capabilities.getLinkUpstreamBandwidthKbps());

            JsonUtils.putSafe(json,
                    "signal_strength",
                    capabilities.getSignalStrength());
        }

        if (linkProperties != null) {

            JsonUtils.putSafe(json,
                    "interface_name",
                    linkProperties.getInterfaceName());

            JsonUtils.putSafe(json,
                    "mtu",
                    linkProperties.getMtu());

            JsonUtils.putSafe(json,
                    "dns_servers",
                    linkProperties.getDnsServers());

            JsonUtils.putSafe(json,
                    "domains",
                    linkProperties.getDomains());

            JsonUtils.putSafe(json,
                    "private_dns",
                    linkProperties.getPrivateDnsServerName());
        }

        return json;
    }
}