package io.github.otrynosys.calcolatrice.expression

import io.github.otrynosys.calcolatrice.kernel.CancellationToken
import io.github.otrynosys.calcolatrice.kernel.ComputationBudget
import io.github.otrynosys.calcolatrice.kernel.DomainErrorKind
import io.github.otrynosys.calcolatrice.kernel.ExactResource
import io.github.otrynosys.calcolatrice.kernel.ExecutionContext
import io.github.otrynosys.calcolatrice.kernel.MathError
import io.github.otrynosys.calcolatrice.kernel.MathResult
import io.github.otrynosys.calcolatrice.kernel.MonotonicClock
import io.github.otrynosys.calcolatrice.kernel.UnsupportedFeature
import io.github.otrynosys.calcolatrice.number.ExactInteger
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

/**
 * Test end-to-end (testo -> AST -> risultato esatto) e visite iterative di [ExactEvaluator].
 *
 * I valori attesi delle espressioni sono stati calcolati con una fonte indipendente dalla JVM:
 * Python 3.12 (`fractions.Fraction`, `math.factorial`, `math.floor`).
 */
class ExactEvaluatorTest {

    @ParameterizedTest(name = "`{0}` = {1}")
    @CsvSource(
        "'2+2', '4'",
        "'1/3+1/6', '1/2'",
        "'0.1+0.2', '3/10'",
        "'2e-3 + 3E-3', '1/200'",
        "'1/2*3', '3/2'",
        "'1/2(3)', '1/6'",
        "'-2^2', '-4'",
        "'(-2)^2', '4'",
        "'2^3^2', '512'",
        "'2^-3', '1/8'",
        "'(2^-3)*4', '1/2'",
        "'2^(-3*2)', '1/64'",
        "'2^3!', '64'",
        "'(2+3)!', '120'",
        "'0.25^-2', '16'",
        "'1.5 mod 0.4', '3/10'",
        "'(-1.5) mod 0.4', '1/10'",
        "'7 mod -3', '1'",
        "'-7 mod -3', '2'",
        "'(7/2) mod (3/4)', '1/2'",
        "'(-7/2) mod (3/4)', '1/4'",
        "'abs(-7/3)', '7/3'",
        "'abs(1/3 - 5/6)', '1/2'",
        "'2abs(-3)', '6'",
        "'abs(-3)!', '6'",
        "'0^0', '1'",
        "'0^5', '0'",
        "'2^(4/2)', '4'",
        "'2×3', '6'",
        "'1/2×3', '3/2'",
        "'(2^-3)×4', '1/2'",
        "'0.1×0.2', '1/50'",
        "'6÷3', '2'",
        "'2×3÷4', '3/2'",
        "'5−3', '2'",
        "'−2^2', '-4'",
        "'2^−3', '1/8'",
        "'(-3/5)^-3 + 5/27', '-40/9'",
        "'(10!)/(7!*3!)', '120'",
    )
    fun `valutazione end-to-end contro riferimento Python`(input: String, expected: String) {
        val res = ExactEvaluator.evaluate(input)
        assertTrue(res is MathResult.Success, "Atteso $expected per `$input`, ottenuto $res")
        assertEquals(expected, (res as MathResult.Success).value.toString())
    }

    @ParameterizedTest(name = "`{0}` -> UnsupportedOperation({1})")
    @CsvSource(
        "'sqrt(2)', FUNCTION",
        "'sqrt(4)', FUNCTION",
        "'√(9)', FUNCTION",
        "'√9', FUNCTION",
        "'cbrt(8)', FUNCTION",
        "'sin(0)', FUNCTION",
        "'cos(0)', FUNCTION",
        "'tan(0)', FUNCTION",
        "'asin(0)', FUNCTION",
        "'acos(1)', FUNCTION",
        "'atan(0)', FUNCTION",
        "'ln(1)', FUNCTION",
        "'log(10)', FUNCTION",
        "'exp(0)', FUNCTION",
        "'π', CONSTANT",
        "'2π', CONSTANT",
        "'e', CONSTANT",
        "'e^2', CONSTANT",
        "'2^(1/2)', NON_INTEGER_EXPONENT",
        "'4^(1/2)', NON_INTEGER_EXPONENT",
        "'(-8)^(1/3)', NON_INTEGER_EXPONENT",
        "'2^0.5', NON_INTEGER_EXPONENT",
        "'Ans', SESSION_NAME",
        "'Ans + 1', SESSION_NAME",
        "'M', SESSION_NAME",
        "'2M', SESSION_NAME",
    )
    fun `funzionalita fuori perimetro esatto danno errore esplicito non ancora supportato`(
        input: String,
        featureName: String,
    ) {
        val res = ExactEvaluator.evaluate(input)
        assertTrue(res is MathResult.Failure, "Atteso UnsupportedOperation($featureName) per `$input`, ottenuto $res")
        val err = (res as MathResult.Failure).error
        assertTrue(err is MathError.UnsupportedOperation, "Atteso UnsupportedOperation, ottenuto $err")
        assertEquals(UnsupportedFeature.valueOf(featureName), (err as MathError.UnsupportedOperation).feature)
    }

