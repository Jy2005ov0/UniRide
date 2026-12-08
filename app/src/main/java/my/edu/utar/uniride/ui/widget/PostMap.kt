package my.edu.utar.uniride.ui.widget

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import my.edu.utar.uniride.R
import my.edu.utar.uniride.data.remote.RouteResult
import my.edu.utar.uniride.model.Place
import my.edu.utar.uniride.util.Theme
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline

/**
 * A map inside a scrolling page. One finger scrolls the page as usual; two fingers move and zoom the map.
 * Holding a pin keeps the finger on the map so the pin can be dragged ([PostMap] asks for that).
 */
class TouchMapView(ctx: Context, attrs: AttributeSet?) : MapView(ctx, attrs) {
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_POINTER_DOWN) parent?.requestDisallowInterceptTouchEvent(true)
        return super.dispatchTouchEvent(ev)
    }

    /** Keeps the finger on the map, while a pin is dragged. */
    fun holdFinger() = parent?.requestDisallowInterceptTouchEvent(true)
}

/**
 * The Post tab's map: a green pick-up pin, a dark drop-off pin and the road between them.
 * Press and hold a pin to drag it; [onMoved] then gets the new spot. Pinch or the +/- buttons zoom.
 */
class PostMap(private val map: MapView, private val onMoved: (pickup: Boolean, lat: Double, lon: Double) -> Unit) {
    private var start: Marker? = null
    private var end: Marker? = null
    private var line: Polyline? = null

    init {
        val ctx = map.context
        Configuration.getInstance().load(ctx, ctx.getSharedPreferences("osmdroid", Context.MODE_PRIVATE))
        Configuration.getInstance().userAgentValue = ctx.packageName
        map.setTileSource(TileSourceFactory.MAPNIK)
        map.setMultiTouchControls(true)
        map.zoomController.setVisibility(org.osmdroid.views.CustomZoomButtonsController.Visibility.NEVER)
        map.minZoomLevel = 6.0
        map.maxZoomLevel = 19.0
        map.controller.setZoom(14.0)
        map.clipToOutline = true
        if (Theme.isNight(ctx)) map.overlayManager.tilesOverlay.setColorFilter(
            android.graphics.ColorMatrixColorFilter(floatArrayOf(
                -0.85f, 0f, 0f, 0f, 230f,
                0f, -0.85f, 0f, 0f, 236f,
                0f, 0f, -0.85f, 0f, 232f,
                0f, 0f, 0f, 1f, 0f)))
    }

    fun zoomIn() { map.controller.zoomIn() }
    fun zoomOut() { map.controller.zoomOut() }
    fun resume() = map.onResume()
    fun pause() = map.onPause()

    private fun pin(old: Marker?, p: Place?, pickup: Boolean): Marker? {
        if (old != null) map.overlays.remove(old)
        if (p == null) return null
        val m = Marker(map)
        m.position = GeoPoint(p.lat, p.lon)
        m.title = p.name
        m.icon = map.context.getDrawable(if (pickup) R.drawable.ic_pin else R.drawable.ic_pin_end)
        m.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
        m.isDraggable = true
        m.setOnMarkerDragListener(object : Marker.OnMarkerDragListener {
            override fun onMarkerDragStart(marker: Marker) {
                (map as? TouchMapView)?.holdFinger()
                line?.let { map.overlays.remove(it) }
                map.invalidate()
            }
            override fun onMarkerDrag(marker: Marker) {}
            override fun onMarkerDragEnd(marker: Marker) =
                onMoved(pickup, marker.position.latitude, marker.position.longitude)
        })
        m.setOnMarkerClickListener { _, _ -> true }  // no info bubble: the names are in the boxes above
        map.overlays.add(m)
        return m
    }

    /** Shows the pins for the places found so far and frames them. */
    fun show(pickup: Place?, dropoff: Place?, frame: Boolean = true) {
        line?.let { map.overlays.remove(it) }
        line = null
        start = pin(start, pickup, true)
        end = pin(end, dropoff, false)
        if (frame) {
            val pts = listOfNotNull(pickup, dropoff).map { GeoPoint(it.lat, it.lon) }
            map.post {
                when (pts.size) {
                    1 -> { map.controller.setZoom(15.0); map.controller.setCenter(pts[0]) }
                    2 -> map.zoomToBoundingBox(BoundingBox.fromGeoPoints(pts).increaseByScale(1.4f), false, 60)
                }
            }
        }
        map.invalidate()
    }

    /** Draws the road under the pins. */
    fun road(res: RouteResult) {
        line?.let { map.overlays.remove(it) }
        val l = Polyline()
        l.setPoints(res.points.map { GeoPoint(it[0], it[1]) })
        l.outlinePaint.color = map.context.getColor(R.color.emerald)
        l.outlinePaint.strokeWidth = 10f
        map.overlays.add(0, l)
        line = l
        map.invalidate()
    }
}
