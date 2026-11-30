package cl.smartboxconnect.boxilink;

import android.util.Base64;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.net.ssl.HttpsURLConnection;

final class VpnGateFeed {
    private static final String ORIGIN = "https://www.vpngate.net";
    private static final long FRESH_MS = 10 * 60_000L;
    // A stale list is still far better than no list: VPN Gate's site is often slow or blocked.
    private static final long MAX_CACHE_AGE_MS = 24 * 60 * 60_000L;
    private static final int MAX_LIST = 4 * 1024 * 1024;
    private static final Pattern DOWNLOAD_PAGE =
            Pattern.compile("(?i)href\\s*=\\s*['\"](?:/en/|\\./)?do_openvpn\\.aspx\\?([^'\"]+)['\"]");

    static final class HttpError extends IOException {
        final int status;

        HttpError(int status) {
            super("VPN Gate HTTP " + status);
            this.status = status;
        }
    }

    interface Decoder {
        byte[] decode(String base64);
    }

    /** Opens a connection on a chosen network (the real one, outside the VPN). */
    interface Opener {
        URLConnection open(URL url) throws IOException;
    }

    private final File directory;
    private final Opener opener;

    VpnGateFeed(File directory, Opener opener) {
        this.directory = directory;
        this.opener = opener;
    }

    String download(String path) throws IOException {
        return get(path, GateProfile.MAX_PROFILE);
    }

    List<GateServer> servers(String country, boolean force) throws IOException {
        if (!"AUTO".equals(country) && !Core.isCountry(country)) {
            throw new IOException("País inválido");
        }
        final String csv = cached("vpngate.csv", "/api/iphone/", force);
        Map<String, String> countries = new LinkedHashMap<>();
        Map<String, GateServer> servers = csvServers(csv, countries, VpnGateFeed::base64);
        servers.values().removeIf(server -> !matches(country, server.country));
        // The CSV often carries a TCP-only profile for a server. When few UDP profiles remain,
        // add the separate official UDP profiles that servers publish on the web list.
        if (!countries.isEmpty() && servers.size() < 6) {
            try {
                addUdpDownloads(cached("vpngate.html", "/en/", force), countries, country, servers);
            } catch (IOException e) {
                if (servers.isEmpty()) throw e;
            }
        }
        return new ArrayList<>(servers.values());
    }

    private static byte[] base64(String encoded) {
        return Base64.decode(encoded, Base64.DEFAULT);
    }

    private static boolean matches(String selected, String country) {
        return "AUTO".equals(selected) || selected.equals(country);
    }

    static Map<String, GateServer> csvServers(String csv, Map<String, String> countries,
                                              Decoder decoder) throws IOException {
        Map<String, GateServer> servers = new LinkedHashMap<>();
        try (java.io.BufferedReader reader = new java.io.BufferedReader(new java.io.StringReader(csv))) {
            if (!"*vpn_servers".equals(reader.readLine())) throw new IOException("CSV inválido");
            String header = reader.readLine();
            if (header == null || !header.startsWith("#HostName,IP,")
                    || !header.endsWith(",OpenVPN_ConfigData_Base64")) {
                throw new IOException("Cabecera de VPN Gate inválida");
            }
            String line;
            while ((line = reader.readLine()) != null && !"*".equals(line)) {
                // HostName,IP,Score,Ping,Speed,CountryLong,CountryShort,... The Base64 config
                // is always the final field; operator and message in between may hold commas.
                String[] fields = line.split(",", 8);
                if (fields.length != 8) continue;
                String ip = fields[1];
                String country = fields[6];
                if (!Core.isCountry(country) || !GateProfile.publicAddress(ip)) continue;
                String previous = countries.putIfAbsent(ip, country);
                if (previous != null && !previous.equals(country)) continue;
                String encoded = line.substring(line.lastIndexOf(',') + 1).trim();
                if (encoded.length() > GateProfile.MAX_PROFILE * 2) continue;
                try {
                    String raw = new String(decoder.decode(encoded), StandardCharsets.UTF_8);
                    String config = GateProfile.normalize(raw, ip, 0);
                    GateServer server = new GateServer(country, ip, GateProfile.port(config),
                            number(fields[2]), config, null);
                    servers.putIfAbsent(server.id(), server);
                } catch (IllegalArgumentException | IOException ignored) {
                    // A TCP-only or malformed CSV profile can still have a published UDP download.
                }
            }
            if (line == null) throw new IOException("CSV de VPN Gate incompleto");
        }
        return servers;
    }

