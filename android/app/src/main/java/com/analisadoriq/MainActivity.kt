package com.analisadoriq

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Bg = Color(0xFF0B1020)
private val Panel = Color(0xFF151D30)
private val Accent = Color(0xFF36C98F)
private val Muted = Color(0xFF9AA8BD)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { AnalisadorIQApp() }
    }
}

@Composable
fun AnalisadorIQApp() {
    var selected by remember { mutableStateOf("M1") }
    val periods = listOf("M1", "M5", "M10", "M15")
    MaterialTheme(colorScheme = darkColorScheme(
        background = Bg, surface = Panel, primary = Accent,
        onBackground = Color.White, onSurface = Color.White
    )) {
        Column(
            Modifier.fillMaxSize().background(Bg).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("ANALISADOR IQ", color = Accent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Text("Painel de análise", fontSize = 26.sp, fontWeight = FontWeight.Bold)
                Text("Análise informativa • decisão manual", color = Muted, fontSize = 13.sp)
            }
            Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("ATIVO EM ANÁLISE", color = Muted, fontSize = 11.sp)
                    Text("Selecione um ativo após conectar a fonte de dados", fontSize = 15.sp)
                    Text("Fonte de cotações ainda não conectada", color = Color(0xFFFFC46B), fontSize = 12.sp)
                }
            }
            Text("TIMEFRAMES", color = Muted, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(periods) { period ->
                    FilterChip(
                        selected = selected == period,
                        onClick = { selected = period },
                        label = { Text(period) }
                    )
                }
            }
            Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("SINAL", color = Muted, fontSize = 11.sp)
                    Text("AGUARDAR", color = Color(0xFFFFC46B), fontSize = 28.sp, fontWeight = FontWeight.Bold)
                    Text("Aguardando dados reais para calcular a confluência.", color = Muted, fontSize = 13.sp)
                    HorizontalDivider(color = Color(0xFF29344A))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("RSI", color = Muted); Text("--")
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("MACD", color = Muted); Text("--")
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("EMA 12 / 26", color = Muted); Text("--")
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("ATR", color = Muted); Text("--")
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            Text("Versão 0.1.0 • Não executa operações", color = Muted, fontSize = 11.sp,
                modifier = Modifier.align(Alignment.CenterHorizontally))
        }
    }
}
