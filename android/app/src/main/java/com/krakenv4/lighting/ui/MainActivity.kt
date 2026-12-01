package com.krakenv4.lighting.ui

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel

private enum class Screen { Home, Color, Settings }

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            KrakenTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = LocalPalette.current.background
                ) {
                    KrakenApp()
                }
            }
        }
    }
}

/**
 * UI entry point: two screen branches and the Bluetooth permission request.
 *
 * The permission is requested once at start, and only when auto-connect is on.
 * If it is denied, the app does not loop on the request — the user taps
 * "Connect", and the permission is asked for at that point.
 */
@Composable
private fun KrakenApp() {
    val application = LocalContext.current.applicationContext as Application
    val factory = remember(application) { MainViewModelFactory(application) }
    val vm: MainViewModel = viewModel(factory = factory)
    val state by vm.uiState.collectAsState()
    val context = LocalContext.current
    var screen by rememberSaveable { mutableStateOf(Screen.Home) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> if (granted) vm.connect() }

    val hasConnectPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
        context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) ==
        PackageManager.PERMISSION_GRANTED

    val requestConnect: () -> Unit = {
        if (hasConnectPermission) {
            vm.connect()
        } else {
            permissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
        }
    }

    LaunchedEffect(Unit) {
        if (state.autoConnect) requestConnect()
    }

    BackHandler(enabled = screen != Screen.Home) {
        screen = Screen.Home
    }

    when (screen) {
        Screen.Home -> HomeScreen(
            state = state,
            onBrightness = vm::onBrightness,
            onLightsToggle = vm::onLightsToggle,
            onEffectChange = vm::setEffect,
            onOpenColor = { screen = Screen.Color },
            onConnect = requestConnect,
            onOpenSettings = { screen = Screen.Settings }
        )

        Screen.Color -> ColorScreen(
            red = state.red,
            green = state.green,
            blue = state.blue,
            red2 = state.red2,
            green2 = state.green2,
            blue2 = state.blue2,
            twoColor = state.effect == com.krakenv4.lighting.settings.EffectMode.BREATHING,
            onColorChange = vm::setColor,
            onColorChange2 = vm::setColor2,
            onBack = { screen = Screen.Home }
        )

        Screen.Settings -> SettingsScreen(
            state = state,
            onBack = { screen = Screen.Home },
            onAutoConnectChange = vm::setAutoConnect
        )
    }
}
