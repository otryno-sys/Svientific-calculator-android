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
import java.math.BigDecimal
import java.math.BigInteger
import java.math.MathContext
import java.math.RoundingMode

/**
 * Funzioni scientifiche dell'MVP (B1, v2.5 §7.4 e §7.6) con aritmetica proprietaria
 * su [BigDecimal] a precisione configurabile (34 predefinita, max 100, D2) e zero dipendenze
 * matematiche esterne a runtime.
 */
object ScientificFunctions {

    private const val GUARD_DIGITS = 16
    private val FOUR_BIG = BigInteger.valueOf(4L)
    private val TEN_BIG = BigInteger.TEN
    private val DEG_360 = ExactInteger.of(360L)
    private val DEG_180 = ExactInteger.of(180L)

    fun pi(context: ExecutionContext = ExecutionContext()): MathResult<ApproxDecimal> {
        context.checkpoint()?.let { return MathResult.Failure(it) }
        val mc = MathContext(context.budget.decimalPrecision, RoundingMode.HALF_EVEN)
        return ApproxDecimal.of(MathConstants.pi(mc), context.budget, ApproxReason.IRRATIONAL_RESULT)
    }

    fun e(context: ExecutionContext = ExecutionContext()): MathResult<ApproxDecimal> {
        context.checkpoint()?.let { return MathResult.Failure(it) }
        val mc = MathContext(context.budget.decimalPrecision, RoundingMode.HALF_EVEN)
        return ApproxDecimal.of(MathConstants.e(mc), context.budget, ApproxReason.IRRATIONAL_RESULT)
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
            if (x.signum == 0) return ApproxDecimal.of(BigDecimal.ZERO, context.budget, x.provenance)
        }

