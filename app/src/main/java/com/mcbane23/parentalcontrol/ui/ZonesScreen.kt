package com.mcbane23.parentalcontrol.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.mcbane23.parentalcontrol.child.LocationPermissions
import com.mcbane23.parentalcontrol.data.ChildLocation
import com.mcbane23.parentalcontrol.data.Member
import com.mcbane23.parentalcontrol.data.Zone
import com.mcbane23.parentalcontrol.data.Zones
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polygon
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlin.math.roundToInt

/** The zone being added or changed. It has no position until the map is tapped. */
private data class ZoneDraft(
    val id: String,
    val name: String,
    val latitude: Double?,
    val longitude: Double?,
    val radiusMeters: Int,
    val shared: Boolean = false,
) {
    fun toZone(): Zone? {
        val lat = latitude ?: return null
        val lng = longitude ?: return null
        return Zone(id, Zones.cleanName(name), lat, lng, radiusMeters, shared)
    }
}

private fun Zone.toDraft() = ZoneDraft(id, name, latitude, longitude, radiusMeters, shared)

/** The line under a zone's name in the lists. */
fun zoneDetail(zone: Zone): String =
    if (zone.shared) "All children · ${zone.radiusMeters} m around the centre" else "${zone.radiusMeters} m around the centre"

/**
 * The zones of one child phone on a map. A parent with full control adds, moves, resizes
 * and removes them here; the child phone then reports when it enters or leaves one.
 */
