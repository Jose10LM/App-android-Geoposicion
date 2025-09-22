package com.tuempresa.joseleon

import android.Manifest
import android.content.Context
import android.content.Intent
import android.location.LocationManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.PermissionChecker
import com.google.android.gms.location.*
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collectLatest
import java.text.SimpleDateFormat
import java.util.*

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { GeoApp() }
    }
}

@Composable
fun GeoApp() {
    MaterialTheme {
        Surface(Modifier.fillMaxSize()) {
            LocationScreen()
        }
    }
}

private data class GeoState(
    val lat: Double? = null,
    val lon: Double? = null,
    val accuracyM: Float? = null,
    val lastUpdate: Long? = null,
    val isGpsEnabled: Boolean = true,
    val hasPermission: Boolean = false
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocationScreen() {
    val context = LocalContext.current

    var hasPermission by remember {
        mutableStateOf(
            hasFineOrCoarseLocationPermission(context)
        )
    }

    val permissionLauncher = rememberLauncherForLocationPermissions(
        onResult = { granted -> hasPermission = granted }
    )

    var geo by remember {
        mutableStateOf(
            GeoState(
                isGpsEnabled = isLocationEnabled(context),
                hasPermission = hasPermission
            )
        )
    }

    // Actualizar GPS al abrir
    LaunchedEffect(Unit) {
        geo = geo.copy(isGpsEnabled = isLocationEnabled(context))
    }

    // Flujo de ubicaciones
    val fused by remember { mutableStateOf(LocationServices.getFusedLocationProviderClient(context)) }

    LaunchedEffect(hasPermission) {
        if (hasPermission) {
            locationFlow(fused).collectLatest { loc ->
                geo = geo.copy(
                    lat = loc.latitude,
                    lon = loc.longitude,
                    accuracyM = loc.accuracy,
                    lastUpdate = System.currentTimeMillis(),
                    hasPermission = true,
                    isGpsEnabled = isLocationEnabled(context)
                )
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(title = { Text("GeoPosición") })
        }
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .padding(16.dp)
                .fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (!geo.hasPermission) {
                Text(
                    "Necesitamos permiso de ubicación para mostrar tu geoposición.",
                    textAlign = TextAlign.Center
                )
                Button(onClick = { permissionLauncher() }) { Text("Conceder permiso") }
                return@Column
            }

            if (!geo.isGpsEnabled) {
                Text(
                    "Tu GPS/Ubicación parece estar desactivado. Enciéndelo para obtener coordenadas.",
                    textAlign = TextAlign.Center
                )
                Button(onClick = {
                    context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                }) {
                    Text("Abrir configuración de ubicación")
                }
            }

            Text("Latitud: ${geo.lat?.format(6) ?: "—"}")
            Text("Longitud: ${geo.lon?.format(6) ?: "—"}")
            Text("Precisión (m): ${geo.accuracyM?.let { String.format(Locale.US, "%.1f", it) } ?: "—"}")
            Text("Última actualización: ${geo.lastUpdate?.let { it.toReadableTime() } ?: "—"}")

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(
                    enabled = geo.lat != null && geo.lon != null,
                    onClick = {
                        val lat = geo.lat ?: return@Button
                        val lon = geo.lon ?: return@Button
                        openInGoogleMaps(context, lat, lon)
                    }
                ) { Text("Abrir en Google Maps") }

                OutlinedButton(
                    onClick = {
                        geo = geo.copy(isGpsEnabled = isLocationEnabled(context))
                        if (!hasPermission) {
                            permissionLauncher()
                        }
                    }
                ) { Text("Refrescar estado") }
            }

            Spacer(Modifier.height(12.dp))
            Text(
                "Tips: mantén el teléfono con vista al cielo para mejor precisión. El primer fix puede tardar algunos segundos.",
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center
            )
        }
    }
}

/* ---------- Helpers de permisos ---------- */
@Composable
private fun rememberLauncherForLocationPermissions(onResult: (Boolean) -> Unit): () -> Unit {
    val launcher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val granted = (result[Manifest.permission.ACCESS_FINE_LOCATION] == true) ||
                (result[Manifest.permission.ACCESS_COARSE_LOCATION] == true)
        onResult(granted)
    }
    return {
        launcher.launch(
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            )
        )
    }
}

private fun hasFineOrCoarseLocationPermission(context: Context): Boolean {
    val fine = ContextCompat.checkSelfPermission(
        context, Manifest.permission.ACCESS_FINE_LOCATION
    ) == PermissionChecker.PERMISSION_GRANTED
    val coarse = ContextCompat.checkSelfPermission(
        context, Manifest.permission.ACCESS_COARSE_LOCATION
    ) == PermissionChecker.PERMISSION_GRANTED
    return fine || coarse
}

/* ---------- Flujo de ubicaciones ---------- */
private fun locationFlow(client: FusedLocationProviderClient) = callbackFlow {
    val request = LocationRequest.Builder(2000L)
        .setPriority(Priority.PRIORITY_HIGH_ACCURACY)
        .setMinUpdateIntervalMillis(1000L)
        .build()

    val callback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            result.lastLocation?.let { trySend(it).isSuccess }
        }
    }

    client.requestLocationUpdates(request, callback, android.os.Looper.getMainLooper())
    client.lastLocation.addOnSuccessListener { it?.let { loc -> trySend(loc).isSuccess } }

    awaitClose { client.removeLocationUpdates(callback) }
}

/* ---------- Utilidades ---------- */
private fun isLocationEnabled(context: Context): Boolean {
    val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    val gps = runCatching { lm.isProviderEnabled(LocationManager.GPS_PROVIDER) }.getOrDefault(false)
    val net = runCatching { lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) }.getOrDefault(false)
    return gps || net
}

private fun openInGoogleMaps(context: Context, lat: Double, lon: Double) {
    val uri = Uri.parse("geo:$lat,$lon?q=$lat,$lon(Mi%20ubicación)")
    val intent = Intent(Intent.ACTION_VIEW, uri)
    intent.setPackage("com.google.android.apps.maps")
    if (intent.resolveActivity(context.packageManager) == null) {
        context.startActivity(Intent(Intent.ACTION_VIEW, uri))
    } else {
        context.startActivity(intent)
    }
}

private fun Double.format(digits: Int) =
    "%.${digits}f".format(Locale.US, this)

private fun Long.toReadableTime(): String {
    val sdf = SimpleDateFormat("HH:mm:ss 'del' dd-MM-yyyy", Locale.getDefault())
    return sdf.format(Date(this))
}

/* ---------- Preview ---------- */
@Preview(showBackground = true)
@Composable
fun GreetingPreview() {
    MaterialTheme {
        Text("Preview App funcionando")
    }
}
