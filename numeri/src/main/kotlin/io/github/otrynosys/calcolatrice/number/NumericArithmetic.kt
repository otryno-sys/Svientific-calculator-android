package io.github.otrynosys.calcolatrice.number

import io.github.otrynosys.calcolatrice.kernel.ApproxReason
import io.github.otrynosys.calcolatrice.kernel.DomainErrorKind
import io.github.otrynosys.calcolatrice.kernel.ExecutionContext
import io.github.otrynosys.calcolatrice.kernel.MathError
import io.github.otrynosys.calcolatrice.kernel.MathResult
import io.github.otrynosys.calcolatrice.kernel.NumericalErrorKind
import io.github.otrynosys.calcolatrice.kernel.Provenance
import io.github.otrynosys.calcolatrice.scientific.BigDecimalMath
import io.github.otrynosys.calcolatrice.scientific.ScientificFunctions
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/**
 * Aritmetica unificata su [NumericValue] ([ExactInteger], [ExactRational], [ApproxDecimal])
 * secondo la matrice delle promozioni v2.5 §7.3.
 *
 * - Operazioni tra [ExactNumber] delegano sempre a [ExactArithmetic] senza alcuna degradazione silenziosa.
 * - Operazioni che coinvolgono [ApproxDecimal] usano `MathContext(p + GUARD_DIGITS)` e restituiscono
 *   [ApproxDecimal] con [Provenance] aggiornata.
 */
object NumericArithmetic {

    private const val GUARD_DIGITS = 16

    fun add(a: NumericValue, b: NumericValue, context: ExecutionContext = ExecutionContext()): MathResult<NumericValue> {
        context.checkpoint()?.let { return MathResult.Failure(it) }
        if (a is ExactNumber && b is ExactNumber) return ExactArithmetic.add(a, b, context)
        val mc = workContext(context)
        val sum = a.toBigDecimal(mc).add(b.toBigDecimal(mc), mc)
        return ApproxDecimal.of(sum, context.budget, combinedProvenance(a, b, context))
    }

    fun subtract(a: NumericValue, b: NumericValue, context: ExecutionContext = ExecutionContext()): MathResult<NumericValue> {
        context.checkpoint()?.let { return MathResult.Failure(it) }
        if (a is ExactNumber && b is ExactNumber) return ExactArithmetic.subtract(a, b, context)
        val mc = workContext(context)
        val diff = a.toBigDecimal(mc).subtract(b.toBigDecimal(mc), mc)
        return ApproxDecimal.of(diff, context.budget, combinedProvenance(a, b, context))
    }

    fun multiply(a: NumericValue, b: NumericValue, context: ExecutionContext = ExecutionContext()): MathResult<NumericValue> {
        context.checkpoint()?.let { return MathResult.Failure(it) }
        if (a is ExactNumber && b is ExactNumber) return ExactArithmetic.multiply(a, b, context)
        val mc = workContext(context)
        val prod = a.toBigDecimal(mc).multiply(b.toBigDecimal(mc), mc)
        return ApproxDecimal.of(prod, context.budget, combinedProvenance(a, b, context))
    }

    fun divide(a: NumericValue, b: NumericValue, context: ExecutionContext = ExecutionContext()): MathResult<NumericValue> {
        context.checkpoint()?.let { return MathResult.Failure(it) }
        if (a is ExactNumber && b is ExactNumber) return ExactArithmetic.divide(a, b, context)
        val mc = workContext(context)
        val bDec = b.toBigDecimal(mc)
        if (bDec.signum() == 0) return MathResult.Failure(MathError.DivisionByZero())
        val quot = a.toBigDecimal(mc).divide(bDec, mc)
        return ApproxDecimal.of(quot, context.budget, combinedProvenance(a, b, context))
    }

    fun negate(a: NumericValue, context: ExecutionContext = ExecutionContext()): MathResult<NumericValue> {
        context.checkpoint()?.let { return MathResult.Failure(it) }
        if (a is ExactNumber) return ExactArithmetic.negate(a, context)
        val approx = a as ApproxDecimal
        return ApproxDecimal.of(approx.value.negate(), context.budget, approx.provenance)
    }

    fun abs(a: NumericValue, context: ExecutionContext = ExecutionContext()): MathResult<NumericValue> {
        context.checkpoint()?.let { return MathResult.Failure(it) }
        if (a is ExactNumber) return ExactArithmetic.abs(a, context)
        val approx = a as ApproxDecimal
        return ApproxDecimal.of(approx.value.abs(), context.budget, approx.provenance)
    }

