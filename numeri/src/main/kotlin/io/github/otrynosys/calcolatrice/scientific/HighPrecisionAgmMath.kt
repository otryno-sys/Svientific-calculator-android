package io.github.otrynosys.calcolatrice.scientific

import io.github.otrynosys.calcolatrice.kernel.ExecutionContext
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import kotlin.math.ceil

/**
 * Algoritmi asintoticamente veloci O(M(p) log p) su [BigDecimal] puro (zero dipendenze esterne,
 * compatibile Android API 24) per portare le funzioni trascendenti fino a 100.000 cifre:
 *
 * - `piGaussLegendre`: algoritmo AGM di Gauss-Legendre / Brent-Salamin per `π` oltre le 100.001
 *   cifre della risorsa offline (necessario per le cifre di guardia interne a 100.000 cifre).
 * - `ln2Agm` e `lnAgm`: formula AGM di Sasaki-Kanada / Brent (`ln(s) = π / (2 * AGM(1, 4/s))`).
 * - `expNewton`: inversione di `ln(y) = r` tramite Newton-Raphson a raddoppio di precisione.
 * - `atanAgm`: AGM complesso (`atan(x) = Im(ln(1 + i*x))`) sul ramo principale `Re > 0`.
 * - `sinCosNewton`: inversione di `atan(t) = r` tramite Newton-Raphson a raddoppio di precisione
 *   seguita da `cos(r) = 1 / sqrt(1 + t^2)` e `sin(r) = t * cos(r)`.
 *
 * Tutti i cicli invocano [ExecutionContext.checkpoint] per supportare annullamento e timeout.
 */
internal object HighPrecisionAgmMath {

    /** Soglia oltre la quale conviene il percorso AGM/Newton rispetto alle serie di Taylor. */
    const val AGM_THRESHOLD_PRECISION: Int = 2_000

    private val FOUR: BigDecimal = BigDecimal.valueOf(4L)
    private val QUARTER: BigDecimal = BigDecimal("0.25")
    private const val LOG2_10: Double = 3.3219280948873626

    /**
     * Calcola `π` a `mc.precision` cifre tramite Gauss-Legendre / Brent-Salamin (convergenza quadratica).
     * Usato solo quando `mc.precision > MathConstants.PI_MAX_SIGNIFICANT_DIGITS` (es. cifre di guardia
     * interne durante valutazioni trascendenti a 100.000 cifre).
     */
    fun piGaussLegendre(mc: MathContext, context: ExecutionContext?): BigDecimal? {
        val targetPrec = mc.precision + 16
        val workMc = MathContext(targetPrec, RoundingMode.HALF_EVEN)
        val ctx = context ?: ExecutionContext()
        val halfSqrt2 = BigDecimalMath.sqrt(BigDecimal("0.5"), workMc, ctx) ?: return null

        var a = BigDecimal.ONE
        var b = halfSqrt2
        var t = QUARTER
        var p = BigDecimal.ONE
        val tol = BigDecimal.ONE.scaleByPowerOfTen(-(targetPrec - 6))

        for (iter in 0 until 64) {
            if (context?.checkpoint() != null) return null
            val aNext = a.add(b, workMc).divide(MathConstants.TWO, workMc)
            val prod = a.multiply(b, workMc)
            val bNext = sqrtWithGuess(prod, aNext, workMc, ctx) ?: return null
            val diff = a.subtract(aNext, workMc)
            t = t.subtract(p.multiply(diff.multiply(diff, workMc), workMc), workMc)
            p = p.multiply(MathConstants.TWO, workMc)
            a = aNext
            b = bNext
            if (a.subtract(b, workMc).abs().compareTo(tol) <= 0) break
        }

        val sum = a.add(b, workMc)
        return sum.multiply(sum, workMc)
            .divide(FOUR.multiply(t, workMc), workMc)
            .round(mc)
    }

