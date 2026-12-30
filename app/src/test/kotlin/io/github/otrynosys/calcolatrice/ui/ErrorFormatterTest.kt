package io.github.otrynosys.calcolatrice.ui

import io.github.otrynosys.calcolatrice.kernel.BudgetResource
import io.github.otrynosys.calcolatrice.kernel.DomainErrorKind
import io.github.otrynosys.calcolatrice.kernel.ExactResource
import io.github.otrynosys.calcolatrice.kernel.MathError
import io.github.otrynosys.calcolatrice.kernel.NumericalErrorKind
import io.github.otrynosys.calcolatrice.kernel.SyntaxErrorCode
import io.github.otrynosys.calcolatrice.kernel.UnsupportedFeature
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class ErrorFormatterTest {

    @Test
    fun `Cancelled non produce messaggio mentre tutti gli altri errori producono testo in italiano`() {
        assertNull(ErrorFormatter.format(MathError.Cancelled))

        val errors = listOf(
            MathError.DivisionByZero(),
            MathError.TrigArgumentRangeExceeded("1e100"),
            MathError.UnknownSymbol("x"),
            MathError.UnsupportedOperation(UnsupportedFeature.FUNCTION, "sin"),
            MathError.UnsupportedOperation(UnsupportedFeature.CONSTANT, "π"),
            MathError.UnsupportedOperation(UnsupportedFeature.NON_INTEGER_EXPONENT, "1/2"),
            MathError.UnsupportedOperation(UnsupportedFeature.SESSION_NAME, "Ans"),
            MathError.ExactLimitExceeded(ExactResource.INTEGER_BITS, 65_536, true),
            MathError.ExactLimitExceeded(ExactResource.RATIONAL_BITS, 65_536, true),
            MathError.ExponentLimitExceeded(10_000),
            MathError.NumberScaleExceeded(10_000),
            MathError.AstHeightExceeded(200, 10),
            MathError.BudgetExceeded(BudgetResource.INPUT_CHARS, 1000, 1000),
            MathError.BudgetExceeded(BudgetResource.TOKENS, 1000, 500),
            MathError.BudgetExceeded(BudgetResource.AST_NODES, 2000, 500),
            MathError.TimeoutExceeded(10_000),
        ) + DomainErrorKind.entries.map { kind ->
            MathError.DomainError(kind)
        } + NumericalErrorKind.entries.map { kind ->
            MathError.NumericalError(kind)
        } + SyntaxErrorCode.entries.map { code ->
            MathError.SyntaxError(code, position = 0, detail = "?")
        }

        for (err in errors) {
            val msg = ErrorFormatter.format(err)
            assertNotNull(msg, "Messaggio nullo per $err")
            assertFalse(msg!!.isBlank(), "Messaggio vuoto per $err")
        }
    }
}
