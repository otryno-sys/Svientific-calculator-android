package io.github.otrynosys.calcolatrice.scientific

import io.github.otrynosys.calcolatrice.kernel.AngleUnit
import io.github.otrynosys.calcolatrice.kernel.ApproxReason
import io.github.otrynosys.calcolatrice.kernel.DomainErrorKind
import io.github.otrynosys.calcolatrice.kernel.ExecutionContext
import io.github.otrynosys.calcolatrice.kernel.MathError
import io.github.otrynosys.calcolatrice.kernel.MathResult
import io.github.otrynosys.calcolatrice.kernel.NumericalErrorKind
import io.github.otrynosys.calcolatrice.kernel.Provenance
import io.github.otrynosys.calcolatrice.number.ApproxDecimal
import io.github.otrynosys.calcolatrice.number.ExactArithmetic
import io.github.otrynosys.calcolatrice.number.ExactInteger
import io.github.otrynosys.calcolatrice.number.ExactNumber
import io.github.otrynosys.calcolatrice.number.ExactRational
import io.github.otrynosys.calcolatrice.number.NumericValue
import io.github.otrynosys.calcolatrice.number.toBigDecimal
import io.github.otrynosys.calcolatrice.number.toBigDecimalWithError
import java.math.BigDecimal
import java.math.BigInteger
import java.math.MathContext
import java.math.RoundingMode

/**
 * Funzioni scientifiche dell'MVP (B1, v2.5 §7.4 e §7.6) con aritmetica proprietaria
 * su [BigDecimal] a precisione configurabile (34 predefinita, max 100, adattiva fino a 5.000)
 * e propagazione conservativa dell'incertezza assoluta.
 */
object ScientificFunctions {

    private val TWO: BigDecimal = BigDecimal.valueOf(2L)
    private val THREE: BigDecimal = BigDecimal.valueOf(3L)
    private val TEN: BigDecimal = BigDecimal.TEN
    private val DEG_TO_RAD_UPPER: BigDecimal = BigDecimal("0.0175")
    private val RAD_TO_DEG_UPPER: BigDecimal = BigDecimal("57.3")
    private val FOUR_BIG = BigInteger.valueOf(4L)
    private val TEN_BIG = BigInteger.TEN
    private val DEG_360 = ExactInteger.of(360L)
    private val DEG_315 = ExactInteger.of(315L)
    private val DEG_270 = ExactInteger.of(270L)
    private val DEG_225 = ExactInteger.of(225L)
    private val DEG_180 = ExactInteger.of(180L)
    private val DEG_135 = ExactInteger.of(135L)
    private val DEG_90 = ExactInteger.of(90L)
    private val DEG_45 = ExactInteger.of(45L)
    private val NINETY: BigDecimal = BigDecimal.valueOf(90L)

    fun pi(context: ExecutionContext = ExecutionContext()): MathResult<ApproxDecimal> {
        context.checkpoint()?.let { return MathResult.Failure(it) }
        val target = context.budget.decimalPrecision
        if (target > MathConstants.PI_AVAILABLE_DECIMAL_PLACES) {
            return MathResult.Failure(MathError.NumericalError(NumericalErrorKind.PRECISION_LIMIT))
        }
        val mc = workContext(context)
        val availablePrec = minOf(mc.precision, MathConstants.PI_MAX_SIGNIFICANT_DIGITS)
        val piMc = MathContext(availablePrec, RoundingMode.HALF_EVEN)
        val raw = MathConstants.pi(piMc)
        val err = ApproxDecimal.halfUlp(raw, availablePrec)
        return ApproxDecimal.ofWorking(
            raw = raw,
            absError = err,
            targetPrecision = target,
            workingPrecision = availablePrec,
            budget = context.budget,
            provenance = Provenance.approximate(ApproxReason.IRRATIONAL_RESULT, availablePrec),
        )
    }

    fun e(context: ExecutionContext = ExecutionContext()): MathResult<ApproxDecimal> {
        context.checkpoint()?.let { return MathResult.Failure(it) }
        val mc = workContext(context)
        val raw = MathConstants.e(mc, context)
            ?: return context.checkpoint()?.let { MathResult.Failure(it) }
                ?: MathResult.Failure(MathError.NumericalError(NumericalErrorKind.NON_CONVERGENCE))
        val err = ApproxDecimal.halfUlp(raw, mc.precision)
        return ApproxDecimal.ofWorking(
            raw = raw,
            absError = err,
            targetPrecision = context.budget.decimalPrecision,
            workingPrecision = mc.precision,
            budget = context.budget,
            provenance = Provenance.approximate(ApproxReason.IRRATIONAL_RESULT, mc.precision),
        )
    }

    fun sqrt(x: NumericValue, context: ExecutionContext = ExecutionContext()): MathResult<NumericValue> {
        context.checkpoint()?.let { return MathResult.Failure(it) }
        if (x is ExactNumber) {
            if (x.signum < 0) return MathResult.Failure(MathError.DomainError(DomainErrorKind.NEGATIVE_EVEN_ROOT))
            if (x.signum == 0) return MathResult.Success(ExactInteger.ZERO)
            val rNum = BigDecimalMath.integerNthRootExact(x.numerator, 2, context)
            context.checkpoint()?.let { return MathResult.Failure(it) }
            if (rNum != null) {
                if (x.isInteger) return MathResult.Success(ExactInteger.of(rNum))
                val rDen = BigDecimalMath.integerNthRootExact(x.denominator, 2, context)
                context.checkpoint()?.let { return MathResult.Failure(it) }
                if (rDen != null) return MathResult.Success(ExactNumber.of(rNum, rDen))
            }
        } else if (x is ApproxDecimal) {
            if (x.signum < 0) return MathResult.Failure(MathError.DomainError(DomainErrorKind.NEGATIVE_EVEN_ROOT))
            if (x.signum == 0) {
                val errZero = if (x.absError.signum() == 0) {
                    BigDecimal.ZERO
                } else {
                    BigDecimalMath.sqrt(x.absError, ApproxDecimal.ERROR_MC, context) ?: x.absError
                }
                return ApproxDecimal.ofWorking(
                    BigDecimal.ZERO, errZero, context.budget.decimalPrecision, context.workingPrecision, context.budget, x.provenance,
                )
            }
        }

        val workMc = workContext(context)
        val (bd, errX) = x.toBigDecimalWithError(workMc)
        val root = BigDecimalMath.sqrt(bd, workMc, context)
            ?: return context.checkpoint()?.let { MathResult.Failure(it) }
                ?: MathResult.Failure(MathError.NumericalError(NumericalErrorKind.NON_CONVERGENCE))
        val errMc = ApproxDecimal.ERROR_MC
        val propErr = if (errX.signum() == 0) {
            BigDecimal.ZERO
        } else {
            val xMin = bd.subtract(errX, MathContext(8, RoundingMode.FLOOR))
            if (xMin.signum() <= 0) {
                BigDecimalMath.sqrt(errX, errMc, context) ?: errX
            } else {
                val denom = TWO.multiply(BigDecimalMath.sqrt(xMin, MathContext(8, RoundingMode.FLOOR), context) ?: root, MathContext(8, RoundingMode.FLOOR))
                errX.divide(denom, errMc)
            }
        }
        val totalErr = propErr.add(TWO.multiply(ApproxDecimal.halfUlp(root, workMc.precision), errMc), errMc)
        return ApproxDecimal.ofWorking(
            raw = root,
            absError = totalErr,
            targetPrecision = context.budget.decimalPrecision,
            workingPrecision = workMc.precision,
            budget = context.budget,
            provenance = approxProvenanceFor(x, context),
        )
    }

