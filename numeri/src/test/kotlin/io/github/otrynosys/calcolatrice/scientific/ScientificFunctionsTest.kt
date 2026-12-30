package io.github.otrynosys.calcolatrice.scientific

import io.github.otrynosys.calcolatrice.kernel.AngleUnit
import io.github.otrynosys.calcolatrice.kernel.ComputationBudget
import io.github.otrynosys.calcolatrice.kernel.DomainErrorKind
import io.github.otrynosys.calcolatrice.kernel.ExecutionContext
import io.github.otrynosys.calcolatrice.kernel.MathError
import io.github.otrynosys.calcolatrice.kernel.MathResult
import io.github.otrynosys.calcolatrice.kernel.NumericalErrorKind
import io.github.otrynosys.calcolatrice.number.ApproxDecimal
import io.github.otrynosys.calcolatrice.number.ExactInteger
import io.github.otrynosys.calcolatrice.number.ExactNumber
import io.github.otrynosys.calcolatrice.number.NumericArithmetic
import io.github.otrynosys.calcolatrice.number.NumericValue
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.math.BigDecimal

/**
 * Test unitari di [ScientificFunctions] e [NumericArithmetic] contro riferimenti indipendenti
 * calcolati con Python 3.12 (`decimal` ad alta precisione).
 */
class ScientificFunctionsTest {

    private fun assertApproxNear(expectedStr: String, actual: MathResult<NumericValue>, tolStr: String = "1e-32") {
        assertTrue(actual is MathResult.Success, "Atteso Success, ottenuto $actual")
        val value = (actual as MathResult.Success).value
        assertTrue(value is ApproxDecimal, "Atteso ApproxDecimal, ottenuto $value")
        val diff = (value as ApproxDecimal).value.subtract(BigDecimal(expectedStr)).abs()
        val tol = BigDecimal(tolStr)
        assertTrue(diff <= tol, "Atteso ~$expectedStr, ottenuto ${value.value} (diff=$diff > $tol)")
    }

    @Test
    fun `radici esatte e irrazionali`() {
        assertEquals(MathResult.Success(ExactInteger.ZERO), ScientificFunctions.sqrt(ExactInteger.ZERO))
        assertEquals(MathResult.Success(ExactInteger.of(3)), ScientificFunctions.sqrt(ExactInteger.of(9)))
        assertEquals(MathResult.Success(ExactNumber.of(9, 4)), ScientificFunctions.sqrt(ExactNumber.of(81, 16)))
        assertEquals(MathResult.Success(ExactInteger.of(-2)), ScientificFunctions.cbrt(ExactInteger.of(-8)))
        assertEquals(MathResult.Success(ExactNumber.of(3, 2)), ScientificFunctions.cbrt(ExactNumber.of(27, 8)))

        assertApproxNear("1.41421356237309504880168872420969807857", ScientificFunctions.sqrt(ExactInteger.of(2)))
        assertApproxNear("1.25992104989487316476721060727822835057", ScientificFunctions.cbrt(ExactInteger.of(2)))
    }

    @Test
    fun `potenze razionali D3 con base negativa e positiva`() {
        assertEquals(MathResult.Success(ExactInteger.of(-2)), NumericArithmetic.pow(ExactInteger.of(-8), ExactNumber.of(1, 3)))
        assertEquals(MathResult.Success(ExactInteger.of(4)), NumericArithmetic.pow(ExactInteger.of(-8), ExactNumber.of(2, 3)))
        assertEquals(MathResult.Success(ExactNumber.of(-1, 2)), NumericArithmetic.pow(ExactInteger.of(-8), ExactNumber.of(-1, 3)))
        assertEquals(MathResult.Success(ExactNumber.of(1, 4)), NumericArithmetic.pow(ExactInteger.of(-8), ExactNumber.of(-2, 3)))
        assertEquals(
            MathResult.Failure(MathError.DomainError(DomainErrorKind.NEGATIVE_EVEN_ROOT)),
            NumericArithmetic.pow(ExactInteger.of(-8), ExactNumber.of(1, 2)),
        )
    }

