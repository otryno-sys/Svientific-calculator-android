package io.github.otrynosys.calcolatrice.number

import io.github.otrynosys.calcolatrice.kernel.CancellationToken
import io.github.otrynosys.calcolatrice.kernel.ComputationBudget
import io.github.otrynosys.calcolatrice.kernel.DomainErrorKind
import io.github.otrynosys.calcolatrice.kernel.ExactResource
import io.github.otrynosys.calcolatrice.kernel.ExecutionContext
import io.github.otrynosys.calcolatrice.kernel.MathError
import io.github.otrynosys.calcolatrice.kernel.MathResult
import io.github.otrynosys.calcolatrice.kernel.MonotonicClock
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.math.BigInteger

/**
 * Test dell'aritmetica esatta su [ExactInteger] ed [ExactRational].
 *
 * I valori attesi dei casi parametrici sono stati calcolati con una fonte indipendente
 * dalla JVM e dal motore Kotlin: Python 3.12 (`fractions.Fraction`, `math.factorial`,
 * `math.floor`).
 */
class ExactArithmeticTest {

    private fun parseExact(spec: String): ExactNumber {
        val slash = spec.indexOf('/')
        return if (slash < 0) {
            ExactInteger.of(BigInteger(spec))
        } else {
            ExactNumber.of(
                BigInteger(spec.substring(0, slash)),
                BigInteger(spec.substring(slash + 1)),
            )
        }
    }

    @ParameterizedTest(name = "{1} {0} {2} = {3}")
    @CsvSource(
        "+, 1/3, 2/3, 1",
        "+, -7/12, 5/18, -11/36",
        "+, 123456789012345678901234567890, 987654321098765432109876543210, 1111111110111111111011111111100",
        "-, 5/6, 11/6, -1",
        "-, -3/7, -10/21, 1/21",
        "*, -7/12, -24/35, 2/5",
        "*, 15/4, 8/5, 6",
        "/, 355/113, 710/339, 3/2",
        "/, -18/25, -9/5, 2/5",
        "/, 7, 2, 7/2",
        "/, 21, -7, -3",
    )
    fun `operazioni binarie esatte contro riferimento Python Fraction`(
        op: String,
        aStr: String,
        bStr: String,
        expectedStr: String,
    ) {
        val a = parseExact(aStr)
        val b = parseExact(bStr)
        val expected = parseExact(expectedStr)

        val actual = when (op) {
            "+" -> ExactArithmetic.add(a, b)
            "-" -> ExactArithmetic.subtract(a, b)
            "*" -> ExactArithmetic.multiply(a, b)
            "/" -> ExactArithmetic.divide(a, b)
            else -> error("Operatore non previsto: $op")
        }

        assertEquals(MathResult.Success(expected), actual)
        val value = (actual as MathResult.Success).value
        if (expected.isInteger) {
            assertTrue(value is ExactInteger, "Atteso ExactInteger per $expectedStr")
        } else {
            assertTrue(value is ExactRational, "Atteso ExactRational per $expectedStr")
        }
    }

    @ParameterizedTest(name = "{0} mod {1} = {2}")
    @CsvSource(
        "7, 3, 1",
        "-7, 3, 2",
        "7, -3, 1",
        "-7, -3, 2",
        "-6, 3, 0",
        "0, -5, 0",
        "7/2, 3/4, 1/2",
        "-7/2, 3/4, 1/4",
        "7/2, -3/4, 1/2",
        "-7/2, -3/4, 1/4",
        "-5/6, 2/3, 1/2",
        "10/3, 5/6, 0",
    )
    fun `modulo euclideo contro riferimento Python`(
        aStr: String,
        bStr: String,
        expectedStr: String,
    ) {
        val a = parseExact(aStr)
        val b = parseExact(bStr)
        val expected = parseExact(expectedStr)

        val res = ExactArithmetic.mod(a, b)
        assertEquals(MathResult.Success(expected), res)

        // Verifica invariante euclideo: 0 <= r < |b| e (a - r) / |b| è intero.
        val r = (res as MathResult.Success).value
        val absB = (ExactArithmetic.abs(b) as MathResult.Success).value
        assertTrue(r >= ExactInteger.ZERO)
        assertTrue(r < absB)
        val diff = (ExactArithmetic.subtract(a, r) as MathResult.Success).value
        val q = (ExactArithmetic.divide(diff, absB) as MathResult.Success).value
        assertTrue(q is ExactInteger, "Quoziente (a - r)/|b| deve essere intero, ottenuto $q")
    }

