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
import androidx.compose.foundation.layout.*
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
private val Warning = Color(0xFFFFC46B)

class MainActivity : ComponentActivity() {
    private val captureRequest = 7401

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { AnalisadorIQHome(onStart = { startMonitor() }, onExit = { finishAffinity() }) }
    }

    private fun startMonitor() {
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
private fun AnalisadorIQHome(onStart: () -> Unit, onExit: () -> Unit) {
    var showInstructions by remember { mutableStateOf(false) }
    MaterialTheme(colorScheme = darkColorScheme(
        background = Bg, surface = Panel, primary = Accent,
        onBackground = Color.White, onSurface = Color.White
    )) {
        Column(
            Modifier.fillMaxSize().background(Bg).padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("ANALISADOR IQ", color = Accent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                TextButton(onClick = onExit) { Text("X", color = Color.Red, fontWeight = FontWeight.Bold) }
            }

            Spacer(Modifier.height(12.dp))
            Text("Monitor de mercado", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Text("Captura visual da tela da IQ Option", color = Muted, fontSize = 14.sp)

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = Panel)
            ) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("PRONTO PARA INICIAR", color = Accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Text("Abra a IQ Option e inicie o monitor. A janela flutuante permite escolher OTC/REAL e M1, M5, M10 ou M15.", color = Color.White, fontSize = 14.sp)
                    Button(onClick = onStart, modifier = Modifier.fillMaxWidth()) {
                        Text("INICIAR MONITOR")
                    }
                }
            }

            OutlinedButton(onClick = { showInstructions = !showInstructions }, modifier = Modifier.fillMaxWidth()) {
                Text(if (showInstructions) "OCULTAR INSTRUÇÕES" else "COMO UTILIZAR")
            }
            if (showInstructions) {
                Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("1. Autorize aparecer sobre outros aplicativos.", color = Color.White, fontSize = 13.sp)
                        Text("2. Toque novamente em INICIAR MONITOR.", color = Color.White, fontSize = 13.sp)
                        Text("3. Autorize a captura de tela do Android.", color = Color.White, fontSize = 13.sp)
                        Text("4. Abra a IQ Option; mova a janela pelo cabeçalho.", color = Color.White, fontSize = 13.sp)
                        Text("5. Use o X da janela para encerrar a captura.", color = Color.White, fontSize = 13.sp)
                    }
                }
            }

            Spacer(Modifier.weight(1f))
            Text(
                "A captura está disponível. O reconhecimento de candles e o aprendizado ainda estão em desenvolvimento; nenhum percentual ou sinal CALL/PUT é validado nesta versão.",
                color = Warning, fontSize = 12.sp
            )
            Text("Não executa operações • Versão experimental", color = Muted, fontSize = 11.sp,
                modifier = Modifier.align(Alignment.CenterHorizontally))
        }
    }
}
