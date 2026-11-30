package cl.smartboxconnect.antibloqueo;

import java.io.IOException;
import org.junit.Test;
import static org.junit.Assert.assertTrue;

public class UdpProfileTest {
    private static final String IP = "183.87.161.202";
    private static final String PROFILE = "client\ndev tun\nproto udp\nremote " + IP
            + " 1195\ncipher AES-128-CBC\nauth SHA1\n"
            + "<ca>\nYQ==\n</ca>\n<cert>\nYg==\n</cert>\n<key>\nYw==\n</key>\n";

    @Test public void acceptsCurrentVpnGateCipherOptions() throws IOException {
        String modern = PROFILE + "data-ciphers AES-256-GCM:AES-128-CBC\n"
                + "data-ciphers-fallback AES-128-CBC\n";
        String result = UdpProfile.normalize(modern.replace("\n", "\r\n"), IP, 1195);
        assertTrue(result.contains("data-ciphers AES-256-GCM:AES-128-CBC\n"));
        assertTrue(result.contains("data-ciphers-fallback AES-128-CBC\n"));
        assertTrue(result.contains("remote-cert-tls server\n"));
    }

    @Test public void acceptsAnOlderProfileWithThePublishedCipher() throws IOException {
        String result = UdpProfile.normalize(PROFILE, IP, 1195);
        assertTrue(result.contains("data-ciphers AES-128-CBC\n"));
        assertTrue(result.contains("data-ciphers-fallback AES-128-CBC\n"));
    }

    @Test(expected = IOException.class)
    public void rejectsUnsupportedCipherInsideList() throws IOException {
        UdpProfile.normalize(PROFILE + "data-ciphers AES-128-CBC:none\n", IP, 1195);
    }

    @Test(expected = IOException.class)
    public void rejectsTcpEvenWithValidCipherOptions() throws IOException {
        String tcp = PROFILE.replace("proto udp", "proto tcp") + "data-ciphers AES-128-CBC\n";
        UdpProfile.normalize(tcp, IP, 1195);
    }
}
