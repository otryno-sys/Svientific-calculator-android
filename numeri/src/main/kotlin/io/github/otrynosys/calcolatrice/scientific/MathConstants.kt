package io.github.otrynosys.calcolatrice.scientific

import java.math.BigDecimal
import java.math.MathContext

/**
 * Costanti matematiche ad alta precisione verificate contro fonte indipendente (Python 3.12
 * `decimal` a 300 cifre / formula di Machin).
 *
 * `PI_260` ha 260 cifre significative (>= 250 cifre come richiesto da D9, v2.5 §7.6).
 */
internal object MathConstants {
    const val PI_DIGITS: Int = 260

    val PI_260: BigDecimal = BigDecimal(
        "3.1415926535897932384626433832795028841971693993751058209749445923078164062862089986280348253421170679" +
            "8214808651328230664709384460955058223172535940812848111745028410270193852110555964462294895493038196" +
            "442881097566593344612847564823378678316527120190914564856692",
    )

    val E_130: BigDecimal = BigDecimal(
        "2.7182818284590452353602874713526624977572470936999595749669676277240766303535475945713821785251664274" +
            "274663919320030599218174135966",
    )

    val LN2_130: BigDecimal = BigDecimal(
        "0.6931471805599453094172321214581765680755001343602552541206800094933936219696947156058633269964186875" +
            "420014810205706857336855202357",
    )

    val LN10_130: BigDecimal = BigDecimal(
        "2.3025850929940456840179914546843642076011014886287729760333279009675726096773524802359972050895982983" +
            "419677840422862486334095254650",
    )

    val TRIG_MAX_ABS_RAD: BigDecimal = BigDecimal.ONE.scaleByPowerOfTen(100)

    fun pi(mc: MathContext): BigDecimal = PI_260.round(mc)

    fun halfPi(mc: MathContext): BigDecimal = PI_260.divide(TWO, mc)

    fun e(mc: MathContext): BigDecimal = E_130.round(mc)

    fun ln2(mc: MathContext): BigDecimal = LN2_130.round(mc)

    fun ln10(mc: MathContext): BigDecimal = LN10_130.round(mc)

    val TWO: BigDecimal = BigDecimal.valueOf(2L)
    val THREE: BigDecimal = BigDecimal.valueOf(3L)
    val HALF: BigDecimal = BigDecimal("0.5")
    val ONE_EIGHTY: BigDecimal = BigDecimal.valueOf(180L)
}
