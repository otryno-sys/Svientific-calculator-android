package io.github.otrynosys.calcolatrice.scientific

import io.github.otrynosys.calcolatrice.kernel.ExecutionContext
import java.math.BigDecimal
import java.math.BigInteger
import java.math.MathContext
import java.math.RoundingMode

/**
 * Algoritmi numerici proprietari su [BigDecimal] e [BigInteger], compatibili con Android API 24
 * (nessun uso di `BigDecimal.sqrt` o `BigInteger.sqrt`, introdotti solo in API 33).
 *
 * Tutti i cicli chiamano [ExecutionContext.checkpoint] e rispettano `budget.maxIterations`.
 * I metodi restituiscono `null` se l'esecuzione è annullata/scaduta o non converge entro il limite.
 */
internal object BigDecimalMath {

    private val TWO_BIG = BigInteger.valueOf(2L)

    /**
     * Restituisce la radice intera esatta `r >= 0` tale che `r^q == n`, oppure `null` se `n`
     * non è una potenza `q`-esima perfetta. Compatibile con Android API 1.
     */
    fun integerNthRootExact(n: BigInteger, q: Int, context: ExecutionContext): BigInteger? {
        require(n.signum() >= 0 && q >= 2)
        if (n.signum() == 0) return BigInteger.ZERO
        if (n == BigInteger.ONE) return BigInteger.ONE

        val bits = n.bitLength()
        // Ricerca binaria su [2^((bits-1)/q), 2^((bits+q-1)/q)].
        var low = BigInteger.ONE.shiftLeft((bits - 1) / q)
        var high = BigInteger.ONE.shiftLeft((bits + q - 1) / q)
        while (low <= high) {
            if (context.checkpoint() != null) return null
            val mid = low.add(high).shiftRight(1)
            val pow = mid.pow(q)
            val cmp = pow.compareTo(n)
            when {
                cmp == 0 -> return mid
                cmp < 0 -> low = mid.add(BigInteger.ONE)
                else -> high = mid.subtract(BigInteger.ONE)
            }
        }
        return null
    }

    /**
     * Radice quadrata via Newton-Raphson a raddoppio di precisione:
     * `y_{k+1} = (y_k + x / y_k) / 2`, convergenza quadratica rapida anche a 5.000 cifre.
     */
    fun sqrt(x: BigDecimal, mc: MathContext, context: ExecutionContext): BigDecimal? {
        require(x.signum() >= 0)
        if (x.signum() == 0) return BigDecimal.ZERO

        val targetPrec = mc.precision + 8
        val exp = x.precision() - x.scale() - 1
        var y = BigDecimal.ONE.scaleByPowerOfTen(exp / 2)
        if (y.signum() == 0) y = BigDecimal.ONE

        val maxIter = context.budget.maxIterations
        var curPrec = 16.coerceAtMost(targetPrec)
        var stepMc = MathContext(curPrec, RoundingMode.HALF_EVEN)

        // Fase 1: raddoppio progressivo della precisione fino a targetPrec
        var iter = 0
        while (curPrec < targetPrec && iter < maxIter) {
            if (context.checkpoint() != null) return null
            // 2 passi per raddoppiare con margine di sicurezza
            val next = y.add(x.divide(y, stepMc), stepMc).divide(MathConstants.TWO, stepMc)
            y = next
            iter++
            val diff = y.multiply(y, stepMc).subtract(x.round(stepMc), stepMc).abs()
            if (diff.compareTo(x.abs().multiply(tolerance((curPrec - 4).coerceAtLeast(2)), stepMc)) <= 0) {
                curPrec = minOf(targetPrec, curPrec * 2)
                stepMc = MathContext(curPrec, RoundingMode.HALF_EVEN)
            }
        }

        // Fase 2: rifinitura finale a piena precisione targetPrec
        val fullMc = MathContext(targetPrec, RoundingMode.HALF_EVEN)
        val tol = tolerance(mc.precision + 2)
        while (iter < maxIter) {
            if (context.checkpoint() != null) return null
            val next = y.add(x.divide(y, fullMc), fullMc).divide(MathConstants.TWO, fullMc)
            val diff = next.subtract(y, fullMc).abs()
            y = next
            iter++
            if (diff.compareTo(y.abs().multiply(tol, fullMc)) <= 0) {
                return y.round(mc)
            }
        }
        return null
    }

