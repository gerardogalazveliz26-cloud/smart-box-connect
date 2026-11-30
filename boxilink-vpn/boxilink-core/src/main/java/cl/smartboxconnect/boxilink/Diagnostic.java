package cl.smartboxconnect.boxilink;

import android.app.*;
import android.content.*;
import android.os.*;
import android.content.pm.PackageManager;
import java.text.SimpleDateFormat;
import java.util.*;

/** Local diagnostics only: no keys, profile contents, endpoints, tokens or exception messages. */
public final class Diagnostic {
    public static void stage(Context c,String stage){
        if(!stage.matches("[A-Z_]{1,40}"))return;
        android.content.SharedPreferences p=c.getSharedPreferences("diagnostic",0);
        String history=p.getString("history","")+System.currentTimeMillis()+" "+stage+"\n";
        String[] lines=history.split("\n");if(lines.length>20){StringBuilder b=new StringBuilder();for(int i=lines.length-20;i<lines.length;i++)b.append(lines[i]).append('\n');history=b.toString();}
        p.edit().putString("stage",stage).putString("history",history).putLong("stageTime",System.currentTimeMillis()).commit();
    }
    public static void failure(Context c,Throwable e){
        try{
            StringBuilder trace=new StringBuilder();Throwable t=e;
            for(int n=0;t!=null&&n<4;n++,t=t.getCause()){
                trace.append(t.getClass().getName()).append('\n');int count=0;
                for(StackTraceElement f:t.getStackTrace()){
                    String name=f.getClassName();if(name.startsWith("cl.smartboxconnect.")||name.startsWith("de.blinkt.openvpn.")||name.startsWith("android.app.")){
                        trace.append(" at ").append(f.getClassName()).append('.').append(f.getMethodName()).append(':').append(f.getLineNumber()).append('\n');if(++count==10)break;
                    }
                }
            }
            c.getSharedPreferences("diagnostic",0).edit().putString("failure",trace.toString()).putLong("failureTime",System.currentTimeMillis()).commit();
        }catch(Throwable ignored){}
    }
    static void newAttempts(Context c){c.getSharedPreferences("diagnostic",0).edit().remove("attempts").commit();}
    static void attempt(Context c,int number,String result,boolean handshake,long rx,long tx,String error){
        String safe=result.matches("[A-Z_]{1,40}")?result:"UNKNOWN";
        String type=error==null?"":error.replaceAll("[^A-Za-z0-9_.$]","");
        android.content.SharedPreferences p=c.getSharedPreferences("diagnostic",0);
        String line="Intento "+number+": "+safe+", handshake="+handshake+", rx="+Math.max(0,rx)+", tx="+Math.max(0,tx)+(type.isEmpty()?"":", error="+type)+"\n";
        p.edit().putString("attempts",p.getString("attempts","")+line).commit();
    }
    public static String report(Context c){
        StringBuilder b=new StringBuilder("BoxiLink VPN "+Core.VERSION+"\n");
        b.append("Equipo: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append("\nAndroid SDK: ").append(Build.VERSION.SDK_INT).append("\nABI: ").append(Arrays.toString(Build.SUPPORTED_ABIS)).append('\n');
        try{b.append("Paquete: ").append(c.getPackageManager().getPackageInfo(c.getPackageName(),0).versionName).append('\n');}catch(Exception ignored){}
        android.content.SharedPreferences p=c.getSharedPreferences("diagnostic",0),settings=c.getSharedPreferences(Core.PREFS,0);
        b.append("Etapa: ").append(p.getString("stage","SIN_INICIO")).append("\nServicio activo: ").append(SessionService.active).append("\nFase: ").append(settings.getString("phase","IDLE")).append('\n');
        try{b.append("Permiso VPN: ").append(android.net.VpnService.prepare(c)==null?"YA_AUTORIZADO":"PENDIENTE").append('\n');}catch(Exception e){b.append("Permiso VPN: ERROR ").append(e.getClass().getSimpleName()).append('\n');}
        if(Build.VERSION.SDK_INT>=33)b.append("Notificaciones: ").append(c.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED?"AUTORIZADAS":"PENDIENTES").append('\n');
        b.append("Públicos guardados (última descarga): ").append(settings.getInt("publicCount",0)).append('\n');
        b.append("Responden desde este equipo: ").append(settings.getInt("answeredCount",0)).append('\n');
        b.append("Mejor servidor medido: ").append(settings.getString("bestServer","sin medición")).append('\n');
        b.append("Estado visible: ").append(settings.getString("status","Listo")).append('\n');
        if(Build.VERSION.SDK_INT>=30){
            try{ActivityManager am=c.getSystemService(ActivityManager.class);
                for(ApplicationExitInfo exit:am.getHistoricalProcessExitReasons(c.getPackageName(),0,3))b.append("Salida anterior: motivo=").append(exit.getReason()).append(" hora=").append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss",Locale.ROOT).format(new Date(exit.getTimestamp()))).append('\n');
            }catch(Exception e){b.append("Historial de cierres no disponible\n");}
        }
        b.append("Resultados de conexión (sin perfiles ni IP):\n").append(p.getString("attempts","Todavía no hay intentos\n"));
        b.append("Historial local:\n").append(p.getString("history",""));
        String failure=p.getString("failure","");if(!failure.isEmpty())b.append("Última excepción (sin mensajes ni datos):\n").append(failure);
        b.append("No incluye claves, perfiles, IP de servidores, cuentas ni tokens.\n");return b.toString();
    }
}