    /**
     * Calcola `ln(2)` a `mc.precision` cifre tramite una singola valutazione AGM:
     * `ln(2) = π / (2 * m * AGM(1, 2^(2 - m)))` con `2^m > 10^(p/2 + 10)`.
     */
    fun ln2Agm(mc: MathContext, context: ExecutionContext): BigDecimal? {
        val p = mc.precision
        val m = ceil((p / 2.0 + 12.0) * LOG2_10).toInt().coerceAtLeast(32)
        val workPrec = p + 32
        val workMc = MathContext(workPrec, RoundingMode.HALF_EVEN)

        val piVal = MathConstants.piExtended(workMc, context) ?: return null
        val pow2 = BigDecimalMath.powInt(MathConstants.TWO, m - 2, workMc, context) ?: return null
        val b0 = BigDecimal.ONE.divide(pow2, workMc)
        val agmVal = agmReal(BigDecimal.ONE, b0, workMc, context) ?: return null
        val denom = BigDecimal.valueOf(2L * m.toLong()).multiply(agmVal, workMc)
        return piVal.divide(denom, workMc).round(mc)
    }

    /**
     * Calcola `ln(x)` per `x > 0` ad alta precisione tramite AGM reale:
     * riduce `x = m0 * 2^e2` con `m0 in [1, 2)`, poi `ln(m0) = π / (2 * AGM(1, 4 / (m0 * 2^m))) - m * ln(2)`.
     */
    fun lnAgm(x: BigDecimal, mc: MathContext, context: ExecutionContext): BigDecimal? {
        require(x.signum() > 0)
        if (x.compareTo(BigDecimal.ONE) == 0) return BigDecimal.ZERO
        val p = mc.precision

        // Caso |x - 1| piccolissimo: pochi termini della serie atanh (evita cancellazione).
        val diffFromOne = x.subtract(BigDecimal.ONE).abs()
        if (diffFromOne.signum() > 0) {
            val diffExp = diffFromOne.precision() - diffFromOne.scale() - 1
            if (diffExp < -(p / 4).coerceAtLeast(32)) {
                return lnNearOneSeries(x, mc, context)
            }
        }

        // Extra precisione se x è moderatamente vicino a 1 (es. 1 + 1e-20).
        val cancelDigits = if (diffFromOne.signum() > 0) {
            val diffExp = diffFromOne.precision() - diffFromOne.scale() - 1
            if (diffExp < 0) (-diffExp + 8).coerceAtMost(p) else 0
        } else {
            0
        }

        val effP = p + cancelDigits
        val workPrec = effP + 36
        val workMc = MathContext(workPrec, RoundingMode.HALF_EVEN)

        // Riduzione decimale x = d * 10^e10 con d in [1, 10)
        val exp10 = x.precision() - x.scale() - 1
        val d = x.scaleByPowerOfTen(-exp10)

        // Riduci d in [1, 2) dividendo per 2^k2 (k2 in 0..3)
        var k2 = 0
        var m0 = d
        while (m0.compareTo(MathConstants.TWO) >= 0) {
            m0 = m0.divide(MathConstants.TWO, workMc)
            k2++
        }

        val ln2 = MathConstants.ln2(workMc, context) ?: return null
        val m = ceil((effP / 2.0 + 12.0) * LOG2_10).toInt().coerceAtLeast(32)
        val piVal = MathConstants.piExtended(workMc, context) ?: return null

        val pow2 = BigDecimalMath.powInt(MathConstants.TWO, m - 2, workMc, context) ?: return null
        val b0 = BigDecimal.ONE.divide(m0.multiply(pow2, workMc), workMc)
        val agmVal = agmReal(BigDecimal.ONE, b0, workMc, context) ?: return null
        val lnS = piVal.divide(MathConstants.TWO.multiply(agmVal, workMc), workMc)
        var res = lnS.subtract(BigDecimal.valueOf((m - k2).toLong()).multiply(ln2, workMc), workMc)

        if (exp10 != 0) {
            val ln10 = MathConstants.ln10(workMc, context) ?: return null
            res = res.add(BigDecimal.valueOf(exp10.toLong()).multiply(ln10, workMc), workMc)
        }
        return res.round(mc)
    }

