package io.github.otrynosys.calcolatrice.number

import io.github.otrynosys.calcolatrice.kernel.ComputationBudget
import io.github.otrynosys.calcolatrice.kernel.DomainErrorKind
import io.github.otrynosys.calcolatrice.kernel.ExactResource
import io.github.otrynosys.calcolatrice.kernel.ExecutionContext
import io.github.otrynosys.calcolatrice.kernel.MathError
import io.github.otrynosys.calcolatrice.kernel.MathResult
import java.math.BigInteger
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.ln

/**
 * Aritmetica esatta su [ExactInteger] ed [ExactRational] (v2.5 §7.3, §9).
 *
 * Operazioni supportate: `+`, `-`, `*`, `/`, negazione, `abs`, `mod` euclideo (D5),
 * fattoriale `!` su interi non negativi, potenze con esponente intero (`0^0 = 1`, D1).
 *
 * Politica di overflow esatto: `STRICT_ERROR` (D7) — il superamento di `maxExactIntegerBits`
 * o `maxExactRationalBits` restituisce [MathError.ExactLimitExceeded] con
 * `approximationAvailable = true` senza alcuna degradazione silenziosa.
 */
object ExactArithmetic {

    private val LN_2 = ln(2.0)

    fun add(
        a: ExactNumber,
        b: ExactNumber,
        context: ExecutionContext = ExecutionContext(),
    ): MathResult<ExactNumber> {
        context.checkpoint()?.let { return MathResult.Failure(it) }
        if (a is ExactInteger && b is ExactInteger) {
            return checkedInteger(a.value.add(b.value), context.budget)
        }
        val g = a.denominator.gcd(b.denominator)
        val aDenReduced = a.denominator.divide(g)
        val bDenReduced = b.denominator.divide(g)
        val num = a.numerator.multiply(bDenReduced).add(b.numerator.multiply(aDenReduced))
        val den = aDenReduced.multiply(b.denominator)
        return checkedNumber(ExactNumber.of(num, den), context.budget)
    }

    fun add(a: ExactNumber, b: ExactNumber, budget: ComputationBudget): MathResult<ExactNumber> =
        add(a, b, ExecutionContext(budget))

    fun subtract(
        a: ExactNumber,
        b: ExactNumber,
        context: ExecutionContext = ExecutionContext(),
    ): MathResult<ExactNumber> {
        context.checkpoint()?.let { return MathResult.Failure(it) }
        if (a is ExactInteger && b is ExactInteger) {
            return checkedInteger(a.value.subtract(b.value), context.budget)
        }
        val g = a.denominator.gcd(b.denominator)
        val aDenReduced = a.denominator.divide(g)
        val bDenReduced = b.denominator.divide(g)
        val num = a.numerator.multiply(bDenReduced).subtract(b.numerator.multiply(aDenReduced))
        val den = aDenReduced.multiply(b.denominator)
        return checkedNumber(ExactNumber.of(num, den), context.budget)
    }

    fun subtract(a: ExactNumber, b: ExactNumber, budget: ComputationBudget): MathResult<ExactNumber> =
        subtract(a, b, ExecutionContext(budget))

    fun multiply(
        a: ExactNumber,
        b: ExactNumber,
        context: ExecutionContext = ExecutionContext(),
    ): MathResult<ExactNumber> {
        context.checkpoint()?.let { return MathResult.Failure(it) }
        if (a.signum == 0 || b.signum == 0) return MathResult.Success(ExactInteger.ZERO)

        if (a is ExactInteger && b is ExactInteger) {
            val minBits = a.magnitudeBits.toLong() + b.magnitudeBits.toLong() - 1L
            if (minBits > context.budget.maxExactIntegerBits) {
                return exactOverflow(ExactResource.INTEGER_BITS, context.budget.maxExactIntegerBits)
            }
            return checkedInteger(a.value.multiply(b.value), context.budget)
        }

        // Riduzione incrociata: il risultato num/den è già ai minimi termini.
        val g1 = a.numerator.gcd(b.denominator)
        val g2 = b.numerator.gcd(a.denominator)
        val n1 = a.numerator.divide(g1)
        val d2 = b.denominator.divide(g1)
        val n2 = b.numerator.divide(g2)
        val d1 = a.denominator.divide(g2)

        val isResultInt = d1 == BigInteger.ONE && d2 == BigInteger.ONE
        val resource = if (isResultInt) ExactResource.INTEGER_BITS else ExactResource.RATIONAL_BITS
        val limit = if (isResultInt) context.budget.maxExactIntegerBits else context.budget.maxExactRationalBits

        val minNumBits = n1.abs().bitLength().toLong() + n2.abs().bitLength().toLong() - 1L
        val minDenBits = d1.bitLength().toLong() + d2.bitLength().toLong() - 1L
        if (minNumBits > limit || minDenBits > limit) {
            return exactOverflow(resource, limit)
        }

        val num = n1.multiply(n2)
        val den = d1.multiply(d2)
        val result = if (den == BigInteger.ONE) ExactInteger.of(num) else ExactRational.fromNormalized(num, den)
        return checkedNumber(result, context.budget)
    }

