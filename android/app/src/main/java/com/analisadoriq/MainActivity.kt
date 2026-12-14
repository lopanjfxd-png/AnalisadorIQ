package com.analisadoriq

import android.os.Bundle
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.media.projection.MediaProjectionManager
import android.app.Activity
import android.content.Context
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

private val Bg = Color(0xFF0B1020)
private val Panel = Color(0xFF151D30)
private val Accent = Color(0xFF36C98F)
private val Muted = Color(0xFF9AA8BD)
private val Warning = Color(0xFFFFC46B)

class MainActivity : ComponentActivity() {
    private val captureRequest = 7401

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { AnalisadorIQApp(ApiClient(applicationContext)) }
    }

    fun startMonitor() {
        if (!Settings.canDrawOverlays(this)) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        startActivityForResult(manager.createScreenCaptureIntent(), captureRequest)
    }

    @Deprecated("Legacy activity result required for broad device compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == captureRequest && resultCode == Activity.RESULT_OK && data != null) {
            val service = Intent(this, FloatingMonitorService::class.java).apply {
                putExtra(FloatingMonitorService.EXTRA_RESULT_CODE, resultCode)
                putExtra(FloatingMonitorService.EXTRA_DATA, data)
            }
            if (android.os.Build.VERSION.SDK_INT >= 26) startForegroundService(service) else startService(service)
        }
    }
}

@Composable
fun AnalisadorIQApp(api: ApiClient) {
    val scope = rememberCoroutineScope()
    val activity = androidx.compose.ui.platform.LocalContext.current as? MainActivity
    var token by remember { mutableStateOf(api.savedToken()) }
    var selectedTf by remember { mutableStateOf("M1") }
    var symbols by remember { mutableStateOf(emptyList<MarketSymbol>()) }
    var selectedSymbol by remember { mutableStateOf("") }
    var snapshot by remember { mutableStateOf<MarketSnapshot?>(null) }
    var status by remember { mutableStateOf("Configure o acesso para carregar os ativos.") }
    var busy by remember { mutableStateOf(false) }

    MaterialTheme(colorScheme = darkColorScheme(
        background = Bg, surface = Panel, primary = Accent,
        onBackground = Color.White, onSurface = Color.White
    )) {
        Column(
            Modifier.fillMaxSize().background(Bg).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(13.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("ANALISADOR IQ", color = Accent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    TextButton(onClick = { activity?.finishAffinity() }) { Text("X", color = Color.Red, fontWeight = FontWeight.Bold) }
                }
                Text("Painel de análise", fontSize = 26.sp, fontWeight = FontWeight.Bold)
                Text("Dados de mercado • decisão manual", color = Muted, fontSize = 13.sp)
                Button(onClick = { activity?.startMonitor() }, modifier = Modifier.fillMaxWidth()) {
                    Text("INICIAR JANELA FLUTUANTE")
                }
                Text("Primeiro autorize aparecer sobre outros apps; depois permita a captura da tela.", color = Muted, fontSize = 11.sp)
            }

            Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Text("CONEXÃO SEGURA", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    OutlinedTextField(
                        value = token,
                        onValueChange = { token = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Token de acesso do servidor") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
                    )
                    Button(
                        onClick = {
                            api.saveToken(token)
                            status = "Token salvo com armazenamento criptografado."
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Salvar token") }
                    Text("Cole aqui o APP_API_TOKEN do Render. Não use a chave OTCharts neste campo.", color = Muted, fontSize = 11.sp)
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("ATIVOS IQ OPTION", color = Muted, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                OutlinedButton(
                    enabled = !busy && token.isNotBlank(),
                    onClick = {
                        api.saveToken(token)
                        busy = true
                        status = "Consultando catálogo..."
                        scope.launch {
                            try {
                                symbols = api.symbols()
                                if (selectedSymbol.isBlank() && symbols.isNotEmpty()) selectedSymbol = symbols.first().symbol
                                status = "Catálogo carregado: ${symbols.size} ativos."
                            } catch (e: Exception) { status = e.message ?: "Falha ao consultar catálogo." }
                            finally { busy = false }
                        }
                    }
                ) { Text("Carregar") }
            }

            if (symbols.isNotEmpty()) {
                LazyColumn(Modifier.heightIn(max = 150.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    items(symbols) { item ->
                        Row(
                            Modifier.fillMaxWidth()
                                .background(if (selectedSymbol == item.symbol) Color(0xFF203B3A) else Panel, RoundedCornerShape(9.dp))
                                .clickable { selectedSymbol = item.symbol; snapshot = null }
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Text(item.symbol, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                Text(item.name, color = Muted, fontSize = 11.sp)
                            }
                            Text(if (item.open == true) "ABERTO" else if (item.open == false) "FECHADO" else "—",
                                color = if (item.open == true) Accent else Muted, fontSize = 10.sp)
                        }
                    }
                }
            }

            Text("PERÍODO", color = Muted, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                listOf("M1", "M5", "M10", "M15").forEach { tf ->
                    FilterChip(selected = selectedTf == tf, onClick = { selectedTf = tf; snapshot = null }, label = { Text(tf) })
                }
            }

            Button(
                onClick = {
                    api.saveToken(token)
                    busy = true
                    status = "Buscando candles..."
                    scope.launch {
                        try {
                            snapshot = api.candles(selectedSymbol, selectedTf)
                            status = "Dados recebidos com sucesso."
                        } catch (e: Exception) { status = e.message ?: "Falha ao consultar candles." }
                        finally { busy = false }
                    }
                },
                enabled = !busy && token.isNotBlank() && selectedSymbol.isNotBlank(),
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (busy) "CONSULTANDO..." else "ANALISAR ATIVO") }

            Text(status, color = if (status.contains("sucesso") || status.contains("carregado")) Accent else Warning, fontSize = 12.sp)

            snapshot?.let { data ->
                Card(colors = CardDefaults.cardColors(containerColor = Panel), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("${data.symbol} • ${data.timeframe}", color = Accent, fontWeight = FontWeight.Bold)
                        Text("Último fechamento: ${data.lastClose?.toString() ?: "—"}", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        HorizontalDivider(color = Color(0xFF29344A))
                        Metric("RSI 14", data.rsi)
                        Metric("EMA 12", data.ema12)
                        Metric("EMA 26", data.ema26)
                        Metric("MACD", data.macd)
                        Metric("Sinal MACD", data.macdSignal)
                        Metric("ATR 14", data.atr)
                        Text("Tendência: ${data.trend ?: "indisponível"}", color = Muted)
                        Text("Candles recebidos: ${data.candles}", color = Muted, fontSize = 11.sp)
                        if (data.warning) Text("Atenção: a fonte informou lacunas nos candles.", color = Warning, fontSize = 12.sp)
                        Text("Indicadores informativos; sinal operacional ainda não validado.", color = Warning, fontSize = 11.sp)
                    }
                }
            }

            Spacer(Modifier.weight(1f))
            Text("Versão 0.2.0 • Não executa operações", color = Muted, fontSize = 11.sp,
                modifier = Modifier.align(Alignment.CenterHorizontally))
        }
    }
}

@Composable
private fun Metric(label: String, value: Double?) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = Muted, fontSize = 13.sp)
        Text(value?.let { "%.6f".format(it) } ?: "—", fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}