    private static long number(String value) {
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    static void addUdpDownloads(String html, Map<String, String> countries, String selected,
                                Map<String, GateServer> servers) {
        Matcher links = DOWNLOAD_PAGE.matcher(html);
        while (links.find()) {
            Map<String, String> query = new LinkedHashMap<>();
            for (String item : links.group(1).replace("&amp;", "&").split("&")) {
                String[] pair = item.split("=", 2);
                if (pair.length == 2) query.put(pair[0], pair[1]);
            }
            String ip = query.get("ip");
            String country = countries.get(ip);
            String hid = query.getOrDefault("hid", "");
            String sid = query.getOrDefault("sid", "");
            String udp = query.getOrDefault("udp", "");
            if (country == null || !matches(selected, country) || !hid.matches("[0-9]{1,16}")
                    || !sid.matches("[0-9]{1,16}") || !udp.matches("[0-9]{1,5}")) continue;
            int port = Integer.parseInt(udp);
            if (port < 1 || port > 65535) continue;
            String path = "/common/openvpn_download.aspx?/vpngate_" + ip + "_udp_" + port
                    + ".ovpn&hid=" + hid + "&host=" + ip + "&port=" + port + "&sid=" + sid + "&udp=1";
            GateServer server = new GateServer(country, ip, port, 0, null, path);
            servers.putIfAbsent(server.id(), server);
        }
    }

    private String cached(String filename, String path, boolean force) throws IOException {
        File file = new File(directory, filename);
        long age = System.currentTimeMillis() - file.lastModified();
        if (!force && age >= 0 && age < FRESH_MS) {
            try (InputStream in = new FileInputStream(file)) {
                return read(in, MAX_LIST);
            } catch (IOException ignored) {
                // Refresh on a missing or unreadable cache entry.
            }
        }
        String data;
        try {
            data = getWithRetry(path);
            if (filename.endsWith(".csv")) csvServers(data, new LinkedHashMap<>(), VpnGateFeed::base64);
            if (filename.endsWith(".html") && !DOWNLOAD_PAGE.matcher(data).find()) {
                throw new IOException("Lista web de VPN Gate inválida");
            }
        } catch (IOException error) {
            if (age < 0 || age > MAX_CACHE_AGE_MS) throw error;
            try (InputStream in = new FileInputStream(file)) {
                return read(in, MAX_LIST);
            } catch (IOException missing) {
                throw error;
            }
        }
        try {
            File temporary = File.createTempFile("vpngate-", ".tmp", directory);
            try {
                try (FileOutputStream out = new FileOutputStream(temporary)) {
                    out.write(data.getBytes(StandardCharsets.UTF_8));
                }
                temporary.renameTo(file);
            } finally {
                temporary.delete();
            }
        } catch (IOException ignored) {
            // A failed cache write does not discard a valid response.
        }
        return data;
    }

    private String getWithRetry(String path) throws IOException {
        try {
            return get(path, MAX_LIST);
        } catch (HttpError error) {
            if (error.status < 500) throw error;
        } catch (IOException transientError) {
            // One more try covers a dropped connection or a slow first DNS lookup.
        }
        return get(path, MAX_LIST);
    }

    private String get(String path, int maxBytes) throws IOException {
        HttpsURLConnection connection = (HttpsURLConnection) opener.open(new URL(ORIGIN + path));
        connection.setInstanceFollowRedirects(false);
        connection.setConnectTimeout(8000);
        connection.setReadTimeout(12000);
        try {
            int status = connection.getResponseCode();
            if (status != 200) throw new HttpError(status);
            try (InputStream in = connection.getInputStream()) {
                return read(in, maxBytes);
            }
        } finally {
            connection.disconnect();
        }
    }

    private static String read(InputStream in, int maximum) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int count;
        while ((count = in.read(buffer)) != -1) {
            if (Thread.currentThread().isInterrupted() || out.size() + count > maximum) {
                throw new IOException("Lectura de VPN Gate interrumpida o demasiado grande");
            }
            out.write(buffer, 0, count);
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }
}
