package io.github.otrynosys.calcolatrice.expression

import io.github.otrynosys.calcolatrice.kernel.AngleUnit
import io.github.otrynosys.calcolatrice.kernel.ApproxReason
import io.github.otrynosys.calcolatrice.kernel.ComputationBudget
import io.github.otrynosys.calcolatrice.kernel.MathError
import io.github.otrynosys.calcolatrice.kernel.MathResult
import io.github.otrynosys.calcolatrice.kernel.NumericalErrorKind
import io.github.otrynosys.calcolatrice.kernel.Provenance
import io.github.otrynosys.calcolatrice.number.ApproxDecimal
import io.github.otrynosys.calcolatrice.number.ExactInteger
import io.github.otrynosys.calcolatrice.number.ExactNumber
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/**
 * Test di correttezza numerica (Audit Incarico 013):
 * - Difetto 1: finalizeForOutput deve accettare solo se x-err e x+err danno lo stesso arrotondamento.
 * - Difetto 2: riduzione in gradi prima della conversione in radianti, angoli notevoli esatti,
 *   e bound d'errore certificato su RAD e DEG (riferimenti mpmath a 300 dps).
 */
class NumericalCorrectnessAuditTest {

    @Test
    fun `difetto 1 - finalizeForOutput rifiuta midpoint e confini dove x-err e x+err arrotondano diversamente`() {
        val budget = ComputationBudget(decimalPrecision = 34)
        val prov = Provenance.approximate(ApproxReason.IRRATIONAL_RESULT, 50)

        // Caso A: midpoint esatto alla 35a cifra (1 + 5e-34) con err = 1e-49:
        // x - err arrotonda a 1, x + err arrotonda a 1 + 1e-33 -> DEVE restituire PRECISION_LIMIT
        val midpoint = BigDecimal("1." + "0".repeat(33) + "5")
        val approxMid = (ApproxDecimal.ofWorking(midpoint, BigDecimal("1E-49"), 34, 50, budget, prov) as MathResult.Success).value
        assertEquals(
            MathResult.Failure(MathError.NumericalError(NumericalErrorKind.PRECISION_LIMIT)),
            approxMid.finalizeForOutput(budget),
            "Midpoint con x-err e x+err arrotondati diversamente deve restituire PRECISION_LIMIT",
        )

        // Caso B: mantissa grande (9.0) con absError = 4e-33 (4 ULP a p=34):
        // x - err = 8.999...996, x + err = 9.000...004 -> DEVE restituire PRECISION_LIMIT
        val approxNine = (ApproxDecimal.ofWorking(BigDecimal("9"), BigDecimal("4E-33"), 34, 50, budget, prov) as MathResult.Success).value
        assertEquals(
            MathResult.Failure(MathError.NumericalError(NumericalErrorKind.PRECISION_LIMIT)),
            approxNine.finalizeForOutput(budget),
            "9.0 con 4 ULP di errore deve restituire PRECISION_LIMIT",
        )

        // Caso C: confine cambio esponente 9.999...9995 con err = 1e-48:
        // x - err arrotonda a 9.999...999, x + err arrotonda a 10 -> DEVE restituire PRECISION_LIMIT
        val expBoundary = BigDecimal("9." + "9".repeat(33) + "5")
        val approxExp = (ApproxDecimal.ofWorking(expBoundary, BigDecimal("1E-48"), 34, 50, budget, prov) as MathResult.Success).value
        assertEquals(
            MathResult.Failure(MathError.NumericalError(NumericalErrorKind.PRECISION_LIMIT)),
            approxExp.finalizeForOutput(budget),
            "Confine di esponente 9.999...9995 deve restituire PRECISION_LIMIT",
        )

        // Caso D (controllo positivo): valore lontano dal confine con err piccolo -> DEVE riuscire
        // e x-err, x+err devono arrotondarsi allo stesso valore
        val safeVal = BigDecimal("1.4142135623730950488016887242096980785696718753769")
        val safeApprox = (ApproxDecimal.ofWorking(safeVal, BigDecimal("1E-49"), 34, 50, budget, prov) as MathResult.Success).value
        val safeOut = safeApprox.finalizeForOutput(budget)
        assertTrue(safeOut is MathResult.Success)
        val mc = MathContext(34, RoundingMode.HALF_EVEN)
        assertEquals(
            0,
            safeVal.subtract(BigDecimal("1E-49")).round(mc).compareTo(safeVal.add(BigDecimal("1E-49")).round(mc)),
        )
    }

