package cl.smartboxconnect.antibloqueo;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class UdpProfile {
    private static final Pattern BLOCK = Pattern.compile("<(ca|cert|key)>\\s*");
    private static final Pattern REMOTE = Pattern.compile("(?m)^remote [0-9.]+ ([0-9]+)$");
    private static final String AES_CIPHER = "AES-(?:128|192|256)-(?:CBC|GCM)";
    private static final Pattern AES_CIPHERS = Pattern.compile(AES_CIPHER + "(?::" + AES_CIPHER + "){0,5}");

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

    static String normalize(String raw, String ip, int expectedPort) throws IOException {
        if (!publicAddress(ip) || raw.length() > VpnGateFeed.MAX_PROFILE || raw.indexOf(0) >= 0) {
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
            String value = pair.length == 2 ? pair[1] : "";
            switch (option) {
                case "dev": case "proto": case "remote": case "cipher": case "auth":
                case "data-ciphers": case "data-ciphers-fallback":
                    if (directives.put(option, value) != null) throw invalid();
                    break;
                case "client": case "nobind": case "persist-key": case "persist-tun":
                    if (!value.isEmpty()) throw invalid();
                    break;
                case "verb":
                    if (!value.matches("[0-9]")) throw invalid();
                    break;
                case "resolv-retry":
                    if (!"infinite".equals(value)) throw invalid();
                    break;
                case "remote-cert-tls":
                    if (!"server".equals(value)) throw invalid();
                    break;
                default:
                    throw invalid();
            }
        }
        String remote = directives.getOrDefault("remote", "");
        String[] endpoint = remote.split("\\s+");
        String cipher = directives.getOrDefault("cipher", "");
        String ciphers = directives.getOrDefault("data-ciphers", cipher);
        String fallbackCipher = directives.getOrDefault("data-ciphers-fallback", cipher);
        String auth = directives.getOrDefault("auth", "");
        if (activeBlock != null || pem.size() != 3 || !pem.containsKey("ca")
                || !pem.containsKey("cert") || !pem.containsKey("key")
                || !"tun".equals(directives.get("dev"))
                || !("udp".equals(directives.get("proto")) || "udp4".equals(directives.get("proto")))
                || endpoint.length != 2 || !ip.equals(endpoint[0]) || !endpoint[1].matches("[0-9]{1,5}")
                || !cipher.matches(AES_CIPHER) || !AES_CIPHERS.matcher(ciphers).matches()
                || !fallbackCipher.matches(AES_CIPHER)
                || !auth.matches("SHA(?:1|256|384|512)")) throw invalid();
        int port = Integer.parseInt(endpoint[1]);
        if (port == 0 || port > 65535 || (expectedPort != 0 && port != expectedPort)) throw invalid();

        StringBuilder profile = new StringBuilder("client\ndev tun\nproto udp\nremote ")
                .append(ip).append(' ').append(port)
                .append("\nnobind\npersist-key\npersist-tun\nremote-cert-tls server\ncipher ")
                .append(cipher).append("\ndata-ciphers ").append(ciphers)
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

    private static IOException invalid() {
        return new IOException("Perfil UDP de VPN Gate incompatible");
    }
}
