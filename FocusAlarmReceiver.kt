package com.example.focusandsalat

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Reçoit les alarmes : début d'étude, fin d'étude, prière. */
class FocusAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        when (i.action) {
            FocusManager.ACT_STUDY_START -> FocusManager.startStudy(c)
            FocusManager.ACT_STUDY_END -> FocusManager.stopStudy(c)
            FocusManager.ACT_PRAYER -> {
                val name = i.getStringExtra("name") ?: "prière"
                FocusManager.notifySalat(c, name)
                try { c.startActivity(FocusManager.overlayIntent(c, "salat", name)) } catch (_: Exception) {}
                FocusManager.lockScreen(c)
            }
        }
        FocusManager.scheduleAll(c) // prochaine occurrence (demain)
        if (i.action == FocusManager.ACT_PRAYER) {
            // Rafraîchit les heures du lendemain en ligne
            val pr = goAsync()
            Thread {
                try {
                    PrayerApi.fetch(FocusManager.city(c))?.let { FocusManager.setPrayerTimes(c, it) }
                    FocusManager.scheduleAll(c)
                } finally { pr.finish() }
            }.start()
        }
    }
}