    /**
     * Calcola `exp(x)` ad alta precisione tramite riduzione `x = k * ln(2) + r` (`|r| <= ln(2)/2`),
     * inversione di `ln(y) = r` con Newton-Raphson a raddoppio di precisione, e moltiplicazione per `2^k`.
     */
    fun expNewton(x: BigDecimal, mc: MathContext, context: ExecutionContext): BigDecimal? {
        if (x.signum() == 0) return BigDecimal.ONE
        val p = mc.precision
        val workPrec = p + 32
        val workMc = MathContext(workPrec, RoundingMode.HALF_EVEN)

        val ln2 = MathConstants.ln2(workMc, context) ?: return null
        val kBd = x.divide(ln2, workMc).setScale(0, RoundingMode.HALF_EVEN)
        val k = kBd.toInt()
        val r = x.subtract(kBd.multiply(ln2, workMc), workMc)

        var y: BigDecimal = if (r.signum() == 0) {
            BigDecimal.ONE
        } else {
            val rExp = r.precision() - r.scale() - 1
            if (rExp < -(p / 4).coerceAtLeast(32)) {
                expSmallSeries(r, workMc, context) ?: return null
            } else {
                // Inizializzazione veloce a 200 cifre con Taylor
                val initPrec = minOf(200, workPrec)
                val initMc = MathContext(initPrec, RoundingMode.HALF_EVEN)
                var cur = BigDecimalMath.exp(r.round(initMc), initMc, context) ?: return null

                // Piano di raddoppio di precisione fino a workPrec
                val steps = buildDoublingPlan(initPrec, workPrec)
                for (stepP in steps) {
                    if (context.checkpoint() != null) return null
                    val stepMc = MathContext(stepP + 16, RoundingMode.HALF_EVEN)
                    val lnCur = if (stepP <= AGM_THRESHOLD_PRECISION) {
                        BigDecimalMath.ln(cur, stepMc, context)
                    } else {
                        lnAgm(cur, stepMc, context)
                    } ?: return null
                    val delta = r.round(stepMc).subtract(lnCur, stepMc)
                    cur = cur.add(cur.multiply(delta, stepMc), stepMc).round(MathContext(stepP + 4, RoundingMode.HALF_EVEN))
                }
                cur
            }
        }

        if (k != 0) {
            val absK = if (k < 0) -k else k
            val pow2 = BigDecimalMath.powInt(MathConstants.TWO, absK, workMc, context) ?: return null
            y = if (k > 0) y.multiply(pow2, workMc) else y.divide(pow2, workMc)
        }
        return y.round(mc)
    }

    /**
     * Calcola `atan(x)` in radianti ad alta precisione tramite AGM complesso:
     * per `0 < t <= 1`, `z = (1 + i*t) / sqrt(1 + t^2)` ha `|z| = 1` e `arg(z) = atan(t)`.
     * Posto `w = z * 2^m`, `ln(w) = m*ln(2) + i*atan(t) = π / (2 * AGM(1, 4/w))`, quindi
     * se `AGM(1, 4/w) = u + i*v`, allora `atan(t) = -π * v / (2 * (u^2 + v^2))`.
     */
    fun atanAgm(x: BigDecimal, mc: MathContext, context: ExecutionContext): BigDecimal? {
        if (x.signum() == 0) return BigDecimal.ZERO
        val negative = x.signum() < 0
        var t = x.abs()
        val p = mc.precision

        val workPrec = p + 36
        val workMc = MathContext(workPrec, RoundingMode.HALF_EVEN)

        val inverted = t.compareTo(BigDecimal.ONE) > 0
        if (inverted) {
            t = BigDecimal.ONE.divide(t, workMc)
        }

        val tExp = t.precision() - t.scale() - 1
        var res: BigDecimal = if (tExp < -(p / 4).coerceAtLeast(32)) {
            atanSmallSeries(t, workMc, context) ?: return null
        } else {
            val onePlusT2 = BigDecimal.ONE.add(t.multiply(t, workMc), workMc)
            val norm = BigDecimalMath.sqrt(onePlusT2, workMc, context) ?: return null
            val m = ceil((p / 2.0 + 12.0) * LOG2_10).toInt().coerceAtLeast(32)
            val pow2 = BigDecimalMath.powInt(MathConstants.TWO, m - 2, workMc, context) ?: return null
            val scale = BigDecimal.ONE.divide(norm.multiply(pow2, workMc), workMc)

            // 4 / w = (1 - i*t) / (sqrt(1 + t^2) * 2^(m-2))
            val b0Re = scale
            val b0Im = t.multiply(scale, workMc).negate()

            val (u, v) = agmComplex(BigDecimal.ONE, BigDecimal.ZERO, b0Re, b0Im, workMc, context)
                ?: return null
            val piVal = MathConstants.piExtended(workMc, context) ?: return null
            val denom = MathConstants.TWO.multiply(u.multiply(u, workMc).add(v.multiply(v, workMc), workMc), workMc)
            piVal.multiply(v.negate(), workMc).divide(denom, workMc)
        }

        if (inverted) {
            val piVal = MathConstants.piExtended(workMc, context) ?: return null
            res = piVal.divide(MathConstants.TWO, workMc).subtract(res, workMc)
        }
        if (negative) res = res.negate()
        return res.round(mc)
    }

