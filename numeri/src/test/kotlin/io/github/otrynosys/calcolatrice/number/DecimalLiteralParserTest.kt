package io.github.otrynosys.calcolatrice.number

import io.github.otrynosys.calcolatrice.kernel.ComputationBudget
import io.github.otrynosys.calcolatrice.kernel.ExactResource
import io.github.otrynosys.calcolatrice.kernel.MathError
import io.github.otrynosys.calcolatrice.kernel.MathResult
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DecimalLiteralParserTest {

    private val defaultBudget = ComputationBudget()

    @Test
    fun `decimali finiti e notazione scientifica diventano razionali esatti`() {
        assertEquals(MathResult.Success(ExactNumber.of(1, 5)), DecimalLiteralParser.parse("0.2", defaultBudget))
        assertEquals(MathResult.Success(ExactNumber.of(1, 500)), DecimalLiteralParser.parse("2e-3", defaultBudget))
        assertEquals(MathResult.Success(ExactNumber.of(1, 500)), DecimalLiteralParser.parse("2E-3", defaultBudget))
        assertEquals(MathResult.Success(ExactNumber.of(1, 2)), DecimalLiteralParser.parse(".5", defaultBudget))
        assertEquals(MathResult.Success(ExactInteger.of(1_234_000)), DecimalLiteralParser.parse("12.34E+5", defaultBudget))
        assertEquals(MathResult.Success(ExactInteger.of(2_000)), DecimalLiteralParser.parse("2e3", defaultBudget))
        assertEquals(MathResult.Success(ExactInteger.of(2_000)), DecimalLiteralParser.parse("2e+3", defaultBudget))
        assertEquals(MathResult.Success(ExactInteger.ZERO), DecimalLiteralParser.parse("0.000e-9997", defaultBudget))
    }

    @Test
    fun `esponente oltre il limite viene rifiutato prima di allocare`() {
        val r1 = DecimalLiteralParser.parse("1e10001", defaultBudget)
        assertEquals(
            MathResult.Failure(MathError.ExponentLimitExceeded(defaultBudget.maxAbsExponent)),
            r1,
        )

        val r2 = DecimalLiteralParser.parse("1E+1000000000", defaultBudget)
        assertEquals(
            MathResult.Failure(MathError.ExponentLimitExceeded(defaultBudget.maxAbsExponent)),
            r2,
        )

        // Esponente con moltissime cifre: deve fermarsi appena supera maxAbsExponent.
        val hugeExp = "1e" + "9".repeat(500)
        val r3 = DecimalLiteralParser.parse(hugeExp, defaultBudget)
        assertEquals(
            MathResult.Failure(MathError.ExponentLimitExceeded(defaultBudget.maxAbsExponent)),
            r3,
        )
    }

    @Test
    fun `scala effettiva oltre maxDecimalScale viene rifiutata`() {
        val budget = ComputationBudget(maxAbsExponent = 100, maxDecimalScale = 10)
        val res = DecimalLiteralParser.parse("0.000001e-5", budget) // scale = 6 - (-5) = 11 > 10
        assertEquals(
            MathResult.Failure(MathError.NumberScaleExceeded(10)),
            res,
        )
    }

    @Test
    fun `superamento limite bit intero e razionale produce ExactLimitExceeded`() {
        val intBudget = ComputationBudget(maxExactIntegerBits = 16)
        val resInt = DecimalLiteralParser.parse("1e10", intBudget) // 10^10 > 2^16
        assertTrue(resInt is MathResult.Failure)
        assertEquals(
            MathError.ExactLimitExceeded(
                resource = ExactResource.INTEGER_BITS,
                limit = 16,
                approximationAvailable = false,
            ),
            (resInt as MathResult.Failure).error,
        )

        val ratBudget = ComputationBudget(maxExactRationalBits = 16)
        val resRat = DecimalLiteralParser.parse("1e-10", ratBudget) // 10^-10, den = 10^10 > 2^16
        assertTrue(resRat is MathResult.Failure)
        assertEquals(
            MathError.ExactLimitExceeded(
                resource = ExactResource.RATIONAL_BITS,
                limit = 16,
                approximationAvailable = false,
            ),
            (resRat as MathResult.Failure).error,
        )
    }
}