    fun cbrt(x: NumericValue, context: ExecutionContext = ExecutionContext()): MathResult<NumericValue> {
        context.checkpoint()?.let { return MathResult.Failure(it) }
        if (x is ExactNumber) {
            if (x.signum == 0) return MathResult.Success(ExactInteger.ZERO)
            val neg = x.signum < 0
            val rNum = BigDecimalMath.integerNthRootExact(x.numerator.abs(), 3, context)
            context.checkpoint()?.let { return MathResult.Failure(it) }
            if (rNum != null) {
                val signedNum = if (neg) rNum.negate() else rNum
                if (x.isInteger) return MathResult.Success(ExactInteger.of(signedNum))
                val rDen = BigDecimalMath.integerNthRootExact(x.denominator, 3, context)
                context.checkpoint()?.let { return MathResult.Failure(it) }
                if (rDen != null) return MathResult.Success(ExactNumber.of(signedNum, rDen))
            }
        } else if (x is ApproxDecimal && x.signum == 0) {
            val errZero = if (x.absError.signum() == 0) {
                BigDecimal.ZERO
            } else {
                BigDecimalMath.cbrt(x.absError, ApproxDecimal.ERROR_MC, context) ?: x.absError
            }
            return ApproxDecimal.ofWorking(
                BigDecimal.ZERO, errZero, context.budget.decimalPrecision, context.workingPrecision, context.budget, x.provenance,
            )
        }

        val workMc = workContext(context)
        val (bd, errX) = x.toBigDecimalWithError(workMc)
        val root = BigDecimalMath.cbrt(bd, workMc, context)
            ?: return context.checkpoint()?.let { MathResult.Failure(it) }
                ?: MathResult.Failure(MathError.NumericalError(NumericalErrorKind.NON_CONVERGENCE))
        val errMc = ApproxDecimal.ERROR_MC
        val propErr = if (errX.signum() == 0) {
            BigDecimal.ZERO
        } else {
            val absMin = bd.abs().subtract(errX, MathContext(8, RoundingMode.FLOOR))
            if (absMin.signum() <= 0) {
                BigDecimalMath.cbrt(errX, errMc, context) ?: errX
            } else {
                val rMin = BigDecimalMath.cbrt(absMin, MathContext(8, RoundingMode.FLOOR), context) ?: root.abs()
                val denom = THREE.multiply(rMin.multiply(rMin, MathContext(8, RoundingMode.FLOOR)), MathContext(8, RoundingMode.FLOOR))
                errX.divide(denom, errMc)
            }
        }
        val totalErr = propErr.add(TWO.multiply(ApproxDecimal.halfUlp(root, workMc.precision), errMc), errMc)
        return ApproxDecimal.ofWorking(
            raw = root,
            absError = totalErr,
            targetPrecision = context.budget.decimalPrecision,
            workingPrecision = workMc.precision,
            budget = context.budget,
            provenance = approxProvenanceFor(x, context),
        )
    }

    fun exp(x: NumericValue, context: ExecutionContext = ExecutionContext()): MathResult<NumericValue> {
        context.checkpoint()?.let { return MathResult.Failure(it) }
        if (x is ExactInteger && x.signum == 0) return MathResult.Success(ExactInteger.ONE)

        val workMc = workContext(context)
        val (bd, errX) = x.toBigDecimalWithError(workMc)
        val errMc = ApproxDecimal.ERROR_MC
        if (bd.signum() == 0) {
            val propErr = if (errX.compareTo(BigDecimal.ONE) > 0) TEN else THREE.multiply(errX, errMc)
            return ApproxDecimal.ofWorking(
                BigDecimal.ONE, propErr, context.budget.decimalPrecision, workMc.precision, context.budget, approxProvenanceFor(x, context),
            )
        }

        // Controllo preventivo di overflow/underflow rispetto a maxAbsExponent.
        val maxArg = BigDecimal.valueOf(context.budget.maxAbsExponent.toLong())
            .multiply(MathConstants.LN10_130.round(MathContext.DECIMAL64))
        if (bd.compareTo(maxArg) > 0) {
            return MathResult.Failure(MathError.NumericalError(NumericalErrorKind.OVERFLOW))
        }
        if (bd.compareTo(maxArg.negate()) < 0) {
            return MathResult.Failure(MathError.NumericalError(NumericalErrorKind.UNDERFLOW))
        }

        val res = BigDecimalMath.exp(bd, workMc, context)
            ?: return context.checkpoint()?.let { MathResult.Failure(it) }
                ?: MathResult.Failure(MathError.NumericalError(NumericalErrorKind.NON_CONVERGENCE))
        val propErr = if (errX.signum() == 0) {
            BigDecimal.ZERO
        } else if (errX.compareTo(BigDecimal.ONE) > 0) {
            res.abs().multiply(TEN, errMc)
        } else {
            THREE.multiply(res.abs(), errMc).multiply(errX, errMc)
        }
        val totalErr = propErr.add(TWO.multiply(ApproxDecimal.halfUlp(res, workMc.precision), errMc), errMc)
        return ApproxDecimal.ofWorking(
            raw = res,
            absError = totalErr,
            targetPrecision = context.budget.decimalPrecision,
            workingPrecision = workMc.precision,
            budget = context.budget,
            provenance = approxProvenanceFor(x, context),
        )
    }

    fun ln(x: NumericValue, context: ExecutionContext = ExecutionContext()): MathResult<NumericValue> {
        context.checkpoint()?.let { return MathResult.Failure(it) }
        if (x is ExactNumber) {
            if (x.signum <= 0) return MathResult.Failure(MathError.DomainError(DomainErrorKind.NON_POSITIVE_LOGARITHM))
            if (x == ExactInteger.ONE) return MathResult.Success(ExactInteger.ZERO)
        } else if (x is ApproxDecimal) {
            if (x.signum <= 0) return MathResult.Failure(MathError.DomainError(DomainErrorKind.NON_POSITIVE_LOGARITHM))
        }

        val workMc = workContext(context)
        val (bd, errX) = x.toBigDecimalWithError(workMc)
        val xMin = bd.subtract(errX, MathContext(8, RoundingMode.FLOOR))
        if (xMin.signum() <= 0) {
            context.noteRequiredWorkingPrecision(workMc.precision + 64)
            return MathResult.Failure(MathError.NumericalError(NumericalErrorKind.PRECISION_LIMIT))
        }
        val res = BigDecimalMath.ln(bd, workMc, context)
            ?: return context.checkpoint()?.let { MathResult.Failure(it) }
                ?: MathResult.Failure(MathError.NumericalError(NumericalErrorKind.NON_CONVERGENCE))
        val errMc = ApproxDecimal.ERROR_MC
        val propErr = if (errX.signum() == 0) BigDecimal.ZERO else errX.divide(xMin, errMc)
        val totalErr = propErr.add(TWO.multiply(ApproxDecimal.halfUlp(res, workMc.precision), errMc), errMc)
        return ApproxDecimal.ofWorking(
            raw = res,
            absError = totalErr,
            targetPrecision = context.budget.decimalPrecision,
            workingPrecision = workMc.precision,
            budget = context.budget,
            provenance = approxProvenanceFor(x, context),
        )
    }

    fun log10(x: NumericValue, context: ExecutionContext = ExecutionContext()): MathResult<NumericValue> {
        context.checkpoint()?.let { return MathResult.Failure(it) }
        if (x is ExactNumber) {
            if (x.signum <= 0) return MathResult.Failure(MathError.DomainError(DomainErrorKind.NON_POSITIVE_LOGARITHM))
            exactPowerOfTenExponent(x)?.let { k -> return MathResult.Success(ExactInteger.of(k.toLong())) }
        } else if (x is ApproxDecimal) {
            if (x.signum <= 0) return MathResult.Failure(MathError.DomainError(DomainErrorKind.NON_POSITIVE_LOGARITHM))
        }

        val workMc = workContext(context)
        val (bd, errX) = x.toBigDecimalWithError(workMc)
        val xMin = bd.subtract(errX, MathContext(8, RoundingMode.FLOOR))
        if (xMin.signum() <= 0) {
            context.noteRequiredWorkingPrecision(workMc.precision + 64)
            return MathResult.Failure(MathError.NumericalError(NumericalErrorKind.PRECISION_LIMIT))
        }
        val lnVal = BigDecimalMath.ln(bd, workMc, context)
            ?: return context.checkpoint()?.let { MathResult.Failure(it) }
                ?: MathResult.Failure(MathError.NumericalError(NumericalErrorKind.NON_CONVERGENCE))
        val ln10 = MathConstants.ln10(workMc, context)
            ?: return context.checkpoint()?.let { MathResult.Failure(it) }
                ?: MathResult.Failure(MathError.NumericalError(NumericalErrorKind.NON_CONVERGENCE))
        val res = lnVal.divide(ln10, workMc)
        val errMc = ApproxDecimal.ERROR_MC
        val propErr = if (errX.signum() == 0) {
            BigDecimal.ZERO
        } else {
            errX.divide(xMin.multiply(BigDecimal("2.3"), MathContext(8, RoundingMode.FLOOR)), errMc)
        }
        val totalErr = propErr.add(TWO.multiply(ApproxDecimal.halfUlp(res, workMc.precision), errMc), errMc)
        return ApproxDecimal.ofWorking(
            raw = res,
            absError = totalErr,
            targetPrecision = context.budget.decimalPrecision,
            workingPrecision = workMc.precision,
            budget = context.budget,
            provenance = approxProvenanceFor(x, context),
        )
    }

    fun sin(
        x: NumericValue,
        unit: AngleUnit = AngleUnit.RADIANS,
        context: ExecutionContext = ExecutionContext(),
    ): MathResult<NumericValue> = trigEval("sin", x, unit, context)

    fun cos(
        x: NumericValue,
        unit: AngleUnit = AngleUnit.RADIANS,
        context: ExecutionContext = ExecutionContext(),
    ): MathResult<NumericValue> = trigEval("cos", x, unit, context)

