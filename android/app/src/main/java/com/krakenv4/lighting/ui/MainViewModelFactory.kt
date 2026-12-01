package com.krakenv4.lighting.ui

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.krakenv4.lighting.ble.KrakenBleManager
import com.krakenv4.lighting.settings.LightingSettingsStore
import com.krakenv4.lighting.settings.asKeyValueStore

/** Builds the production [MainViewModel]: SharedPreferences storage and the BLE transport. */
class MainViewModelFactory(private val app: Application) : ViewModelProvider.Factory {

    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        val store = LightingSettingsStore(
            app.getSharedPreferences(PREFS_NAME, Application.MODE_PRIVATE).asKeyValueStore()
        )
        return MainViewModel(store, KrakenBleManager(app)) as T
    }

    private companion object {
        const val PREFS_NAME = "lighting"
    }
}
