package cl.smartboxconnect.boxilink;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import java.net.URL;

/**
 * The device's real internet connection (Wi-Fi, mobile data, Ethernet), never a VPN.
 *
 * <p>When BoxiLink runs inside a host app, the tunnel covers that same app. The server list
 * download and the speed probes are bound to the real network so they keep working while the
 * tunnel is down or being replaced, and they never measure a server through another server.
 */
final class Underlay {
    private Underlay() {}

    static Network find(Context context) {
        try {
            ConnectivityManager cm = context.getSystemService(ConnectivityManager.class);
            Network fallback = null;
            for (Network network : cm.getAllNetworks()) {
                NetworkCapabilities caps = cm.getNetworkCapabilities(network);
                if (caps == null || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                        || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)) continue;
                if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) return network;
                if (fallback == null) fallback = network;
            }
            return fallback;
        } catch (RuntimeException e) {
            return null;
        }
    }

    static ServerProbe.SocketBinder binder(Network network) {
        return network == null ? null : network::bindSocket;
    }

    static VpnGateFeed.Opener opener(Network network) {
        return network == null ? URL::openConnection : network::openConnection;
    }
}
