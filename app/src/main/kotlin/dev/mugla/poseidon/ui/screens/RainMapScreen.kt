package dev.mugla.poseidon.ui.screens

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import dev.mugla.poseidon.core.model.ForecastCondition
import dev.mugla.poseidon.core.model.TimeFormat
import dev.mugla.poseidon.core.model.TimeFormat.capitalizeTurkish
import dev.mugla.poseidon.core.network.HttpClient
import dev.mugla.poseidon.ui.theme.WeatherStyle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.MapTileProviderBasic
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.util.MapTileIndex
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.TilesOverlay
import java.time.Instant
import kotlin.math.max
import kotlin.math.roundToInt

private enum class MapMode(val label: String) {
    RADAR("Radar"),
    POSEIDON("Poseidon")
}

private enum class PoseidonLayer(val param: String, val label: String) {
    RAIN("rain", "Yağış"),
    WIND("wind", "Rüzgâr"),
    TEMP("t2m", "Sıcaklık"),
    CLOUDS("clouds", "Bulut")
}

private data class RadarFrame(
    val timeSeconds: Long,
    val path: String,
    val isForecast: Boolean
) {
    val timeMillis: Long get() = timeSeconds * 1000L
}

private data class DistrictWeatherPin(
    val id: String,
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val isPrimary: Boolean,
    val temperature: Double? = null,
    val rainMM: Double = 0.0,
    val condition: ForecastCondition? = null
) {
    companion object {
        val defaults = listOf(
            DistrictWeatherPin("mentese", "Menteşe", 37.2153, 28.3636, true),
            DistrictWeatherPin("bodrum", "Bodrum", 37.0344, 27.4305, false),
            DistrictWeatherPin("marmaris", "Marmaris", 36.8550, 28.2742, false),
            DistrictWeatherPin("fethiye", "Fethiye", 36.6220, 29.1164, false),
            DistrictWeatherPin("milas", "Milas", 37.3164, 27.7839, false),
            DistrictWeatherPin("yatagan", "Yatağan", 37.3396, 28.1400, false),
            DistrictWeatherPin("koycegiz", "Köyceğiz", 36.9689, 28.6914, false),
            DistrictWeatherPin("datca", "Datça", 36.7278, 27.6869, false),
            DistrictWeatherPin("ortaca", "Ortaca", 36.8392, 28.7650, false)
        )
    }
}

@Serializable
private data class RainViewerResponse(
    val host: String? = null,
    val radar: Radar? = null
) {
    @Serializable
    data class Radar(
        val past: List<Item>? = null,
        val nowcast: List<Item>? = null
    ) {
        @Serializable
        data class Item(val time: Long, val path: String)
    }
}

