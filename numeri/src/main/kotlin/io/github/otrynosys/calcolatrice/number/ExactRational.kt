package io.github.otrynosys.calcolatrice.number

import java.math.BigInteger

/**
 * Razionale esatto strettamente non intero, normalizzato (v2.5 §7.1):
 * `denominator > 1`, `gcd(|numerator|, denominator) == 1`.
 *
 * Le frazioni con `denominator == 1` vengono normalizzate a [ExactInteger] tramite [ExactNumber.of]
 * o [ExactRational.of].
 */
class ExactRational private constructor(
    override val numerator: BigInteger,
    override val denominator: BigInteger,
) : ExactNumber() {

    override val isInteger: Boolean get() = false

    override val signum: Int get() = numerator.signum()

    /** Massimo numero di bit tra `|numerator|` e `denominator`. */
    val maxComponentBits: Int
        get() = maxOf(numerator.abs().bitLength(), denominator.bitLength())

    override fun equals(other: Any?): Boolean =
        other is ExactRational && numerator == other.numerator && denominator == other.denominator

    override fun hashCode(): Int = 31 * numerator.hashCode() + denominator.hashCode()

    override fun toString(): String = "$numerator/$denominator"

    companion object {
        internal fun fromNormalized(numerator: BigInteger, denominator: BigInteger): ExactRational {
            require(denominator > BigInteger.ONE) { "denominatore deve essere > 1 per ExactRational" }
            return ExactRational(numerator, denominator)
        }

        /** Crea un [ExactNumber] normalizzato ([ExactInteger] se il denominatore ridotto è 1). */
        fun of(numerator: BigInteger, denominator: BigInteger): ExactNumber =
            ExactNumber.of(numerator, denominator)

        fun of(numerator: Long, denominator: Long): ExactNumber =
            ExactNumber.of(numerator, denominator)
    }
}
