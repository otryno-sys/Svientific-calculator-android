package io.github.otrynosys.calcolatrice.expression

import io.github.otrynosys.calcolatrice.kernel.AngleUnit
import io.github.otrynosys.calcolatrice.kernel.ComputationBudget
import io.github.otrynosys.calcolatrice.kernel.DomainErrorKind
import io.github.otrynosys.calcolatrice.kernel.ExecutionContext
import io.github.otrynosys.calcolatrice.kernel.MathError
import io.github.otrynosys.calcolatrice.kernel.MathResult
import io.github.otrynosys.calcolatrice.kernel.NumericalErrorKind
import io.github.otrynosys.calcolatrice.kernel.TraceLevel
import io.github.otrynosys.calcolatrice.number.ApproxDecimal
import io.github.otrynosys.calcolatrice.number.DisplayMode
import io.github.otrynosys.calcolatrice.number.ExactInteger
import io.github.otrynosys.calcolatrice.number.ExactResultFormatter
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.math.BigInteger

/**
 * Suite di certificazione Operazione 100% (categorie A–L).
 *
 * Tutti i valori di riferimento decimali sono stati generati offline in modo indipendente
 * con Python `mpmath` a 300 cifre decimali (`mp.mp.dps = 300`).
 */
class Operation100StressTest {

    private fun eval(
        expr: String,
        precision: Int = ComputationBudget.DEFAULT_DECIMAL_PRECISION,
        angleUnit: AngleUnit = AngleUnit.RADIANS,
    ): MathResult<io.github.otrynosys.calcolatrice.number.NumericValue> {
        val budget = ComputationBudget(decimalPrecision = precision)
        return ScientificEvaluator.evaluate(
            input = expr,
            env = EvaluationEnvironment(angleUnit = angleUnit),
            context = ExecutionContext(budget = budget),
        )
    }

    private fun assertApproxMatchesMpmath(
        expr: String,
        expectedMpmath: String,
        precision: Int = 34,
        maxRelativeError: BigDecimal = BigDecimal.ONE.scaleByPowerOfTen(-(precision - 1)),
    ) {
        val res = eval(expr, precision = precision)
        assertTrue(res is MathResult.Success, "Atteso successo per `$expr`, ottenuto: $res")
        val value = (res as MathResult.Success).value
        assertTrue(value is ApproxDecimal, "Atteso ApproxDecimal per `$expr`, ottenuto: $value")
        val approx = value as ApproxDecimal
        val ref = BigDecimal(expectedMpmath)
        val absDiff = approx.value.subtract(ref).abs()
        val denom = ref.abs().max(BigDecimal.ONE.scaleByPowerOfTen(-precision))
        val relErr = absDiff.divide(denom, java.math.MathContext(20))
        assertTrue(
            relErr <= maxRelativeError,
            "Precisione insufficiente per `$expr` a $precision cifre:\n" +
                "  atteso (mpmath): $expectedMpmath\n" +
                "  effettivo      : ${approx.value}\n" +
                "  errRel         : $relErr > $maxRelativeError",
        )
        // Verifica che l'intervallo dichiarato [value - absError, value + absError] copra il riferimento
        val low = approx.value.subtract(approx.absError)
        val high = approx.value.add(approx.absError)
        assertTrue(
            ref >= low && ref <= high,
            "Intervallo d'errore non conservativo per `$expr`: ref=$ref fuori da [$low, $high]",
        )
    }

    @Test
    fun `categoria A e F — combinatoria esatta nCr, nPr, comb, perm e casi di dominio`() {
        val c00 = eval("nCr(0, 0)") as MathResult.Success
        assertEquals(ExactInteger.ONE, c00.value)

        val c10050 = eval("nCr(100, 50)") as MathResult.Success
        assertEquals(
            ExactInteger.of(BigInteger("100891344545564193334812497256")),
            c10050.value,
        )

        val combAlias = eval("comb(10, 3)") as MathResult.Success
        assertEquals(ExactInteger.of(120), combAlias.value)

        val p2010 = eval("nPr(20, 10)") as MathResult.Success
        assertEquals(ExactInteger.of(670442572800L), p2010.value)

        val permAlias = eval("perm(6, 6)") as MathResult.Success
        assertEquals(ExactInteger.of(720), permAlias.value)

        // Errori di dominio e arità
        val kGtN = eval("nCr(5, 6)") as MathResult.Failure
        assertEquals(MathError.DomainError(DomainErrorKind.INVALID_COMBINATORICS), kGtN.error)

        val neg = eval("nPr(-3, 2)") as MathResult.Failure
        assertEquals(MathError.DomainError(DomainErrorKind.INVALID_COMBINATORICS), neg.error)

        val nonInt = eval("nCr(5, 1.5)") as MathResult.Failure
        assertEquals(MathError.DomainError(DomainErrorKind.INVALID_COMBINATORICS), nonInt.error)

        val badArity = eval("nCr(5)") as MathResult.Failure
        assertEquals(MathError.DomainError(DomainErrorKind.INVALID_ARITY), badArity.error)
    }

