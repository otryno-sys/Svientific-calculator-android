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
    val workingPrecision: Int = precision,
    val absError: BigDecimal = BigDecimal.ZERO,
) : NumericValue {

    val signum: Int get() = value.signum()

    /** Cifre significative effettivamente affidabili, derivate da [value] e [absError]. */
    val effectiveDigits: Int get() = provenance.effectiveDigits ?: 0

    /**
     * Finalizza il valore alla precisione richiesta `budget.decimalPrecision` verificando prima
     * che `value - absError` e `value + absError` si arrotondino esattamente allo stesso valore
     * con `HALF_EVEN` a `p` cifre significative.
     * In caso contrario restituisce `NumericalError(PRECISION_LIMIT)` (attivando retry adattivo o errore).
     */
    fun finalizeForOutput(budget: ComputationBudget): MathResult<ApproxDecimal> {
        val p = budget.decimalPrecision
        if (value.signum() == 0) {
            if (absError.signum() > 0) {
                return MathResult.Failure(MathError.NumericalError(NumericalErrorKind.PRECISION_LIMIT))
            }
            return ofWorking(BigDecimal.ZERO, BigDecimal.ZERO, p, p, budget, provenance)
        }
        val mc = MathContext(p, RoundingMode.HALF_EVEN)
        val boundPrec = maxOf(p + 32, workingPrecision + 8)
        val low = value.subtract(absError, MathContext(boundPrec, RoundingMode.FLOOR)).round(mc)
        val high = value.add(absError, MathContext(boundPrec, RoundingMode.CEILING)).round(mc)
        if (low.compareTo(high) != 0) {
            return MathResult.Failure(MathError.NumericalError(NumericalErrorKind.PRECISION_LIMIT))
        }
        val normalized = stripTrailingZerosSafe(low)
        val finalRoundErr = if (normalized.compareTo(value) == 0) BigDecimal.ZERO else halfUlp(normalized, p)
        val totalErr = absError.add(finalRoundErr, ERROR_MC)
        return checkExponentAndBuild(normalized, totalErr, p, workingPrecision, p, budget, provenance)
    }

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
        /** MathContext per i limiti superiori d'errore: compatto (4 cifre) e sempre arrotondato per eccesso. */
        val ERROR_MC: MathContext = MathContext(4, RoundingMode.CEILING)

        private val FIVE: BigDecimal = BigDecimal.valueOf(5L)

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
            val err = if (normalized.signum() == 0) BigDecimal.ZERO else halfUlp(normalized, p)
            val eff = computeEffectiveDigits(normalized, err, p)
            return checkExponentAndBuild(normalized, err, p, p, eff, budget, provenance)
        }

        /**
         * Costruisce un [ApproxDecimal] intermedio conservando le cifre di lavoro [workingPrecision]
         * e l'incertezza assoluta conservativa [absError], senza troncare prematuramente a `budget.decimalPrecision`.
         */
        fun ofWorking(
            raw: BigDecimal,
            absError: BigDecimal,
            targetPrecision: Int,
            workingPrecision: Int,
            budget: ComputationBudget,
            provenance: Provenance,
        ): MathResult<ApproxDecimal> {
            val workMc = MathContext(workingPrecision, RoundingMode.HALF_EVEN)
            val rounded = raw.round(workMc)
            val normalized = stripTrailingZerosSafe(rounded)
            val cleanErr = if (absError.signum() <= 0) BigDecimal.ZERO else absError.round(ERROR_MC)
            val eff = computeEffectiveDigits(normalized, cleanErr, workingPrecision)
            return checkExponentAndBuild(normalized, cleanErr, targetPrecision, workingPrecision, eff, budget, provenance)
        }

        /**
         * Ripristina un [ApproxDecimal] serializzato conservando esattamente valore, errore assoluto,
         * precisione target, precisione di lavoro e cifre affidabili (Audit Incarico 013 Difetto 4).
         */
        fun restore(
            value: BigDecimal,
            absError: BigDecimal,
            precision: Int,
            workingPrecision: Int,
            effectiveDigits: Int,
            reason: ApproxReason = ApproxReason.APPROXIMATE_INPUT,
        ): ApproxDecimal {
            val normalized = stripTrailingZerosSafe(value)
            val cleanErr = if (absError.signum() <= 0) BigDecimal.ZERO else absError.round(ERROR_MC)
            val safePrec = precision.coerceIn(1, ComputationBudget.MAX_EXTENDED_DECIMAL_PRECISION)
            val safeWork = workingPrecision.coerceIn(safePrec, ComputationBudget.MAX_EXTENDED_WORKING_PRECISION)
            val safeEff = effectiveDigits.coerceIn(0, safeWork)
            return ApproxDecimal(
                value = normalized,
                precision = safePrec,
                provenance = Provenance.approximate(reason, safeEff),
                workingPrecision = safeWork,
                absError = cleanErr,
            )
        }

        private fun checkExponentAndBuild(
            normalized: BigDecimal,
            absError: BigDecimal,
            targetPrecision: Int,
            workingPrecision: Int,
            effectiveDigits: Int,
            budget: ComputationBudget,
            provenance: Provenance,
        ): MathResult<ApproxDecimal> {
            if (normalized.signum() != 0) {
                val exp = scientificExponent(normalized)
                if (exp > budget.maxAbsExponent) {
                    return MathResult.Failure(MathError.NumericalError(NumericalErrorKind.OVERFLOW))
                }
                if (exp < -budget.maxAbsExponent) {
                    return MathResult.Failure(MathError.NumericalError(NumericalErrorKind.UNDERFLOW))
                }
            }
            val effProv = if (provenance.exactness == Exactness.APPROXIMATE) {
                provenance.copy(effectiveDigits = effectiveDigits)
            } else {
                Provenance.approximate(ApproxReason.APPROXIMATE_INPUT, effectiveDigits)
            }
            return MathResult.Success(
                ApproxDecimal(
                    value = normalized,
                    precision = targetPrecision,
                    provenance = effProv,
                    workingPrecision = workingPrecision,
                    absError = absError,
                ),
            )
        }

        /** Esponente scientifico base 10 di un [BigDecimal] non nullo (`10^e <= |bd| < 10^(e+1)`). */
        fun scientificExponent(bd: BigDecimal): Int = bd.precision() - bd.scale() - 1

        /** Mezzo ULP conservativo per un valore non nullo arrotondato a [precision] cifre significative. */
        fun halfUlp(bd: BigDecimal, precision: Int): BigDecimal {
            if (bd.signum() == 0) return BigDecimal.ZERO
            val exp = scientificExponent(bd)
            return FIVE.scaleByPowerOfTen(exp - precision)
        }

        /**
         * Calcola le cifre significative effettivamente garantite dal limite superiore [absError]
         * rispetto a [value], limitate a [maxDigits].
         */
        fun computeEffectiveDigits(value: BigDecimal, absError: BigDecimal, maxDigits: Int): Int {
            if (absError.signum() <= 0) return maxDigits.coerceAtLeast(0)
            if (value.signum() == 0) return 0
            val rel = absError.divide(value.abs(), ERROR_MC)
            if (rel.compareTo(BigDecimal.ONE) >= 0) return 0
            val relExp = scientificExponent(rel) // negativo
            val mantissa = rel.scaleByPowerOfTen(-relExp) // in [1, 10)
            val digits = if (mantissa.compareTo(FIVE) <= 0) -relExp else (-relExp - 1)
            return digits.coerceIn(0, maxDigits.coerceAtLeast(0))
        }

        /** Formatta l'incertezza assoluta in notazione compatta per il livello Tecnico della traccia. */
        fun formatUncertainty(absError: BigDecimal): String {
            if (absError.signum() <= 0) return "0"
            val rounded = stripTrailingZerosSafe(absError.round(MathContext(2, RoundingMode.CEILING)))
            val exp = scientificExponent(rounded)
            val digits = rounded.unscaledValue().abs().toString()
            val mantissa = if (digits.length == 1) digits else "${digits[0]}.${digits.substring(1)}"
            val expStr = if (exp >= 0) "+$exp" else "$exp"
            return "≤ ${mantissa}E$expStr"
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

/**
 * Converte [this] in `(valore, erroreAssoluto)` alla precisione di lavoro [mc], includendo
 * esplicitamente l'eventuale errore di arrotondamento da conversione di [ExactNumber].
 */
internal fun NumericValue.toBigDecimalWithError(mc: MathContext): Pair<BigDecimal, BigDecimal> = when (this) {
    is ExactInteger -> {
        val exact = BigDecimal(value)
        val rounded = exact.round(mc)
        val err = if (rounded.compareTo(exact) == 0) BigDecimal.ZERO else ApproxDecimal.halfUlp(rounded, mc.precision)
        Pair(rounded, err)
    }

    is ExactRational -> {
        val num = BigDecimal(numerator)
        val den = BigDecimal(denominator)
        val quot = num.divide(den, mc)
        val exactCheck = quot.multiply(den)
        val err = if (exactCheck.compareTo(num) == 0) BigDecimal.ZERO else ApproxDecimal.halfUlp(quot, mc.precision)
        Pair(quot, err)
    }

    is ApproxDecimal -> {
        val rounded = value.round(mc)
        val convErr = if (rounded.compareTo(value) == 0) BigDecimal.ZERO else ApproxDecimal.halfUlp(rounded, mc.precision)
        Pair(rounded, absError.add(convErr, ApproxDecimal.ERROR_MC))
    }
}
