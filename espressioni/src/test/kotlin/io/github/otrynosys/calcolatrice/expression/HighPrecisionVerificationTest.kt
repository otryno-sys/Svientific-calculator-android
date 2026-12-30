package io.github.otrynosys.calcolatrice.expression

import io.github.otrynosys.calcolatrice.kernel.ComputationBudget
import io.github.otrynosys.calcolatrice.kernel.ExecutionContext
import io.github.otrynosys.calcolatrice.kernel.MathResult
import io.github.otrynosys.calcolatrice.number.ApproxDecimal
import io.github.otrynosys.calcolatrice.number.DisplayMode
import io.github.otrynosys.calcolatrice.number.ExactResultFormatter
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Stress test progressivo ad alta precisione (100 → 1.000 → 5.000 → 10.000 → 50.000 → 100.000 cifre).
 *
 * Tutti i checkpoint di testa/coda sono stati generati offline in modo indipendente con
 * Python `mpmath` a `precision + 30` cifre decimali.
 */
class HighPrecisionVerificationTest {

    private fun verifyAtPrecision(
        expr: String,
        precision: Int,
        expectedHead: String,
        expectedTail: String,
        timeoutMillis: Long = 60_000L,
    ) {
        val budget = ComputationBudget(
            decimalPrecision = precision,
            timeoutMillis = timeoutMillis,
        )
        val rt = Runtime.getRuntime()
        val memBefore = rt.totalMemory() - rt.freeMemory()
        val startNs = System.nanoTime()

        val result = ScientificEvaluator.evaluate(
            input = expr,
            context = ExecutionContext(budget = budget),
        )
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
        val memAfter = rt.totalMemory() - rt.freeMemory()

        assertTrue(result is MathResult.Success, "Fallito `$expr` a $precision cifre: $result")
        val approx = (result as MathResult.Success).value as ApproxDecimal
        assertEquals(precision, approx.precision)

        val formatted = ExactResultFormatter.format(
            value = approx,
            mode = DisplayMode.DEC,
            maxDisplayChars = maxOf(ExactResultFormatter.DEFAULT_MAX_DISPLAY_CHARS, precision + 64),
            approxSignificantDigits = precision,
        )
        assertNotNull(formatted, "Formatter null per `$expr` a $precision cifre")
        val plain = formatted!!.removePrefix("≈")
        assertTrue(
            plain.startsWith(expectedHead),
            "Testa errata per `$expr` a $precision cifre: atteso $expectedHead, ottenuto ${plain.take(26)}",
        )
        val expectedTrimmedTail = expectedTail.trimEnd('0')
        assertTrue(
            plain.endsWith(expectedTrimmedTail),
            "Coda errata per `$expr` a $precision cifre: atteso $expectedTrimmedTail, ottenuto ${plain.takeLast(24)}",
        )
        println(
            "[HIGH-PREC] expr=$expr digits=$precision timeMs=$elapsedMs " +
                "absError=${approx.absError} effDigits=${approx.effectiveDigits} " +
                "heapDeltaKB=${(memAfter - memBefore) / 1024}",
        )
    }

    @Test
    fun `pi greco verificato progressivamente a 100, 1000, 5000, 10000, 50000 e 100000 cifre`() {
        val cases = listOf(
            Triple(100, "3.14159265358979323846", "98628034825342117068"),
            Triple(1_000, "3.14159265358979323846", "76611195909216420199"),
            Triple(5_000, "3.14159265358979323846", "08099888687413260472"),
            Triple(10_000, "3.14159265358979323846", "20560010165525637568"),
            Triple(50_000, "3.14159265358979323846", "91052290024657423604"),
            Triple(100_000, "3.14159265358979323846", "76742080565549362465"),
        )
        for ((prec, head, tail) in cases) {
            verifyAtPrecision("π", prec, head, tail)
        }
    }

    @Test
    fun `sqrt(2) e phi verificati progressivamente da 100 fino a 100000 cifre con Newton-Raphson`() {
        val sqrt2Cases = listOf(
            Triple(100, "1.41421356237309504880", "38850387534327641573"),
            Triple(1_000, "1.41421356237309504880", "58215212822951848847"),
            Triple(5_000, "1.41421356237309504880", "36659117301423606265"),
            Triple(10_000, "1.41421356237309504880", "46555323028587325835"),
            Triple(50_000, "1.41421356237309504880", "03714877325370704002"),
            Triple(100_000, "1.41421356237309504880", "18377008180561014752"),
        )
        for ((prec, head, tail) in sqrt2Cases) {
            verifyAtPrecision("sqrt(2)", prec, head, tail)
        }

        val phiCases = listOf(
            Triple(100, "1.61803398874989484820", "49707207204189391137"),
            Triple(1_000, "1.61803398874989484820", "23172777520353613936"),
            Triple(5_000, "1.61803398874989484820", "26100440381488040725"),
            Triple(10_000, "1.61803398874989484820", "17250923132797711380"),
            Triple(50_000, "1.61803398874989484820", "58459635123774246171"),
            Triple(100_000, "1.61803398874989484820", "97883673974955932611"),
        )
        for ((prec, head, tail) in phiCases) {
            verifyAtPrecision("phi", prec, head, tail)
        }
    }

    @Test
    fun `funzioni trascendenti exp(1), ln(2) e sin(1) verificate a 100, 1000 e 5000 cifre`() {
        val expCases = listOf(
            Triple(100, "2.71828182845904523536", "94571382178525166427"),
            Triple(1_000, "2.71828182845904523536", "21267154688957035035"),
            Triple(5_000, "2.71828182845904523536", "96873869117066666147"),
        )
        for ((prec, head, tail) in expCases) {
            verifyAtPrecision("exp(1)", prec, head, tail)
        }

        val lnCases = listOf(
            Triple(100, "0.69314718055994530941", "56058633269964186875"),
            Triple(1_000, "0.69314718055994530941", "56872747782344535348"),
            Triple(5_000, "0.69314718055994530941", "84640802839449964928"),
        )
        for ((prec, head, tail) in lnCases) {
            verifyAtPrecision("ln(2)", prec, head, tail)
        }

        val sinCases = listOf(
            Triple(100, "0.84147098480789650665", "89486397435430526959"),
            Triple(1_000, "0.84147098480789650665", "93983830395678167948"),
            Triple(5_000, "0.84147098480789650665", "99367102349119256682"),
        )
        for ((prec, head, tail) in sinCases) {
            verifyAtPrecision("sin(1)", prec, head, tail)
        }
    }

    @Test
    fun `limite superiore 100000 cifre rifiuta configurazioni oltre il tetto`() {
        assertThrows(IllegalArgumentException::class.java) {
            ComputationBudget(decimalPrecision = 100_001)
        }
    }
}
