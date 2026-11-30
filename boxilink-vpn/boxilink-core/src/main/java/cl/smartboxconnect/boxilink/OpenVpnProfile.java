package cl.smartboxconnect.boxilink;

import android.content.Context;
import de.blinkt.openvpn.VpnProfile;
import de.blinkt.openvpn.core.ConfigParser;
import java.io.IOException;
import java.io.StringReader;

final class OpenVpnProfile {
    static VpnProfile parse(Context context, GateServer server, GateServer.Downloader downloader)
            throws Exception {
        ConfigParser parser = new ConfigParser();
        parser.parseConfig(new StringReader(server.configuration(downloader)));
        VpnProfile profile = parser.convertProfile();
        profile.mName = "VPN Gate · " + Core.countryName(server.country) + " · UDP";
        profile.mProfileCreator = context.getPackageName();
        profile.mExpectTLSCert = true;
        // Keep retrying the same server quietly for a while before BoxiLink moves to another one.
        profile.mConnectRetryMax = "-1";
        profile.mConnectRetry = "2";
        profile.mConnectRetryMaxTime = "10";
        if (profile.checkProfile(context) != de.blinkt.openvpn.R.string.no_error_found) {
            throw new IOException("El motor no admite este perfil OpenVPN");
        }
        return profile;
    }
}