        val workMc = workContext(context)
        val bd = x.toBigDecimal(workMc)
        val root = BigDecimalMath.sqrt(bd, workMc, context)
            ?: return context.checkpoint()?.let { MathResult.Failure(it) }
                ?: MathResult.Failure(MathError.NumericalError(NumericalErrorKind.NON_CONVERGENCE))
        return ApproxDecimal.of(root, context.budget, approxProvenanceFor(x, context))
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
            return ApproxDecimal.of(BigDecimal.ZERO, context.budget, x.provenance)
        }

        val workMc = workContext(context)
        val bd = x.toBigDecimal(workMc)
        val root = BigDecimalMath.cbrt(bd, workMc, context)
            ?: return context.checkpoint()?.let { MathResult.Failure(it) }
                ?: MathResult.Failure(MathError.NumericalError(NumericalErrorKind.NON_CONVERGENCE))
        return ApproxDecimal.of(root, context.budget, approxProvenanceFor(x, context))
    }

    fun exp(x: NumericValue, context: ExecutionContext = ExecutionContext()): MathResult<NumericValue> {
        context.checkpoint()?.let { return MathResult.Failure(it) }
        if (x is ExactInteger && x.signum == 0) return MathResult.Success(ExactInteger.ONE)

        val workMc = workContext(context)
        val bd = x.toBigDecimal(workMc)
        if (bd.signum() == 0) {
            return ApproxDecimal.of(BigDecimal.ONE, context.budget, approxProvenanceFor(x, context))
        }

        // Controllo preventivo di overflow/underflow rispetto a maxAbsExponent.
        val maxArg = BigDecimal.valueOf(context.budget.maxAbsExponent.toLong())
            .multiply(MathConstants.ln10(MathContext.DECIMAL64))
        if (bd.compareTo(maxArg) > 0) {
            return MathResult.Failure(MathError.NumericalError(NumericalErrorKind.OVERFLOW))
        }
        if (bd.compareTo(maxArg.negate()) < 0) {
            return MathResult.Failure(MathError.NumericalError(NumericalErrorKind.UNDERFLOW))
        }

        val res = BigDecimalMath.exp(bd, workMc, context)
            ?: return context.checkpoint()?.let { MathResult.Failure(it) }
                ?: MathResult.Failure(MathError.NumericalError(NumericalErrorKind.NON_CONVERGENCE))
        return ApproxDecimal.of(res, context.budget, approxProvenanceFor(x, context))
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
        val bd = x.toBigDecimal(workMc)
        val res = BigDecimalMath.ln(bd, workMc, context)
            ?: return context.checkpoint()?.let { MathResult.Failure(it) }
                ?: MathResult.Failure(MathError.NumericalError(NumericalErrorKind.NON_CONVERGENCE))
        return ApproxDecimal.of(res, context.budget, approxProvenanceFor(x, context))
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
        val bd = x.toBigDecimal(workMc)
        val lnVal = BigDecimalMath.ln(bd, workMc, context)
            ?: return context.checkpoint()?.let { MathResult.Failure(it) }
                ?: MathResult.Failure(MathError.NumericalError(NumericalErrorKind.NON_CONVERGENCE))
        val res = lnVal.divide(MathConstants.ln10(workMc), workMc)
        return ApproxDecimal.of(res, context.budget, approxProvenanceFor(x, context))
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
        val bd = x.toBigDecimal(workMc)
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
        return ApproxDecimal.of(out, context.budget, approxProvenanceFor(x, context))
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
        val bd = x.toBigDecimal(workMc)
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
        return ApproxDecimal.of(out, context.budget, approxProvenanceFor(x, context))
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
        val bd = x.toBigDecimal(workMc)
        val rad = BigDecimalMath.atan(bd, workMc, context)
            ?: return context.checkpoint()?.let { MathResult.Failure(it) }
                ?: MathResult.Failure(MathError.NumericalError(NumericalErrorKind.NON_CONVERGENCE))

        val out = convertFromRadians(rad, unit, workMc)
        return ApproxDecimal.of(out, context.budget, approxProvenanceFor(x, context))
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
                // Un ApproxDecimal con esponente >= precision - 2 non conserva cifre di fase
                // affidabili modulo pi/2: restituire PRECISION_LIMIT invece di rumore numerico.
                if (x is ApproxDecimal && x.signum != 0) {
                    val exp = x.value.precision() - x.value.scale() - 1
                    if (exp >= x.precision - 2) {
                        return MathError.NumericalError(NumericalErrorKind.PRECISION_LIMIT)
                    }
                }
                null
            }

            AngleUnit.DEGREES -> {
                if (x is ApproxDecimal && x.signum != 0) {
                    val exp = x.value.precision() - x.value.scale() - 1
                    if (exp >= x.precision - 2) {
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
            val reducedDeg = if (x is ExactNumber) {
                when (val m = ExactArithmetic.mod(x, DEG_360, context)) {
                    is MathResult.Failure -> return m
                    is MathResult.Success -> m.value.toBigDecimal(workMc)
                }
            } else {
                val bd = x.toBigDecimal(workMc)
                bd.remainder(BigDecimal.valueOf(360L), workMc)
            }
            val rad = reducedDeg.multiply(MathConstants.pi(workMc), workMc)
                .divide(MathConstants.ONE_EIGHTY, workMc)
            return trigRadians(fn, rad, approxProvenanceFor(x, context), context)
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
        val bd = x.toBigDecimal(MathContext(MathConstants.PI_DIGITS, RoundingMode.HALF_EVEN))
        return trigRadians(fn, bd, approxProvenanceFor(x, context), context)
    }

    private fun trigRadians(
        fn: String,
        xRad: BigDecimal,
        provenance: Provenance,
        context: ExecutionContext,
    ): MathResult<NumericValue> {
        val workMc = workContext(context)
        var piDigitsUsed = MathConstants.PI_DIGITS
        var mcPi = MathContext(piDigitsUsed, RoundingMode.HALF_EVEN)
        var halfPi = MathConstants.PI_360.divide(MathConstants.TWO, mcPi)

        var qBd = xRad.divide(halfPi, mcPi).setScale(0, RoundingMode.HALF_EVEN)
        var q = qBd.toBigInteger()
        var r = xRad.subtract(BigDecimal(q).multiply(halfPi, mcPi), mcPi)

        var intDigits = if (q.signum() == 0) 0 else q.abs().toString().length
        var cancelDigits = if (r.signum() == 0) 0 else maxOf(0, -(r.precision() - r.scale() - 1))
        var remainingDigits = piDigitsUsed - intDigits - cancelDigits

        // Precisione adattiva: in caso di cancellazione severa entro 1e200, attinge alla risorsa
        // offline pi_100000.txt (fino a 2000 cifre) senza modificare il limite 1e200 né rimuovere PRECISION_LIMIT.
        if (remainingDigits < workMc.precision + 8) {
            val adaptiveDigits = minOf(2_000, intDigits + cancelDigits + workMc.precision + 32)
            if (adaptiveDigits > piDigitsUsed && adaptiveDigits <= MathConstants.PI_MAX_SIGNIFICANT_DIGITS) {
                piDigitsUsed = adaptiveDigits
                mcPi = MathContext(piDigitsUsed, RoundingMode.HALF_EVEN)
                halfPi = MathConstants.halfPi(mcPi)
                qBd = xRad.divide(halfPi, mcPi).setScale(0, RoundingMode.HALF_EVEN)
                q = qBd.toBigInteger()
                r = xRad.subtract(BigDecimal(q).multiply(halfPi, mcPi), mcPi)
                intDigits = if (q.signum() == 0) 0 else q.abs().toString().length
                cancelDigits = if (r.signum() == 0) 0 else maxOf(0, -(r.precision() - r.scale() - 1))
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

        val (sinR, cosR) = BigDecimalMath.sinCosReduced(r.round(workMc), workMc, context)
            ?: return context.checkpoint()?.let { MathResult.Failure(it) }
                ?: MathResult.Failure(MathError.NumericalError(NumericalErrorKind.NON_CONVERGENCE))

        val quad = q.mod(FOUR_BIG).toInt()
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

        val out = when (fn) {
            "sin" -> sinVal
            "cos" -> cosVal
            "tan" -> {
                if (cosVal.compareTo(BigDecimal.ZERO) == 0) {
                    return MathResult.Failure(MathError.DomainError(DomainErrorKind.TRIG_OUT_OF_DOMAIN))
                }
                sinVal.divide(cosVal, workMc)
            }
            else -> error("Funzione non prevista: $fn")
        }
        return ApproxDecimal.of(out, context.budget, provenance)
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

    private fun convertFromRadians(rad: BigDecimal, unit: AngleUnit, mc: MathContext): BigDecimal =
        when (unit) {
            AngleUnit.RADIANS -> rad
            AngleUnit.DEGREES -> rad.multiply(MathConstants.ONE_EIGHTY, mc)
                .divide(MathConstants.pi(mc), mc)
        }

    private fun workContext(context: ExecutionContext): MathContext =
        MathContext(context.budget.decimalPrecision + GUARD_DIGITS, RoundingMode.HALF_EVEN)

    private fun approxProvenanceFor(x: NumericValue, context: ExecutionContext): Provenance =
        if (x.isExact) {
            Provenance.approximate(ApproxReason.IRRATIONAL_RESULT, context.budget.decimalPrecision)
        } else {
            Provenance.combine(
                x.provenance,
                Provenance.approximate(ApproxReason.APPROXIMATE_INPUT, context.budget.decimalPrecision),
                context.budget.decimalPrecision,
            )
        }
}
