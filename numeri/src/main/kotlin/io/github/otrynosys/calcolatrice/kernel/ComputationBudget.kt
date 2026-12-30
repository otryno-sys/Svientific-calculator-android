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
    val timeoutMillis: Long = 10_000,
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
        require(timeoutMillis in 1..MAX_TIMEOUT_MILLIS) { "timeoutMillis fuori intervallo" }
    }

    private companion object {
        /** Evita l'overflow nella conversione in nanosecondi. */
        const val MAX_TIMEOUT_MILLIS = Long.MAX_VALUE / 1_000_000L
    }
}