    fun tan(
        x: NumericValue,
        unit: AngleUnit = AngleUnit.RADIANS,
        context: ExecutionContext = ExecutionContext(),
    ): MathResult<NumericValue> = trigEval("tan", x, unit, context)

    /**
     * Valutazione esatta B2 per `sin`, `cos`, `tan` di un multiplo razionale esplicito `k * π`
     * in radianti. Restituisce `null` se il valore è irrazionale (e va calcolato numericamente).
     */
    fun exactTrigOfRationalMultipleOfPi(
        fn: String,
        k: ExactNumber,
        context: ExecutionContext,
    ): MathResult<NumericValue>? {
        val degRes = ExactArithmetic.multiply(k, DEG_180, context)
        if (degRes is MathResult.Failure) return degRes
        val deg = (degRes as MathResult.Success).value
        return exactTrigDegrees(fn, deg, context)
    }

    fun asin(
        x: NumericValue,
        unit: AngleUnit = AngleUnit.RADIANS,
        context: ExecutionContext = ExecutionContext(),
    ): MathResult<NumericValue> {
        context.checkpoint()?.let { return MathResult.Failure(it) }
        if (x is ExactNumber) {
            if (x < ExactInteger.MINUS_ONE || x > ExactInteger.ONE) {
                return MathResult.Failure(MathError.DomainError(DomainErrorKind.TRIG_OUT_OF_DOMAIN))
            }
            if (unit == AngleUnit.RADIANS && x.signum == 0) return MathResult.Success(ExactInteger.ZERO)
            if (unit == AngleUnit.DEGREES) {
                exactAsinDegrees(x)?.let { return MathResult.Success(it) }
            }
        }

        val workMc = workContext(context)
        val (bd, errX) = x.toBigDecimalWithError(workMc)
        if (bd.abs().compareTo(BigDecimal.ONE) > 0) {
            return MathResult.Failure(MathError.DomainError(DomainErrorKind.TRIG_OUT_OF_DOMAIN))
        }

        val rad = when {
            bd.compareTo(BigDecimal.ONE) == 0 -> MathConstants.halfPi(workMc)
            bd.compareTo(BigDecimal.ONE.negate()) == 0 -> MathConstants.halfPi(workMc).negate()
            bd.signum() == 0 -> BigDecimal.ZERO
            else -> {
                val oneMinusX2 = BigDecimal.ONE.subtract(bd.multiply(bd, workMc), workMc)
                val denom = BigDecimalMath.sqrt(oneMinusX2, workMc, context)
                    ?: return context.checkpoint()?.let { MathResult.Failure(it) }
                        ?: MathResult.Failure(MathError.NumericalError(NumericalErrorKind.NON_CONVERGENCE))
                val arg = bd.divide(denom, workMc)
                BigDecimalMath.atan(arg, workMc, context)
                    ?: return context.checkpoint()?.let { MathResult.Failure(it) }
                        ?: MathResult.Failure(MathError.NumericalError(NumericalErrorKind.NON_CONVERGENCE))
            }
        }

        val out = convertFromRadians(rad, unit, workMc)
        val totalErr = inverseTrigError(bd, errX, out, unit, workMc, context)
        return ApproxDecimal.ofWorking(
            raw = out,
            absError = totalErr,
            targetPrecision = context.budget.decimalPrecision,
            workingPrecision = workMc.precision,
            budget = context.budget,
            provenance = approxProvenanceFor(x, context),
        )
    }

    fun acos(
        x: NumericValue,
        unit: AngleUnit = AngleUnit.RADIANS,
        context: ExecutionContext = ExecutionContext(),
    ): MathResult<NumericValue> {
        context.checkpoint()?.let { return MathResult.Failure(it) }
        if (x is ExactNumber) {
            if (x < ExactInteger.MINUS_ONE || x > ExactInteger.ONE) {
                return MathResult.Failure(MathError.DomainError(DomainErrorKind.TRIG_OUT_OF_DOMAIN))
            }
            if (unit == AngleUnit.RADIANS && x == ExactInteger.ONE) return MathResult.Success(ExactInteger.ZERO)
            if (unit == AngleUnit.DEGREES) {
                exactAcosDegrees(x)?.let { return MathResult.Success(it) }
            }
        }

        val workMc = workContext(context)
        val (bd, errX) = x.toBigDecimalWithError(workMc)
        if (bd.abs().compareTo(BigDecimal.ONE) > 0) {
            return MathResult.Failure(MathError.DomainError(DomainErrorKind.TRIG_OUT_OF_DOMAIN))
        }

        val rad = when {
            bd.compareTo(BigDecimal.ONE) == 0 -> BigDecimal.ZERO
            bd.compareTo(BigDecimal.ONE.negate()) == 0 -> MathConstants.pi(workMc)
            bd.signum() == 0 -> MathConstants.halfPi(workMc)
            else -> {
                // acos(x) = 2 * atan(sqrt((1 - x) / (1 + x))): numericamente stabile anche vicino a x = 1.
                val ratio = BigDecimal.ONE.subtract(bd, workMc)
                    .divide(BigDecimal.ONE.add(bd, workMc), workMc)
                val root = BigDecimalMath.sqrt(ratio, workMc, context)
                    ?: return context.checkpoint()?.let { MathResult.Failure(it) }
                        ?: MathResult.Failure(MathError.NumericalError(NumericalErrorKind.NON_CONVERGENCE))
                val at = BigDecimalMath.atan(root, workMc, context)
                    ?: return context.checkpoint()?.let { MathResult.Failure(it) }
                        ?: MathResult.Failure(MathError.NumericalError(NumericalErrorKind.NON_CONVERGENCE))
                MathConstants.TWO.multiply(at, workMc)
            }
        }

        val out = convertFromRadians(rad, unit, workMc)
        val totalErr = inverseTrigError(bd, errX, out, unit, workMc, context)
        return ApproxDecimal.ofWorking(
            raw = out,
            absError = totalErr,
            targetPrecision = context.budget.decimalPrecision,
            workingPrecision = workMc.precision,
            budget = context.budget,
            provenance = approxProvenanceFor(x, context),
        )
    }

    fun atan(
        x: NumericValue,
        unit: AngleUnit = AngleUnit.RADIANS,
        context: ExecutionContext = ExecutionContext(),
    ): MathResult<NumericValue> {
        context.checkpoint()?.let { return MathResult.Failure(it) }
        if (x is ExactNumber) {
            if (x.signum == 0) return MathResult.Success(ExactInteger.ZERO)
            if (unit == AngleUnit.DEGREES) {
                if (x == ExactInteger.ONE) return MathResult.Success(ExactInteger.of(45L))
                if (x == ExactInteger.MINUS_ONE) return MathResult.Success(ExactInteger.of(-45L))
            }
        }

        val workMc = workContext(context)
        val (bd, errX) = x.toBigDecimalWithError(workMc)
        val rad = BigDecimalMath.atan(bd, workMc, context)
            ?: return context.checkpoint()?.let { MathResult.Failure(it) }
                ?: MathResult.Failure(MathError.NumericalError(NumericalErrorKind.NON_CONVERGENCE))

        val out = convertFromRadians(rad, unit, workMc)
        val errMc = ApproxDecimal.ERROR_MC
        val propRad = if (errX.signum() == 0) {
            BigDecimal.ZERO
        } else {
            val xMin = bd.abs().subtract(errX, MathContext(8, RoundingMode.FLOOR)).max(BigDecimal.ZERO)
            val denom = BigDecimal.ONE.add(xMin.multiply(xMin, MathContext(8, RoundingMode.FLOOR)), MathContext(8, RoundingMode.FLOOR))
            errX.divide(denom, errMc)
        }
        val propOut = if (unit == AngleUnit.DEGREES) propRad.multiply(RAD_TO_DEG_UPPER, errMc) else propRad
        val totalErr = propOut.add(TWO.multiply(ApproxDecimal.halfUlp(out, workMc.precision), errMc), errMc)
        return ApproxDecimal.ofWorking(
            raw = out,
            absError = totalErr,
            targetPrecision = context.budget.decimalPrecision,
            workingPrecision = workMc.precision,
            budget = context.budget,
            provenance = approxProvenanceFor(x, context),
        )
    }

    private fun inverseTrigError(
        x: BigDecimal,
        errX: BigDecimal,
        out: BigDecimal,
        unit: AngleUnit,
        workMc: MathContext,
        context: ExecutionContext,
    ): BigDecimal {
        val errMc = ApproxDecimal.ERROR_MC
        val propRad = if (errX.signum() == 0) {
            BigDecimal.ZERO
        } else {
            val maxAbs = x.abs().add(errX, errMc)
            val margin = BigDecimal.ONE.subtract(maxAbs.multiply(maxAbs, errMc), MathContext(8, RoundingMode.FLOOR))
            if (margin.signum() <= 0) {
                BigDecimalMath.sqrt(TWO.multiply(errX, errMc), errMc, context) ?: errX
            } else {
                val denom = BigDecimalMath.sqrt(margin, MathContext(8, RoundingMode.FLOOR), context) ?: BigDecimal.ONE
                errX.divide(denom, errMc)
            }
        }
        val propOut = if (unit == AngleUnit.DEGREES) propRad.multiply(RAD_TO_DEG_UPPER, errMc) else propRad
        return propOut.add(TWO.multiply(ApproxDecimal.halfUlp(out, workMc.precision), errMc), errMc)
    }

