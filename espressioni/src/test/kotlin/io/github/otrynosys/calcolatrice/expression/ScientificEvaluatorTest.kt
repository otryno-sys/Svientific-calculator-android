package io.github.otrynosys.calcolatrice.expression

import io.github.otrynosys.calcolatrice.kernel.AngleUnit
import io.github.otrynosys.calcolatrice.kernel.DomainErrorKind
import io.github.otrynosys.calcolatrice.kernel.MathError
import io.github.otrynosys.calcolatrice.kernel.MathResult
import io.github.otrynosys.calcolatrice.number.ApproxDecimal
import io.github.otrynosys.calcolatrice.number.DisplayMode
import io.github.otrynosys.calcolatrice.number.ExactInteger
import io.github.otrynosys.calcolatrice.number.ExactNumber
import io.github.otrynosys.calcolatrice.number.ExactResultFormatter
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/**
 * Test end-to-end del valutatore scientifico [ScientificEvaluator] (Incarico 007),
 * incluso il test matematico principale con riferimento indipendente `-2937/116`.
 */
class ScientificEvaluatorTest {

    @Test
    fun `test matematico principale combinato contro riferimento esatto -2937 fratto 116`() {
        val expression =
            "((√(2)^8 - 3^4) / (5/7 + 2/3)) + (sin(π/7)^2 + cos(π/7)^2) × ln(e^3) - √(81/16) + 7!/(5!×2!)"

        val res = ScientificEvaluator.evaluate(expression)
        assertTrue(res is MathResult.Success, "Atteso Success, ottenuto $res")
        val value = (res as MathResult.Success).value
        assertTrue(value is ApproxDecimal, "Contenendo funzioni trascendenti, il risultato deve essere ApproxDecimal")
        assertFalse(value.isExact)

        val expectedExactDec = BigDecimal(-2937).divide(BigDecimal(116), MathContext(40, RoundingMode.HALF_EVEN))
        val diff = (value as ApproxDecimal).value.subtract(expectedExactDec).abs()
        assertTrue(
            diff <= BigDecimal("1e-30"),
            "Scarto eccessivo da -2937/116: ottenuto=${value.value}, atteso=$expectedExactDec, diff=$diff",
        )

        // Formattazione a 10 cifre significative predefinite e 34 estese con prefisso ≈.
        assertEquals("≈-25.31896552", ExactResultFormatter.format(value, DisplayMode.DEC))
        assertEquals("≈-25.31896552", ExactResultFormatter.format(value, DisplayMode.FRAZ))
        val full34 = ExactResultFormatter.format(
            value,
            DisplayMode.DEC,
            approxSignificantDigits = ExactResultFormatter.EXTENDED_APPROX_SIGNIFICANT_DIGITS,
        )!!
        assertTrue(full34.startsWith("≈-25.318965517241379310344827586"), "Ottenuto: $full34")
    }

    @Test
    fun `casi esatti B2 e conservazione dell'esattezza senza degradazione silenziosa`() {
        assertEquals(MathResult.Success(ExactInteger.ZERO), ScientificEvaluator.evaluate("sin(π)"))
        assertEquals(MathResult.Success(ExactNumber.of(1, 2)), ScientificEvaluator.evaluate("sin(π/6)"))
        assertEquals(MathResult.Success(ExactNumber.of(1, 2)), ScientificEvaluator.evaluate("cos(π/3)"))
        assertEquals(MathResult.Success(ExactInteger.ZERO), ScientificEvaluator.evaluate("cos(π/2)"))
        assertEquals(MathResult.Success(ExactInteger.ONE), ScientificEvaluator.evaluate("tan(π/4)"))
        assertEquals(
            MathResult.Failure(MathError.DomainError(DomainErrorKind.TRIG_OUT_OF_DOMAIN)),
            ScientificEvaluator.evaluate("tan(π/2)"),
        )
        assertEquals(MathResult.Success(ExactInteger.ONE), ScientificEvaluator.evaluate("ln(e)"))
        assertEquals(MathResult.Success(ExactNumber.of(9, 4)), ScientificEvaluator.evaluate("√(81/16)"))

        // B2: sqrt(2)^2 NON viene semplificato simbolicamente e resta ≈ 2.
        val sqrt2Sq = ScientificEvaluator.evaluate("sqrt(2)^2") as MathResult.Success
        assertTrue(sqrt2Sq.value is ApproxDecimal)
        assertEquals("≈2", ExactResultFormatter.format(sqrt2Sq.value, DisplayMode.DEC))
    }