    @ParameterizedTest(name = "{0}! = {1}")
    @CsvSource(
        "0, 1",
        "1, 1",
        "2, 2",
        "5, 120",
        "10, 3628800",
        "20, 2432902008176640000",
        "30, 265252859812191058636308480000000",
        "50, 30414093201713378043612608166064768844377641568960512000000000000",
    )
    fun `fattoriale esatto contro riferimento Python math_factorial`(
        n: Long,
        expectedStr: String,
    ) {
        val expected = ExactInteger.of(BigInteger(expectedStr))
        val res = ExactArithmetic.factorial(ExactInteger.of(n))
        assertEquals(MathResult.Success(expected), res)
    }

    @ParameterizedTest(name = "({0})^({1}) = {2}")
    @CsvSource(
        "0, 0, 1",
        "0, 5, 0",
        "1, -999999999999, 1",
        "-1, 100, 1",
        "-1, 101, -1",
        "-1, -101, -1",
        "-2, 3, -8",
        "-2, 4, 16",
        "2, -5, 1/32",
        "-3/5, -4, 625/81",
        "-3/5, -3, -125/27",
        "7/3, 17, 232630513987207/129140163",
        "2/3, -20, 3486784401/1048576",
        "1/5, -12, 244140625",
    )
    fun `potenza con esponente intero contro riferimento Python Fraction`(
        baseStr: String,
        exp: Long,
        expectedStr: String,
    ) {
        val base = parseExact(baseStr)
        val exponent = ExactInteger.of(exp)
        val expected = parseExact(expectedStr)

        val res = ExactArithmetic.pow(base, exponent)
        assertEquals(MathResult.Success(expected), res)
    }

    @Test
    fun `abs e negate su interi, zero e razionali`() {
        assertEquals(MathResult.Success(ExactInteger.ZERO), ExactArithmetic.abs(ExactInteger.ZERO))
        assertEquals(MathResult.Success(ExactInteger.of(42)), ExactArithmetic.abs(ExactInteger.of(-42)))
        assertEquals(MathResult.Success(ExactNumber.of(7, 9)), ExactArithmetic.abs(ExactNumber.of(-7, 9)))
        assertEquals(MathResult.Success(ExactNumber.of(7, 9)), ExactArithmetic.abs(ExactNumber.of(7, 9)))

        assertEquals(MathResult.Success(ExactInteger.ZERO), ExactArithmetic.negate(ExactInteger.ZERO))
        assertEquals(MathResult.Success(ExactInteger.of(-5)), ExactArithmetic.negate(ExactInteger.of(5)))
        assertEquals(MathResult.Success(ExactNumber.of(3, 4)), ExactArithmetic.negate(ExactNumber.of(-3, 4)))
    }

    @Test
    fun `divisione per zero, mod zero, potenza zero negativa e dominio fattoriale`() {
        assertEquals(
            MathResult.Failure(MathError.DivisionByZero()),
            ExactArithmetic.divide(ExactInteger.of(5), ExactInteger.ZERO),
        )
        assertEquals(
            MathResult.Failure(MathError.DivisionByZero()),
            ExactArithmetic.mod(ExactInteger.of(7), ExactInteger.ZERO),
        )
        assertEquals(
            MathResult.Failure(MathError.DivisionByZero()),
            ExactArithmetic.pow(ExactInteger.ZERO, ExactInteger.of(-1)),
        )
        assertEquals(
            MathResult.Failure(MathError.DivisionByZero()),
            ExactArithmetic.pow(ExactInteger.ZERO, ExactInteger.of(-100)),
        )
        assertEquals(
            MathResult.Failure(MathError.DomainError(DomainErrorKind.NEGATIVE_FACTORIAL)),
            ExactArithmetic.factorial(ExactInteger.of(-1)),
        )
        assertEquals(
            MathResult.Failure(MathError.DomainError(DomainErrorKind.NON_INTEGER_FACTORIAL)),
            ExactArithmetic.factorial(ExactNumber.of(1, 2)),
        )
    }

