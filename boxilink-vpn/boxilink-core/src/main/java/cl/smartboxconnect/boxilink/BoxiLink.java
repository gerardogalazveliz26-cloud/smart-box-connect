package cl.smartboxconnect.boxilink;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.net.Network;
import android.net.VpnService;
import android.os.Build;
import java.io.Closeable;
import java.io.IOException;
import java.util.List;

/**
 * Embeds BoxiLink in any app: when the app starts, the VPN connects in the background and
 * carries this app's traffic only. There is no BoxiLink screen; a small notification with a
 * "Desconectar" button stays visible while the VPN is on (Android requires it).
 *
 * <pre>
 * // In the first Activity of the host app:
 * protected void onCreate(Bundle state) {
 *     super.onCreate(state);
 *     BoxiLink.start(this, new BoxiLink.Options());          // Automático, permanente
 * }
 * protected void onActivityResult(int request, int result, Intent data) {
 *     super.onActivityResult(request, result, data);
 *     BoxiLink.onActivityResult(this, request, result);       // after the VPN permission
 * }
 * </pre>
 *
 * Android asks the user to accept the VPN once; after that {@link #start} connects silently.
 */
public final class BoxiLink {
    /** Request code used for Android's VPN permission dialog. */
    public static final int REQUEST_CODE = 0xB0C1;

    public enum State { IDLE, CONNECTING, CONNECTED }

    public interface Listener {
        /** Called on the main thread whenever the session changes. */
        void onChange(State state, String message);
    }

    /** Session settings. Defaults: Automático (fastest allowed country), permanent. */
    public static final class Options {
        String country = "AUTO";
        long seconds = Core.PERMANENT;

        /** "AUTO" or one of {@link #countryCodes()}: CA, SG, AE, JP, ID, IN, TH. */
        public Options country(String code) {
            if (!"AUTO".equals(code) && !Core.isCountry(code)) {
                throw new IllegalArgumentException("País no disponible: " + code);
            }
            country = code;
            return this;
        }

        /** 0 keeps the VPN on until {@link #stop}; 1 to 60 closes it after that many seconds. */
        public Options seconds(long value) {
            if (!Core.validDuration(value)) throw new IllegalArgumentException("Tiempo fuera de rango");
            seconds = value;
            return this;
        }
    }

    /** Result of {@link #measure}. */
    public static final class Measurement {
        public final int servers, answering;
        /** Fastest server, e.g. "Singapur · UDP · 85 ms", or empty when none answered. */
        public final String best;

        Measurement(int servers, int answering, String best) {
            this.servers = servers;
            this.answering = answering;
            this.best = best;
        }
    }

    private static final String PENDING_COUNTRY = "embeddedCountry", PENDING_SECONDS = "embeddedSeconds";

    private BoxiLink() {}

    /**
     * Connects the VPN for this app. Returns true when the session started (or was already on),
     * false when Android's VPN permission dialog was shown: pass the result to
     * {@link #onActivityResult} and the session starts once the user accepts.
     */
    public static boolean start(Activity activity, Options options) {
        if (SessionService.active) return true;
        prefs(activity).edit().putString(PENDING_COUNTRY, options.country)
                .putLong(PENDING_SECONDS, options.seconds).apply();
        Intent permission;
        try {
            permission = VpnService.prepare(activity);
        } catch (RuntimeException e) {
            Diagnostic.failure(activity, e);
            return false;
        }
        if (permission != null) {
            Diagnostic.stage(activity, "VPN_PERMISSION_REQUEST");
            activity.startActivityForResult(permission, REQUEST_CODE);
            return false;
        }
        return launch(activity);
    }

