package io.github.otrynosys.calcolatrice.expression

import io.github.otrynosys.calcolatrice.kernel.CancellationToken
import io.github.otrynosys.calcolatrice.kernel.ComputationBudget
import io.github.otrynosys.calcolatrice.kernel.DomainErrorKind
import io.github.otrynosys.calcolatrice.kernel.Exactness
import io.github.otrynosys.calcolatrice.kernel.ExecutionContext
import io.github.otrynosys.calcolatrice.kernel.MathError
import io.github.otrynosys.calcolatrice.kernel.MathResult
import io.github.otrynosys.calcolatrice.kernel.MonotonicClock
import io.github.otrynosys.calcolatrice.kernel.NumericalErrorKind
import io.github.otrynosys.calcolatrice.kernel.StepCategory
import io.github.otrynosys.calcolatrice.number.ApproxDecimal
import io.github.otrynosys.calcolatrice.number.DisplayMode
import io.github.otrynosys.calcolatrice.number.ExactInteger
import io.github.otrynosys.calcolatrice.number.ExactNumber
import io.github.otrynosys.calcolatrice.number.ExactResultFormatter
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/**
 * Suite di verifica dell'Incarico 013:
 * - MAX-003 completo a 34 e 100 cifre;
 * - matrice di cancellazione (10^20..10^60) per sqrt(2), sqrt(3), ln(2), sin(10^100);
 * - precisione adattiva oltre 2.000 cifre (~2.500, ~3.500, ~4.500) fino al tetto di 5.000;
 * - rifiuto esplicito PRECISION_LIMIT oltre il tetto di 5.000 cifre;
 * - identità rigorose x - x = 0 senza mascherare errori di dominio/limite;
 * - integrità della traccia (nessuna duplicazione dopo retry adattivo), timeout e cancellazione.
 */
class CatastrophicCancellationTest {

    private val max003Expr =
        "((sqrt(2) + 10^50) - 10^50) - sqrt(2)" +
            " + ((sqrt(3) + 10^40) - 10^40) - sqrt(3)" +
            " + ((ln(2) + 10^30) - 10^30) - ln(2)" +
            " + ((sin(10^100) + 10^20) - 10^20) - sin(10^100)" +
            " + 1/7"

    @Test
    fun `A1 - MAX-003 completo a 34 cifre restituisce 1 diviso 7 approssimato con 34 cifre affidabili`() {
        val budget = ComputationBudget(decimalPrecision = 34)
        val t0 = System.nanoTime()
        val traced = ScientificEvaluator.evaluateWithTrace(max003Expr, budget = budget)
        val elapsedMs = (System.nanoTime() - t0) / 1_000_000L

        val res = traced.result
        assertTrue(res is MathResult.Success, "Atteso successo per MAX-003 a 34 cifre, ottenuto: $res")
        val approx = (res as MathResult.Success).value as ApproxDecimal
        assertEquals(Exactness.APPROXIMATE, approx.provenance.exactness)
        assertTrue(approx.effectiveDigits >= 34, "Attese >= 34 cifre affidabili, trovate: ${approx.effectiveDigits}")

        val ref = BigDecimal.ONE.divide(BigDecimal.valueOf(7L), MathContext(40, RoundingMode.HALF_EVEN))
        val err = approx.value.subtract(ref).abs()
        assertTrue(err.compareTo(BigDecimal("1E-33")) < 0, "Errore rispetto a 1/7 troppo alto: $err")

        assertEquals(
            "≈0.1428571429",
            ExactResultFormatter.format(approx, DisplayMode.DEC, approxSignificantDigits = 10),
        )
        assertEquals(
            "≈0.1428571428571428571428571428571429",
            ExactResultFormatter.format(approx, DisplayMode.DEC, approxSignificantDigits = 34),
        )

        // Traccia coerente: retry adattivo registrato e nessuna duplicazione dei passaggi
        assertTrue(traced.trace.adaptiveRetries >= 1, "Atteso almeno 1 retry adattivo")
        assertTrue((traced.trace.finalWorkingPrecision ?: 0) >= 100, "Precisione di lavoro attesa >= 100")
        assertEquals(1, traced.trace.steps.first().index, "La traccia dopo retry deve ripartire da index=1")
        println("[MAX-003 p=34] time=${elapsedMs}ms, workPrec=${traced.trace.finalWorkingPrecision}, retries=${traced.trace.adaptiveRetries}, err=$err")
    }

