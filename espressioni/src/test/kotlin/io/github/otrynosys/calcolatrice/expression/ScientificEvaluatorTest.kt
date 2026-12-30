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

        // Formattazione a 10 cifre decimali con prefisso ≈ (riferimento consegna: ≈ -25.3189655172).
        assertEquals("≈-25.3189655172", ExactResultFormatter.format(value, DisplayMode.DEC))
        assertEquals("≈-25.3189655172", ExactResultFormatter.format(value, DisplayMode.FRAZ))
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
}
