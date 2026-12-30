package io.github.otrynosys.calcolatrice.expression

import io.github.otrynosys.calcolatrice.kernel.BudgetResource
import io.github.otrynosys.calcolatrice.kernel.CancellationToken
import io.github.otrynosys.calcolatrice.kernel.ComputationBudget
import io.github.otrynosys.calcolatrice.kernel.ExecutionContext
import io.github.otrynosys.calcolatrice.kernel.MathError
import io.github.otrynosys.calcolatrice.kernel.MathResult
import io.github.otrynosys.calcolatrice.kernel.MonotonicClock
import io.github.otrynosys.calcolatrice.kernel.SyntaxErrorCode
import io.github.otrynosys.calcolatrice.number.ExactNumber
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.Random
import java.util.concurrent.atomic.AtomicReference

class ParserEdgeAndLimitsTest {

    @Test
    fun `altezza AST esattamente al limite riesce e limite piu uno fallisce`() {
        val budget = ComputationBudget(maxParserRecursionDepth = 20, maxAstHeight = 20)
        // 20 addendi in catena sinistra → altezza = 20 (19 Add + foglia 1).
        val okInput = (1..20).joinToString("+") { "1" }
        val okRes = ExpressionParser.parse(okInput, budget)
        assertTrue(okRes is MathResult.Success, "Atteso successo ad altezza 20, ottenuto $okRes")
        assertEquals(20, (okRes as MathResult.Success).value.height)

        // 21 addendi → altezza prospettica 21 > 20.
        val failInput = (1..21).joinToString("+") { "1" }
        val failRes = ExpressionParser.parse(failInput, budget)
        assertTrue(failRes is MathResult.Failure)
        assertTrue((failRes as MathResult.Failure).error is MathError.AstHeightExceeded)
    }

    @Test
    fun `limiti di caratteri, token e nodi AST`() {
        val charBudget = ComputationBudget(maxInputChars = 5)
        assertEquals(
            MathResult.Failure(MathError.BudgetExceeded(BudgetResource.INPUT_CHARS, 5L, 5)),
            ExpressionParser.parse("1+2+3+4", charBudget),
        )

        val tokenBudget = ComputationBudget(maxTokens = 3)
        val tokRes = ExpressionParser.parse("1+2+3", tokenBudget)
        assertEquals(
            MathResult.Failure(MathError.BudgetExceeded(BudgetResource.TOKENS, 3L, 3)),
            tokRes,
        )

        val nodeBudget = ComputationBudget(maxAstNodes = 3)
        val nodeRes = ExpressionParser.parse("1+2+3", nodeBudget)
        assertEquals(
            MathResult.Failure(MathError.BudgetExceeded(BudgetResource.AST_NODES, 3L, 4)),
            nodeRes,
        )
    }

    @Test
    fun `cancellazione e timeout interrompono il parsing a lavoro gia iniziato`() {
        val expr = (1..40).joinToString("+") { "$it" }

        // Cancellazione attivata dopo 5 checkpoint già superati.
        val token = CancellationToken()
        var cancelClockCalls = 0
        val cancelClock = MonotonicClock {
            cancelClockCalls++
            // Chiamata 1 = costruttore ExecutionContext; chiamate 2..6 = primi 5 checkpoint.
            if (cancelClockCalls == 6) token.cancel()
            0L
        }
        val cancelCtx = ExecutionContext(cancellation = token, clock = cancelClock)
        val cancelled = ExpressionParser.parse(expr, cancelCtx)
        assertEquals(MathResult.Failure(MathError.Cancelled), cancelled)
        assertTrue(cancelClockCalls >= 6, "La cancellazione deve intervenire dopo più checkpoint (chiamate=$cancelClockCalls)")
        assertTrue(cancelCtx.tokensRegistered > 0, "Il lexer deve aver già registrato token prima della cancellazione")

        // Timeout raggiunto solo dopo 5 checkpoint sotto soglia.
        var timeoutClockCalls = 0
        val timeoutClock = MonotonicClock {
            timeoutClockCalls++
            if (timeoutClockCalls <= 6) 0L else 50_000_000L // 50 ms > 10 ms solo dal 6° checkpoint
        }
        val budget = ComputationBudget(timeoutMillis = 10)
        val timeoutCtx = ExecutionContext(budget = budget, clock = timeoutClock)
        val timedOut = ExpressionParser.parse(expr, timeoutCtx)
        assertEquals(MathResult.Failure(MathError.TimeoutExceeded(10)), timedOut)
        assertTrue(timeoutClockCalls >= 7, "Il timeout deve scattare dopo più checkpoint (chiamate=$timeoutClockCalls)")
        assertTrue(timeoutCtx.tokensRegistered > 0, "Il lexer deve aver già registrato token prima del timeout")
    }

