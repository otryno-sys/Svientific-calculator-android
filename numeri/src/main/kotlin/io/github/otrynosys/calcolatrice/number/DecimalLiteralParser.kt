package io.github.otrynosys.calcolatrice.number

import io.github.otrynosys.calcolatrice.kernel.ComputationBudget
import io.github.otrynosys.calcolatrice.kernel.ExactResource
import io.github.otrynosys.calcolatrice.kernel.MathError
import io.github.otrynosys.calcolatrice.kernel.MathResult
import java.math.BigInteger
import kotlin.math.abs
import kotlin.math.ceil

/**
 * Conversione di un letterale decimale finito nel numero esatto corrispondente (D4),
 * con controlli **preventivi** su esponente, scala e dimensione in bit (v2.5 §9.3).
 *
 * Forma attesa (già validata dal lexer): `cifre[.cifre]` oppure `.cifre`, seguita
 * facoltativamente da `e`/`E`, segno facoltativo e almeno una cifra.
 * Un letterale non conforme è un errore di programmazione ([IllegalArgumentException]).
 *
 * Ordine dei controlli, tutti prima di costruire `BigInteger`:
 * 1. lettura dell'esponente interrotta appena supera `maxAbsExponent` (memoria O(1));
 * 2. `|scala| <= maxDecimalScale`, con scala = cifre frazionarie − esponente;
 * 3. stima dei bit di numeratore e denominatore (prima della riduzione) entro `maxExactIntegerBits` / `maxExactRationalBits`.
 *
 * Nota (audit, punto 3 — rimandato): `ExactLimitExceeded` imposta temporaneamente
 * `approximationAvailable = false` finché non sarà introdotta l'aritmetica approssimata
 * (`ApproxDecimal`) e distinta la rappresentabilità approssimata dei letterali.
 */
object DecimalLiteralParser {
    private const val LOG2_10 = 3.321928094887362

    fun parse(literal: String, budget: ComputationBudget): MathResult<ExactNumber> {
        val n = literal.length
        var i = 0
        val intStart = i
        while (i < n && isDigit(literal[i])) i++
        val intEnd = i
        var fracStart = i
        var fracEnd = i
        if (i < n && literal[i] == '.') {
            i++
            fracStart = i
            while (i < n && isDigit(literal[i])) i++
            fracEnd = i
            require(fracEnd > fracStart) { "punto decimale senza cifre: $literal" }
        }
        require(intEnd > intStart || fracEnd > fracStart) { "letterale senza cifre: $literal" }

        var exponent = 0L
        if (i < n && (literal[i] == 'e' || literal[i] == 'E')) {
            i++
            var negative = false
            if (i < n && (literal[i] == '+' || literal[i] == '-')) {
                negative = literal[i] == '-'
                i++
            }
            val expStart = i
            while (i < n && isDigit(literal[i])) {
                exponent = exponent * 10 + (literal[i] - '0')
                if (exponent > budget.maxAbsExponent) {
                    return MathResult.Failure(MathError.ExponentLimitExceeded(budget.maxAbsExponent))
                }
                i++
            }
            require(i > expStart) { "esponente senza cifre: $literal" }
            if (negative) exponent = -exponent
        }
        require(i == n) { "carattere non previsto nel letterale: $literal" }

        val fracLength = (fracEnd - fracStart).toLong()
        val scale = fracLength - exponent
        if (abs(scale) > budget.maxDecimalScale) {
            return MathResult.Failure(MathError.NumberScaleExceeded(budget.maxDecimalScale))
        }

        val totalDigits = (intEnd - intStart) + (fracEnd - fracStart)
        var firstNonZero = -1
        for (k in 0 until totalDigits) {
            val c = if (k < intEnd - intStart) literal[intStart + k] else literal[fracStart + k - (intEnd - intStart)]
            if (c != '0') {
                firstNonZero = k
                break
            }
        }
        if (firstNonZero < 0) return MathResult.Success(ExactInteger.ZERO)
        val significantDigits = totalDigits - firstNonZero

        val numeratorBits = ceil(significantDigits * LOG2_10) + (if (scale < 0) ceil(-scale * LOG2_10) else 0.0)
        val denominatorBits = if (scale > 0) ceil(scale * LOG2_10) else 1.0
        val resource = if (scale <= 0) ExactResource.INTEGER_BITS else ExactResource.RATIONAL_BITS
        val limit = if (scale <= 0) budget.maxExactIntegerBits else budget.maxExactRationalBits
        if (numeratorBits > limit || denominatorBits > limit) {
            return MathResult.Failure(
                MathError.ExactLimitExceeded(resource, limit, approximationAvailable = false),
            )
        }

        val digits = StringBuilder(totalDigits)
        digits.append(literal, intStart, intEnd)
        digits.append(literal, fracStart, fracEnd)
        val mantissa = BigInteger(digits.toString())
        val value = if (scale <= 0) {
            ExactInteger.of(mantissa.multiply(BigInteger.TEN.pow((-scale).toInt())))
        } else {
            ExactNumber.of(mantissa, BigInteger.TEN.pow(scale.toInt()))
        }
        return when (value) {
            is ExactInteger -> if (value.magnitudeBits > budget.maxExactIntegerBits) {
                MathResult.Failure(
                    MathError.ExactLimitExceeded(
                        ExactResource.INTEGER_BITS,
                        budget.maxExactIntegerBits,
                        approximationAvailable = false,
                    ),
                )
            } else {
                MathResult.Success(value)
            }

            is ExactRational -> if (value.maxComponentBits > budget.maxExactRationalBits) {
                MathResult.Failure(
                    MathError.ExactLimitExceeded(
                        ExactResource.RATIONAL_BITS,
                        budget.maxExactRationalBits,
                        approximationAvailable = false,
                    ),
                )
            } else {
                MathResult.Success(value)
            }
        }
    }

    private fun isDigit(c: Char): Boolean = c in '0'..'9'
}
