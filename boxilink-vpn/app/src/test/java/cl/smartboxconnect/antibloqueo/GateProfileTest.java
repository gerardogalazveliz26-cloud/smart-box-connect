package cl.smartboxconnect.antibloqueo;

import java.io.IOException;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class GateProfileTest {
    private static final String IP = "183.87.161.202";
    private static final String PROFILE = "client\ndev tun\nproto udp\nremote " + IP
            + " 1195\ncipher AES-128-CBC\nauth SHA1\n"
            + "<ca>\nYQ==\n</ca>\n<cert>\nYg==\n</cert>\n<key>\nYw==\n</key>\n";

    @Test public void acceptsCurrentVpnGateCipherOptions() throws IOException {
        String modern = PROFILE + "data-ciphers AES-256-GCM:AES-128-CBC\n"
                + "data-ciphers-fallback AES-128-CBC\n";
        String result = GateProfile.normalize(modern.replace("\n", "\r\n"), IP, 1195);
        assertTrue(result.contains("data-ciphers AES-256-GCM:AES-128-CBC\n"));
        assertTrue(result.contains("data-ciphers-fallback AES-128-CBC\n"));
        assertTrue(result.contains("remote-cert-tls server\n"));
    }

    @Test public void acceptsAnOlderProfileWithThePublishedCipher() throws IOException {
        String result = GateProfile.normalize(PROFILE, IP, 1195);
        assertTrue(result.contains("data-ciphers AES-128-CBC\n"));
        assertTrue(result.contains("data-ciphers-fallback AES-128-CBC\n"));
        assertTrue(result.contains("\nproto udp\n"));
    }

    @Test public void addsKeepaliveFastFailAndMssClamp() throws IOException {
        String result = GateProfile.normalize(PROFILE, IP, 1195);
        assertTrue(result.contains("\nping 10\nping-restart 40\n"));
        assertTrue(result.contains("\nconnect-timeout 10\n"));
        assertTrue(result.contains("\nmssfix 1360\n"));
    }

    @Test(expected = IOException.class)
    public void rejectsUnsupportedCipherInsideList() throws IOException {
        GateProfile.normalize(PROFILE + "data-ciphers AES-128-CBC:none\n", IP, 1195);
    }

    @Test(expected = IOException.class)
    public void rejectsTcp() throws IOException {
        GateProfile.normalize(PROFILE.replace("proto udp", "proto tcp"), IP, 0);
    }

    @Test(expected = IOException.class)
    public void rejectsTcpOnTheRemoteLine() throws IOException {
        GateProfile.normalize(PROFILE.replace("remote " + IP + " 1195", "remote " + IP + " 995 tcp"), IP, 0);
    }

    @Test public void acceptsUdp4AndReportsThePort() throws IOException {
        String result = GateProfile.normalize(PROFILE.replace("proto udp", "proto udp4"), IP, 0);
        assertTrue(result.contains("\nproto udp\n"));
        assertEquals(1195, GateProfile.port(result));
    }

    @Test public void dropsUnknownDirectivesInsteadOfRejectingTheServer() throws IOException {
        String extra = PROFILE + "verb 3\nfloat\nauth-user-pass\nscript-security 2\nup /bin/sh\n";
        String result = GateProfile.normalize(extra, IP, 1195);
        assertFalse(result.contains("script-security"));
        assertFalse(result.contains("up /bin/sh"));
        assertFalse(result.contains("auth-user-pass"));
    }

    @Test(expected = IOException.class)
    public void rejectsAnEndpointThatDoesNotMatchTheListedServer() throws IOException {
        GateProfile.normalize(PROFILE, "183.87.161.203", 0);
    }

    @Test(expected = IOException.class)
    public void rejectsPrivateAddresses() throws IOException {
        GateProfile.normalize(PROFILE.replace(IP, "192.168.1.1"), "192.168.1.1", 0);
    }
}
