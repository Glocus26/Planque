package io.github.glocus26.planque.ui.map

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.Rect
import android.util.AttributeSet
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.createBitmap
import android.view.MotionEvent
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.PropertyValue
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import org.maplibre.geojson.Polygon
import io.github.glocus26.planque.R
import io.github.glocus26.planque.domain.GeoBounds
import io.github.glocus26.planque.domain.GeoPoint
import io.github.glocus26.planque.domain.Role
import io.github.glocus26.planque.domain.Zone
import io.github.glocus26.planque.domain.turnBetween
import io.github.glocus26.planque.glass.GlassSource
import io.github.glocus26.planque.ui.common.HexagonDrawable
import kotlin.math.hypot

/**
 * La carte et la zone de jeu. Appeler [MapEngine.start] avant de créer la vue, puis [attachTo].
 * Elle sert de fond au verre posé au-dessus : d'où le rendu en texture, que le verre peut relire.
 */
class GameMapView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : GlassSource(context, attrs) {

    private val mapView = MapView(
        context,
        MapLibreMapOptions.createFromAttributes(context)
            .textureMode(true)
            .foregroundLoadColor(context.getColor(R.color.map_ground))
            .maxZoomPreference(MAX_ZOOM)
            .tiltGesturesEnabled(false)
            .compassEnabled(false)
            .logoEnabled(false)
            // Les crédits sont affichés par l'écran, lisibles sans appui.
            .attributionEnabled(false),
    )
    private var map: MapLibreMap? = null
    private var style: Style? = null
    private var shape = Shape(emptyList(), emptyList())
    private var signatures = emptyList<Area>()
    private var markers = emptyList<Marker>()
    private var items = emptyList<Spot>()
    private var trails = emptyList<Trail>()
    private var pendingCamera: ((MapLibreMap) -> Unit)? = null
    private var draggedHandle: Int? = null
    /** Chemin du doigt en train de dessiner. */
    private var trace = emptyList<GeoPoint>()
    private var lastTraced = PointF()
    private var facing: Float? = null

    var onTap: ((GeoPoint) -> Unit)? = null

    /** Sans écouteur, les poignées ne se déplacent pas. */
    var onHandleMoved: ((index: Int, point: GeoPoint) -> Unit)? = null

    /** Avec un écouteur, un doigt dessine et deux déplacent la carte. */
    var onTraced: ((List<GeoPoint>) -> Unit)? = null

    /** Direction affichée en haut de l'écran, en degrés depuis le nord. */
    var onBearing: ((Float) -> Unit)? = null

    init {
        addView(mapView)
        @SuppressLint("ClickableViewAccessibility") // Le glisser n'a pas d'équivalent en un clic.
        mapView.setOnTouchListener { _, event -> if (onTraced != null) draw(event) else dragHandle(event) }
    }

