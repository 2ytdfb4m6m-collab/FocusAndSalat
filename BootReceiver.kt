package com.example.focusandsalat

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Reprogramme les alarmes et reprend le blocage après un redémarrage. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        FocusManager.scheduleAll(c)
        if (FocusManager.isStudy(c) || FocusManager.inWindow(c)) FocusManager.startStudy(c)
    }
}