    /** Radice cubica via Newton-Raphson a raddoppio di precisione: `y_{k+1} = (2*y_k + x / y_k^2) / 3`. */
    fun cbrt(x: BigDecimal, mc: MathContext, context: ExecutionContext): BigDecimal? {
        if (x.signum() == 0) return BigDecimal.ZERO
        val negative = x.signum() < 0
        val absX = x.abs()

        val targetPrec = mc.precision + 8
        val exp = absX.precision() - absX.scale() - 1
        var y = BigDecimal.ONE.scaleByPowerOfTen(exp / 3)
        if (y.signum() == 0) y = BigDecimal.ONE

        val maxIter = context.budget.maxIterations
        var curPrec = 16.coerceAtMost(targetPrec)
        var stepMc = MathContext(curPrec, RoundingMode.HALF_EVEN)
        var iter = 0

        while (curPrec < targetPrec && iter < maxIter) {
            if (context.checkpoint() != null) return null
            val y2 = y.multiply(y, stepMc)
            val next = MathConstants.TWO.multiply(y, stepMc)
                .add(absX.divide(y2, stepMc), stepMc)
                .divide(MathConstants.THREE, stepMc)
            val diff = next.subtract(y, stepMc).abs()
            y = next
            iter++
            if (diff.compareTo(y.abs().multiply(tolerance((curPrec - 4).coerceAtLeast(2)), stepMc)) <= 0) {
                curPrec = minOf(targetPrec, curPrec * 2)
                stepMc = MathContext(curPrec, RoundingMode.HALF_EVEN)
            }
        }

        val fullMc = MathContext(targetPrec, RoundingMode.HALF_EVEN)
        val tol = tolerance(mc.precision + 2)
        while (iter < maxIter) {
            if (context.checkpoint() != null) return null
            val y2 = y.multiply(y, fullMc)
            val next = MathConstants.TWO.multiply(y, fullMc)
                .add(absX.divide(y2, fullMc), fullMc)
                .divide(MathConstants.THREE, fullMc)
            val diff = next.subtract(y, fullMc).abs()
            y = next
            iter++
            if (diff.compareTo(y.abs().multiply(tol, fullMc)) <= 0) {
                val res = y.round(mc)
                return if (negative) res.negate() else res
            }
        }
        return null
    }

    /** Esponenziazione binaria con esponente intero `exp >= 0`. */
    fun powInt(base: BigDecimal, exp: Int, mc: MathContext, context: ExecutionContext): BigDecimal? {
        require(exp >= 0)
        if (exp == 0) return BigDecimal.ONE
        var result = BigDecimal.ONE
        var factor = base
        var rem = exp
        while (rem > 0) {
            if (context.checkpoint() != null) return null
            if ((rem and 1) != 0) {
                result = result.multiply(factor, mc)
            }
            rem = rem ushr 1
            if (rem > 0) {
                factor = factor.multiply(factor, mc)
            }
        }
        return result
    }

    /**
     * Esponenziale `exp(x)` tramite riduzione per `ln(2)`, halving adattivo `2^m`, serie di Taylor
     * e squaring finale.
     */
    fun exp(x: BigDecimal, mc: MathContext, context: ExecutionContext): BigDecimal? {
        if (x.signum() == 0) return BigDecimal.ONE
        if (mc.precision > HighPrecisionAgmMath.AGM_THRESHOLD_PRECISION) {
            return HighPrecisionAgmMath.expNewton(x, mc, context)
        }

        val m = when {
            mc.precision <= 150 -> 6
            mc.precision <= 600 -> 10
            mc.precision <= 2_000 -> 15
            else -> 20
        }
        val workMc = MathContext(mc.precision + m + 12, RoundingMode.HALF_EVEN)
        val ln2 = MathConstants.ln2(workMc, context) ?: return null
        val kBd = x.divide(ln2, workMc).setScale(0, RoundingMode.HALF_EVEN)
        val k = kBd.toInt()
        val r = x.subtract(kBd.multiply(ln2, workMc), workMc)

        val divisor = BigDecimal.valueOf(1L shl m)
        val rSmall = r.divide(divisor, workMc)

        var sum = BigDecimal.ONE
        var term = BigDecimal.ONE
        val tol = tolerance(workMc.precision - 2)
        val maxIter = context.budget.maxIterations
        var converged = false
        for (n in 1..maxIter) {
            if (context.checkpoint() != null) return null
            term = term.multiply(rSmall, workMc).divide(BigDecimal.valueOf(n.toLong()), workMc)
            sum = sum.add(term, workMc)
            if (term.abs().compareTo(tol) <= 0) {
                converged = true
                break
            }
        }
        if (!converged) return null

        // Squaring m volte.
        var res = sum
        repeat(m) {
            if (context.checkpoint() != null) return null
            res = res.multiply(res, workMc)
        }

        // Moltiplicazione per 2^k.
        if (k != 0) {
            val absK = if (k < 0) -k else k
            val pow2 = powInt(MathConstants.TWO, absK, workMc, context) ?: return null
            res = if (k > 0) res.multiply(pow2, workMc) else res.divide(pow2, workMc)
        }
        return res.round(mc)
    }

