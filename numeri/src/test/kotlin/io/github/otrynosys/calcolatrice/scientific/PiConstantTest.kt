package io.github.otrynosys.calcolatrice.scientific

import io.github.otrynosys.calcolatrice.kernel.AngleUnit
import io.github.otrynosys.calcolatrice.kernel.ComputationBudget
import io.github.otrynosys.calcolatrice.kernel.MathError
import io.github.otrynosys.calcolatrice.kernel.MathResult
import io.github.otrynosys.calcolatrice.kernel.NumericalErrorKind
import io.github.otrynosys.calcolatrice.number.ApproxDecimal
import io.github.otrynosys.calcolatrice.number.ExactInteger
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.math.BigInteger
import java.math.MathContext
import java.math.RoundingMode
import java.security.MessageDigest

/**
 * Test dedicati alla risorsa offline `pi_100000.txt` (Incarico 011):
 * - numero esatto di cifre decimali (100.000);
 * - prime e ultime cifre;
 * - blocchi distribuiti lungo tutte le 100.000 cifre e SHA-256 contro seconda implementazione
 *   indipendente (Chudnovsky binary splitting vs formula di Störmer a 4 termini);
 * - caricamento offline a singola copia in memoria e precisione adattiva;
 * - invarianza del limite `1e200`, `PRECISION_LIMIT` e risultati trigonometrici con argomenti grandi.
 */
class PiConstantTest {

    @Test
    fun `risorsa offline pi_100000 contiene esattamente 100000 cifre decimali e coincide con riferimento indipendente`() {
        val raw = MathConstants.pi100kString
        assertSame(raw, MathConstants.pi100kString, "Deve esistere una sola copia della stringa in memoria")

        assertTrue(raw.startsWith("3."))
        val frac = raw.substring(2)
        assertEquals(100_000, frac.length, "Attese esattamente 100.000 cifre decimali dopo il punto")
        assertTrue(frac.all { it in '0'..'9' }, "Tutte le cifre decimali devono essere cifre ASCII 0..9")

        // Prime 20 cifre decimali e ultime 20 cifre decimali (offset 99.980..99.999)
        assertEquals("14159265358979323846", frac.substring(0, 20))
        assertEquals("67420805655493624646", frac.substring(99_980, 100_000))

        // Blocchi distribuiti lungo tutte le 100.000 cifre (verificati con Störmer 4 termini)
        val checkpoints = mapOf(
            0 to "14159265358979323846",
            1_000 to "38095257201065485863",
            10_000 to "56672279661988578279",
            25_000 to "42766263684183068019",
            50_000 to "30093691889255865784",
            75_000 to "43361371065518599876",
            90_000 to "19691604809946068149",
            99_980 to "67420805655493624646",
        )
        for ((offset, expectedBlock) in checkpoints) {
            assertEquals(
                expectedBlock,
                frac.substring(offset, offset + 20),
                "Discrepanza al blocco offset=$offset",
            )
        }

        // Verifica integrale SHA-256 su tutte le 100.000 cifre
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(raw.toByteArray(Charsets.US_ASCII))
            .joinToString("") { "%02x".format(it) }
        assertEquals(
            "6fba00bd4d732bf518635d1e28e5292c8db6ee4c26285fe43d5ae9d104655cd9",
            digest,
        )

        // Coerenza del prefisso veloce PI_360 con pi_100000.txt (arrotondato alla 360a cifra)
        val from100k360 = BigDecimal(raw.substring(0, 365))
            .round(MathContext(360, RoundingMode.HALF_EVEN))
        assertEquals(0, MathConstants.PI_360.compareTo(from100k360))
    }

    @Test
    fun `precisione adattiva di pi rispetta MathContext e rifiuta richieste oltre 100001 cifre`() {
        val pi34 = MathConstants.pi(MathContext(34, RoundingMode.HALF_EVEN))
        assertEquals(BigDecimal("3.141592653589793238462643383279503"), pi34)

        val pi1000 = MathConstants.pi(MathContext(1_000, RoundingMode.HALF_EVEN))
        assertEquals(1_000, pi1000.precision())
        assertTrue(pi1000.toPlainString().startsWith("3.14159265358979323846"))

        val piFull = MathConstants.piWithDecimalPlaces(100_000)
        assertEquals(100_000, piFull.scale())
        assertTrue(piFull.toPlainString().endsWith("67420805655493624646"))

        assertThrows(IllegalArgumentException::class.java) {
            MathConstants.pi(MathContext(100_002, RoundingMode.HALF_EVEN))
        }
    }

    @Test
    fun `sin e cos con argomenti grandi restano invariati e mantengono limite 1e200 e PRECISION_LIMIT`() {
        val x200 = ExactInteger.of(BigInteger.TEN.pow(200))
        val sin200 = ScientificFunctions.sin(x200, AngleUnit.RADIANS) as MathResult.Success
        val cos200 = ScientificFunctions.cos(x200, AngleUnit.RADIANS) as MathResult.Success
        assertTrue((sin200.value as ApproxDecimal).value.subtract(BigDecimal("0.969171481070262959066135349480150478")).abs() <= BigDecimal("1e-32"))
        assertTrue((cos200.value as ApproxDecimal).value.subtract(BigDecimal("-0.246387175559266734332146730544044268")).abs() <= BigDecimal("1e-32"))

        // Limite 1e200 invariato
        val beyond = ExactInteger.of(BigInteger.TEN.pow(200).add(BigInteger.ONE))
        assertEquals(
            MathResult.Failure(
                MathError.TrigArgumentRangeExceeded(
                    limit = "1e200",
                    functionName = "sin",
                    argumentValue = ">1e200",
                ),
            ),
            ScientificFunctions.sin(beyond, AngleUnit.RADIANS),
        )

        // PRECISION_LIMIT preservato per ApproxDecimal con perdita di fase
        val approxHuge = (ApproxDecimal.of(
            BigDecimal("1.414213562373095048801688724209698E+40"),
            ComputationBudget(),
        ) as MathResult.Success).value
        assertEquals(
            MathResult.Failure(MathError.NumericalError(NumericalErrorKind.PRECISION_LIMIT)),
            ScientificFunctions.sin(approxHuge, AngleUnit.RADIANS),
        )
    }
}
