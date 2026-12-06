package com.example.focusandsalat

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class Prayer(val name: String, val time: String, val on: Boolean)

/** Réserve, horaires, villes, apps bloquées et alarmes. */
object FocusManager {
    const val ACT_STUDY_START = "com.example.focusandsalat.STUDY_START"
    const val ACT_STUDY_END = "com.example.focusandsalat.STUDY_END"
    const val ACT_PRAYER = "com.example.focusandsalat.PRAYER"
    const val QUOTA_TOTAL = 7200 // 2 h par mois, en secondes

    val NAMES = listOf("Fajr", "Dhuhr", "Asr", "Maghrib", "Isha")
    private val DEFAULT_TIMES = listOf("05:30", "12:35", "15:45", "18:20", "19:45")
    val CITIES = listOf("Casablanca", "Rabat", "Marrakech", "Fes", "Tanger", "Agadir", "Meknes", "Oujda")
    private val DEFAULT_BLOCKED = setOf(
        "com.zhiliaoapp.musically", "com.instagram.android", "com.google.android.youtube",
        "com.facebook.katana", "com.snapchat.android"
    )

    private fun prefs(c: Context) = c.getSharedPreferences("focus", Context.MODE_PRIVATE)

    // ---- Réserve mensuelle ----
    fun quota(c: Context): Int {
        val p = prefs(c)
        val month = SimpleDateFormat("yyyy-MM", Locale.US).format(Date())
        if (p.getString("qm", "") != month) p.edit().putString("qm", month).putInt("q", QUOTA_TOTAL).apply()
        return p.getInt("q", QUOTA_TOTAL)
    }
    fun setQuota(c: Context, v: Int) = prefs(c).edit().putInt("q", v.coerceIn(0, QUOTA_TOTAL)).apply()

    // ---- Horaire d'étude ----
    fun start(c: Context) = prefs(c).getString("start", "14:00")!!
    fun end(c: Context) = prefs(c).getString("end", "16:00")!!
    fun setStudyTimes(c: Context, s: String, e: String) {
        prefs(c).edit().putString("start", s).putString("end", e).apply()
        scheduleAll(c)
    }
    fun minutes(t: String): Int { val a = t.split(":"); return a[0].toInt() * 60 + a[1].toInt() }
    fun inWindow(c: Context): Boolean {
        val cal = Calendar.getInstance()
        val n = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val s = minutes(start(c)); val e = minutes(end(c))
        return if (s < e) n in s until e else n >= s || n < e
    }
    fun isStudy(c: Context) = prefs(c).getBoolean("study", false)
    fun startStudy(c: Context) {
        prefs(c).edit().putBoolean("study", true).apply()
        ensureChannels(c)
        val i = Intent(c, AppBlockerService::class.java)
        if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i) else c.startService(i)
    }
    fun stopStudy(c: Context) {
        prefs(c).edit().putBoolean("study", false).apply()
        c.stopService(Intent(c, AppBlockerService::class.java))
    }

    // ---- Salat ----
    fun city(c: Context) = prefs(c).getString("city", "Casablanca")!!
    fun setCity(c: Context, v: String) = prefs(c).edit().putString("city", v).apply()
    fun prayers(c: Context): List<Prayer> {
        val p = prefs(c)
        return NAMES.mapIndexed { i, n -> Prayer(n, p.getString("t_$n", DEFAULT_TIMES[i])!!, p.getBoolean("on_$n", true)) }
    }
    fun setPrayerTime(c: Context, name: String, time: String) {
        prefs(c).edit().putString("t_$name", time).apply(); scheduleAll(c)
    }
    fun setPrayerOn(c: Context, name: String, on: Boolean) {
        prefs(c).edit().putBoolean("on_$name", on).apply(); scheduleAll(c)
    }
    fun setPrayerTimes(c: Context, times: List<String>) {
        val e = prefs(c).edit()
        NAMES.forEachIndexed { i, n -> e.putString("t_$n", times[i]) }
        e.apply()
    }

    // ---- Apps bloquées ----
    fun blocked(c: Context): Set<String> = prefs(c).getStringSet("blocked", DEFAULT_BLOCKED)!!.toSet()
    fun setBlocked(c: Context, s: Set<String>) = prefs(c).edit().putStringSet("blocked", HashSet(s)).apply()

    // ---- Alarmes ----
    private fun nextAt(t: String): Long {
        val cal = Calendar.getInstance()
        val m = minutes(t)
        cal.set(Calendar.HOUR_OF_DAY, m / 60); cal.set(Calendar.MINUTE, m % 60)
        cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
        if (cal.timeInMillis <= System.currentTimeMillis()) cal.add(Calendar.DAY_OF_YEAR, 1)
        return cal.timeInMillis
    }
    private fun pending(c: Context, code: Int, action: String, name: String? = null): PendingIntent {
        val i = Intent(c, FocusAlarmReceiver::class.java).setAction(action)
        if (name != null) i.putExtra("name", name)
        return PendingIntent.getBroadcast(c, code, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }
    private fun setAlarm(c: Context, at: Long, p: PendingIntent) {
        val am = c.getSystemService(AlarmManager::class.java)
        if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms())
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p)
        else am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p)
    }
    fun scheduleAll(c: Context) {
        val am = c.getSystemService(AlarmManager::class.java)
        setAlarm(c, nextAt(start(c)), pending(c, 1, ACT_STUDY_START))
        setAlarm(c, nextAt(end(c)), pending(c, 2, ACT_STUDY_END))
        prayers(c).forEachIndexed { i, p ->
            val pi = pending(c, 10 + i, ACT_PRAYER, p.name)
            if (p.on) setAlarm(c, nextAt(p.time), pi) else am.cancel(pi)
        }
    }

    // ---- Écran de blocage, verrouillage, notifications ----
    fun overlayIntent(c: Context, reason: String, name: String = ""): Intent =
        Intent(c, LockOverlayActivity::class.java)
            .putExtra("reason", reason).putExtra("name", name)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)

    fun lockScreen(c: Context) {
        val dpm = c.getSystemService(DevicePolicyManager::class.java)
        if (dpm.isAdminActive(ComponentName(c, MyDeviceAdminReceiver::class.java))) dpm.lockNow()
    }

    fun ensureChannels(c: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("service", "Surveillance", NotificationManager.IMPORTANCE_LOW))
        val ch = NotificationChannel("salat", "Alertes de prière", NotificationManager.IMPORTANCE_HIGH)
        ch.setSound(
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build()
        )
        nm.createNotificationChannel(ch)
    }

    fun notifySalat(c: Context, name: String) {
        ensureChannels(c)
        val pi = PendingIntent.getActivity(
            c, 99, overlayIntent(c, "salat", name),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(c, "salat")
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle("Heure de $name")
            .setContentText("La prière est meilleure que le divertissement.")
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM))
            .setFullScreenIntent(pi, true)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        try { c.getSystemService(NotificationManager::class.java).notify(2, n) } catch (_: SecurityException) {}
    }
}