    /**
     * Logaritmo naturale `ln(x)` per `x > 0` tramite riduzione decimale `x = m * 10^e`,
     * radici quadrate adattive per portare `m` vicino a 1, e serie `atanh`.
     */
    fun ln(x: BigDecimal, mc: MathContext, context: ExecutionContext): BigDecimal? {
        require(x.signum() > 0)
        if (x.compareTo(BigDecimal.ONE) == 0) return BigDecimal.ZERO
        if (mc.precision > HighPrecisionAgmMath.AGM_THRESHOLD_PRECISION) {
            return HighPrecisionAgmMath.lnAgm(x, mc, context)
        }

        val rootSteps = when {
            mc.precision <= 150 -> 5
            mc.precision <= 600 -> 8
            mc.precision <= 2_000 -> 11
            else -> 14
        }
        val workMc = MathContext(mc.precision + rootSteps + 12, RoundingMode.HALF_EVEN)
        val exp10 = x.precision() - x.scale() - 1
        var m = x.scaleByPowerOfTen(-exp10) // m in [1, 10)

        repeat(rootSteps) {
            m = sqrt(m, workMc, context) ?: return null
        }

        val t = m.subtract(BigDecimal.ONE, workMc).divide(m.add(BigDecimal.ONE, workMc), workMc)
        val t2 = t.multiply(t, workMc)
        var term = t
        var sum = t
        val tol = tolerance(workMc.precision - 2)
        val maxIter = context.budget.maxIterations
        var converged = false
        for (k in 1..maxIter) {
            if (context.checkpoint() != null) return null
            term = term.multiply(t2, workMc)
            val add = term.divide(BigDecimal.valueOf(2L * k + 1L), workMc)
            sum = sum.add(add, workMc)
            if (add.abs().compareTo(tol) <= 0) {
                converged = true
                break
            }
        }
        if (!converged) return null

        val lnM = sum.multiply(BigDecimal.valueOf(2L shl rootSteps), workMc)
        val total = if (exp10 != 0) {
            val ln10 = MathConstants.ln10(workMc, context) ?: return null
            lnM.add(BigDecimal.valueOf(exp10.toLong()).multiply(ln10, workMc), workMc)
        } else {
            lnM
        }
        return total.round(mc)
    }

    /**
     * Calcolo diretto di `ln(x)` per `x in [1, 10)` senza dipendere da `MathConstants.ln10`,
     * rispettando il [CancellationToken] e la scadenza temporale del [context] del chiamante.
     */
    fun lnDirect(x: BigDecimal, mc: MathContext, context: ExecutionContext): BigDecimal? {
        if (context.checkpoint() != null) return null
        val rootSteps = when {
            mc.precision <= 150 -> 5
            mc.precision <= 600 -> 8
            mc.precision <= 2_000 -> 11
            else -> 14
        }
        val workMc = MathContext(mc.precision + rootSteps + 12, RoundingMode.HALF_EVEN)
        var m = x
        repeat(rootSteps) {
            m = sqrt(m, workMc, context) ?: return null
        }
        val t = m.subtract(BigDecimal.ONE, workMc).divide(m.add(BigDecimal.ONE, workMc), workMc)
        val t2 = t.multiply(t, workMc)
        var term = t
        var sum = t
        val tol = tolerance(workMc.precision - 2)
        val maxIter = context.budget.maxIterations.coerceAtLeast(2_000)
        for (k in 1..maxIter) {
            if (context.checkpoint() != null) return null
            term = term.multiply(t2, workMc)
            val add = term.divide(BigDecimal.valueOf(2L * k + 1L), workMc)
            sum = sum.add(add, workMc)
            if (add.abs().compareTo(tol) <= 0) {
                return sum.multiply(BigDecimal.valueOf(2L shl rootSteps), workMc).round(mc)
            }
        }
        return null
    }