    @Test
    fun `STRICT_ERROR sui limiti di bit senza degradazione silenziosa`() {
        val smallBudget = ComputationBudget(maxExactIntegerBits = 16, maxExactRationalBits = 16)

        // 2^15 = 32768 (16 bit) -> ok; 2^16 = 65536 (17 bit) -> ExactLimitExceeded.
        assertEquals(
            MathResult.Success(ExactInteger.of(32_768)),
            ExactArithmetic.pow(ExactInteger.of(2), ExactInteger.of(15), smallBudget),
        )
        assertEquals(
            MathResult.Failure(
                MathError.ExactLimitExceeded(
                    resource = ExactResource.INTEGER_BITS,
                    limit = 16,
                    approximationAvailable = true,
                ),
            ),
            ExactArithmetic.pow(ExactInteger.of(2), ExactInteger.of(16), smallBudget),
        )

        // Esponente enorme rifiutato preventivamente in O(1).
        assertEquals(
            MathResult.Failure(
                MathError.ExactLimitExceeded(
                    resource = ExactResource.INTEGER_BITS,
                    limit = 65_536,
                    approximationAvailable = true,
                ),
            ),
            ExactArithmetic.pow(ExactInteger.of(2), ExactInteger.of(1_000_000_000L)),
        )

        // Potenza razionale oltre maxExactRationalBits.
        assertEquals(
            MathResult.Failure(
                MathError.ExactLimitExceeded(
                    resource = ExactResource.RATIONAL_BITS,
                    limit = 16,
                    approximationAvailable = true,
                ),
            ),
            ExactArithmetic.pow(ExactNumber.of(3, 2), ExactInteger.of(11), smallBudget), // 3^11 = 177147 (18 bit)
        )

        // Fattoriale: 8! = 40320 (16 bit) -> ok; 9! = 362880 (19 bit) -> ExactLimitExceeded.
        assertEquals(
            MathResult.Success(ExactInteger.of(40_320)),
            ExactArithmetic.factorial(ExactInteger.of(8), smallBudget),
        )
        assertEquals(
            MathResult.Failure(
                MathError.ExactLimitExceeded(
                    resource = ExactResource.INTEGER_BITS,
                    limit = 16,
                    approximationAvailable = true,
                ),
            ),
            ExactArithmetic.factorial(ExactInteger.of(9), smallBudget),
        )

        // Fattoriale enorme rifiutato preventivamente da Stirling senza allocare.
        assertEquals(
            MathResult.Failure(
                MathError.ExactLimitExceeded(
                    resource = ExactResource.INTEGER_BITS,
                    limit = 65_536,
                    approximationAvailable = true,
                ),
            ),
            ExactArithmetic.factorial(ExactInteger.of(1_000_000)),
        )

        // Moltiplicazione e somma oltre limite.
        assertEquals(
            MathResult.Failure(
                MathError.ExactLimitExceeded(
                    resource = ExactResource.INTEGER_BITS,
                    limit = 16,
                    approximationAvailable = true,
                ),
            ),
            ExactArithmetic.multiply(ExactInteger.of(1000), ExactInteger.of(1000), smallBudget),
        )
        assertEquals(
            MathResult.Failure(
                MathError.ExactLimitExceeded(
                    resource = ExactResource.INTEGER_BITS,
                    limit = 16,
                    approximationAvailable = true,
                ),
            ),
            ExactArithmetic.add(ExactInteger.of(40_000), ExactInteger.of(40_000), smallBudget),
        )
    }