    private val TRIG_MAX_EXACT_INT: BigInteger = BigInteger.TEN.pow(200)

    /**
     * Verifica che l'argomento [x] rientri nei limiti trigonometrici applicabili per [fn] in [unit]
     * (confronto esatto per [ExactNumber] senza conversioni preventive a [BigDecimal], e controllo
     * di perdita di fase per [ApproxDecimal] grandi sia in radianti sia in gradi).
     * Restituisce `null` se l'argomento è valido entro i limiti, altrimenti l'errore strutturato.
     */
    fun checkTrigRange(
        fn: String,
        x: NumericValue,
        unit: AngleUnit,
        context: ExecutionContext = ExecutionContext(),
    ): MathError? {
        context.checkpoint()?.let { return it }
        return when (unit) {
            AngleUnit.RADIANS -> {
                val exceeds = when (x) {
                    is ExactInteger -> x.value.abs().compareTo(TRIG_MAX_EXACT_INT) > 0
                    is ExactRational -> x.numerator.abs().compareTo(TRIG_MAX_EXACT_INT.multiply(x.denominator)) > 0
                    is ApproxDecimal -> x.value.abs().compareTo(MathConstants.TRIG_MAX_ABS_RAD) > 0
                }
                if (exceeds) {
                    return MathError.TrigArgumentRangeExceeded(
                        limit = MathConstants.TRIG_MAX_LIMIT_LABEL,
                        functionName = fn,
                        argumentValue = formatCompactTrigArg(x),
                    )
                }
                // Un ApproxDecimal con esponente >= effectiveDigits - 2 non conserva cifre di fase
                // affidabili modulo pi/2: restituire PRECISION_LIMIT invece di rumore numerico.
                if (x is ApproxDecimal && x.signum != 0) {
                    val exp = ApproxDecimal.scientificExponent(x.value)
                    val eff = x.effectiveDigits
                    if (exp >= eff - 2) {
                        return MathError.NumericalError(NumericalErrorKind.PRECISION_LIMIT)
                    }
                }
                null
            }

            AngleUnit.DEGREES -> {
                if (x is ApproxDecimal && x.signum != 0) {
                    val exp = ApproxDecimal.scientificExponent(x.value)
                    val eff = x.effectiveDigits
                    if (exp >= eff - 2) {
                        return MathError.NumericalError(NumericalErrorKind.PRECISION_LIMIT)
                    }
                }
                null
            }
        }
    }

    private fun formatCompactTrigArg(x: NumericValue): String {
        val mc = MathContext(10, RoundingMode.HALF_UP)
        val raw = when (x) {
            is ExactInteger -> BigDecimal(x.value).round(mc)
            is ExactRational -> BigDecimal(x.numerator).divide(BigDecimal(x.denominator), mc)
            is ApproxDecimal -> x.value.round(mc)
        }
        val stripped = ApproxDecimal.stripTrailingZerosSafe(raw)
        // Se x supera di pochissimo 1e200 (es. 10^200 + 1), l'arrotondamento a 10 cifre darebbe
        // "1E+200": segnaliamo esplicitamente che supera il limite.
        if (stripped.abs().compareTo(MathConstants.TRIG_MAX_ABS_RAD) == 0) {
            val lim = MathConstants.TRIG_MAX_LIMIT_LABEL
            return if (stripped.signum() < 0) "<-$lim" else ">$lim"
        }
        return stripped.toString()
    }

    private fun trigEval(
        fn: String,
        x: NumericValue,
        unit: AngleUnit,
        context: ExecutionContext,
    ): MathResult<NumericValue> {
        context.checkpoint()?.let { return MathResult.Failure(it) }
        val workMc = workContext(context)

        if (unit == AngleUnit.DEGREES) {
            if (x is ExactNumber) {
                exactTrigDegrees(fn, x, context)?.let { return it }
            }
            checkTrigRange(fn, x, unit, context)?.let { return MathResult.Failure(it) }
            return trigDegrees(fn, x, workMc, context)
        }

        // RADIANS
        if (x is ExactNumber && x.signum == 0) {
            return when (fn) {
                "sin", "tan" -> MathResult.Success(ExactInteger.ZERO)
                "cos" -> MathResult.Success(ExactInteger.ONE)
                else -> error("Funzione non prevista: $fn")
            }
        }

        checkTrigRange(fn, x, unit, context)?.let { return MathResult.Failure(it) }
        val initialPiDigits = maxOf(MathConstants.PI_DIGITS, workMc.precision + 256)
            .coerceAtMost(MathConstants.PI_MAX_SIGNIFICANT_DIGITS)
        val (bd, errRad) = x.toBigDecimalWithError(MathContext(initialPiDigits, RoundingMode.HALF_EVEN))
        return trigRadians(fn, bd, errRad, approxProvenanceFor(x, context), context)
    }

    /**
     * Riduzione in gradi prima della conversione in radianti (Audit Incarico 013 Difetto 2):
     * porta l'angolo in `[-45°, +45°]` con quadrante `q90 ∈ {0, 1, 2, 3}` evitando qualsiasi
     * perdita di cifre vicino a multipli di 90°/180°/270°/360°, e propaga esplicitamente
     * errori di resto, conversione `remDeg * π / 180` e serie.
     */
    private fun trigDegrees(
        fn: String,
        x: NumericValue,
        workMc: MathContext,
        context: ExecutionContext,
    ): MathResult<NumericValue> {
        val errMc = ApproxDecimal.ERROR_MC
        val quad: Int
        val remBd: BigDecimal
        val errRemDeg: BigDecimal

        if (x is ExactNumber) {
            val m = when (val modRes = ExactArithmetic.mod(x, DEG_360, context)) {
                is MathResult.Failure -> return modRes
                is MathResult.Success -> modRes.value
            }
            val (q90, offset) = when {
                m <= DEG_45 -> Pair(0, ExactInteger.ZERO)
                m <= DEG_135 -> Pair(1, DEG_90)
                m <= DEG_225 -> Pair(2, DEG_180)
                m <= DEG_315 -> Pair(3, DEG_270)
                else -> Pair(0, DEG_360)
            }
            quad = q90
            val remExact = if (offset.signum == 0) {
                m
            } else {
                when (val subRes = ExactArithmetic.subtract(m, offset, context)) {
                    is MathResult.Failure -> return subRes
                    is MathResult.Success -> subRes.value
                }
            }
            val pair = remExact.toBigDecimalWithError(workMc)
            remBd = pair.first
            errRemDeg = pair.second
        } else {
            val (bd, errX) = x.toBigDecimalWithError(workMc)
            val q90Bd = bd.divide(NINETY, workMc).setScale(0, RoundingMode.HALF_EVEN)
            quad = q90Bd.toBigInteger().mod(FOUR_BIG).toInt()
            val qMul90 = q90Bd.multiply(NINETY, workMc)
            remBd = bd.subtract(qMul90, workMc)
            errRemDeg = errX
                .add(ApproxDecimal.halfUlp(qMul90, workMc.precision), errMc)
                .add(ApproxDecimal.halfUlp(remBd, workMc.precision), errMc)
        }

        // Conversione in radianti con propagazione completa di tutti e 3 gli arrotondamenti:
        // pi(workMc), remBd * pi, (remBd * pi) / 180.
        val piVal = MathConstants.pi(workMc)
        val piErr = ApproxDecimal.halfUlp(piVal, workMc.precision)
        val prod = remBd.multiply(piVal, workMc)
        val prodErr = remBd.abs().multiply(piErr, errMc)
            .add(piVal.abs().multiply(errRemDeg, errMc), errMc)
            .add(errRemDeg.multiply(piErr, errMc), errMc)
            .add(ApproxDecimal.halfUlp(prod, workMc.precision), errMc)
        val r = prod.divide(MathConstants.ONE_EIGHTY, workMc)
        val errR = prodErr.divide(MathConstants.ONE_EIGHTY, errMc)
            .add(ApproxDecimal.halfUlp(r, workMc.precision), errMc)

        return evalReducedTrig(
            fn = fn,
            r = r,
            quad = quad,
            baseTrigErr = errR,
            workMc = workMc,
            provenance = approxProvenanceFor(x, context),
            context = context,
        )
    }

