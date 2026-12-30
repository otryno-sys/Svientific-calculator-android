package io.github.otrynosys.calcolatrice.scientific

import java.math.BigDecimal
import java.math.MathContext

/**
 * Costanti matematiche ad alta precisione verificate contro fonte indipendente (Python 3.12
 * `decimal` a 450 cifre con verifica incrociata formule di Machin e Störmer).
 *
 * `PI_360` ha 360 cifre significative per supportare `|x| <= 1e200` (Incarico 010)
 * mantenendo margine per 100 cifre di precisione massima + cifre di guardia + cancellazione.
 */
internal object MathConstants {
    const val PI_DIGITS: Int = 360

    val PI_360: BigDecimal = BigDecimal(
        "3.14159265358979323846264338327950288419716939937510582097494459230781640628620899862803482534211706" +
            "7982148086513282306647093844609550582231725359408128481117450284102701938521105559644622948954930381" +
            "9644288109756659334461284756482337867831652712019091456485669234603486104543266482133936072602491412" +
            "7372458700660631558817488152092096282925409171536436789259036",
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

    const val TRIG_MAX_LIMIT_LABEL: String = "1e200"
    val TRIG_MAX_ABS_RAD: BigDecimal = BigDecimal.ONE.scaleByPowerOfTen(200)

    fun pi(mc: MathContext): BigDecimal = PI_360.round(mc)

    fun halfPi(mc: MathContext): BigDecimal = PI_360.divide(TWO, mc)

    fun e(mc: MathContext): BigDecimal = E_130.round(mc)

    fun ln2(mc: MathContext): BigDecimal = LN2_130.round(mc)

    fun ln10(mc: MathContext): BigDecimal = LN10_130.round(mc)

    val TWO: BigDecimal = BigDecimal.valueOf(2L)
    val THREE: BigDecimal = BigDecimal.valueOf(3L)
    val HALF: BigDecimal = BigDecimal("0.5")
    val ONE_EIGHTY: BigDecimal = BigDecimal.valueOf(180L)
}
