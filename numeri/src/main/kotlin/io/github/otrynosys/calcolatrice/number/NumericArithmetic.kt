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

    private const val ADAPTIVE_SAFETY_GUARD = 24
    private val TWO: BigDecimal = BigDecimal.valueOf(2L)
    private val THREE: BigDecimal = BigDecimal.valueOf(3L)
    private val TEN: BigDecimal = BigDecimal.TEN

    fun add(a: NumericValue, b: NumericValue, context: ExecutionContext = ExecutionContext()): MathResult<NumericValue> {
        context.checkpoint()?.let { return MathResult.Failure(it) }
        if (a is ExactNumber && b is ExactNumber) return ExactArithmetic.add(a, b, context)
        val mc = workContext(context)
        val (aDec, errA) = a.toBigDecimalWithError(mc)
        val (bDec, errB) = b.toBigDecimalWithError(mc)
        val sum = aDec.add(bDec, mc)
        val roundErr = ApproxDecimal.halfUlp(sum, mc.precision)
        val totalErr = errA.add(errB, ApproxDecimal.ERROR_MC).add(roundErr, ApproxDecimal.ERROR_MC)
        noteAddSubPrecisionDemand(aDec, bDec, sum, totalErr, context)
        return ApproxDecimal.ofWorking(
            raw = sum,
            absError = totalErr,
            targetPrecision = context.budget.decimalPrecision,
            workingPrecision = mc.precision,
            budget = context.budget,
            provenance = combinedProvenance(a, b, context),
        )
    }

    fun subtract(a: NumericValue, b: NumericValue, context: ExecutionContext = ExecutionContext()): MathResult<NumericValue> {
        context.checkpoint()?.let { return MathResult.Failure(it) }
        if (a is ExactNumber && b is ExactNumber) return ExactArithmetic.subtract(a, b, context)
        val mc = workContext(context)
        val (aDec, errA) = a.toBigDecimalWithError(mc)
        val (bDec, errB) = b.toBigDecimalWithError(mc)
        val diff = aDec.subtract(bDec, mc)
        val roundErr = ApproxDecimal.halfUlp(diff, mc.precision)
        val totalErr = errA.add(errB, ApproxDecimal.ERROR_MC).add(roundErr, ApproxDecimal.ERROR_MC)
        noteAddSubPrecisionDemand(aDec, bDec, diff, totalErr, context)
        return ApproxDecimal.ofWorking(
            raw = diff,
            absError = totalErr,
            targetPrecision = context.budget.decimalPrecision,
            workingPrecision = mc.precision,
            budget = context.budget,
            provenance = combinedProvenance(a, b, context),
        )
    }

    fun multiply(a: NumericValue, b: NumericValue, context: ExecutionContext = ExecutionContext()): MathResult<NumericValue> {
        context.checkpoint()?.let { return MathResult.Failure(it) }
        if (a is ExactNumber && b is ExactNumber) return ExactArithmetic.multiply(a, b, context)
        val mc = workContext(context)
        val (aDec, errA) = a.toBigDecimalWithError(mc)
        val (bDec, errB) = b.toBigDecimalWithError(mc)
        val prod = aDec.multiply(bDec, mc)
        val errMc = ApproxDecimal.ERROR_MC
        val term1 = aDec.abs().multiply(errB, errMc)
        val term2 = bDec.abs().multiply(errA, errMc)
        val term3 = errA.multiply(errB, errMc)
        val roundErr = ApproxDecimal.halfUlp(prod, mc.precision)
        val totalErr = term1.add(term2, errMc).add(term3, errMc).add(roundErr, errMc)
        return ApproxDecimal.ofWorking(
            raw = prod,
            absError = totalErr,
            targetPrecision = context.budget.decimalPrecision,
            workingPrecision = mc.precision,
            budget = context.budget,
            provenance = combinedProvenance(a, b, context),
        )
    }

    fun divide(a: NumericValue, b: NumericValue, context: ExecutionContext = ExecutionContext()): MathResult<NumericValue> {
        context.checkpoint()?.let { return MathResult.Failure(it) }
        if (a is ExactNumber && b is ExactNumber) return ExactArithmetic.divide(a, b, context)
        val mc = workContext(context)
        val (aDec, errA) = a.toBigDecimalWithError(mc)
        val (bDec, errB) = b.toBigDecimalWithError(mc)
        if (bDec.signum() == 0) {
            if (errB.signum() > 0) {
                context.noteRequiredWorkingPrecision(mc.precision + 64)
                return MathResult.Failure(MathError.NumericalError(NumericalErrorKind.PRECISION_LIMIT))
            }
            return MathResult.Failure(MathError.DivisionByZero())
        }
        val bAbs = bDec.abs()
        val bMin = bAbs.subtract(errB, MathContext(8, RoundingMode.FLOOR))
        if (bMin.signum() <= 0) {
            context.noteRequiredWorkingPrecision(mc.precision + 64)
            return MathResult.Failure(MathError.NumericalError(NumericalErrorKind.PRECISION_LIMIT))
        }
        val quot = aDec.divide(bDec, mc)
        val errMc = ApproxDecimal.ERROR_MC
        val numErr = errA.add(quot.abs().multiply(errB, errMc), errMc)
        val propErr = numErr.divide(bMin, errMc)
        val roundErr = ApproxDecimal.halfUlp(quot, mc.precision)
        val totalErr = propErr.add(roundErr, errMc)
        return ApproxDecimal.ofWorking(
            raw = quot,
            absError = totalErr,
            targetPrecision = context.budget.decimalPrecision,
            workingPrecision = mc.precision,
            budget = context.budget,
            provenance = combinedProvenance(a, b, context),
        )
    }

    fun negate(a: NumericValue, context: ExecutionContext = ExecutionContext()): MathResult<NumericValue> {
        context.checkpoint()?.let { return MathResult.Failure(it) }
        if (a is ExactNumber) return ExactArithmetic.negate(a, context)
        val approx = a as ApproxDecimal
        return ApproxDecimal.ofWorking(
            raw = approx.value.negate(),
            absError = approx.absError,
            targetPrecision = context.budget.decimalPrecision,
            workingPrecision = approx.workingPrecision,
            budget = context.budget,
            provenance = approx.provenance,
        )
    }

    fun abs(a: NumericValue, context: ExecutionContext = ExecutionContext()): MathResult<NumericValue> {
        context.checkpoint()?.let { return MathResult.Failure(it) }
        if (a is ExactNumber) return ExactArithmetic.abs(a, context)
        val approx = a as ApproxDecimal
        return ApproxDecimal.ofWorking(
            raw = approx.value.abs(),
            absError = approx.absError,
            targetPrecision = context.budget.decimalPrecision,
            workingPrecision = approx.workingPrecision,
            budget = context.budget,
            provenance = approx.provenance,
        )
    }

    fun mod(a: NumericValue, b: NumericValue, context: ExecutionContext = ExecutionContext()): MathResult<NumericValue> {
        context.checkpoint()?.let { return MathResult.Failure(it) }
        if (a is ExactNumber && b is ExactNumber) return ExactArithmetic.mod(a, b, context)
        val mc = workContext(context)
        val (aDec, errA) = a.toBigDecimalWithError(mc)
        val (bDec, errB) = b.toBigDecimalWithError(mc)
        val bAbs = bDec.abs()
        if (bAbs.signum() == 0) {
            if (errB.signum() > 0) {
                context.noteRequiredWorkingPrecision(mc.precision + 64)
                return MathResult.Failure(MathError.NumericalError(NumericalErrorKind.PRECISION_LIMIT))
            }
            return MathResult.Failure(MathError.DivisionByZero())
        }
        val q = aDec.divide(bAbs, mc).setScale(0, RoundingMode.FLOOR)
        var r = aDec.subtract(bAbs.multiply(q, mc), mc)
        if (r.signum() < 0) r = r.add(bAbs, mc)
        if (r.compareTo(bAbs) >= 0) r = r.subtract(bAbs, mc)
        val errMc = ApproxDecimal.ERROR_MC
        val totalErr = errA
            .add(q.abs().multiply(errB, errMc), errMc)
            .add(ApproxDecimal.halfUlp(r, mc.precision), errMc)
        return ApproxDecimal.ofWorking(
            raw = r,
            absError = totalErr,
            targetPrecision = context.budget.decimalPrecision,
            workingPrecision = mc.precision,
            budget = context.budget,
            provenance = combinedProvenance(a, b, context),
        )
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
                return ApproxDecimal.ofWorking(
                    raw = BigDecimal.ONE,
                    absError = BigDecimal.ZERO,
                    targetPrecision = context.budget.decimalPrecision,
                    workingPrecision = mc.precision,
                    budget = context.budget,
                    provenance = prov,
                )
            }
            if (base.signum == 0) {
                return if (exponent.signum < 0) {
                    if (base.absError.signum() > 0) {
                        context.noteRequiredWorkingPrecision(mc.precision + 64)
                        MathResult.Failure(MathError.NumericalError(NumericalErrorKind.PRECISION_LIMIT))
                    } else {
                        MathResult.Failure(MathError.DivisionByZero())
                    }
                } else {
                    ApproxDecimal.ofWorking(
                        raw = BigDecimal.ZERO,
                        absError = base.absError,
                        targetPrecision = context.budget.decimalPrecision,
                        workingPrecision = mc.precision,
                        budget = context.budget,
                        provenance = prov,
                    )
                }
            }
            val absExp = exponent.value.abs()
            if (absExp.bitLength() > 30) {
                return MathResult.Failure(MathError.NumericalError(NumericalErrorKind.OVERFLOW))
            }
            val nInt = absExp.toInt()
            val (bDec, errB) = base.toBigDecimalWithError(mc)
            val powPos = BigDecimalMath.powInt(bDec, nInt, mc, context)
                ?: return context.checkpoint()?.let { MathResult.Failure(it) }
                    ?: MathResult.Failure(MathError.NumericalError(NumericalErrorKind.OVERFLOW))
            val res = if (exponent.signum < 0) BigDecimal.ONE.divide(powPos, mc) else powPos
            val errMc = ApproxDecimal.ERROR_MC
            val bAbs = bDec.abs()
            val relInput = errB.divide(bAbs, errMc)
            val nBd = BigDecimal.valueOf(nInt.toLong())
            val relProp = nBd.multiply(relInput, errMc)
            val propErr = if (relProp.compareTo(BigDecimal("0.5")) >= 0) {
                res.abs().multiply(TEN, errMc)
            } else {
                TWO.multiply(relProp, errMc).multiply(res.abs(), errMc)
            }
            val roundErr = TWO.multiply(ApproxDecimal.halfUlp(res, mc.precision), errMc)
            val totalErr = propErr.add(roundErr, errMc)
            return ApproxDecimal.ofWorking(
                raw = res,
                absError = totalErr,
                targetPrecision = context.budget.decimalPrecision,
                workingPrecision = mc.precision,
                budget = context.budget,
                provenance = prov,
            )
        }

        // Esponente Approssimato (o ApproxDecimal ^ ExactRational):
        if (exponent is ExactRational && base is ApproxDecimal) {
            val qOdd = exponent.denominator.testBit(0)
            if (base.signum < 0) {
                if (!qOdd) {
                    return MathResult.Failure(MathError.DomainError(DomainErrorKind.NEGATIVE_EVEN_ROOT))
                }
                val signNeg = exponent.numerator.testBit(0)
                val (bDec, errB) = base.toBigDecimalWithError(mc)
                val (eDec, errE) = exponent.toBigDecimalWithError(mc)
                return powPositiveReal(bDec.abs(), errB, eDec, errE, signNeg, prov, context)
            }
        }

        val (bDec, errB) = base.toBigDecimalWithError(mc)
        val (eDec, errE) = exponent.toBigDecimalWithError(mc)
        if (bDec.signum() < 0) {
            return MathResult.Failure(MathError.DomainError(DomainErrorKind.NEGATIVE_BASE_NON_INTEGER_EXPONENT))
        }
        if (bDec.signum() == 0) {
            return when {
                eDec.signum() < 0 -> MathResult.Failure(MathError.DivisionByZero())
                eDec.signum() == 0 -> ApproxDecimal.ofWorking(
                    BigDecimal.ONE, BigDecimal.ZERO, context.budget.decimalPrecision, mc.precision, context.budget, prov,
                )
                else -> ApproxDecimal.ofWorking(
                    BigDecimal.ZERO, errB, context.budget.decimalPrecision, mc.precision, context.budget, prov,
                )
            }
        }
        return powPositiveReal(bDec, errB, eDec, errE, negateResult = false, prov = prov, context = context)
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
        val prov = Provenance.approximate(ApproxReason.IRRATIONAL_RESULT, context.workingPrecision)
        val (bDec, errB) = absBase.toBigDecimalWithError(mc)
        val (eDec, errE) = exp.toBigDecimalWithError(mc)
        return powPositiveReal(bDec, errB, eDec, errE, negateResult, prov, context)
    }

    private fun powPositiveReal(
        absBase: BigDecimal,
        errBase: BigDecimal,
        exponent: BigDecimal,
        errExp: BigDecimal,
        negateResult: Boolean,
        prov: Provenance,
        context: ExecutionContext,
    ): MathResult<NumericValue> {
        val mc = workContext(context)
        val errMc = ApproxDecimal.ERROR_MC
        val baseMin = absBase.subtract(errBase, MathContext(8, RoundingMode.FLOOR))
        if (baseMin.signum() <= 0) {
            context.noteRequiredWorkingPrecision(mc.precision + 64)
            return MathResult.Failure(MathError.NumericalError(NumericalErrorKind.PRECISION_LIMIT))
        }
        val lnBase = BigDecimalMath.ln(absBase, mc, context)
            ?: return context.checkpoint()?.let { MathResult.Failure(it) }
                ?: MathResult.Failure(MathError.NumericalError(NumericalErrorKind.NON_CONVERGENCE))
        val errLn = errBase.divide(baseMin, errMc)
            .add(TWO.multiply(ApproxDecimal.halfUlp(lnBase, mc.precision), errMc), errMc)

        val prod = exponent.multiply(lnBase, mc)
        val errProd = exponent.abs().multiply(errLn, errMc)
            .add(lnBase.abs().multiply(errExp, errMc), errMc)
            .add(errExp.multiply(errLn, errMc), errMc)
            .add(ApproxDecimal.halfUlp(prod, mc.precision), errMc)

        val maxArg = BigDecimal.valueOf(context.budget.maxAbsExponent.toLong())
            .multiply(io.github.otrynosys.calcolatrice.scientific.MathConstants.LN10_130.round(MathContext.DECIMAL64))
        if (prod.compareTo(maxArg) > 0) {
            return MathResult.Failure(MathError.NumericalError(NumericalErrorKind.OVERFLOW))
        }
        if (prod.compareTo(maxArg.negate()) < 0) {
            return MathResult.Failure(MathError.NumericalError(NumericalErrorKind.UNDERFLOW))
        }
        val raw = BigDecimalMath.exp(prod, mc, context)
            ?: return context.checkpoint()?.let { MathResult.Failure(it) }
                ?: MathResult.Failure(MathError.NumericalError(NumericalErrorKind.NON_CONVERGENCE))
        val propErr = if (errProd.compareTo(BigDecimal.ONE) > 0) {
            raw.abs().multiply(TEN, errMc)
        } else {
            THREE.multiply(raw.abs(), errMc).multiply(errProd, errMc)
        }
        val totalErr = propErr.add(TWO.multiply(ApproxDecimal.halfUlp(raw, mc.precision), errMc), errMc)
        val signed = if (negateResult) raw.negate() else raw
        return ApproxDecimal.ofWorking(
            raw = signed,
            absError = totalErr,
            targetPrecision = context.budget.decimalPrecision,
            workingPrecision = mc.precision,
            budget = context.budget,
            provenance = prov,
        )
    }

    /**
     * Stima il fabbisogno di cifre di lavoro in presenza di divario d'esponente o cancellazione
     * catastrofica tra [a] e [b], registrandolo su [context] per un eventuale retry adattivo mirato.
     */
    private fun noteAddSubPrecisionDemand(
        a: BigDecimal,
        b: BigDecimal,
        result: BigDecimal,
        resultErr: BigDecimal,
        context: ExecutionContext,
    ) {
        val target = context.budget.decimalPrecision
        val w = context.workingPrecision
        val aNonZero = a.signum() != 0
        val bNonZero = b.signum() != 0

        if (aNonZero && bNonZero) {
            val expA = ApproxDecimal.scientificExponent(a)
            val expB = ApproxDecimal.scientificExponent(b)
            val maxExp = maxOf(expA, expB)
            val minExp = minOf(expA, expB)
            val gap = maxExp - minExp
            if (gap > 0) {
                val neededForGap = gap + target + ADAPTIVE_SAFETY_GUARD
                if (neededForGap > w) {
                    context.noteRequiredWorkingPrecision(neededForGap)
                }
            }
            if (result.signum() != 0) {
                val expR = ApproxDecimal.scientificExponent(result)
                val cancelLoss = maxExp - expR
                if (cancelLoss > 0) {
                    val eff = ApproxDecimal.computeEffectiveDigits(result, resultErr, w)
                    if (eff < target + 8) {
                        val deficit = (target + ADAPTIVE_SAFETY_GUARD - eff).coerceAtLeast(cancelLoss)
                        context.noteRequiredWorkingPrecision(w + deficit)
                    }
                }
            } else if (resultErr.signum() > 0) {
                context.noteRequiredWorkingPrecision(maxOf(w + 64, gap + target + ADAPTIVE_SAFETY_GUARD))
            }
        } else if (result.signum() == 0 && resultErr.signum() > 0) {
            context.noteRequiredWorkingPrecision(w + 64)
        }
    }

    private fun workContext(context: ExecutionContext): MathContext =
        MathContext(context.workingPrecision, RoundingMode.HALF_EVEN)

    private fun combinedProvenance(
        a: NumericValue,
        b: NumericValue,
        context: ExecutionContext,
    ): Provenance = Provenance.combine(a.provenance, b.provenance, context.workingPrecision)
}