    @Test
    fun `composizione di funzioni, parentesi annidate, moltiplicazioni implicite, potenze negative e gradi`() {
        // Combinazione interamente esatta in radianti: sin(π/6) + ln(e) + log(10) + √(9) + 5! = 251/2
        val exactCombo = ScientificEvaluator.evaluate("sin(π÷6) + ln(e) + log(10) + √(9) + 5!")
        assertEquals(MathResult.Success(ExactNumber.of(251, 2)), exactCombo)

        // Modalità gradi: 2sin(30) + cos(60)^-1 = 1 + 2 = 3 (esatto!)
        val degEnv = EvaluationEnvironment(angleUnit = AngleUnit.DEGREES)
        assertEquals(
            MathResult.Success(ExactInteger.of(3)),
            ScientificEvaluator.evaluate("2sin(30) + (cos(60))^-1", degEnv),
        )

        // Identità fondamentale con composizione e parentesi annidate: exp(ln(5)) ≈ 5
        val expLn = ScientificEvaluator.evaluate("exp(ln(5))") as MathResult.Success
        assertTrue(expLn.value is ApproxDecimal)
        val diff = (expLn.value as ApproxDecimal).value.subtract(BigDecimal(5)).abs()
        assertTrue(diff <= BigDecimal("1e-30"))
    }

    @Test
    fun `errori di dominio e divisione per zero nelle espressioni scientifiche`() {
        assertEquals(
            MathResult.Failure(MathError.DomainError(DomainErrorKind.NEGATIVE_EVEN_ROOT)),
            ScientificEvaluator.evaluate("√(-9)"),
        )
        assertEquals(
            MathResult.Failure(MathError.DomainError(DomainErrorKind.NON_POSITIVE_LOGARITHM)),
            ScientificEvaluator.evaluate("ln(1 - 1)"),
        )
        assertEquals(
            MathResult.Failure(MathError.DomainError(DomainErrorKind.TRIG_OUT_OF_DOMAIN)),
            ScientificEvaluator.evaluate("asin(3/2)"),
        )
        assertEquals(
            MathResult.Failure(MathError.DivisionByZero()),
            ScientificEvaluator.evaluate("1 / sin(π)"),
        )
    }

    @Test
    fun `Incarico 008 Test 1 — precisione a 34 cifre e visualizzazione 10 vs 34 cifre`() {
        val expr = "(sin(10^100)^2 + cos(10^100)^2) × ln(e^3) " +
            "+ sqrt(99999999999999999999999999999999999999999999999999) " +
            "- cbrt(987654321098765432109876543210987654321) + 10!"

        val res = ScientificEvaluator.evaluate(expr)
        assertTrue(res is MathResult.Success, "Atteso Success, ottenuto $res")
        val value = (res as MathResult.Success).value
        assertTrue(value is ApproxDecimal)

        // Riferimento indipendente Python 3.12 decimal a 300 cifre:
        val ref = BigDecimal("9999999999990041326413858.072473880")
        val diff = (value as ApproxDecimal).value.subtract(ref).abs()
        assertTrue(diff <= BigDecimal("1e-8"), "Scarto eccessivo: ottenuto=${value.value}, ref=$ref, diff=$diff")

        assertEquals("≈1E+25", ExactResultFormatter.format(value, DisplayMode.DEC, approxSignificantDigits = 10))
        assertEquals(
            "≈9.99999999999004132641385807247388E+24",
            ExactResultFormatter.format(value, DisplayMode.DEC, approxSignificantDigits = 34),
        )
    }

    @Test
    fun `Incarico 010 Fase A — espressione completa con 10^100+1 contro riferimento 600 cifre`() {
        val expr = "sqrt(144) + sin(10^100 + 1) + cos(10^100 + 1) + ln(e^10) + 10!"
        val res = ScientificEvaluator.evaluate(expr)
        assertTrue(res is MathResult.Success, "Atteso Success, ottenuto $res")
        val value = (res as MathResult.Success).value
        assertTrue(value is ApproxDecimal)

        val ref = BigDecimal("3628820.8297492372398830140994379539149369")
        val diff = (value as ApproxDecimal).value.subtract(ref).abs()
        assertTrue(diff <= BigDecimal("1e-26"), "Scarto eccessivo: ottenuto=${value.value}, ref=$ref, diff=$diff")

        assertEquals(
            "≈3628820.83",
            ExactResultFormatter.format(value, DisplayMode.DEC, approxSignificantDigits = 10),
        )
        assertEquals(
            "≈3628820.829749237239883014099437954",
            ExactResultFormatter.format(value, DisplayMode.DEC, approxSignificantDigits = 34),
        )
    }

