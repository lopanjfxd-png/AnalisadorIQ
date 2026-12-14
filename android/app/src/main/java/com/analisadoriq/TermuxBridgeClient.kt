package com.analisadoriq

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class TermuxBotStatus(
    val running: Boolean,
    val mode: String,
    val message: String,
    val account: String,
    val balance: Double?,
    val dailyProfit: Double?,
    val operationsToday: Int,
    val signalAsset: String,
    val signalDirection: String,
    val signalStrategy: String,
    val signalScore: Int,
    val signalContext: String,
    val signalTimestamp: Long
)

class TermuxBridgeClient(
    private val baseUrl: String = "http://127.0.0.1:8765"
) {
    suspend fun status(): TermuxBotStatus = withContext(Dispatchers.IO) {
        val json = request("GET", "/status")
        val signal = json.optJSONObject("last_signal")
        TermuxBotStatus(
            running = json.optBoolean("running", false),
            mode = json.optString("mode", "manual"),
            message = json.optString("message", "Sem mensagem"),
            account = json.optString("account", "—"),
            balance = json.optDoubleOrNull("balance"),
            dailyProfit = json.optDoubleOrNull("daily_profit"),
            operationsToday = json.optInt("operations_today", 0),
            signalAsset = signal?.optString("asset").orEmpty(),
            signalDirection = signal?.optString("direction").orEmpty(),
            signalStrategy = signal?.optString("strategy").orEmpty(),
            signalScore = signal?.optInt("score", 0) ?: 0,
            signalContext = signal?.optString("context").orEmpty(),
            signalTimestamp = signal?.optDouble("timestamp", 0.0)?.toLong() ?: 0L
        )
    }

    suspend fun setMode(mode: String): String = withContext(Dispatchers.IO) {
        require(mode == "manual" || mode == "demo") { "Modo inválido" }
        request("POST", "/mode", JSONObject().put("mode", mode)).optString("mode", mode)
    }

    private fun request(method: String, path: String, body: JSONObject? = null): JSONObject {
        val connection = (URL(baseUrl + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 1500
            readTimeout = 2000
            setRequestProperty("Accept", "application/json")
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }
        try {
            if (body != null) connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val raw = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) throw IllegalStateException("Termux respondeu HTTP $code")
            return JSONObject(raw)
        } finally {
            connection.disconnect()
        }
    }

    private fun JSONObject.optDoubleOrNull(key: String): Double? =
        if (!has(key) || isNull(key)) null else optDouble(key).takeIf { it.isFinite() }
}
