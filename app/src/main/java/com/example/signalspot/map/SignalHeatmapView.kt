package com.example.signalspot.map

import android.graphics.Color as AndroidColor
import android.location.Location
import android.text.format.DateUtils
import android.view.ViewGroup
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.signalspot.R
import com.example.signalspot.collector.SignalStrengthBars
import com.example.signalspot.data.GRID_SIZE
import com.example.signalspot.data.SignalReading
import com.example.signalspot.data.gridKeyFor
import com.example.signalspot.data.normalizeCarrierName
import com.example.signalspot.ui.theme.SignalFairAmber
import com.example.signalspot.ui.theme.SignalStrongGreen
import com.example.signalspot.ui.theme.SignalWeakRed
import java.util.Locale
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.MapTileProviderBasic
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.util.MapTileIndex
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Polygon
import org.osmdroid.views.overlay.TilesOverlay

// Approximate center of BatStateU Alangilan.
private const val CAMPUS_LAT = 13.7847
private const val CAMPUS_LON = 121.0735

// Shared animation timing across panels and floating controls
private const val PANEL_ANIM_ENTER_MS = 240
private const val PANEL_ANIM_EXIT_MS = 200

// Free high-resolution satellite imagery (Esri World Imagery, verified crisp up to Z18 in Batangas)
private val EsriSatelliteTileSource = object : OnlineTileSourceBase(
    "EsriWorldImageryZ18",
    0,
    18,
    256,
    ".jpg",
    arrayOf("https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/")
) {
    override fun getTileURLString(pMapTileIndex: Long): String {
        val zoom = MapTileIndex.getZoom(pMapTileIndex)
        val x = MapTileIndex.getX(pMapTileIndex)
        val y = MapTileIndex.getY(pMapTileIndex)
        return "$baseUrl$zoom/$y/$x"
    }
}

// Free transparent street & road name labels overlay (Esri World Transportation — no API key)
private val EsriRoadsLabelsTileSource = object : OnlineTileSourceBase(
    "EsriWorldTransportationZ18",
    0,
    18,
    256,
    ".png",
    arrayOf("https://server.arcgisonline.com/ArcGIS/rest/services/Reference/World_Transportation/MapServer/tile/")
) {
    override fun getTileURLString(pMapTileIndex: Long): String {
        val zoom = MapTileIndex.getZoom(pMapTileIndex)
        val x = MapTileIndex.getX(pMapTileIndex)
        val y = MapTileIndex.getY(pMapTileIndex)
        return "$baseUrl$zoom/$y/$x"
    }
}

// Free transparent place & landmark labels overlay (Esri Boundaries & Places — no API key)
private val EsriPlacesLabelsTileSource = object : OnlineTileSourceBase(
    "EsriWorldPlacesZ18",
    0,
    18,
    256,
    ".png",
    arrayOf("https://server.arcgisonline.com/ArcGIS/rest/services/Reference/World_Boundaries_and_Places/MapServer/tile/")
) {
    override fun getTileURLString(pMapTileIndex: Long): String {
        val zoom = MapTileIndex.getZoom(pMapTileIndex)
        val x = MapTileIndex.getX(pMapTileIndex)
        val y = MapTileIndex.getY(pMapTileIndex)
        return "$baseUrl$zoom/$y/$x"
    }
}

private enum class MapFocusMode {
    NONE,
    NEAREST_STRONG,
    BSU_CAMPUS,
    MY_GPS
}

internal enum class SignalLevel(
    val label: String,
    val fillColor: Int,
    val composeColor: Color
) {
    STRONG("Strong", 0x8012B76A.toInt(), SignalStrongGreen),
    FAIR("Fair", 0x80F59E0B.toInt(), SignalFairAmber),
    WEAK("Weak / 2G", 0x80EF4444.toInt(), SignalWeakRed)
}

internal data class GridSquareSummary(
    val gridKey: String,
    val row: Long,
    val col: Long,
    val level: SignalLevel,
    val avgBars: Double,
    val allReadingsInSquare: List<SignalReading>,
    val filteredReadings: List<SignalReading>
) {
    val centerLat: Double get() = (row + 0.5) * GRID_SIZE
    val centerLng: Double get() = (col + 0.5) * GRID_SIZE
}

