package io.github.otrynosys.calcolatrice.number

import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode

/** Modalità di visualizzazione del risultato (Incarico 005). */
enum class DisplayMode {
    /** Visualizzazione decimale (predefinita). */
    DEC,

    /** Visualizzazione frazionaria esatta e ridotta. */
    FRAZ,
}

/**
 * Formatta un [ExactNumber] in modalità [DisplayMode.DEC] o [DisplayMode.FRAZ]
 * senza mai passare per `Double` e senza alterare il valore interno esatto.
 *
 * Regole per [DisplayMode.DEC]:
 * - Interi e razionali con sviluppo decimale finito (`den = 2^a * 5^b` entro [maxExactFiniteDecimals])
 *   sono mostrati esattamente, senza `≈` e senza zeri finali inutili.
 * - Razionali periodici (o con sviluppo finito oltre [maxExactFiniteDecimals]) sono arrotondati
 *   con [RoundingMode.HALF_UP] a [maxRepeatingDecimalPlaces] (10) cifre decimali, senza zeri
 *   finali inutili e con prefisso `≈`.
 *
 * Restituisce `null` se la rappresentazione supererebbe [maxDisplayChars].
 */
object ExactResultFormatter {

    const val DEFAULT_MAX_REPEATING_DECIMALS: Int = 10
    const val DEFAULT_APPROX_SIGNIFICANT_DIGITS: Int = 10
    const val EXTENDED_APPROX_SIGNIFICANT_DIGITS: Int = 34
    const val DEFAULT_MAX_EXACT_FINITE_DECIMALS: Int = 1_000
    const val DEFAULT_MAX_DISPLAY_CHARS: Int = 10_000

    private val FIVE: BigInteger = BigInteger.valueOf(5L)

    fun format(
        value: NumericValue,
        mode: DisplayMode,
        maxRepeatingDecimalPlaces: Int = DEFAULT_MAX_REPEATING_DECIMALS,
        maxExactFiniteDecimals: Int = DEFAULT_MAX_EXACT_FINITE_DECIMALS,
        maxDisplayChars: Int = DEFAULT_MAX_DISPLAY_CHARS,
        approxSignificantDigits: Int = DEFAULT_APPROX_SIGNIFICANT_DIGITS,
    ): String? = when (value) {
        is ExactNumber -> format(
            value = value,
            mode = mode,
            maxRepeatingDecimalPlaces = maxRepeatingDecimalPlaces,
            maxExactFiniteDecimals = maxExactFiniteDecimals,
            maxDisplayChars = maxDisplayChars,
        )

        is ApproxDecimal -> formatApproxDecimal(
            approx = value,
            significantDigits = approxSignificantDigits,
            maxDisplayChars = maxDisplayChars,
        )
    }

    fun format(
        value: ExactNumber,
        mode: DisplayMode,
        maxRepeatingDecimalPlaces: Int = DEFAULT_MAX_REPEATING_DECIMALS,
        maxExactFiniteDecimals: Int = DEFAULT_MAX_EXACT_FINITE_DECIMALS,
        maxDisplayChars: Int = DEFAULT_MAX_DISPLAY_CHARS,
    ): String? {
        require(maxRepeatingDecimalPlaces >= 0) { "maxRepeatingDecimalPlaces non può essere negativo" }
        require(maxExactFiniteDecimals >= 0) { "maxExactFiniteDecimals non può essere negativo" }
        require(maxDisplayChars > 0) { "maxDisplayChars deve essere positivo" }

        val text = when (mode) {
            DisplayMode.FRAZ -> formatFraction(value, maxDisplayChars) ?: return null
            DisplayMode.DEC -> formatDecimal(
                value = value,
                maxRepeatingDecimalPlaces = maxRepeatingDecimalPlaces,
                maxExactFiniteDecimals = maxExactFiniteDecimals,
                maxDisplayChars = maxDisplayChars,
            ) ?: return null
        }
        return if (text.length > maxDisplayChars) null else text
    }

    private fun formatApproxDecimal(
        approx: ApproxDecimal,
        significantDigits: Int,
        maxDisplayChars: Int,
    ): String? {
        require(significantDigits > 0) { "significantDigits deve essere positivo" }
        require(maxDisplayChars > 0) { "maxDisplayChars deve essere positivo" }

        val bd = approx.value
        if (bd.signum() == 0) return "≈0"

        val sig = minOf(significantDigits, approx.precision)
        val rounded = stripTrailingZerosSafe(bd.round(java.math.MathContext(sig, RoundingMode.HALF_UP)))
        if (rounded.signum() == 0) return "≈0"

        val exp = rounded.precision() - rounded.scale() - 1
        val body = if (exp >= 12 || exp < -6) {
            formatScientific(rounded)
        } else {
            rounded.toPlainString()
        }
        val text = "≈$body"
        return if (text.length > maxDisplayChars) null else text
    }

