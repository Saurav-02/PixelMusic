package com.saurav.pixelmusic.data.remote.youtube

import android.content.Context
import android.telephony.TelephonyManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import timber.log.Timber
import java.util.Locale
import java.util.concurrent.TimeUnit

object ContentCountryDetector {
    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    private val glRegex = Regex("\"INNERTUBE_CONTEXT_GL\"\\s*:\\s*\"([A-Z]{2})\"")
    private val glFallbackRegex = Regex("\"GL\"\\s*:\\s*\"([A-Z]{2})\"")

    private fun normalizeIso2(raw: String?): String? {
        val clean = raw?.trim()?.uppercase(Locale.US) ?: return null
        return clean.takeIf { it.length == 2 && it.all { ch -> ch in 'A'..'Z' } }
    }

    /**
     * Detects the user's ISO-2 content country in priority order:
     * 1. YouTube Music account/session GL (via music.youtube.com ytcfg using logged-in cookies if present)
     * 2. IP geolocation (get.geojs.io -> ipwho.is)
     * 3. Android TelephonyManager network/SIM country -> Device Locale country
     */
    suspend fun detectCountryCode(context: Context, cookie: String?): String? =
        withContext(Dispatchers.IO) {
            fetchYouTubeGl(cookie)?.let { return@withContext it }
            fetchIpCountryCode()?.let { return@withContext it }
            detectDeviceCountryCode(context)
        }

    fun detectDeviceCountryCode(context: Context): String? {
        runCatching {
            val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
            normalizeIso2(tm?.networkCountryIso)?.let { return it }
            normalizeIso2(tm?.simCountryIso)?.let { return it }
        }
        return normalizeIso2(Locale.getDefault().country)
    }

    private fun fetchYouTubeGl(cookie: String?): String? {
        return runCatching {
            val builder = Request.Builder()
                .url("https://music.youtube.com/")
                .header(
                    "User-Agent",
                    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
                )
                .header("Accept-Language", Locale.getDefault().toLanguageTag())
            if (!cookie.isNullOrBlank()) {
                builder.header("Cookie", cookie)
            }
            httpClient.newCall(builder.build()).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val body = resp.body.string()
                val match = glRegex.find(body)?.groupValues?.getOrNull(1)
                    ?: glFallbackRegex.find(body)?.groupValues?.getOrNull(1)
                normalizeIso2(match)
            }
        }.onFailure { err ->
            Timber.d(err, "YouTube GL detection failed")
        }.getOrNull()
    }

    private fun fetchIpCountryCode(): String? {
        runCatching {
            val req = Request.Builder()
                .url("https://get.geojs.io/v1/ip/country.json")
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val json = JSONObject(resp.body.string())
                normalizeIso2(json.optString("country"))
            }
        }.getOrNull()?.let { return it }

        return runCatching {
            val req = Request.Builder()
                .url("https://ipwho.is/")
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val json = JSONObject(resp.body.string())
                if (json.optBoolean("success", true)) {
                    normalizeIso2(json.optString("country_code"))
                } else {
                    null
                }
            }
        }.getOrNull()
    }
}
