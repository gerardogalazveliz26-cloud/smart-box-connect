package cl.smartboxconnect.ejemplo;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.widget.TextView;
import cl.smartboxconnect.boxilink.BoxiLink;
import java.io.Closeable;
import java.io.IOException;

/** The host app's first screen. Its own content would go here; BoxiLink runs behind it. */
public class MainActivity extends Activity {
    private Closeable boxiLink;
    private TextView status;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        status = new TextView(this);
        status.setTextSize(20);
        status.setPadding(48, 48, 48, 48);
        setContentView(status);
        show(BoxiLink.state(this), BoxiLink.status(this));

        // 1. Follow the VPN state (optional: only to show it on screen).
        boxiLink = BoxiLink.listen(this, this::show);
        // 2. Connect at startup: Automático, permanente. Only this app goes through the VPN.
        BoxiLink.start(this, new BoxiLink.Options());
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        // 3. Android's one-time VPN permission comes back here.
        BoxiLink.onActivityResult(this, request, result);
    }

    private void show(BoxiLink.State state, String message) {
        status.setText("VPN: " + state + "\n" + message);
    }

    @Override protected void onDestroy() {
        try {
            boxiLink.close();
        } catch (IOException ignored) {
        }
        super.onDestroy();
    }
}