    /**
     * Calcola `(sin(r), cos(r))` per `|r| <= pi/4` tramite halving adattivo dell'angolo,
     * serie di Taylor alternata e formule di duplicazione.
     */
    fun sinCosReduced(r: BigDecimal, mc: MathContext, context: ExecutionContext): Pair<BigDecimal, BigDecimal>? {
        if (mc.precision > HighPrecisionAgmMath.AGM_THRESHOLD_PRECISION) {
            return HighPrecisionAgmMath.sinCosNewton(r, mc, context)
        }
        val halving = when {
            mc.precision <= 200 -> 0
            mc.precision <= 1_000 -> 6
            mc.precision <= 2_500 -> 10
            else -> 14
        }
        val workMc = MathContext(mc.precision + halving + 10, RoundingMode.HALF_EVEN)
        val rSmall = if (halving == 0) r else r.divide(BigDecimal.valueOf(1L shl halving), workMc)
        val r2 = rSmall.multiply(rSmall, workMc)
        val tol = tolerance(workMc.precision - 2)
        val maxIter = context.budget.maxIterations

        // sin(r') = r' - r'^3/3! + r'^5/5! - ...
        var sinSum = rSmall
        var sinTerm = rSmall
        // cos(r') = 1 - r'^2/2! + r'^4/4! - ...
        var cosSum = BigDecimal.ONE
        var cosTerm = BigDecimal.ONE

        var converged = false
        for (k in 1..maxIter) {
            if (context.checkpoint() != null) return null
            val d1 = BigDecimal.valueOf((2L * k - 1L) * (2L * k))
            cosTerm = cosTerm.multiply(r2, workMc).divide(d1, workMc).negate()
            cosSum = cosSum.add(cosTerm, workMc)

            val d2 = BigDecimal.valueOf((2L * k) * (2L * k + 1L))
            sinTerm = sinTerm.multiply(r2, workMc).divide(d2, workMc).negate()
            sinSum = sinSum.add(sinTerm, workMc)

            if (sinTerm.abs().compareTo(tol) <= 0 && cosTerm.abs().compareTo(tol) <= 0) {
                converged = true
                break
            }
        }
        if (!converged) return null

        // Duplicazione halving volte: sin(2t) = 2 sin(t) cos(t), cos(2t) = cos^2(t) - sin^2(t)
        repeat(halving) {
            if (context.checkpoint() != null) return null
            val nextSin = MathConstants.TWO.multiply(sinSum, workMc).multiply(cosSum, workMc)
            val nextCos = cosSum.multiply(cosSum, workMc).subtract(sinSum.multiply(sinSum, workMc), workMc)
            sinSum = nextSin
            cosSum = nextCos
        }

        return Pair(sinSum.round(mc), cosSum.round(mc))
    }

    /**
     * Arcotangente `atan(x)` in radianti tramite simmetria, inversione per `|x| > 1`,
     * riduzione adattiva `atan(t) = 2 * atan(t / (1 + sqrt(1 + t^2)))` e serie di Taylor.
     */
    fun atan(x: BigDecimal, mc: MathContext, context: ExecutionContext): BigDecimal? {
        if (x.signum() == 0) return BigDecimal.ZERO
        if (mc.precision > HighPrecisionAgmMath.AGM_THRESHOLD_PRECISION) {
            return HighPrecisionAgmMath.atanAgm(x, mc, context)
        }
        val negative = x.signum() < 0
        var t = x.abs()

        val steps = when {
            mc.precision <= 150 -> 4
            mc.precision <= 600 -> 8
            mc.precision <= 2_000 -> 10
            else -> 13
        }
        val workMc = MathContext(mc.precision + steps + 12, RoundingMode.HALF_EVEN)
        val inverted = t.compareTo(BigDecimal.ONE) > 0
        if (inverted) {
            t = BigDecimal.ONE.divide(t, workMc)
        }

        repeat(steps) {
            val onePlusT2 = BigDecimal.ONE.add(t.multiply(t, workMc), workMc)
            val root = sqrt(onePlusT2, workMc, context) ?: return null
            t = t.divide(BigDecimal.ONE.add(root, workMc), workMc)
        }

        val t2 = t.multiply(t, workMc)
        var term = t
        var sum = t
        val tol = tolerance(workMc.precision - 2)
        val maxIter = context.budget.maxIterations
        var converged = false
        for (k in 1..maxIter) {
            if (context.checkpoint() != null) return null
            term = term.multiply(t2, workMc).negate()
            val add = term.divide(BigDecimal.valueOf(2L * k + 1L), workMc)
            sum = sum.add(add, workMc)
            if (add.abs().compareTo(tol) <= 0) {
                converged = true
                break
            }
        }
        if (!converged) return null

        var res = sum.multiply(BigDecimal.valueOf(1L shl steps), workMc)
        if (inverted) {
            res = MathConstants.halfPi(workMc).subtract(res, workMc)
        }
        if (negative) res = res.negate()
        return res.round(mc)
    }

