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

    /** Radice quadrata via Newton-Raphson: `y_{k+1} = (y_k + x / y_k) / 2`. */
    fun sqrt(x: BigDecimal, mc: MathContext, context: ExecutionContext): BigDecimal? {
        require(x.signum() >= 0)
        if (x.signum() == 0) return BigDecimal.ZERO

        val workMc = MathContext(mc.precision + 6, RoundingMode.HALF_EVEN)
        val exp = x.precision() - x.scale() - 1
        // Stima iniziale con ordine di grandezza esatto: 10^(exp/2).
        var y = BigDecimal.ONE.scaleByPowerOfTen(exp / 2)
        if (y.signum() == 0) y = BigDecimal.ONE

        val tol = tolerance(mc.precision + 2)
        val maxIter = context.budget.maxIterations
        for (i in 0 until maxIter) {
            if (context.checkpoint() != null) return null
            val next = y.add(x.divide(y, workMc), workMc).divide(MathConstants.TWO, workMc)
            val diff = next.subtract(y, workMc).abs()
            y = next
            if (diff.compareTo(y.abs().multiply(tol, workMc)) <= 0) {
                return y.round(mc)
            }
        }
        return null
    }

    /** Radice cubica via Newton-Raphson: `y_{k+1} = (2*y_k + x / y_k^2) / 3`. */
    fun cbrt(x: BigDecimal, mc: MathContext, context: ExecutionContext): BigDecimal? {
        if (x.signum() == 0) return BigDecimal.ZERO
        val negative = x.signum() < 0
        val absX = x.abs()

        val workMc = MathContext(mc.precision + 6, RoundingMode.HALF_EVEN)
        val exp = absX.precision() - absX.scale() - 1
        var y = BigDecimal.ONE.scaleByPowerOfTen(exp / 3)
        if (y.signum() == 0) y = BigDecimal.ONE

        val tol = tolerance(mc.precision + 2)
        val maxIter = context.budget.maxIterations
        for (i in 0 until maxIter) {
            if (context.checkpoint() != null) return null
            val y2 = y.multiply(y, workMc)
            val next = MathConstants.TWO.multiply(y, workMc)
                .add(absX.divide(y2, workMc), workMc)
                .divide(MathConstants.THREE, workMc)
            val diff = next.subtract(y, workMc).abs()
            y = next
            if (diff.compareTo(y.abs().multiply(tol, workMc)) <= 0) {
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
     * Esponenziale `exp(x)` tramite riduzione per `ln(2)`, halving `2^m`, serie di Taylor
     * e squaring finale.
     */
    fun exp(x: BigDecimal, mc: MathContext, context: ExecutionContext): BigDecimal? {
        if (x.signum() == 0) return BigDecimal.ONE

        val workMc = MathContext(mc.precision + 10, RoundingMode.HALF_EVEN)
        val ln2 = MathConstants.ln2(workMc)
        val kBd = x.divide(ln2, workMc).setScale(0, RoundingMode.HALF_EVEN)
        val k = kBd.toInt()
        val r = x.subtract(kBd.multiply(ln2, workMc), workMc)

        // Halving: r' = r / 64 (|r'| < 0.006 -> convergenza rapidissima della serie di Taylor).
        val m = 6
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
     * radici quadrate ripetute per portare `m` vicino a 1, e serie `atanh`.
     */
    fun ln(x: BigDecimal, mc: MathContext, context: ExecutionContext): BigDecimal? {
        require(x.signum() > 0)
        if (x.compareTo(BigDecimal.ONE) == 0) return BigDecimal.ZERO

        val workMc = MathContext(mc.precision + 12, RoundingMode.HALF_EVEN)
        val exp10 = x.precision() - x.scale() - 1
        var m = x.scaleByPowerOfTen(-exp10) // m in [1, 10)

        // 5 radici quadrate portano m in [1, 10^(1/32) ≈ 1.075], quindi t = (m-1)/(m+1) < 0.036.
        val rootSteps = 5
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
            lnM.add(BigDecimal.valueOf(exp10.toLong()).multiply(MathConstants.ln10(workMc), workMc), workMc)
        } else {
            lnM
        }
        return total.round(mc)
    }

    /**
     * Calcola `(sin(r), cos(r))` per `|r| <= pi/4` tramite serie di Taylor alternata.
     */
    fun sinCosReduced(r: BigDecimal, mc: MathContext, context: ExecutionContext): Pair<BigDecimal, BigDecimal>? {
        val workMc = MathContext(mc.precision + 8, RoundingMode.HALF_EVEN)
        val r2 = r.multiply(r, workMc)
        val tol = tolerance(workMc.precision - 2)
        val maxIter = context.budget.maxIterations

        // sin(r) = r - r^3/3! + r^5/5! - ...
        var sinSum = r
        var sinTerm = r
        // cos(r) = 1 - r^2/2! + r^4/4! - ...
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
        return Pair(sinSum.round(mc), cosSum.round(mc))
    }

    /**
     * Arcotangente `atan(x)` in radianti tramite simmetria, inversione per `|x| > 1`,
     * riduzione `atan(t) = 2 * atan(t / (1 + sqrt(1 + t^2)))` e serie di Taylor.
     */
    fun atan(x: BigDecimal, mc: MathContext, context: ExecutionContext): BigDecimal? {
        if (x.signum() == 0) return BigDecimal.ZERO
        val negative = x.signum() < 0
        var t = x.abs()

        val workMc = MathContext(mc.precision + 12, RoundingMode.HALF_EVEN)
        val inverted = t.compareTo(BigDecimal.ONE) > 0
        if (inverted) {
            t = BigDecimal.ONE.divide(t, workMc)
        }

        // 4 riduzioni portano t in [0, tan(pi/64) ≈ 0.0491].
        val steps = 4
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

    private fun tolerance(digits: Int): BigDecimal = BigDecimal.ONE.scaleByPowerOfTen(-digits)
}