    fun multiply(a: ExactNumber, b: ExactNumber, budget: ComputationBudget): MathResult<ExactNumber> =
        multiply(a, b, ExecutionContext(budget))

    fun divide(
        a: ExactNumber,
        b: ExactNumber,
        context: ExecutionContext = ExecutionContext(),
    ): MathResult<ExactNumber> {
        context.checkpoint()?.let { return MathResult.Failure(it) }
        if (b.signum == 0) return MathResult.Failure(MathError.DivisionByZero())
        if (a.signum == 0) return MathResult.Success(ExactInteger.ZERO)

        val reciprocal = ExactNumber.of(b.denominator, b.numerator)
        return multiply(a, reciprocal, context)
    }

    fun divide(a: ExactNumber, b: ExactNumber, budget: ComputationBudget): MathResult<ExactNumber> =
        divide(a, b, ExecutionContext(budget))

    fun negate(
        a: ExactNumber,
        context: ExecutionContext = ExecutionContext(),
    ): MathResult<ExactNumber> {
        context.checkpoint()?.let { return MathResult.Failure(it) }
        if (a.signum == 0) return MathResult.Success(ExactInteger.ZERO)
        val result = when (a) {
            is ExactInteger -> ExactInteger.of(a.value.negate())
            is ExactRational -> ExactRational.fromNormalized(a.numerator.negate(), a.denominator)
        }
        return checkedNumber(result, context.budget)
    }

    fun negate(a: ExactNumber, budget: ComputationBudget): MathResult<ExactNumber> =
        negate(a, ExecutionContext(budget))

    fun abs(
        a: ExactNumber,
        context: ExecutionContext = ExecutionContext(),
    ): MathResult<ExactNumber> {
        context.checkpoint()?.let { return MathResult.Failure(it) }
        val result = when {
            a.signum >= 0 -> a
            a is ExactInteger -> ExactInteger.of(a.value.abs())
            a is ExactRational -> ExactRational.fromNormalized(a.numerator.abs(), a.denominator)
            else -> a
        }
        return checkedNumber(result, context.budget)
    }

    fun abs(a: ExactNumber, budget: ComputationBudget): MathResult<ExactNumber> =
        abs(a, ExecutionContext(budget))

    /**
     * Resto euclideo `r = a - |b| * floor(a / |b|)` con `0 <= r < |b|` (D5, v2.5 §7.3.2).
     * Con `b == 0` restituisce [MathError.DivisionByZero].
     */
    fun mod(
        a: ExactNumber,
        b: ExactNumber,
        context: ExecutionContext = ExecutionContext(),
    ): MathResult<ExactNumber> {
        context.checkpoint()?.let { return MathResult.Failure(it) }
        if (b.signum == 0) return MathResult.Failure(MathError.DivisionByZero())
        if (a.signum == 0) return MathResult.Success(ExactInteger.ZERO)

        if (a is ExactInteger && b is ExactInteger) {
            val absB = b.value.abs()
            val rem = a.value.mod(absB)
            return checkedInteger(rem, context.budget)
        }

        // a = n1/d1, |b| = |n2|/d2 -> a / |b| = (n1*d2) / (d1*|n2|) = P / Q, Q > 0.
        val p = a.numerator.multiply(b.denominator)
        val q = a.denominator.multiply(b.numerator.abs())
        val remEucl = p.mod(q) // BigInteger.mod garantisce 0 <= remEucl < q
        val den = a.denominator.multiply(b.denominator)
        return checkedNumber(ExactNumber.of(remEucl, den), context.budget)
    }

    fun mod(a: ExactNumber, b: ExactNumber, budget: ComputationBudget): MathResult<ExactNumber> =
        mod(a, b, ExecutionContext(budget))

