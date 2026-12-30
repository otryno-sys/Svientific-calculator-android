package io.github.otrynosys.calcolatrice.expression

import io.github.otrynosys.calcolatrice.kernel.AngleUnit
import io.github.otrynosys.calcolatrice.kernel.ApproxReason
import io.github.otrynosys.calcolatrice.kernel.ComputationBudget
import io.github.otrynosys.calcolatrice.kernel.DomainErrorKind
import io.github.otrynosys.calcolatrice.kernel.Exactness
import io.github.otrynosys.calcolatrice.kernel.MathError
import io.github.otrynosys.calcolatrice.kernel.MathResult
import io.github.otrynosys.calcolatrice.kernel.StepCategory
import io.github.otrynosys.calcolatrice.kernel.TraceLevel
import io.github.otrynosys.calcolatrice.number.ExactInteger
import io.github.otrynosys.calcolatrice.number.ExactNumber
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Test della Fase B (Incarico 010): [ExpressionFormatter], tracciamento opt-in [ScientificEvaluator.evaluateWithTrace],
 * livelli Essenziale/Completo/Tecnico, identità, errori, limite 500 step e invarianza con `trace = null`.
 */
class EvaluationTraceTest {

    @Test
    fun `ExpressionFormatter formatta iterativamente precedenze, parentesi, funzioni, potenze, fattoriali e costanti`() {
        fun fmt(input: String): String {
            val ast = (ExpressionParser.parse(input) as MathResult.Success).value
            return ExpressionFormatter.format(ast)
        }

        assertEquals("2 + 3 × 4", fmt("2+3*4"))
        assertEquals("(2 + 3) × 4", fmt("(2+3)*4"))
        assertEquals("sin(2 × x)", fmt("sin 2x"))
        assertEquals("√(81/16)", fmt("sqrt(81/16)"))
        assertEquals("(-2)^3", fmt("(-2)^3"))
        assertEquals("2^(1/2)", fmt("2^(1/2)"))
        assertEquals("(2 + 3)!", fmt("(2+3)!"))
        assertEquals("7!/(5! × 2!)", fmt("7!/(5!×2!)"))
        assertEquals("π + e", fmt("π+e"))

        // Espressione profondamente annidata: iterativa senza StackOverflowError
        val deep = "(".repeat(80) + "1 + 2" + ")".repeat(80)
        assertEquals("1 + 2", fmt(deep))
    }

    @Test
    fun `traccia espressioni esatte con frazioni, radici perfette, potenze e fattoriali`() {
        val traced = ScientificEvaluator.evaluateWithTrace("1/3 + 1/6 + √(81/16) + 2^3 + 5!")
        assertEquals(MathResult.Success(ExactNumber.of(523, 4)), traced.result)
        assertFalse(traced.trace.truncated)
        assertTrue(traced.trace.steps.isNotEmpty())
        assertTrue(traced.trace.steps.all { it.exactness == Exactness.EXACT })
        assertTrue(traced.trace.steps.any { it.category == StepCategory.EXACT_SPECIAL && it.expression == "√(81/16)" && it.resultText == "9/4" })
        assertTrue(traced.trace.steps.any { it.category == StepCategory.FACTORIAL && it.resultText == "120" })
        assertTrue(traced.trace.steps.any { it.internalType == "ExactRational" })
        assertTrue(traced.trace.steps.any { it.internalType == "ExactInteger" })

        val essential = traced.trace.stepsFor(TraceLevel.ESSENTIAL)
        val complete = traced.trace.stepsFor(TraceLevel.COMPLETE)
        assertTrue(essential.size < complete.size)
        assertEquals(complete.last(), essential.last())
    }

    @Test
    fun `traccia espressioni approssimate e metadati tecnici reali di riduzione trigonometrica`() {
        val traced = ScientificEvaluator.evaluateWithTrace("√(2) + sin(10^100 + 1)")
        assertTrue(traced.result is MathResult.Success)
        val steps = traced.trace.steps

        val sqrtStep = steps.first { it.expression == "√(2)" }
        assertEquals(Exactness.APPROXIMATE, sqrtStep.exactness)
        assertEquals(ApproxReason.IRRATIONAL_RESULT, sqrtStep.approxReason)
        assertEquals("ApproxDecimal", sqrtStep.internalType)
        assertEquals(50, sqrtStep.workingPrecision)
        assertEquals(16, sqrtStep.guardDigits)
        assertEquals("HALF_EVEN (interno)", sqrtStep.roundingMode)

        val sinStep = steps.first { it.expression.startsWith("sin(") }
        val trig = sinStep.trigReduction
        assertNotNull(trig, "Attesi metadati reali di riduzione trigonometrica")
        assertEquals(360, trig!!.piDigits)
        assertEquals(100, trig.quotientDigits)
        assertTrue(trig.remainingReliableDigits >= 250)
    }

