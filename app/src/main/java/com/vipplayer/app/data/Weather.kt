package com.vipplayer.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject

/** Current weather where the device is. */
data class WeatherNow(val city: String, val tempC: Int, val code: Int)

/**
 * Keyless services: the city comes from the internet address (ipapi.co, or
 * ip-api.com as a fallback) and the weather from Open-Meteo. Cached for 30 minutes.
 */
object Weather {
    private var cache: Pair<Long, WeatherNow>? = null

    private fun json(url: String): JSONObject? = runCatching {
        Net.client.newCall(Request.Builder().url(url).header("User-Agent", "VIPPlayer").build()).execute().use { r ->
            if (!r.isSuccessful) null else JSONObject(r.body?.string() ?: "")
        }
    }.getOrNull()

    suspend fun now(): WeatherNow? = withContext(Dispatchers.IO) {
        cache?.takeIf { System.currentTimeMillis() - it.first < 30 * 60_000 }?.let { return@withContext it.second }
        var city = ""
        var lat = Double.NaN
        var lon = Double.NaN
        json("https://ipapi.co/json/")?.takeIf { !it.optBoolean("error") }?.let {
            city = it.optString("city")
            lat = it.optDouble("latitude")
            lon = it.optDouble("longitude")
        }
        if (lat.isNaN() || lon.isNaN()) {
            json("http://ip-api.com/json/?fields=status,city,lat,lon")?.takeIf { it.optString("status") == "success" }?.let {
                city = it.optString("city")
                lat = it.optDouble("lat")
                lon = it.optDouble("lon")
            }
        }
        if (lat.isNaN() || lon.isNaN()) return@withContext null
        val w = json("https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon&current=temperature_2m,weather_code")
            ?.optJSONObject("current") ?: return@withContext null
        val now = WeatherNow(city, Math.round(w.optDouble("temperature_2m")).toInt(), w.optInt("weather_code"))
        cache = System.currentTimeMillis() to now
        now
    }
}