/**
 * Groups real Firestore [SignalReading] records into ~22 m x 22 m squares (GRID_SIZE = 0.0002)
 * filtered by both Carrier and Network Type (Proposal Week 2 & Part 5A).
 *
 * Fixes:
 * 1. Ignores invalid/blank sensor records (Unknown carrier with 0 bars & 0 dBm) so they never
 *    drag down valid Smart/Globe/DITO readings into Red.
 * 2. When viewing "All" carriers, averages equally across carriers that ACTUALLY have readings
 *    in the square (missing carriers never count as 0, and one carrier's repeated logs don't
 *    drown out another carrier).
 * 3. Only downgrades a square to Weak/2G when >= 50% of its readings are 2G (never letting a
 *    single stray 2G reading override strong 4G/5G readings).
 */
internal fun buildGridSquares(
    allReadings: List<SignalReading>,
    carrierFilter: String,
    networkFilter: String
): List<GridSquareSummary> {
    val knownCarriers = setOf("Smart", "Globe", "DITO")

    // Filter out invalid coordinates and blank/unreadable SIM records (0 bars, 0 dBm, Unknown)
    val validReadings = allReadings.filter { r ->
        val hasCoords = r.lat != 0.0 || r.lng != 0.0
        val normalizedCarrier = normalizeCarrierName(r.carrier)
        val isEmptyUnreadable =
            normalizedCarrier == "Unknown" && r.level == 0 && r.dbm == 0
        hasCoords && !isEmptyUnreadable
    }

    val groupedAll = validReadings.groupBy { reading ->
        reading.gridKey.ifBlank { gridKeyFor(reading.lat, reading.lng) }
    }

    val summaries = mutableListOf<GridSquareSummary>()

    for ((key, squareReadings) in groupedAll) {
        // If this square has readings from known Philippine carriers (Smart/Globe/DITO),
        // exclude stray "Unknown" carrier records from polluting the square's score.
        val hasKnownCarrierInSquare = squareReadings.any {
            normalizeCarrierName(it.carrier) in knownCarriers
        }
        val cleanSquareReadings = if (hasKnownCarrierInSquare) {
            squareReadings.filter { normalizeCarrierName(it.carrier) in knownCarriers }
        } else {
            squareReadings
        }

        val filtered = cleanSquareReadings.filter { r ->
            val normalizedCarrier = normalizeCarrierName(r.carrier)
            val carrierMatches =
                carrierFilter == "All" ||
                    normalizedCarrier.equals(carrierFilter, ignoreCase = true)
            val networkMatches =
                networkFilter == "All" || r.networkType.equals(networkFilter, ignoreCase = true)
            carrierMatches && networkMatches
        }
        if (filtered.isEmpty()) continue

        val sample = filtered.first()
        val row = floor(sample.lat / GRID_SIZE).toLong()
        val col = floor(sample.lng / GRID_SIZE).toLong()

        // Compute per-carrier averages for carriers that actually exist in `filtered`
        val byCarrier = filtered.groupBy { normalizeCarrierName(it.carrier) }
        val carrierAverages = byCarrier.values.map { list ->
            val avg = list.map { it.level }.average()
            val isMostly2G = list.count { it.networkType.equals("2G", ignoreCase = true) } * 2 >= list.size
            avg to isMostly2G
        }

        val avgBars = carrierAverages.map { it.first }.average()
        val majorityIs2G = carrierAverages.count { it.second } * 2 >= carrierAverages.size

        val signalLevel = when {
            majorityIs2G || avgBars < 1.5 -> SignalLevel.WEAK
            avgBars >= 3.0 -> SignalLevel.STRONG
            else -> SignalLevel.FAIR
        }

        summaries.add(
            GridSquareSummary(
                gridKey = key,
                row = row,
                col = col,
                level = signalLevel,
                avgBars = avgBars,
                allReadingsInSquare = cleanSquareReadings,
                filteredReadings = filtered
            )
        )
    }

    return summaries
}

private fun buildRealSquarePolygon(
    summary: GridSquareSummary,
    isSelected: Boolean,
    isSatelliteMode: Boolean,
    onSquareTapped: (GridSquareSummary) -> Unit
): Polygon {
    val south = summary.row * GRID_SIZE
    val west = summary.col * GRID_SIZE
    val north = south + GRID_SIZE
    val east = west + GRID_SIZE

    return Polygon().apply {
        points = listOf(
            GeoPoint(south, west),
            GeoPoint(south, east),
            GeoPoint(north, east),
            GeoPoint(north, west)
        )
        fillPaint.color = summary.level.fillColor
        outlinePaint.color = when {
            isSelected && isSatelliteMode -> AndroidColor.WHITE
            isSelected -> AndroidColor.rgb(7, 37, 64)
            isSatelliteMode -> AndroidColor.argb(180, 255, 255, 255)
            else -> AndroidColor.argb(120, 7, 37, 64)
        }
        outlinePaint.strokeWidth = if (isSelected) 5.5f else 1.8f
        setOnClickListener { _, _, _ ->
            onSquareTapped(summary)
            true
        }
    }
}