    fun mod(a: NumericValue, b: NumericValue, context: ExecutionContext = ExecutionContext()): MathResult<NumericValue> {
        context.checkpoint()?.let { return MathResult.Failure(it) }
        if (a is ExactNumber && b is ExactNumber) return ExactArithmetic.mod(a, b, context)
        val mc = workContext(context)
        val bAbs = b.toBigDecimal(mc).abs()
        if (bAbs.signum() == 0) return MathResult.Failure(MathError.DivisionByZero())
        val aDec = a.toBigDecimal(mc)
        val q = aDec.divide(bAbs, mc).setScale(0, RoundingMode.FLOOR)
        var r = aDec.subtract(bAbs.multiply(q, mc), mc)
        if (r.signum() < 0) r = r.add(bAbs, mc)
        if (r.compareTo(bAbs) >= 0) r = r.subtract(bAbs, mc)
        return ApproxDecimal.of(r, context.budget, combinedProvenance(a, b, context))
    }

    fun factorial(n: NumericValue, context: ExecutionContext = ExecutionContext()): MathResult<NumericValue> {
        context.checkpoint()?.let { return MathResult.Failure(it) }
        if (n is ExactNumber) return ExactArithmetic.factorial(n, context)
        return MathResult.Failure(MathError.DomainError(DomainErrorKind.NON_INTEGER_FACTORIAL))
    }

    /**
     * Potenza generale `base ^ exponent` (D1, D3, v2.5 §7.3.2, §7.5):
     * - Esatto ^ Intero esatto -> [ExactArithmetic.pow].
     * - Esatto ^ Razionale ridotto `p/q` -> gestisce basi negative con `q` dispari (`(-1)^p * |base|^(p/q)`),
     *   rifiuta basi negative con `q` pari (`NEGATIVE_EVEN_ROOT`), mantiene il risultato esatto se `|base|`
     *   è potenza `q`-esima perfetta.
     * - Approssimato ^ Intero esatto -> esponenziazione binaria su [BigDecimal].
     * - Qualsiasi base > 0 ^ esponente approssimato -> `exp(exponent * ln(base))`.
     */
    fun pow(
        base: NumericValue,
        exponent: NumericValue,
        context: ExecutionContext = ExecutionContext(),
    ): MathResult<NumericValue> {
        context.checkpoint()?.let { return MathResult.Failure(it) }

        if (base is ExactNumber && exponent is ExactInteger) {
            return ExactArithmetic.pow(base, exponent, context)
        }

        if (base is ExactNumber && exponent is ExactRational) {
            return powExactBaseRationalExp(base, exponent, context)
        }

        val mc = workContext(context)
        val prov = combinedProvenance(base, exponent, context)

        if (base is ApproxDecimal && exponent is ExactInteger) {
            if (exponent.signum == 0) {
                return ApproxDecimal.of(BigDecimal.ONE, context.budget, prov)
            }
            if (base.signum == 0) {
                return if (exponent.signum < 0) {
                    MathResult.Failure(MathError.DivisionByZero())
                } else {
                    ApproxDecimal.of(BigDecimal.ZERO, context.budget, prov)
                }
            }
            val absExp = exponent.value.abs()
            if (absExp.bitLength() > 30) {
                return MathResult.Failure(MathError.NumericalError(NumericalErrorKind.OVERFLOW))
            }
            val powPos = BigDecimalMath.powInt(base.value, absExp.toInt(), mc, context)
                ?: return context.checkpoint()?.let { MathResult.Failure(it) }
                    ?: MathResult.Failure(MathError.NumericalError(NumericalErrorKind.OVERFLOW))
            val res = if (exponent.signum < 0) BigDecimal.ONE.divide(powPos, mc) else powPos
            return ApproxDecimal.of(res, context.budget, prov)
        }

        // Esponente Approssimato (o ApproxDecimal ^ ExactRational):
        if (exponent is ExactRational && base is ApproxDecimal) {
            val qOdd = exponent.denominator.testBit(0)
            if (base.signum < 0) {
                if (!qOdd) {
                    return MathResult.Failure(MathError.DomainError(DomainErrorKind.NEGATIVE_EVEN_ROOT))
                }
                val signNeg = exponent.numerator.testBit(0)
                return powPositiveReal(base.value.abs(), exponent.toBigDecimal(mc), signNeg, prov, context)
            }
        }

        val bDec = base.toBigDecimal(mc)
        val eDec = exponent.toBigDecimal(mc)
        if (bDec.signum() < 0) {
            return MathResult.Failure(MathError.DomainError(DomainErrorKind.NEGATIVE_BASE_NON_INTEGER_EXPONENT))
        }
        if (bDec.signum() == 0) {
            return when {
                eDec.signum() < 0 -> MathResult.Failure(MathError.DivisionByZero())
                eDec.signum() == 0 -> ApproxDecimal.of(BigDecimal.ONE, context.budget, prov)
                else -> ApproxDecimal.of(BigDecimal.ZERO, context.budget, prov)
            }
        }
        return powPositiveReal(bDec, eDec, negateResult = false, prov = prov, context = context)
    }

