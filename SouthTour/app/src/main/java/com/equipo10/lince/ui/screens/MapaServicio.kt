package com.equipo10.lince.ui.screens

import android.annotation.SuppressLint
import android.graphics.Color
import android.view.MotionEvent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.equipo10.lince.R
import com.equipo10.lince.model.GeocercaInfo
import com.equipo10.lince.model.Ubicacion
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polygon

/**
 * MAPA en pantalla con la API de OpenStreetMap (osmdroid, sin API key):
 * marcador del punto de pickup, círculo con el radio de la geocerca y la ubicación del teléfono.
 */
@SuppressLint("ClickableViewAccessibility")
@Composable
fun MapaServicio(geocerca: GeocercaInfo, ubicacion: Ubicacion?) {
    val contexto = LocalContext.current
    val tuUbicacion = stringResource(R.string.op_tu_ubicacion)
    val mapa = remember {
        // osmdroid exige identificar la app ante los servidores de teselas de OpenStreetMap
        Configuration.getInstance().userAgentValue = contexto.packageName
        MapView(contexto).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            controller.setZoom(16.5)
            // Dentro de una pantalla con scroll: el mapa se queda con el gesto mientras se toca
            setOnTouchListener { v, evento ->
                v.parent?.requestDisallowInterceptTouchEvent(evento.action != MotionEvent.ACTION_UP)
                false
            }
        }
    }
    DisposableEffect(Unit) {
        mapa.onResume()
        onDispose { mapa.onPause(); mapa.onDetach() }
    }

    Column {
        Text(stringResource(R.string.op_mapa), style = MaterialTheme.typography.labelLarge)
        AndroidView(
            factory = { mapa },
            modifier = Modifier
                .fillMaxWidth()
                .height(220.dp)
                .clip(MaterialTheme.shapes.medium)
                .testTag("mapaServicio"),
            update = { vista ->
                vista.overlays.clear()
                val centro = GeoPoint(geocerca.latitud, geocerca.longitud)
                // Círculo de la geocerca (radio en metros)
                vista.overlays.add(Polygon(vista).apply {
                    points = Polygon.pointsAsCircle(centro, geocerca.radioMetros.toDouble())
                    fillPaint.color = Color.argb(50, 0, 120, 200)
                    outlinePaint.color = Color.rgb(0, 120, 200)
                    outlinePaint.strokeWidth = 3f
                })
                vista.overlays.add(Marker(vista).apply {
                    position = centro
                    title = geocerca.nombre
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                })
                ubicacion?.let { u ->
                    vista.overlays.add(Marker(vista).apply {
                        position = GeoPoint(u.latitud, u.longitud)
                        title = tuUbicacion
                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                        icon = androidx.core.content.ContextCompat.getDrawable(contexto, android.R.drawable.ic_menu_mylocation)
                    })
                }
                vista.controller.setCenter(centro)
                vista.invalidate()
            }
        )
        Text(stringResource(R.string.op_mapa_fuente), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
