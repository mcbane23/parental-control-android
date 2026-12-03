package com.mcbane23.parentalcontrol.ui

import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView

/** How close a map starts when it shows a single position. */
const val SINGLE_POINT_ZOOM = 17.0

/**
 * The OpenStreetMap view every map in the app uses: one finger moves it, two fingers zoom,
 * and there are no plus and minus buttons.
 */
@SuppressLint("ViewConstructor")
class AppMapView(context: Context) : MapView(context) {
    init {
        // OpenStreetMap asks every app to identify itself when loading map tiles.
        Configuration.getInstance().userAgentValue = context.packageName
        setTileSource(TileSourceFactory.MAPNIK)
        setMultiTouchControls(true)
        zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        // A map inside a scrolling screen: without this the screen scrolls instead of the map moving.
        if (event.actionMasked == MotionEvent.ACTION_DOWN) parent?.requestDisallowInterceptTouchEvent(true)
        return super.dispatchTouchEvent(event)
    }
}
