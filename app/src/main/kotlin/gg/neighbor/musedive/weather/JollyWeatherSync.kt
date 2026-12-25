// SPDX-License-Identifier: Apache-2.0

package gg.neighbor.musedive.weather

import gg.neighbor.musedive.core.avatar.JollyWeather
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONObject

/**
 * Lightweight, privacy-first coarse weather fetcher for Jolly auto dress-up (F-02).
 * Uses Open-Meteo with a fixed regional coordinate (no GPS permission requested) and caches for 30 minutes.
 */
object JollyWeatherSync {
    private const val CACHE_TTL_MS = 30L * 60L * 1000L
    // Fixed regional coordinate (Tokyo) so no device location is ever read or sent.
    private const val ENDPOINT =
        "https://api.open-meteo.com/v1/forecast?latitude=35.68&longitude=139.76&current=weather_code"

    @Volatile private var cached: JollyWeather = JollyWeather.UNKNOWN
    @Volatile private var cachedAtMs: Long = 0L

    fun fetchIfStale(nowMs: Long = System.currentTimeMillis()): JollyWeather {
        if (nowMs - cachedAtMs < CACHE_TTL_MS && cached != JollyWeather.UNKNOWN) return cached
        val fresh = runCatching {
            val conn = (URL(ENDPOINT).openConnection() as HttpURLConnection).apply {
                connectTimeout = 4_000
                readTimeout = 4_000
                requestMethod = "GET"
            }
            try {
                if (conn.responseCode != 200) return@runCatching JollyWeather.UNKNOWN
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val code = JSONObject(body).optJSONObject("current")?.optInt("weather_code", -1) ?: -1
                if (code >= 0) JollyWeather.fromWmoCode(code) else JollyWeather.UNKNOWN
            } finally {
                conn.disconnect()
            }
        }.getOrDefault(JollyWeather.UNKNOWN)
        if (fresh != JollyWeather.UNKNOWN) {
            cached = fresh
            cachedAtMs = nowMs
        }
        return cached
    }
}
