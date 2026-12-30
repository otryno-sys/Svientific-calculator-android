package io.github.otrynosys.calcolatrice.number

import java.math.BigInteger

/**
 * Razionale esatto normalizzato (v2.5 §7.1): denominatore positivo, `gcd(|num|, den) = 1`,
 * zero unico `0/1`.
 *
 * Nell'Incarico 004 serve solo a rappresentare i letterali (D4). La distinzione tra
 * `ExactInteger` ed `ExactRational` e l'aritmetica verranno introdotte con il modulo numerico.
 */
class ExactRational private constructor(
    val numerator: BigInteger,
    val denominator: BigInteger,
) : Comparable<ExactRational> {

    val isInteger: Boolean get() = denominator == BigInteger.ONE

    val signum: Int get() = numerator.signum()

    override fun compareTo(other: ExactRational): Int =
        numerator.multiply(other.denominator).compareTo(other.numerator.multiply(denominator))

    override fun equals(other: Any?): Boolean =
        other is ExactRational && numerator == other.numerator && denominator == other.denominator

    override fun hashCode(): Int = 31 * numerator.hashCode() + denominator.hashCode()

    override fun toString(): String = if (isInteger) numerator.toString() else "$numerator/$denominator"

    companion object {
        @JvmField
        val ZERO: ExactRational = ExactRational(BigInteger.ZERO, BigInteger.ONE)

        @JvmField
        val ONE: ExactRational = ExactRational(BigInteger.ONE, BigInteger.ONE)

        fun of(numerator: BigInteger, denominator: BigInteger): ExactRational {
            require(denominator.signum() != 0) { "denominatore nullo" }
            if (numerator.signum() == 0) return ZERO
            var n = numerator
            var d = denominator
            if (d.signum() < 0) {
                n = n.negate()
                d = d.negate()
            }
            val g = n.gcd(d)
            if (g != BigInteger.ONE) {
                n = n.divide(g)
                d = d.divide(g)
            }
            return ExactRational(n, d)
        }

        fun of(value: Long): ExactRational = of(BigInteger.valueOf(value), BigInteger.ONE)

        fun of(numerator: Long, denominator: Long): ExactRational =
            of(BigInteger.valueOf(numerator), BigInteger.valueOf(denominator))
    }
}