    private fun trigRadians(
        fn: String,
        xRad: BigDecimal,
        inputErrRad: BigDecimal,
        provenance: Provenance,
        context: ExecutionContext,
    ): MathResult<NumericValue> {
        val workMc = workContext(context)
        val maxTrigPiDigits = minOf(
            context.budget.maxAdaptiveWorkingPrecision + 256,
            MathConstants.PI_MAX_SIGNIFICANT_DIGITS,
        )
        var piDigitsUsed = if (workMc.precision + 256 <= MathConstants.PI_DIGITS) {
            MathConstants.PI_DIGITS
        } else {
            minOf(maxTrigPiDigits, workMc.precision + 256)
        }
        var mcPi = MathContext(piDigitsUsed, RoundingMode.HALF_EVEN)
        var halfPi = MathConstants.halfPi(mcPi)

        var qBd = xRad.divide(halfPi, mcPi).setScale(0, RoundingMode.HALF_EVEN)
        var q = qBd.toBigInteger()
        var r = xRad.subtract(BigDecimal(q).multiply(halfPi, mcPi), mcPi)

        var intDigits = if (q.signum() == 0) 0 else q.abs().toString().length
        var cancelDigits = if (r.signum() == 0) 0 else maxOf(0, -ApproxDecimal.scientificExponent(r))
        var remainingDigits = piDigitsUsed - intDigits - cancelDigits

        // Precisione adattiva: in caso di cancellazione severa entro 1e200, attinge alla risorsa
        // offline pi_100000.txt (fino al tetto adattivo di 5.000 cifre di lavoro + margine quoziente)
        // senza modificare il limite 1e200 né rimuovere PRECISION_LIMIT.
        if (remainingDigits < workMc.precision + 8) {
            val adaptiveDigits = minOf(maxTrigPiDigits, intDigits + cancelDigits + workMc.precision + 32)
            if (adaptiveDigits > piDigitsUsed && adaptiveDigits <= MathConstants.PI_MAX_SIGNIFICANT_DIGITS) {
                piDigitsUsed = adaptiveDigits
                mcPi = MathContext(piDigitsUsed, RoundingMode.HALF_EVEN)
                halfPi = MathConstants.halfPi(mcPi)
                qBd = xRad.divide(halfPi, mcPi).setScale(0, RoundingMode.HALF_EVEN)
                q = qBd.toBigInteger()
                r = xRad.subtract(BigDecimal(q).multiply(halfPi, mcPi), mcPi)
                intDigits = if (q.signum() == 0) 0 else q.abs().toString().length
                cancelDigits = if (r.signum() == 0) 0 else maxOf(0, -ApproxDecimal.scientificExponent(r))
                remainingDigits = piDigitsUsed - intDigits - cancelDigits
            }
        }

        context.trace?.let { recorder ->
            val rCompact = ApproxDecimal.stripTrailingZerosSafe(r.round(MathContext(10, RoundingMode.HALF_UP))).toString()
            recorder.pendingTrigReduction = io.github.otrynosys.calcolatrice.kernel.TrigReductionInfo(
                piDigits = piDigitsUsed,
                quotientDigits = intDigits,
                reducedArgument = rCompact,
                remainingReliableDigits = remainingDigits,
                angleUnit = AngleUnit.RADIANS,
            )
        }
        if (remainingDigits < workMc.precision + 8) {
            return MathResult.Failure(MathError.NumericalError(NumericalErrorKind.PRECISION_LIMIT))
        }

        val errMc = ApproxDecimal.ERROR_MC
        // Bound conservativo per q != 0: include |q| * halfUlp(pi/2, piDigitsUsed) + arrotondamenti
        // di q * halfPi e xRad - q * halfPi (<= 10 * 10^(intDigits - piDigitsUsed)).
        val reductionErr = if (q.signum() == 0) {
            BigDecimal.ZERO
        } else {
            TEN.scaleByPowerOfTen(intDigits - piDigitsUsed)
        }
        val rRounded = r.round(workMc)
        val rRoundErr = if (rRounded.compareTo(r) == 0) BigDecimal.ZERO else ApproxDecimal.halfUlp(rRounded, workMc.precision)
        val baseTrigErr = inputErrRad
            .add(reductionErr, errMc)
            .add(rRoundErr, errMc)

        return evalReducedTrig(
            fn = fn,
            r = rRounded,
            quad = q.mod(FOUR_BIG).toInt(),
            baseTrigErr = baseTrigErr,
            workMc = workMc,
            provenance = provenance,
            context = context,
        )
    }

    /**
     * Valuta `sin`/`cos`/`tan` su un argomento ridotto `|r| <= pi/4` con quadrante `quad ∈ {0..3}`
     * e somma gli errori di riduzione/conversione, serie di Taylor/halving e arrotondamento finale.
     */
    private fun evalReducedTrig(
        fn: String,
        r: BigDecimal,
        quad: Int,
        baseTrigErr: BigDecimal,
        workMc: MathContext,
        provenance: Provenance,
        context: ExecutionContext,
    ): MathResult<NumericValue> {
        val (sinR, cosR) = BigDecimalMath.sinCosReduced(r, workMc, context)
            ?: return context.checkpoint()?.let { MathResult.Failure(it) }
                ?: MathResult.Failure(MathError.NumericalError(NumericalErrorKind.NON_CONVERGENCE))

        val sinVal = when (quad) {
            0 -> sinR
            1 -> cosR
            2 -> sinR.negate()
            else -> cosR.negate()
        }
        val cosVal = when (quad) {
            0 -> cosR
            1 -> sinR.negate()
            2 -> cosR.negate()
            else -> sinR
        }

        val errMc = ApproxDecimal.ERROR_MC
        val out: BigDecimal
        val totalErr: BigDecimal
        when (fn) {
            "sin" -> {
                out = sinVal
                totalErr = baseTrigErr.add(TWO.multiply(ApproxDecimal.halfUlp(out, workMc.precision), errMc), errMc)
            }
            "cos" -> {
                out = cosVal
                totalErr = baseTrigErr.add(TWO.multiply(ApproxDecimal.halfUlp(out, workMc.precision), errMc), errMc)
            }
            "tan" -> {
                if (cosVal.compareTo(BigDecimal.ZERO) == 0) {
                    return MathResult.Failure(MathError.DomainError(DomainErrorKind.TRIG_OUT_OF_DOMAIN))
                }
                val sinErr = baseTrigErr.add(TWO.multiply(ApproxDecimal.halfUlp(sinVal, workMc.precision), errMc), errMc)
                val cosErr = baseTrigErr.add(TWO.multiply(ApproxDecimal.halfUlp(cosVal, workMc.precision), errMc), errMc)
                val cosMin = cosVal.abs().subtract(cosErr, MathContext(8, RoundingMode.FLOOR))
                if (cosMin.signum() <= 0) {
                    context.noteRequiredWorkingPrecision(workMc.precision + 64)
                    return MathResult.Failure(MathError.NumericalError(NumericalErrorKind.PRECISION_LIMIT))
                }
                out = sinVal.divide(cosVal, workMc)
                val numErr = sinErr.add(out.abs().multiply(cosErr, errMc), errMc)
                totalErr = numErr.divide(cosMin, errMc).add(ApproxDecimal.halfUlp(out, workMc.precision), errMc)
            }
            else -> error("Funzione non prevista: $fn")
        }
        return ApproxDecimal.ofWorking(
            raw = out,
            absError = totalErr,
            targetPrecision = context.budget.decimalPrecision,
            workingPrecision = workMc.precision,
            budget = context.budget,
            provenance = provenance,
        )
    }

    /** Tabella esatta in gradi (v2.5 §7.4, teorema di Niven). Restituisce `null` se irrazionale. */
    private fun exactTrigDegrees(
        fn: String,
        deg: ExactNumber,
        context: ExecutionContext,
    ): MathResult<NumericValue>? {
        val modRes = ExactArithmetic.mod(deg, DEG_360, context)
        if (modRes is MathResult.Failure) return modRes
        val m = (modRes as MathResult.Success).value
        if (m !is ExactInteger) return null
        val d = m.value.toInt()
        return when (fn) {
            "sin" -> when (d) {
                0, 180 -> MathResult.Success(ExactInteger.ZERO)
                30, 150 -> MathResult.Success(ExactNumber.of(1, 2))
                90 -> MathResult.Success(ExactInteger.ONE)
                210, 330 -> MathResult.Success(ExactNumber.of(-1, 2))
                270 -> MathResult.Success(ExactInteger.MINUS_ONE)
                else -> null
            }

            "cos" -> when (d) {
                0 -> MathResult.Success(ExactInteger.ONE)
                60, 300 -> MathResult.Success(ExactNumber.of(1, 2))
                90, 270 -> MathResult.Success(ExactInteger.ZERO)
                120, 240 -> MathResult.Success(ExactNumber.of(-1, 2))
                180 -> MathResult.Success(ExactInteger.MINUS_ONE)
                else -> null
            }

            "tan" -> when (d) {
                0, 180 -> MathResult.Success(ExactInteger.ZERO)
                45, 225 -> MathResult.Success(ExactInteger.ONE)
                135, 315 -> MathResult.Success(ExactInteger.MINUS_ONE)
                90, 270 -> MathResult.Failure(MathError.DomainError(DomainErrorKind.TRIG_OUT_OF_DOMAIN))
                else -> null
            }

            else -> null
        }
    }