    /**
     * Calcola `(sin(r), cos(r))` per `|r| <= pi/4` ad alta precisione invertendo `atan(t) = r`
     * con Newton-Raphson a raddoppio di precisione: `t_{k+1} = t_k + (1 + t_k^2) * (r - atan(t_k))`,
     * quindi `cos(r) = 1 / sqrt(1 + t^2)` e `sin(r) = t * cos(r)`.
     */
    fun sinCosNewton(r: BigDecimal, mc: MathContext, context: ExecutionContext): Pair<BigDecimal, BigDecimal>? {
        if (r.signum() == 0) return Pair(BigDecimal.ZERO, BigDecimal.ONE)
        val p = mc.precision
        val workPrec = p + 32
        val workMc = MathContext(workPrec, RoundingMode.HALF_EVEN)

        val rExp = r.abs().precision() - r.abs().scale() - 1
        if (rExp < -(p / 4).coerceAtLeast(32)) {
            return sinCosSmallSeries(r, workMc, context)?.let { (s, c) -> Pair(s.round(mc), c.round(mc)) }
        }

        // Inizializzazione veloce a 200 cifre
        val initPrec = minOf(200, workPrec)
        val initMc = MathContext(initPrec, RoundingMode.HALF_EVEN)
        val (s0, c0) = BigDecimalMath.sinCosReduced(r.round(initMc), initMc, context) ?: return null
        var t = s0.divide(c0, initMc)

        val steps = buildDoublingPlan(initPrec, workPrec)
        for (stepP in steps) {
            if (context.checkpoint() != null) return null
            val stepMc = MathContext(stepP + 16, RoundingMode.HALF_EVEN)
            val atanT = if (stepP <= AGM_THRESHOLD_PRECISION) {
                BigDecimalMath.atan(t, stepMc, context)
            } else {
                atanAgm(t, stepMc, context)
            } ?: return null
            val onePlusT2 = BigDecimal.ONE.add(t.multiply(t, stepMc), stepMc)
            val delta = r.round(stepMc).subtract(atanT, stepMc)
            t = t.add(onePlusT2.multiply(delta, stepMc), stepMc).round(MathContext(stepP + 4, RoundingMode.HALF_EVEN))
        }

        val onePlusT2 = BigDecimal.ONE.add(t.multiply(t, workMc), workMc)
        val sec = BigDecimalMath.sqrt(onePlusT2, workMc, context) ?: return null
        val cosVal = BigDecimal.ONE.divide(sec, workMc)
        val sinVal = t.multiply(cosVal, workMc)
        return Pair(sinVal.round(mc), cosVal.round(mc))
    }