private fun buildUserAccuracyHalo(lat: Double, lng: Double, accuracyMeters: Float): Polygon {
    val radiusMeters = accuracyMeters.toDouble().coerceIn(8.0, 150.0)
    return Polygon().apply {
        points = Polygon.pointsAsCircle(GeoPoint(lat, lng), radiusMeters)
        fillPaint.color = AndroidColor.argb(42, 0, 158, 168)
        outlinePaint.color = AndroidColor.argb(130, 0, 168, 181)
        outlinePaint.strokeWidth = 2f
        infoWindow = null
        // Pass taps straight through to squares underneath!
        setOnClickListener { _, _, _ -> false }
    }
}

private fun buildUserLocationDot(lat: Double, lng: Double): Polygon {
    return Polygon().apply {
        points = Polygon.pointsAsCircle(GeoPoint(lat, lng), 4.5)
        fillPaint.color = AndroidColor.argb(245, 21, 94, 239)
        outlinePaint.color = AndroidColor.WHITE
        outlinePaint.strokeWidth = 5f
        infoWindow = null
        // Pass taps straight through to squares underneath!
        setOnClickListener { _, _, _ -> false }
    }
}

private fun moveCameraSmoothly(mapView: MapView, target: GeoPoint, targetZoom: Double = 18.0) {
    val safeZoom = targetZoom.coerceAtMost(mapView.maxZoomLevel)
    mapView.controller.stopAnimation(false)
    val currentCenter = mapView.mapCenter
    val dist = FloatArray(1)
    Location.distanceBetween(
        currentCenter.latitude,
        currentCenter.longitude,
        target.latitude,
        target.longitude,
        dist
    )
    if (dist[0] > 2000f) {
        mapView.controller.setZoom(safeZoom)
        mapView.controller.setCenter(target)
    } else {
        mapView.controller.animateTo(target, safeZoom, 450L)
    }
    mapView.invalidate()
}