    @Test
    fun `categoria B — precisione configurabile a 100 cifre contro mpmath 300 dps`() {
        assertApproxMatchesMpmath(
            expr = "π",
            expectedMpmath = "3.141592653589793238462643383279502884197169399375105820974944592307816406286208998628034825342117068",
            precision = 100,
        )
        assertApproxMatchesMpmath(
            expr = "e",
            expectedMpmath = "2.718281828459045235360287471352662497757247093699959574966967627724076630353547594571382178525166427",
            precision = 100,
        )
        assertApproxMatchesMpmath(
            expr = "phi",
            expectedMpmath = "1.618033988749894848204586834365638117720309179805762862135448622705260462818902449707207204189391137",
            precision = 100,
        )
        assertApproxMatchesMpmath(
            expr = "sqrt(2)",
            expectedMpmath = "1.414213562373095048801688724209698078569671875376948073176679737990732478462107038850387534327641573",
            precision = 100,
        )
        assertApproxMatchesMpmath(
            expr = "log2(3)",
            expectedMpmath = "1.584962500721156181453738943947816508759814407692481060455752654541098227794358562522280474918088242",
            precision = 100,
        )
    }

    @Test
    fun `categoria C — funzioni iperboliche e inverse contro mpmath 300 dps`() {
        // Casi esatti
        assertEquals(ExactInteger.ZERO, (eval("sinh(0)") as MathResult.Success).value)
        assertEquals(ExactInteger.ONE, (eval("cosh(0)") as MathResult.Success).value)
        assertEquals(ExactInteger.ZERO, (eval("tanh(0)") as MathResult.Success).value)
        assertEquals(ExactInteger.ZERO, (eval("asinh(0)") as MathResult.Success).value)
        assertEquals(ExactInteger.ZERO, (eval("acosh(1)") as MathResult.Success).value)
        assertEquals(ExactInteger.ZERO, (eval("atanh(0)") as MathResult.Success).value)

        // Valori numerici a 34 cifre (inclusi argomenti piccolissimi senza cancellazione)
        assertApproxMatchesMpmath("sinh(1)", "1.175201193643801456882381850595601")
        assertApproxMatchesMpmath("sinh(1e-20)", "1.000000000000000000000000000000000e-20")
        assertApproxMatchesMpmath("cosh(1)", "1.543080634815243778477905620757062")
        assertApproxMatchesMpmath("cosh(2)", "3.762195691083631459562213477773746")
        assertApproxMatchesMpmath("tanh(1)", "0.7615941559557648881194582826047936")
        assertApproxMatchesMpmath("tanh(10)", "0.9999999958776927636195928371382757")
        assertApproxMatchesMpmath("asinh(1)", "0.8813735870195430252326093249797923")
        assertApproxMatchesMpmath("asinh(1e-20)", "1.000000000000000000000000000000000e-20")
        assertApproxMatchesMpmath("asinh(100)", "5.298342365610588757368825689112906")
        assertApproxMatchesMpmath("acosh(2)", "1.316957896924816708625046347307968")
        assertApproxMatchesMpmath("acosh(1.0001)", "0.01414201777525232424406347484278800")
        assertApproxMatchesMpmath("atanh(0.5)", "0.5493061443340548456976226184612629")
        assertApproxMatchesMpmath("atanh(1e-20)", "1.000000000000000000000000000000000e-20")

        // Saturazione senza overflow per tanh(1000)
        val tanhBig = eval("tanh(1000)") as MathResult.Success
        assertTrue(tanhBig.value is ApproxDecimal)
        assertEquals("≈1", ExactResultFormatter.format(tanhBig.value, DisplayMode.DEC, approxSignificantDigits = 10))

        // Notazione abbreviata sinh^2(1) e cosh^2(1)
        val hypId = eval("cosh^2(1) - sinh^2(1)") as MathResult.Success
        assertEquals("≈1", ExactResultFormatter.format(hypId.value, DisplayMode.DEC, approxSignificantDigits = 34))

        // Errori di dominio
        assertEquals(
            MathError.DomainError(DomainErrorKind.HYPERBOLIC_OUT_OF_DOMAIN),
            (eval("acosh(0.5)") as MathResult.Failure).error,
        )
        assertEquals(
            MathError.DomainError(DomainErrorKind.HYPERBOLIC_OUT_OF_DOMAIN),
            (eval("atanh(1)") as MathResult.Failure).error,
        )
        assertEquals(
            MathError.DomainError(DomainErrorKind.HYPERBOLIC_OUT_OF_DOMAIN),
            (eval("atanh(-1.2)") as MathResult.Failure).error,
        )
    }