    @Test
    @Suppress("UNCHECKED_CAST")
    fun `FunctionCall arguments e realmente non modificabile e isolata dalla lista di ingresso`() {
        val parsed = ExpressionParser.parse("sin(x)") as MathResult.Success
        val call = parsed.value as SyntaxNode.FunctionCall
        val originalHash = call.hashCode()
        val originalString = call.toString()

        val asMutable = call.arguments as MutableList<SyntaxNode>
        assertThrows(UnsupportedOperationException::class.java) {
            asMutable[0] = SyntaxNode.NumberLiteral(ExactNumber.ONE)
        }
        assertThrows(UnsupportedOperationException::class.java) {
            asMutable.add(SyntaxNode.NumberLiteral(ExactNumber.ONE))
        }

        assertEquals(1, call.arguments.size)
        assertEquals("Id x", call.arguments[0].toString())
        assertEquals("Id x", call.childAt(0).toString())
        assertEquals(2, call.height)
        assertEquals(2, call.size)
        assertEquals(originalHash, call.hashCode())
        assertEquals(originalString, call.toString())

        // Anche la mutazione della lista sorgente passata al costruttore non altera il nodo.
        val source = mutableListOf<SyntaxNode>(SyntaxNode.Identifier("x", NameKind.UNKNOWN))
        val directCall = SyntaxNode.FunctionCall("sin", source)
        source[0] = SyntaxNode.NumberLiteral(ExactNumber.ONE)
        source.add(SyntaxNode.PiConstant)
        assertEquals(1, directCall.arguments.size)
        assertEquals("Id x", directCall.arguments[0].toString())
    }

    @Test
    fun `annidamento massimo del budget predefinito regge uno stack da 256 KB`() {
        val budget = ComputationBudget()
        // 199 parentesi annidate attorno a 1: 1 chiamata top-level + 199 ricorsioni = 200 (limite).
        val nested = "(".repeat(budget.maxParserRecursionDepth - 1) + "1" + ")".repeat(budget.maxParserRecursionDepth - 1)
        val resultRef = AtomicReference<MathResult<SyntaxNode>>()
        val failureRef = AtomicReference<Throwable>()

        val thread = Thread(
            null,
            {
                try {
                    resultRef.set(ExpressionParser.parse(nested, budget))
                } catch (t: Throwable) {
                    failureRef.set(t)
                }
            },
            "parser-stack-256k",
            256L * 1024L,
        )
        thread.start()
        thread.join()

        assertNull(failureRef.get(), "Errore inatteso su stack 256KB: ${failureRef.get()}")
        assertEquals(
            MathResult.Success(SyntaxNode.NumberLiteral(ExactNumber.ONE)),
            resultRef.get(),
        )
    }

    @Test
    fun `albero profondo 100000 nodi supporta equals, hashCode, format e toString iterativi`() {
        val depth = 100_000
        var a: SyntaxNode = SyntaxNode.NumberLiteral(ExactNumber.ONE)
        var b: SyntaxNode = SyntaxNode.NumberLiteral(ExactNumber.ONE)
        var c: SyntaxNode = SyntaxNode.NumberLiteral(ExactNumber.of(2))
        repeat(depth - 1) {
            a = SyntaxNode.Unary(UnaryOp.NEG, a)
            b = SyntaxNode.Unary(UnaryOp.NEG, b)
            c = SyntaxNode.Unary(UnaryOp.NEG, c)
        }

        assertEquals(depth, a.height)
        assertEquals(depth, a.size)
        assertEquals(a, b)
        assertEquals(a.hashCode(), b.hashCode())
        assertNotEquals(a, c)

        // format con cap restituisce null invece di allocare senza limiti.
        assertNull(a.format(maxChars = 1_000))

        // toString tronca senza StackOverflowError.
        val str = a.toString()
        assertTrue(str.endsWith("…"))
        assertEquals(SyntaxNode.DEFAULT_MAX_FORMAT_CHARS + 1, str.length)
    }

    @Test
    fun `posizioni degli errori sintattici e dettagli`() {
        val r1 = ExpressionParser.parse("2^-3x") as MathResult.Failure
        assertEquals(
            MathError.SyntaxError(SyntaxErrorCode.ParenthesesRequiredInExponent, position = 4, detail = "x"),
            r1.error,
        )

        val r2 = ExpressionParser.parse("|x|") as MathResult.Failure
        assertEquals(
            MathError.SyntaxError(SyntaxErrorCode.UnsupportedDelimiter, position = 0, detail = "|"),
            r2.error,
        )

        val r3 = ExpressionParser.parse("2e") as MathResult.Failure
        assertEquals(
            MathError.SyntaxError(SyntaxErrorCode.MalformedScientificLiteral, position = 1, detail = "e"),
            r3.error,
        )

        val r4 = ExpressionParser.parse("   ") as MathResult.Failure
        assertEquals(
            MathError.SyntaxError(SyntaxErrorCode.EmptyExpression, position = 0),
            r4.error,
        )

        val r5 = ExpressionParser.parse("(1+2") as MathResult.Failure
        assertEquals(
            MathError.SyntaxError(SyntaxErrorCode.MissingClosingParenthesis, position = 0),
            r5.error,
        )
    }