    private fun exactAsinDegrees(x: ExactNumber): ExactInteger? = when (x) {
        ExactInteger.ZERO -> ExactInteger.ZERO
        ExactInteger.ONE -> ExactInteger.of(90L)
        ExactInteger.MINUS_ONE -> ExactInteger.of(-90L)
        ExactNumber.of(1, 2) -> ExactInteger.of(30L)
        ExactNumber.of(-1, 2) -> ExactInteger.of(-30L)
        else -> null
    }

    private fun exactAcosDegrees(x: ExactNumber): ExactInteger? = when (x) {
        ExactInteger.ONE -> ExactInteger.ZERO
        ExactNumber.of(1, 2) -> ExactInteger.of(60L)
        ExactInteger.ZERO -> ExactInteger.of(90L)
        ExactNumber.of(-1, 2) -> ExactInteger.of(120L)
        ExactInteger.MINUS_ONE -> ExactInteger.of(180L)
        else -> null
    }

    private fun exactPowerOfTenExponent(x: ExactNumber): Int? {
        if (x == ExactInteger.ONE) return 0
        if (x is ExactInteger) {
            return exactPositivePowerOfTen(x.value)
        }
        if (x is ExactRational && x.numerator == BigInteger.ONE) {
            return exactPositivePowerOfTen(x.denominator)?.let { -it }
        }
        return null
    }

    private fun exactPositivePowerOfTen(n: BigInteger): Int? {
        if (n <= BigInteger.ONE) return null
        var cur = n
        var k = 0
        while (cur > BigInteger.ONE) {
            val qr = cur.divideAndRemainder(TEN_BIG)
            if (qr[1].signum() != 0) return null
            cur = qr[0]
            k++
        }
        return k
    }

    /** Costante aurea `φ = (1 + √5) / 2` alla precisione di lavoro corrente. */
    fun phi(context: ExecutionContext = ExecutionContext()): MathResult<ApproxDecimal> {
        context.checkpoint()?.let { return MathResult.Failure(it) }
        val mc = workContext(context)
        val sqrt5 = BigDecimalMath.sqrt(BigDecimal.valueOf(5L), mc, context)
            ?: return context.checkpoint()?.let { MathResult.Failure(it) }
                ?: MathResult.Failure(MathError.NumericalError(NumericalErrorKind.NON_CONVERGENCE))
        val raw = BigDecimal.ONE.add(sqrt5, mc).divide(MathConstants.TWO, mc)
        val err = TWO.multiply(ApproxDecimal.halfUlp(raw, mc.precision), ApproxDecimal.ERROR_MC)
        return ApproxDecimal.ofWorking(
            raw = raw,
            absError = err,
            targetPrecision = context.budget.decimalPrecision,
            workingPrecision = mc.precision,
            budget = context.budget,
            provenance = Provenance.approximate(ApproxReason.IRRATIONAL_RESULT, mc.precision),
        )
    }

    /** Logaritmo in base 2 `log2(x)` (esatto per potenze intere di 2, altrimenti `ln(x) / ln(2)`). */
    fun log2(x: NumericValue, context: ExecutionContext = ExecutionContext()): MathResult<NumericValue> {
        context.checkpoint()?.let { return MathResult.Failure(it) }
        if (x is ExactNumber) {
            if (x.signum <= 0) return MathResult.Failure(MathError.DomainError(DomainErrorKind.NON_POSITIVE_LOGARITHM))
            exactPowerOfTwoExponent(x)?.let { k -> return MathResult.Success(ExactInteger.of(k.toLong())) }
        } else if (x is ApproxDecimal) {
            if (x.signum <= 0) return MathResult.Failure(MathError.DomainError(DomainErrorKind.NON_POSITIVE_LOGARITHM))
        }

        val workMc = workContext(context)
        val (bd, errX) = x.toBigDecimalWithError(workMc)
        val xMin = bd.subtract(errX, MathContext(8, RoundingMode.FLOOR))
        if (xMin.signum() <= 0) {
            context.noteRequiredWorkingPrecision(workMc.precision + 64)
            return MathResult.Failure(MathError.NumericalError(NumericalErrorKind.PRECISION_LIMIT))
        }
        val lnVal = BigDecimalMath.ln(bd, workMc, context)
            ?: return context.checkpoint()?.let { MathResult.Failure(it) }
                ?: MathResult.Failure(MathError.NumericalError(NumericalErrorKind.NON_CONVERGENCE))
        val ln2 = MathConstants.ln2(workMc, context)
            ?: return context.checkpoint()?.let { MathResult.Failure(it) }
                ?: MathResult.Failure(MathError.NumericalError(NumericalErrorKind.NON_CONVERGENCE))
        val res = lnVal.divide(ln2, workMc)
        val errMc = ApproxDecimal.ERROR_MC
        val propErr = if (errX.signum() == 0) {
            BigDecimal.ZERO
        } else {
            errX.divide(xMin.multiply(BigDecimal("0.69"), MathContext(8, RoundingMode.FLOOR)), errMc)
        }
        val totalErr = propErr.add(TWO.multiply(ApproxDecimal.halfUlp(res, workMc.precision), errMc), errMc)
        return ApproxDecimal.ofWorking(
            raw = res,
            absError = totalErr,
            targetPrecision = context.budget.decimalPrecision,
            workingPrecision = workMc.precision,
            budget = context.budget,
            provenance = approxProvenanceFor(x, context),
        )
    }

    /** Seno iperbolico `sinh(x)` con serie di Taylor senza cancellazione per `|x| <= 0.5`. */
    fun sinh(x: NumericValue, context: ExecutionContext = ExecutionContext()): MathResult<NumericValue> {
        context.checkpoint()?.let { return MathResult.Failure(it) }
        if (x is ExactNumber && x.signum == 0) return MathResult.Success(ExactInteger.ZERO)

        val workMc = workContext(context)
        val (bd, errX) = x.toBigDecimalWithError(workMc)
        val errMc = ApproxDecimal.ERROR_MC
        if (bd.signum() == 0) {
            val propErr = if (errX.compareTo(BigDecimal.ONE) > 0) TEN else THREE.multiply(errX, errMc)
            return ApproxDecimal.ofWorking(
                BigDecimal.ZERO, propErr, context.budget.decimalPrecision, workMc.precision, context.budget, approxProvenanceFor(x, context),
            )
        }

        val absBd = bd.abs()
        val maxArg = BigDecimal.valueOf(context.budget.maxAbsExponent.toLong())
            .multiply(MathConstants.LN10_130.round(MathContext.DECIMAL64))
        if (absBd.compareTo(maxArg) > 0) {
            return MathResult.Failure(MathError.NumericalError(NumericalErrorKind.OVERFLOW))
        }

        val res: BigDecimal
        val coshUpper: BigDecimal
        if (absBd.compareTo(MathConstants.HALF) <= 0) {
            res = BigDecimalMath.sinhSmall(bd, workMc, context)
                ?: return context.checkpoint()?.let { MathResult.Failure(it) }
                    ?: MathResult.Failure(MathError.NumericalError(NumericalErrorKind.NON_CONVERGENCE))
            coshUpper = BigDecimal("1.15")
        } else {
            val extMc = MathContext(workMc.precision + 8, RoundingMode.HALF_EVEN)
            val ePos = BigDecimalMath.exp(bd, extMc, context)
                ?: return context.checkpoint()?.let { MathResult.Failure(it) }
                    ?: MathResult.Failure(MathError.NumericalError(NumericalErrorKind.NON_CONVERGENCE))
            val eNeg = BigDecimal.ONE.divide(ePos, extMc)
            res = ePos.subtract(eNeg, extMc).divide(MathConstants.TWO, workMc)
            coshUpper = ePos.add(eNeg, extMc).divide(MathConstants.TWO, errMc).abs()
        }

        val propErr = if (errX.signum() == 0) {
            BigDecimal.ZERO
        } else if (errX.compareTo(BigDecimal.ONE) > 0) {
            coshUpper.multiply(TEN, errMc)
        } else {
            THREE.multiply(coshUpper, errMc).multiply(errX, errMc)
        }
        val totalErr = propErr.add(TWO.multiply(ApproxDecimal.halfUlp(res, workMc.precision), errMc), errMc)
        return ApproxDecimal.ofWorking(
            raw = res,
            absError = totalErr,
            targetPrecision = context.budget.decimalPrecision,
            workingPrecision = workMc.precision,
            budget = context.budget,
            provenance = approxProvenanceFor(x, context),
        )
    }

