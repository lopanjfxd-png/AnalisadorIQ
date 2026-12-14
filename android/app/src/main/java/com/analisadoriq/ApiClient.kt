package com.analisadoriq

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class MarketSymbol(val symbol: String, val name: String, val open: Boolean?)
data class MarketSnapshot(
    val symbol: String,
    val timeframe: String,
    val candles: Int,
    val lastClose: Double?,
    val rsi: Double?,
    val ema12: Double?,
    val ema26: Double?,
    val macd: Double?,
    val macdSignal: Double?,
    val atr: Double?,
    val trend: String?,
    val warning: Boolean
)

class ApiClient(context: Context) {
    private val prefs = EncryptedSharedPreferences.create(
        context,
        "analisador_iq_secure",
        MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    fun savedToken(): String = prefs.getString("app_token", "") ?: ""
    fun saveToken(token: String) { prefs.edit().putString("app_token", token.trim()).apply() }

    suspend fun symbols(): List<MarketSymbol> = withContext(Dispatchers.IO) {
        val json = request("/v1/market/symbols")
        val array = json.optJSONArray("symbols") ?: throw IllegalStateException("Catálogo de ativos não retornado.")
        buildList {
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val symbol = item.optString("symbol").takeIf { it.isNotBlank() } ?: continue
                add(MarketSymbol(symbol, item.optString("name", symbol), if (item.isNull("open")) null else item.optBoolean("open")))
            }
        }.sortedWith(compareByDescending<MarketSymbol> { it.open == true }.thenBy { it.name })
    }

    suspend fun candles(symbol: String, timeframe: String): MarketSnapshot = withContext(Dispatchers.IO) {
        val seconds = when (timeframe) { "M1" -> 60; "M5" -> 300; "M10" -> 600; else -> 900 }
        val json = request("/v1/market/candles?symbol=${java.net.URLEncoder.encode(symbol, "UTF-8")}&tf=$seconds&limit=100")
        val candles = json.optJSONArray("candles")
        val last = candles?.optJSONObject((candles.length() - 1).coerceAtLeast(0))
        val indicators = json.optJSONObject("indicators")
        MarketSnapshot(
            symbol = json.optString("symbol", symbol),
            timeframe = timeframe,
            candles = json.optInt("count", 0),
            lastClose = last?.takeIf { it.has("close") }?.optDouble("close"),
            rsi = indicators?.number("rsi_14"),
            ema12 = indicators?.number("ema_12"),
            ema26 = indicators?.number("ema_26"),
            macd = indicators?.number("macd"),
            macdSignal = indicators?.number("macd_signal"),
            atr = json.number("atr_14"),
            trend = indicators?.optString("trend"),
            warning = json.optBoolean("data_quality_warning", false)
        )
    }

    private fun JSONObject.number(key: String): Double? =
        if (!has(key) || isNull(key)) null else optDouble(key).takeIf { it.isFinite() }

    private fun request(path: String): JSONObject {
        val token = savedToken()
        if (token.isBlank()) throw IllegalStateException("Configure o token de acesso do servidor.")
        val connection = (URL(BASE_URL + path).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15000
            readTimeout = 20000
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Accept", "application/json")
        }
        try {
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream.bufferedReader().use { it.readText() }
            if (code !in 200..299) {
                val detail = runCatching { JSONObject(body).optString("detail") }.getOrNull().orEmpty()
                throw IllegalStateException(detail.ifBlank { "Erro HTTP $code ao consultar o servidor." })
            }
            return JSONObject(body)
        } finally { connection.disconnect() }
    }

    companion object { const val BASE_URL = "https://analisador-iq-api.onrender.com" }
}
