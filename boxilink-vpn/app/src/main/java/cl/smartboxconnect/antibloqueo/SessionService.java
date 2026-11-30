package cl.smartboxconnect.antibloqueo;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import de.blinkt.openvpn.VpnProfile;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class SessionService extends Service {
    static final String START = "START", STOP = "STOP", LAUNCHED = "LAUNCHED";
    static final String ACTION = "cl.smartboxconnect.antibloqueo.STATUS";
    static volatile boolean active;
    private static final String CHANNEL = "boxilink_openvpn";
    private static final int ID = 101;
    private static final int MAX_ATTEMPTS = 3;
    private static final long CONNECT_TIMEOUT_MS = 18_000L;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private OpenVpnSession openVpn;
    private List<VpnGateFeed.Server> servers = new ArrayList<>();
    private String phase = "IDLE", target = "", country = "AUTO";
    private int attempt;
    private long duration, deadline;
    private boolean closing;
    private String lastFailure = "";
    private final Runnable connectTimeout = () -> retry("El servidor UDP no respondió a tiempo");
    private final Runnable launchTimeout = () -> {
        if ("READY".equals(phase)) end("No se abrió la aplicación · VPN desconectada");
    };

    @Override public void onCreate() {
        super.onCreate();
        active = true;
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager.class).createNotificationChannel(
                    new NotificationChannel(CHANNEL, "BoxiLink OpenVPN UDP", NotificationManager.IMPORTANCE_LOW));
        }
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if ("IDLE".equals(phase) && !closing) startForeground(ID, notification("Preparando BoxiLink…"));
        if (STOP.equals(action)) end("Desconectado");
        else if (LAUNCHED.equals(action) && "READY".equals(phase)) {
            main.removeCallbacks(launchTimeout);
            if (duration == Core.PERMANENT) update("RUNNING", "OpenVPN UDP · permanente");
            else {
                deadline = SystemClock.elapsedRealtime() + duration * 1000;
                tick();
            }
        } else if (START.equals(action) && "IDLE".equals(phase) && !closing) {
            target = intent.getStringExtra("target");
            country = intent.getStringExtra("country");
            duration = intent.getLongExtra("duration", -1);
            if (target == null || target.isEmpty() || !Core.validDuration(duration)
                    || (!"AUTO".equals(country) && !Core.isCountry(country))) {
                end("No se pudo preparar la sesión");
            } else {
                Diagnostic.newAttempts(this);
                update("CONNECTING", "Buscando servidores OpenVPN UDP en VPN Gate…");
                worker.execute(this::loadServers);
            }
        } else if (action == null) end("Sesión anterior finalizada");
        return START_NOT_STICKY;
    }

    private void loadServers() {
        try {
            Diagnostic.stage(this, "FETCH_VPNGATE");
            List<VpnGateFeed.Server> found = new VpnGateFeed(getCacheDir()).servers(country, false);
            prefs().edit().putInt("publicCount", found.size()).apply();
            if (found.isEmpty()) {
                Diagnostic.stage(this, "NO_UDP_CANDIDATES");
                main.post(() -> end("Sin servidores UDP disponibles · "
                        + Core.COUNTRIES[Core.countryIndex(country)]));
                return;
            }
            String last = prefs().getString("lastUdpServer", "");
            found.sort((a, b) -> Boolean.compare(b.id().equals(last), a.id().equals(last)));
            main.post(() -> {
                if (closing) return;
                servers = found;
                tryNext();
            });
        } catch (IOException | RuntimeException e) {
            Diagnostic.stage(this, "CATALOG_FAILED");
            Diagnostic.failure(this, e);
            String detail = e instanceof VpnGateFeed.HttpError
                    ? " · HTTP " + ((VpnGateFeed.HttpError) e).status : "";
            main.post(() -> end("No se pudo consultar VPN Gate" + detail));
        }
    }

    private void tryNext() {
        if (closing) return;
        int limit = Math.min(MAX_ATTEMPTS, servers.size());
        if (attempt >= limit) {
            end("VPN UDP sin conexión · " + lastFailure);
            return;
        }
        VpnGateFeed.Server server = servers.get(attempt++);
        String label = Core.COUNTRIES[Core.countryIndex(server.country)];
        update("CONNECTING", "OpenVPN UDP · " + label + " · intento " + attempt + "/" + limit);
        worker.execute(() -> {
            try {
                VpnProfile profile = OpenVpnProfile.parse(this, server);
                main.post(() -> startTunnel(server, profile));
            } catch (Exception | LinkageError e) {
                Diagnostic.failure(this, e);
                main.post(() -> retry("No se pudo preparar el perfil UDP"));
            }
        });
    }

    private void startTunnel(VpnGateFeed.Server server, VpnProfile profile) {
        if (closing) return;
        try {
            openVpn = new OpenVpnSession(this, main, profile, new OpenVpnSession.Events() {
                @Override public void ready() {
                    if (closing || !"CONNECTING".equals(phase)) return;
                    main.removeCallbacks(connectTimeout);
                    prefs().edit().putString("lastUdpServer", server.id()).apply();
                    Diagnostic.stage(SessionService.this, "OPENVPN_CONNECTED");
                    Diagnostic.attempt(SessionService.this, attempt, "CONNECTED", true, 0, 0, null);
                    update("READY", "OpenVPN UDP conectado · abriendo aplicación");
                    main.postDelayed(launchTimeout, 120_000L);
                }

                @Override public void failed(String message) {
                    if ("CONNECTING".equals(phase)) retry(message);
                    else end(message);
                }
            });
            Diagnostic.stage(this, "OPENVPN_START");
            openVpn.start(profile, target);
            main.postDelayed(connectTimeout, CONNECT_TIMEOUT_MS);
        } catch (RuntimeException | LinkageError e) {
            Diagnostic.failure(this, e);
            retry("No se pudo iniciar el motor OpenVPN");
        }
    }

    private void retry(String message) {
        if (closing) return;
        main.removeCallbacks(connectTimeout);
        String code = openVpn == null ? "PROFILE_FAILED" : openVpn.failureCode();
        switch (code) {
            case "CERTIFICATE_FAILED": message = "Certificado rechazado"; break;
            case "CIPHER_FAILED": message = "Falló la negociación de cifrado"; break;
            case "CONFIG_FAILED": message = "OpenVPN rechazó el perfil"; break;
            default: break;
        }
        lastFailure = message;
        Diagnostic.attempt(this, attempt, code, false, 0, 0, null);
        if (!closeTunnel()) {
            end("Revisa el estado de la VPN en Android");
            return;
        }
        update("CONNECTING", message);
        main.postDelayed(this::tryNext, 750);
    }

    private void tick() {
        long remaining = deadline - SystemClock.elapsedRealtime();
        if (remaining <= 0) {
            end("Tiempo cumplido · OpenVPN desconectado");
            return;
        }
        update("RUNNING", "OpenVPN UDP · quedan " + (remaining + 999) / 1000 + " s");
        main.postDelayed(this::tick, Math.min(1000L, remaining));
    }

    private SharedPreferences prefs() {
        return getSharedPreferences(Core.PREFS, MODE_PRIVATE);
    }

    private Notification notification(String text) {
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class), flags);
        PendingIntent stop = PendingIntent.getService(this, 1,
                new Intent(this, SessionService.class).setAction(STOP), flags);
        Notification.Builder notification = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
        return notification.setSmallIcon(R.drawable.ic_shield).setContentTitle("BoxiLink VPN LAB")
                .setContentText(text).setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true)
                .addAction(new Notification.Action.Builder(null, "Desconectar", stop).build()).build();
    }

    private void update(String state, String message) {
        phase = state;
        prefs().edit().putString("phase", state).putString("status", message)
                .putString("target", target).apply();
        if (!"IDLE".equals(state)) getSystemService(NotificationManager.class).notify(ID, notification(message));
        sendBroadcast(new Intent(ACTION).setPackage(getPackageName()).putExtra("phase", state)
                .putExtra("message", message));
    }

    private boolean closeTunnel() {
        if (openVpn == null) return true;
        try {
            openVpn.stop();
            return true;
        } catch (RuntimeException e) {
            Diagnostic.failure(this, e);
            return false;
        } finally {
            openVpn = null;
        }
    }

    private void end(String message) {
        if (closing) return;
        closing = true;
        main.removeCallbacksAndMessages(null);
        if (!closeTunnel()) message = "Revisa el estado de la VPN en Android";
        active = false;
        update("IDLE", message);
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    @Override public void onDestroy() {
        if (!closing) end("Servicio VPN detenido");
        worker.shutdownNow();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) {
        return null;
    }
}