    /** AGM reale: `a_{n+1} = (a_n + b_n) / 2`, `b_{n+1} = sqrt(a_n * b_n)`. */
    private fun agmReal(
        a0: BigDecimal,
        b0: BigDecimal,
        workMc: MathContext,
        context: ExecutionContext,
    ): BigDecimal? {
        var a = a0
        var b = b0
        val tol = BigDecimal.ONE.scaleByPowerOfTen(-(workMc.precision - 6))
        for (iter in 0 until 80) {
            if (context.checkpoint() != null) return null
            val aNext = a.add(b, workMc).divide(MathConstants.TWO, workMc)
            val prod = a.multiply(b, workMc)
            val bNext = sqrtWithGuess(prod, aNext, workMc, context) ?: return null
            a = aNext
            b = bNext
            if (a.subtract(b, workMc).abs().compareTo(tol) <= 0) {
                return a.add(b, workMc).divide(MathConstants.TWO, workMc)
            }
        }
        return null
    }

    /**
     * AGM complesso sul ramo principale (`Re(b) > 0`):
     * `a_{n+1} = (a_n + b_n)/2`, `b_{n+1} = sqrt(a_n * b_n)`.
     */
    private fun agmComplex(
        a0Re: BigDecimal,
        a0Im: BigDecimal,
        b0Re: BigDecimal,
        b0Im: BigDecimal,
        workMc: MathContext,
        context: ExecutionContext,
    ): Pair<BigDecimal, BigDecimal>? {
        var aRe = a0Re
        var aIm = a0Im
        var bRe = b0Re
        var bIm = b0Im
        val tol = BigDecimal.ONE.scaleByPowerOfTen(-(workMc.precision - 6))

        for (iter in 0 until 80) {
            if (context.checkpoint() != null) return null
            val nextARe = aRe.add(bRe, workMc).divide(MathConstants.TWO, workMc)
            val nextAIm = aIm.add(bIm, workMc).divide(MathConstants.TWO, workMc)

            // prod = a * b
            val prodRe = aRe.multiply(bRe, workMc).subtract(aIm.multiply(bIm, workMc), workMc)
            val prodIm = aRe.multiply(bIm, workMc).add(aIm.multiply(bRe, workMc), workMc)

            // Radice quadrata complessa principale (Re > 0):
            // r = sqrt(prodRe^2 + prodIm^2)
            // u = sqrt((r + prodRe) / 2), v = prodIm / (2 * u)
            val r2 = prodRe.multiply(prodRe, workMc).add(prodIm.multiply(prodIm, workMc), workMc)
            val r = sqrtWithGuess(r2, prodRe.abs(), workMc, context) ?: return null
            val halfRPlusRe = r.add(prodRe, workMc).divide(MathConstants.TWO, workMc)
            val nextBRe = sqrtWithGuess(halfRPlusRe, nextARe.abs(), workMc, context) ?: return null
            val nextBIm = if (prodIm.signum() == 0) {
                BigDecimal.ZERO
            } else {
                prodIm.divide(MathConstants.TWO.multiply(nextBRe, workMc), workMc)
            }

            aRe = nextARe
            aIm = nextAIm
            bRe = nextBRe
            bIm = nextBIm

            val dRe = aRe.subtract(bRe, workMc).abs()
            val dIm = aIm.subtract(bIm, workMc).abs()
            if (dRe.compareTo(tol) <= 0 && dIm.compareTo(tol) <= 0) {
                return Pair(
                    aRe.add(bRe, workMc).divide(MathConstants.TWO, workMc),
                    aIm.add(bIm, workMc).divide(MathConstants.TWO, workMc),
                )
            }
        }
        return null
    }

    /**
     * Radice quadrata `sqrt(x)` ad alta precisione: usa sempre il raddoppio di precisione di
     * [BigDecimalMath.sqrt] (O(M(p))), evitando iterazioni ripetute a piena precisione quando la
     * stima iniziale ha meno di `p/2` cifre esatte.
     */
    private fun sqrtWithGuess(
        x: BigDecimal,
        @Suppress("UNUSED_PARAMETER") guess: BigDecimal,
        mc: MathContext,
        context: ExecutionContext,
    ): BigDecimal? = BigDecimalMath.sqrt(x, mc, context)

