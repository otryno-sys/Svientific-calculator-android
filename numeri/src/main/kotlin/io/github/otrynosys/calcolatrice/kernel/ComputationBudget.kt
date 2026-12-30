package io.github.otrynosys.calcolatrice.kernel

/**
 * Configurazione immutabile dei limiti di calcolo (v2.5 §9.1).
 *
 * I valori predefiniti sono **provvisori**: non sono stati approvati né calibrati e andranno
 * fissati con benchmark su dispositivi reali (anche API 24).
 */
class ComputationBudget(
    val maxInputChars: Int = 1_000,
    val maxTokens: Int = 1_000,
    val maxParserRecursionDepth: Int = 200,
    val maxAstHeight: Int = 200,
    val maxAstNodes: Int = 2_000,
    val maxAbsExponent: Int = 10_000,
    val maxDecimalScale: Int = 10_000,
    val maxExactIntegerBits: Int = 65_536,
    val maxExactRationalBits: Int = 65_536,
    val decimalPrecision: Int = DEFAULT_DECIMAL_PRECISION,
    val maxIterations: Int = 1_000,
    val timeoutMillis: Long = 10_000,
    val maxTraceSteps: Int = TraceRecorder.DEFAULT_MAX_STEPS,
    val maxAdaptiveWorkingPrecision: Int = defaultWorkingCapFor(decimalPrecision),
) {
    init {
        require(maxInputChars > 0) { "maxInputChars deve essere positivo" }
        require(maxTokens > 0) { "maxTokens deve essere positivo" }
        require(maxParserRecursionDepth > 0) { "maxParserRecursionDepth deve essere positivo" }
        require(maxAstHeight > 0) { "maxAstHeight deve essere positivo" }
        require(maxParserRecursionDepth <= maxAstHeight) {
            "maxParserRecursionDepth deve essere <= maxAstHeight (v2.5 §6.1)"
        }
        require(maxAstNodes > 0) { "maxAstNodes deve essere positivo" }
        require(maxAbsExponent >= 0) { "maxAbsExponent non può essere negativo" }
        require(maxDecimalScale >= 0) { "maxDecimalScale non può essere negativo" }
        require(maxExactIntegerBits > 0) { "maxExactIntegerBits deve essere positivo" }
        require(maxExactRationalBits > 0) { "maxExactRationalBits deve essere positivo" }
        require(decimalPrecision in 1..MAX_EXTENDED_DECIMAL_PRECISION) {
            "decimalPrecision deve essere compreso tra 1 e $MAX_EXTENDED_DECIMAL_PRECISION"
        }
        require(maxIterations > 0) { "maxIterations deve essere positivo" }
        require(timeoutMillis in 1..MAX_TIMEOUT_MILLIS) { "timeoutMillis fuori intervallo" }
        require(maxTraceSteps > 0) { "maxTraceSteps deve essere positivo" }
        require(maxAdaptiveWorkingPrecision in decimalPrecision..MAX_EXTENDED_WORKING_PRECISION) {
            "maxAdaptiveWorkingPrecision deve essere compreso tra $decimalPrecision e $MAX_EXTENDED_WORKING_PRECISION"
        }
    }

    companion object {
        /** Precisione decimale predefinita: 34 cifre significative (D2). */
        const val DEFAULT_DECIMAL_PRECISION: Int = 34

        /** Precisione decimale massima standard (D2): 100 cifre significative. */
        const val MAX_DECIMAL_PRECISION: Int = 100

        /** Precisione di lavoro adattiva predefinita per cancellazione catastrofica (Incarico 013). */
        const val MAX_ADAPTIVE_WORKING_PRECISION: Int = 5_000

        /** Precisione decimale massima estesa configurabile esplicitamente: 100.000 cifre. */
        const val MAX_EXTENDED_DECIMAL_PRECISION: Int = 100_000

        /** Precisione di lavoro massima estesa (100.000 cifre + 64 cifre di guardia). */
        const val MAX_EXTENDED_WORKING_PRECISION: Int = 100_064

        /** Preset ufficiali del selettore di precisione (default: 10 visualizzate / 34 calcolo). */
        val PRECISION_PRESETS: List<Int> = listOf(10, 34, 100, 1_000, 5_000, 10_000, 50_000, 100_000)

        private fun defaultWorkingCapFor(decimalPrecision: Int): Int =
            if (decimalPrecision <= MAX_ADAPTIVE_WORKING_PRECISION - 64) {
                MAX_ADAPTIVE_WORKING_PRECISION
            } else {
                (decimalPrecision + 64).coerceAtMost(MAX_EXTENDED_WORKING_PRECISION)
            }

        /** Evita l'overflow nella conversione in nanosecondi. */
        private const val MAX_TIMEOUT_MILLIS = Long.MAX_VALUE / 1_000_000L
    }
}
