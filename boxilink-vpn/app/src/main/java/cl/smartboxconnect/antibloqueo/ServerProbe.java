package cl.smartboxconnect.antibloqueo;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * Measures which servers actually answer from this device and how fast, then orders the list
 * so the best ones are tried first. VPN Gate lists its servers by a score measured from Japan,
 * which is why picking them in list order almost always ended on a Japanese server.
 */
final class ServerProbe {
    interface Prober {
        /** Round-trip time in milliseconds, or -1 when the server did not answer. */
        long measure(GateServer server, int timeoutMs);
    }

    static final int TIMEOUT_MS = 1600;
    static final int MAX_PROBED = 64;
    private static final int THREADS = 24;
    private static final long BUDGET_MS = 4500;
    // UDP carries video better; prefer it unless TCP is clearly faster.
    private static final long TCP_PENALTY_MS = 60;
    private static final long LAST_GOOD_BONUS_MS = 40;
    private static final SecureRandom RANDOM = new SecureRandom();

    private ServerProbe() {}

    /**
     * Probes up to {@link #MAX_PROBED} servers in parallel and returns them ordered: servers that
     * answered first (fastest first), then the ones that did not answer, as a last resort.
     */
    static List<GateServer> rank(List<GateServer> servers, String lastGood, Prober prober) {
        List<GateServer> candidates = spread(servers);
        List<GateServer> probed = new ArrayList<>(candidates.subList(0, Math.min(MAX_PROBED, candidates.size())));
        for (GateServer server : servers) server.rtt = -1;
        ExecutorService pool = Executors.newFixedThreadPool(Math.max(1, Math.min(THREADS, probed.size())));
        try {
            List<Future<Long>> tasks = new ArrayList<>();
            for (GateServer server : probed) {
                tasks.add(pool.submit(() -> prober.measure(server, TIMEOUT_MS)));
            }
            long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(BUDGET_MS);
            for (int i = 0; i < tasks.size(); i++) {
                long left = Math.max(1, deadline - System.nanoTime());
                try {
                    Long rtt = tasks.get(i).get(left, TimeUnit.NANOSECONDS);
                    probed.get(i).rtt = rtt == null ? -1 : rtt;
                } catch (Exception ignored) {
                    // A probe that is late or failed simply counts as no answer.
                }
            }
        } finally {
            pool.shutdownNow();
        }
        List<GateServer> answered = new ArrayList<>();
        List<GateServer> silent = new ArrayList<>();
        for (GateServer server : candidates) (server.rtt >= 0 ? answered : silent).add(server);
        answered.sort(Comparator.comparingLong(server -> cost(server, lastGood)));
        answered.addAll(silent);
        return answered;
    }

    static long cost(GateServer server, String lastGood) {
        long cost = server.rtt;
        if (server.tcp) cost += TCP_PENALTY_MS;
        if (server.id().equals(lastGood)) cost -= LAST_GOOD_BONUS_MS;
        return cost;
    }

    /**
     * Interleaves countries (keeping VPN Gate's order inside each one) so a list dominated by a
     * single country still gets every country probed.
     */
    static List<GateServer> spread(List<GateServer> servers) {
        Map<String, List<GateServer>> byCountry = new LinkedHashMap<>();
        List<GateServer> ordered = new ArrayList<>(servers);
        ordered.sort(Comparator.comparingLong((GateServer server) -> -server.score));
        for (GateServer server : ordered) {
            byCountry.computeIfAbsent(server.country, key -> new ArrayList<>()).add(server);
        }
        List<GateServer> result = new ArrayList<>();
        for (int round = 0; result.size() < ordered.size(); round++) {
            for (List<GateServer> list : byCountry.values()) {
                if (round < list.size()) result.add(list.get(round));
            }
        }
        return result;
    }

    /** OpenVPN P_CONTROL_HARD_RESET_CLIENT_V2 with no tls-auth, as VPN Gate servers expect. */
    static byte[] hardReset() {
        byte[] packet = new byte[14];
        packet[0] = (byte) (7 << 3);
        byte[] session = new byte[8];
        RANDOM.nextBytes(session);
        System.arraycopy(session, 0, packet, 1, 8);
        // packet[9]: no ACKs; packet[10..13]: packet id 0.
        return packet;
    }

    /** True for P_CONTROL_HARD_RESET_SERVER_V2 or an ACK, i.e. a live OpenVPN server. */
    static boolean openVpnReply(byte[] data, int offset, int length) {
        if (length < 9) return false;
        int opcode = (data[offset] & 0xff) >> 3;
        return opcode == 8 || opcode == 5;
    }

    static final Prober NETWORK = (server, timeoutMs) -> {
        try {
            return server.tcp ? tcp(server.ip, server.port, timeoutMs) : udp(server.ip, server.port, timeoutMs);
        } catch (IOException | RuntimeException e) {
            return -1;
        }
    };

    static long udp(String ip, int port, int timeoutMs) throws IOException {
        try (DatagramSocket socket = new DatagramSocket()) {
            InetAddress address = InetAddress.getByName(ip);
            byte[] probe = hardReset();
            byte[] buffer = new byte[2048];
            // Two sends cover a single lost datagram on a weak Wi-Fi or mobile link.
            int[] waits = {timeoutMs / 2, timeoutMs - timeoutMs / 2};
            for (int wait : waits) {
                long start = System.nanoTime();
                socket.send(new DatagramPacket(probe, probe.length, address, port));
                long until = start + TimeUnit.MILLISECONDS.toNanos(wait);
                while (true) {
                    long left = TimeUnit.NANOSECONDS.toMillis(until - System.nanoTime());
                    if (left <= 0) break;
                    socket.setSoTimeout((int) left);
                    DatagramPacket reply = new DatagramPacket(buffer, buffer.length);
                    try {
                        socket.receive(reply);
                    } catch (SocketTimeoutException timeout) {
                        break;
                    }
                    if (address.equals(reply.getAddress()) && reply.getPort() == port
                            && openVpnReply(reply.getData(), reply.getOffset(), reply.getLength())) {
                        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
                    }
                }
            }
            return -1;
        }
    }

    static long tcp(String ip, int port, int timeoutMs) throws IOException {
        try (Socket socket = new Socket()) {
            socket.setTcpNoDelay(true);
            long start = System.nanoTime();
            socket.connect(new InetSocketAddress(InetAddress.getByName(ip), port), timeoutMs);
            long connected = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
            byte[] probe = hardReset();
            byte[] framed = new byte[probe.length + 2];
            framed[1] = (byte) probe.length;
            System.arraycopy(probe, 0, framed, 2, probe.length);
            OutputStream out = socket.getOutputStream();
            out.write(framed);
            out.flush();
            int left = (int) Math.max(200, timeoutMs - connected);
            socket.setSoTimeout(left);
            InputStream in = socket.getInputStream();
            byte[] reply = new byte[64];
            int read = 0;
            try {
                while (read < 11) {
                    int count = in.read(reply, read, reply.length - read);
                    if (count < 0) break;
                    read += count;
                }
            } catch (SocketTimeoutException timeout) {
                // Fall through: judged by what arrived.
            }
            // A port that accepts the connection but never speaks OpenVPN is not useful.
            return read >= 11 && openVpnReply(reply, 2, read - 2) ? connected : -1;
        }
    }
}
