package io.github.otrynosys.calcolatrice.ui

import android.content.Context
import io.github.otrynosys.calcolatrice.number.DisplayMode

/** Persistenza della modalità di visualizzazione DEC/FRAZ tra riavvii dell'app. */
interface DisplayModeStorage {
    fun load(): DisplayMode
    fun save(mode: DisplayMode)
}

/** Implementazione Android offline tramite `SharedPreferences` (default: [DisplayMode.DEC]). */
class SharedPreferencesDisplayModeStorage(context: Context) : DisplayModeStorage {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun load(): DisplayMode {
        val raw = prefs.getString(KEY_DISPLAY_MODE, null) ?: return DisplayMode.DEC
        return when (raw) {
            DisplayMode.FRAZ.name -> DisplayMode.FRAZ
            else -> DisplayMode.DEC
        }
    }

    override fun save(mode: DisplayMode) {
        prefs.edit().putString(KEY_DISPLAY_MODE, mode.name).apply()
    }

    private companion object {
        const val PREFS_NAME = "calcolatrice_prefs"
        const val KEY_DISPLAY_MODE = "display_mode"
    }
}

/** Implementazione in memoria per test unitari JVM. */
class InMemoryDisplayModeStorage(
    private var current: DisplayMode = DisplayMode.DEC,
) : DisplayModeStorage {
    override fun load(): DisplayMode = current
    override fun save(mode: DisplayMode) {
        current = mode
    }
}