    /**
     * Fattoriale esatto `n!` su interi non negativi (v2.5 §7.3.2).
     * - Razionale non intero → `DomainError(NON_INTEGER_FACTORIAL)`.
     * - Intero negativo → `DomainError(NEGATIVE_FACTORIAL)`.
     * - Superamento di `maxExactIntegerBits` → `ExactLimitExceeded(INTEGER_BITS, approximationAvailable = true)`.
     */
    fun factorial(
        n: ExactNumber,
        context: ExecutionContext = ExecutionContext(),
    ): MathResult<ExactInteger> {
        context.checkpoint()?.let { return MathResult.Failure(it) }
        if (n !is ExactInteger) {
            return MathResult.Failure(MathError.DomainError(DomainErrorKind.NON_INTEGER_FACTORIAL))
        }
        val sign = n.value.signum()
        if (sign < 0) {
            return MathResult.Failure(MathError.DomainError(DomainErrorKind.NEGATIVE_FACTORIAL))
        }
        if (sign == 0 || n.value == BigInteger.ONE) {
            return MathResult.Success(ExactInteger.ONE)
        }

        val limit = context.budget.maxExactIntegerBits
        if (n.value.bitLength() > 31 || n.value > MAX_INT_BIG) {
            return exactOverflow(ExactResource.INTEGER_BITS, limit)
        }

        val k = n.value.toInt()
        // Lower bound rigoroso di Stirling: k! > sqrt(2*pi*k) * (k/e)^k per ogni k >= 1.
        val stirlingLowerBits = floor((k * ln(k.toDouble()) - k + 0.5 * ln(2.0 * PI * k)) / LN_2) + 1.0
        if (stirlingLowerBits > limit) {
            return exactOverflow(ExactResource.INTEGER_BITS, limit)
        }

        // Prodotto a blocchi / binario con controlli cooperativi e controllo bit ad ogni passo.
        val product = productRange(2, k, limit, context)
            ?: return context.checkpoint()?.let { MathResult.Failure(it) }
                ?: exactOverflow(ExactResource.INTEGER_BITS, limit)

        return checkedInteger(product, context.budget)
    }

    fun factorial(n: ExactNumber, budget: ComputationBudget): MathResult<ExactInteger> =
        factorial(n, ExecutionContext(budget))

    /**
     * Potenza esatta con esponente intero (D1, v2.5 §7.3.2):
     * - `0^0 = 1`;
     * - `0^k` con `k < 0` → `DivisionByZero`;
     * - stima preventiva dei bit e controllo durante l'esponenziazione binaria.
     */
    fun pow(
        base: ExactNumber,
        exponent: ExactInteger,
        context: ExecutionContext = ExecutionContext(),
    ): MathResult<ExactNumber> {
        context.checkpoint()?.let { return MathResult.Failure(it) }

        val expSign = exponent.signum
        if (expSign == 0) return MathResult.Success(ExactInteger.ONE) // D1: 0^0 = 1

        if (base.signum == 0) {
            return if (expSign < 0) {
                MathResult.Failure(MathError.DivisionByZero())
            } else {
                MathResult.Success(ExactInteger.ZERO)
            }
        }

        if (base == ExactInteger.ONE) return MathResult.Success(ExactInteger.ONE)
        if (base == ExactInteger.MINUS_ONE) {
            return MathResult.Success(if (exponent.value.testBit(0)) ExactInteger.MINUS_ONE else ExactInteger.ONE)
        }

        val effectiveBase = if (expSign < 0) {
            ExactNumber.of(base.denominator, base.numerator)
        } else {
            base
        }
        val absExp = exponent.value.abs()

        if (absExp == BigInteger.ONE) {
            return checkedNumber(effectiveBase, context.budget)
        }

        val isResultInt = effectiveBase is ExactInteger
        val resource = if (isResultInt) ExactResource.INTEGER_BITS else ExactResource.RATIONAL_BITS
        val limit = if (isResultInt) context.budget.maxExactIntegerBits else context.budget.maxExactRationalBits

        // Qualsiasi |base| != 0, 1 con esponente > Int.MAX_VALUE supera qualsiasi limite di bit Int.
        if (absExp.bitLength() > 31 || absExp > MAX_INT_BIG) {
            return exactOverflow(resource, limit)
        }
        val e = absExp.toInt()

        val num = effectiveBase.numerator
        val den = effectiveBase.denominator
        val numAbsBits = num.abs().bitLength()
        val denBits = den.bitLength()

        // Lower bound esatto: per |x| >= 2, bitLength(|x|^e) >= e * (bitLength(|x|) - 1) + 1.
        if (numAbsBits >= 2 && e.toLong() * (numAbsBits - 1).toLong() + 1L > limit) {
            return exactOverflow(resource, limit)
        }
        if (denBits >= 2 && e.toLong() * (denBits - 1).toLong() + 1L > limit) {
            return exactOverflow(resource, limit)
        }

        val powNum = checkedPow(num, e, limit, context)
            ?: return context.checkpoint()?.let { MathResult.Failure(it) }
                ?: exactOverflow(resource, limit)

        if (den == BigInteger.ONE) {
            return checkedInteger(powNum, context.budget)
        }

        val powDen = checkedPow(den, e, limit, context)
            ?: return context.checkpoint()?.let { MathResult.Failure(it) }
                ?: exactOverflow(resource, limit)

        // gcd(|num|, den) == 1 => gcd(|num|^e, den^e) == 1.
        return checkedNumber(ExactRational.fromNormalized(powNum, powDen), context.budget)
    }

