package io.github.otrynosys.calcolatrice.ui

import android.content.Context
import io.github.otrynosys.calcolatrice.kernel.AngleUnit
import io.github.otrynosys.calcolatrice.number.DisplayMode
import io.github.otrynosys.calcolatrice.number.ExactResultFormatter

/** Persistenza offline delle preferenze utente (DEC/FRAZ, RAD/DEG, precisione 10/34/100 cifre). */
interface DisplayModeStorage {
    fun load(): DisplayMode
    fun save(mode: DisplayMode)

    fun loadAngleUnit(): AngleUnit = AngleUnit.RADIANS
    fun saveAngleUnit(unit: AngleUnit) {}

    fun loadPrecisionDigits(): Int = ExactResultFormatter.DEFAULT_APPROX_SIGNIFICANT_DIGITS
    fun savePrecisionDigits(digits: Int) {}
}

/** Implementazione Android offline tramite `SharedPreferences` (default: DEC, RAD, 10 cifre). */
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

    override fun loadAngleUnit(): AngleUnit {
        val raw = prefs.getString(KEY_ANGLE_UNIT, null) ?: return AngleUnit.RADIANS
        return when (raw) {
            AngleUnit.DEGREES.name -> AngleUnit.DEGREES
            else -> AngleUnit.RADIANS
        }
    }

    override fun saveAngleUnit(unit: AngleUnit) {
        prefs.edit().putString(KEY_ANGLE_UNIT, unit.name).apply()
    }

    override fun loadPrecisionDigits(): Int {
        val raw = prefs.getInt(KEY_PRECISION_DIGITS, ExactResultFormatter.DEFAULT_APPROX_SIGNIFICANT_DIGITS)
        return if (raw in io.github.otrynosys.calcolatrice.kernel.ComputationBudget.PRECISION_PRESETS) {
            raw
        } else {
            ExactResultFormatter.DEFAULT_APPROX_SIGNIFICANT_DIGITS
        }
    }

    override fun savePrecisionDigits(digits: Int) {
        val sanitized = if (digits in io.github.otrynosys.calcolatrice.kernel.ComputationBudget.PRECISION_PRESETS) {
            digits
        } else {
            ExactResultFormatter.DEFAULT_APPROX_SIGNIFICANT_DIGITS
        }
        prefs.edit().putInt(KEY_PRECISION_DIGITS, sanitized).apply()
    }

    private companion object {
        const val PREFS_NAME = "calcolatrice_prefs"
        const val KEY_DISPLAY_MODE = "display_mode"
        const val KEY_ANGLE_UNIT = "angle_unit"
        const val KEY_PRECISION_DIGITS = "precision_digits"
    }
}

/** Implementazione in memoria per test unitari JVM. */
class InMemoryDisplayModeStorage(
    private var current: DisplayMode = DisplayMode.DEC,
    private var currentAngleUnit: AngleUnit = AngleUnit.RADIANS,
    private var currentPrecisionDigits: Int = ExactResultFormatter.DEFAULT_APPROX_SIGNIFICANT_DIGITS,
) : DisplayModeStorage {
    override fun load(): DisplayMode = current
    override fun save(mode: DisplayMode) {
        current = mode
    }

    override fun loadAngleUnit(): AngleUnit = currentAngleUnit
    override fun saveAngleUnit(unit: AngleUnit) {
        currentAngleUnit = unit
    }

    override fun loadPrecisionDigits(): Int = currentPrecisionDigits
    override fun savePrecisionDigits(digits: Int) {
        currentPrecisionDigits = digits
    }
}