    /** Coseno iperbolico `cosh(x) = (e^x + e^-x) / 2`. */
    fun cosh(x: NumericValue, context: ExecutionContext = ExecutionContext()): MathResult<NumericValue> {
        context.checkpoint()?.let { return MathResult.Failure(it) }
        if (x is ExactNumber && x.signum == 0) return MathResult.Success(ExactInteger.ONE)

        val workMc = workContext(context)
        val (bd, errX) = x.toBigDecimalWithError(workMc)
        val errMc = ApproxDecimal.ERROR_MC
        if (bd.signum() == 0) {
            val propErr = if (errX.compareTo(BigDecimal.ONE) > 0) TEN else THREE.multiply(errX, errMc)
            return ApproxDecimal.ofWorking(
                BigDecimal.ONE, propErr, context.budget.decimalPrecision, workMc.precision, context.budget, approxProvenanceFor(x, context),
            )
        }

        val absBd = bd.abs()
        val maxArg = BigDecimal.valueOf(context.budget.maxAbsExponent.toLong())
            .multiply(MathConstants.LN10_130.round(MathContext.DECIMAL64))
        if (absBd.compareTo(maxArg) > 0) {
            return MathResult.Failure(MathError.NumericalError(NumericalErrorKind.OVERFLOW))
        }

        val extMc = MathContext(workMc.precision + 8, RoundingMode.HALF_EVEN)
        val ePos = BigDecimalMath.exp(absBd, extMc, context)
            ?: return context.checkpoint()?.let { MathResult.Failure(it) }
                ?: MathResult.Failure(MathError.NumericalError(NumericalErrorKind.NON_CONVERGENCE))
        val eNeg = BigDecimal.ONE.divide(ePos, extMc)
        val res = ePos.add(eNeg, extMc).divide(MathConstants.TWO, workMc)

        val propErr = if (errX.signum() == 0) {
            BigDecimal.ZERO
        } else if (errX.compareTo(BigDecimal.ONE) > 0) {
            res.abs().multiply(TEN, errMc)
        } else {
            THREE.multiply(res.abs(), errMc).multiply(errX, errMc)
        }
        val totalErr = propErr.add(TWO.multiply(ApproxDecimal.halfUlp(res, workMc.precision), errMc), errMc)
        return ApproxDecimal.ofWorking(
            raw = res,
            absError = totalErr,
            targetPrecision = context.budget.decimalPrecision,
            workingPrecision = workMc.precision,
            budget = context.budget,
            provenance = approxProvenanceFor(x, context),
        )
    }

    /** Tangente iperbolica `tanh(x)`, priva di overflow per argomenti grandi e senza cancellazione vicino a 0. */
    fun tanh(x: NumericValue, context: ExecutionContext = ExecutionContext()): MathResult<NumericValue> {
        context.checkpoint()?.let { return MathResult.Failure(it) }
        if (x is ExactNumber && x.signum == 0) return MathResult.Success(ExactInteger.ZERO)

        val workMc = workContext(context)
        val (bd, errX) = x.toBigDecimalWithError(workMc)
        val errMc = ApproxDecimal.ERROR_MC
        if (bd.signum() == 0) {
            return ApproxDecimal.ofWorking(
                BigDecimal.ZERO, errX, context.budget.decimalPrecision, workMc.precision, context.budget, approxProvenanceFor(x, context),
            )
        }

        val neg = bd.signum() < 0
        val absBd = bd.abs()
        // Per |x| > (W + 4) * ln(10) / 2, 1 - |tanh(x)| < 2 * 10^(-(W+4)): saturazione pulita a ±1.
        val satThreshold = BigDecimal.valueOf((workMc.precision + 6).toLong())
            .multiply(BigDecimal("1.16"))
        val res: BigDecimal
        if (absBd.compareTo(satThreshold) > 0) {
            res = if (neg) BigDecimal.ONE.negate() else BigDecimal.ONE
        } else if (absBd.compareTo(MathConstants.HALF) <= 0) {
            val extMc = MathContext(workMc.precision + 8, RoundingMode.HALF_EVEN)
            val s = BigDecimalMath.sinhSmall(bd, extMc, context)
                ?: return context.checkpoint()?.let { MathResult.Failure(it) }
                    ?: MathResult.Failure(MathError.NumericalError(NumericalErrorKind.NON_CONVERGENCE))
            val c = BigDecimalMath.sqrt(BigDecimal.ONE.add(s.multiply(s, extMc), extMc), extMc, context)
                ?: return context.checkpoint()?.let { MathResult.Failure(it) }
                    ?: MathResult.Failure(MathError.NumericalError(NumericalErrorKind.NON_CONVERGENCE))
            res = s.divide(c, workMc)
        } else {
            val extMc = MathContext(workMc.precision + 8, RoundingMode.HALF_EVEN)
            val eNeg2 = BigDecimalMath.exp(MathConstants.TWO.multiply(absBd, extMc).negate(), extMc, context)
                ?: return context.checkpoint()?.let { MathResult.Failure(it) }
                    ?: MathResult.Failure(MathError.NumericalError(NumericalErrorKind.NON_CONVERGENCE))
            val mag = BigDecimal.ONE.subtract(eNeg2, extMc)
                .divide(BigDecimal.ONE.add(eNeg2, extMc), workMc)
            res = if (neg) mag.negate() else mag
        }

        // |tanh'(x)| = sech^2(x) <= 1 -> Lipschitz 1.
        val totalErr = errX.add(TWO.multiply(ApproxDecimal.halfUlp(res, workMc.precision), errMc), errMc)
        return ApproxDecimal.ofWorking(
            raw = res,
            absError = totalErr,
            targetPrecision = context.budget.decimalPrecision,
            workingPrecision = workMc.precision,
            budget = context.budget,
            provenance = approxProvenanceFor(x, context),
        )
    }

    /** Settore seno iperbolico `asinh(x)`, numericamente stabile per `x < 0` e per `|x|` piccolissimi. */
    fun asinh(x: NumericValue, context: ExecutionContext = ExecutionContext()): MathResult<NumericValue> {
        context.checkpoint()?.let { return MathResult.Failure(it) }
        if (x is ExactNumber && x.signum == 0) return MathResult.Success(ExactInteger.ZERO)

        val workMc = workContext(context)
        val (bd, errX) = x.toBigDecimalWithError(workMc)
        val errMc = ApproxDecimal.ERROR_MC
        if (bd.signum() == 0) {
            return ApproxDecimal.ofWorking(
                BigDecimal.ZERO, errX, context.budget.decimalPrecision, workMc.precision, context.budget, approxProvenanceFor(x, context),
            )
        }

        val neg = bd.signum() < 0
        val absBd = bd.abs()
        val extMc = MathContext(workMc.precision + 10, RoundingMode.HALF_EVEN)
        val mag: BigDecimal = if (absBd.compareTo(BigDecimal("0.25")) <= 0) {
            // asinh(x) = atanh(x / sqrt(1 + x^2)): zero cancellazione anche per |x| = 1e-500.
            val denom = BigDecimalMath.sqrt(BigDecimal.ONE.add(absBd.multiply(absBd, extMc), extMc), extMc, context)
                ?: return context.checkpoint()?.let { MathResult.Failure(it) }
                    ?: MathResult.Failure(MathError.NumericalError(NumericalErrorKind.NON_CONVERGENCE))
            val u = absBd.divide(denom, extMc)
            BigDecimalMath.atanhSmall(u, workMc, context)
                ?: return context.checkpoint()?.let { MathResult.Failure(it) }
                    ?: MathResult.Failure(MathError.NumericalError(NumericalErrorKind.NON_CONVERGENCE))
        } else {
            val root = BigDecimalMath.sqrt(BigDecimal.ONE.add(absBd.multiply(absBd, extMc), extMc), extMc, context)
                ?: return context.checkpoint()?.let { MathResult.Failure(it) }
                    ?: MathResult.Failure(MathError.NumericalError(NumericalErrorKind.NON_CONVERGENCE))
            BigDecimalMath.ln(absBd.add(root, extMc), workMc, context)
                ?: return context.checkpoint()?.let { MathResult.Failure(it) }
                    ?: MathResult.Failure(MathError.NumericalError(NumericalErrorKind.NON_CONVERGENCE))
        }

        val res = if (neg) mag.negate() else mag
        // |asinh'(x)| = 1 / sqrt(1 + x^2) <= 1 -> Lipschitz 1.
        val totalErr = errX.add(TWO.multiply(ApproxDecimal.halfUlp(res, workMc.precision), errMc), errMc)
        return ApproxDecimal.ofWorking(
            raw = res,
            absError = totalErr,
            targetPrecision = context.budget.decimalPrecision,
            workingPrecision = workMc.precision,
            budget = context.budget,
            provenance = approxProvenanceFor(x, context),
        )
    }