    /**
     * Forward the host Activity's onActivityResult here. Returns true when the result belonged
     * to BoxiLink (whether the user accepted or not).
     */
    public static boolean onActivityResult(Activity activity, int requestCode, int resultCode) {
        if (requestCode != REQUEST_CODE) return false;
        if (resultCode == Activity.RESULT_OK) {
            Diagnostic.stage(activity, "VPN_PERMISSION_GRANTED");
            launch(activity);
        } else {
            Diagnostic.stage(activity, "VPN_PERMISSION_DENIED");
            prefs(activity).edit().putString("phase", "IDLE")
                    .putString("status", "Android no autorizó la VPN").apply();
            activity.sendBroadcast(new Intent(SessionService.ACTION).setPackage(activity.getPackageName())
                    .putExtra("phase", "IDLE").putExtra("message", "Android no autorizó la VPN"));
        }
        return true;
    }

    private static boolean launch(Context context) {
        SharedPreferences prefs = prefs(context);
        Intent intent = new Intent(context, SessionService.class).setAction(SessionService.START)
                .putExtra(SessionService.EMBEDDED, true)
                .putExtra("country", prefs.getString(PENDING_COUNTRY, "AUTO"))
                .putExtra("duration", prefs.getLong(PENDING_SECONDS, Core.PERMANENT));
        try {
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent);
            else context.startService(intent);
            Diagnostic.stage(context, "START_SERVICE");
            return true;
        } catch (RuntimeException e) {
            Diagnostic.failure(context, e);
            return false;
        }
    }

    /** Disconnects the VPN. */
    public static void stop(Context context) {
        if (!SessionService.active) return;
        context.startService(new Intent(context, SessionService.class).setAction(SessionService.STOP));
    }

    public static boolean isActive() {
        return SessionService.active;
    }

    public static State state(Context context) {
        return state(SessionService.active ? prefs(context).getString("phase", "IDLE") : "IDLE");
    }

    /** Last status text, e.g. "Conectado · Singapur · UDP · permanente". */
    public static String status(Context context) {
        return prefs(context).getString("status", "");
    }

    static State state(String phase) {
        if ("READY".equals(phase) || "RUNNING".equals(phase)) return State.CONNECTED;
        if ("CONNECTING".equals(phase)) return State.CONNECTING;
        return State.IDLE;
    }

    /**
     * Receives every status change until the returned handle is closed (close it in onDestroy).
     */
    public static Closeable listen(Context context, Listener listener) {
        Context app = context.getApplicationContext();
        BroadcastReceiver receiver = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent intent) {
                String message = intent.getStringExtra("message");
                listener.onChange(state(intent.getStringExtra("phase")), message == null ? "" : message);
            }
        };
        IntentFilter filter = new IntentFilter(SessionService.ACTION);
        if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
        else app.registerReceiver(receiver, filter);
        return () -> {
            try {
                app.unregisterReceiver(receiver);
            } catch (RuntimeException ignored) {
                // Already closed.
            }
        };
    }

    /**
     * Downloads the server list and measures it from this device. Blocking (a few seconds):
     * call it from a background thread.
     */
    public static Measurement measure(Context context, String country) throws IOException {
        Network underlay = Underlay.find(context);
        List<GateServer> found = new VpnGateFeed(context.getCacheDir(), Underlay.opener(underlay))
                .servers(country, true);
        List<GateServer> ranked = ServerProbe.rank(found, prefs(context).getString("lastUdpServer", ""),
                ServerProbe.network(Underlay.binder(underlay)));
        int answering = 0;
        for (GateServer server : ranked) if (server.rtt >= 0) answering++;
        String best = answering == 0 ? "" : Core.countryName(ranked.get(0).country) + " · UDP · "
                + ranked.get(0).rtt + " ms";
        return new Measurement(found.size(), answering, best);
    }

    /** Local diagnostic report (no keys, profiles or server addresses), to copy for support. */
    public static String diagnostic(Context context) {
        return Diagnostic.report(context);
    }

    public static String[] countryCodes() {
        return java.util.Arrays.copyOfRange(Core.CODES, 1, Core.CODES.length);
    }

    public static String countryName(String code) {
        return Core.countryName(code);
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(Core.PREFS, Context.MODE_PRIVATE);
    }
}
