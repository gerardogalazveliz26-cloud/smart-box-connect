package cl.smartboxconnect.antibloqueo;

import cl.smartboxconnect.boxilink.Core;
import cl.smartboxconnect.boxilink.SessionService;

import android.app.*;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.ResolveInfo;
import android.graphics.*;
import android.os.Looper;
import android.view.*;
import android.widget.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import java.io.*;
import java.lang.reflect.*;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=33,application=Application.class,qualifiers="w393dp-h852dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class BoxiUiTest {
    private ActivityController<MainActivity> controller;
    @After public void clean(){if(controller!=null)controller.pause().stop().destroy();SessionService.active=false;}
    private MainActivity activity(){controller=Robolectric.buildActivity(MainActivity.class).create().start().resume().visible();shadowOf(Looper.getMainLooper()).idle();return controller.get();}
    private Object field(MainActivity a,String n)throws Exception{Field f=MainActivity.class.getDeclaredField(n);f.setAccessible(true);return f.get(a);}
    private void call(MainActivity a,String n)throws Exception{Method m=MainActivity.class.getDeclaredMethod(n);m.setAccessible(true);m.invoke(a);}
    @Test public void timerDialogOffersOneToSixtyAndPermanent() throws Exception {
        MainActivity activity = activity();
        Button time = (Button) field(activity, "timeCard");
        assertTrue(time.getText().toString().endsWith("10 segundos"));
        call(activity, "chooseTime");
        ListView list = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog().getListView();
        assertEquals(61, list.getCount());
        assertEquals("Permanente", list.getItemAtPosition(0));
        assertEquals("1 segundo", list.getItemAtPosition(1));
        assertEquals("60 segundos", list.getItemAtPosition(60));
        list.performItemClick(list.getChildAt(0), 0, 0);
        assertTrue(time.getText().toString().endsWith("Permanente"));
        assertEquals(0, activity.getSharedPreferences(Core.PREFS, 0).getLong("chosenDuration", -1));
    }
    @Test public void outOfRangeTimeFallsBackToTen() throws Exception {
        RuntimeEnvironment.getApplication().getSharedPreferences(Core.PREFS, 0)
                .edit().putLong("chosenDuration", 61).apply();
        assertTrue(((Button) field(activity(), "timeCard")).getText().toString().endsWith("10 segundos"));
    }
    @Test public void appPickerShowsXuperVariantsFirstWithIcons() throws Exception {
        MainActivity activity = activity();
        Intent mobile = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        Intent tv = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER);
        var manager = shadowOf(activity.getPackageManager());
        ResolveInfo regular = launchableApp("cl.test.browser", "A Navegador");
        ResolveInfo namedXuper = launchableApp("cl.test.player", "Xuper SBC");
        ResolveInfo packagedXuper = launchableApp("cl.test.xuper", "Z TV");
        manager.addResolveInfoForIntent(mobile, regular);
        manager.addResolveInfoForIntent(mobile, namedXuper);
        manager.addResolveInfoForIntent(tv, namedXuper);
        manager.addResolveInfoForIntent(tv, packagedXuper);

        call(activity, "chooseApp");
        ListView list = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog().getListView();
        assertEquals(3, list.getCount());
        assertTrue(list.getItemAtPosition(0).toString().startsWith("Xuper SBC"));
        assertTrue(list.getItemAtPosition(1).toString().startsWith("Z TV"));
        assertTrue(list.getItemAtPosition(2).toString().startsWith("A Navegador"));
        CheckedTextView row = (CheckedTextView) list.getAdapter().getView(1, null, list);
        assertNotNull(row.getCompoundDrawablesRelative()[0]);
        list.performItemClick(row, 1, 1);
        assertEquals("cl.test.xuper", activity.getSharedPreferences(Core.PREFS, 0).getString("app", ""));
    }

    private ResolveInfo launchableApp(String packageName, String label) {
        ResolveInfo launch = new ResolveInfo();
        launch.nonLocalizedLabel = label;
        launch.activityInfo = new ActivityInfo();
        launch.activityInfo.name = packageName + ".MainActivity";
        launch.activityInfo.packageName = packageName;
        launch.activityInfo.applicationInfo = new ApplicationInfo();
        launch.activityInfo.applicationInfo.packageName = packageName;
        return launch;
    }
    @Test public void verifiedStateOnly(){
        assertEquals(BoxiTheme.State.DISCONNECTED,BoxiTheme.state("IDLE",false));assertEquals(BoxiTheme.State.DISCONNECTED,BoxiTheme.state("ERROR",false));assertEquals(BoxiTheme.State.CONNECTING,BoxiTheme.state("VERIFYING",false));assertEquals(BoxiTheme.State.CONNECTED,BoxiTheme.state("READY",false));assertEquals(BoxiTheme.State.CONNECTED,BoxiTheme.state("RUNNING",false));
    }
    @Test public void rendersPhone()throws Exception{MainActivity a=activity();capture(a,"boxilink-phone.png",786,1704);}
    @Test @Config(qualifiers="w960dp-h540dp-land-xhdpi") public void rendersWide()throws Exception{MainActivity a=activity();capture(a,"boxilink-wide.png",1920,1080);}
    @Test public void robotAppearsOnlyForVerifiedPhase()throws Exception{
        MainActivity a=activity();Field phase=MainActivity.class.getDeclaredField("displayPhase");phase.setAccessible(true);phase.set(a,"VERIFYING");call(a,"refreshAppearance");assertEquals("● Conectando…",((TextView)field(a,"status")).getText().toString());
        phase.set(a,"RUNNING");call(a,"refreshAppearance");assertEquals("● Conectado · OpenVPN UDP",((TextView)field(a,"status")).getText().toString());
        // Rendered state fixture only: no real network or VPN is created by this test.
        View hero=(View)field(a,"hero");hero.measure(View.MeasureSpec.makeMeasureSpec(720,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(440,View.MeasureSpec.EXACTLY));hero.layout(0,0,720,440);hero.draw(new Canvas(Bitmap.createBitmap(720,440,Bitmap.Config.ARGB_8888)));Field art=BoxiTheme.Hero.class.getDeclaredField("robot");art.setAccessible(true);assertNotNull(art.get(hero));
    }
    @Test @Config(qualifiers="w960dp-h540dp-land-television-xhdpi") public void remoteReachesTimeAppCountryAndSettings()throws Exception{
        MainActivity a=activity();View root=a.getWindow().getDecorView();root.measure(View.MeasureSpec.makeMeasureSpec(1920,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(1080,View.MeasureSpec.EXACTLY));root.layout(0,0,1920,1080);
        Button connect=(Button)field(a,"connectButton"),time=(Button)field(a,"timeCard"),app=(Button)field(a,"appCard");Spinner country=(Spinner)field(a,"countries");
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().setInTouchMode(false);shadowOf(Looper.getMainLooper()).idle();connect.requestFocus();assertTrue("D-pad focus on Conectar",connect.hasFocus());assertSame(time,connect.focusSearch(View.FOCUS_DOWN));assertSame(app,time.focusSearch(View.FOCUS_RIGHT));assertSame(time,app.focusSearch(View.FOCUS_LEFT));assertSame(connect,app.focusSearch(View.FOCUS_UP));assertSame(country,connect.focusSearch(View.FOCUS_UP));
        View gear=country.focusSearch(View.FOCUS_UP);assertEquals("Ajustes y diagnóstico",gear.getContentDescription().toString());
        time.requestFocus();a.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_DPAD_CENTER));a.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP,KeyEvent.KEYCODE_DPAD_CENTER));shadowOf(Looper.getMainLooper()).idle();assertEquals(61,org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog().getListView().getCount());
    }
    @Test public void manifestExposesTvLauncherAndBrandAssets()throws Exception{
        MainActivity a=activity();android.content.pm.ApplicationInfo info=a.getPackageManager().getApplicationInfo(a.getPackageName(),0);assertEquals(R.drawable.boxilink_icon,info.icon);assertEquals(R.drawable.boxilink_tv_banner,info.banner);
        android.content.Intent launch=new android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_LEANBACK_LAUNCHER).setPackage(a.getPackageName());assertFalse(a.getPackageManager().queryIntentActivities(launch,0).isEmpty());
        BitmapFactory.Options o=new BitmapFactory.Options();o.inScaled=false;Bitmap icon=BitmapFactory.decodeResource(a.getResources(),info.icon,o),banner=BitmapFactory.decodeResource(a.getResources(),info.banner,o);assertNotNull(icon);assertEquals(icon.getWidth(),icon.getHeight());assertNotNull(banner);assertEquals(16d/9d,(double)banner.getWidth()/banner.getHeight(),.01);
    }
    private void capture(MainActivity a,String name,int w,int h)throws Exception{
        View root=a.getWindow().getDecorView();root.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));root.layout(0,0,w,h);Bitmap b=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);root.draw(new Canvas(b));File dir=new File("build/boxilink-preview");dir.mkdirs();try(OutputStream out=new FileOutputStream(new File(dir,name))){assertTrue(b.compress(Bitmap.CompressFormat.PNG,100,out));}Field art=BoxiTheme.Hero.class.getDeclaredField("normal");art.setAccessible(true);assertNotNull("Original artwork must decode",art.get(field(a,"hero")));assertTrue(((Button)field(a,"connectButton")).getWidth()>0);assertEquals("● Desconectado",((TextView)field(a,"status")).getText().toString());
    }
}
