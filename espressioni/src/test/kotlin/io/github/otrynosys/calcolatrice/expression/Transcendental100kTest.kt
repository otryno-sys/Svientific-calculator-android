package io.github.otrynosys.calcolatrice.expression

import io.github.otrynosys.calcolatrice.kernel.ComputationBudget
import io.github.otrynosys.calcolatrice.kernel.ExecutionContext
import io.github.otrynosys.calcolatrice.kernel.MathResult
import io.github.otrynosys.calcolatrice.number.ApproxDecimal
import io.github.otrynosys.calcolatrice.number.DisplayMode
import io.github.otrynosys.calcolatrice.number.ExactResultFormatter
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

/**
 * Fase 7 — Verifica progressiva di tutte le 11 funzioni trascendenti da 100 fino a 100.000 cifre
 * tramite gli algoritmi O(M(p) log p) in [io.github.otrynosys.calcolatrice.scientific.HighPrecisionAgmMath].
 *
 * Tutti i checkpoint di testa (22 caratteri) e coda (20 cifre significative) sono stati generati
 * offline in modo indipendente con Python `mpmath` a `precision + 30` cifre decimali.
 */
class Transcendental100kTest {

    private data class RefCase(
        val expr: String,
        val precision: Int,
        val head: String,
        val tail: String,
    )

    private fun verify(case: RefCase, timeoutMillis: Long = 120_000L) {
        val budget = ComputationBudget(
            decimalPrecision = case.precision,
            timeoutMillis = timeoutMillis,
        )
        val rt = Runtime.getRuntime()
        val memBefore = rt.totalMemory() - rt.freeMemory()
        val startNs = System.nanoTime()

        val res = ScientificEvaluator.evaluate(
            input = case.expr,
            context = ExecutionContext(budget = budget),
        )
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
        val memAfter = rt.totalMemory() - rt.freeMemory()

        assertTrue(res is MathResult.Success, "Fallito `${case.expr}` a ${case.precision} cifre: $res")
        val approx = (res as MathResult.Success).value as ApproxDecimal
        assertEquals(case.precision, approx.precision)

        val formatted = ExactResultFormatter.format(
            value = approx,
            mode = DisplayMode.DEC,
            maxDisplayChars = maxOf(ExactResultFormatter.DEFAULT_MAX_DISPLAY_CHARS, case.precision + 64),
            approxSignificantDigits = case.precision,
        )
        assertNotNull(formatted, "Formatter null per `${case.expr}` a ${case.precision} cifre")
        val plain = formatted!!.removePrefix("≈")
        assertTrue(
            plain.startsWith(case.head),
            "Testa errata per `${case.expr}` a ${case.precision} cifre: atteso ${case.head}, ottenuto ${plain.take(26)}",
        )
        val trimmedTail = case.tail.trimEnd('0')
        assertTrue(
            plain.endsWith(trimmedTail),
            "Coda errata per `${case.expr}` a ${case.precision} cifre: atteso $trimmedTail, ottenuto ${plain.takeLast(24)}",
        )
        println(
            "[AGM-100K] expr=${case.expr} digits=${case.precision} timeMs=$elapsedMs " +
                "absError=${approx.absError} effDigits=${approx.effectiveDigits} " +
                "heapDeltaKB=${(memAfter - memBefore) / 1024}",
        )
    }

    @Test
    fun `tutte le 11 trascendenti verificate a 100, 1000, 5000 e 10000 cifre contro mpmath`() {
        val cases = listOf(
            // 100 cifre
            RefCase("exp(1)", 100, "2.71828182845904523536", "94571382178525166427"),
            RefCase("ln(2)", 100, "0.69314718055994530941", "56058633269964186875"),
            RefCase("sin(1)", 100, "0.84147098480789650665", "89486397435430526959"),
            RefCase("cos(1)", 100, "0.54030230586813971740", "45179518560871830893"),
            RefCase("atan(0.5)", 100, "0.46364760900080611621", "53006002839848878926"),
            RefCase("sinh(1)", 100, "1.17520119364380145688", "95607117452089623392"),
            RefCase("cosh(1)", 100, "1.54308063481524377847", "98964264726435543036"),
            RefCase("tanh(1)", 100, "0.76159415595576488811", "34589475216736767144"),
            RefCase("asinh(1)", 100, "0.88137358701954302523", "78337068919102560429"),
            RefCase("acosh(2)", 100, "1.31695789692481670862", "76074219013450101784"),
            RefCase("atanh(0.5)", 100, "0.54930614433405484569", "34368078774068660444"),
            // 1.000 cifre
            RefCase("exp(1)", 1_000, "2.71828182845904523536", "21267154688957035035"),
            RefCase("ln(2)", 1_000, "0.69314718055994530941", "56872747782344535348"),
            RefCase("sin(1)", 1_000, "0.84147098480789650665", "93983830395678167948"),
            RefCase("cos(1)", 1_000, "0.54030230586813971740", "14294188326444690784"),
            RefCase("atan(0.5)", 1_000, "0.46364760900080611621", "71151892771722644634"),
            RefCase("sinh(1)", 1_000, "1.17520119364380145688", "54704615559681048668"),
            RefCase("cosh(1)", 1_000, "1.54308063481524377847", "66562539129275986367"),
            RefCase("tanh(1)", 1_000, "0.76159415595576488811", "23990410167453556721"),
            RefCase("asinh(1)", 1_000, "0.88137358701954302523", "64770165378597556839"),
            RefCase("acosh(2)", 1_000, "1.31695789692481670862", "78674196973506092865"),
            RefCase("atanh(0.5)", 1_000, "0.54930614433405484569", "52738897711466986662"),
            // 5.000 cifre
            RefCase("exp(1)", 5_000, "2.71828182845904523536", "96873869117066666147"),
            RefCase("ln(2)", 5_000, "0.69314718055994530941", "84640802839449964928"),
            RefCase("sin(1)", 5_000, "0.84147098480789650665", "99367102349119256682"),
            RefCase("cos(1)", 5_000, "0.54030230586813971740", "31890108449578782611"),
            RefCase("atan(0.5)", 5_000, "0.46364760900080611621", "11680555889266734227"),
            RefCase("sinh(1)", 5_000, "1.17520119364380145688", "64720104952425434800"),
            RefCase("cosh(1)", 5_000, "1.54308063481524377847", "32153764164641231347"),
            RefCase("tanh(1)", 5_000, "0.76159415595576488811", "99890270252195756703"),
            RefCase("asinh(1)", 5_000, "0.88137358701954302523", "45689308599217720582"),
            RefCase("acosh(2)", 5_000, "1.31695789692481670862", "50481963667594146963"),
            RefCase("atanh(0.5)", 5_000, "0.54930614433405484569", "45510912391247276804"),
            // 10.000 cifre
            RefCase("exp(1)", 10_000, "2.71828182845904523536", "98704230017946553679"),
            RefCase("ln(2)", 10_000, "0.69314718055994530941", "13401856601359655561"),
            RefCase("sin(1)", 10_000, "0.84147098480789650665", "83040463570333626395"),
            RefCase("cos(1)", 10_000, "0.54030230586813971740", "98359643603491551793"),
            RefCase("atan(0.5)", 10_000, "0.46364760900080611621", "97692519019611823032"),
            RefCase("sinh(1)", 10_000, "1.17520119364380145688", "47193591060358433148"),
            RefCase("cosh(1)", 10_000, "1.54308063481524377847", "51510638957588120530"),
            RefCase("tanh(1)", 10_000, "0.76159415595576488811", "20937615057490567621"),
            RefCase("asinh(1)", 10_000, "0.88137358701954302523", "52115571953887485627"),
            RefCase("acosh(2)", 10_000, "1.31695789692481670862", "93275765754937081995"),
            RefCase("atanh(0.5)", 10_000, "0.54930614433405484569", "51025356032907083982"),
        )
        for (c in cases) verify(c)
    }

