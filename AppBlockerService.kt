package com.example.focusandsalat

import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat

/**
 * Vérifie l'app ouverte toutes les 0,5 s pendant l'étude.
 * Une app bloquée consomme la réserve ; à 0, l'écran de blocage s'affiche et l'écran se verrouille.
 */
class AppBlockerService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var lastTick = System.currentTimeMillis()
    private var lastEvents = System.currentTimeMillis() - 5000
    private var lastLock = 0L
    private var current: String? = null
    private var acc = 0L

    private val loop = object : Runnable {
        override fun run() { tick(); handler.postDelayed(this, 500) }
    }

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        FocusManager.ensureChannels(this)
        val n = NotificationCompat.Builder(this, "service")
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle("Focus & Salat Pro")
            .setContentText("Étude active : surveillance en cours")
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34)
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(1, n)
        lastTick = System.currentTimeMillis()
        handler.removeCallbacks(loop)
        handler.post(loop)
        return START_STICKY
    }

    override fun onDestroy() { handler.removeCallbacks(loop); super.onDestroy() }

    @Suppress("DEPRECATION")
    private fun latestForeground(): String? {
        val usm = getSystemService(UsageStatsManager::class.java)
        val now = System.currentTimeMillis()
        val events = usm.queryEvents(lastEvents, now)
        lastEvents = now - 1500
        val e = UsageEvents.Event()
        var pkg: String? = null
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            if (e.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND && e.packageName != packageName) pkg = e.packageName
        }
        return pkg
    }

    private fun tick() {
        if (!FocusManager.isStudy(this)) { stopSelf(); return }
        val now = System.currentTimeMillis()
        val dt = now - lastTick
        lastTick = now
        current = latestForeground() ?: current
        val pkg = current ?: return
        if (pkg !in FocusManager.blocked(this)) { acc = 0; return }

        val q = FocusManager.quota(this)
        if (q > 0) {
            acc += dt
            if (acc >= 1000) {
                val s = (acc / 1000).toInt()
                acc %= 1000
                val left = (q - s).coerceAtLeast(0)
                FocusManager.setQuota(this, left)
                if (left == 0) showLock(lockScreenToo = true)
            }
        } else showLock(lockScreenToo = false)
    }

    private fun showLock(lockScreenToo: Boolean) {
        val now = System.currentTimeMillis()
        if (now - lastLock < 4000) return
        lastLock = now
        try { startActivity(FocusManager.overlayIntent(this, "quota")) } catch (_: Exception) {}
        if (lockScreenToo) FocusManager.lockScreen(this)
    }
}
