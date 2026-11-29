package com.smartboxconnect.checker

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Servicio en primer plano: mantiene viva la revisión con la app en segundo plano o la pantalla apagada,
 * y muestra el avance en una notificación con botones Pausar/Continuar y Detener.
 */
class CheckerService : Service() {

    companion object {
        private const val CANAL = "revision"
        private const val ID_AVANCE = 1
        private const val ID_FIN = 2
        private const val PAUSAR = "pausar"
        private const val CONTINUAR = "continuar"
        private const val DETENER = "detener"

        /** Empieza (o retoma) la revisión y el servicio que la mantiene viva. */
        fun iniciar(ctx: Context) {
            Motor.iniciar()
            if (Motor.revisando) ContextCompat.startForegroundService(ctx, Intent(ctx, CheckerService::class.java))
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var ultimaNotificacion = 0L
    private var observando = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CANAL, getString(R.string.canal_notif), NotificationManager.IMPORTANCE_LOW)
            )
        }
        // Con la pantalla apagada, el procesador y el wifi siguen activos mientras revisa.
        wakeLock = (getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "sbcchecker:revision").apply { acquire(12 * 3_600_000L) }
        @Suppress("DEPRECATION")
        wifiLock = runCatching {
            (applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager)
                .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "sbcchecker:wifi").apply { acquire() }
        }.getOrNull()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            PAUSAR -> Motor.pausar()
            CONTINUAR -> Motor.continuar()
            DETENER -> Motor.detener()
        }
        ServiceCompat.startForeground(
            this, ID_AVANCE, notificacion(Motor.estado.value),
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0,
        )
        if (!observando) {
            observando = true
            scope.launch {
                Motor.estado.collect { e ->
                    val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    if (e.fase == Estado.Fase.TERMINADO || e.fase == Estado.Fase.INICIO || e.fase == Estado.Fase.LISTA) {
                        if (e.total > 0) nm.notify(ID_FIN, final(e))
                        ServiceCompat.stopForeground(this@CheckerService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                        stopSelf()
                        return@collect
                    }
                    // La notificación se actualiza como mucho cada 0,8 s.
                    val ahora = System.currentTimeMillis()
                    if (ahora - ultimaNotificacion > 800 || e.revisados == e.total) {
                        ultimaNotificacion = ahora
                        nm.notify(ID_AVANCE, notificacion(e))
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        runCatching { wakeLock?.release() }
        runCatching { wifiLock?.release() }
        super.onDestroy()
    }

    private fun abrirApp(): PendingIntent = PendingIntent.getActivity(
        this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun accion(accion: String, codigo: Int): PendingIntent = PendingIntent.getService(
        this, codigo, Intent(this, CheckerService::class.java).setAction(accion),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun notificacion(e: Estado): Notification {
        val pausado = e.fase == Estado.Fase.PAUSADO
        return NotificationCompat.Builder(this, CANAL)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle(getString(if (pausado) R.string.notif_pausado else R.string.notif_revisando))
            .setContentText(getString(R.string.progreso, e.revisados, e.total, e.funcionan, e.fallan))
            .setProgress(e.total.coerceAtLeast(1), e.revisados, e.total == 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(abrirApp())
            .addAction(
                0, getString(if (pausado) R.string.continuar else R.string.pausar),
                accion(if (pausado) CONTINUAR else PAUSAR, 1),
            )
            .addAction(0, getString(R.string.detener), accion(DETENER, 2))
            .build()
    }

    private fun final(e: Estado): Notification = NotificationCompat.Builder(this, CANAL)
        .setSmallIcon(R.drawable.ic_notif)
        .setContentTitle(getString(R.string.notif_terminado, e.funcionan))
        .setContentText(getString(R.string.progreso, e.revisados, e.total, e.funcionan, e.fallan))
        .setAutoCancel(true)
        .setContentIntent(abrirApp())
        .build()
}
