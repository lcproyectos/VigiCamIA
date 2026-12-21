package com.vigicamia.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.RenderEffect
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.view.TextureView
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Brightness2
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.CropFree
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material.icons.filled.WifiLock
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        updateSystemBars(resources.configuration.orientation)

        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(modifier = Modifier.fillMaxSize(), color = Color.Black) {
                    VigiCamScreen()
                }
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        updateSystemBars(newConfig.orientation)
    }

    private fun updateSystemBars(orientation: Int) {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (orientation == Configuration.ORIENTATION_LANDSCAPE) {
            WindowCompat.setDecorFitsSystemWindows(window, false)
            controller.hide(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        } else {
            WindowCompat.setDecorFitsSystemWindows(window, true)
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }
}

private fun createNightVisionMatrix(greenTint: Boolean = true): ColorMatrix {
    val grayMatrix = ColorMatrix().apply {
        setSaturation(0f)
    }
    val contrast = 1.8f
    val brightness = 35f
    val contrastMatrix = ColorMatrix(
        floatArrayOf(
            contrast, 0f, 0f, 0f, brightness,
            0f, contrast, 0f, 0f, brightness,
            0f, 0f, contrast, 0f, brightness,
            0f, 0f, 0f, 1f, 0f
        )
    )
    grayMatrix.postConcat(contrastMatrix)

    if (greenTint) {
        val tintMatrix = ColorMatrix(
            floatArrayOf(
                0.25f, 0f, 0f, 0f, 0f,
                0f, 1.15f, 0f, 0f, 10f,
                0f, 0f, 0.25f, 0f, 0f,
                0f, 0f, 0f, 1f, 0f
            )
        )
        grayMatrix.postConcat(tintMatrix)
    }
    return grayMatrix
}

private fun applyNightVisionToBitmap(source: Bitmap, greenTint: Boolean): Bitmap {
    val result = Bitmap.createBitmap(
        source.width,
        source.height,
        source.config ?: Bitmap.Config.ARGB_8888
    )
    val canvas = AndroidCanvas(result)
    val paint = Paint().apply {
        colorFilter = ColorMatrixColorFilter(createNightVisionMatrix(greenTint))
    }
    canvas.drawBitmap(source, 0f, 0f, paint)
    return result
}

private fun analyzeFrameStats(bmp: Bitmap): Pair<Long, Float> {
    var hash = 1125899906842597L
    var totalLuma = 0L
    var sampleCount = 0
    val stepX = (bmp.width / 16).coerceAtLeast(1)
    val stepY = (bmp.height / 16).coerceAtLeast(1)
    var y = 0
    while (y < bmp.height) {
        var x = 0
        while (x < bmp.width) {
            val pixel = bmp.getPixel(x, y)
            hash = 31L * hash + pixel.toLong()
            val r = (pixel shr 16) and 0xFF
            val g = (pixel shr 8) and 0xFF
            val b = pixel and 0xFF
            totalLuma += (r * 299 + g * 587 + b * 114) / 1000
            sampleCount++
            x += stepX
        }
        y += stepY
    }
    val avgLuma = if (sampleCount > 0) totalLuma.toFloat() / sampleCount else 0f
    return Pair(hash, avgLuma)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VigiCamScreen() {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val clipboardManager = LocalClipboardManager.current
    val prefs = remember { PrefsManager(context) }
    val alertManager = remember { AlertManager(context) }
    val detectorHelper = remember { ObjectDetectorHelper(context) }
    val snapshotHelper = remember { SnapshotHelper(context) }

    // Almacenamiento local para la bitácora de novedades del turno
    val logPrefs = remember { context.getSharedPreferences("vigicam_shift_logs", Context.MODE_PRIVATE) }
    var shiftLogs by remember {
        mutableStateOf(
            logPrefs.getString("entries", "")
                ?.split("\n")
                ?.filter { it.isNotBlank() }
                ?: emptyList()
        )
    }
    var showLogDialog by remember { mutableStateOf(false) }

    fun addShiftLog(eventMsg: String) {
        val stamp = SimpleDateFormat("dd/MM HH:mm:ss", Locale.getDefault()).format(Date())
        val line = "[$stamp] $eventMsg"
        val updated = (listOf(line) + shiftLogs).take(150)
        shiftLogs = updated
        logPrefs.edit().putString("entries", updated.joinToString("\n")).apply()
    }

    fun clearShiftLogs() {
        shiftLogs = emptyList()
        logPrefs.edit().remove("entries").apply()
    }

    var ipInput by remember { mutableStateOf(prefs.cameraIp) }
    var recentIps by remember { mutableStateOf(prefs.getRecentIps()) }
    var userInput by remember { mutableStateOf(prefs.cameraUser) }
    var passInput by remember { mutableStateOf(prefs.cameraPass) }
    var portInput by remember { mutableStateOf(prefs.streamPort) }
    var pathInput by remember { mutableStateOf(prefs.streamPath) }
    var showConfigDialog by remember { mutableStateOf(false) }

    // Controles tácticos
    var nightVisionEnabled by remember { mutableStateOf(false) }
    var nightVisionGreen by remember { mutableStateOf(true) }
var voiceAlertEnabled by remember { mutableStateOf(true) }
var wifiBound by remember { mutableStateOf(false) }
var zoomScale by remember { mutableFloatStateOf(1f) }
var panOffset by remember { mutableStateOf(Offset.Zero) }
var perimeterEnabled by remember { mutableStateOf(false) }
var zoneLeft by remember { mutableFloatStateOf(0.20f) }
var zoneTop by remember { mutableFloatStateOf(0.20f) }
var zoneRight by remember { mutableFloatStateOf(0.80f) }
var zoneBottom by remember { mutableFloatStateOf(0.85f) }
var flashlightDetected by remember { mutableStateOf(false) }
var showLandscapeHud by remember { mutableStateOf(true) }
var videoBoxSize by remember { mutableStateOf(IntSize.Zero) }
var isConnected by remember { mutableStateOf(false) }
var reconnectTrigger by remember { mutableIntStateOf(0) }
var aiStatus by remember { mutableStateOf("Iniciando IA...") }
var aiReady by remember { mutableStateOf(false) }
var statusText by remember { mutableStateOf("Listo. Escribe la IP completa y pulsa Conectar.") }
var detections by remember { mutableStateOf<List>(emptyList()) }
var intruderActive by remember { mutableStateOf(false) }
var photosSavedCount by remember { mutableIntStateOf(0) }
var frameWidth by remember { mutableIntStateOf(1) }
var frameHeight by remember { mutableIntStateOf(1) }
var textureViewRef by remember { mutableStateOf<TextureView?>(null) }
// Motor de Voz Hablada Offline (Text-to-Speech en Español)
var ttsReady by remember { mutableStateOf(false) }
var lastSpokenTime by remember { mutableLongStateOf(0L) }
val tts = remember {
var engine: TextToSpeech? = null
engine = TextToSpeech(context) { status ->
if (status == TextToSpeech.SUCCESS) {
val res = engine?.setLanguage(Locale("es", "CL"))
if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
engine?.setLanguage(Locale("es", "ES"))
}
engine?.setSpeechRate(1.05f)
ttsReady = true
}
}
engine
}
fun speakAlert(message: String, cooldownMs: Long = 6500L) {
if (!voiceAlertEnabled || !ttsReady) return
val now = System.currentTimeMillis()
if (now - lastSpokenTime >= cooldownMs) {
lastSpokenTime = now
try {
tts?.speak(message, TextToSpeech.QUEUE_FLUSH, null, "vigicam_alert")
} catch (_: Exception) {}
}
}
// Anclaje obligatorio de red Wi-Fi local (evita que Android suelte el Wi-Fi de la cámara por no tener internet)
DisposableEffect(Unit) {
val connectivityManager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
val wifiRequest = NetworkRequest.Builder()
.addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
.removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
.build()
val callback = object : ConnectivityManager.NetworkCallback() {
override fun onAvailable(network: Network) {
try {
connectivityManager.bindProcessToNetwork(network)
wifiBound = true
} catch (_: Exception) {}
}
override fun onLost(network: Network) {
try {
connectivityManager.bindProcessToNetwork(null)
wifiBound = false
} catch (_: Exception) {}
}
}
try {
connectivityManager.requestNetwork(wifiRequest, callback)
} catch (_: Exception) {}
onDispose {
try {
connectivityManager.bindProcessToNetwork(null)
connectivityManager.unregisterNetworkCallback(callback)
} catch (: Exception) {}
try {
tts?.stop()
tts?.shutdown()
} catch (: Exception) {}
}
}
val libVLC = remember {
LibVLC(context, arrayListOf("--no-drop-late-frames", "--no-skip-frames", "--rtsp-tcp"))
}
val mediaPlayer = remember { MediaPlayer(libVLC) }
fun resetZoom() {
zoomScale = 1f
panOffset = Offset.Zero
}
fun cycleZoom() {
val next = when {
zoomScale < 1.5f -> 2f
zoomScale < 2.5f -> 3f
zoomScale < 3.5f -> 4f
else -> 1f
}
zoomScale = next
if (next == 1f) panOffset = Offset.Zero
}
fun openV380App() {
val packages = listOf("com.macrovideo.v380pro", "com.macrovideo.v380", "com.av380.app")
var launched = false
for (pkg in packages) {
val launchIntent = context.packageManager.getLaunchIntentForPackage(pkg)
if (launchIntent != null) {
launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
context.startActivity(launchIntent)
launched = true
break
}
}
if (!launched) {
Toast.makeText(context, "App V380 no encontrada en el teléfono", Toast.LENGTH_SHORT).show()
}
}
fun applyFullStretch() {
val w = videoBoxSize.width
val h = videoBoxSize.height
if (w > 0 && h > 0) {
try {
mediaPlayer.vlcVout.setWindowSize(w, h)
if (isLandscape) {
mediaPlayer.aspectRatio = "$w:$h"
mediaPlayer.scale = 0f
} else {
mediaPlayer.aspectRatio = null
mediaPlayer.scale = 0f
}
} catch (_: Exception) {}
}
}
fun startStream(reasonPrefix: String? = null) {
if (ipInput.isBlank()) {
statusText = "Ingresa una dirección IP válida primero."
return
}
prefs.cameraIp = ipInput
recentIps = prefs.getRecentIps()
val url = prefs.buildStreamUrl(ipInput)
statusText = reasonPrefix ?: "Conectando a $url"
try {
mediaPlayer.stop()
} catch (_: Exception) {}
val media = Media(libVLC, Uri.parse(url)).apply {
setHWDecoderEnabled(false, false)
addOption(":network-caching=300")
addOption(":rtsp-tcp")
}
mediaPlayer.media = media
media.release()
mediaPlayer.setEventListener { event ->
when (event.type) {
MediaPlayer.Event.Playing, MediaPlayer.Event.Vout -> {
applyFullStretch()
statusText = "En vivo ($ipInput) • $aiStatus"
}
MediaPlayer.Event.EncounteredError, MediaPlayer.Event.EndReached -> {
if (isConnected) {
reconnectTrigger++
}
}
}
}
mediaPlayer.play()
isConnected = true
}
LaunchedEffect(reconnectTrigger) {
if (reconnectTrigger > 0 && isConnected) {
statusText = "Señal interrumpida, reconectando..."
addShiftLog("Corte de señal RTSP - Reconectando")
delay(1000L)
if (isConnected) {
startStream("Reconectando a $ipInput...")
}
}
}
LaunchedEffect(nightVisionEnabled, nightVisionGreen, textureViewRef) {
val tv = textureViewRef ?: return@LaunchedEffect
if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
if (nightVisionEnabled) {
val filter = ColorMatrixColorFilter(createNightVisionMatrix(nightVisionGreen))
tv.setRenderEffect(RenderEffect.createColorFilterEffect(filter))
} else {
tv.setRenderEffect(null)
}
}
}
LaunchedEffect(videoBoxSize, isLandscape, isConnected) {
if (!isLandscape) showLandscapeHud = true
applyFullStretch()
}
val callPermissionLauncher = rememberLauncherForActivityResult(
ActivityResultContracts.RequestPermission()
) { granted ->
val numberUri = Uri.parse("tel:+56987296485")
val intent = if (granted) Intent(Intent.ACTION_CALL, numberUri) else Intent(Intent.ACTION_DIAL, numberUri)
context.startActivity(intent)
}
fun callCarabineros() {
addShiftLog("Llamada de emergencia a Carabineros")
val hasPerm = ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
if (hasPerm) {
context.startActivity(Intent(Intent.ACTION_CALL, Uri.parse("tel:+56987296485")))
} else {
callPermissionLauncher.launch(Manifest.permission.CALL_PHONE)
}
}
fun toggleConnection() {
if (!isConnected) {
addShiftLog("Inicio monitoreo cámara ($ipInput)")
startStream()
} else {
isConnected = false
flashlightDetected = false
addShiftLog("Fin monitoreo cámara ($ipInput)")
try {
mediaPlayer.stop()
} catch (_: Exception) {}
statusText = "Desconectado. Puedes cambiar la IP completa."
}
}
LaunchedEffect(Unit) {
val res = detectorHelper.initialize()
if (res == "OK") {
aiReady = true
aiStatus = "IA Lista (ML Kit Offline)"
} else {
aiReady = false
aiStatus = "Error IA: $res"
}
}
// Bucle principal: IA + Watchdog de congelamiento + Haz de Luz + Perímetro + Voz + Bitácora
LaunchedEffect(isConnected, aiReady, nightVisionEnabled, nightVisionGreen, perimeterEnabled, zoneLeft, zoneTop, zoneRight, zoneBottom) {
var lastSignature = 0L
var lastLuma = -1f
var frozenCycles = 0
var lastLoggedIntruderTime = 0L
var lastLoggedFlashTime = 0L
while (isActive && isConnected) {
val tv = textureViewRef
if (tv != null && tv.isAvailable && tv.width > 0 && tv.height > 0) {
val rawBmp: Bitmap? = try { tv.bitmap } catch (_: Exception) { null }
if (rawBmp != null) {
val (currentSignature, currentLuma) = withContext(Dispatchers.Default) {
analyzeFrameStats(rawBmp)
}
// 1. Watchdog de imagen congelada (3.6s)
if (currentSignature == lastSignature) {
frozenCycles++
if (frozenCycles >= 9) {
frozenCycles = 0
lastSignature = 0L
lastLuma = -1f
statusText = "Señal congelada, recuperando..."
addShiftLog("Señal congelada - Auto-recuperación")
startStream("Recuperando señal de $ipInput...")
delay(1500L)
continue
}
} else {
frozenCycles = 0
lastSignature = currentSignature
}
// 2. Detección de haz de luz / linterna repentina
if (lastLuma >= 0f && lastLuma < 85f && (currentLuma - lastLuma) > 32f) {
flashlightDetected = true
speakAlert("Atención, haz de luz detectado", 7000L)
val now = System.currentTimeMillis()
if (now - lastLoggedFlashTime > 10000L) {
lastLoggedFlashTime = now
addShiftLog("Haz de luz / linterna detectado")
}
} else if (lastLuma >= 0f && (currentLuma - lastLuma) < 10f) {
flashlightDetected = false
}
lastLuma = currentLuma
// 3. Análisis IA + Perímetro Virtual
if (aiReady) {
val bmpToProcess = if (nightVisionEnabled) {
withContext(Dispatchers.Default) {
applyNightVisionToBitmap(rawBmp, nightVisionGreen)
}
} else {
rawBmp
}
val fW = bmpToProcess.width
val fH = bmpToProcess.height
frameWidth = fW
frameHeight = fH
val found = detectorHelper.detect(bmpToProcess)
detections = found
val zoneRectPx = Rect(
left = zoneLeft * fW,
top = zoneTop * fH,
right = zoneRight * fW,
bottom = zoneBottom * fH
)
val personInAlertZone = found.any { det ->
if (!det.isPerson) return@any false
if (!perimeterEnabled) return@any true
val detRect = Rect(
left = det.boundingBox.left.toFloat(),
top = det.boundingBox.top.toFloat(),
right = det.boundingBox.right.toFloat(),
bottom = det.boundingBox.bottom.toFloat()
)
detRect.overlaps(zoneRectPx)
}
intruderActive = personInAlertZone
if (personInAlertZone) {
showLandscapeHud = true
alertManager.triggerIntruderAlert()
speakAlert(
if (perimeterEnabled) "Alerta. Intruso detectado en el perímetro"
else "Alerta. Persona detectada en cámara",
6000L
)
val now = System.currentTimeMillis()
if (now - lastLoggedIntruderTime > 8000L) {
lastLoggedIntruderTime = now
addShiftLog(
if (perimeterEnabled) "INTRUSO EN PERÍMETRO DETECTADO"
else "INTRUSO DETECTADO EN CÁMARA"
)
}
val saved = withContext(Dispatchers.IO) {
snapshotHelper.captureIntruderPhoto(bmpToProcess)
}
if (saved) {
photosSavedCount++
Toast.makeText(context, "Foto de intruso guardada en Galería", Toast.LENGTH_SHORT).show()
}
}
}
}
}
delay(400L)
}
if (!isConnected) {
detections = emptyList()
intruderActive = false
flashlightDetected = false
}
}
DisposableEffect(Unit) {
onDispose {
try {
mediaPlayer.stop()
mediaPlayer.vlcVout.detachViews()
mediaPlayer.release()
libVLC.release()
alertManager.shutdown()
} catch (_: Exception) {}
}
}
Column(
modifier = Modifier
.fillMaxSize()
.background(if (isLandscape) Color.Black else Color(0xFF101318))
.padding(if (isLandscape) 0.dp else 12.dp)
) {
if (!isLandscape) {
Row(
modifier = Modifier.fillMaxWidth(),
horizontalArrangement = Arrangement.SpaceBetween,
verticalAlignment = Alignment.CenterVertically
) {
Column(modifier = Modifier.weight(1f)) {
Row(verticalAlignment = Alignment.CenterVertically) {
Text("VigiCam IA • V380", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
if (wifiBound) {
Spacer(Modifier.width(6.dp))
Icon(
Icons.Default.WifiLock,
contentDescription = "Wi-Fi Anclado",
tint = Color(0xFF69F0AE),
modifier = Modifier.size(16.dp)
)
}
}
Text(
text = if (photosSavedCount > 0) "$aiStatus • Fotos: $photosSavedCount" else aiStatus,
fontSize = 11.sp,
color = if (aiReady) Color(0xFF81C784) else Color(0xFFFF8A65)
)
}
Row(verticalAlignment = Alignment.CenterVertically) {
IconButton(onClick = { showLogDialog = true }) {
Icon(Icons.Default.History, contentDescription = "Bitácora del Turno", tint = Color(0xFF80CBC4))
}
IconButton(onClick = { openV380App() }) {
Icon(Icons.Default.OpenInNew, contentDescription = "Abrir V380", tint = Color(0xFFFFB74D))
}
IconButton(onClick = { showConfigDialog = true }) {
Icon(Icons.Default.Settings, contentDescription = "Ajustes RTSP", tint = Color(0xFF64B5F6))
}
}
}
// Barra de herramientas tácticas en vertical
Row(
modifier = Modifier
.fillMaxWidth()
.horizontalScroll(rememberScrollState())
.padding(vertical = 2.dp),
horizontalArrangement = Arrangement.spacedBy(6.dp),
verticalAlignment = Alignment.CenterVertically
) {
FilterChip(
selected = nightVisionEnabled,
onClick = { nightVisionEnabled = !nightVisionEnabled },
label = { Text(if (nightVisionEnabled) "Noche ON" else "Noche", fontSize = 12.sp) },
leadingIcon = {
Icon(
imageVector = if (nightVisionEnabled) Icons.Default.Brightness2 else Icons.Default.WbSunny,
contentDescription = null,
modifier = Modifier.size(16.dp)
)
},
colors = FilterChipDefaults.filterChipColors(
selectedContainerColor = Color(0xFF1B5E20),
selectedLabelColor = Color(0xFF69F0AE)
)
)
FilterChip(
selected = perimeterEnabled,
onClick = { perimeterEnabled = !perimeterEnabled },
label = { Text(if (perimeterEnabled) "Zona ON" else "Zona", fontSize = 12.sp) },
leadingIcon = {
Icon(Icons.Default.CropFree, contentDescription = null, modifier = Modifier.size(16.dp))
},
colors = FilterChipDefaults.filterChipColors(
selectedContainerColor = Color(0xFF8E0000),
selectedLabelColor = Color.White
)
)
FilterChip(
selected = voiceAlertEnabled,
onClick = { voiceAlertEnabled = !voiceAlertEnabled },
label = { Text(if (voiceAlertEnabled) "Voz ON" else "Voz", fontSize = 12.sp) },
leadingIcon = {
Icon(Icons.Default.RecordVoiceOver, contentDescription = null, modifier = Modifier.size(16.dp))
},
colors = FilterChipDefaults.filterChipColors(
selectedContainerColor = Color(0xFF0D47A1),
selectedLabelColor = Color.White
)
)
FilterChip(
selected = zoomScale > 1f,
onClick = { cycleZoom() },
label = { Text("Zoom ${(zoomScale * 10).roundToInt() / 10f}x", fontSize = 12.sp) },
leadingIcon = {
Icon(Icons.Default.ZoomIn, contentDescription = null, modifier = Modifier.size(16.dp))
}
)
}
Row(
modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
verticalAlignment = Alignment.CenterVertically
) {
OutlinedTextField(
value = ipInput,
onValueChange = { ipInput = it },
enabled = !isConnected,
label = { Text("IP completa o URL") },
placeholder = { Text("Ej: 192.168.1.50") },
singleLine = true,
keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
trailingIcon = {
if (!isConnected) {
if (ipInput.isNotEmpty()) {
IconButton(onClick = { ipInput = "" }) {
Icon(Icons.Default.Clear, contentDescription = "Borrar IP completa")
}
} else {
IconButton(onClick = {
clipboardManager.getText()?.text?.let { pasted ->
ipInput = pasted.trim()
}
}) {
Icon(Icons.Default.ContentPaste, contentDescription = "Pegar IP")
}
}
}
},
modifier = Modifier.weight(1f)
)
Spacer(modifier = Modifier.width(8.dp))
Button(
onClick = { toggleConnection() },
colors = ButtonDefaults.buttonColors(
containerColor = if (isConnected) Color(0xFFD32F2F) else Color(0xFF2E7D32)
),
modifier = Modifier.height(56.dp)
) {
Icon(if (isConnected) Icons.Default.Stop else Icons.Default.PlayArrow, contentDescription = null)
Spacer(Modifier.width(4.dp))
Text(if (isConnected) "Parar" else "Conectar")
}
}
if (recentIps.isNotEmpty() && !isConnected) {
Row(
modifier = Modifier
.fillMaxWidth()
.horizontalScroll(rememberScrollState())
.padding(vertical = 4.dp),
horizontalArrangement = Arrangement.spacedBy(6.dp)
) {
recentIps.forEach { savedIp ->
FilterChip(
selected = ipInput == savedIp,
onClick = { ipInput = savedIp },
label = { Text(savedIp, fontSize = 12.sp) }
)
}
}
}
if (intruderActive) {
Card(
colors = CardDefaults.cardColors(containerColor = Color(0xFFB71C1C)),
modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
) {
Row(
modifier = Modifier.padding(10.dp),
verticalAlignment = Alignment.CenterVertically
) {
Icon(Icons.Default.Warning, contentDescription = null, tint = Color.Yellow, modifier = Modifier.size(28.dp))
Spacer(Modifier.width(10.dp))
Text(
if (perimeterEnabled) "¡INTRUSO EN PERÍMETRO!" else "¡ALERTA INTRUSO DETECTADO!",
color = Color.White,
fontWeight = FontWeight.ExtraBold,
fontSize = 16.sp
)
}
}
} else if (flashlightDetected) {
Card(
colors = CardDefaults.cardColors(containerColor = Color(0xFFE65100)),
modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
) {
Row(
modifier = Modifier.padding(8.dp),
verticalAlignment = Alignment.CenterVertically
) {
Icon(Icons.Default.FlashlightOn, contentDescription = null, tint = Color.Yellow, modifier = Modifier.size(24.dp))
Spacer(Modifier.width(8.dp))
Text(
"¡HAZ DE LUZ / LINTERNA DETECTADO!",
color = Color.White,
fontWeight = FontWeight.Bold,
fontSize = 14.sp
)
}
}
}
}
// Contenedor de Video con Zoom Táctil (1x - 4x), Perímetro Virtual y Cuadros IA
Box(
modifier = Modifier
.fillMaxWidth()
.weight(1f)
.padding(top = if (isLandscape) 0.dp else 4.dp)
.background(Color.Black)
.clipToBounds()
.onSizeChanged { newSize ->
videoBoxSize = newSize
}
.border(
width = if (intruderActive) 4.dp else 0.dp,
color = if (intruderActive) Color.Red else Color.Transparent
)
.pointerInput(Unit) {
detectTapGestures(
onDoubleTap = {
if (zoomScale > 1f) resetZoom() else zoomScale = 2.5f
},
onTap = {
if (isLandscape) showLandscapeHud = !showLandscapeHud
}
)
}
.pointerInput(Unit) {
detectTransformGestures { _, pan, zoom, _ ->
val newScale = (zoomScale * zoom).coerceIn(1f, 4f)
zoomScale = newScale
if (newScale > 1f) {
val maxX = (videoBoxSize.width * (newScale - 1f)) / 2f
val maxY = (videoBoxSize.height * (newScale - 1f)) / 2f
panOffset = Offset(
x = (panOffset.x + pan.x).coerceIn(-maxX, maxX),
y = (panOffset.y + pan.y).coerceIn(-maxY, maxY)
)
} else {
panOffset = Offset.Zero
}
}
}
) {
Box(
modifier = Modifier
.fillMaxSize()
.graphicsLayer(
scaleX = zoomScale,
scaleY = zoomScale,
translationX = panOffset.x,
translationY = panOffset.y
)
) {
AndroidView(
factory = { ctx ->
TextureView(ctx).also { tv ->
textureViewRef = tv
mediaPlayer.vlcVout.setVideoView(tv)
mediaPlayer.vlcVout.attachViews()
}
},
modifier = Modifier.fillMaxSize()
)
Canvas(modifier = Modifier.fillMaxSize()) {
val scaleX = size.width / frameWidth.toFloat()
val scaleY = size.height / frameHeight.toFloat()
if (perimeterEnabled) {
val zLeft = zoneLeft * size.width
val zTop = zoneTop * size.height
val zWidth = (zoneRight - zoneLeft) * size.width
val zHeight = (zoneBottom - zoneTop) * size.height
drawRect(
color = Color(0x28FF1744),
topLeft = Offset(zLeft, zTop),
size = Size(zWidth, zHeight)
)
drawRect(
color = Color(0xFFFF1744),
topLeft = Offset(zLeft, zTop),
size = Size(zWidth, zHeight),
style = Stroke(
width = 5f,
pathEffect = PathEffect.dashPathEffect(floatArrayOf(20f, 12f), 0f)
)
)
}
detections.forEach { det ->
val boxColor = if (det.isPerson) Color.Red else Color.Green
drawRect(
color = boxColor,
topLeft = Offset(det.boundingBox.left * scaleX, det.boundingBox.top * scaleY),
size = Size(det.boundingBox.width() * scaleX, det.boundingBox.height() * scaleY),
style = Stroke(width = 7f)
)
}
}
}
if (!isLandscape || showLandscapeHud) {
val wifiTag = if (wifiBound) " • [WiFi-Lock]" else ""
val nightTag = if (nightVisionEnabled) " • [NOCHE]" else ""
val zoneTag = if (perimeterEnabled) " • [ZONA]" else ""
val zoomTag = if (zoomScale > 1f) " • [${(zoomScale * 10).roundToInt() / 10f}x]" else ""
Text(
text = if (isLandscape) "$statusText$wifiTag$nightTag$zoneTag$zoomTag • Fotos: $photosSavedCount" else "$statusText$wifiTag$nightTag$zoneTag$zoomTag",
color = if (nightVisionEnabled) Color(0xFF69F0AE) else Color.White,
fontSize = 11.sp,
modifier = Modifier
.align(Alignment.TopStart)
.background(Color(0x88000000))
.padding(6.dp)
)
}
if (isLandscape) {
if (intruderActive) {
Card(
colors = CardDefaults.cardColors(containerColor = Color(0xDDB71C1C)),
modifier = Modifier.align(Alignment.TopCenter).padding(top = 10.dp)
) {
Row(
modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
verticalAlignment = Alignment.CenterVertically
) {
Icon(Icons.Default.Warning, contentDescription = null, tint = Color.Yellow)
Spacer(Modifier.width(8.dp))
Text(
if (perimeterEnabled) "¡INTRUSO EN PERÍMETRO!" else "¡ALERTA INTRUSO DETECTADO!",
color = Color.White,
fontWeight = FontWeight.ExtraBold,
fontSize = 16.sp
)
}
}
} else if (flashlightDetected) {
Card(
colors = CardDefaults.cardColors(containerColor = Color(0xDDE65100)),
modifier = Modifier.align(Alignment.TopCenter).padding(top = 10.dp)
) {
Row(
modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
verticalAlignment = Alignment.CenterVertically
) {
Icon(Icons.Default.FlashlightOn, contentDescription = null, tint = Color.Yellow)
Spacer(Modifier.width(6.dp))
Text("¡HAZ DE LUZ DETECTADO!", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
}
}
}
if (showLandscapeHud) {
Row(
modifier = Modifier
.align(Alignment.BottomCenter)
.fillMaxWidth()
.background(Color(0x99000000))
.padding(horizontal = 10.dp, vertical = 6.dp),
horizontalArrangement = Arrangement.SpaceBetween,
verticalAlignment = Alignment.CenterVertically
) {
Row(
modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
horizontalArrangement = Arrangement.spacedBy(6.dp),
verticalAlignment = Alignment.CenterVertically
) {
Button(
onClick = { toggleConnection() },
colors = ButtonDefaults.buttonColors(
containerColor = if (isConnected) Color(0xFFD32F2F) else Color(0xFF2E7D32)
),
contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
) {
Icon(if (isConnected) Icons.Default.Stop else Icons.Default.PlayArrow, contentDescription = null)
Spacer(Modifier.width(4.dp))
Text(if (isConnected) "Parar" else "Conectar", fontSize = 12.sp)
}
Button(
onClick = { nightVisionEnabled = !nightVisionEnabled },
colors = ButtonDefaults.buttonColors(
containerColor = if (nightVisionEnabled) Color(0xFF1B5E20) else Color(0xFF37474F)
),
contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
) {
Text(if (nightVisionEnabled) "Noche ON" else "Noche", fontSize = 12.sp)
}
Button(
onClick = { perimeterEnabled = !perimeterEnabled },
colors = ButtonDefaults.buttonColors(
containerColor = if (perimeterEnabled) Color(0xFF8E0000) else Color(0xFF37474F)
),
contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
) {
Text(if (perimeterEnabled) "Zona ON" else "Zona", fontSize = 12.sp)
}
Button(
onClick = { voiceAlertEnabled = !voiceAlertEnabled },
colors = ButtonDefaults.buttonColors(
containerColor = if (voiceAlertEnabled) Color(0xFF0D47A1) else Color(0xFF37474F)
),
contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
) {
Text(if (voiceAlertEnabled) "Voz ON" else "Voz", fontSize = 12.sp)
}
Button(
onClick = { cycleZoom() },
colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF37474F)),
contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
) {
Text("${(zoomScale * 10).roundToInt() / 10f}x", fontSize = 12.sp)
}
Button(
onClick = { showLogDialog = true },
colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF37474F)),
contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
) {
Text("Bitácora", fontSize = 12.sp, color = Color(0xFF80CBC4))
}
Button(
onClick = { openV380App() },
colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF455A64)),
contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
) {
Text("V380", fontSize = 12.sp, color = Color(0xFFFFB74D))
}
}
Spacer(Modifier.width(8.dp))
Button(
onClick = { callCarabineros() },
colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1B5E20)),
contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
) {
Icon(Icons.Default.Call, contentDescription = null, tint = Color.White)
Spacer(Modifier.width(4.dp))
Text("CARABINEROS", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
}
}
} else {
FloatingActionButton(
onClick = { callCarabineros() },
containerColor = Color(0xCC1B5E20),
contentColor = Color.White,
modifier = Modifier
.align(Alignment.BottomEnd)
.padding(14.dp)
.size(48.dp)
) {
Icon(Icons.Default.Call, contentDescription = "Llamar a Carabineros")
}
}
}
}
if (!isLandscape) {
Text(
text = if (detections.isEmpty()) "Detecciones: Ninguna"
else "Detectado: " + detections.joinToString { "${it.categoryEs} (${(it.score * 100).toInt()}%)" },
color = Color(0xFFB0BEC5),
fontSize = 13.sp,
modifier = Modifier.padding(vertical = 6.dp)
)
Button(
onClick = { callCarabineros() },
colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1B5E20)),
shape = RoundedCornerShape(10.dp),
modifier = Modifier.fillMaxWidth().height(54.dp)
) {
Icon(Icons.Default.Call, contentDescription = null, tint = Color.White)
Spacer(Modifier.width(10.dp))
Text(
"LLAMAR A CARABINEROS (+56 9 8729 6485)",
color = Color.White,
fontWeight = FontWeight.Bold,
fontSize = 14.sp
)
}
}
}
// Diálogo de Bitácora del Turno
if (showLogDialog) {
AlertDialog(
onDismissRequest = { showLogDialog = false },
title = {
Row(
modifier = Modifier.fillMaxWidth(),
horizontalArrangement = Arrangement.SpaceBetween,
verticalAlignment = Alignment.CenterVertically
) {
Text("Bitácora del Turno", fontSize = 18.sp)
Row {
IconButton(onClick = {
if (shiftLogs.isNotEmpty()) {
clipboardManager.setText(AnnotatedString(shiftLogs.joinToString("\n")))
Toast.makeText(context, "Bitácora copiada al portapapeles", Toast.LENGTH_SHORT).show()
}
}) {
Icon(Icons.Default.ContentCopy, contentDescription = "Copiar Bitácora", tint = Color(0xFF81C784))
}
IconButton(onClick = { clearShiftLogs() }) {
Icon(Icons.Default.Delete, contentDescription = "Limpiar Bitácora", tint = Color(0xFFE57373))
}
}
}
},
text = {
if (shiftLogs.isEmpty()) {
Text("No hay novedades registradas aún en este turno.", fontSize = 13.sp)
} else {
LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
items(shiftLogs) { entry ->
Text(
text = entry,
fontSize = 12.sp,
color = if (entry.contains("INTRUSO")) Color(0xFFFF8A80) else Color.LightGray,
modifier = Modifier.padding(vertical = 4.dp)
)
HorizontalDivider(color = Color.DarkGray)
}
}
}
},
confirmButton = {
TextButton(onClick = { showLogDialog = false }) { Text("Cerrar") }
}
)
}
if (showConfigDialog) {
AlertDialog(
onDismissRequest = { showConfigDialog = false },
title = { Text("Ajustes de Cámara y Perímetro") },
text = {
Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
OutlinedTextField(value = userInput, onValueChange = { userInput = it }, label = { Text("Usuario (opcional)") })
OutlinedTextField(value = passInput, onValueChange = { passInput = it }, label = { Text("Contraseña (opcional)") })
OutlinedTextField(value = portInput, onValueChange = { portInput = it }, label = { Text("Puerto (ej. 554)") })
OutlinedTextField(value = pathInput, onValueChange = { pathInput = it }, label = { Text("Ruta (ej. /live/ch00_1)") })
Row(
modifier = Modifier.fillMaxWidth(),
horizontalArrangement = Arrangement.SpaceBetween,
verticalAlignment = Alignment.CenterVertically
) {
Text("Filtro verde en Modo Noche", fontSize = 13.sp)
Switch(checked = nightVisionGreen, onCheckedChange = { nightVisionGreen = it })
}
Text("Tamaño del Perímetro Virtual:", fontSize = 13.sp, fontWeight = FontWeight.Bold)
Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
OutlinedButton(onClick = {
zoneLeft = 0.05f; zoneTop = 0.05f; zoneRight = 0.95f; zoneBottom = 0.95f
}) { Text("Amplio", fontSize = 12.sp) }
OutlinedButton(onClick = {
zoneLeft = 0.20f; zoneTop = 0.20f; zoneRight = 0.80f; zoneBottom = 0.85f
}) { Text("Centro", fontSize = 12.sp) }
OutlinedButton(onClick = {
zoneLeft = 0.30f; zoneTop = 0.30f; zoneRight = 0.70f; zoneBottom = 0.75f
}) { Text("Estrecho", fontSize = 12.sp) }
}
}
},
confirmButton = {
TextButton(onClick = {
prefs.cameraUser = userInput
prefs.cameraPass = passInput
prefs.streamPort = portInput
prefs.streamPath = pathInput
showConfigDialog = false
}) { Text("Guardar") }
},
dismissButton = {
TextButton(onClick = { showConfigDialog = false }) { Text("Cancelar") }
}
)
}
}