    private fun powExactBaseRationalExp(
        base: ExactNumber,
        exp: ExactRational,
        context: ExecutionContext,
    ): MathResult<NumericValue> {
        val p = exp.numerator
        val q = exp.denominator // q > 1, gcd(|p|, q) == 1

        if (base.signum == 0) {
            return if (p.signum() < 0) {
                MathResult.Failure(MathError.DivisionByZero())
            } else {
                MathResult.Success(ExactInteger.ZERO)
            }
        }

        val negativeBase = base.signum < 0
        if (negativeBase && !q.testBit(0)) {
            return MathResult.Failure(MathError.DomainError(DomainErrorKind.NEGATIVE_EVEN_ROOT))
        }
        val negateResult = negativeBase && p.testBit(0)
        val absBase = if (negativeBase) {
            (ExactArithmetic.abs(base, context) as? MathResult.Success)?.value ?: return ExactArithmetic.abs(base, context)
        } else {
            base
        }

        // Tentativo di radice q-esima esatta per q piccoli (es. 2, 3, ..., 64).
        if (q.bitLength() <= 6) {
            val qInt = q.toInt()
            val rNum = BigDecimalMath.integerNthRootExact(absBase.numerator, qInt, context)
            context.checkpoint()?.let { return MathResult.Failure(it) }
            if (rNum != null) {
                val rDen = if (absBase.isInteger) {
                    java.math.BigInteger.ONE
                } else {
                    BigDecimalMath.integerNthRootExact(absBase.denominator, qInt, context)
                }
                context.checkpoint()?.let { return MathResult.Failure(it) }
                if (rDen != null) {
                    val root = ExactNumber.of(rNum, rDen)
                    val powered = ExactArithmetic.pow(root, ExactInteger.of(p), context)
                    if (powered is MathResult.Failure) return powered
                    val exactVal = (powered as MathResult.Success).value
                    return if (negateResult) ExactArithmetic.negate(exactVal, context) else MathResult.Success(exactVal)
                }
            }
        }

        val mc = workContext(context)
        val prov = Provenance.approximate(ApproxReason.IRRATIONAL_RESULT, context.budget.decimalPrecision)
        return powPositiveReal(absBase.toBigDecimal(mc), exp.toBigDecimal(mc), negateResult, prov, context)
    }

    private fun powPositiveReal(
        absBase: BigDecimal,
        exponent: BigDecimal,
        negateResult: Boolean,
        prov: Provenance,
        context: ExecutionContext,
    ): MathResult<NumericValue> {
        val mc = workContext(context)
        val lnBase = BigDecimalMath.ln(absBase, mc, context)
            ?: return context.checkpoint()?.let { MathResult.Failure(it) }
                ?: MathResult.Failure(MathError.NumericalError(NumericalErrorKind.NON_CONVERGENCE))
        val prod = exponent.multiply(lnBase, mc)
        val maxArg = BigDecimal.valueOf(context.budget.maxAbsExponent.toLong())
            .multiply(io.github.otrynosys.calcolatrice.scientific.MathConstants.ln10(MathContext.DECIMAL64))
        if (prod.compareTo(maxArg) > 0) {
            return MathResult.Failure(MathError.NumericalError(NumericalErrorKind.OVERFLOW))
        }
        if (prod.compareTo(maxArg.negate()) < 0) {
            return MathResult.Failure(MathError.NumericalError(NumericalErrorKind.UNDERFLOW))
        }
        val raw = BigDecimalMath.exp(prod, mc, context)
            ?: return context.checkpoint()?.let { MathResult.Failure(it) }
                ?: MathResult.Failure(MathError.NumericalError(NumericalErrorKind.NON_CONVERGENCE))
        val signed = if (negateResult) raw.negate() else raw
        return ApproxDecimal.of(signed, context.budget, prov)
    }

    private fun workContext(context: ExecutionContext): MathContext =
        MathContext(context.budget.decimalPrecision + GUARD_DIGITS, RoundingMode.HALF_EVEN)

    private fun combinedProvenance(
        a: NumericValue,
        b: NumericValue,
        context: ExecutionContext,
    ): Provenance = Provenance.combine(a.provenance, b.provenance, context.budget.decimalPrecision)
}
