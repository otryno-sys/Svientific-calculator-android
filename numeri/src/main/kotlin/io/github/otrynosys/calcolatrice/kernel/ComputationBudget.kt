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
        require(decimalPrecision in 1..MAX_DECIMAL_PRECISION) {
            "decimalPrecision deve essere compreso tra 1 e $MAX_DECIMAL_PRECISION (D2)"
        }
        require(maxIterations > 0) { "maxIterations deve essere positivo" }
        require(timeoutMillis in 1..MAX_TIMEOUT_MILLIS) { "timeoutMillis fuori intervallo" }
        require(maxTraceSteps > 0) { "maxTraceSteps deve essere positivo" }
    }

    companion object {
        /** Precisione decimale predefinita: 34 cifre significative (D2). */
        const val DEFAULT_DECIMAL_PRECISION: Int = 34

        /** Precisione decimale massima configurabile: 100 cifre significative (D2). */
        const val MAX_DECIMAL_PRECISION: Int = 100

        /** Evita l'overflow nella conversione in nanosecondi. */
        private const val MAX_TIMEOUT_MILLIS = Long.MAX_VALUE / 1_000_000L
    }
}
