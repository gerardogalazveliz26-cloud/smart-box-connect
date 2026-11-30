package cl.smartboxconnect.antibloqueo;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class VpnGateFeedTest {
    private static String profile(String ip, String proto, int port) {
        return "client\ndev tun\nproto " + proto + "\nremote " + ip + " " + port
                + "\ncipher AES-128-CBC\nauth SHA1\nverb 3\n"
                + "<ca>\nYQ==\n</ca>\n<cert>\nYg==\n</cert>\n<key>\nYw==\n</key>\n";
    }

    private static String row(String host, String ip, long score, String country, String config) {
        String encoded = Base64.getEncoder().encodeToString(config.getBytes(StandardCharsets.UTF_8));
        return host + "," + ip + "," + score + ",20,100000000,Name," + country
                + ",5,1000,10,100,2weeks,Operator, with comma,Message," + encoded + "\n";
    }

    @Test public void readsUdpFromAllowedCountriesOnly() throws Exception {
        String csv = "*vpn_servers\n"
                + "#HostName,IP,Score,Ping,Speed,CountryLong,CountryShort,NumVpnSessions,Uptime,"
                + "TotalUsers,TotalTraffic,LogType,Operator,Message,OpenVPN_ConfigData_Base64\n"
                + row("a", "1.2.3.4", 900, "JP", profile("1.2.3.4", "udp", 1194))
                + row("b", "5.6.7.8", 500, "US", profile("5.6.7.8", "tcp", 443))
                + row("c", "9.9.9.9", 400, "TH", profile("9.9.9.9", "udp", 1195))
                + row("d", "10.0.0.1", 300, "IN", profile("10.0.0.1", "udp", 1194))
                + row("e", "11.0.0.1", 300, "KR", profile("11.0.0.1", "udp", 1194))
                + row("f", "12.0.0.1", 300, "AE", profile("12.0.0.1", "udp", 1194))
                + "*\n";
        Map<String, GateServer> servers = VpnGateFeed.csvServers(csv, new LinkedHashMap<>(),
                text -> Base64.getMimeDecoder().decode(text));
        assertEquals(3, servers.size());
        assertFalse(servers.containsKey("US/5.6.7.8:443"));
        assertFalse(servers.containsKey("KR/11.0.0.1:1194"));
        assertTrue(servers.containsKey("AE/12.0.0.1:1194"));
        assertEquals(900, servers.get("JP/1.2.3.4:1194").score);
        assertEquals(400, servers.get("TH/9.9.9.9:1195").score);
    }

    @Test public void selectorStillOffersAutomaticFirst() {
        assertEquals("AUTO", Core.CODES[0]);
        assertEquals(Core.CODES.length, Core.COUNTRIES.length);
        assertEquals(8, Core.CODES.length);
        for (String code : new String[]{"CA", "SG", "AE", "JP", "ID", "IN", "TH"}) {
            assertTrue(code, Core.isCountry(code));
        }
        assertFalse(Core.isCountry("US"));
        assertFalse(Core.isCountry("KR"));
        assertEquals("Emiratos Árabes Unidos", Core.countryName("AE"));
    }
}
