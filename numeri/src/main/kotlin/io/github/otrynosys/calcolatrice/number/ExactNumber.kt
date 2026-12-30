package io.github.otrynosys.calcolatrice.number

import io.github.otrynosys.calcolatrice.kernel.Provenance
import java.math.BigInteger

/**
 * Gerarchia dei numeri esatti (v2.5 §7.1):
 * - [ExactInteger]: intero arbitrario (`denominator == 1`).
 * - [ExactRational]: frazione irriducibile con `denominator > 1` e `gcd(|numerator|, denominator) == 1`.
 *
 * Ogni frazione ridotta con denominatore 1 si normalizza automaticamente a [ExactInteger].
 */
sealed class ExactNumber : NumericValue, Comparable<ExactNumber> {
    override val provenance: Provenance get() = Provenance.EXACT
    abstract val numerator: BigInteger
    abstract val denominator: BigInteger
    abstract val isInteger: Boolean
    abstract val signum: Int

    override fun compareTo(other: ExactNumber): Int {
        if (this is ExactInteger && other is ExactInteger) {
            return value.compareTo(other.value)
        }
        return numerator.multiply(other.denominator).compareTo(other.numerator.multiply(denominator))
    }

    companion object {
        val ZERO: ExactInteger get() = ExactInteger.ZERO

        val ONE: ExactInteger get() = ExactInteger.ONE

        val MINUS_ONE: ExactInteger get() = ExactInteger.MINUS_ONE

        fun of(value: BigInteger): ExactInteger = ExactInteger.of(value)

        fun of(value: Long): ExactInteger = ExactInteger.of(value)

        fun of(numerator: BigInteger, denominator: BigInteger): ExactNumber {
            require(denominator.signum() != 0) { "denominatore nullo" }
            if (numerator.signum() == 0) return ExactInteger.ZERO
            var n = numerator
            var d = denominator
            if (d.signum() < 0) {
                n = n.negate()
                d = d.negate()
            }
            if (d == BigInteger.ONE) return ExactInteger.of(n)
            val g = n.gcd(d)
            if (g != BigInteger.ONE) {
                n = n.divide(g)
                d = d.divide(g)
            }
            return if (d == BigInteger.ONE) ExactInteger.of(n) else ExactRational.fromNormalized(n, d)
        }

        fun of(numerator: Long, denominator: Long): ExactNumber =
            of(BigInteger.valueOf(numerator), BigInteger.valueOf(denominator))
    }
}

/**
 * Intero esatto arbitrario (v2.5 §7.1).
 */
class ExactInteger private constructor(
    val value: BigInteger,
) : ExactNumber() {

    override val numerator: BigInteger get() = value

    override val denominator: BigInteger get() = BigInteger.ONE

    override val isInteger: Boolean get() = true

    override val signum: Int get() = value.signum()

    /** Numero di bit della magnitudine `|value|` (simmetrico per positivi e negativi). */
    val magnitudeBits: Int get() = value.abs().bitLength()

    override fun equals(other: Any?): Boolean =
        other is ExactInteger && value == other.value

    override fun hashCode(): Int = 31 * value.hashCode() + BigInteger.ONE.hashCode()

    override fun toString(): String = value.toString()

    companion object {
        @JvmField
        val ZERO: ExactInteger = ExactInteger(BigInteger.ZERO)

        @JvmField
        val ONE: ExactInteger = ExactInteger(BigInteger.ONE)

        @JvmField
        val MINUS_ONE: ExactInteger = ExactInteger(BigInteger.ONE.negate())

        fun of(value: BigInteger): ExactInteger = when (value) {
            BigInteger.ZERO -> ZERO
            BigInteger.ONE -> ONE
            else -> if (value == MINUS_ONE.value) MINUS_ONE else ExactInteger(value)
        }

        fun of(value: Long): ExactInteger = when (value) {
            0L -> ZERO
            1L -> ONE
            -1L -> MINUS_ONE
            else -> ExactInteger(BigInteger.valueOf(value))
        }
    }
}