@Composable
fun ZonesScreen(
    child: Member,
    canManage: Boolean,
    zones: List<Zone>,
    location: ChildLocation?,
    busy: Boolean,
    /** The other children of the family; a zone can be shared with them when there are any. */
    otherChildren: List<String> = emptyList(),
    /** Off in the demo, whose made-up family lives far from wherever this phone is. */
    useMyPosition: Boolean,
    /**
     * Where the screen opens: on the zone with this id, on a new zone when it is empty, or
     * on the list of all zones when it is null. Opened on one zone, it closes with that zone.
     */
    start: String? = null,
    onSave: (Zone) -> Unit,
    onDelete: (String) -> Unit,
    onBack: () -> Unit,
) {
    val direct = start != null
    var draft by remember {
        mutableStateOf<ZoneDraft?>(
            when {
                start == null -> null
                start.isEmpty() -> ZoneDraft("", "", location?.latitude, location?.longitude, Zones.DEFAULT_RADIUS)
                else -> zones.firstOrNull { it.id == start }?.toDraft()
            },
        )
    }
    // Changing this number makes the map show everything again.
    var fit by remember { mutableIntStateOf(0) }
    val editing = draft

    // Where this (the parent's) phone is: a new zone and an empty map start there.
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var myPlace by remember { mutableStateOf<GeoPoint?>(null) }
    // Set while the zone being drawn waits to be put where this phone is.
    // A new zone opened directly starts where this phone is, as soon as that is known.
    var placeAtMine by remember { mutableStateOf(start?.isEmpty() == true && useMyPosition) }
    val locate = { scope.launch { ownPosition(context)?.let { myPlace = it } } }
    val askPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { granted ->
        if (granted.values.any { it }) {
            locate()
        } else {
            placeAtMine = false
        }
    }
    val locateOrAsk = {
        if (LocationPermissions.hasForeground(context)) {
            locate()
        } else {
            askPermission.launch(
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
            )
        }
    }
    LaunchedEffect(Unit) {
        if (useMyPosition && canManage) locateOrAsk()
    }
    LaunchedEffect(myPlace, placeAtMine) {
        val place = myPlace
        val current = draft
        if (placeAtMine && place != null && current != null) {
            draft = current.copy(latitude = place.latitude, longitude = place.longitude)
            placeAtMine = false
            fit++
        }
    }

    BackHandler {
        if (draft != null && !direct) {
            draft = null
            placeAtMine = false
            fit++
        } else {
            onBack()
        }
    }

    if (editing == null) {
        Column(Modifier.fillMaxSize()) {
            AppHeader(title = "Zones", subtitle = child.name, onBack = onBack)
            ZoneMap(
                zones = zones,
                highlightId = null,
                location = location,
                childName = child.name,
                // With nothing to show yet, the map moves once this phone's position is known.
                fitKey = Triple(fit, zones.map { it.shapeKey }, myPlace != null && zones.isEmpty() && location == null),
                fallback = myPlace,
                modifier = Modifier.fillMaxWidth().weight(1f),
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (zones.isEmpty()) {
                    Text(
                        if (canManage) {
                            "Add a zone such as home or school. You are notified when ${child.name} arrives there or leaves."
                        } else {
                            "No zones yet. A parent with full control can add them."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                zones.forEach { zone ->
                    AppCard(
                        onClick = if (canManage) {
                            {
                                draft = zone.toDraft()
                                placeAtMine = false
                                fit++
                            }
                        } else {
                            null
                        },
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            IconBubble(Icons.Filled.Place, size = 36.dp)
                            Column(Modifier.weight(1f)) {
                                Text(zone.name, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    zoneDetail(zone),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (canManage) {
                                Icon(
                                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
                if (canManage) {
                    if (zones.size < Zones.MAX_ZONES) {
                        Button(
                            onClick = {
                                // Start where this phone is, or else where the child is now.
                                val mine = myPlace
                                draft = ZoneDraft(
                                    id = "",
                                    name = "",
                                    latitude = mine?.latitude ?: location?.latitude,
                                    longitude = mine?.longitude ?: location?.longitude,
                                    radiusMeters = Zones.DEFAULT_RADIUS,
                                )
                                // Still waiting for this phone's position: use it when it arrives.
                                placeAtMine = useMyPosition && mine == null && location == null
                                fit++
                            },
                            enabled = !busy,
                            shape = PillShape,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Add zone")
                        }
                    } else {
                        Text(
                            "A phone can have up to ${Zones.MAX_ZONES} zones.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    } else {
        val close: () -> Unit = {
            if (direct) {
                onBack()
            } else {
                draft = null
                placeAtMine = false
                fit++
            }
        }
        val drawn = editing.toZone()
        var confirmDelete by remember { mutableStateOf(false) }
        if (confirmDelete) {
            val saved = zones.firstOrNull { it.id == editing.id }
            val forAll = saved?.shared == true
            ConfirmDialog(
                title = "Delete the zone ${saved?.name ?: editing.name}?",
                text = if (forAll) {
                    "It is removed from every child's phone, and you are no longer told when they arrive there or leave."
                } else {
                    "You are no longer told when ${child.name} arrives there or leaves."
                },
                confirm = if (forAll) "Delete for all" else "Delete zone",
                onConfirm = {
                    confirmDelete = false
                    onDelete(editing.id)
                    close()
                },
                onDismiss = { confirmDelete = false },
            )
        }
        Column(Modifier.fillMaxSize()) {
            AppHeader(title = if (editing.id.isEmpty()) "New zone" else "Edit zone", subtitle = child.name, onBack = close)
            // The name sits above the map so that the keyboard never covers it.
            Column(
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                OutlinedTextField(
                    value = editing.name,
                    onValueChange = { draft = editing.copy(name = it.take(Zones.MAX_NAME_LENGTH)) },
                    label = { Text("Name, for example Home or School") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    "Radius: ${editing.radiusMeters} m",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 8.dp),
                )
                Slider(
                    value = editing.radiusMeters.toFloat(),
                    onValueChange = { value ->
                        val stepped = (value / Zones.RADIUS_STEP).roundToInt() * Zones.RADIUS_STEP
                        draft = editing.copy(radiusMeters = stepped.coerceIn(Zones.MIN_RADIUS, Zones.MAX_RADIUS))
                    },
                    onValueChangeFinished = { fit++ },
                    valueRange = Zones.MIN_RADIUS.toFloat()..Zones.MAX_RADIUS.toFloat(),
                    steps = (Zones.MAX_RADIUS - Zones.MIN_RADIUS) / Zones.RADIUS_STEP - 1,
                )
                // A shared zone shown on a phone with no other children can still be unshared.
                if (otherChildren.isNotEmpty() || editing.shared) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("For all children", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                if (editing.shared) {
                                    "Also on ${otherChildren.joinToString(", ").ifEmpty { "every child phone" }}. Changes here apply to all of them."
                                } else {
                                    "Use this zone for ${otherChildren.joinToString(", ")} too, instead of drawing it again."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(checked = editing.shared, onCheckedChange = { draft = editing.copy(shared = it) })
                    }
                }
            }
            Box(Modifier.fillMaxWidth().weight(1f)) {
                ZoneMap(
                    zones = zones.filter { it.id != editing.id } + listOfNotNull(drawn),
                    highlightId = editing.id,
                    location = location,
                    childName = child.name,
                    // While editing, the map moves only when asked: a tap must not make it jump.
                    fitKey = fit,
                    fitOnlyId = editing.id.takeIf { drawn != null },
                    modifier = Modifier.fillMaxSize(),
                    fallback = myPlace,
                    onTap = { lat, lng ->
                        placeAtMine = false
                        draft = editing.copy(latitude = lat, longitude = lng)
                    },
                )
                if (useMyPosition) {
                    SmallFloatingActionButton(
                        onClick = {
                            placeAtMine = true
                            locateOrAsk()
                        },
                        modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp),
                    ) {
                        Icon(Icons.Filled.LocationOn, contentDescription = "Put the zone where I am")
                    }
                }
                Surface(
                    color = MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.85f),
                    contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                    shape = PillShape,
                    modifier = Modifier.align(Alignment.TopCenter).padding(8.dp),
                ) {
                    Text(
                        if (drawn == null) "Tap the map to place the zone" else "Tap the map to move the zone",
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (editing.id.isNotEmpty()) {
                    OutlinedButton(
                        onClick = { confirmDelete = true },
                        enabled = !busy,
                        shape = PillShape,
                    ) { Text(if (zones.firstOrNull { it.id == editing.id }?.shared == true) "Delete for all" else "Delete") }
                }
                Button(
                    onClick = {
                        drawn?.let(onSave)
                        close()
                    },
                    enabled = !busy && drawn != null && drawn.name.isNotEmpty(),
                    shape = PillShape,
                    modifier = Modifier.weight(1f),
                ) { Text("Save zone") }
            }
        }
    }
}

/**
 * An OpenStreetMap map with the zones as circles and the child's last position as a pin.
 *
 * @param highlightId the zone drawn in full colour; the others are faint. Null draws all in full.
 * @param fitKey when this changes the map moves to show everything, or only [fitOnlyId]
 * @param fallback where the map goes when there is nothing else to show
 * @param onTap called with the latitude and longitude of a tap
 */
@Composable
fun ZoneMap(
    zones: List<Zone>,
    highlightId: String?,
    location: ChildLocation?,
    childName: String,
    fitKey: Any,
    modifier: Modifier = Modifier,
    fitOnlyId: String? = null,
    fallback: GeoPoint? = null,
    onTap: ((Double, Double) -> Unit)? = null,
) {
    val strong = MaterialTheme.colorScheme.primary.toArgb()
    val faint = MaterialTheme.colorScheme.onSurfaceVariant.toArgb()
    AndroidView(
        // The map view draws past its own edges while it is moved; keep it off its neighbours.
        modifier = modifier.clipToBounds(),
        factory = { ctx -> AppMapView(ctx).apply { controller.setZoom(3.0) } },
        update = { map ->
            map.overlays.clear()
            val shown = ArrayList<GeoPoint>()
            for (zone in zones) {
                val color = if (highlightId == null || zone.id == highlightId) strong else faint
                val circle = Polygon.pointsAsCircle(GeoPoint(zone.latitude, zone.longitude), zone.radiusMeters.toDouble())
                map.overlays.add(
                    Polygon(map).apply {
                        points = circle
                        fillPaint.color = (color and 0x00FFFFFF) or 0x33000000
                        outlinePaint.color = color
                        outlinePaint.strokeWidth = 5f
                        title = zone.name
                    },
                )
                if (fitOnlyId == null || zone.id == fitOnlyId) shown += circle
            }
            if (location != null) {
                val point = GeoPoint(location.latitude, location.longitude)
                map.overlays.add(
                    Marker(map).apply {
                        position = point
                        title = childName
                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                    },
                )
                if (fitOnlyId == null) shown += point
            }
            if (onTap != null) {
                // Added last, so it sees a tap before the circles and the pin do.
                map.overlays.add(
                    MapEventsOverlay(
                        object : MapEventsReceiver {
                            override fun singleTapConfirmedHelper(p: GeoPoint): Boolean {
                                onTap(p.latitude, p.longitude)
                                return true
                            }

                            override fun longPressHelper(p: GeoPoint): Boolean = false
                        },
                    ),
                )
            }
            if (map.tag != fitKey) {
                map.tag = fitKey
                map.showAll(if (shown.isEmpty()) listOfNotNull(fallback) else shown)
            }
            map.invalidate()
        },
        onRelease = { it.onDetach() },
    )
}

/** Moves and zooms the map so that all [points] are visible, once the map knows its size. */
private fun MapView.showAll(points: List<GeoPoint>) {
    if (points.isEmpty()) return
    val move = {
        if (points.size == 1) {
            controller.setZoom(SINGLE_POINT_ZOOM)
            controller.setCenter(points[0])
        } else {
            zoomToBoundingBox(BoundingBox.fromGeoPoints(points), false, 64, 18.0, null)
        }
    }
    if (width > 0 && height > 0) move() else addOnFirstLayoutListener { _, _, _, _, _ -> move() }
}

/** Where this phone is right now, or null when Android cannot or may not tell. */
@SuppressLint("MissingPermission") // Checked first.
private suspend fun ownPosition(context: Context): GeoPoint? {
    if (!LocationPermissions.hasForeground(context)) return null
    val client = LocationServices.getFusedLocationProviderClient(context)
    val location = runCatching {
        client.getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, null).await()
    }.getOrNull() ?: runCatching { client.lastLocation.await() }.getOrNull()
    return location?.let { GeoPoint(it.latitude, it.longitude) }
}