    @Test
    fun `add, subtract e mod controllano operandi e intermedi e non rifiutano risultati ridotti validi`() {
        // Caso dell'audit: 1/251 + 1/257 con limite 8 bit -> rifiutato (257 supera già 8 bit).
        val budget8 = ComputationBudget(maxExactRationalBits = 8)
        assertEquals(
            MathResult.Failure(
                MathError.ExactLimitExceeded(ExactResource.RATIONAL_BITS, 8, approximationAvailable = true),
            ),
            ExactArithmetic.add(ExactNumber.of(1, 251), ExactNumber.of(1, 257), budget8),
        )

        // Entrambi gli operandi <= 8 bit (127 = 7 bit, 131 = 8 bit), prodotto 127*131 = 16637 (15 bit > 8).
        assertEquals(
            MathResult.Failure(
                MathError.ExactLimitExceeded(ExactResource.RATIONAL_BITS, 8, approximationAvailable = true),
            ),
            ExactArithmetic.add(ExactNumber.of(1, 127), ExactNumber.of(1, 131), budget8),
        )
        assertEquals(
            MathResult.Failure(
                MathError.ExactLimitExceeded(ExactResource.RATIONAL_BITS, 8, approximationAvailable = true),
            ),
            ExactArithmetic.subtract(ExactNumber.of(1, 127), ExactNumber.of(1, 131), budget8),
        )
        assertEquals(
            MathResult.Failure(
                MathError.ExactLimitExceeded(ExactResource.RATIONAL_BITS, 8, approximationAvailable = true),
            ),
            ExactArithmetic.mod(ExactNumber.of(1, 127), ExactNumber.of(1, 131), budget8),
        )

        // Risultati ridotti che rientrano nei limiti NON devono essere rifiutati:
        // 1/30 + 1/42 = 12/210 = 2/35 (35 sta in 6 bit; 210 richiederebbe 8 bit).
        val budget6 = ComputationBudget(maxExactRationalBits = 6)
        assertEquals(
            MathResult.Success(ExactNumber.of(2, 35)),
            ExactArithmetic.add(ExactNumber.of(1, 30), ExactNumber.of(1, 42), budget6),
        )
        // 11/30 - 1/42 = 72/210 = 12/35 (12 e 35 stanno in 6 bit; 210 richiederebbe 8 bit).
        assertEquals(
            MathResult.Success(ExactNumber.of(12, 35)),
            ExactArithmetic.subtract(ExactNumber.of(11, 30), ExactNumber.of(1, 42), budget6),
        )
        // Cancellazione esatta a zero con denominatori al limite.
        assertEquals(
            MathResult.Success(ExactInteger.ZERO),
            ExactArithmetic.add(ExactNumber.of(1, 200), ExactNumber.of(-1, 200), budget8),
        )
        // mod: (1/30) mod (1/42) = 2/210 = 1/105 (105 sta in 7 bit; 210 richiederebbe 8 bit).
        val budget7 = ComputationBudget(maxExactRationalBits = 7)
        assertEquals(
            MathResult.Success(ExactNumber.of(1, 105)),
            ExactArithmetic.mod(ExactNumber.of(1, 30), ExactNumber.of(1, 42), budget7),
        )
        // mod con limite 8 bit:
        // - mod(127/126, 1/127) = 1/16002 (denominatore 14 bit > 8) -> rifiuto.
        // - mod(127/2, 1/127) = 1/254 (denominatore 8 bit <= 8, anche se l'intermedio 127*127 ha 14 bit) -> 1/254.
        assertEquals(
            MathResult.Failure(
                MathError.ExactLimitExceeded(ExactResource.RATIONAL_BITS, 8, approximationAvailable = true),
            ),
            ExactArithmetic.mod(ExactNumber.of(127, 126), ExactNumber.of(1, 127), budget8),
        )
        assertEquals(
            MathResult.Success(ExactNumber.of(1, 254)),
            ExactArithmetic.mod(ExactNumber.of(127, 2), ExactNumber.of(1, 127), budget8),
        )

        // Operando intero già oltre maxExactIntegerBits rifiutato prima di operare.
        val intBudget8 = ComputationBudget(maxExactIntegerBits = 8)
        assertEquals(
            MathResult.Failure(
                MathError.ExactLimitExceeded(ExactResource.INTEGER_BITS, 8, approximationAvailable = true),
            ),
            ExactArithmetic.add(ExactInteger.of(1000), ExactInteger.of(-1000), intBudget8),
        )
    }

