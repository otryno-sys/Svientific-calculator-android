package io.github.otrynosys.calcolatrice.number

import io.github.otrynosys.calcolatrice.kernel.ApproxReason
import io.github.otrynosys.calcolatrice.kernel.ComputationBudget
import io.github.otrynosys.calcolatrice.kernel.Exactness
import io.github.otrynosys.calcolatrice.kernel.MathError
import io.github.otrynosys.calcolatrice.kernel.MathResult
import io.github.otrynosys.calcolatrice.kernel.NumericalErrorKind
import io.github.otrynosys.calcolatrice.kernel.Provenance
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/**
 * Valore numerico del motore: o un [ExactNumber] ([ExactInteger] / [ExactRational])
 * oppure un [ApproxDecimal] con [Provenance] esplicita (v2.5 §7.1–7.2).
 */
sealed interface NumericValue {
    val provenance: Provenance
    val isExact: Boolean get() = provenance.exactness == Exactness.EXACT
}

/**
 * Numero decimale approssimato con precisione dichiarata (34 predefinita, max 100, D2)
 * e [Provenance] esplicita (v2.5 §7.1–7.3).
 *
 * `equals` e `hashCode` sono indipendenti dalla scala (`1.0 == 1.00`), con gestione
 * esplicita dello zero per compatibilità Android API 24–25 (v2.5 §7.3.3).
 */
class ApproxDecimal private constructor(
    val value: BigDecimal,
    val precision: Int,
    override val provenance: Provenance,
) : NumericValue {

    val signum: Int get() = value.signum()

    override fun equals(other: Any?): Boolean =
        other is ApproxDecimal &&
            value.compareTo(other.value) == 0 &&
            precision == other.precision &&
            provenance == other.provenance

    override fun hashCode(): Int {
        var h = value.hashCode()
        h = 31 * h + precision
        h = 31 * h + provenance.hashCode()
        return h
    }

    override fun toString(): String = "≈${value.toString()}"

    companion object {
        fun of(
            raw: BigDecimal,
            budget: ComputationBudget,
            reason: ApproxReason = ApproxReason.IRRATIONAL_RESULT,
        ): MathResult<ApproxDecimal> = of(
            raw = raw,
            budget = budget,
            provenance = Provenance.approximate(reason, budget.decimalPrecision),
        )

        fun of(
            raw: BigDecimal,
            budget: ComputationBudget,
            provenance: Provenance,
        ): MathResult<ApproxDecimal> {
            val p = budget.decimalPrecision
            val mc = MathContext(p, RoundingMode.HALF_EVEN)
            val rounded = raw.round(mc)
            val normalized = stripTrailingZerosSafe(rounded)
            if (normalized.signum() != 0) {
                val exp = normalized.precision() - normalized.scale() - 1
                if (exp > budget.maxAbsExponent) {
                    return MathResult.Failure(MathError.NumericalError(NumericalErrorKind.OVERFLOW))
                }
                if (exp < -budget.maxAbsExponent) {
                    return MathResult.Failure(MathError.NumericalError(NumericalErrorKind.UNDERFLOW))
                }
            }
            val effProv = if (provenance.exactness == Exactness.APPROXIMATE) {
                provenance.copy(effectiveDigits = p)
            } else {
                Provenance.approximate(ApproxReason.APPROXIMATE_INPUT, p)
            }
            return MathResult.Success(ApproxDecimal(normalized, p, effProv))
        }

        internal fun stripTrailingZerosSafe(bd: BigDecimal): BigDecimal =
            if (bd.compareTo(BigDecimal.ZERO) == 0) BigDecimal.ZERO else bd.stripTrailingZeros()
    }
}

/** Conversione esplicita di un [NumericValue] in [BigDecimal] alla precisione [mc]. */
internal fun NumericValue.toBigDecimal(mc: MathContext): BigDecimal = when (this) {
    is ExactInteger -> BigDecimal(value).round(mc)
    is ExactRational -> BigDecimal(numerator).divide(BigDecimal(denominator), mc)
    is ApproxDecimal -> value.round(mc)
}