@Composable
fun SignalHeatmapView(
    modifier: Modifier = Modifier,
    readings: List<SignalReading> = emptyList(),
    pendingOfflineCount: Int = 0,
    syncErrorMessage: String? = null,
    userLat: Double? = null,
    userLng: Double? = null,
    userAccuracyMeters: Float? = null,
    bottomControlsPadding: Dp = 12.dp,
    navBarOnlyPadding: Dp = bottomControlsPadding,
    isBottomOptionsOpen: Boolean = false,
    onSquareSelectionChanged: ((Boolean) -> Unit)? = null,
    onRequestMyLocation: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val carriers = listOf("All", "Smart", "Globe", "DITO")
    val networks = listOf("All", "5G", "4G", "3G", "2G")

    var selectedCarrier by remember { mutableStateOf("All") }
    var selectedNetwork by remember { mutableStateOf("All") }
    var selectedSquareKey by remember { mutableStateOf<String?>(null) }
    var activeFocusMode by remember { mutableStateOf(MapFocusMode.BSU_CAMPUS) }
    var isSatelliteMode by remember { mutableStateOf(false) }
    var hasAutoCenteredOnUser by remember { mutableStateOf(false) }

    // Cache last displayed square & notice so exit animations play smoothly
    var lastDisplayedSquare by remember { mutableStateOf<GridSquareSummary?>(null) }
    var mapNoticeMessage by remember { mutableStateOf<String?>(null) }
    var lastNoticeText by remember { mutableStateOf("") }

    var popupCardHeightPx by remember { mutableIntStateOf(0) }
    val popupCardHeightDp = with(LocalDensity.current) { popupCardHeightPx.toDp() }
    var topHeaderHeightPx by remember { mutableIntStateOf(0) }
    val topHeaderHeightDp = with(LocalDensity.current) { topHeaderHeightPx.toDp() }

    LaunchedEffect(mapNoticeMessage) {
        if (mapNoticeMessage != null) {
            lastNoticeText = mapNoticeMessage.orEmpty()
            delay(3000L)
            mapNoticeMessage = null
        }
    }

    remember {
        Configuration.getInstance().apply {
            load(context, context.getSharedPreferences("osmdroid", 0))
            userAgentValue = context.packageName
        }
    }

    val mapView = remember {
        MapView(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            isTilesScaledToDpi = false
            maxZoomLevel = 19.5
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            controller.setZoom(18.0)
            controller.setCenter(GeoPoint(CAMPUS_LAT, CAMPUS_LON))
        }
    }

    @Suppress("DEPRECATION")
    val roadsTileProvider = remember(mapView) {
        MapTileProviderBasic(context.applicationContext, EsriRoadsLabelsTileSource).apply {
            setTileRequestCompleteHandler(mapView.tileRequestCompleteHandler)
        }
    }
    @Suppress("DEPRECATION")
    val placesTileProvider = remember(mapView) {
        MapTileProviderBasic(context.applicationContext, EsriPlacesLabelsTileSource).apply {
            setTileRequestCompleteHandler(mapView.tileRequestCompleteHandler)
        }
    }
    val hybridRoadsOverlay = remember(roadsTileProvider) {
        TilesOverlay(roadsTileProvider, context.applicationContext).apply {
            loadingBackgroundColor = AndroidColor.TRANSPARENT
            loadingLineColor = AndroidColor.TRANSPARENT
        }
    }
    val hybridPlacesOverlay = remember(placesTileProvider) {
        TilesOverlay(placesTileProvider, context.applicationContext).apply {
            loadingBackgroundColor = AndroidColor.TRANSPARENT
            loadingLineColor = AndroidColor.TRANSPARENT
        }
    }

    LaunchedEffect(isSatelliteMode) {
        if (isSatelliteMode) {
            mapView.setTileSource(EsriSatelliteTileSource)
            mapView.setMultiTouchControls(false)
            mapView.minZoomLevel = 18.0
            mapView.maxZoomLevel = 18.0
            mapView.controller.setZoom(18.0)
        } else {
            mapView.setTileSource(TileSourceFactory.MAPNIK)
            mapView.setMultiTouchControls(true)
            mapView.minZoomLevel = 4.0
            mapView.maxZoomLevel = 19.5
        }
        mapView.invalidate()
    }

    val gridSquares = remember(readings, selectedCarrier, selectedNetwork) {
        buildGridSquares(readings, selectedCarrier, selectedNetwork)
    }

    val selectedSquare = remember(gridSquares, selectedSquareKey) {
        gridSquares.firstOrNull { it.gridKey == selectedSquareKey }
    }

    LaunchedEffect(selectedSquare) {
        if (selectedSquare != null) {
            lastDisplayedSquare = selectedSquare
        }
        onSquareSelectionChanged?.invoke(selectedSquare != null)
    }

    LaunchedEffect(userLat, userLng) {
        if (!hasAutoCenteredOnUser && userLat != null && userLng != null &&
            (userLat != 0.0 || userLng != 0.0)
        ) {
            moveCameraSmoothly(mapView, GeoPoint(userLat, userLng), 18.8)
            activeFocusMode = MapFocusMode.MY_GPS
            hasAutoCenteredOnUser = true
        }
    }

    LaunchedEffect(gridSquares, selectedSquareKey, isSatelliteMode, userLat, userLng, userAccuracyMeters) {
        mapView.overlays.clear()
        if (isSatelliteMode) {
            mapView.overlays.add(hybridRoadsOverlay)
            mapView.overlays.add(hybridPlacesOverlay)
        }
        gridSquares.forEach { summary ->
            mapView.overlays.add(
                buildRealSquarePolygon(
                    summary = summary,
                    isSelected = summary.gridKey == selectedSquareKey,
                    isSatelliteMode = isSatelliteMode
                ) { tapped ->
                    selectedSquareKey = tapped.gridKey
                }
            )
        }
        if (userLat != null && userLng != null && (userLat != 0.0 || userLng != 0.0)) {
            if (userAccuracyMeters != null && userAccuracyMeters > 0f) {
                mapView.overlays.add(buildUserAccuracyHalo(userLat, userLng, userAccuracyMeters))
            }
            mapView.overlays.add(buildUserLocationDot(userLat, userLng))
        }
        mapView.invalidate()
    }

    DisposableEffect(lifecycleOwner, mapView, roadsTileProvider, placesTileProvider) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            mapView.onResume()
        }
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            roadsTileProvider.detach()
            placesTileProvider.detach()
            mapView.onDetach()
        }
    }

    val hasLiveGps = userLat != null && userLng != null && (userLat != 0.0 || userLng != 0.0)

    // When a square comparison card is open, it sits right above the nav bar (replacing the bottom live card),
    // so there is NEVER a double-stacked card pushing controls into the top filter bar!
    val targetButtonsBottomPadding = if (selectedSquare != null) {
        navBarOnlyPadding + popupCardHeightDp + 10.dp
    } else {
        bottomControlsPadding
    }
    val animatedButtonsBottomPadding by animateDpAsState(
        targetValue = targetButtonsBottomPadding,
        animationSpec = tween(durationMillis = PANEL_ANIM_ENTER_MS, easing = FastOutSlowInEasing),
        label = "floatingButtonsPadding"
    )
    val animatedPopupBottomPadding by animateDpAsState(
        targetValue = navBarOnlyPadding,
        animationSpec = tween(durationMillis = PANEL_ANIM_ENTER_MS, easing = FastOutSlowInEasing),
        label = "popupBottomPadding"
    )

    Box(modifier = modifier.fillMaxSize()) {
        // 1. Full-screen OpenStreetMap / Hybrid Satellite Map
        AndroidView(
            factory = { mapView },
            modifier = Modifier.fillMaxSize()
        )

        // 2. Top Floating Brand Header + Mockup-Styled Filter Pills + Circular Map Tools
        val floatingBorder =
            BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .onGloballyPositioned { coords ->
                    topHeaderHeightPx = coords.size.height
                }
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Sleek Branded Header Pill (Logo + Two-Tone SignalSpot + Sync Pill + Gear)
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f),
                contentColor = MaterialTheme.colorScheme.onSurface,
                border = floatingBorder,
                shadowElevation = 9.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Image(
                            painter = painterResource(R.drawable.ic_signalspot_logo),
                            contentDescription = "SignalSpot Logo",
                            modifier = Modifier.size(30.dp)
                        )
                        Text(
                            text = buildAnnotatedString {
                                withStyle(
                                    SpanStyle(
                                        color = MaterialTheme.colorScheme.onSurface,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                ) {
                                    append("Signal")
                                }
                                withStyle(
                                    SpanStyle(
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                ) {
                                    append("Spot")
                                }
                            },
                            fontSize = 18.sp
                        )
                    }

                    val (pillText, pillColor) = when {
                        syncErrorMessage != null -> "Check Rules" to SignalWeakRed
                        pendingOfflineCount > 0 -> "$pendingOfflineCount Queued" to SignalFairAmber
                        else -> "Synced" to SignalStrongGreen
                    }
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = pillColor.copy(alpha = 0.14f)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(pillColor)
                            )
                            Text(
                                text = pillText,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = pillColor
                            )
                        }
                    }
                }
            }

            // Carrier Filter Row (All | Smart | Globe | DITO) — evenly balanced rounded pills
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                carriers.forEach { carrier ->
                    SleekFilterPill(
                        label = carrier,
                        selected = selectedCarrier == carrier,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            selectedCarrier = carrier
                            selectedSquareKey = null
                        }
                    )
                }
            }

            // Second Row: Circular Satellite View Toggle + Network Type Pills (All | 5G | 4G | 3G | 2G)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Circular Satellite View Toggle matching mockup
                val satBg by animateColorAsState(
                    targetValue = if (isSatelliteMode) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.surface.copy(alpha = 0.97f)
                    },
                    animationSpec = tween(200),
                    label = "satBg"
                )
                val satTint by animateColorAsState(
                    targetValue = if (isSatelliteMode) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    animationSpec = tween(200),
                    label = "satTint"
                )
                Surface(
                    onClick = {
                        isSatelliteMode = !isSatelliteMode
                        mapNoticeMessage = if (isSatelliteMode) {
                            "Satellite View (Z18 Hybrid)"
                        } else {
                            "Street View (OpenStreetMap)"
                        }
                    },
                    shape = CircleShape,
                    color = satBg,
                    contentColor = satTint,
                    border = if (isSatelliteMode) null else floatingBorder,
                    shadowElevation = 8.dp,
                    modifier = Modifier.size(40.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            painter = painterResource(R.drawable.ic_satellite_dish),
                            contentDescription = "Toggle Satellite View",
                            modifier = Modifier.size(19.dp),
                            tint = satTint
                        )
                    }
                }

                networks.forEach { net ->
                    SleekFilterPill(
                        label = if (net == "All") "All Nets" else net,
                        selected = selectedNetwork == net,
                        useContainerHighlight = true,
                        onClick = {
                            selectedNetwork = net
                            selectedSquareKey = null
                        }
                    )
                }
            }

            // Transient Map Feedback Banner
            AnimatedVisibility(
                visible = mapNoticeMessage != null,
                enter = fadeIn(tween(PANEL_ANIM_ENTER_MS)) + expandVertically(tween(PANEL_ANIM_ENTER_MS)),
                exit = fadeOut(tween(PANEL_ANIM_EXIT_MS)) + shrinkVertically(tween(PANEL_ANIM_EXIT_MS)),
                modifier = Modifier.align(Alignment.CenterHorizontally)
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.inverseSurface,
                    contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                    shadowElevation = 4.dp
                ) {
                    Text(
                        text = lastNoticeText,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
        }

        // 3. Bottom-Left Zoom Pill (+/-, hidden in Satellite View) + Compact Legend Pill
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 14.dp, bottom = animatedButtonsBottomPadding),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.Start
        ) {
            AnimatedVisibility(
                visible = !isSatelliteMode,
                enter = fadeIn(tween(PANEL_ANIM_ENTER_MS)) + expandVertically(tween(PANEL_ANIM_ENTER_MS)),
                exit = fadeOut(tween(PANEL_ANIM_EXIT_MS)) + shrinkVertically(tween(PANEL_ANIM_EXIT_MS))
            ) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f),
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    border = floatingBorder,
                    shadowElevation = 9.dp
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Surface(
                            onClick = { mapView.controller.zoomIn() },
                            color = Color.Transparent,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(40.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = "+",
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                        HorizontalDivider(modifier = Modifier.size(width = 24.dp, height = 1.dp))
                        Surface(
                            onClick = { mapView.controller.zoomOut() },
                            color = Color.Transparent,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(40.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = "−",
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = selectedSquare == null,
                enter = fadeIn(tween(PANEL_ANIM_ENTER_MS)) + expandVertically(tween(PANEL_ANIM_ENTER_MS)),
                exit = fadeOut(tween(PANEL_ANIM_EXIT_MS)) + shrinkVertically(tween(PANEL_ANIM_EXIT_MS))
            ) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f),
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    border = floatingBorder,
                    shadowElevation = 8.dp
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        LegendDot("Strong", SignalStrongGreen)
                        LegendDot("Fair", SignalFairAmber)
                        LegendDot("Weak", SignalWeakRed)
                    }
                }
            }
        }

        // 4. Right-Side Vertical Icon Tile Cards — smoothly bounded below top header & hide gracefully when Options drawer expands!
        AnimatedVisibility(
            visible = !isBottomOptionsOpen,
            enter = fadeIn(tween(PANEL_ANIM_ENTER_MS)),
            exit = fadeOut(tween(PANEL_ANIM_EXIT_MS)),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(
                    top = topHeaderHeightDp + 6.dp,
                    end = 14.dp,
                    bottom = animatedButtonsBottomPadding
                )
        ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.End
        ) {
            SelectableMapIconTile(
                iconRes = R.drawable.ic_nearest_strong,
                label = "Nearest\nStrong",
                selected = activeFocusMode == MapFocusMode.NEAREST_STRONG,
                onClick = {
                    val refLat = if (hasLiveGps) userLat else mapView.mapCenter.latitude
                    val refLng = if (hasLiveGps) userLng else mapView.mapCenter.longitude
                    val strongSquares = gridSquares.filter { it.level == SignalLevel.STRONG }
                    val nearest = strongSquares.minByOrNull { sq ->
                        val results = FloatArray(1)
                        Location.distanceBetween(
                            refLat,
                            refLng,
                            sq.centerLat,
                            sq.centerLng,
                            results
                        )
                        results[0]
                    }
                    if (nearest != null) {
                        activeFocusMode = MapFocusMode.NEAREST_STRONG
                        moveCameraSmoothly(
                            mapView,
                            GeoPoint(nearest.centerLat, nearest.centerLng),
                            19.0
                        )
                        selectedSquareKey = nearest.gridKey
                    } else {
                        mapNoticeMessage = "No Strong (green) squares for this filter"
                    }
                }
            )

            SelectableMapIconTile(
                iconRes = R.drawable.ic_campus_building,
                label = "BSU Campus",
                selected = activeFocusMode == MapFocusMode.BSU_CAMPUS,
                onClick = {
                    activeFocusMode = MapFocusMode.BSU_CAMPUS
                    selectedSquareKey = null
                    moveCameraSmoothly(mapView, GeoPoint(CAMPUS_LAT, CAMPUS_LON), 18.5)
                }
            )

            SelectableMapIconTile(
                iconRes = R.drawable.ic_pin_gps,
                label = if (hasLiveGps) "My GPS" else "Find GPS",
                selected = activeFocusMode == MapFocusMode.MY_GPS,
                onClick = {
                    activeFocusMode = MapFocusMode.MY_GPS
                    selectedSquareKey = null
                    onRequestMyLocation?.invoke()
                    if (hasLiveGps) {
                        moveCameraSmoothly(mapView, GeoPoint(userLat, userLng), 19.0)
                    } else {
                        mapNoticeMessage = "Locating your GPS position..."
                    }
                }
            )
        }
        }

        // 5. Upgraded Square-Tap Carrier Comparison Sheet/Card
        AnimatedVisibility(
            visible = selectedSquare != null,
            enter = fadeIn(tween(PANEL_ANIM_ENTER_MS, easing = FastOutSlowInEasing)) +
                slideInVertically(
                    animationSpec = tween(PANEL_ANIM_ENTER_MS, easing = FastOutSlowInEasing),
                    initialOffsetY = { it / 3 }
                ),
            exit = fadeOut(tween(PANEL_ANIM_EXIT_MS, easing = FastOutSlowInEasing)) +
                slideOutVertically(
                    animationSpec = tween(PANEL_ANIM_EXIT_MS, easing = FastOutSlowInEasing),
                    targetOffsetY = { it / 3 }
                ),
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .padding(start = 14.dp, end = 14.dp, bottom = animatedPopupBottomPadding)
                .onGloballyPositioned { coords ->
                    popupCardHeightPx = coords.size.height
                }
        ) {
            val displaySquare = selectedSquare ?: lastDisplayedSquare
            if (displaySquare != null) {
                SquareComparisonCard(
                    summary = displaySquare,
                    onClose = {
                        selectedSquareKey = null
                        if (activeFocusMode == MapFocusMode.NEAREST_STRONG) {
                            activeFocusMode = MapFocusMode.NONE
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun SleekFilterPill(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    useContainerHighlight: Boolean = false,
    onClick: () -> Unit
) {
    val bgColor by animateColorAsState(
        targetValue = when {
            selected && useContainerHighlight -> MaterialTheme.colorScheme.primaryContainer
            selected -> MaterialTheme.colorScheme.primary
            else -> MaterialTheme.colorScheme.surface.copy(alpha = 0.95f)
        },
        animationSpec = tween(200),
        label = "chipBg"
    )
    val textColor by animateColorAsState(
        targetValue = when {
            selected && useContainerHighlight -> MaterialTheme.colorScheme.onPrimaryContainer
            selected -> MaterialTheme.colorScheme.onPrimary
            else -> MaterialTheme.colorScheme.onSurface
        },
        animationSpec = tween(200),
        label = "chipText"
    )

    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(22.dp),
        color = bgColor,
        contentColor = textColor,
        border = if (selected) null else BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        shadowElevation = if (selected) 8.dp else 6.dp
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                color = textColor,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun SelectableMapIconTile(
    @DrawableRes iconRes: Int,
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val containerColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.surface.copy(alpha = 0.96f)
        },
        animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
        label = "tileContainer"
    )
    val contentColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.onPrimary
        } else {
            MaterialTheme.colorScheme.onSurface
        },
        animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
        label = "tileContent"
    )

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = containerColor,
        contentColor = contentColor,
        border = if (selected) null else BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        shadowElevation = if (selected) 10.dp else 8.dp,
        modifier = Modifier.width(74.dp)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = label,
                modifier = Modifier.size(20.dp),
                tint = contentColor
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontSize = 10.sp,
                lineHeight = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = contentColor,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun LegendDot(label: String, color: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun SquareComparisonCard(
    summary: GridSquareSummary,
    onClose: () -> Unit
) {
    var expandedRow by remember(summary.gridKey) { mutableStateOf<String?>(null) }
    val totalSquareReadings = summary.allReadingsInSquare.size
    val latestTime = summary.allReadingsInSquare.maxOfOrNull { it.timestamp } ?: 0L
    val relativeTime = if (latestTime > 0L) {
        DateUtils.getRelativeTimeSpanString(
            latestTime,
            System.currentTimeMillis(),
            DateUtils.MINUTE_IN_MILLIS
        ).toString()
    } else {
        "Just now"
    }

    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface
        ),
        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = summary.level.composeColor.copy(alpha = 0.16f)
                    ) {
                        Text(
                            text = summary.level.label,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = summary.level.composeColor
                        )
                    }
                    Column {
                        val countLabel = if (summary.filteredReadings.size == 1) "1 reading" else "${summary.filteredReadings.size} readings"
                        Text(
                            text = "${
                                String.format(Locale.US, "%.1f", summary.avgBars)
                            } avg bars · $countLabel",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Updated $relativeTime",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Surface(
                    onClick = onClose,
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(30.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            painter = painterResource(R.drawable.ic_close_x),
                            contentDescription = "Close",
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            HorizontalDivider()
            Spacer(modifier = Modifier.height(8.dp))

            listOf("Smart", "Globe", "DITO").forEach { cName ->
                val cList = summary.allReadingsInSquare.filter {
                    normalizeCarrierName(it.carrier).equals(cName, ignoreCase = true)
                }
                val isExpanded = expandedRow == cName
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (isExpanded) {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                            } else {
                                Color.Transparent
                            }
                        )
                        .clickable {
                            expandedRow = if (isExpanded) null else cName
                        }
                        .padding(horizontal = 4.dp, vertical = 3.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_cell_tower),
                                contentDescription = null,
                                modifier = Modifier.size(15.dp),
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = cName,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            if (cList.isNotEmpty()) {
                                val net = cList.maxByOrNull { it.timestamp }?.networkType ?: ""
                                if (net.isNotBlank()) {
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant
                                    ) {
                                        Text(
                                            text = net,
                                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }

                        if (cList.isEmpty()) {
                            Text(
                                text = "No data yet",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            val avgB = cList.map { it.level }.average()
                            val validDbms = cList.map { it.dbm }.filter { it < 0 }
                            val avgD = if (validDbms.isNotEmpty()) {
                                "${validDbms.average().toInt()} dBm"
                            } else {
                                "— dBm"
                            }
                            val carrierMostly2G =
                                cList.count { it.networkType.equals("2G", ignoreCase = true) } * 2 >= cList.size
                            val barColor = when {
                                carrierMostly2G || avgB < 1.5 -> SignalWeakRed
                                avgB >= 3.0 -> SignalStrongGreen
                                else -> SignalFairAmber
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "${String.format(Locale.US, "%.1f", avgB)} bars ($avgD)",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium
                                )
                                SignalStrengthBars(
                                    level = avgB.roundToInt(),
                                    activeColor = barColor
                                )
                            }
                        }
                    }

                    AnimatedVisibility(
                        visible = isExpanded,
                        enter = fadeIn(tween(150)) + expandVertically(tween(180)),
                        exit = fadeOut(tween(120)) + shrinkVertically(tween(150))
                    ) {
                        val pct = if (totalSquareReadings > 0) {
                            (cList.size * 100) / totalSquareReadings
                        } else {
                            0
                        }
                        val netBreakdown = listOf("5G", "4G", "3G", "2G")
                            .mapNotNull { gen ->
                                val cnt = cList.count { it.networkType.equals(gen, ignoreCase = true) }
                                if (cnt > 0) "$cnt $gen" else null
                            }
                            .joinToString(" · ")
                        val detailLine = if (cList.isEmpty()) {
                            "0 of $totalSquareReadings readings in this square"
                        } else {
                            val base = "${cList.size} of $totalSquareReadings readings ($pct%)"
                            if (netBreakdown.isNotEmpty()) "$base · $netBreakdown" else base
                        }
                        Text(
                            text = detailLine,
                            modifier = Modifier.padding(start = 21.dp, top = 3.dp, bottom = 2.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            val wifiReadings = summary.allReadingsInSquare.mapNotNull { it.wifiDbm }
            val isWifiExpanded = expandedRow == "Wi-Fi"
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        if (isWifiExpanded) {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                        } else {
                            Color.Transparent
                        }
                    )
                    .clickable {
                        expandedRow = if (isWifiExpanded) null else "Wi-Fi"
                    }
                    .padding(horizontal = 4.dp, vertical = 3.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            painter = painterResource(
                                if (wifiReadings.isNotEmpty()) R.drawable.ic_wifi_on else R.drawable.ic_wifi_off
                            ),
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "Wi-Fi",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Text(
                        text = if (wifiReadings.isNotEmpty()) {
                            "Avg ${wifiReadings.average().toInt()} dBm (${wifiReadings.size} samples)"
                        } else {
                            "No Wi-Fi readings"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                AnimatedVisibility(
                    visible = isWifiExpanded,
                    enter = fadeIn(tween(150)) + expandVertically(tween(180)),
                    exit = fadeOut(tween(120)) + shrinkVertically(tween(150))
                ) {
                    val wifiPct = if (totalSquareReadings > 0) {
                        (wifiReadings.size * 100) / totalSquareReadings
                    } else {
                        0
                    }
                    Text(
                        text = "${wifiReadings.size} of $totalSquareReadings readings had connected Wi-Fi ($wifiPct%)",
                        modifier = Modifier.padding(start = 21.dp, top = 3.dp, bottom = 2.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
