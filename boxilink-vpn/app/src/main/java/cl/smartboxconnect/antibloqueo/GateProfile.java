package cl.smartboxconnect.antibloqueo;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Rebuilds a VPN Gate OpenVPN profile from scratch. Only the endpoint, cipher settings and
 * certificates are taken from the published file; every other option comes from BoxiLink, so
 * unknown or unsafe directives in the source are dropped instead of passed to the engine.
 */
final class GateProfile {
    static final int MAX_PROFILE = 128 * 1024;
    private static final Pattern BLOCK = Pattern.compile("<(ca|cert|key)>\\s*");
    private static final Pattern REMOTE = Pattern.compile("(?m)^remote [0-9.]+ ([0-9]+)$");
    private static final String AES_CIPHER = "AES-(?:128|192|256)-(?:CBC|GCM)";
    private static final String LIST_CIPHER = "(?:" + AES_CIPHER + "|CHACHA20-POLY1305)";
    private static final Pattern CIPHER_LIST =
            Pattern.compile(LIST_CIPHER + "(?::" + LIST_CIPHER + "){0,7}");
    // MSS clamp that fits mobile networks, PPPoE and most TV box Wi-Fi without fragmenting.
    static final int MSS_FIX = 1360;

    static boolean publicAddress(String ip) {
        if (ip == null || !ip.matches("(?:[0-9]{1,3}\\.){3}[0-9]{1,3}")) return false;
        String[] parts = ip.split("\\.");
        int[] octets = new int[4];
        for (int i = 0; i < parts.length; i++) {
            octets[i] = Integer.parseInt(parts[i]);
            if (octets[i] > 255 || !parts[i].equals(Integer.toString(octets[i]))) return false;
        }
        int a = octets[0], b = octets[1], c = octets[2];
        return a != 0 && a != 10 && a != 127 && a < 224
                && !(a == 100 && b >= 64 && b <= 127)
                && !(a == 169 && b == 254) && !(a == 172 && b >= 16 && b <= 31)
                && !(a == 192 && (b == 168 || (b == 0 && (c == 0 || c == 2))))
                && !(a == 198 && (b == 18 || b == 19 || (b == 51 && c == 100)))
                && !(a == 203 && b == 0 && c == 113);
    }

    static boolean isTcp(String proto) {
        return proto != null && proto.matches("tcp4?(?:-client)?");
    }

    private static boolean isUdp(String proto) {
        return "udp".equals(proto) || "udp4".equals(proto);
    }

    static String normalize(String raw, String ip, int expectedPort) throws IOException {
        if (!publicAddress(ip) || raw.length() > MAX_PROFILE || raw.indexOf(0) >= 0) {
            throw invalid();
        }
        Map<String, String> pem = new LinkedHashMap<>();
        Map<String, String> directives = new LinkedHashMap<>();
        String activeBlock = null;
        StringBuilder body = new StringBuilder();
        for (String row : raw.split("\\r?\\n")) {
            String line = row.trim();
            if (activeBlock != null) {
                if (line.equals("</" + activeBlock + ">")) {
                    pem.put(activeBlock, body.toString());
                    activeBlock = null;
                    body.setLength(0);
                } else if (line.matches("(?:[A-Za-z0-9+/=]+|-----[A-Z ]+-----)?")) {
                    body.append(line).append('\n');
                } else {
                    throw invalid();
                }
                continue;
            }
            if (line.isEmpty() || line.startsWith("#") || line.startsWith(";")) continue;
            Matcher block = BLOCK.matcher(line);
            if (block.matches() && !pem.containsKey(block.group(1))) {
                activeBlock = block.group(1);
                continue;
            }
            String[] pair = line.split("\\s+", 2);
            String option = pair[0];
            String value = pair.length == 2 ? pair[1].trim() : "";
            switch (option) {
                case "dev": case "proto": case "remote": case "cipher": case "auth":
                case "data-ciphers": case "data-ciphers-fallback":
                    if (directives.put(option, value) != null) throw invalid();
                    break;
                default:
                    // Anything else (verb, nobind, float, comments the provider adds...) is
                    // ignored: the profile below is rebuilt with BoxiLink's own options.
                    break;
            }
        }
        String proto = directives.getOrDefault("proto", "udp");
        String[] endpoint = directives.getOrDefault("remote", "").split("\\s+");
        String cipher = directives.getOrDefault("cipher", "");
        String ciphers = directives.getOrDefault("data-ciphers", cipher);
        String fallbackCipher = directives.getOrDefault("data-ciphers-fallback", cipher);
        String auth = directives.getOrDefault("auth", "SHA1");
        // A transport given on the remote line ("remote ip port tcp") wins over proto.
        if (endpoint.length == 3) {
            proto = endpoint[2];
            endpoint = new String[]{endpoint[0], endpoint[1]};
        }
        boolean tcp = isTcp(proto);
        if (activeBlock != null || pem.size() != 3 || !pem.containsKey("ca")
                || !pem.containsKey("cert") || !pem.containsKey("key")
                || !"tun".equals(directives.getOrDefault("dev", "tun"))
                || !(tcp || isUdp(proto))
                || endpoint.length != 2 || !ip.equals(endpoint[0]) || !endpoint[1].matches("[0-9]{1,5}")
                || !cipher.matches(AES_CIPHER) || !CIPHER_LIST.matcher(ciphers).matches()
                || !fallbackCipher.matches(AES_CIPHER)
                || !auth.matches("SHA(?:1|256|384|512)")) throw invalid();
        int port = Integer.parseInt(endpoint[1]);
        if (port == 0 || port > 65535 || (expectedPort != 0 && port != expectedPort)) throw invalid();

        StringBuilder profile = new StringBuilder("client\ndev tun\nproto ")
                .append(tcp ? "tcp-client" : "udp").append("\nremote ")
                .append(ip).append(' ').append(port)
                .append("\nnobind\npersist-key\npersist-tun\nremote-cert-tls server")
                // Fail fast on a dead server so the next candidate is tried quickly.
                .append("\nconnect-timeout 10")
                // Detect a silent drop (Wi-Fi <-> mobile data, sleeping router) and recover on
                // the same server; NAT mappings on routers stay open with the 10 s ping.
                .append("\nping 10\nping-restart 40")
                .append("\nmssfix ").append(MSS_FIX)
                .append("\ncipher ").append(cipher)
                .append("\ndata-ciphers ").append(ciphers)
                .append("\ndata-ciphers-fallback ").append(fallbackCipher)
                .append("\nauth ").append(auth).append('\n');
        for (String name : new String[]{"ca", "cert", "key"}) {
            String content = pem.get(name).trim();
            if (content.isEmpty()) throw invalid();
            profile.append('<').append(name).append(">\n").append(content)
                    .append("\n</").append(name).append(">\n");
        }
        return profile.toString();
    }

    static int port(String profile) throws IOException {
        Matcher matcher = REMOTE.matcher(profile);
        if (!matcher.find()) throw invalid();
        return Integer.parseInt(matcher.group(1));
    }

    static boolean tcp(String profile) {
        return profile.contains("\nproto tcp-client\n");
    }

    private static IOException invalid() {
        return new IOException("Perfil OpenVPN de VPN Gate incompatible");
    }
}
