package cl.smartboxconnect.antibloqueo;
import cl.smartboxconnect.boxilink.Diagnostic;
public final class App extends android.app.Application {
    @Override public void onCreate(){
        super.onCreate();Thread.UncaughtExceptionHandler previous=Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread,error)->{
            Diagnostic.failure(getApplicationContext(),error);
            if(previous!=null)previous.uncaughtException(thread,error);
            else{android.os.Process.killProcess(android.os.Process.myPid());System.exit(1);}
        });
    }
}