    @Test
    fun `esponenziale e logaritmi esatti e approssimati`() {
        assertEquals(MathResult.Success(ExactInteger.ONE), ScientificFunctions.exp(ExactInteger.ZERO))
        assertEquals(MathResult.Success(ExactInteger.ZERO), ScientificFunctions.ln(ExactInteger.ONE))
        assertEquals(MathResult.Success(ExactInteger.ZERO), ScientificFunctions.log10(ExactInteger.ONE))
        assertEquals(MathResult.Success(ExactInteger.of(3)), ScientificFunctions.log10(ExactInteger.of(1000)))
        assertEquals(MathResult.Success(ExactInteger.of(-2)), ScientificFunctions.log10(ExactNumber.of(1, 100)))

        assertApproxNear("4.48168907033806482260205546011927581901", ScientificFunctions.exp(ExactNumber.of(3, 2)))
        assertApproxNear("0.69314718055994530941723212145817656808", ScientificFunctions.ln(ExactInteger.of(2)))
        assertApproxNear("0.30102999566398119521373889472449302677", ScientificFunctions.log10(ExactInteger.of(2)))
    }

    @Test
    fun `trigonometria e inverse in radianti e gradi contro riferimenti Python`() {
        // Radianti esatti e approssimati
        assertEquals(MathResult.Success(ExactInteger.ZERO), ScientificFunctions.sin(ExactInteger.ZERO, AngleUnit.RADIANS))
        assertEquals(MathResult.Success(ExactInteger.ONE), ScientificFunctions.cos(ExactInteger.ZERO, AngleUnit.RADIANS))
        assertEquals(MathResult.Success(ExactInteger.ZERO), ScientificFunctions.tan(ExactInteger.ZERO, AngleUnit.RADIANS))
        assertEquals(MathResult.Success(ExactInteger.ZERO), ScientificFunctions.asin(ExactInteger.ZERO, AngleUnit.RADIANS))
        assertEquals(MathResult.Success(ExactInteger.ZERO), ScientificFunctions.acos(ExactInteger.ONE, AngleUnit.RADIANS))
        assertEquals(MathResult.Success(ExactInteger.ZERO), ScientificFunctions.atan(ExactInteger.ZERO, AngleUnit.RADIANS))

        assertApproxNear("0.84147098480789650665250232163029899962", ScientificFunctions.sin(ExactInteger.ONE, AngleUnit.RADIANS))
        assertApproxNear("0.54030230586813971740093660744297660373", ScientificFunctions.cos(ExactInteger.ONE, AngleUnit.RADIANS))
        assertApproxNear("1.55740772465490223050697480745836017308", ScientificFunctions.tan(ExactInteger.ONE, AngleUnit.RADIANS))
        assertApproxNear("0.52359877559829887307710723054658381403", ScientificFunctions.asin(ExactNumber.of(1, 2), AngleUnit.RADIANS))
        assertApproxNear("1.04719755119659774615421446109316762806", ScientificFunctions.acos(ExactNumber.of(1, 2), AngleUnit.RADIANS))
        assertApproxNear("0.78539816339744830961566084581987572104", ScientificFunctions.atan(ExactInteger.ONE, AngleUnit.RADIANS))
        assertApproxNear("1.10714871779409050301706546017853704007", ScientificFunctions.atan(ExactInteger.of(2), AngleUnit.RADIANS))

        // Gradi esatti (teorema di Niven, v2.5 §7.4) e approssimati
        assertEquals(MathResult.Success(ExactNumber.of(1, 2)), ScientificFunctions.sin(ExactInteger.of(30), AngleUnit.DEGREES))
        assertEquals(MathResult.Success(ExactNumber.of(1, 2)), ScientificFunctions.cos(ExactInteger.of(60), AngleUnit.DEGREES))
        assertEquals(MathResult.Success(ExactInteger.ONE), ScientificFunctions.tan(ExactInteger.of(45), AngleUnit.DEGREES))
        assertEquals(MathResult.Success(ExactInteger.of(30)), ScientificFunctions.asin(ExactNumber.of(1, 2), AngleUnit.DEGREES))
        assertEquals(MathResult.Success(ExactInteger.of(60)), ScientificFunctions.acos(ExactNumber.of(1, 2), AngleUnit.DEGREES))
        assertEquals(MathResult.Success(ExactInteger.of(45)), ScientificFunctions.atan(ExactInteger.ONE, AngleUnit.DEGREES))

        assertApproxNear("0.70710678118654752440084436210484903928", ScientificFunctions.sin(ExactInteger.of(45), AngleUnit.DEGREES))
        assertApproxNear("0.86602540378443864676372317075293618347", ScientificFunctions.cos(ExactInteger.of(30), AngleUnit.DEGREES))
    }