    @Test
    fun `difetto 2a - riduzione in gradi prima della conversione in radianti vicino a 90, 180, 360 e 45 gradi`() {
        val envDeg = EvaluationEnvironment(angleUnit = AngleUnit.DEGREES)
        val budget = ComputationBudget(decimalPrecision = 34)

        // Riferimenti mpmath a 300 cifre decimali:
        val refSin180p = BigDecimal("-1.74532925199432957692369076848861271344287189E-42")
        val refCos90p = BigDecimal("-1.74532925199432957692369076848861271344287189E-42")
        val refSin360m = BigDecimal("-1.74532925199432957692369076848861271344287189E-42")
        val refTan45p = BigDecimal("1.00000000000000000000000000000003490658503989")

        val cases = listOf(
            Pair("sin(180 + 10^-40)", refSin180p),
            Pair("cos(90 + 10^-40)", refCos90p),
            Pair("sin(360 - 10^-40)", refSin360m),
            Pair("tan(45 + 10^-30)", refTan45p),
            Pair("sin(180 + 10^-5500)", BigDecimal("-1.74532925199432957692369076848861271344287189E-5502")),
        )

        for ((expr, ref) in cases) {
            val traced = ScientificEvaluator.evaluateWithTrace(expr, envDeg, budget)
            val res = traced.result
            assertTrue(res is MathResult.Success, "Atteso successo per $expr in DEG, ottenuto: $res")
            assertEquals(
                0,
                traced.trace.adaptiveRetries,
                "$expr in DEG deve ridursi in gradi prima della conversione senza retry adattivi",
            )
            val approx = (res as MathResult.Success).value as ApproxDecimal
            val actualErr = approx.value.subtract(ref).abs()
            val expectedRound = ref.round(MathContext(34, RoundingMode.HALF_EVEN))
            assertEquals(
                0,
                approx.value.compareTo(expectedRound),
                "$expr in DEG: atteso $expectedRound, ottenuto ${approx.value} (err=$actualErr)",
            )
            assertTrue(
                actualErr.compareTo(approx.absError) <= 0,
                "$expr in DEG: errore reale $actualErr supera absError dichiarato ${approx.absError}",
            )
        }

        // Angoli notevoli esatti in DEG anche con grandi multipli di 360
        assertEquals(
            MathResult.Success(ExactNumber.of(1, 2)),
            ScientificEvaluator.evaluate("sin(360*10^57 + 30)", envDeg),
        )
        assertEquals(
            MathResult.Success(ExactInteger.ZERO),
            ScientificEvaluator.evaluate("cos(90)", envDeg),
        )
        assertEquals(
            MathResult.Success(ExactInteger.ONE),
            ScientificEvaluator.evaluate("tan(45)", envDeg),
        )
    }

    @Test
    fun `difetto 2b - errore reale su RAD con grandi argomenti coperto da absError certificato (riferimenti mpmath)`() {
        val budget = ComputationBudget(decimalPrecision = 34)
        val cases = listOf(
            Pair("sin(10^100 + 1)", BigDecimal("-0.982149672909986290989084240088569272371330207")),
            Pair("cos(10^100 + 1)", BigDecimal("-0.188101089850130694911477805996493786240741088")),
            Pair("sin(10^100 - 1)", BigDecimal("0.5797583163811316176432265332140258964143295")),
            Pair("cos(10^100 - 1)", BigDecimal("-0.814788496842533788981287787507083772201978388")),
        )

        for ((expr, ref) in cases) {
            val res = ScientificEvaluator.evaluate(expr, budget)
            assertTrue(res is MathResult.Success, "Atteso successo per $expr, ottenuto: $res")
            val approx = (res as MathResult.Success).value as ApproxDecimal
            val actualErr = approx.value.subtract(ref).abs()
            val expectedRound = ref.round(MathContext(34, RoundingMode.HALF_EVEN))
            assertEquals(0, approx.value.compareTo(expectedRound), "$expr: atteso $expectedRound, ottenuto ${approx.value}")
            assertTrue(
                actualErr.compareTo(approx.absError) <= 0,
                "$expr: errore reale $actualErr supera absError dichiarato ${approx.absError}",
            )
        }
    }
}
