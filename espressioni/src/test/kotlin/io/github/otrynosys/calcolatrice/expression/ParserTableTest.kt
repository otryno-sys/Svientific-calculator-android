package io.github.otrynosys.calcolatrice.expression

import io.github.otrynosys.calcolatrice.kernel.MathError
import io.github.otrynosys.calcolatrice.kernel.MathResult
import io.github.otrynosys.calcolatrice.kernel.SyntaxErrorCode
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import java.util.stream.Stream

/**
 * Verifica tutte le righe 1–82 della tabella del parser (specifica v2.5 §5.6).
 *
 * Le righe dipendenti da questioni aperte (Q1, Q3) o dalla valutazione (non autorizzata
 * nell'Incarico 004) sono eseguite come casi esplicitamente saltati con il relativo motivo.
 */
class ParserTableTest {

    sealed class Expect {
        data class Ast(val expected: String) : Expect()
        data class Syntax(val code: SyntaxErrorCode, val detail: String? = null) : Expect()
        data object AstHeight : Expect()
        data object ExponentLimit : Expect()
        data class EvalValue(val expected: String) : Expect()
        data class EvalError(val expected: MathError) : Expect()
        data class Skip(val reason: String) : Expect()
    }

    data class Row(
        val id: String,
        val input: String,
        val expect: Expect,
    ) {
        override fun toString(): String = "Riga $id: `$input`"
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("tableRows")
    fun `verifica riga tabella v2_5`(row: Row) {
        when (val exp = row.expect) {
            is Expect.Skip -> Assumptions.abort<Unit>(exp.reason)

            is Expect.Ast -> {
                val res = ExpressionParser.parse(row.input)
                assertTrue(res is MathResult.Success, "Atteso AST `${exp.expected}`, ottenuto $res")
                val node = (res as MathResult.Success).value
                assertEquals(exp.expected, node.toString())
            }

            is Expect.Syntax -> {
                val res = ExpressionParser.parse(row.input)
                assertTrue(res is MathResult.Failure, "Atteso errore ${exp.code}, ottenuto $res")
                val err = (res as MathResult.Failure).error
                assertTrue(err is MathError.SyntaxError, "Atteso SyntaxError(${exp.code}), ottenuto $err")
                val se = err as MathError.SyntaxError
                assertEquals(exp.code, se.code)
                if (exp.detail != null) {
                    assertEquals(exp.detail, se.detail)
                }
            }

            Expect.AstHeight -> {
                val res = ExpressionParser.parse(row.input)
                assertTrue(res is MathResult.Failure, "Atteso AstHeightExceeded, ottenuto $res")
                val err = (res as MathResult.Failure).error
                assertTrue(err is MathError.AstHeightExceeded, "Atteso AstHeightExceeded, ottenuto $err")
            }

            Expect.ExponentLimit -> {
                val res = ExpressionParser.parse(row.input)
                assertTrue(res is MathResult.Failure, "Atteso ExponentLimitExceeded, ottenuto $res")
                val err = (res as MathResult.Failure).error
                assertTrue(err is MathError.ExponentLimitExceeded, "Atteso ExponentLimitExceeded, ottenuto $err")
            }

            is Expect.EvalValue -> {
                val res = ExactEvaluator.evaluate(row.input)
                assertTrue(res is MathResult.Success, "Atteso valore `${exp.expected}`, ottenuto $res")
                assertEquals(exp.expected, (res as MathResult.Success).value.toString())
            }

            is Expect.EvalError -> {
                val res = ExactEvaluator.evaluate(row.input)
                assertEquals(MathResult.Failure(exp.expected), res)
            }
        }
    }

    companion object {
        @JvmStatic
        fun tableRows(): Stream<Row> = Stream.of(
            Row("1", "1/2x", Expect.Ast("Div(Num 1, Mul(Num 2, Id x))")),
            Row("2", "1/2*x", Expect.Ast("Mul(Div(Num 1, Num 2), Id x)")),
            Row("3", "-1/2x", Expect.Ast("Div(Neg(Num 1), Mul(Num 2, Id x))")),
            Row("4", "a/-2x", Expect.Ast("Div(Id a, Neg(Mul(Num 2, Id x)))")),
            Row("5", "-2^2", Expect.Ast("Neg(Pow(Num 2, Num 2))")),
            Row("6", "(-2)^2", Expect.Ast("Pow(Neg(Num 2), Num 2)")),
            Row("7", "-2x", Expect.Ast("Neg(Mul(Num 2, Id x))")),
            Row("8", "2^3x", Expect.Ast("Mul(Pow(Num 2, Num 3), Id x)")),
            Row("9", "2^3^2", Expect.Ast("Pow(Num 2, Pow(Num 3, Num 2))")),
            Row("10", "2^-3", Expect.Ast("Pow(Num 2, Neg(Num 3))")),
            Row("11", "(2^-3)*x", Expect.Ast("Mul(Pow(Num 2, Neg(Num 3)), Id x)")),
            Row("12", "2^(-3x)", Expect.Ast("Pow(Num 2, Neg(Mul(Num 3, Id x)))")),
            Row("13", "2^-3x", Expect.Syntax(SyntaxErrorCode.ParenthesesRequiredInExponent)),
            Row("14", "2^-3^2", Expect.Syntax(SyntaxErrorCode.ParenthesesRequiredInExponent)),
            Row("15", "2^--3", Expect.Syntax(SyntaxErrorCode.ParenthesesRequiredInExponent)),
            Row("16", "2^-sin(x)", Expect.Skip("Questione aperta Q1: ammissibilità di 2^-sin(x) non ancora decisa")),
            Row("17", "2^sin 2x", Expect.Syntax(SyntaxErrorCode.ParenthesesRequiredInExponent)),
            Row("18", "2^sin^2(x)", Expect.Syntax(SyntaxErrorCode.ParenthesesRequiredInExponent)),
            Row("19", "2^sin(x)", Expect.Ast("Pow(Num 2, Call(sin,[Id x]))")),
            Row("20", "2^sin(x)cos(x)", Expect.Ast("Mul(Pow(Num 2, Call(sin,[Id x])), Call(cos,[Id x]))")),
            Row("21", "2^(sin(2*x))", Expect.Ast("Pow(Num 2, Call(sin,[Mul(Num 2, Id x)]))")),
            Row("22", "2^3!", Expect.Ast("Pow(Num 2, Fact(Num 3))")),
            Row("23", "e^-x", Expect.Ast("Pow(Id e, Neg(Id x))")),
            Row("24", "e^-2x", Expect.Syntax(SyntaxErrorCode.ParenthesesRequiredInExponent)),
            Row("25", "sin 2x", Expect.Ast("Call(sin,[Mul(Num 2, Id x)])")),
            Row("26", "sin 2*x", Expect.Ast("Mul(Call(sin,[Num 2]), Id x)")),
            Row("27", "sin x/2", Expect.Ast("Div(Call(sin,[Id x]), Num 2)")),
            Row("28", "sin 2x^2", Expect.Ast("Call(sin,[Mul(Num 2, Pow(Id x, Num 2))])")),
            Row("29", "sin x cos x", Expect.Ast("Mul(Call(sin,[Id x]), Call(cos,[Id x]))")),
            Row("30", "sin x * cos x", Expect.Ast("Mul(Call(sin,[Id x]), Call(cos,[Id x]))")),
            Row("31", "sin(x)cos(x)", Expect.Ast("Mul(Call(sin,[Id x]), Call(cos,[Id x]))")),
            Row("32", "sin 2x cos 3x", Expect.Ast("Mul(Call(sin,[Mul(Num 2, Id x)]), Call(cos,[Mul(Num 3, Id x)]))")),
            Row("33", "sin x + cos x", Expect.Ast("Add(Call(sin,[Id x]), Call(cos,[Id x]))")),
            Row("34", "sin cos x", Expect.Ast("Call(sin,[Call(cos,[Id x])])")),
            Row("35", "sin x y", Expect.Ast("Call(sin,[Mul(Id x, Id y)])")),
            Row("36", "tan sin x cos x", Expect.Ast("Mul(Call(tan,[Call(sin,[Id x])]), Call(cos,[Id x]))")),
            Row("37", "sin(x cos x)", Expect.Ast("Call(sin,[Mul(Id x, Call(cos,[Id x]))])")),
            Row("38", "2 sin x cos x", Expect.Ast("Mul(Mul(Num 2, Call(sin,[Id x])), Call(cos,[Id x]))")),
            Row("39", "sin -x cos x", Expect.Ast("Mul(Call(sin,[Neg(Id x)]), Call(cos,[Id x]))")),
            Row("40", "sin x 2", Expect.Syntax(SyntaxErrorCode.NumberAfterOperand)),
            Row("41", "sin(x+1)^2", Expect.Ast("Pow(Call(sin,[Add(Id x, Num 1)]), Num 2)")),
            Row("42", "-sin 2x", Expect.Ast("Neg(Call(sin,[Mul(Num 2, Id x)]))")),
            Row("43", "sin^2 2x", Expect.Ast("Pow(Call(sin,[Mul(Num 2, Id x)]), Num 2)")),
            Row("44", "sin^2 2*x", Expect.Ast("Mul(Pow(Call(sin,[Num 2]), Num 2), Id x)")),
            Row("45", "sin^2(x)", Expect.Ast("Pow(Call(sin,[Id x]), Num 2)")),
            Row("46", "sin^2 x cos x", Expect.Ast("Mul(Pow(Call(sin,[Id x]), Num 2), Call(cos,[Id x]))")),
            Row("47", "sin^1(x)", Expect.Ast("Pow(Call(sin,[Id x]), Num 1)")),
            Row("48", "sin^0(x)", Expect.Syntax(SyntaxErrorCode.UnsupportedFunctionPowerShorthand)),
            Row("49", "sin^-1(x)", Expect.Syntax(SyntaxErrorCode.AmbiguousInverseTrigNotation)),
            Row("50", "sin^(-1)(x)", Expect.Syntax(SyntaxErrorCode.AmbiguousInverseTrigNotation)),
            Row("51", "sin^(1/2)(x)", Expect.Syntax(SyntaxErrorCode.UnsupportedFunctionPowerShorthand)),
            Row("52", "asin(x)", Expect.Ast("Call(asin,[Id x])")),
            Row("53", "(sin(x))^-1", Expect.Ast("Pow(Call(sin,[Id x]), Neg(Num 1))")),
            Row("54", "abs(x)", Expect.Ast("Call(abs,[Id x])")),
            Row("55", "|x|", Expect.Syntax(SyntaxErrorCode.UnsupportedDelimiter, detail = "|")),
            Row("56", "xy", Expect.Ast("Id xy")),
            Row("56-eval", "xy", Expect.EvalError(MathError.UnknownSymbol("xy"))),
            Row("57", "x y", Expect.Ast("Mul(Id x, Id y)")),
            Row("58", "x 2", Expect.Syntax(SyntaxErrorCode.NumberAfterOperand)),
            Row("59", "2^3 4", Expect.Syntax(SyntaxErrorCode.NumberAfterOperand)),
            Row("60", "(2)3", Expect.Syntax(SyntaxErrorCode.NumberAfterOperand)),
            Row("61", "2 3", Expect.Syntax(SyntaxErrorCode.NumberAfterOperand)),
            Row("62", "2(3)", Expect.Ast("Mul(Num 2, Num 3)")),
            Row("63", "x(2)", Expect.Ast("Mul(Id x, Num 2)")),
            Row("64", "πx", Expect.Ast("Mul(Pi, Id x)")),
            Row("65", "xπ", Expect.Ast("Mul(Id x, Pi)")),
            Row("66", "2π", Expect.Ast("Mul(Num 2, Pi)")),
            Row("67", "π2", Expect.Syntax(SyntaxErrorCode.NumberAfterOperand)),
            Row("68", "sinπ", Expect.Ast("Call(sin,[Pi])")),
            Row("69", "2e-3", Expect.Ast("Num(1/500)")),
            Row("70", "2E-3", Expect.Ast("Num(1/500)")),
            Row("71a", "2e3", Expect.Ast("Num 2000")),
            Row("71b", "2e+3", Expect.Ast("Num 2000")),
            Row("72", "2e", Expect.Syntax(SyntaxErrorCode.MalformedScientificLiteral)),
            Row("73", "2E", Expect.Syntax(SyntaxErrorCode.MalformedScientificLiteral)),
            Row("74", "2e-x", Expect.Syntax(SyntaxErrorCode.MalformedScientificLiteral)),
            Row("75", "2 e", Expect.Ast("Mul(Num 2, Id e)")),
            Row("76", "2exp(x)", Expect.Ast("Mul(Num 2, Call(exp,[Id x]))")),
            Row("77", "7 mod 3", Expect.Ast("Mod(Num 7, Num 3)")),
            Row("77-eval", "7 mod 3", Expect.EvalValue("1")),
            Row("78", "-7 mod 3", Expect.Ast("Mod(Neg(Num 7), Num 3)")),
            Row("78-eval", "-7 mod 3", Expect.EvalValue("2")),
            Row("79", "7 mod 0", Expect.Ast("Mod(Num 7, Num 0)")),
            Row("79-eval", "7 mod 0", Expect.EvalError(MathError.DivisionByZero())),
            Row("80a", "(".repeat(250) + "1" + ")".repeat(250), Expect.AstHeight),
            Row("80b", (1..250).joinToString("+") { "1" }, Expect.AstHeight),
            Row("81", "1E+1000000000", Expect.ExponentLimit),
            Row("82a", "x2", Expect.Skip("Questione aperta Q3: cifre interne agli identificatori non ancora decisa")),
            Row("82b", "7mod3", Expect.Skip("Questione aperta Q3: `7mod3` e cifre interne agli identificatori non ancora decisa")),
        )
    }
}
