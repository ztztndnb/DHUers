package com.dhuers.app.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.dhuers.app.data.local.AppSettings
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * 天气：优先用设备当前位置，拿不到定位时回落到设置里的手动城市坐标。
 *
 * 数据源 Open-Meteo（免费、无需 key）：当前温度 + 天气码 + 未来两小时 15 分钟降水。
 */
object WeatherRepository {

    private val client = OkHttpClient.Builder()
        .callTimeout(6, java.util.concurrent.TimeUnit.SECONDS)
        .build()

    private val json = Json { ignoreUnknownKeys = true }

    data class WeatherNow(
        val emoji: String,
        val line: String,
        val placeName: String = "",
        val temperature: Double = 0.0,
    )

    /**
     * 取当前天气。
     *
     * @param settings 用于读取用户手动设定的位置（没有定位权限时使用）
     * @param allowLocation 是否允许读取系统定位
     */
    suspend fun fetch(
        context: Context,
        settings: AppSettings,
        allowLocation: Boolean = true,
    ): WeatherNow? = withContext(Dispatchers.IO) {
        // 没有定位、也没有手动位置时直接返回 null：首页天气行不显示，
        // 而不是拿一个跟用户无关的城市硬凑。
        val place = resolveLocation(context, settings, allowLocation) ?: return@withContext null
        runCatching { request(place.first, place.second, place.third) }.getOrNull()
    }

    /** 解析出用于查询的坐标：定位 → 手动城市；两者都没有则返回 null。 */
    private fun resolveLocation(
        context: Context,
        settings: AppSettings,
        allowLocation: Boolean,
    ): Triple<Double, Double, String>? {
        if (allowLocation && hasLocationPermission(context)) {
            val loc = lastKnownLocation(context)
            if (loc != null) {
                val name = reverseGeocode(context, loc.latitude, loc.longitude)
                return Triple(loc.latitude, loc.longitude, name)
            }
        }
        if (settings.weatherLat != 0.0 && settings.weatherLon != 0.0) {
            return Triple(settings.weatherLat, settings.weatherLon, settings.weatherCity)
        }
        return null
    }

    /**
     * 供桌面小组件复用：解析出 (纬度, 经度, 城市名)。
     *
     * 顺序与首页天气行一致：设备定位优先 → 设置里手填的坐标 → 都没有返回 null。
     * 返回 null 时调用方应隐藏天气，而不是拿一个无关城市硬凑。
     */
    @Suppress("MissingPermission")
    fun resolvePlaceForWidget(context: Context, settings: AppSettings?): Triple<Double, Double, String>? {
        if (hasLocationPermission(context)) {
            val loc = lastKnownLocation(context)
            if (loc != null) {
                val name = reverseGeocode(context, loc.latitude, loc.longitude)
                return Triple(loc.latitude, loc.longitude, name)
            }
        }
        if (settings != null && settings.weatherLat != 0.0 && settings.weatherLon != 0.0) {
            return Triple(settings.weatherLat, settings.weatherLon, settings.weatherCity)
        }
        return null
    }

    fun hasLocationPermission(context: Context): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_FINE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_COARSE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    @Suppress("MissingPermission")
    private fun lastKnownLocation(context: Context): Location? {
        val manager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            ?: return null
        // 依次尝试：GPS → 网络 → 被动，取最近一次已知位置（不主动请求更新，省电）
        val providers = listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER,
        )
        var best: Location? = null
        for (p in providers) {
            val loc = runCatching { manager.getLastKnownLocation(p) }.getOrNull() ?: continue
            if (best == null || loc.time > best.time) best = loc
        }
        return best
    }

    /** 反向地理编码出城市名；失败返回空串 */
    private fun reverseGeocode(context: Context, lat: Double, lon: Double): String =
        runCatching {
            if (!Geocoder.isPresent()) return ""
            @Suppress("DEPRECATION")
            val list = Geocoder(context, Locale.CHINA).getFromLocation(lat, lon, 1)
            val address = list?.firstOrNull() ?: return ""
            address.locality ?: address.subAdminArea ?: address.adminArea ?: ""
        }.getOrDefault("")

    private fun request(lat: Double, lon: Double, placeName: String): WeatherNow? {
        val url = "https://api.open-meteo.com/v1/forecast" +
            "?latitude=$lat&longitude=$lon" +
            "&current=temperature_2m,weather_code" +
            "&minutely_15=precipitation&forecast_minutely_15=8" +
            "&timezone=auto"
        client.newCall(Request.Builder().url(url).build()).execute().use { resp ->
            val body = resp.body?.string() ?: return null
            val w = json.decodeFromString(WeatherResp.serializer(), body)
            val cur = w.current ?: return null
            val (emoji, desc) = describe(cur.weather_code)
            val slots = w.minutely_15?.precipitation.orEmpty().take(8)
            val firstRain = slots.indexOfFirst { it > 0.05 }
            val advice = when {
                firstRain == 0 -> "记得带伞"
                firstRain > 0 -> "约${firstRain * 15}分钟后有雨"
                else -> ""
            }
            val line = listOf("$emoji ${cur.temperature_2m.roundToInt()}°", desc, advice)
                .filter { it.isNotBlank() }
                .joinToString(" · ")
            return WeatherNow(
                emoji = emoji,
                line = line,
                placeName = placeName,
                temperature = cur.temperature_2m,
            )
        }
    }

    private fun describe(code: Int): Pair<String, String> = when (code) {
        0 -> "☀️" to "晴"
        1 -> "🌤️" to "晴间多云"
        2 -> "⛅" to "多云"
        3 -> "☁️" to "阴"
        45, 48 -> "🌫️" to "雾"
        in 51..57 -> "🌦️" to "毛毛雨"
        in 61..67, in 80..82 -> "🌧️" to "雨"
        in 71..77, in 85..86 -> "❄️" to "雪"
        in 95..99 -> "⛈️" to "雷雨"
        else -> "⛅" to "多云"
    }

    // ---------------------------------------------------------------- 模型

    @Serializable
    private data class WeatherResp(
        val current: Current? = null,
        @Suppress("PropertyName") val minutely_15: Minutely? = null,
    )

    @Serializable
    private data class Current(
        val temperature_2m: Double = 0.0,
        val weather_code: Int = 0,
    )

    @Serializable
    private data class Minutely(
        @Suppress("PropertyName") val precipitation: List<Double> = emptyList(),
    )
}
