package cl.smartboxconnect.antibloqueo;
import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

public class MainActivity extends Activity {
    private static final int BLUE=BoxiTheme.CYAN,WHITE=BoxiTheme.SILVER,MUTED=BoxiTheme.MUTED,BG=BoxiTheme.BG,CARD=0xFF061326;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final Handler main=new Handler(Looper.getMainLooper());
    private Button connectButton;private ProgressBar progress;private Spinner countries;private TextView status,catalog,statusInline;private Button timeCard,appCard;private BoxiTheme.Hero hero;private String displayPhase="IDLE";
    private boolean visible,busy,launching,pendingAuthorization,pendingNotifications;
    private final List<AppTarget> appTargets = new ArrayList<>();
    private AppTarget selectedApp;
    private android.content.SharedPreferences prefs(){return getSharedPreferences(Core.PREFS,0);}
    private final BroadcastReceiver updates=new BroadcastReceiver(){public void onReceive(Context c,Intent i){
        String phase=i.getStringExtra("phase");if(phase!=null)displayPhase=phase;
        String message=i.getStringExtra("message");if(message!=null)show(message);
        if("READY".equals(i.getStringExtra("phase")))maybeLaunch();
        if("IDLE".equals(i.getStringExtra("phase")))setBusy(false);refreshAppearance();
    }};
    @Override public void onCreate(Bundle b){
        super.onCreate(b);getWindow().setStatusBarColor(BG);getWindow().setNavigationBarColor(BG);
        if(!SessionService.active&&!prefs().getString("phase","IDLE").equals("IDLE"))prefs().edit().putString("phase","IDLE").putString("status","Sesión anterior finalizada; vuelve a conectar").apply();
        displayPhase=prefs().getString("phase","IDLE");
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setBackground(new BoxiTheme.Backdrop());
        LinearLayout root=new LinearLayout(this);root.setOrientation(1);root.setPadding(dp(16),dp(12),dp(16),dp(24));
        if(Build.VERSION.SDK_INT>=35)root.setOnApplyWindowInsetsListener((v,insets)->{android.graphics.Insets s=insets.getInsets(WindowInsets.Type.systemBars());v.setPadding(dp(16)+s.left,dp(12)+s.top,dp(16)+s.right,dp(24)+s.bottom);return insets;});
        scroll.addView(root);setContentView(scroll);
        FrameLayout header=new FrameLayout(this);root.addView(header,new LinearLayout.LayoutParams(-1,dp(88)));
        BoxiTheme.Brand brand=new BoxiTheme.Brand(this);FrameLayout.LayoutParams brandLp=new FrameLayout.LayoutParams(-1,-1);brandLp.setMargins(dp(24),0,dp(48),0);header.addView(brand,brandLp);
        ImageButton gear=new ImageButton(this);gear.setImageDrawable(new BoxiTheme.Icon("gear",WHITE));gear.setBackground(new BoxiTheme.Glow(this,false));gear.setPadding(dp(12),dp(12),dp(12),dp(12));gear.setContentDescription("Ajustes y diagnóstico");FrameLayout.LayoutParams gearLp=new FrameLayout.LayoutParams(dp(50),dp(50),Gravity.RIGHT|Gravity.TOP);header.addView(gear,gearLp);gear.setOnClickListener(v->settings());
        LinearLayout body=new LinearLayout(this);boolean wide=getResources().getConfiguration().screenWidthDp>=700;body.setOrientation(wide?0:1);root.addView(body,new LinearLayout.LayoutParams(-1,-2));
        LinearLayout visual=new LinearLayout(this);visual.setOrientation(1);body.addView(visual,wide?new LinearLayout.LayoutParams(0,-2,1):new LinearLayout.LayoutParams(-1,-2));
        hero=new BoxiTheme.Hero(this);int heroHeight=Math.min(260,Math.max(180,(int)((getResources().getConfiguration().screenWidthDp-32)*(wide?.31:.61))));visual.addView(hero,new LinearLayout.LayoutParams(-1,dp(heroHeight)));
        status=new TextView(this);status.setGravity(Gravity.CENTER);status.setTextSize(20);status.setTypeface(Typeface.DEFAULT,Typeface.BOLD);status.setBackground(new BoxiTheme.Glow(this,false));status.setPadding(dp(12),dp(12),dp(12),dp(12));visual.addView(status,new LinearLayout.LayoutParams(-1,dp(58)));status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        TextView subtitle=addText(visual,"Servidores públicos de VPN Gate · el más rápido desde tu equipo",13,MUTED,false);subtitle.setGravity(Gravity.CENTER);
        LinearLayout controls=new LinearLayout(this);controls.setOrientation(1);body.addView(controls,wide?new LinearLayout.LayoutParams(0,-2,1):new LinearLayout.LayoutParams(-1,-2));
        LinearLayout mode=card(controls);LinearLayout modeHead=new LinearLayout(this);modeHead.setGravity(Gravity.CENTER_VERTICAL);mode.addView(modeHead);
        TextView modeTitle=addText(modeHead,"Modo de conexión",14,WHITE,true);modeTitle.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));TextView motorLabel=addText(modeHead,"OpenVPN UDP",11,BoxiTheme.CYAN,true);motorLabel.setPadding(dp(10),dp(8),dp(10),dp(8));
        LinearLayout countryRow=new LinearLayout(this);countryRow.setGravity(Gravity.CENTER_VERTICAL);mode.addView(countryRow);ImageView globe=new ImageView(this);globe.setImageDrawable(new BoxiTheme.Icon("globe",BoxiTheme.CYAN));countryRow.addView(globe,new LinearLayout.LayoutParams(dp(38),dp(38)));
        String[] countryLabels=Core.COUNTRIES.clone();countryLabels[0]="Automático · el más rápido";countries=spinner(countryRow,countryLabels);countries.setLayoutParams(new LinearLayout.LayoutParams(0,dp(62),1));countries.setContentDescription("País informado por la fuente pública");countries.setSelection(Core.countryIndex(prefs().getString("udpCountry","AUTO")));
        connectButton=button(controls,"CONECTAR",true,v->{if(SessionService.active||!displayPhase.equals("IDLE"))stopSession();else begin();});connectButton.setTextSize(25);connectButton.setTypeface(Typeface.DEFAULT,Typeface.BOLD);connectButton.setPadding(dp(24),dp(15),dp(24),dp(15));BoxiTheme.Icon power=new BoxiTheme.Icon("power",WHITE);power.setBounds(0,0,dp(30),dp(30));connectButton.setCompoundDrawables(power,null,null,null);connectButton.setCompoundDrawablePadding(dp(10));
        progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);progress.setIndeterminate(true);progress.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(BoxiTheme.CYAN));progress.setVisibility(View.GONE);controls.addView(progress,new LinearLayout.LayoutParams(-1,dp(6)));
        LinearLayout choices=new LinearLayout(this);choices.setBaselineAligned(false);controls.addView(choices,new LinearLayout.LayoutParams(-1,-2));
        timeCard=choice(choices,"clock","Tiempo activo\n10 segundos",v->chooseTime());appCard=choice(choices,"apps","Aplicación destino\nSeleccionar",v->chooseApp());
        loadApps();
        updateChoices();
        statusInline=addText(controls,prefs().getString("status","Listo para buscar servidores"),13,WHITE,false);statusInline.setGravity(Gravity.CENTER);statusInline.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        catalog=addText(controls,"VPN Gate · disponibilidad variable",11,MUTED,false);catalog.setGravity(Gravity.CENTER);
        TextView footer=addText(root,"SMART BOX CONNECT · Tecnología que conecta",12,WHITE,true);footer.setGravity(Gravity.CENTER);TextView lab=addText(root,Core.VERSION+" · OpenVPN UDP",10,MUTED,false);lab.setGravity(Gravity.CENTER);
        configureRemote(gear);
        refreshAppearance();IntentFilter f=new IntentFilter(SessionService.ACTION);if(Build.VERSION.SDK_INT>=33)registerReceiver(updates,f,Context.RECEIVER_NOT_EXPORTED);else registerReceiver(updates,f);
    }
    private void configureRemote(View gear){
        boolean tv=(getResources().getConfiguration().uiMode&android.content.res.Configuration.UI_MODE_TYPE_MASK)==android.content.res.Configuration.UI_MODE_TYPE_TELEVISION;
        View[] controls={gear,countries,connectButton,timeCard,appCard};for(View v:controls){v.setId(View.generateViewId());v.setFocusable(true);if(tv)v.setFocusableInTouchMode(true);}
        gear.setNextFocusDownId(countries.getId());countries.setNextFocusUpId(gear.getId());countries.setNextFocusDownId(connectButton.getId());
        connectButton.setNextFocusUpId(countries.getId());connectButton.setNextFocusDownId(timeCard.getId());
        timeCard.setNextFocusUpId(connectButton.getId());timeCard.setNextFocusRightId(appCard.getId());appCard.setNextFocusLeftId(timeCard.getId());appCard.setNextFocusUpId(connectButton.getId());
        if(tv)connectButton.post(()->connectButton.requestFocus());
    }
    private Button choice(LinearLayout parent,String icon,String title,View.OnClickListener action){
        Button b=button(parent,title,false,action);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,dp(98),1);lp.setMargins(dp(2),dp(8),dp(2),0);b.setLayoutParams(lp);b.setTextSize(14);b.setMaxLines(3);b.setGravity(Gravity.CENTER);b.setPadding(dp(12),dp(10),dp(12),dp(10));BoxiTheme.Icon drawable=new BoxiTheme.Icon(icon,BoxiTheme.CYAN);drawable.setBounds(0,0,dp(26),dp(26));b.setCompoundDrawables(null,drawable,null,null);return b;
    }
    private long chosenDuration() {
        long seconds = prefs().getLong("chosenDuration", 10);
        return Core.validDuration(seconds) ? seconds : 10;
    }

    private void updateChoices() {
        if (timeCard != null) timeCard.setText("Tiempo activo\n" + Core.durationLabel(chosenDuration()));
        if (appCard != null) {
            appCard.setText("Aplicación destino\n"
                    + (selectedApp == null ? "Sin aplicaciones" : selectedApp.label));
        }
    }

    private void chooseTime() {
        String[] labels = new String[Core.MAX_SECONDS + 1];
        for (int i = 0; i < labels.length; i++) labels[i] = Core.durationLabel(i);
        new AlertDialog.Builder(this).setTitle("Tiempo activo de la VPN")
                .setSingleChoiceItems(labels, (int) chosenDuration(), (dialog, seconds) -> {
                    prefs().edit().putLong("chosenDuration", seconds).apply();
                    updateChoices();
                    dialog.dismiss();
                }).setNegativeButton("Cerrar", null).show();
    }

    private void chooseApp() {
        loadApps();
        updateChoices();
        AlertDialog.Builder dialog = new AlertDialog.Builder(this).setTitle("Aplicación destino")
                .setNegativeButton("Cerrar", null);
        if (appTargets.isEmpty()) {
            dialog.setMessage("No se encontraron aplicaciones que puedas abrir").show();
            return;
        }
        PackageManager manager = getPackageManager();
        ArrayAdapter<AppTarget> adapter = new ArrayAdapter<AppTarget>(
                this, android.R.layout.select_dialog_singlechoice, appTargets) {
            @Override public View getView(int position, View recycled, ViewGroup parent) {
                CheckedTextView row = (CheckedTextView) super.getView(position, recycled, parent);
                AppTarget app = getItem(position);
                Drawable icon;
                try {
                    icon = app.activity.loadIcon(manager);
                } catch (RuntimeException unavailable) {
                    icon = manager.getDefaultActivityIcon();
                }
                if (icon == null) icon = manager.getDefaultActivityIcon();
                if (icon != null) icon.setBounds(0, 0, dp(36), dp(36));
                row.setCompoundDrawablesRelative(icon, null, null, null);
                row.setCompoundDrawablePadding(dp(12));
                row.setMinHeight(dp(60));
                return row;
            }
        };
        AlertDialog picker = dialog.setSingleChoiceItems(adapter, appTargets.indexOf(selectedApp),
                (d, position) -> {
                    selectedApp = adapter.getItem(position);
                    prefs().edit().putString("app", selectedApp.packageName).apply();
                    updateChoices();
                    d.dismiss();
                }).show();
        picker.getListView().setSelection(0);
    }
    private void settings() {
        String[] options = {"Ver / copiar diagnóstico", "Actualizar y medir servidores", "Cómo funciona y privacidad"};
        new AlertDialog.Builder(this).setTitle("BoxiLink · Ajustes").setItems(options, (dialog, index) -> {
            if (index == 0) diagnostic();
            else if (index == 1) refreshList();
            else about();
        }).setNegativeButton("Cerrar", null).show();
    }

    private void refreshList() {
        if (busy || SessionService.active) {
            problem("Desconecta la sesión para actualizar la lista");
            return;
        }
        String country = Core.CODES[countries.getSelectedItemPosition()];
        setBusy(true);
        show("Actualizando y midiendo servidores de VPN Gate…");
        worker.execute(() -> {
            try {
                List<GateServer> found = new VpnGateFeed(getCacheDir()).servers(country, true);
                List<GateServer> ranked = ServerProbe.rank(found,
                        prefs().getString("lastUdpServer", ""), ServerProbe.NETWORK);
                int answered = 0;
                for (GateServer server : ranked) if (server.rtt >= 0) answered++;
                int count = found.size(), live = answered;
                String best = live == 0 ? "" : Core.countryName(ranked.get(0).country) + " · UDP · "
                        + ranked.get(0).rtt + " ms";
                ui(() -> {
                    catalog.setText(count + " servidores · " + live + " responden · VPN Gate");
                    show(count == 0 ? "Sin servidores para esta selección"
                            : live == 0 ? "Ningún servidor respondió desde este equipo"
                            : "Mejor servidor ahora: " + best);
                    setBusy(false);
                });
            } catch (IOException | RuntimeException e) {
                Diagnostic.failure(this, e);
                ui(() -> {
                    setBusy(false);
                    problem("No se pudo consultar VPN Gate");
                });
            }
        });
    }

    private void refreshAppearance(){
        if(hero==null)return;BoxiTheme.State state=BoxiTheme.state(displayPhase,busy);hero.setState(state);
        boolean connected=state==BoxiTheme.State.CONNECTED,searching=state==BoxiTheme.State.CONNECTING;if(progress!=null)progress.setVisibility(searching?View.VISIBLE:View.GONE);
        status.setText(connected?"● Conectado · OpenVPN UDP":searching?("STOPPING".equals(displayPhase)?"● Desconectando…":"● Conectando…"):"● Desconectado");status.setTextColor(connected?BoxiTheme.CYAN:searching?BoxiTheme.AMBER:BoxiTheme.RED);
        boolean session=SessionService.active||!displayPhase.equals("IDLE");connectButton.setEnabled(!busy);connectButton.setText(session?"DESCONECTAR":busy?"BUSCANDO…":"CONECTAR");
        if(timeCard!=null)timeCard.setEnabled(!busy&&!session);if(appCard!=null)appCard.setEnabled(!busy&&!session);if(countries!=null)countries.setEnabled(!busy&&!session);
    }
    private int dp(int n){return (int)(n*getResources().getDisplayMetrics().density+.5f);}
    private TextView addText(LinearLayout p,String value,int size,int color,boolean bold){TextView t=new TextView(this);t.setText(value);t.setTextSize(size);t.setTextColor(color);if(bold)t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);t.setPadding(0,dp(5),0,dp(7));p.addView(t);return t;}
    private LinearLayout card(LinearLayout p){LinearLayout box=new LinearLayout(this);box.setOrientation(1);box.setPadding(dp(18),dp(14),dp(18),dp(14));GradientDrawable d=new GradientDrawable();d.setColor(CARD);d.setCornerRadius(dp(18));box.setBackground(new BoxiTheme.Glow(this,false));LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.setMargins(0,dp(18),0,dp(4));p.addView(box,lp);return box;}
    private Spinner spinner(LinearLayout p,String[] labels){Spinner s=new Spinner(this);s.setPopupBackgroundDrawable(new android.graphics.drawable.ColorDrawable(CARD));ArrayAdapter<String> a=new ArrayAdapter<String>(this,android.R.layout.simple_spinner_item,labels){
        private View style(View v){if(v instanceof TextView){TextView t=(TextView)v;t.setTextColor(WHITE);t.setTextSize(17);t.setPadding(dp(8),dp(14),dp(8),dp(14));}return v;}
        public View getView(int pos,View v,android.view.ViewGroup group){return style(super.getView(pos,v,group));}
        public View getDropDownView(int pos,View v,android.view.ViewGroup group){return style(super.getDropDownView(pos,v,group));}
    };a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);s.setAdapter(a);p.addView(s,new LinearLayout.LayoutParams(-1,dp(64)));return s;}
    private Button button(LinearLayout p,String title,boolean primary,View.OnClickListener listener){Button b=new Button(this);b.setText(title);b.setAllCaps(false);b.setTextColor(WHITE);b.setTextSize(primary?18:15);b.setMinHeight(dp(54));b.setBackground(new BoxiTheme.Glow(this,primary));LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.setMargins(0,dp(8),0,0);p.addView(b,lp);b.setOnClickListener(listener);return b;}
    private void show(String value){
        refreshAppearance();if(statusInline!=null)statusInline.setText(value);
        prefs().edit().putString("status",value).apply();
    }
    private void setBusy(boolean value){busy=value;if(progress!=null)progress.setVisibility(value?View.VISIBLE:View.GONE);refreshAppearance();}
    private void diagnostic(){
        String report=Diagnostic.report(this);
        new AlertDialog.Builder(this).setTitle("Diagnóstico local · "+Core.VERSION).setMessage(report).setNegativeButton("Cerrar",null).setPositiveButton("Copiar",(d,w)->{
            getSystemService(android.content.ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Diagnóstico SBC",report));Toast.makeText(this,"Diagnóstico copiado; puedes pegarlo en el chat",Toast.LENGTH_LONG).show();
        }).show();
    }
    private void problem(String value){show(value);Toast.makeText(this,value,Toast.LENGTH_LONG).show();}
    private void ui(Runnable r){main.post(()->{if(!isFinishing()&&!isDestroyed())r.run();});}
    private void loadApps() {
        PackageManager manager = getPackageManager();
        boolean tv = getSystemService(UiModeManager.class).getCurrentModeType()
                == android.content.res.Configuration.UI_MODE_TYPE_TELEVISION;
        String first = tv ? Intent.CATEGORY_LEANBACK_LAUNCHER : Intent.CATEGORY_LAUNCHER;
        String second = tv ? Intent.CATEGORY_LAUNCHER : Intent.CATEGORY_LEANBACK_LAUNCHER;
        Map<String, AppTarget> found = new HashMap<>();
        for (String category : new String[]{first, second}) {
            Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(category);
            for (ResolveInfo activity : manager.queryIntentActivities(launcher, 0)) {
                if (activity.activityInfo == null) continue;
                String name = activity.activityInfo.packageName;
                if (name.equals(getPackageName()) || found.containsKey(name)) continue;
                found.put(name, new AppTarget(name, activity.loadLabel(manager).toString(), activity));
            }
        }
        appTargets.clear();
        appTargets.addAll(found.values());
        appTargets.sort(Comparator.comparing((AppTarget app) -> !app.isXuper())
                .thenComparing(app -> app.label, String.CASE_INSENSITIVE_ORDER)
                .thenComparing(app -> app.packageName));
        selectedApp = found.get(prefs().getString("app", ""));
        if (selectedApp == null && !appTargets.isEmpty()) selectedApp = appTargets.get(0);
    }

    private static final class AppTarget {
        final String packageName;
        final String label;
        final ResolveInfo activity;

        AppTarget(String packageName, String label, ResolveInfo activity) {
            this.packageName = packageName;
            this.label = label;
            this.activity = activity;
        }

        boolean isXuper() {
            return label.toLowerCase(Locale.ROOT).contains("xuper")
                    || packageName.toLowerCase(Locale.ROOT).contains("xuper");
        }

        @Override public String toString() {
            return label + "  ·  " + packageName;
        }
    }
    private boolean vpnActive(){ConnectivityManager cm=getSystemService(ConnectivityManager.class);for(Network n:cm.getAllNetworks()){NetworkCapabilities c=cm.getNetworkCapabilities(n);if(c!=null&&c.hasTransport(NetworkCapabilities.TRANSPORT_VPN))return true;}return false;}
    private void begin(){
        Diagnostic.stage(this,"BUTTON");
        if(busy){problem("Espera a que termine la operación actual");return;}
        if(SessionService.active||!prefs().getString("phase","IDLE").equals("IDLE")){problem("Ya hay una sesión. Desconéctala antes de iniciar otra");return;}
        if(selectedApp == null){problem("Instala primero una aplicación para abrir");return;}
        if(vpnActive()){problem("Ya hay otra VPN activa. Desconéctala antes de continuar");return;}
        if (!prefs().getBoolean("vpnGateConsent", false)) {
            new AlertDialog.Builder(this).setTitle("Servidores públicos de VPN Gate")
                    .setMessage("La aplicación que elijas usará un servidor de terceros. VPN Gate registra conexiones. Selecciona Continuar para solicitar el permiso del sistema.")
                    .setNegativeButton("Cancelar", null)
                    .setPositiveButton("Continuar", (dialog, which) -> {
                        prefs().edit().putBoolean("vpnGateConsent", true).apply();
                        begin();
                    }).show();
            return;
        }
        prefs().edit().putString("app", selectedApp.packageName)
                .putString("udpCountry", Core.CODES[countries.getSelectedItemPosition()]).apply();
        setBusy(true);
        prepareVpn();
    }

    @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] result){
        super.onRequestPermissionsResult(request,permissions,result);
        if(request==40){
            if(result.length>0&&result[0]==PackageManager.PERMISSION_GRANTED)Diagnostic.stage(this,"NOTIFICATIONS_GRANTED");
            else{Diagnostic.stage(this,"NOTIFICATIONS_DENIED");Toast.makeText(this,"Sin avisos en la cortina: podrás desconectar desde esta app",Toast.LENGTH_LONG).show();}
            startSession();
        }
    }
    private void prepareVpn(){
        if(!visible){pendingAuthorization=true;return;}
        setBusy(true);show("Revisando permisos de Android…");
        try{
            Diagnostic.stage(this,"VPN_PERMISSION_CHECK");Intent grant=android.net.VpnService.prepare(this);
            if(grant!=null){Diagnostic.stage(this,"VPN_PERMISSION_REQUEST");show("Acepta la solicitud VPN de Android");startActivityForResult(grant,20);}
            else{Diagnostic.stage(this,"VPN_ALREADY_AUTHORIZED");show("Permiso VPN ya autorizado · preparando búsqueda…");afterVpnPermission();}
        }catch(RuntimeException e){Diagnostic.failure(this,e);setBusy(false);problem("Android no pudo abrir el permiso VPN. Abre Ver / copiar diagnóstico");}
    }
    private void afterVpnPermission(){
        if(!visible){pendingNotifications=true;return;}
        if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED&&!prefs().getBoolean("notificationPrompted",false)){
            prefs().edit().putBoolean("notificationPrompted",true).apply();Diagnostic.stage(this,"NOTIFICATIONS_REQUEST");
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},40);return;
        }
        startSession();
    }

    private void startSession() {
        if (!visible) {
            pendingNotifications = true;
            return;
        }
        if (vpnActive()) {
            setBusy(false);
            show("Otra VPN está activa. Desconéctala para continuar");
            return;
        }
        Diagnostic.stage(this, "START_SERVICE");
        Intent intent = new Intent(this, SessionService.class).setAction(SessionService.START)
                .putExtra("target", prefs().getString("app", ""))
                .putExtra("country", prefs().getString("udpCountry", "AUTO"))
                .putExtra("duration", chosenDuration());
        try {
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(intent);
            else startService(intent);
            displayPhase = "CONNECTING";
            setBusy(false);
            show("Buscando los servidores más rápidos…");
        } catch (RuntimeException e) {
            Diagnostic.failure(this, e);
            setBusy(false);
            problem("Android no permitió iniciar el servicio VPN");
        }
    }
    private void maybeLaunch(){
        if(!visible||launching||!prefs().getString("phase","").equals("READY"))return;
        String pkg=prefs().getString("target","");boolean tv=getSystemService(android.app.UiModeManager.class).getCurrentModeType()==android.content.res.Configuration.UI_MODE_TYPE_TELEVISION;Intent i=tv?getPackageManager().getLeanbackLaunchIntentForPackage(pkg):getPackageManager().getLaunchIntentForPackage(pkg);if(i==null)i=tv?getPackageManager().getLaunchIntentForPackage(pkg):getPackageManager().getLeanbackLaunchIntentForPackage(pkg);
        if(i==null){stopSession();show("No se pudo abrir la aplicación elegida");return;}
        launching=true;try{startActivity(i);startService(new Intent(this,SessionService.class).setAction(SessionService.LAUNCHED));finish();}
        catch(Exception e){launching=false;stopSession();show("Android no permitió abrir la aplicación");}
    }
    private void stopSession(){startService(new Intent(this,SessionService.class).setAction(SessionService.STOP));setBusy(false);}
    private void about() {
        new AlertDialog.Builder(this).setTitle("BoxiLink VPN " + Core.VERSION)
                .setMessage("VPN Gate publica servidores administrados por voluntarios. Su disponibilidad cambia y el proveedor registra conexiones. En Automático, BoxiLink mide desde tu equipo los servidores de Canadá, Singapur, Emiratos Árabes Unidos, Japón, Indonesia, India y Tailandia, y se conecta al que responde más rápido. Solo usa OpenVPN UDP. Si un servidor falla o se cae, cambia solo al siguiente; si se corta internet, espera y vuelve a conectar. Solo la aplicación seleccionada pasa por el túnel. El tiempo comienza después de abrir la app elegida. En Permanente la VPN sigue activa hasta desconectarla desde BoxiLink o la notificación.")
                .setPositiveButton("Cerrar", null).show();
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != 20) return;
        if (result == RESULT_OK) {
            Diagnostic.stage(this, "VPN_PERMISSION_GRANTED");
            afterVpnPermission();
        } else {
            Diagnostic.stage(this, "VPN_PERMISSION_DENIED");
            setBusy(false);
            show("Android no autorizó la VPN o canceló la solicitud");
        }
    }

    @Override protected void onResume(){super.onResume();visible=true;if(status!=null){displayPhase=prefs().getString("phase","IDLE");show(prefs().getString("status","Listo"));if(pendingAuthorization){pendingAuthorization=false;prepareVpn();}else if(pendingNotifications){pendingNotifications=false;afterVpnPermission();}else maybeLaunch();}}
    @Override protected void onPause(){visible=false;super.onPause();}
    @Override protected void onDestroy(){try{unregisterReceiver(updates);}catch(Exception ignored){}worker.shutdownNow();main.removeCallbacksAndMessages(null);super.onDestroy();}
}