    @Test
    fun `Incarico 008 Test 2 aggiornato a 1e200 — errore strutturato con funzione responsabile e valore oltre limite`() {
        val expr = "sin(10^201) + cos(10^201) + ln(e^10) + sqrt(144) + 10!"
        assertEquals(
            MathResult.Failure(
                MathError.TrigArgumentRangeExceeded(
                    limit = "1e200",
                    functionName = "sin",
                    argumentValue = "1E+201",
                ),
            ),
            ScientificEvaluator.evaluate(expr),
        )
    }

    @Test
    fun `identita rigorose ln(e^x) e sin^2+cos^2 senza mascherare errori`() {
        // ln(e^x) = x e ln(exp(x)) = x
        assertEquals(MathResult.Success(ExactInteger.of(3)), ScientificEvaluator.evaluate("ln(e^3)"))
        assertEquals(MathResult.Success(ExactNumber.of(1, 2)), ScientificEvaluator.evaluate("ln(e^(1/2))"))
        assertEquals(MathResult.Success(ExactInteger.of(10)), ScientificEvaluator.evaluate("ln(exp(10))"))
        val lnExpApprox = ScientificEvaluator.evaluate("ln(e^sqrt(2))") as MathResult.Success
        assertTrue(lnExpApprox.value is ApproxDecimal)
        assertEquals(
            MathResult.Failure(MathError.DivisionByZero()),
            ScientificEvaluator.evaluate("ln(e^(1/0))"),
        )
        assertEquals(
            MathResult.Failure(MathError.DomainError(DomainErrorKind.NEGATIVE_EVEN_ROOT)),
            ScientificEvaluator.evaluate("ln(e^sqrt(-1))"),
        )

        // sin(x)^2 + cos(x)^2 = 1 (restituisce ExactInteger(1) anche con argomento ApproxDecimal)
        assertEquals(MathResult.Success(ExactInteger.ONE), ScientificEvaluator.evaluate("sin(10^200)^2 + cos(10^200)^2"))
        assertEquals(MathResult.Success(ExactInteger.ONE), ScientificEvaluator.evaluate("cos(π/7)^2 + sin(π/7)^2"))
        assertEquals(MathResult.Success(ExactInteger.ONE), ScientificEvaluator.evaluate("sin^2(sqrt(2)) + cos^2(sqrt(2))"))

        // Errori MAI mascherati dalla semplificazione pitagorica
        assertEquals(
            MathResult.Failure(
                MathError.TrigArgumentRangeExceeded(
                    limit = "1e200",
                    functionName = "sin",
                    argumentValue = "1E+201",
                ),
            ),
            ScientificEvaluator.evaluate("sin(10^201)^2 + cos(10^201)^2"),
        )
        assertEquals(
            MathResult.Failure(
                MathError.TrigArgumentRangeExceeded(
                    limit = "1e200",
                    functionName = "cos",
                    argumentValue = ">1e200",
                ),
            ),
            ScientificEvaluator.evaluate("cos(10^200 + 1)^2 + sin(10^200 + 1)^2"),
        )
        assertEquals(
            MathResult.Failure(MathError.DivisionByZero()),
            ScientificEvaluator.evaluate("sin(1/0)^2 + cos(1/0)^2"),
        )
        assertEquals(
            MathResult.Failure(MathError.DomainError(DomainErrorKind.NEGATIVE_EVEN_ROOT)),
            ScientificEvaluator.evaluate("sin(sqrt(-1))^2 + cos(sqrt(-1))^2"),
        )
    }

    @Test
    fun `numeri molto grandi, molto piccoli e sottrazione tra ordini di grandezza differenti`() {
        // Esatto: 10^30 + 1 - 10^30 = 1 senza cancellazione
        assertEquals(
            MathResult.Success(ExactInteger.ONE),
            ScientificEvaluator.evaluate("10^30 + 1 - 10^30"),
        )
        // Approssimato: sqrt(10^50) - 10^12 = 10^25 - 10^12 (esatto perché 10^50 è quadrato perfetto)
        assertEquals(
            MathResult.Success(ExactInteger.of(java.math.BigInteger.TEN.pow(25).subtract(java.math.BigInteger.TEN.pow(12)))),
            ScientificEvaluator.evaluate("sqrt(10^50) - 10^12"),
        )
        // Propagazione precisione con numeri molto piccoli: sin(1e-20) ≈ 1e-20
        val smallSin = ScientificEvaluator.evaluate("sin(1e-20)") as MathResult.Success
        assertTrue(smallSin.value is ApproxDecimal)
        val smallDiff = (smallSin.value as ApproxDecimal).value.subtract(BigDecimal("1e-20")).abs()
        assertTrue(smallDiff <= BigDecimal("1e-53"), "Scarto su sin(1e-20): $smallDiff")
        assertEquals("≈1E-20", ExactResultFormatter.format(smallSin.value, DisplayMode.DEC))
    }
}
