package com.airoad.detector

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.Button
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { App() }
    }
}

private fun granted(ctx: android.content.Context, perm: String) =
    ContextCompat.checkSelfPermission(ctx, perm) == PackageManager.PERMISSION_GRANTED

private val SCREENS = listOf("Drive", "Plates", "Model duel", "Journey", "Snapshots", "Settings")

@Composable
fun App() {
    val ctx = LocalContext.current
    val model = remember { AppModel(ctx) }
    var camOk by remember { mutableStateOf(granted(ctx, Manifest.permission.CAMERA)) }
    var screen by remember { mutableIntStateOf(0) }
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    val perms = arrayOf(Manifest.permission.CAMERA, Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        camOk = granted(ctx, Manifest.permission.CAMERA)
        model.gps.start()
    }
    LaunchedEffect(Unit) {
        if (!camOk) launcher.launch(perms)
        else if (!granted(ctx, Manifest.permission.ACCESS_FINE_LOCATION)) launcher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        else model.gps.start()
    }
    DisposableEffect(Unit) { onDispose { model.shutdown() } }
    LaunchedEffect(model.selected, model.nnapi) { model.reload() }
    LaunchedEffect(model.conf, model.iou, model.running, model.scanningPlates, model.voice, model.malay, model.lineFraction, model.plateCountries) { model.applySettings() }
    LaunchedEffect(model.dim) {
        (ctx as? Activity)?.window?.let { w ->
            val lp = w.attributes
            lp.screenBrightness = if (model.dim) 0.15f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            w.attributes = lp
        }
    }

    HudTheme(model.themeMode) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            when {
                model.models.isEmpty() -> Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.Center) {
                    Text("No .onnx models found in app/src/main/assets.\nRun scripts/export_models.py (or build with the GitHub Action) and rebuild.")
                }
                !camOk -> Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.Center) {
                    Text("Camera permission is required. Video is processed on this phone only and is never uploaded.")
                    Button(onClick = { launcher.launch(perms) }, modifier = Modifier.padding(top = 16.dp)) { Text("Grant permissions") }
                }
                else -> ModalNavigationDrawer(
                    drawerState = drawerState,
                    gesturesEnabled = screen != 0 || drawerState.isOpen,
                    drawerContent = {
                        ModalDrawerSheet {
                            Column(Modifier.padding(horizontal = 20.dp, vertical = 24.dp)) {
                                Text("RoadSense", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
                                Text("YOLO11 · YOLOv8 · on-device", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            SCREENS.forEachIndexed { i, title ->
                                NavigationDrawerItem(
                                    label = { Text(title) },
                                    selected = screen == i && model.openCapture == null,
                                    onClick = {
                                        screen = i
                                        model.openCapture = null
                                        scope.launch { drawerState.close() }
                                    },
                                    modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
                                )
                            }
                        }
                    }
                ) {
                    val open = model.openCapture
                    Column(Modifier.fillMaxSize()) {
                        if (open == null && screen != 0) {
                            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = { scope.launch { drawerState.open() } }) {
                                    Icon(Icons.Default.Menu, contentDescription = "Menu", tint = MaterialTheme.colorScheme.primary)
                                }
                                Text(SCREENS[screen], style = MaterialTheme.typography.titleLarge)
                            }
                        }
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            if (open != null) {
                                DetectionResultsScreen(model, open) { model.openCapture = null }
                            } else when (screen) {
                                0 -> DriveScreen(model) { scope.launch { drawerState.open() } }
                                1 -> AnprScreen(model)
                                2 -> DuelScreen(model)
                                3 -> TripScreen(model)
                                4 -> CapturesScreen(model)
                                else -> SettingsScreen(model)
                            }
                        }
                    }
                }
            }
        }
    }
}