    /** Piano crescente di precisioni di raddoppio da `initPrec` fino a `targetPrec`. */
    private fun buildDoublingPlan(initPrec: Int, targetPrec: Int): List<Int> {
        val rev = mutableListOf<Int>()
        var cur = targetPrec
        while (cur > initPrec) {
            rev.add(cur)
            cur = (cur + 1) / 2
        }
        return rev.asReversed()
    }

    private fun lnNearOneSeries(x: BigDecimal, mc: MathContext, context: ExecutionContext): BigDecimal? {
        val workMc = MathContext(mc.precision + 16, RoundingMode.HALF_EVEN)
        val t = x.subtract(BigDecimal.ONE, workMc).divide(x.add(BigDecimal.ONE, workMc), workMc)
        val t2 = t.multiply(t, workMc)
        var term = t
        var sum = t
        val tol = t.abs().multiply(BigDecimal.ONE.scaleByPowerOfTen(-(workMc.precision - 2)), workMc)
        for (k in 1..256) {
            if (context.checkpoint() != null) return null
            term = term.multiply(t2, workMc)
            val add = term.divide(BigDecimal.valueOf(2L * k + 1L), workMc)
            sum = sum.add(add, workMc)
            if (add.abs().compareTo(tol) <= 0) {
                return sum.multiply(MathConstants.TWO, workMc).round(mc)
            }
        }
        return null
    }

    private fun expSmallSeries(r: BigDecimal, workMc: MathContext, context: ExecutionContext): BigDecimal? {
        var sum = BigDecimal.ONE
        var term = BigDecimal.ONE
        val tol = BigDecimal.ONE.scaleByPowerOfTen(-(workMc.precision - 2))
        for (n in 1..256) {
            if (context.checkpoint() != null) return null
            term = term.multiply(r, workMc).divide(BigDecimal.valueOf(n.toLong()), workMc)
            sum = sum.add(term, workMc)
            if (term.abs().compareTo(tol) <= 0) return sum
        }
        return null
    }

    private fun atanSmallSeries(t: BigDecimal, workMc: MathContext, context: ExecutionContext): BigDecimal? {
        val t2 = t.multiply(t, workMc)
        var term = t
        var sum = t
        val tol = t.abs().multiply(BigDecimal.ONE.scaleByPowerOfTen(-(workMc.precision - 2)), workMc)
        for (k in 1..256) {
            if (context.checkpoint() != null) return null
            term = term.multiply(t2, workMc).negate()
            val add = term.divide(BigDecimal.valueOf(2L * k + 1L), workMc)
            sum = sum.add(add, workMc)
            if (add.abs().compareTo(tol) <= 0) return sum
        }
        return null
    }

    private fun sinCosSmallSeries(
        r: BigDecimal,
        workMc: MathContext,
        context: ExecutionContext,
    ): Pair<BigDecimal, BigDecimal>? {
        val r2 = r.multiply(r, workMc)
        var sinSum = r
        var sinTerm = r
        var cosSum = BigDecimal.ONE
        var cosTerm = BigDecimal.ONE
        val tol = BigDecimal.ONE.scaleByPowerOfTen(-(workMc.precision - 2))
        for (k in 1..256) {
            if (context.checkpoint() != null) return null
            val d1 = BigDecimal.valueOf((2L * k - 1L) * (2L * k))
            cosTerm = cosTerm.multiply(r2, workMc).divide(d1, workMc).negate()
            cosSum = cosSum.add(cosTerm, workMc)

            val d2 = BigDecimal.valueOf((2L * k) * (2L * k + 1L))
            sinTerm = sinTerm.multiply(r2, workMc).divide(d2, workMc).negate()
            sinSum = sinSum.add(sinTerm, workMc)

            if (sinTerm.abs().compareTo(tol) <= 0 && cosTerm.abs().compareTo(tol) <= 0) {
                return Pair(sinSum, cosSum)
            }
        }
        return null
    }
}