    @Test
    fun `A2 - MAX-003 completo a 100 cifre restituisce 1 diviso 7 entro 1e-99`() {
        val budget = ComputationBudget(decimalPrecision = 100)
        val t0 = System.nanoTime()
        val traced = ScientificEvaluator.evaluateWithTrace(max003Expr, budget = budget)
        val elapsedMs = (System.nanoTime() - t0) / 1_000_000L

        val res = traced.result
        assertTrue(res is MathResult.Success, "Atteso successo per MAX-003 a 100 cifre, ottenuto: $res")
        val approx = (res as MathResult.Success).value as ApproxDecimal
        assertEquals(Exactness.APPROXIMATE, approx.provenance.exactness)
        assertTrue(approx.effectiveDigits >= 100, "Attese >= 100 cifre affidabili, trovate: ${approx.effectiveDigits}")

        val ref = BigDecimal.ONE.divide(BigDecimal.valueOf(7L), MathContext(110, RoundingMode.HALF_EVEN))
        val err = approx.value.subtract(ref).abs()
        assertTrue(err.compareTo(BigDecimal("1E-99")) < 0, "Errore rispetto a 1/7 a 100 cifre troppo alto: $err")
        println("[MAX-003 p=100] time=${elapsedMs}ms, workPrec=${traced.trace.finalWorkingPrecision}, retries=${traced.trace.adaptiveRetries}, err=$err")
    }

    @Test
    fun `B - matrice di cancellazione da 10^20 a 10^60 per sqrt(2), sqrt(3), ln(2), sin(10^100) a 34 e 100 cifre`() {
        val functions = listOf("sqrt(2)", "sqrt(3)", "ln(2)", "sin(10^100)")
        val exponents = listOf(20, 30, 40, 50, 60)
        val precisions = listOf(34, 100)

        for (p in precisions) {
            val budget = ComputationBudget(decimalPrecision = p)
            val tol = BigDecimal.ONE.scaleByPowerOfTen(-(p - 2))
            for (fn in functions) {
                val baseRes = ScientificEvaluator.evaluate(fn, budget)
                assertTrue(baseRes is MathResult.Success, "Base $fn fallita a p=$p: $baseRes")
                val baseVal = ((baseRes as MathResult.Success).value as ApproxDecimal).value

                for (k in exponents) {
                    val expr = "($fn + 10^$k) - 10^$k"
                    val res = ScientificEvaluator.evaluate(expr, budget)
                    assertTrue(res is MathResult.Success, "Fallito $expr a p=$p: $res")
                    val approx = (res as MathResult.Success).value as ApproxDecimal
                    assertEquals(Exactness.APPROXIMATE, approx.provenance.exactness)
                    assertTrue(
                        approx.effectiveDigits >= p,
                        "$expr a p=$p: attese >= $p cifre affidabili, trovate ${approx.effectiveDigits}",
                    )
                    val diff = approx.value.subtract(baseVal).abs()
                    assertTrue(
                        diff.compareTo(tol) <= 0,
                        "$expr a p=$p: diff=$diff supera tol=$tol",
                    )
                }
            }
        }
    }

    @Test
    fun `C - precisione adattiva oltre 2000 cifre (circa 2500, 3500 e 4500 cifre)`() {
        val budget = ComputationBudget(decimalPrecision = 34, timeoutMillis = 30_000)
        val cases = listOf(
            Triple("sqrt(2)", 2_450, 2_500),
            Triple("sqrt(3)", 3_450, 3_500),
            Triple("ln(2)", 4_450, 4_500),
        )

        for ((fn, exp, minExpectedWorkPrec) in cases) {
            val baseVal = ((ScientificEvaluator.evaluate(fn, budget) as MathResult.Success).value as ApproxDecimal).value
            val expr = "($fn + 10^$exp) - 10^$exp"
            val t0 = System.nanoTime()
            val traced = ScientificEvaluator.evaluateWithTrace(expr, budget = budget)
            val elapsedMs = (System.nanoTime() - t0) / 1_000_000L

            assertTrue(traced.result is MathResult.Success, "Atteso successo per $expr, ottenuto: ${traced.result}")
            val approx = (traced.result as MathResult.Success).value as ApproxDecimal
            assertEquals(Exactness.APPROXIMATE, approx.provenance.exactness)
            assertTrue(approx.effectiveDigits >= 34)

            val workPrec = traced.trace.finalWorkingPrecision ?: 0
            assertTrue(
                workPrec >= minExpectedWorkPrec && workPrec <= ComputationBudget.MAX_ADAPTIVE_WORKING_PRECISION,
                "Attesa workPrec in [$minExpectedWorkPrec..5000] per $expr, trovata: $workPrec",
            )
            assertTrue(traced.trace.adaptiveRetries >= 1)

            val diff = approx.value.subtract(baseVal).abs()
            assertTrue(diff.compareTo(BigDecimal("1E-32")) < 0, "Errore per $expr troppo alto: $diff")
            println("[ADAPTIVE $expr] time=${elapsedMs}ms, workPrec=$workPrec, retries=${traced.trace.adaptiveRetries}, diff=$diff")
        }
    }