    @Test
    fun `casi lessicali e registro nomi MVP`() {
        // 2ex → 2 * ex (D15: run identificatore > 1)
        val r1 = ExpressionParser.parse("2ex") as MathResult.Success
        assertEquals("Mul(Num 2, Id ex)", r1.value.toString())

        // Ans e M sono SESSION_NAME
        val r2 = ExpressionParser.parse("Ans + M") as MathResult.Success
        val add = r2.value as SyntaxNode.Binary
        assertEquals(NameKind.SESSION_NAME, (add.left as SyntaxNode.Identifier).kind)
        assertEquals(NameKind.SESSION_NAME, (add.right as SyntaxNode.Identifier).kind)

        // Funzioni non nell'insieme di potenza abbreviata (es. sqrt^2 x) sono rifiutate
        val r3 = ExpressionParser.parse("sqrt^2 x") as MathResult.Failure
        assertEquals(
            SyntaxErrorCode.UnsupportedFunctionPowerShorthand,
            (r3.error as MathError.SyntaxError).code,
        )

        // Funzioni iperboliche supportate (Operazione 100%): sinh(x) è una FunctionCall
        val r4 = ExpressionParser.parse("sinh(x)") as MathResult.Success
        assertEquals("Call(sinh,[Id x])", r4.value.toString())
        // Identificatore sconosciuto davanti a parentesi: moltiplicazione implicita
        val r4Unknown = ExpressionParser.parse("foo(x)") as MathResult.Success
        assertEquals("Mul(Id foo, Id x)", r4Unknown.value.toString())

        // Simbolo matematico × (U+00D7): stessa precedenza di *, nessuna ambiguità con x/xy
        assertEquals("Mul(Div(Num 1, Num 2), Id x)", (ExpressionParser.parse("1/2×x") as MathResult.Success).value.toString())
        assertEquals("Div(Num 1, Mul(Num 2, Id x))", (ExpressionParser.parse("1/2x") as MathResult.Success).value.toString())
        assertEquals("Mul(Call(sin,[Num 2]), Id x)", (ExpressionParser.parse("sin 2×x") as MathResult.Success).value.toString())
        assertEquals("Mul(Call(sin,[Id x]), Call(cos,[Id x]))", (ExpressionParser.parse("sin x × cos x") as MathResult.Success).value.toString())
        assertEquals("Mul(Id x, Id y)", (ExpressionParser.parse("x×y") as MathResult.Success).value.toString())
        assertEquals("Id xy", (ExpressionParser.parse("xy") as MathResult.Success).value.toString())

        // Caratteri Unicode matematici copiati/incollati: ÷, −, √, NBSP
        assertEquals("Div(Num 6, Num 3)", (ExpressionParser.parse("6÷3") as MathResult.Success).value.toString())
        assertEquals("Sub(Num 5, Num 3)", (ExpressionParser.parse("5−3") as MathResult.Success).value.toString())
        assertEquals("Call(sqrt,[Num 9])", (ExpressionParser.parse("√(9)") as MathResult.Success).value.toString())
        assertEquals("Call(sqrt,[Num 9])", (ExpressionParser.parse("√9") as MathResult.Success).value.toString())
        assertEquals("Mul(Num 2, Call(sqrt,[Num 3]))", (ExpressionParser.parse("2√(3)") as MathResult.Success).value.toString())
        assertEquals("Call(sin,[Div(Pi, Num 6)])", (ExpressionParser.parse("sin(π÷6)") as MathResult.Success).value.toString())
        assertEquals("Add(Call(ln,[Id e]), Call(log,[Num 10]))", (ExpressionParser.parse("ln(e)\u00A0+\u00A0log(10)") as MathResult.Success).value.toString())
    }

    @Test
    fun `fuzz a seme fisso non lancia eccezioni e mantiene coerenza`() {
        val rng = Random(20260004L)
        val alphabet = arrayOf(
            "0", "1", "2", "9", ".", "e", "E", "x", "y", "π", "Ans", "M",
            "sin", "cos", "tan", "asin", "ln", "exp", "abs", "mod",
            "+", "-", "*", "/", "^", "!", "(", ")", ",", " ", "|", "@",
        )
        val budget = ComputationBudget(maxInputChars = 120, maxTokens = 120, maxParserRecursionDepth = 40, maxAstHeight = 40)

        var successes = 0
        var failures = 0
        repeat(20_000) {
            val parts = rng.nextInt(18)
            val sb = StringBuilder()
            repeat(parts) {
                sb.append(alphabet[rng.nextInt(alphabet.size)])
            }
            val expr = sb.toString()
            when (val res = ExpressionParser.parse(expr, budget)) {
                is MathResult.Success -> {
                    successes++
                    val node = res.value
                    assertTrue(node.height <= budget.maxAstHeight)
                    assertTrue(node.size <= budget.maxAstNodes)
                    assertEquals(node, node)
                    node.toString()
                    val reparsed = ExpressionParser.parse(expr, budget) as MathResult.Success
                    assertEquals(node, reparsed.value)
                    assertEquals(node.hashCode(), reparsed.value.hashCode())
                }
                is MathResult.Failure -> failures++
            }
        }
        assertTrue(successes > 0 && failures > 0, "Fuzz deve esercitare sia successi ($successes) sia fallimenti ($failures)")
    }
}