    @Test
    fun `errori di simbolo, dominio, divisione per zero e STRICT_ERROR in valutazione`() {
        assertEquals(
            MathResult.Failure(MathError.UnknownSymbol("xy")),
            ExactEvaluator.evaluate("xy"),
        )
        assertEquals(
            MathResult.Failure(MathError.DomainError(DomainErrorKind.INVALID_ARITY)),
            ExactEvaluator.evaluate("abs(1, 2)"),
        )
        assertEquals(
            MathResult.Failure(MathError.DomainError(DomainErrorKind.NEGATIVE_FACTORIAL)),
            ExactEvaluator.evaluate("(-1)!"),
        )
        assertEquals(
            MathResult.Failure(MathError.DomainError(DomainErrorKind.NON_INTEGER_FACTORIAL)),
            ExactEvaluator.evaluate("(1/2)!"),
        )
        assertEquals(
            MathResult.Failure(MathError.DivisionByZero()),
            ExactEvaluator.evaluate("1/0"),
        )
        assertEquals(
            MathResult.Failure(MathError.DivisionByZero()),
            ExactEvaluator.evaluate("0^-2"),
        )
        assertEquals(
            MathResult.Failure(
                MathError.ExactLimitExceeded(
                    resource = ExactResource.INTEGER_BITS,
                    limit = 65_536,
                    approximationAvailable = true,
                ),
            ),
            ExactEvaluator.evaluate("2^1000000"),
        )
        assertEquals(
            MathResult.Failure(
                MathError.ExactLimitExceeded(
                    resource = ExactResource.INTEGER_BITS,
                    limit = 65_536,
                    approximationAvailable = true,
                ),
            ),
            ExactEvaluator.evaluate("1000000!"),
        )
    }

    @Test
    fun `visita iterativa valuta un albero profondo 50000 nodi senza StackOverflowError`() {
        // 50.000 nodi: 1 + 1 + ... + 1 (catena sinistra di 25.000 Add => 25.001 foglie + 25.000 nodi)
        // più 25.000 Neg annidati (pari -> segno invariato).
        var node: SyntaxNode = SyntaxNode.NumberLiteral(ExactInteger.ONE)
        repeat(25_000) {
            node = SyntaxNode.Binary(BinaryOp.ADD, node, SyntaxNode.NumberLiteral(ExactInteger.ONE))
        }
        repeat(25_000) {
            node = SyntaxNode.Unary(UnaryOp.NEG, node)
        }
        assertEquals(50_001, node.height)

        val res = ExactEvaluator.evaluate(node)
        assertEquals(MathResult.Success(ExactInteger.of(25_001)), res)
    }

    @Test
    fun `cancellazione e timeout interrompono la valutazione a lavoro gia iniziato`() {
        // Costruiamo l'AST prima, così i checkpoint appartengono solo alla fase di valutazione.
        val expr = (1..30).joinToString("+") { "$it" }
        val ast = (ExpressionParser.parse(expr) as MathResult.Success).value

        val token = CancellationToken()
        var cancelCalls = 0
        val cancelClock = MonotonicClock {
            cancelCalls++
            if (cancelCalls == 10) token.cancel()
            0L
        }
        val cancelled = ExactEvaluator.evaluate(ast, ExecutionContext(cancellation = token, clock = cancelClock))
        assertEquals(MathResult.Failure(MathError.Cancelled), cancelled)
        assertTrue(cancelCalls >= 10, "La cancellazione deve intervenire durante la valutazione (chiamate=$cancelCalls)")

        var timeoutCalls = 0
        val timeoutClock = MonotonicClock {
            timeoutCalls++
            if (timeoutCalls <= 10) 0L else 50_000_000L
        }
        val timedOut = ExactEvaluator.evaluate(
            ast,
            ExecutionContext(budget = ComputationBudget(timeoutMillis = 10), clock = timeoutClock),
        )
        assertEquals(MathResult.Failure(MathError.TimeoutExceeded(10)), timedOut)
        assertTrue(timeoutCalls >= 11, "Il timeout deve intervenire durante la valutazione (chiamate=$timeoutCalls)")
    }
}