@Serializable
private data class BatchCurrentResponse(val current: Current? = null) {
    @Serializable
    data class Current(
        val temperature_2m: Double? = null,
        val precipitation: Double? = null,
        val weather_code: Int? = null
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RainMapScreen(forecastTimeMillis: Long?) {
    val scope = rememberCoroutineScope()
    var mode by remember { mutableStateOf(MapMode.RADAR) }
    var poseidonLayer by remember { mutableStateOf(PoseidonLayer.RAIN) }

    // Radar state
    var radarHost by remember { mutableStateOf("https://tilecache.rainviewer.com") }
    var radarFrames by remember { mutableStateOf<List<RadarFrame>>(emptyList()) }
    var frameIndex by remember { mutableIntStateOf(0) }
    var isPlaying by remember { mutableStateOf(false) }
    var loadingRadar by remember { mutableStateOf(false) }
    var radarError by remember { mutableStateOf(false) }
    var districtPins by remember { mutableStateOf(DistrictWeatherPin.defaults) }

    // WebView state
    var webLoading by remember { mutableStateOf(true) }
    var webFailed by remember { mutableStateOf(false) }
    var webAttempt by remember { mutableIntStateOf(0) }

    suspend fun loadRadarFrames() {
        if (loadingRadar) return
        loadingRadar = true
        radarError = false
        runCatching {
            val raw = HttpClient.getText("https://api.rainviewer.com/public/weather-maps.json", timeoutSeconds = 12)
            val decoded = HttpClient.json.decodeFromString<RainViewerResponse>(raw)
            decoded.host?.takeIf { it.isNotBlank() }?.let { radarHost = it }
            val past = decoded.radar?.past.orEmpty().map { RadarFrame(it.time, it.path, false) }
            val nowcast = decoded.radar?.nowcast.orEmpty().map { RadarFrame(it.time, it.path, true) }
            val combined = past + nowcast
            if (combined.isEmpty()) error("No frames")
            radarFrames = combined
            frameIndex = max(0, past.size - 1)
        }.onFailure {
            radarError = true
        }
        loadingRadar = false
    }

    suspend fun loadRegionalTemperatures() {
        val base = DistrictWeatherPin.defaults
        val lats = base.joinToString(",") { it.latitude.toString() }
        val lons = base.joinToString(",") { it.longitude.toString() }
        val url = "https://api.open-meteo.com/v1/forecast?latitude=$lats&longitude=$lons&current=temperature_2m,precipitation,weather_code&timezone=Europe%2FIstanbul"
        runCatching {
            val raw = HttpClient.getText(url, timeoutSeconds = 10)
            val list = HttpClient.json.decodeFromString<List<BatchCurrentResponse>>(raw)
            if (list.size == base.size) {
                districtPins = base.indices.map { i ->
                    base[i].copy(
                        temperature = list[i].current?.temperature_2m,
                        rainMM = list[i].current?.precipitation ?: 0.0,
                        condition = list[i].current?.weather_code?.let(ForecastCondition::fromWMO)
                    )
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        if (radarFrames.isEmpty()) {
            launch { loadRadarFrames() }
            launch { loadRegionalTemperatures() }
        }
    }

    LaunchedEffect(isPlaying, radarFrames.size) {
        if (!isPlaying || radarFrames.size <= 1) return@LaunchedEffect
        while (isPlaying) {
            delay(750L)
            frameIndex = (frameIndex + 1) % radarFrames.size
        }
    }

    DisposableEffect(Unit) {
        onDispose { isPlaying = false }
    }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.width(210.dp)) {
                        MapMode.entries.forEachIndexed { idx, item ->
                            SegmentedButton(
                                selected = mode == item,
                                onClick = { mode = item },
                                shape = SegmentedButtonDefaults.itemShape(index = idx, count = MapMode.entries.size),
                                label = { Text(item.label, fontSize = 13.sp) }
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                ),
                actions = {
                    if (mode == MapMode.RADAR) {
                        IconButton(
                            onClick = {
                                scope.launch {
                                    launch { loadRadarFrames() }
                                    launch { loadRegionalTemperatures() }
                                }
                            },
                            enabled = !loadingRadar
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Radarı yenile")
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (mode == MapMode.RADAR) {
                val activeFrame = radarFrames.getOrNull(frameIndex)
                NativeRadarMapView(
                    radarHost = radarHost,
                    framePath = activeFrame?.path,
                    pins = districtPins,
                    modifier = Modifier.fillMaxSize()
                )

                // Top intensity legend
                Surface(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 10.dp)
                        .shadow(4.dp, CircleShape),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.90f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("Hafif", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Box(
                            modifier = Modifier
                                .width(140.dp)
                                .height(7.dp)
                                .clip(CircleShape)
                                .background(
                                    Brush.horizontalGradient(
                                        listOf(Color(0xFF009688), Color(0xFF4CAF50), Color(0xFFFFEB3B), Color(0xFFFF9800), Color(0xFFF44336), Color(0xFF9C27B0))
                                    )
                                )
                        )
                        Text("Şiddetli", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }

                // Floating bottom time scrubber
                Surface(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                        .widthIn(max = 460.dp)
                        .fillMaxWidth()
                        .shadow(8.dp, RoundedCornerShape(24.dp)),
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f)
                ) {
                    Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        if (radarFrames.isNotEmpty()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Surface(
                                    onClick = { isPlaying = !isPlaying },
                                    shape = CircleShape,
                                    color = WeatherStyle.Accent,
                                    modifier = Modifier.size(38.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                            contentDescription = if (isPlaying) "Duraklat" else "Oynat",
                                            tint = Color.White,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = if (activeFrame?.isForecast == true) "Yağış Öngörüsü" else "Canlı Radar · Muğla",
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Spacer(Modifier.weight(1f))
                                        if (activeFrame != null) {
                                            Text(
                                                text = TimeFormat.format(activeFrame.timeMillis, "EEE HH.mm") + " TSİ",
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    Slider(
                                        value = frameIndex.toFloat(),
                                        onValueChange = {
                                            isPlaying = false
                                            frameIndex = it.roundToInt().coerceIn(0, max(0, radarFrames.size - 1))
                                        },
                                        valueRange = 0f..max(1, radarFrames.size - 1).toFloat(),
                                        steps = max(0, radarFrames.size - 2),
                                        modifier = Modifier.height(30.dp)
                                    )
                                }
                            }
                        } else if (loadingRadar) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Text("Radar katmanı yükleniyor…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        } else if (radarError) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Radar verisi alınamadı.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Spacer(Modifier.weight(1f))
                                TextButton(onClick = { scope.launch { loadRadarFrames() } }) {
                                    Text("Tekrar dene")
                                }
                            }
                        }
                    }
                }
            } else {
                val poseidonUrl = remember(poseidonLayer, forecastTimeMillis, webAttempt) {
                    val b = Uri.parse("https://poseidon.hcmr.gr/map").buildUpon()
                        .appendQueryParameter("model", "meteo")
                        .appendQueryParameter("param", poseidonLayer.param)
                        .appendQueryParameter("coords", "37.359,27.675,8")
                        .appendQueryParameter("app", "pwa")
                    if (forecastTimeMillis != null) {
                        b.appendQueryParameter("date", Instant.ofEpochMilli(forecastTimeMillis).toString())
                    }
                    b.build().toString()
                }

                PoseidonWebView(
                    url = poseidonUrl,
                    onStatus = { loading, failed ->
                        webLoading = loading
                        webFailed = failed
                    },
                    modifier = Modifier.fillMaxSize()
                )

                // Floating layer switcher
                Surface(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 10.dp)
                        .shadow(4.dp, CircleShape),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
                ) {
                    Row(
                        modifier = Modifier.padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        PoseidonLayer.entries.forEach { layer ->
                            val active = layer == poseidonLayer
                            Surface(
                                onClick = {
                                    webLoading = true
                                    webFailed = false
                                    poseidonLayer = layer
                                },
                                shape = CircleShape,
                                color = if (active) WeatherStyle.Accent else Color.Transparent
                            ) {
                                Text(
                                    text = layer.label,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (active) Color.White else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }

                if (webLoading) {
                    Surface(
                        modifier = Modifier.align(Alignment.Center),
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                        shadowElevation = 4.dp
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            Text("Poseidon haritası yükleniyor…", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                } else if (webFailed) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background)
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(Icons.Rounded.Map, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(44.dp))
                        Spacer(Modifier.height(10.dp))
                        Text("Harita açılamadı", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text("İnternet bağlantınızı kontrol edip tekrar deneyin.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(14.dp))
                        Button(onClick = {
                            webLoading = true
                            webFailed = false
                            webAttempt += 1
                        }) {
                            Text("Tekrar dene")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NativeRadarMapView(
    radarHost: String,
    framePath: String?,
    pins: List<DistrictWeatherPin>,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val mapView = remember {
        Configuration.getInstance().userAgentValue = "PoseidonMenteseAndroid/1.0 (dev.mugla.poseidon)"
        MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            controller.setZoom(8.6)
            controller.setCenter(GeoPoint(37.05, 28.30))
        }
    }
    var lastPath by remember { mutableStateOf<String?>(null) }
    var activeRadarOverlay by remember { mutableStateOf<TilesOverlay?>(null) }
    var lastPins by remember { mutableStateOf<List<DistrictWeatherPin>>(emptyList()) }

    DisposableEffect(mapView) {
        mapView.onResume()
        onDispose {
            mapView.onPause()
            mapView.onDetach()
        }
    }

    AndroidView(
        factory = { mapView },
        update = { map ->
            if (framePath != lastPath) {
                lastPath = framePath
                activeRadarOverlay?.let { map.overlays.remove(it) }
                if (framePath != null) {
                    val tileSource = object : OnlineTileSourceBase(
                        "RainViewer_${framePath.hashCode()}",
                        2,
                        7,
                        256,
                        ".png",
                        arrayOf(radarHost)
                    ) {
                        override fun getTileURLString(pMapTileIndex: Long): String {
                            val z = MapTileIndex.getZoom(pMapTileIndex)
                            val x = MapTileIndex.getX(pMapTileIndex)
                            val y = MapTileIndex.getY(pMapTileIndex)
                            return "$radarHost$framePath/256/$z/$x/$y/2/1_1.png"
                        }
                    }
                    val provider = MapTileProviderBasic(context.applicationContext, tileSource)
                    val overlay = TilesOverlay(provider, context.applicationContext).apply {
                        loadingBackgroundColor = android.graphics.Color.TRANSPARENT
                        loadingLineColor = android.graphics.Color.TRANSPARENT
                        setColorFilter(
                            android.graphics.ColorMatrixColorFilter(
                                floatArrayOf(
                                    1f, 0f, 0f, 0f, 0f,
                                    0f, 1f, 0f, 0f, 0f,
                                    0f, 0f, 1f, 0f, 0f,
                                    0f, 0f, 0f, 0.72f, 0f
                                )
                            )
                        )
                    }
                    activeRadarOverlay = overlay
                    map.overlays.add(0, overlay)
                }
                map.invalidate()
            }

            if (pins != lastPins) {
                lastPins = pins
                map.overlays.removeAll { it is Marker }
                val density = context.resources.displayMetrics.density
                pins.forEach { pin ->
                    val marker = Marker(map).apply {
                        position = GeoPoint(pin.latitude, pin.longitude)
                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                        title = pin.name
                        snippet = pin.temperature?.let { t ->
                            val tempStr = "${t.roundToInt()}°C"
                            when {
                                pin.rainMM >= 0.1 -> "$tempStr · ${TimeFormat.formatNumber(pin.rainMM, 1)} mm"
                                pin.condition != null -> "$tempStr · ${pin.condition.label.capitalizeTurkish()}"
                                else -> tempStr
                            }
                        }
                        icon = BitmapDrawable(context.resources, renderPinBitmap(pin, density))
                    }
                    map.overlays.add(marker)
                }
                map.invalidate()
            }
        },
        modifier = modifier
    )
}

private fun renderPinBitmap(pin: DistrictWeatherPin, density: Float): Bitmap {
    val tempText = pin.temperature?.let { "${it.roundToInt()}°" } ?: "•"
    val text = if (pin.isPrimary) "${pin.name} $tempText" else tempText
    val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE
        textSize = (if (pin.isPrimary) 13f else 12f) * density
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    val textW = textPaint.measureText(text)
    val fm = textPaint.fontMetrics
    val textH = fm.descent - fm.ascent
    val padH = (if (pin.isPrimary) 10f else 8f) * density
    val padV = 5f * density
    val w = max(30f * density, textW + padH * 2f).roundToInt()
    val h = (textH + padV * 2f).roundToInt()

    val bgInt = when {
        pin.rainMM >= 0.2 -> android.graphics.Color.argb(242, 31, 122, 240)
        pin.isPrimary -> android.graphics.Color.argb(245, 26, 112, 235)
        pin.temperature != null -> when {
            pin.temperature < 8 -> android.graphics.Color.argb(235, 41, 138, 199)
            pin.temperature < 16 -> android.graphics.Color.argb(235, 41, 163, 122)
            pin.temperature < 24 -> android.graphics.Color.argb(235, 217, 143, 31)
            else -> android.graphics.Color.argb(235, 224, 77, 51)
        }
        else -> android.graphics.Color.argb(230, 26, 115, 235)
    }

    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val rect = RectF(density, density, w - density, h - density)
    val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = bgInt
        style = Paint.Style.FILL
    }
    val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.argb(217, 255, 255, 255)
        style = Paint.Style.STROKE
        strokeWidth = (if (pin.isPrimary) 1.8f else 1.2f) * density
    }
    canvas.drawRoundRect(rect, h / 2f, h / 2f, bgPaint)
    canvas.drawRoundRect(rect, h / 2f, h / 2f, strokePaint)
    canvas.drawText(text, (w - textW) / 2f, (h - textH) / 2f - fm.ascent, textPaint)
    return bmp
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun PoseidonWebView(
    url: String,
    onStatus: (loading: Boolean, failed: Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    var lastUrl by remember { mutableStateOf<String?>(null) }

    AndroidView(
        factory = { context ->
            WebView(context).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView?, loadedUrl: String?) {
                        onStatus(false, false)
                        view?.evaluateJavascript(
                            """
                            setTimeout(function() {
                              document.querySelectorAll('.cc-window, .cc-banner, #cookie-notice').forEach(function(el) {
                                if (el && el.tagName !== 'HTML' && el.tagName !== 'BODY' && el.offsetHeight > 0 && el.offsetHeight < 140) {
                                  el.style.display = 'none';
                                }
                              });
                            }, 1600);
                            """.trimIndent(),
                            null
                        )
                    }

                    override fun onReceivedError(
                        view: WebView?,
                        request: WebResourceRequest?,
                        error: WebResourceError?
                    ) {
                        if (request?.isForMainFrame == true) {
                            onStatus(false, true)
                        }
                    }
                }
            }
        },
        update = { webView ->
            if (lastUrl != url) {
                lastUrl = url
                onStatus(true, false)
                webView.loadUrl(url)
            }
        },
        modifier = modifier
    )
}