    fun attachTo(owner: LifecycleOwner) {
        mapView.onCreate(null)
        owner.lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) = mapView.onStart()
            override fun onResume(owner: LifecycleOwner) = mapView.onResume()
            override fun onPause(owner: LifecycleOwner) = mapView.onPause()
            override fun onStop(owner: LifecycleOwner) = mapView.onStop()
            override fun onDestroy(owner: LifecycleOwner) {
                map = null
                style = null
                mapView.onDestroy()
            }
        })
        mapView.getMapAsync { ready ->
            map = ready
            ready.addOnMapClickListener { point ->
                onTap?.invoke(GeoPoint(point.latitude, point.longitude))
                true
            }
            ready.addOnCameraMoveListener { onBearing?.invoke(bearingOf(ready)) }
            ready.addOnCameraIdleListener {
                // Comme sur les autres cartes, presque au nord veut dire au nord.
                if (turnBetween(bearingOf(ready), 0f) in 0.1f..NORTH_SNAP) faceNorth()
            }
            ready.setStyle(Style.Builder().fromUri(STYLE)) {
                addShapeLayers(it)
                style = it
                draw()
                drawSignatures()
                drawMarkers()
                turnArrow()
                drawItems()
                drawTrails()
            }
            pendingCamera?.invoke(ready)
            pendingCamera = null
        }
    }

    /** [outline] : contour de la zone, vide s'il n'y en a pas. [handles] : points que l'on peut glisser. */
    fun show(outline: List<GeoPoint>, handles: List<GeoPoint> = emptyList()) {
        val next = Shape(outline, handles)
        if (next == shape) return
        shape = next
        draw()
    }

    /** [role] : le camp du joueur qui s'y trouve, null pour un lieu. */
    data class Area(val zone: Zone, val label: String, val role: Role?)

    /** Un lieu à rejoindre, reconnaissable à son icône et à la forme de son insigne. */
    data class Spot(val point: GeoPoint, val label: String, @param:DrawableRes val icon: Int, val look: Look)

    enum class Look { ITEM, MISSION, EXIT }

    /** [own] : une flèche plutôt qu'un point, dès que [showFacing] en donne la direction. */
    data class Marker(
        val point: GeoPoint,
        val label: String,
        val role: Role,
        val own: Boolean,
        /** Avatar ou initiales, montrés dans un hexagone à la place du point. */
        val face: String? = null,
    )

    /** Le chemin parcouru par un joueur. */
    data class Trail(val points: List<GeoPoint>, val role: Role)

    fun showTrails(next: List<Trail>) {
        if (next == trails) return
        trails = next
        drawTrails()
    }

    fun showSignatures(areas: List<Area>) {
        if (areas == signatures) return
        signatures = areas
        drawSignatures()
    }

    fun showMarkers(next: List<Marker>) {
        if (next == markers) return
        markers = next
        drawMarkers()
    }

    /** Vers où regarde le joueur, en degrés depuis le nord. */
    fun showFacing(degrees: Float) {
        val first = facing == null
        facing = degrees
        if (first) drawMarkers()
        turnArrow()
    }

    fun showItems(next: List<Spot>) {
        if (next == items) return
        items = next
        drawItems()
    }

    fun moveTo(point: GeoPoint) = withMap { map ->
        val zoom = maxOf(map.cameraPosition.zoom, CLOSE_ZOOM)
        map.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(point.latitude, point.longitude), zoom))
    }

    fun faceNorth() = withMap { it.animateCamera(CameraUpdateFactory.bearingTo(0.0)) }

    /** Endroit affiché, à garder pour recréer la vue à l'identique. */
    data class Viewpoint(val center: GeoPoint, val zoom: Double, val bearing: Double)

    /** null tant que la carte n'est pas prête. */
    val viewpoint: Viewpoint?
        get() {
            val camera = map?.cameraPosition ?: return null
            val center = camera.target ?: return null
            return Viewpoint(GeoPoint(center.latitude, center.longitude), camera.zoom, camera.bearing)
        }

    fun restore(viewpoint: Viewpoint) = withMap { map ->
        val camera = CameraPosition.Builder()
            .target(LatLng(viewpoint.center.latitude, viewpoint.center.longitude))
            .zoom(viewpoint.zoom)
            .bearing(viewpoint.bearing)
            .build()
        map.moveCamera(CameraUpdateFactory.newCameraPosition(camera))
        onBearing?.invoke(viewpoint.bearing.toFloat())
    }

    private fun bearingOf(map: MapLibreMap): Float = map.cameraPosition.bearing.toFloat()

    /** Cadre [bounds] dans la partie visible : [covered] est ce que l'écran recouvre de chaque côté. */
    fun frame(bounds: GeoBounds, covered: Rect, animate: Boolean) = withMap { map ->
        val margin = (FRAME_MARGIN_DP * resources.displayMetrics.density).toInt()
        val target = LatLngBounds.from(bounds.north, bounds.east, bounds.south, bounds.west)
        val update = CameraUpdateFactory.newLatLngBounds(
            target,
            covered.left + margin,
            covered.top + margin,
            covered.right + margin,
            covered.bottom + margin,
        )
        if (animate) map.animateCamera(update) else map.moveCamera(update)
    }

    private fun withMap(action: (MapLibreMap) -> Unit) {
        val ready = map
        if (ready != null && width > 0) action(ready) else pendingCamera = action
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        post {
            map?.let { pendingCamera?.invoke(it) ?: return@post }
            if (map != null) pendingCamera = null
        }
    }

    private fun draw(event: MotionEvent): Boolean {
        val projection = map?.projection ?: return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                trace = listOf(projection.fromScreenLocation(PointF(event.x, event.y)).toDomain())
                lastTraced = PointF(event.x, event.y)
            }
            MotionEvent.ACTION_MOVE -> {
                if (trace.isEmpty()) return false
                val step = TRACE_STEP_DP * resources.displayMetrics.density
                val path = (0 until event.historySize).map { PointF(event.getHistoricalX(it), event.getHistoricalY(it)) } +
                    PointF(event.x, event.y)
                for (point in path) {
                    if (hypot(point.x - lastTraced.x, point.y - lastTraced.y) < step) continue
                    trace = trace + projection.fromScreenLocation(point).toDomain()
                    lastTraced = point
                }
                draw()
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (trace.isEmpty()) return false
                trace = emptyList()
                draw()
                // La carte n'a pas vu le premier doigt se poser.
                val down = MotionEvent.obtain(event.downTime, event.eventTime, MotionEvent.ACTION_DOWN, event.x, event.y, 0)
                mapView.onTouchEvent(down)
                down.recycle()
                return false
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (trace.isEmpty()) return false
                val finished = trace
                trace = emptyList()
                if (event.actionMasked == MotionEvent.ACTION_UP) onTraced?.invoke(finished)
                draw()
            }
            else -> return trace.isNotEmpty()
        }
        return true
    }

    private fun LatLng.toDomain() = GeoPoint(latitude, longitude)

    private fun dragHandle(event: MotionEvent): Boolean {
        val listener = onHandleMoved ?: return false
        val projection = map?.projection ?: return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val reach = HANDLE_REACH_DP * resources.displayMetrics.density
                val (index, distance) = shape.handles.mapIndexed { index, handle ->
                    val position = projection.toScreenLocation(LatLng(handle.latitude, handle.longitude))
                    index to hypot(position.x - event.x, position.y - event.y)
                }.minByOrNull { it.second } ?: return false
                draggedHandle = index.takeIf { distance <= reach }
            }
            MotionEvent.ACTION_MOVE -> draggedHandle?.let { index ->
                val point = projection.fromScreenLocation(PointF(event.x, event.y))
                listener(index, GeoPoint(point.latitude, point.longitude))
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val dragging = draggedHandle != null
                draggedHandle = null
                return dragging
            }
        }
        return draggedHandle != null
    }

    private fun addShapeLayers(style: Style) {
        val orange = context.getColor(R.color.hunter)
        style.addSource(GeoJsonSource(ZONE))
        style.addSource(GeoJsonSource(HANDLES))
        style.addLayer(
            FillLayer("zone-fill", ZONE).withProperties(
                PropertyFactory.fillColor(orange),
                PropertyFactory.fillOpacity(0.10f),
            ),
        )
        style.addLayer(
            LineLayer("zone-line", ZONE).withProperties(
                PropertyFactory.lineColor(orange),
                PropertyFactory.lineWidth(2.5f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
                PropertyFactory.lineDasharray(arrayOf(2f, 3f)),
            ),
        )
        addGameLayers(style)
        style.addLayer(
            CircleLayer("handles", HANDLES).withProperties(
                PropertyFactory.circleColor(orange),
                PropertyFactory.circleRadius(9f),
                PropertyFactory.circleStrokeColor(context.getColor(R.color.text_primary)),
                PropertyFactory.circleStrokeWidth(2.5f),
            ),
        )
    }

    private fun draw() {
        val style = style ?: return
        val drawing = trace.isNotEmpty()
        val outline = trace.ifEmpty { shape.outline }.map { it.toGeoJson() }
        val geometry = when {
            outline.size < 2 -> null
            drawing || outline.size == 2 -> LineString.fromLngLats(outline)
            else -> Polygon.fromLngLats(listOf(outline + outline.first()))
        }
        val zone = if (geometry == null) emptyList() else listOf(Feature.fromGeometry(geometry))
        val handles = shape.handles.map { Feature.fromGeometry(it.toGeoJson()) }
        style.getSourceAs<GeoJsonSource>(ZONE)?.setGeoJson(FeatureCollection.fromFeatures(zone))
        style.getSourceAs<GeoJsonSource>(HANDLES)?.setGeoJson(FeatureCollection.fromFeatures(handles))
    }

    private fun addGameLayers(style: Style) {
        val violet = context.getColor(R.color.item)
        val areaColor = Expression.toColor(Expression.get(COLOR))
        val white = context.getColor(R.color.text_primary)
        style.addSource(GeoJsonSource(SIGNATURES))
        style.addSource(GeoJsonSource(MARKERS))
        style.addSource(GeoJsonSource(ITEMS))
        style.addSource(GeoJsonSource(TRAILS))
        style.addLayer(
            LineLayer("trails", TRAILS).withProperties(
                PropertyFactory.lineColor(areaColor),
                PropertyFactory.lineWidth(3f),
                PropertyFactory.lineOpacity(0.75f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
            ),
        )
        style.addLayer(
            FillLayer("signature-fill", SIGNATURES).withProperties(
                PropertyFactory.fillColor(areaColor),
                PropertyFactory.fillOpacity(0.18f),
            ),
        )
        style.addLayer(
            LineLayer("signature-line", SIGNATURES).withProperties(
                PropertyFactory.lineColor(areaColor),
                PropertyFactory.lineWidth(2f),
            ),
        )
        style.addLayer(
            SymbolLayer("signature-name", SIGNATURES).withProperties(*name(), PropertyFactory.textColor(areaColor)),
        )
        // De loin, la zone entière tient à l'écran : des insignes plus petits la laissent lisible.
        val badgeSize = Expression.interpolate(
            Expression.linear(),
            Expression.zoom(),
            Expression.stop(13, 0.62f),
            Expression.stop(16, 1f),
        )
        style.addLayer(
            SymbolLayer("items", ITEMS).withProperties(
                *name(),
                PropertyFactory.iconImage(Expression.get(IMAGE)),
                PropertyFactory.iconSize(badgeSize),
                PropertyFactory.iconAllowOverlap(true),
                PropertyFactory.textColor(violet),
                PropertyFactory.textSize(12f),
                PropertyFactory.textAnchor(Property.TEXT_ANCHOR_TOP),
                PropertyFactory.textOffset(arrayOf(0f, 1.3f)),
                // L'icône suffit : un nom qui en gênerait un autre s'efface.
                PropertyFactory.textAllowOverlap(false),
                PropertyFactory.textIgnorePlacement(false),
                PropertyFactory.textOptional(true),
            ),
        )
        style.addLayer(
            CircleLayer("markers", MARKERS).withProperties(
                PropertyFactory.circleColor(Expression.toColor(Expression.get(COLOR))),
                PropertyFactory.circleRadius(
                    Expression.switchCase(Expression.get(OWN), Expression.literal(9f), Expression.literal(6f)),
                ),
                PropertyFactory.circleStrokeColor(white),
                PropertyFactory.circleStrokeWidth(
                    Expression.switchCase(Expression.get(OWN), Expression.literal(3f), Expression.literal(1.5f)),
                ),
            ).withFilter(Expression.not(Expression.any(Expression.has(ARROW), Expression.has(IMAGE)))),
        )
        Role.entries.forEach { style.addImage(it.name, arrow(it)) }
        style.addLayer(
            SymbolLayer(ARROW, MARKERS).withProperties(
                PropertyFactory.iconImage(Expression.get(ARROW)),
                PropertyFactory.iconAllowOverlap(true),
                PropertyFactory.iconIgnorePlacement(true),
                // Elle suit la carte quand on la tourne.
                PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP),
            ).withFilter(Expression.has(ARROW)),
        )
        style.addLayer(
            SymbolLayer("faces", MARKERS).withProperties(
                PropertyFactory.iconImage(Expression.get(IMAGE)),
                PropertyFactory.iconSize(badgeSize),
                PropertyFactory.iconAllowOverlap(true),
                // Les noms des objets s'effacent devant un joueur.
                PropertyFactory.iconIgnorePlacement(false),
            ).withFilter(Expression.has(IMAGE)),
        )
        style.addLayer(
            SymbolLayer("marker-name", MARKERS).withProperties(
                *name(),
                PropertyFactory.textColor(white),
                PropertyFactory.textIgnorePlacement(false),
                PropertyFactory.textAnchor(Property.TEXT_ANCHOR_TOP),
                PropertyFactory.textOffset(
                    Expression.switchCase(
                        Expression.has(IMAGE), Expression.literal(arrayOf(0f, 1.4f)),
                        Expression.literal(arrayOf(0f, 0.8f)),
                    ),
                ),
            ),
        )
    }

    /** Donne à la carte l'image [id], dessinée une seule fois, et rend son nom. */
    private fun Style.image(id: String, widthDp: Int, heightDp: Int, paint: (Canvas, Float) -> Unit): String {
        if (getImage(id) != null) return id
        val density = resources.displayMetrics.density
        val bitmap = createBitmap((widthDp * density).toInt(), (heightDp * density).toInt())
        bitmap.density = resources.displayMetrics.densityDpi
        paint(Canvas(bitmap), density)
        addImage(id, bitmap)
        return id
    }

    /** Un objet est un disque plein, une mission un hexagone, une sortie un disque cerclé. */
    private fun badgeOf(style: Style, spot: Spot): String =
        style.image("spot-${spot.look}-${spot.icon}", BADGE_DP, BADGE_DP, fun(canvas: Canvas, density: Float) {
            val violet = context.getColor(R.color.item)
            val ground = context.getColor(R.color.map_ground)
            val size = canvas.width
            val solid = spot.look == Look.ITEM
            if (spot.look == Look.MISSION) {
                HexagonDrawable(context, ground, violet, borderDp = 2.5f).apply { setBounds(0, 0, size, size) }.draw(canvas)
            } else {
                val paint = Paint(Paint.ANTI_ALIAS_FLAG)
                val edge = 2.5f * density
                paint.color = if (solid) ground else violet
                canvas.drawCircle(size / 2f, size / 2f, size / 2f, paint)
                paint.color = if (solid) violet else ground
                canvas.drawCircle(size / 2f, size / 2f, size / 2f - edge, paint)
            }
            val icon = ContextCompat.getDrawable(context, spot.icon)?.mutate() ?: return
            val inset = (size - ICON_DP * density).toInt() / 2
            icon.setTint(if (solid) context.getColor(R.color.night) else violet)
            icon.setBounds(inset, inset, size - inset, size - inset)
            icon.draw(canvas)
        })

    /** Le même hexagone qu'au salon. */
    private fun faceOf(style: Style, face: String, role: Role): String =
        style.image("face-$role-$face", FACE_WIDTH_DP, FACE_HEIGHT_DP) { canvas, density ->
            val color = context.getColor(colorOf(role))
            HexagonDrawable(context, context.getColor(R.color.surface), color, borderDp = 2.5f)
                .apply { setBounds(0, 0, canvas.width, canvas.height) }
                .draw(canvas)
            val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = color
                textAlign = Paint.Align.CENTER
                textSize = FACE_TEXT_DP * density
                typeface = ResourcesCompat.getFont(context, R.font.space_grotesk)
                isFakeBoldText = true
            }
            canvas.drawText(face, canvas.width / 2f, canvas.height / 2f - (text.ascent() + text.descent()) / 2, text)
        }

    /** Pointe vers le haut, son milieu sur la position du joueur. */
    private fun arrow(role: Role): Bitmap {
        val metrics = resources.displayMetrics
        val size = (ARROW_DP * metrics.density).toInt()
        val bitmap = Bitmap.createBitmap(metrics, size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.scale(size / ARROW_DP, size / ARROW_DP)
        val path = Path().apply {
            moveTo(18f, 5f)
            lineTo(28f, 29f)
            lineTo(18f, 24f)
            lineTo(8f, 29f)
            close()
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 5f
            strokeJoin = Paint.Join.ROUND
            color = context.getColor(R.color.text_primary)
        }
        canvas.drawPath(path, paint)
        paint.style = Paint.Style.FILL
        paint.color = context.getColor(colorOf(role))
        canvas.drawPath(path, paint)
        return bitmap
    }

    private fun turnArrow() {
        val degrees = facing ?: return
        style?.getLayerAs<SymbolLayer>(ARROW)?.setProperties(PropertyFactory.iconRotate(degrees))
    }

    /** Un nom de joueur passe avant ceux des rues. */
    private fun name() = arrayOf<PropertyValue<*>>(
        PropertyFactory.textField(Expression.get(LABEL)),
        PropertyFactory.textFont(arrayOf("NotoSansBold")),
        PropertyFactory.textSize(13f),
        PropertyFactory.textHaloColor(context.getColor(R.color.map_ground)),
        PropertyFactory.textHaloWidth(1.5f),
        PropertyFactory.textAllowOverlap(true),
        PropertyFactory.textIgnorePlacement(true),
    )

    private fun drawSignatures() {
        val features = signatures.map { area ->
            val outline = area.zone.outline.map { it.toGeoJson() }
            Feature.fromGeometry(Polygon.fromLngLats(listOf(outline + outline.first()))).apply {
                addStringProperty(LABEL, area.label)
                addStringProperty(COLOR, area.role?.let(::hexColor) ?: hexColor(R.color.item))
            }
        }
        style?.getSourceAs<GeoJsonSource>(SIGNATURES)?.setGeoJson(FeatureCollection.fromFeatures(features))
    }

    private fun drawMarkers() {
        val style = style ?: return
        val features = markers.map { marker ->
            Feature.fromGeometry(marker.point.toGeoJson()).apply {
                addStringProperty(LABEL, marker.label)
                addStringProperty(COLOR, hexColor(marker.role))
                addBooleanProperty(OWN, marker.own)
                if (marker.own && facing != null) addStringProperty(ARROW, marker.role.name)
                marker.face?.let { addStringProperty(IMAGE, faceOf(style, it, marker.role)) }
            }
        }
        style.getSourceAs<GeoJsonSource>(MARKERS)?.setGeoJson(FeatureCollection.fromFeatures(features))
    }

    private fun drawItems() {
        val style = style ?: return
        val features = items.map { item ->
            Feature.fromGeometry(item.point.toGeoJson()).apply {
                addStringProperty(LABEL, item.label)
                addStringProperty(IMAGE, badgeOf(style, item))
            }
        }
        style.getSourceAs<GeoJsonSource>(ITEMS)?.setGeoJson(FeatureCollection.fromFeatures(features))
    }

    private fun drawTrails() {
        val features = trails.filter { it.points.size > 1 }.map { trail ->
            Feature.fromGeometry(LineString.fromLngLats(trail.points.map { it.toGeoJson() })).apply {
                addStringProperty(COLOR, hexColor(trail.role))
            }
        }
        style?.getSourceAs<GeoJsonSource>(TRAILS)?.setGeoJson(FeatureCollection.fromFeatures(features))
    }

    private fun hexColor(role: Role): String = hexColor(colorOf(role))

    @ColorRes
    private fun colorOf(role: Role): Int = if (role == Role.HUNTER) R.color.hunter else R.color.fugitive

    private fun hexColor(@ColorRes color: Int): String = "#%06X".format(context.getColor(color) and 0xFFFFFF)

    private fun GeoPoint.toGeoJson(): Point = Point.fromLngLat(longitude, latitude)

    private data class Shape(val outline: List<GeoPoint>, val handles: List<GeoPoint>)

    private companion object {
        const val STYLE = "asset://map/style.json"
        const val ZONE = "zone"
        const val HANDLES = "handles"
        const val SIGNATURES = "signatures"
        const val MARKERS = "markers"
        const val ITEMS = "items"
        const val TRAILS = "trails"
        const val IMAGE = "image"
        const val LABEL = "label"
        const val COLOR = "color"
        const val OWN = "own"
        const val ARROW = "arrow"
        const val ARROW_DP = 36f
        const val BADGE_DP = 34
        const val ICON_DP = 19
        const val FACE_WIDTH_DP = 36
        const val FACE_HEIGHT_DP = 40
        const val FACE_TEXT_DP = 14
        const val NORTH_SNAP = 8f
        const val CLOSE_ZOOM = 15.5
        const val MAX_ZOOM = 18.0
        const val FRAME_MARGIN_DP = 28
        const val HANDLE_REACH_DP = 26
        const val TRACE_STEP_DP = 4
    }
}