    @Test
    fun `precisione configurabile fino a 80 cifre su sqrt(2)`() {
        val ctx = ExecutionContext(ComputationBudget(decimalPrecision = 80))
        val res = ScientificFunctions.sqrt(ExactInteger.of(2), ctx)
        assertApproxNear(
            "1.414213562373095048801688724209698078569671875376948073176679737990732478462107039",
            res,
            tolStr = "1e-75",
        )
    }

    @Test
    fun `errori di dominio, range trigonometrico D9 e overflow`() {
        assertEquals(
            MathResult.Failure(MathError.DomainError(DomainErrorKind.NEGATIVE_EVEN_ROOT)),
            ScientificFunctions.sqrt(ExactInteger.of(-4)),
        )
        assertEquals(
            MathResult.Failure(MathError.DomainError(DomainErrorKind.NON_POSITIVE_LOGARITHM)),
            ScientificFunctions.ln(ExactInteger.ZERO),
        )
        assertEquals(
            MathResult.Failure(MathError.DomainError(DomainErrorKind.NON_POSITIVE_LOGARITHM)),
            ScientificFunctions.log10(ExactInteger.of(-5)),
        )
        assertEquals(
            MathResult.Failure(MathError.DomainError(DomainErrorKind.TRIG_OUT_OF_DOMAIN)),
            ScientificFunctions.tan(ExactInteger.of(90), AngleUnit.DEGREES),
        )
        assertEquals(
            MathResult.Failure(MathError.DomainError(DomainErrorKind.TRIG_OUT_OF_DOMAIN)),
            ScientificFunctions.asin(ExactInteger.of(2)),
        )
        assertEquals(
            MathResult.Failure(MathError.DomainError(DomainErrorKind.TRIG_OUT_OF_DOMAIN)),
            ScientificFunctions.acos(ExactNumber.of(-3, 2)),
        )
        // D9: |x| > 1e100 in radianti -> TrigArgumentRangeExceeded strutturato
        val hugeRad = ExactInteger.of(java.math.BigInteger.TEN.pow(101))
        assertEquals(
            MathResult.Failure(
                MathError.TrigArgumentRangeExceeded(
                    limit = "1e100",
                    functionName = "sin",
                    argumentValue = "1E+101",
                ),
            ),
            ScientificFunctions.sin(hugeRad, AngleUnit.RADIANS),
        )
        // Overflow esponenziale
        assertEquals(
            MathResult.Failure(MathError.NumericalError(NumericalErrorKind.OVERFLOW)),
            ScientificFunctions.exp(ExactInteger.of(100_000)),
        )
    }