    @Test
    fun `cancellazione e timeout interrompono operazioni lunghe a lavoro gia iniziato`() {
        // Cancellazione durante factorial(500) dopo 3 checkpoint già superati.
        val factToken = CancellationToken()
        var factClockCalls = 0
        val factCancelClock = MonotonicClock {
            factClockCalls++
            // Chiamata 1 = costruttore; chiamate 2..4 = ingresso + prime combinazioni productRange.
            if (factClockCalls == 4) factToken.cancel()
            0L
        }
        val factCancelled = ExactArithmetic.factorial(
            ExactInteger.of(500),
            ExecutionContext(cancellation = factToken, clock = factCancelClock),
        )
        assertEquals(MathResult.Failure(MathError.Cancelled), factCancelled)
        assertTrue(factClockCalls >= 4, "factorial deve essere interrotto durante il calcolo (chiamate=$factClockCalls)")

        // Cancellazione durante pow(3, 200) dopo 3 checkpoint già superati.
        val powToken = CancellationToken()
        var powClockCalls = 0
        val powCancelClock = MonotonicClock {
            powClockCalls++
            if (powClockCalls == 4) powToken.cancel()
            0L
        }
        val powCancelled = ExactArithmetic.pow(
            ExactInteger.of(3),
            ExactInteger.of(200),
            ExecutionContext(cancellation = powToken, clock = powCancelClock),
        )
        assertEquals(MathResult.Failure(MathError.Cancelled), powCancelled)
        assertTrue(powClockCalls >= 4, "pow deve essere interrotta durante il ciclo (chiamate=$powClockCalls)")

        // Timeout durante pow(3, 200) solo dopo 4 checkpoint sotto soglia.
        var powTimeoutCalls = 0
        val powTimeoutClock = MonotonicClock {
            powTimeoutCalls++
            if (powTimeoutCalls <= 5) 0L else 50_000_000L
        }
        val timeoutBudget = ComputationBudget(timeoutMillis = 10)
        val powTimedOut = ExactArithmetic.pow(
            ExactInteger.of(3),
            ExactInteger.of(200),
            ExecutionContext(budget = timeoutBudget, clock = powTimeoutClock),
        )
        assertEquals(MathResult.Failure(MathError.TimeoutExceeded(10)), powTimedOut)
        assertTrue(powTimeoutCalls >= 6, "Timeout su pow deve scattare dopo più iterazioni (chiamate=$powTimeoutCalls)")

        // Timeout durante factorial(500) solo dopo 3 checkpoint sotto soglia.
        var factTimeoutCalls = 0
        val factTimeoutClock = MonotonicClock {
            factTimeoutCalls++
            if (factTimeoutCalls <= 4) 0L else 50_000_000L
        }
        val factTimedOut = ExactArithmetic.factorial(
            ExactInteger.of(500),
            ExecutionContext(budget = timeoutBudget, clock = factTimeoutClock),
        )
        assertEquals(MathResult.Failure(MathError.TimeoutExceeded(10)), factTimedOut)
        assertTrue(factTimeoutCalls >= 5, "Timeout su factorial deve scattare dopo più iterazioni (chiamate=$factTimeoutCalls)")
    }

    @Test
    fun `identita algebriche esatte su razionali`() {
        val samples = listOf(
            ExactNumber.of(-7, 12),
            ExactNumber.of(5, 6),
            ExactNumber.of(0, 1),
            ExactNumber.of(13, 1),
            ExactNumber.of(-11, 3),
        )
        for (a in samples) {
            for (b in samples) {
                val sum1 = (ExactArithmetic.add(a, b) as MathResult.Success).value
                val sum2 = (ExactArithmetic.add(b, a) as MathResult.Success).value
                assertEquals(sum1, sum2)

                // (a + b) - b == a
                assertEquals(MathResult.Success(a), ExactArithmetic.subtract(sum1, b))

                // (a * b) == (b * a)
                val prod1 = (ExactArithmetic.multiply(a, b) as MathResult.Success).value
                val prod2 = (ExactArithmetic.multiply(b, a) as MathResult.Success).value
                assertEquals(prod1, prod2)

                // (a / b) * b == a per b != 0
                if (b.signum != 0) {
                    val q = (ExactArithmetic.divide(a, b) as MathResult.Success).value
                    assertEquals(MathResult.Success(a), ExactArithmetic.multiply(q, b))
                }
            }
        }
    }
}