    @Test
    fun `categoria D e E — log2 esatto e approssimato, costante phi`() {
        assertEquals(ExactInteger.of(3), (eval("log2(8)") as MathResult.Success).value)
        assertEquals(ExactInteger.of(10), (eval("log2(1024)") as MathResult.Success).value)
        assertEquals(ExactInteger.of(-4), (eval("log2(1/16)") as MathResult.Success).value)
        assertEquals(ExactInteger.ZERO, (eval("log2(1)") as MathResult.Success).value)
        assertApproxMatchesMpmath("log2(10)", "3.321928094887362347870319429489390")
        assertEquals(
            MathError.DomainError(DomainErrorKind.NON_POSITIVE_LOGARITHM),
            (eval("log2(0)") as MathResult.Failure).error,
        )
        assertApproxMatchesMpmath("phi", "1.618033988749894848204586834365638")
    }

    @Test
    fun `categoria G e H — cancellazione a 4500 cifre e trigonometria al limite 1e200`() {
        val cancel = eval("((sqrt(2) + 10^4500) - 10^4500) - sqrt(2) + 1/17") as MathResult.Success
        val formatted = ExactResultFormatter.format(cancel.value, DisplayMode.DEC, approxSignificantDigits = 34)
        assertEquals("≈0.05882352941176470588235294117647059", formatted)

        val trigAtLimit = eval("sin(10^200)")
        assertTrue(trigAtLimit is MathResult.Success, "sin(10^200) deve riuscire: $trigAtLimit")

        val trigOverLimit = eval("sin(10^200 + 1)")
        assertTrue(
            trigOverLimit is MathResult.Failure && trigOverLimit.error is MathError.TrigArgumentRangeExceeded,
            "sin(10^200 + 1) deve restituire TrigArgumentRangeExceeded: $trigOverLimit",
        )
    }

    @Test
    fun `categoria I — gestione rigorosa di divisione per zero, overflow e simboli sconosciuti`() {
        assertEquals(MathError.DivisionByZero(), (eval("1 / (2 - 2)") as MathResult.Failure).error)
        val expOverflow = eval("exp(10^8)") as MathResult.Failure
        assertEquals(MathError.NumericalError(NumericalErrorKind.OVERFLOW), expOverflow.error)
        val unknown = eval("xyz + 1") as MathResult.Failure
        assertEquals(MathError.UnknownSymbol("xyz"), unknown.error)
    }

    @Test
    fun `categoria J e K — espressione composta con iperboliche, log2, phi e traccia procedimento`() {
        val expr = "sinh(1)^2 - cosh(1)^2 + asinh(sinh(2.5)) + log2(8) + phi"
        assertApproxMatchesMpmath(expr, "6.118033988749894848204586834365638")

        val traced = ScientificEvaluator.evaluateWithTrace("nCr(10, 3) + log2(8) + sinh(0)")
        assertTrue(traced.result is MathResult.Success)
        assertEquals(ExactInteger.of(123), (traced.result as MathResult.Success).value)
        assertTrue(traced.trace.stepsFor(TraceLevel.ESSENTIAL).any { it.description.contains("combinazioni") })
        assertTrue(traced.trace.stepsFor(TraceLevel.COMPLETE).any { it.description.contains("base 2") })
        assertTrue(traced.trace.stepsFor(TraceLevel.TECHNICAL).isNotEmpty())
    }

    @Test
    fun `categoria L — stabilita e prestazioni su 50 valutazioni scientifiche consecutive`() {
        val expressions = listOf(
            "sinh(1) + cosh(1)",
            "tanh(2) + asinh(3)",
            "acosh(5) + atanh(0.25)",
            "nCr(50, 25)",
            "nPr(15, 7)",
            "log2(1024) + phi",
            "sin(π/6) + cos(π/3) + ln(e^4)",
            "sqrt(2)^2 + cbrt(27)",
            "10! / nPr(10, 5)",
            "((sqrt(2) + 10^100) - 10^100) - sqrt(2) + 1/7",
        )
        val startNs = System.nanoTime()
        repeat(5) {
            for (expr in expressions) {
                val res = eval(expr)
                assertTrue(res is MathResult.Success, "Fallita valutazione `$expr`: $res")
            }
        }
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
        assertTrue(elapsedMs < 30_000L, "50 valutazioni scientifiche troppo lente: ${elapsedMs}ms")
    }
}
