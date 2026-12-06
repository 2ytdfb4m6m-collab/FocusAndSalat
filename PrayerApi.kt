package com.example.focusandsalat

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Heures de prière via l'API Aladhan, méthode 21 (ministère des Habous, Maroc). */
object PrayerApi {
    /** Retourne Fajr, Dhuhr, Asr, Maghrib, Isha au format HH:mm, ou null en cas d'échec. */
    fun fetch(city: String): List<String>? = try {
        val url = URL(
            "https://api.aladhan.com/v1/timingsByCity?city=" +
                URLEncoder.encode(city, "UTF-8") + "&country=Morocco&method=21"
        )
        val con = url.openConnection() as HttpURLConnection
        con.connectTimeout = 8000
        con.readTimeout = 8000
        val txt = con.inputStream.bufferedReader().use { it.readText() }
        val t = JSONObject(txt).getJSONObject("data").getJSONObject("timings")
        FocusManager.NAMES.map { t.getString(it).take(5) }
    } catch (_: Exception) {
        null
    }
}