    /** Settore coseno iperbolico `acosh(x) = ln(x + sqrt((x-1)(x+1)))` per `x >= 1`. */
    fun acosh(x: NumericValue, context: ExecutionContext = ExecutionContext()): MathResult<NumericValue> {
        context.checkpoint()?.let { return MathResult.Failure(it) }
        if (x is ExactNumber) {
            if (x < ExactInteger.ONE) {
                return MathResult.Failure(MathError.DomainError(DomainErrorKind.HYPERBOLIC_OUT_OF_DOMAIN))
            }
            if (x == ExactInteger.ONE) return MathResult.Success(ExactInteger.ZERO)
        }

        val workMc = workContext(context)
        val (bd, errX) = x.toBigDecimalWithError(workMc)
        val errMc = ApproxDecimal.ERROR_MC
        val cmpOne = bd.compareTo(BigDecimal.ONE)
        if (cmpOne < 0) {
            return MathResult.Failure(MathError.DomainError(DomainErrorKind.HYPERBOLIC_OUT_OF_DOMAIN))
        }
        if (cmpOne == 0) {
            val propErr = if (errX.signum() == 0) {
                BigDecimal.ZERO
            } else {
                BigDecimalMath.sqrt(TWO.multiply(errX, errMc), errMc, context) ?: errX
            }
            return ApproxDecimal.ofWorking(
                BigDecimal.ZERO, propErr, context.budget.decimalPrecision, workMc.precision, context.budget, approxProvenanceFor(x, context),
            )
        }

        val extMc = MathContext(workMc.precision + 10, RoundingMode.HALF_EVEN)
        val xMinus1 = bd.subtract(BigDecimal.ONE, extMc)
        val xPlus1 = bd.add(BigDecimal.ONE, extMc)
        val root = BigDecimalMath.sqrt(xMinus1.multiply(xPlus1, extMc), extMc, context)
            ?: return context.checkpoint()?.let { MathResult.Failure(it) }
                ?: MathResult.Failure(MathError.NumericalError(NumericalErrorKind.NON_CONVERGENCE))
        val res = BigDecimalMath.ln(bd.add(root, extMc), workMc, context)
            ?: return context.checkpoint()?.let { MathResult.Failure(it) }
                ?: MathResult.Failure(MathError.NumericalError(NumericalErrorKind.NON_CONVERGENCE))

        val propErr = if (errX.signum() == 0) {
            BigDecimal.ZERO
        } else {
            val margin = xMinus1.subtract(errX, MathContext(8, RoundingMode.FLOOR))
            if (margin.signum() <= 0) {
                BigDecimalMath.sqrt(TWO.multiply(errX, errMc), errMc, context) ?: errX
            } else {
                val denom = BigDecimalMath.sqrt(
                    margin.multiply(xPlus1.subtract(errX, MathContext(8, RoundingMode.FLOOR)), MathContext(8, RoundingMode.FLOOR)),
                    MathContext(8, RoundingMode.FLOOR),
                    context,
                ) ?: BigDecimal.ONE
                errX.divide(denom, errMc)
            }
        }
        val totalErr = propErr.add(TWO.multiply(ApproxDecimal.halfUlp(res, workMc.precision), errMc), errMc)
        return ApproxDecimal.ofWorking(
            raw = res,
            absError = totalErr,
            targetPrecision = context.budget.decimalPrecision,
            workingPrecision = workMc.precision,
            budget = context.budget,
            provenance = approxProvenanceFor(x, context),
        )
    }

    /** Settore tangente iperbolica `atanh(x)` per `|x| < 1`. */
    fun atanh(x: NumericValue, context: ExecutionContext = ExecutionContext()): MathResult<NumericValue> {
        context.checkpoint()?.let { return MathResult.Failure(it) }
        if (x is ExactNumber) {
            if (x <= ExactInteger.MINUS_ONE || x >= ExactInteger.ONE) {
                return MathResult.Failure(MathError.DomainError(DomainErrorKind.HYPERBOLIC_OUT_OF_DOMAIN))
            }
            if (x.signum == 0) return MathResult.Success(ExactInteger.ZERO)
        }

        val workMc = workContext(context)
        val (bd, errX) = x.toBigDecimalWithError(workMc)
        val errMc = ApproxDecimal.ERROR_MC
        if (bd.abs().compareTo(BigDecimal.ONE) >= 0) {
            return MathResult.Failure(MathError.DomainError(DomainErrorKind.HYPERBOLIC_OUT_OF_DOMAIN))
        }
        if (bd.signum() == 0) {
            return ApproxDecimal.ofWorking(
                BigDecimal.ZERO, errX, context.budget.decimalPrecision, workMc.precision, context.budget, approxProvenanceFor(x, context),
            )
        }

        val maxAbs = bd.abs().add(errX, errMc)
        val margin = BigDecimal.ONE.subtract(maxAbs.multiply(maxAbs, errMc), MathContext(8, RoundingMode.FLOOR))
        if (errX.signum() > 0 && margin.signum() <= 0) {
            context.noteRequiredWorkingPrecision(workMc.precision + 64)
            return MathResult.Failure(MathError.NumericalError(NumericalErrorKind.PRECISION_LIMIT))
        }

        val res: BigDecimal = if (bd.abs().compareTo(BigDecimal("0.25")) <= 0) {
            BigDecimalMath.atanhSmall(bd, workMc, context)
                ?: return context.checkpoint()?.let { MathResult.Failure(it) }
                    ?: MathResult.Failure(MathError.NumericalError(NumericalErrorKind.NON_CONVERGENCE))
        } else {
            val extMc = MathContext(workMc.precision + 10, RoundingMode.HALF_EVEN)
            val ratio = BigDecimal.ONE.add(bd, extMc).divide(BigDecimal.ONE.subtract(bd, extMc), extMc)
            val lnRatio = BigDecimalMath.ln(ratio, extMc, context)
                ?: return context.checkpoint()?.let { MathResult.Failure(it) }
                    ?: MathResult.Failure(MathError.NumericalError(NumericalErrorKind.NON_CONVERGENCE))
            lnRatio.divide(MathConstants.TWO, workMc)
        }

        val propErr = if (errX.signum() == 0) BigDecimal.ZERO else errX.divide(margin, errMc)
        val totalErr = propErr.add(TWO.multiply(ApproxDecimal.halfUlp(res, workMc.precision), errMc), errMc)
        return ApproxDecimal.ofWorking(
            raw = res,
            absError = totalErr,
            targetPrecision = context.budget.decimalPrecision,
            workingPrecision = workMc.precision,
            budget = context.budget,
            provenance = approxProvenanceFor(x, context),
        )
    }

    /** Coefficiente binomiale esatto `nCr(n, k)`. */
    fun nCr(n: NumericValue, k: NumericValue, context: ExecutionContext = ExecutionContext()): MathResult<NumericValue> {
        context.checkpoint()?.let { return MathResult.Failure(it) }
        if (n !is ExactNumber || k !is ExactNumber) {
            return MathResult.Failure(MathError.DomainError(DomainErrorKind.INVALID_COMBINATORICS))
        }
        return ExactArithmetic.nCr(n, k, context)
    }

    /** Disposizioni semplici esatte `nPr(n, k)`. */
    fun nPr(n: NumericValue, k: NumericValue, context: ExecutionContext = ExecutionContext()): MathResult<NumericValue> {
        context.checkpoint()?.let { return MathResult.Failure(it) }
        if (n !is ExactNumber || k !is ExactNumber) {
            return MathResult.Failure(MathError.DomainError(DomainErrorKind.INVALID_COMBINATORICS))
        }
        return ExactArithmetic.nPr(n, k, context)
    }

    private fun exactPowerOfTwoExponent(x: ExactNumber): Int? {
        if (x == ExactInteger.ONE) return 0
        if (x is ExactInteger && x.value.signum() > 0 && x.value.bitCount() == 1) {
            return x.value.lowestSetBit
        }
        if (x is ExactRational && x.numerator == BigInteger.ONE && x.denominator.bitCount() == 1) {
            return -x.denominator.lowestSetBit
        }
        return null
    }

    private fun convertFromRadians(rad: BigDecimal, unit: AngleUnit, mc: MathContext): BigDecimal =
        when (unit) {
            AngleUnit.RADIANS -> rad
            AngleUnit.DEGREES -> rad.multiply(MathConstants.ONE_EIGHTY, mc)
                .divide(MathConstants.pi(mc), mc)
        }

    private fun workContext(context: ExecutionContext): MathContext =
        MathContext(context.workingPrecision, RoundingMode.HALF_EVEN)

    private fun approxProvenanceFor(x: NumericValue, context: ExecutionContext): Provenance =
        if (x.isExact) {
            Provenance.approximate(ApproxReason.IRRATIONAL_RESULT, context.workingPrecision)
        } else {
            Provenance.combine(
                x.provenance,
                Provenance.approximate(ApproxReason.APPROXIMATE_INPUT, context.workingPrecision),
                context.workingPrecision,
            )
        }
}
