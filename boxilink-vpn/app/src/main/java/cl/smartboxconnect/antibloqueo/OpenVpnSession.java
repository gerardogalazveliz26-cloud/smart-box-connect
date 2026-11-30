package cl.smartboxconnect.antibloqueo;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Handler;
import android.os.IBinder;
import de.blinkt.openvpn.VpnProfile;
import de.blinkt.openvpn.core.ConnectionStatus;
import de.blinkt.openvpn.core.LogItem;
import de.blinkt.openvpn.core.OpenVPNService;
import de.blinkt.openvpn.core.ProfileManager;
import de.blinkt.openvpn.core.VPNLaunchHelper;
import de.blinkt.openvpn.core.VpnStatus;
import java.util.Locale;

final class OpenVpnSession implements VpnStatus.StateListener, VpnStatus.LogListener, ServiceConnection {
    interface Events {
        void ready();
        void failed(String message);
    }

    private final Context context;
    private final Handler main;
    private final Events events;
    private final Intent service;
    private final String uuid;
    private OpenVPNService engine;
    private boolean bound;
    private volatile boolean closed;
    private boolean connected;
    private volatile String failureCode = "UDP_TIMEOUT";

    OpenVpnSession(Context context, Handler main, VpnProfile profile, Events events) {
        this.context = context.getApplicationContext();
        this.main = main;
        this.events = events;
        this.uuid = profile.getUUIDString();
        service = new Intent(this.context, OpenVPNService.class).setAction(OpenVPNService.START_SERVICE);
    }

    void start(VpnProfile profile, String target) {
        profile.mAllowedAppsVpn.clear();
        profile.mAllowedAppsVpn.add(target);
        profile.mAllowedAppsVpnAreDisallowed = false;
        ProfileManager.setTemporaryProfile(context, profile);
        VpnStatus.addStateListener(this);
        bound = context.bindService(service, this, Context.BIND_AUTO_CREATE);
        if (!bound) throw new IllegalStateException("OpenVPN service unavailable");
        VpnStatus.addLogListener(this);
        VPNLaunchHelper.startOpenVpn(profile, context);
    }

    @Override public void newLog(LogItem item) {
        if (closed) return;
        String line = item.getString(context).toLowerCase(Locale.ROOT);
        if (line.contains("verify error") || line.contains("verify eku error")
                || line.contains("verify ku error") || line.contains("certificate verify failed")) {
            failureCode = "CERTIFICATE_FAILED";
        } else if (line.contains("failed to negotiate cipher")
                || line.contains("no shared cipher") || line.contains("no common cipher")) {
            failureCode = "CIPHER_FAILED";
        } else if (line.contains("options error") || line.contains("error opening configuration file")) {
            failureCode = "CONFIG_FAILED";
        }
    }

    String failureCode() {
        return failureCode;
    }

    @Override public void updateState(String state, String message, int resource,
                                      ConnectionStatus level, Intent intent) {
        if (!uuid.equals(VpnStatus.getLastConnectedVPNProfile())) return;
        main.post(() -> {
            if (closed) return;
            if (level == ConnectionStatus.LEVEL_CONNECTED && !connected) {
                connected = true;
                events.ready();
            } else if (level == ConnectionStatus.LEVEL_AUTH_FAILED) {
                if ("UDP_TIMEOUT".equals(failureCode)) failureCode = "AUTH_FAILED";
                events.failed("OpenVPN rechazó las credenciales");
            } else if (connected && level != ConnectionStatus.LEVEL_CONNECTED) {
                events.failed("Se perdió la conexión OpenVPN");
            }
        });
    }

    @Override public void setConnectedVPN(String profile) {}

    @Override public void onServiceConnected(ComponentName name, IBinder binder) {
        if (binder instanceof OpenVPNService.LocalBinder)
            engine = ((OpenVPNService.LocalBinder) binder).getService();
    }

    @Override public void onServiceDisconnected(ComponentName name) {
        engine = null;
        if (!closed) events.failed("El servicio OpenVPN se detuvo");
    }

    void stop() {
        if (closed) return;
        closed = true;
        VpnStatus.removeStateListener(this);
        VpnStatus.removeLogListener(this);
        try {
            if (engine != null) engine.stopVPN(false);
        } catch (android.os.RemoteException ignored) {
            // Stopping the Android service also closes the tunnel.
        } finally {
            ProfileManager.setConntectedVpnProfileDisconnected(context);
            try {
                context.stopService(service);
            } finally {
                try {
                    if (bound) context.unbindService(this);
                } finally {
                    bound = false;
                    context.deleteFile("temporary-vpn-profile.vp");
                }
            }
        }
    }
}