    @Test
    fun `confine trigonometrico 10^99, 10^100, 10^100+1, 10^100+10^-50 e 10^101 contro riferimenti Python`() {
        val tol = BigDecimal("1e-32")

        // 10^99 (entro limite): riferimenti Python 3.12 decimal a 300 cifre
        val x99 = ExactInteger.of(java.math.BigInteger.TEN.pow(99))
        assertApproxClose(
            BigDecimal("-0.272511601934365965027706279670516291"),
            ScientificFunctions.sin(x99, AngleUnit.RADIANS),
            tol,
        )
        assertApproxClose(
            BigDecimal("0.962152496650695007709222715085387807"),
            ScientificFunctions.cos(x99, AngleUnit.RADIANS),
            tol,
        )

        // 10^100 (esattamente sul limite): riferimenti Python 3.12 decimal a 300 cifre
        val x100 = ExactInteger.of(java.math.BigInteger.TEN.pow(100))
        assertApproxClose(
            BigDecimal("-0.372376123661276688262086695553164296"),
            ScientificFunctions.sin(x100, AngleUnit.RADIANS),
            tol,
        )
        assertApproxClose(
            BigDecimal("-0.928081905074655343456194643776955928"),
            ScientificFunctions.cos(x100, AngleUnit.RADIANS),
            tol,
        )

        // 10^100 + 1 (appena oltre il limite): confronto esatto senza arrotondamento
        val x100Plus1 = ExactInteger.of(java.math.BigInteger.TEN.pow(100).add(java.math.BigInteger.ONE))
        assertEquals(
            MathResult.Failure(
                MathError.TrigArgumentRangeExceeded(
                    limit = "1e100",
                    functionName = "sin",
                    argumentValue = ">1e100",
                ),
            ),
            ScientificFunctions.sin(x100Plus1, AngleUnit.RADIANS),
        )
        assertEquals(
            MathResult.Failure(
                MathError.TrigArgumentRangeExceeded(
                    limit = "1e100",
                    functionName = "cos",
                    argumentValue = ">1e100",
                ),
            ),
            ScientificFunctions.cos(x100Plus1, AngleUnit.RADIANS),
        )

        // 10^100 + 10^-50 (razionale appena oltre il limite)
        val pow50 = java.math.BigInteger.TEN.pow(50)
        val x100PlusTiny = ExactNumber.of(
            java.math.BigInteger.TEN.pow(150).add(java.math.BigInteger.ONE),
            pow50,
        )
        assertEquals(
            MathResult.Failure(
                MathError.TrigArgumentRangeExceeded(
                    limit = "1e100",
                    functionName = "sin",
                    argumentValue = ">1e100",
                ),
            ),
            ScientificFunctions.sin(x100PlusTiny, AngleUnit.RADIANS),
        )

        // 10^101 (oltre il limite)
        val x101 = ExactInteger.of(java.math.BigInteger.TEN.pow(101))
        assertEquals(
            MathResult.Failure(
                MathError.TrigArgumentRangeExceeded(
                    limit = "1e100",
                    functionName = "cos",
                    argumentValue = "1E+101",
                ),
            ),
            ScientificFunctions.cos(x101, AngleUnit.RADIANS),
        )
    }

    @Test
    fun `formatter coerente a 10 e 34 cifre significative per numeri grandi, piccoli e normali`() {
        val budget = ComputationBudget()
        // Numero grande con 12 cifre '9' iniziali: 10 cifre -> ≈1E+25, 34 cifre -> tutte visibili
        val big = (ApproxDecimal.of(
            BigDecimal("9.999999999990041326413858072473880E+24"),
            budget,
        ) as MathResult.Success).value
        assertEquals("≈1E+25", io.github.otrynosys.calcolatrice.number.ExactResultFormatter.format(big, io.github.otrynosys.calcolatrice.number.DisplayMode.DEC, approxSignificantDigits = 10))
        assertEquals(
            "≈9.99999999999004132641385807247388E+24",
            io.github.otrynosys.calcolatrice.number.ExactResultFormatter.format(big, io.github.otrynosys.calcolatrice.number.DisplayMode.DEC, approxSignificantDigits = 34),
        )

        // Numero piccolo in ramo non scientifico (exp = -5): 10 cifre significative, non 10 decimali
        val smallPlain = (ApproxDecimal.of(
            BigDecimal("0.00001234567890123456789012345678901234"),
            budget,
        ) as MathResult.Success).value
        assertEquals(
            "≈0.0000123456789",
            io.github.otrynosys.calcolatrice.number.ExactResultFormatter.format(smallPlain, io.github.otrynosys.calcolatrice.number.DisplayMode.DEC, approxSignificantDigits = 10),
        )
        assertEquals(
            "≈0.00001234567890123456789012345678901234",
            io.github.otrynosys.calcolatrice.number.ExactResultFormatter.format(smallPlain, io.github.otrynosys.calcolatrice.number.DisplayMode.DEC, approxSignificantDigits = 34),
        )

        // Numero molto piccolo in notazione scientifica (exp = -20)
        val tinySci = (ApproxDecimal.of(
            BigDecimal("1.234567890123456789012345678901234E-20"),
            budget,
        ) as MathResult.Success).value
        assertEquals(
            "≈1.23456789E-20",
            io.github.otrynosys.calcolatrice.number.ExactResultFormatter.format(tinySci, io.github.otrynosys.calcolatrice.number.DisplayMode.DEC, approxSignificantDigits = 10),
        )
        assertEquals(
            "≈1.234567890123456789012345678901234E-20",
            io.github.otrynosys.calcolatrice.number.ExactResultFormatter.format(tinySci, io.github.otrynosys.calcolatrice.number.DisplayMode.DEC, approxSignificantDigits = 34),
        )
    }
}
