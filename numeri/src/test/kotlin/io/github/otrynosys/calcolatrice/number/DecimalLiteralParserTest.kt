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
        assertEquals(MathResult.Success(ExactRational.of(1, 5)), DecimalLiteralParser.parse("0.2", defaultBudget))
        assertEquals(MathResult.Success(ExactRational.of(1, 500)), DecimalLiteralParser.parse("2e-3", defaultBudget))
        assertEquals(MathResult.Success(ExactRational.of(1, 500)), DecimalLiteralParser.parse("2E-3", defaultBudget))
        assertEquals(MathResult.Success(ExactRational.of(1, 2)), DecimalLiteralParser.parse(".5", defaultBudget))
        assertEquals(MathResult.Success(ExactRational.of(1_234_000)), DecimalLiteralParser.parse("12.34E+5", defaultBudget))
        assertEquals(MathResult.Success(ExactRational.of(2_000)), DecimalLiteralParser.parse("2e3", defaultBudget))
        assertEquals(MathResult.Success(ExactRational.of(2_000)), DecimalLiteralParser.parse("2e+3", defaultBudget))
        assertEquals(MathResult.Success(ExactRational.ZERO), DecimalLiteralParser.parse("0.000e-9997", defaultBudget))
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
    fun `superamento limite bit razionale produce ExactLimitExceeded`() {
        val budget = ComputationBudget(maxExactRationalBits = 16)
        val res = DecimalLiteralParser.parse("1e10", budget) // 10^10 > 2^16
        assertTrue(res is MathResult.Failure)
        val err = (res as MathResult.Failure).error
        assertEquals(
            MathError.ExactLimitExceeded(
                resource = ExactResource.RATIONAL_BITS,
                limit = 16,
                approximationAvailable = false,
            ),
            err,
        )
    }
}