    /**
     * Formatta un [BigDecimal] non nullo e già privato degli zeri finali in notazione scientifica
     * normalizzata (`d.dddE+exp` o `dE+exp`), indipendentemente dalla scala interna.
     */
    private fun formatScientific(bd: BigDecimal): String {
        val neg = bd.signum() < 0
        val digits = bd.unscaledValue().abs().toString()
        val exp = bd.precision() - bd.scale() - 1
        val mantissa = if (digits.length == 1) digits else "${digits[0]}.${digits.substring(1)}"
        val expStr = if (exp >= 0) "+$exp" else "$exp"
        return "${if (neg) "-" else ""}${mantissa}E$expStr"
    }

    private fun formatFraction(value: ExactNumber, maxDisplayChars: Int): String? {
        val estimatedDigits = estimateDecimalDigits(value.numerator) +
            if (value.isInteger) 1 else (estimateDecimalDigits(value.denominator) + 2)
        if (estimatedDigits > maxDisplayChars + 16) return null
        return value.toString()
    }

    private fun formatDecimal(
        value: ExactNumber,
        maxRepeatingDecimalPlaces: Int,
        maxExactFiniteDecimals: Int,
        maxDisplayChars: Int,
    ): String? {
        if (value is ExactInteger) {
            if (estimateDecimalDigits(value.value) > maxDisplayChars + 16) return null
            return value.value.toString()
        }

        // ExactRational: num / den ridotto ai minimi termini, den > 1.
        val num = value.numerator
        val den = value.denominator
        val exactScale = terminatingDecimalScale(den, maxExactFiniteDecimals)

        if (exactScale != null) {
            val estimatedLength = estimateDecimalDigits(num) + exactScale + 4
            if (estimatedLength > maxDisplayChars + 16) return null
            val bd = BigDecimal(num).divide(BigDecimal(den))
            val plain = stripTrailingZerosSafe(bd).toPlainString()
            return if (plain.length > maxDisplayChars) null else plain
        }

        // Sviluppo periodico (o decimale finito più lungo del limite di visualizzazione esatta):
        // arrotondamento HALF_UP a maxRepeatingDecimalPlaces cifre decimali con prefisso ≈.
        val intPartBits = maxOf(0, num.abs().bitLength() - den.bitLength() + 1)
        val estimatedIntDigits = (intPartBits * 0.30103).toInt() + 2
        if (estimatedIntDigits + maxRepeatingDecimalPlaces + 4 > maxDisplayChars) return null

        val rounded = BigDecimal(num).divide(
            BigDecimal(den),
            maxRepeatingDecimalPlaces,
            RoundingMode.HALF_UP,
        )
        val plain = stripTrailingZerosSafe(rounded).toPlainString()
        val result = "≈$plain"
        return if (result.length > maxDisplayChars) null else result
    }

    /**
     * Se [denominator] è della forma `2^a * 5^b` con `max(a, b) <= maxScale`, restituisce `max(a, b)`;
     * altrimenti restituisce `null`.
     */
    private fun terminatingDecimalScale(denominator: BigInteger, maxScale: Int): Int? {
        var d = denominator
        val twos = d.lowestSetBit
        if (twos > maxScale) return null
        if (twos > 0) d = d.shiftRight(twos)

        var fives = 0
        while (d != BigInteger.ONE) {
            val qr = d.divideAndRemainder(FIVE)
            if (qr[1].signum() != 0) return null
            d = qr[0]
            fives++
            if (fives > maxScale) return null
        }
        return maxOf(twos, fives)
    }

    /** Evita il bug JDK-6480539 su zero in Android API 24–25. */
    private fun stripTrailingZerosSafe(bd: BigDecimal): BigDecimal =
        if (bd.compareTo(BigDecimal.ZERO) == 0) BigDecimal.ZERO else bd.stripTrailingZeros()

    private fun estimateDecimalDigits(value: BigInteger): Int =
        (value.abs().bitLength() * 0.30103).toInt() + 2
}