    @Test
    fun `D - limite di 5000 cifre con successo vicino al tetto e PRECISION_LIMIT esplicito oltre il tetto`() {
        val budget = ComputationBudget(decimalPrecision = 34, timeoutMillis = 30_000)

        // Vicino al tetto: 4.900 + 34 + 24 = 4.958 <= 5.000 -> deve riuscire
        val nearCapExpr = "(sqrt(2) + 10^4900) - 10^4900"
        val t0 = System.nanoTime()
        val nearCap = ScientificEvaluator.evaluateWithTrace(nearCapExpr, budget = budget)
        val elapsedMs = (System.nanoTime() - t0) / 1_000_000L
        assertTrue(nearCap.result is MathResult.Success, "Atteso successo vicino al tetto 5000: ${nearCap.result}")
        val nearApprox = (nearCap.result as MathResult.Success).value as ApproxDecimal
        val sqrt2Ref = ((ScientificEvaluator.evaluate("sqrt(2)", budget) as MathResult.Success).value as ApproxDecimal).value
        assertTrue(nearApprox.value.subtract(sqrt2Ref).abs().compareTo(BigDecimal("1E-32")) < 0)
        assertTrue((nearCap.trace.finalWorkingPrecision ?: 0) in 4_930..5_000)
        println("[NEAR CAP 4900] time=${elapsedMs}ms, workPrec=${nearCap.trace.finalWorkingPrecision}")

        // Oltre il tetto: 5.000 + 34 > 5.000 -> deve restituire PRECISION_LIMIT, mai 0 né 1/7
        val overCap1 = ScientificEvaluator.evaluateWithTrace("(sqrt(2) + 10^5000) - 10^5000", budget = budget)
        assertEquals(
            MathResult.Failure(MathError.NumericalError(NumericalErrorKind.PRECISION_LIMIT)),
            overCap1.result,
        )
        val errStep = overCap1.trace.steps.lastOrNull()
        assertNotNull(errStep)
        assertEquals(StepCategory.ERROR, errStep!!.category)
        assertTrue(errStep.description.contains("5000") || errStep.description.contains("Precisione"))

        val overCap2 = ScientificEvaluator.evaluate("((sqrt(2) + 10^5200) - 10^5200) + 1/7", budget)
        assertEquals(
            MathResult.Failure(MathError.NumericalError(NumericalErrorKind.PRECISION_LIMIT)),
            overCap2,
        )
    }

    @Test
    fun `E - identita rigorose x - x = 0 senza mascherare errori e percorso esatto intatto`() {
        val sq = ScientificEvaluator.evaluateWithTrace("sqrt(2) - sqrt(2)")
        assertEquals(MathResult.Success(ExactInteger.ZERO), sq.result)
        assertTrue(sq.trace.steps.any { it.category == StepCategory.IDENTITY && it.resultText == "0" })

        val ln = ScientificEvaluator.evaluateWithTrace("ln(2) - ln(2)")
        assertEquals(MathResult.Success(ExactInteger.ZERO), ln.result)
        assertTrue(ln.trace.steps.any { it.category == StepCategory.IDENTITY && it.resultText == "0" })

        // Errori di dominio e limite NON devono essere mascherati dall'identità x - x = 0
        assertEquals(
            MathResult.Failure(MathError.DomainError(DomainErrorKind.NEGATIVE_EVEN_ROOT)),
            ScientificEvaluator.evaluate("sqrt(-1) - sqrt(-1)"),
        )
        assertEquals(
            MathResult.Failure(MathError.DomainError(DomainErrorKind.NON_POSITIVE_LOGARITHM)),
            ScientificEvaluator.evaluate("ln(0) - ln(0)"),
        )
        val trigOver = ScientificEvaluator.evaluate("sin(10^201) - sin(10^201)")
        assertTrue(trigOver is MathResult.Failure && trigOver.error is MathError.TrigArgumentRangeExceeded)

        // Percorso esatto intatto
        assertEquals(
            MathResult.Success(ExactNumber.of(1, 3)),
            ScientificEvaluator.evaluate("(10^50 + 1/3) - 10^50"),
        )
        assertEquals(
            MathResult.Success(ExactInteger.of(16)),
            ScientificEvaluator.evaluate("2+2+2+2+2+2+2+2"),
        )
    }

    @Test
    fun `F - sicurezza timeout e cancellazione interrompono il calcolo adattivo`() {
        // Cancellazione immediata
        val cancelToken = CancellationToken().apply { cancel() }
        val cancelCtx = ExecutionContext(budget = ComputationBudget(), cancellation = cancelToken)
        assertEquals(
            MathResult.Failure(MathError.Cancelled),
            ScientificEvaluator.evaluate(max003Expr, context = cancelCtx),
        )

        // Timeout tramite orologio monotono deterministico che scatta dopo pochi checkpoint
        var ticks = 0L
        val fastTimeoutClock = MonotonicClock {
            ticks++
            if (ticks <= 5L) 0L else 20_000_000_000L // 20s > timeoutMillis=10s
        }
        val timeoutCtx = ExecutionContext(
            budget = ComputationBudget(timeoutMillis = 10_000),
            clock = fastTimeoutClock,
        )
        val timeoutRes = ScientificEvaluator.evaluate("(sqrt(2) + 10^2450) - 10^2450", context = timeoutCtx)
        assertTrue(timeoutRes is MathResult.Failure && timeoutRes.error is MathError.TimeoutExceeded)
    }
}
