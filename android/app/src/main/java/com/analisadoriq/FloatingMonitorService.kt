package com.analisadoriq

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.content.ContentValues
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.graphics.Color
import android.graphics.Bitmap
import android.media.Image
import android.view.View
import android.view.MotionEvent
import android.view.Window
import android.view.WindowManager.LayoutParams
import android.util.DisplayMetrics
import android.os.Handler
import android.os.SystemClock
import android.os.Looper
import android.content.pm.ServiceInfo
import androidx.core.content.FileProvider

class FloatingMonitorService : Service() {
    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var windowManager: WindowManager? = null
    private var panel: View? = null
    private var chartOverlay: ChartOverlayView? = null
    private var params: LayoutParams? = null
    private var expanded = true
    private var compactMode = false
    private var market = "OTC"
    private var timeframe = "M1"
    private var frameCount = 0
    private var analyzedFrameCount = 0
    private var lastAnalysisAt = 0L
    private val analysisIntervalMs = 1_000L // 1 quadro analisado por segundo
    private val handler = Handler(Looper.getMainLooper())
    private var statusView: TextView? = null
    private var learner: LocalLearningEngine? = null
    private var learnerKey = ""
    private var lastFedTimestamp = 0L
    private var lastStableSignature = ""
    private var stableFrameCount = 0
    private var selectorView: ChartRegionSelectorView? = null
    private var recording = false
    private lateinit var sessionRecorder: SessionRecorder
    private val cropPrefs by lazy { getSharedPreferences("chart_region", Context.MODE_PRIVATE) }
    private fun chartCrop(): FloatArray = floatArrayOf(cropPrefs.getFloat("left",0.06f), cropPrefs.getFloat("top",0.13f), minOf(cropPrefs.getFloat("right",0.84f), 0.86f), cropPrefs.getFloat("bottom",0.94f))

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startAsForeground()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        sessionRecorder = SessionRecorder(this)
        showChartOverlay()
        showOverlay()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopSelf(); return START_NOT_STICKY }
        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, 0) ?: 0
        val data = if (Build.VERSION.SDK_INT >= 33) intent?.getParcelableExtra(EXTRA_DATA, Intent::class.java)
                   else @Suppress("DEPRECATION") intent?.getParcelableExtra(EXTRA_DATA)
        if (data != null && projection == null) beginCapture(resultCode, data)
        return START_STICKY
    }

    private fun startAsForeground() {
        val notification = Notification.Builder(this, CHANNEL)
            .setContentTitle("Analisador IQ ativo")
            .setContentText("Janela flutuante de análise • captura autorizada")
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        else startForeground(1, notification)
    }

    private fun beginCapture(resultCode: Int, data: Intent) {
        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projection = manager.getMediaProjection(resultCode, data)
        val metrics = resources.displayMetrics
        // Reduz a imagem processada para 720 px de largura, preservando a proporção.
        val width = 720
        val height = (metrics.heightPixels * (width.toFloat() / metrics.widthPixels)).toInt().coerceAtLeast(1)
        reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        reader?.setOnImageAvailableListener({ source ->
            val image = source.acquireLatestImage()
            if (image != null) {
                frameCount++
                val elapsed = SystemClock.elapsedRealtime()
                if (elapsed - lastAnalysisAt >= analysisIntervalMs) {
                    lastAnalysisAt = elapsed
                    val bitmap = imageToBitmap(image)
                    image.close()
                    if (bitmap != null) {
                        analyzedFrameCount++
                        val detection = ScreenCandleReader.read(bitmap, timeframe, chartCrop())
                        bitmap.recycle()
                        if (detection.candles.isNotEmpty() && isStableDetection(detection)) {
                            if (recording) sessionRecorder.logDetection(market, timeframe, detection)
                            val key = "${market}_${timeframe}"
                            if (key != learnerKey) {
                                learnerKey = key
                                learner = LocalLearningEngine(this, market, timeframe)
                                lastFedTimestamp = 0L
                            }
                            // The rightmost candle is still forming; do not train on it.
                            val closedCandles = detection.candles.dropLast(1)
                            val hadSavedHistory = learner?.hasHistory() == true
                            // Bootstrap once; later feed only the newest closed candle because older visible timestamps shift with the chart.
                            val candidates = if (hadSavedHistory) closedCandles.takeLast(1) else closedCandles
                            var latestSignal: LearningSignal? = null
                            for (candle in candidates) {
                                if (candle.timestamp > (learner?.lastProcessedTimestamp() ?: 0L)) {
                                    latestSignal = learner?.onClosedCandle(candle)
                                    lastFedTimestamp = candle.timestamp
                                }
                            }
                            val signal = latestSignal
                            val structure = MarketStructureAnalyzer.analyze(closedCandles)
                            handler.post { chartOverlay?.update(structure, detection.candles, chartCrop()) }
                            if (recording && signal != null && !signal.note.contains("Mesmo candle visual")) sessionRecorder.logSignal(market, timeframe, signal)
                            val status = if (signal != null) {
                                "${signal.visualSetup}\n$market • $timeframe • ${detection.candles.size} candles\nPadrões: ${signal.patterns}\n${signal.note}"
                            } else {
                                "GRÁFICO LIDO • ${detection.candles.size} candles\n${detection.message}\nAguardando fechamento de novo candle"
                            }
                            handler.post {
                                statusView?.text = status
                                statusView?.setTextColor(
                                    when (signal?.visualSetup) {
                                        "POSSÍVEL COMPRA • VISUAL" -> Color.rgb(65, 220, 125)
                                        "POSSÍVEL VENDA • VISUAL" -> Color.rgb(245, 95, 85)
                                        else -> Color.WHITE
                                    }
                                )
                            }
                        } else {
                            handler.post { statusView?.text = "CAPTURA ATIVA • $market • $timeframe\n${detection.message}\nSINAL: AGUARDAR" }
                        }
                    }
                } else {
                    image.close()
                }
            }
        }, HandlerThreadHolder.handler)
        projection?.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { stopSelf() }
        }, handler)
        virtualDisplay = projection?.createVirtualDisplay(
            "AnalisadorIQCapture", width, height, metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader?.surface, null, handler
        )
        statusView?.text = "CAPTURANDO TELA • $market • $timeframe\nAguardando leitura dos candles"
    }

    private fun imageToBitmap(image: Image): Bitmap? = runCatching {
        val plane = image.planes[0]
        val buffer = plane.buffer
        val width = image.width
        val height = image.height
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride
        val bytes = ByteArray(buffer.remaining())
        buffer.get(bytes)
        val pixels = IntArray(width * height)
        for (y in 0 until height) {
            val row = y * rowStride
            for (x in 0 until width) {
                val offset = row + x * pixelStride
                if (offset + 3 < bytes.size) {
                    val r = bytes[offset].toInt() and 0xff
                    val g = bytes[offset + 1].toInt() and 0xff
                    val b = bytes[offset + 2].toInt() and 0xff
                    val a = bytes[offset + 3].toInt() and 0xff
                    pixels[y * width + x] = Color.argb(a, r, g, b)
                }
            }
        }
        Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    }.getOrNull()

    private fun showChartOverlay() {
        val type = if (Build.VERSION.SDK_INT >= 26) LayoutParams.TYPE_APPLICATION_OVERLAY else LayoutParams.TYPE_PHONE
        val view = ChartOverlayView(this)
        chartOverlay = view
        val overlayParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, type,
            LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_NOT_TOUCHABLE or LayoutParams.FLAG_LAYOUT_IN_SCREEN or LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.START }
        runCatching { windowManager?.addView(view, overlayParams) }.onFailure { chartOverlay = null }
    }

    private fun showOverlay() {
        val dp = resources.displayMetrics.density
        val headerButtonWidth = (36 * dp).toInt()
        val compactButtonHeight = (34 * dp).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((8 * dp).toInt(), (4 * dp).toInt(), (8 * dp).toInt(), (4 * dp).toInt())
            setBackgroundColor(Color.rgb(15, 27, 43))
        }
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val title = TextView(this).apply { text = "ANALISADOR IQ"; setTextColor(Color.rgb(55, 211, 157)); textSize = 12f; setPadding(0, 0, 4, 2) }
        val expandButton = Button(this).apply {
            text = "−"
            textSize = 12f
            minWidth = 0
            minimumWidth = 0
            minHeight = compactButtonHeight
            minimumHeight = compactButtonHeight
            setPadding(2, 0, 2, 0)
            contentDescription = "Expandir ou recolher painel"
        }
        val closeTop = Button(this).apply { text = "×"; textSize = 16f; minWidth = 0; minimumWidth = 0; minHeight = compactButtonHeight; minimumHeight = compactButtonHeight; setPadding(2, 0, 2, 0); setTextColor(Color.RED); contentDescription = "Fechar monitor"; setOnClickListener { stopSelf() } }
        header.addView(title, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(expandButton, LinearLayout.LayoutParams(headerButtonWidth, compactButtonHeight))
        header.addView(closeTop, LinearLayout.LayoutParams(headerButtonWidth, compactButtonHeight))
        statusView = TextView(this).apply {
            text = "MONITOR PRONTO\nAutorize a captura para começar"
            setTextColor(Color.WHITE)
            textSize = 10f
            setPadding(0, 2, 0, 4)
            maxLines = 3
        }
        val controls = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val rowOne = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val rowTwo = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val marketButton = Button(this).apply {
            text = "OTC"
            setOnClickListener { changeContext(newMarket = if (market == "OTC") "REAL" else "OTC"); text = market }
        }
        val tfButton = Button(this).apply {
            text = "M1"
            setOnClickListener {
                val list = listOf("M1", "M5", "M10", "M15")
                changeContext(newTimeframe = list[(list.indexOf(timeframe) + 1) % list.size])
                text = timeframe
            }
        }
        val areaButton = Button(this).apply {
            text = "ÁREA"
            contentDescription = "Selecionar manualmente a região do gráfico"
            setOnClickListener { beginRegionSelection() }
        }
        val recordButton = Button(this).apply {
            text = "GRAVAR"
            setOnClickListener {
                recording = !recording
                text = if (recording) "GRAVANDO" else "GRAVAR"
                setTextColor(if (recording) Color.RED else Color.BLACK)
                if (recording) sessionRecorder.startSession(market, timeframe) else sessionRecorder.stopSession()
            }
        }
        val exportButton = Button(this).apply { text = "SALVAR CSV"; setOnClickListener { shareSessionFile() } }
        rowOne.addView(marketButton, LinearLayout.LayoutParams(0, compactButtonHeight, 1f))
        rowOne.addView(tfButton, LinearLayout.LayoutParams(0, compactButtonHeight, 1f))
        rowOne.addView(areaButton, LinearLayout.LayoutParams(0, compactButtonHeight, 1f))
        rowTwo.addView(recordButton, LinearLayout.LayoutParams(0, compactButtonHeight, 1f))
        rowTwo.addView(exportButton, LinearLayout.LayoutParams(0, compactButtonHeight, 1f))
        controls.addView(rowOne); controls.addView(rowTwo)
        root.addView(header); root.addView(statusView); root.addView(controls)
        statusView?.visibility = View.VISIBLE
        controls.visibility = View.VISIBLE
        listOf(marketButton, tfButton, areaButton, recordButton, exportButton).forEach { button ->
            button.textSize = 10f
            button.isAllCaps = false
            button.minWidth = 0
            button.minimumWidth = 0
            button.minHeight = compactButtonHeight
            button.minimumHeight = compactButtonHeight
            button.setPadding(3, 0, 3, 0)
        }
        expandButton.text = "−"
        expandButton.setOnClickListener {
            setCompactPanel(!compactMode)
            expandButton.text = if (compactMode) "＋" else "−"
        }
        val type = if (Build.VERSION.SDK_INT >= 26) LayoutParams.TYPE_APPLICATION_OVERLAY else LayoutParams.TYPE_PHONE
        params = LayoutParams((280 * resources.displayMetrics.density).toInt(), LayoutParams.WRAP_CONTENT, type,
            LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT).apply {
                gravity = Gravity.TOP or Gravity.START
                x = (70 * resources.displayMetrics.density).toInt(); y = (24 * resources.displayMetrics.density).toInt()
            }
        title.setOnTouchListener(object : View.OnTouchListener {
            private var startX = 0; private var startY = 0
            private var touchX = 0f; private var touchY = 0f
            override fun onTouch(v: View, event: MotionEvent): Boolean {
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> { startX = params?.x ?: 0; startY = params?.y ?: 0; touchX = event.rawX; touchY = event.rawY; return true }
                    MotionEvent.ACTION_MOVE -> {
                        params?.x = startX - (event.rawX - touchX).toInt()
                        params?.y = startY + (event.rawY - touchY).toInt()
                        runCatching { windowManager?.updateViewLayout(root, params) }
                        return true
                    }
                }
                return false
            }
        })
        panel = root
        runCatching { windowManager?.addView(root, params) }
    }

    private fun setCompactPanel(compact: Boolean) {
        compactMode = compact
        statusView?.visibility = if (compact) View.GONE else View.VISIBLE
        (panel as? LinearLayout)?.let { root ->
            if (root.childCount >= 3) root.getChildAt(2).visibility = if (compact) View.GONE else View.VISIBLE
            root.setPadding((8 * resources.displayMetrics.density).toInt(), ((if (compact) 4 else 8) * resources.displayMetrics.density).toInt(), (8 * resources.displayMetrics.density).toInt(), ((if (compact) 4 else 8) * resources.displayMetrics.density).toInt())
            runCatching { windowManager?.updateViewLayout(root, params) }
        }
    }

    private fun isStableDetection(detection: ScreenCandleReader.Detection): Boolean {
        if (detection.confidence < 75 || detection.candles.size < 3) {
            lastStableSignature = ""
            stableFrameCount = 0
            return false
        }
        val signature = detection.candles.dropLast(1).takeLast(3).joinToString("|") { candle ->
            "${candle.open.toInt()}:${candle.high.toInt()}:${candle.low.toInt()}:${candle.close.toInt()}"
        }
        if (signature == lastStableSignature) stableFrameCount++ else {
            lastStableSignature = signature
            stableFrameCount = 1
        }
        return stableFrameCount >= 2
    }

    private fun shareSessionFile() {
        val file = sessionRecorder.exportFile()
        if (file == null) {
            statusView?.text = "AINDA NÃO HÁ REGISTROS\\nToque em GRAVAR e mantenha a captura ativa."
            return
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val folderPath = "${Environment.DIRECTORY_DOWNLOADS}/AnalisadorIQ/"
                val displayName = "analisador_iq_sessoes.csv"
                val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
                val selection = "${MediaStore.MediaColumns.DISPLAY_NAME}=? AND ${MediaStore.MediaColumns.RELATIVE_PATH}=?"
                val existingUri = contentResolver.query(
                    collection, arrayOf(MediaStore.MediaColumns._ID), selection,
                    arrayOf(displayName, folderPath), null
                )?.use { cursor ->
                    if (cursor.moveToFirst()) android.content.ContentUris.withAppendedId(collection, cursor.getLong(0)) else null
                }
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
                    put(MediaStore.MediaColumns.MIME_TYPE, "text/csv")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, folderPath)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val uri = existingUri ?: contentResolver.insert(collection, values)
                    ?: error("Não foi possível criar Downloads/AnalisadorIQ")
                try {
                    if (existingUri != null) contentResolver.update(uri, values, null, null)
                    contentResolver.openOutputStream(uri, "wt")?.use { output ->
                        file.inputStream().use { input -> input.copyTo(output) }
                    } ?: error("Não foi possível gravar o CSV")
                    val ready = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                    contentResolver.update(uri, ready, null, null)
                    handler.post {
                        statusView?.text = "CSV SALVO\\nDownloads/AnalisadorIQ/\\nAnexe analisador_iq_sessoes.csv nesta conversa."
                        Toast.makeText(this, "CSV salvo em Downloads/AnalisadorIQ", Toast.LENGTH_LONG).show()
                    }
                } catch (error: Exception) {
                    if (existingUri == null) contentResolver.delete(uri, null, null)
                    else {
                        val ready = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                        contentResolver.update(uri, ready, null, null)
                    }
                    throw error
                }
            } else {
                val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/csv"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    clipData = android.content.ClipData.newUri(contentResolver, "Relatório Analisador IQ", uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                startActivity(Intent.createChooser(send, "Salvar ou enviar CSV").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }.onFailure {
            handler.post { statusView?.text = "ERRO AO SALVAR CSV: ${it.message}" }
        }
    }

    private fun beginRegionSelection() {
        if (selectorView != null) return
        val type = if (Build.VERSION.SDK_INT >= 26) LayoutParams.TYPE_APPLICATION_OVERLAY else LayoutParams.TYPE_PHONE
        val selector = ChartRegionSelectorView(this, { crop ->
            cropPrefs.edit().putFloat("left", crop[0]).putFloat("top", crop[1]).putFloat("right", crop[2]).putFloat("bottom", crop[3]).apply()
            removeRegionSelector()
            handler.post { statusView?.text = "ÁREA DO GRÁFICO SALVA\nCaptura e leitura visual ativadas" }
        }, { removeRegionSelector() })
        selectorView = selector
        val selectorParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, type,
            LayoutParams.FLAG_LAYOUT_IN_SCREEN or LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.START }
        runCatching { windowManager?.addView(selector, selectorParams) }
            .onFailure { selectorView = null; statusView?.text = "Não foi possível abrir seleção da área" }
    }

    private fun removeRegionSelector() {
        selectorView?.let { runCatching { windowManager?.removeView(it) } }
        selectorView = null
    }

    private fun changeContext(newMarket: String = market, newTimeframe: String = timeframe) {
        if (newMarket == market && newTimeframe == timeframe) return
        val previousMarket = market
        val previousTimeframe = timeframe
        market = newMarket
        timeframe = newTimeframe

        // Never carry frame stability or a learner instance across market/timeframe changes.
        lastStableSignature = ""
        stableFrameCount = 0
        learnerKey = ""
        learner = null
        lastFedTimestamp = 0L

        if (recording) {
            sessionRecorder.logContextChange(previousMarket, previousTimeframe, market, timeframe)
        }
        refreshStatus()
    }

    private fun refreshStatus() {
        statusView?.text = if (projection == null) "MONITOR PRONTO\nAutorize a captura para começar"
            else "CAPTURANDO • $market • $timeframe\nSINAL: AGUARDAR • probabilidade não validada"
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        virtualDisplay?.release()
        reader?.close()
        projection?.stop()
        if (::sessionRecorder.isInitialized) sessionRecorder.stopSession()
        removeRegionSelector()
        panel?.let { runCatching { windowManager?.removeView(it) } }
        chartOverlay?.let { runCatching { windowManager?.removeView(it) } }
        chartOverlay = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(CHANNEL, "Analisador IQ", NotificationManager.IMPORTANCE_LOW)
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(channel)
        }
    }

    companion object {
        const val ACTION_STOP = "com.analisadoriq.STOP_MONITOR"
        const val EXTRA_RESULT_CODE = "projection_result"
        const val EXTRA_DATA = "projection_data"
        const val CHANNEL = "analisador_iq_monitor"
    }
}

private object HandlerThreadHolder {
    val thread = android.os.HandlerThread("AnalisadorIQFrames").apply { start() }
    val handler = Handler(thread.looper)
}