    @Test
    fun `famiglie AGM e Newton verificate a 50000 cifre in CI contro mpmath`() {
        val cases = listOf(
            RefCase("ln(2)", 50_000, "0.69314718055994530941", "11662336142139883595"),
            RefCase("exp(1)", 50_000, "2.71828182845904523536", "07573031466562485810"),
            RefCase("atan(0.5)", 50_000, "0.46364760900080611621", "64274358622647756466"),
            RefCase("sin(1)", 50_000, "0.84147098480789650665", "20729958070724007571"),
            RefCase("sinh(1)", 50_000, "1.17520119364380145688", "31713144451985854602"),
        )
        for (c in cases) verify(c, timeoutMillis = 120_000L)
    }

    @Test
    @Tag("extreme-100k")
    fun `iperboliche e inverse verificate a 100000 cifre contro mpmath`() {
        val cases = listOf(
            RefCase("sinh(1)", 100_000, "1.17520119364380145688", "37669360838502045820"),
            RefCase("cosh(1)", 100_000, "1.54308063481524377847", "67759747133598381346"),
            RefCase("tanh(1)", 100_000, "0.76159415595576488811", "69895747016315581266"),
            RefCase("asinh(1)", 100_000, "0.88137358701954302523", "68849909192694622718"),
            RefCase("acosh(2)", 100_000, "1.31695789692481670862", "10020205099896524830"),
            RefCase("atanh(0.5)", 100_000, "0.54930614433405484569", "86570846662791817710"),
        )
        for (c in cases) verify(c, timeoutMillis = 180_000L)
    }

    @Test
    @Tag("extreme-100k")
    fun `ln, exp, atan, sin e cos verificate a 100000 cifre contro mpmath`() {
        val cases = listOf(
            RefCase("ln(2)", 100_000, "0.69314718055994530941", "02205469487696859274"),
            RefCase("exp(1)", 100_000, "2.71828182845904523536", "05429107972100427166"),
            RefCase("atan(0.5)", 100_000, "0.46364760900080611621", "01304704118165136884"),
            RefCase("sin(1)", 100_000, "0.84147098480789650665", "91863302912746790280"),
            RefCase("cos(1)", 100_000, "0.54030230586813971740", "15693757347481063505"),
        )
        for (c in cases) verify(c, timeoutMillis = 180_000L)
    }

    @Test
    fun `argomenti piccolissimi, grandi e vicini ai limiti di dominio a 5000 e 10000 cifre`() {
        val budget10k = ComputationBudget(decimalPrecision = 10_000, timeoutMillis = 60_000L)
        val exprs = listOf(
            "exp(1e-20)",
            "ln(1 + 1e-20)",
            "sin(1e-20)",
            "sinh(1e-20)",
            "asinh(1e-20)",
            "atanh(1e-20)",
            "acosh(1.0001)",
            "atanh(0.9999)",
            "asinh(10^20)",
            "ln(10^500)",
        )
        for (expr in exprs) {
            val res = ScientificEvaluator.evaluate(expr, context = ExecutionContext(budget = budget10k))
            assertTrue(res is MathResult.Success, "Fallito caso limite `$expr` a 10.000 cifre: $res")
            val approx = (res as MathResult.Success).value as ApproxDecimal
            assertEquals(10_000, approx.precision)
            assertEquals(10_000, approx.effectiveDigits)
        }
    }
}