    @Test
    fun `traccia identita rigorose sin2+cos2, ln(e^x), moltiplicazioni implicite, Ans e M`() {
        val env = EvaluationEnvironment(
            angleUnit = AngleUnit.RADIANS,
            ans = ExactNumber.of(1, 2),
            memory = ExactInteger.of(4),
        )
        val expr = "(sin(π/7)^2 + cos(π/7)^2) × ln(e^3) + 2Ans + M"
        val traced = ScientificEvaluator.evaluateWithTrace(expr, env)
        assertEquals(MathResult.Success(ExactInteger.of(8)), traced.result)

        val identities = traced.trace.steps.filter { it.category == StepCategory.IDENTITY }
        assertEquals(2, identities.size)
        assertTrue(identities.any { it.description.contains("sin²") && it.resultText == "1" })
        assertTrue(identities.any { it.description.contains("ln(e^x)") && it.resultText == "3" })
        assertTrue(traced.trace.steps.any { it.expression == "Ans" && it.resultText == "1/2" })
        assertTrue(traced.trace.steps.any { it.expression == "M" && it.resultText == "4" })
    }

    @Test
    fun `traccia conserva passaggi precedenti e registra step finale di errore su dominio e limite`() {
        val domTraced = ScientificEvaluator.evaluateWithTrace("5! + √(-9)")
        assertEquals(
            MathResult.Failure(MathError.DomainError(DomainErrorKind.NEGATIVE_EVEN_ROOT)),
            domTraced.result,
        )
        assertTrue(domTraced.trace.steps.any { it.category == StepCategory.FACTORIAL && it.resultText == "120" })
        val domErr = domTraced.trace.steps.last()
        assertEquals(StepCategory.ERROR, domErr.category)
        assertEquals(MathError.DomainError(DomainErrorKind.NEGATIVE_EVEN_ROOT), domErr.error)

        val limTraced = ScientificEvaluator.evaluateWithTrace("√(144) + sin(10^201)")
        assertTrue(limTraced.result is MathResult.Failure)
        assertTrue(limTraced.trace.steps.any { it.expression == "√(144)" && it.resultText == "12" })
        val limErr = limTraced.trace.steps.last()
        assertEquals(StepCategory.ERROR, limErr.category)
        assertTrue(limErr.error is MathError.TrigArgumentRangeExceeded)
    }

    @Test
    fun `traccia oltre 500 step viene troncata esplicitamente al limite del budget`() {
        // 550 addizioni -> 550 step ARITHMETIC > limite predefinito 500
        val expr = (1..551).joinToString("+") { "1" }
        val budget = ComputationBudget(maxInputChars = 3_000, maxTokens = 2_000, maxAstNodes = 2_000, maxAstHeight = 600, maxParserRecursionDepth = 600)
        val traced = ScientificEvaluator.evaluateWithTrace(expr, budget = budget)
        assertEquals(MathResult.Success(ExactInteger.of(551)), traced.result)
        assertTrue(traced.trace.truncated, "La traccia deve risultare troncata oltre 500 step")
        assertEquals(500, traced.trace.steps.size)
        assertEquals(500, traced.trace.maxSteps)
    }

    @Test
    fun `valutazione con trace null produce risultati identici a evaluateWithTrace`() {
        val expressions = listOf(
            "((√(2)^8 - 3^4) / (5/7 + 2/3)) + (sin(π/7)^2 + cos(π/7)^2) × ln(e^3) - √(81/16) + 7!/(5!×2!)",
            "sqrt(144) + sin(10^100 + 1) + cos(10^100 + 1) + ln(e^10) + 10!",
            "sin(π/6) + cos(π/3) + ln(e^2) + 5!",
        )
        for (expr in expressions) {
            val plain = ScientificEvaluator.evaluate(expr)
            val traced = ScientificEvaluator.evaluateWithTrace(expr)
            assertEquals(plain, traced.result, "Discrepanza tra trace=null e trace attivo su: $expr")
        }
    }
}