    /**
     * Serie di Taylor di `sinh(x) = x + x^3/3! + x^5/5! + ...` per `|x| <= 0.5`:
     * evita qualsiasi cancellazione catastrofica in `(e^x - e^-x) / 2` vicino a 0.
     */
    fun sinhSmall(x: BigDecimal, mc: MathContext, context: ExecutionContext): BigDecimal? {
        if (x.signum() == 0) return BigDecimal.ZERO
        val xExp = x.abs().precision() - x.abs().scale() - 1
        if (mc.precision > HighPrecisionAgmMath.AGM_THRESHOLD_PRECISION && xExp > -(mc.precision / 4).coerceAtLeast(32)) {
            val cancelGuard = (-xExp).coerceAtLeast(0) + 16
            val extMc = MathContext(mc.precision + cancelGuard, RoundingMode.HALF_EVEN)
            val ePos = HighPrecisionAgmMath.expNewton(x, extMc, context) ?: return null
            val eNeg = BigDecimal.ONE.divide(ePos, extMc)
            return ePos.subtract(eNeg, extMc).divide(MathConstants.TWO, mc)
        }
        val workMc = MathContext(mc.precision + 10, RoundingMode.HALF_EVEN)
        val x2 = x.multiply(x, workMc)
        val tol = x.abs().multiply(tolerance(workMc.precision - 2), workMc)
        val maxIter = context.budget.maxIterations.coerceAtLeast(2_000)
        var term = x
        var sum = x
        for (k in 1..maxIter) {
            if (context.checkpoint() != null) return null
            val denom = BigDecimal.valueOf((2L * k) * (2L * k + 1L))
            term = term.multiply(x2, workMc).divide(denom, workMc)
            sum = sum.add(term, workMc)
            if (term.abs().compareTo(tol) <= 0) {
                return sum.round(mc)
            }
        }
        return null
    }

    /**
     * Serie di Taylor di `atanh(x) = x + x^3/3 + x^5/5 + ...` per `|x| <= 0.25`:
     * evita cancellazione vicino a 0 e converge rapidamente anche ad alta precisione.
     */
    fun atanhSmall(x: BigDecimal, mc: MathContext, context: ExecutionContext): BigDecimal? {
        if (x.signum() == 0) return BigDecimal.ZERO
        val xExp = x.abs().precision() - x.abs().scale() - 1
        if (mc.precision > HighPrecisionAgmMath.AGM_THRESHOLD_PRECISION && xExp > -(mc.precision / 4).coerceAtLeast(32)) {
            val cancelGuard = (-xExp).coerceAtLeast(0) + 16
            val extMc = MathContext(mc.precision + cancelGuard, RoundingMode.HALF_EVEN)
            val ratio = BigDecimal.ONE.add(x, extMc).divide(BigDecimal.ONE.subtract(x, extMc), extMc)
            val lnRatio = HighPrecisionAgmMath.lnAgm(ratio, extMc, context) ?: return null
            return lnRatio.divide(MathConstants.TWO, mc)
        }
        val workMc = MathContext(mc.precision + 10, RoundingMode.HALF_EVEN)
        val x2 = x.multiply(x, workMc)
        val tol = x.abs().multiply(tolerance(workMc.precision - 2), workMc)
        val maxIter = context.budget.maxIterations.coerceAtLeast(4_000)
        var term = x
        var sum = x
        for (k in 1..maxIter) {
            if (context.checkpoint() != null) return null
            term = term.multiply(x2, workMc)
            val add = term.divide(BigDecimal.valueOf(2L * k + 1L), workMc)
            sum = sum.add(add, workMc)
            if (add.abs().compareTo(tol) <= 0) {
                return sum.round(mc)
            }
        }
        return null
    }

    private fun tolerance(digits: Int): BigDecimal = BigDecimal.ONE.scaleByPowerOfTen(-digits)
}
