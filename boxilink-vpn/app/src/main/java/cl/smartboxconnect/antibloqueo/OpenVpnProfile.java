package cl.smartboxconnect.antibloqueo;

import android.content.Context;
import de.blinkt.openvpn.VpnProfile;
import de.blinkt.openvpn.core.ConfigParser;
import java.io.IOException;
import java.io.StringReader;

final class OpenVpnProfile {
    static VpnProfile parse(Context context, VpnGateFeed.Server server) throws Exception {
        ConfigParser parser = new ConfigParser();
        parser.parseConfig(new StringReader(server.configuration()));
        VpnProfile profile = parser.convertProfile();
        profile.mName = "VPN Gate · " + Core.COUNTRIES[Core.countryIndex(server.country)];
        profile.mProfileCreator = context.getPackageName();
        profile.mExpectTLSCert = true;
        if (profile.checkProfile(context) != de.blinkt.openvpn.R.string.no_error_found) {
            throw new IOException("El motor no admite este perfil UDP");
        }
        return profile;
    }
}