    fun pow(base: ExactNumber, exponent: ExactInteger, budget: ComputationBudget): MathResult<ExactNumber> =
        pow(base, exponent, ExecutionContext(budget))

    /**
     * Prodotto iterativo `lo * (lo+1) * ... * hi` tramite coda `ArrayDeque` (product tree)
     * con controllo di cancellazione/timeout e del limite di bit ad ogni combinazione.
     * Restituisce `null` se interrotto o oltre [bitLimit].
     */
    private fun productRange(
        lo: Int,
        hi: Int,
        bitLimit: Int,
        context: ExecutionContext,
    ): BigInteger? {
        if (lo > hi) return BigInteger.ONE
        val queue = ArrayDeque<BigInteger>()
        var acc = 1L
        for (i in lo..hi) {
            if ((i and 255) == 0 && context.checkpoint() != null) return null
            if (acc <= Long.MAX_VALUE / i) {
                acc *= i
            } else {
                queue.addLast(BigInteger.valueOf(acc))
                acc = i.toLong()
            }
        }
        queue.addLast(BigInteger.valueOf(acc))

        while (queue.size > 1) {
            if (context.checkpoint() != null) return null
            val a = queue.removeFirst()
            val b = queue.removeFirst()
            val minBits = a.bitLength().toLong() + b.bitLength().toLong() - 1L
            if (minBits > bitLimit) return null
            val prod = a.multiply(b)
            if (prod.bitLength() > bitLimit) return null
            queue.addLast(prod)
        }
        return queue.removeFirst()
    }

    /**
     * Esponenziazione binaria iterativa di `base^exp` con controllo preventivo e ad ogni passo
     * del limite di bit e del checkpoint di esecuzione.
     * Restituisce `null` se interrotta o oltre [bitLimit].
     */
    private fun checkedPow(
        base: BigInteger,
        exp: Int,
        bitLimit: Int,
        context: ExecutionContext,
    ): BigInteger? {
        var result = BigInteger.ONE
        var factor = base
        var remaining = exp
        while (remaining > 0) {
            if (context.checkpoint() != null) return null
            if ((remaining and 1) != 0) {
                val minBits = result.abs().bitLength().toLong() + factor.abs().bitLength().toLong() - 1L
                if (minBits > bitLimit) return null
                result = result.multiply(factor)
                if (result.abs().bitLength() > bitLimit) return null
            }
            remaining = remaining ushr 1
            if (remaining > 0) {
                val minSqBits = 2L * factor.abs().bitLength().toLong() - 1L
                if (minSqBits > bitLimit) return null
                factor = factor.multiply(factor)
                if (factor.abs().bitLength() > bitLimit) return null
            }
        }
        return result
    }

    private fun checkedInteger(value: BigInteger, budget: ComputationBudget): MathResult<ExactInteger> {
        val exact = ExactInteger.of(value)
        return if (exact.magnitudeBits > budget.maxExactIntegerBits) {
            exactOverflow(ExactResource.INTEGER_BITS, budget.maxExactIntegerBits)
        } else {
            MathResult.Success(exact)
        }
    }

    private fun checkedNumber(value: ExactNumber, budget: ComputationBudget): MathResult<ExactNumber> = when (value) {
        is ExactInteger -> if (value.magnitudeBits > budget.maxExactIntegerBits) {
            exactOverflow(ExactResource.INTEGER_BITS, budget.maxExactIntegerBits)
        } else {
            MathResult.Success(value)
        }

        is ExactRational -> if (value.maxComponentBits > budget.maxExactRationalBits) {
            exactOverflow(ExactResource.RATIONAL_BITS, budget.maxExactRationalBits)
        } else {
            MathResult.Success(value)
        }
    }

    private fun exactOverflow(resource: ExactResource, limit: Int): MathResult.Failure =
        MathResult.Failure(
            MathError.ExactLimitExceeded(
                resource = resource,
                limit = limit,
                approximationAvailable = true,
            ),
        )

    private val MAX_INT_BIG: BigInteger = BigInteger.valueOf(Int.MAX_VALUE.toLong())
}
