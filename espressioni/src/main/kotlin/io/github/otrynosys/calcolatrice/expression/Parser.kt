package io.github.otrynosys.calcolatrice.expression

import io.github.otrynosys.calcolatrice.kernel.ComputationBudget
import io.github.otrynosys.calcolatrice.kernel.ExecutionContext
import io.github.otrynosys.calcolatrice.kernel.MathError
import io.github.otrynosys.calcolatrice.kernel.MathResult
import io.github.otrynosys.calcolatrice.kernel.SyntaxErrorCode
import io.github.otrynosys.calcolatrice.number.ExactNumber

/** Punto di ingresso pubblico per il parsing delle espressioni (v2.5 §5). */
object ExpressionParser {
    fun parse(input: String, context: ExecutionContext): MathResult<SyntaxNode> = try {
        val tokens = Lexer(input, context).tokenize()
        val node = PrattParser(tokens, context).parse()
        MathResult.Success(node)
    } catch (abort: ParseAbort) {
        MathResult.Failure(abort.error)
    }

    fun parse(input: String, budget: ComputationBudget = ComputationBudget()): MathResult<SyntaxNode> =
        parse(input, ExecutionContext(budget))
}

/**
 * Pratt parser conforme a v2.5 §5.2–5.5 e §6.1.
 *
 * Rispetta i binding power, la regola di argomento nudo (`bareArg`), `parseExponent`,
 * le potenze abbreviate di funzione, il limite di ricorsione e i limiti su altezza e nodi AST.
 */
internal class PrattParser(
    private val tokens: ArrayList<Token>,
    private val context: ExecutionContext,
) {
    private val budget = context.budget
    private var pos: Int = 0
    private var bareArg: Boolean = false
    private var depth: Int = 0

    fun parse(): SyntaxNode {
        if (peek().type == TokenType.END) {
            throw ParseAbort(MathError.SyntaxError(SyntaxErrorCode.EmptyExpression, 0))
        }
        val root = parseExpr(0)
        val trailing = peek()
        if (trailing.type != TokenType.END) {
            throw ParseAbort(
                MathError.SyntaxError(
                    code = SyntaxErrorCode.UnexpectedToken,
                    position = trailing.position,
                    detail = trailing.text,
                ),
            )
        }
        return root
    }

    private fun parseExpr(minBp: Int): SyntaxNode {
        enterRecursion(peek().position)
        try {
            return parseLedLoop(parseNud(), minBp)
        } finally {
            depth--
        }
    }

    private fun parseLedLoop(initialLeft: SyntaxNode, minBp: Int): SyntaxNode {
        var left = initialLeft

        while (true) {
                val tok = peek()
                when (tok.type) {
                    TokenType.NUMBER -> {
                        // D16: un numero non può mai essere operando destro di una giustapposizione.
                        throw ParseAbort(
                            MathError.SyntaxError(
                                code = SyntaxErrorCode.NumberAfterOperand,
                                position = tok.position,
                                detail = tok.text,
                            ),
                        )
                    }

                    TokenType.PLUS -> {
                        if (BP_ADD <= minBp) break
                        advance()
                        val right = parseExpr(BP_ADD + 1)
                        left = makeBinary(BinaryOp.ADD, left, right, tok.position)
                    }

                    TokenType.MINUS -> {
                        if (BP_ADD <= minBp) break
                        advance()
                        val right = parseExpr(BP_ADD + 1)
                        left = makeBinary(BinaryOp.SUB, left, right, tok.position)
                    }

                    TokenType.STAR -> {
                        if (BP_MUL <= minBp) break
                        advance()
                        val right = parseExpr(BP_MUL + 1)
                        left = makeBinary(BinaryOp.MUL, left, right, tok.position)
                    }

                    TokenType.SLASH -> {
                        if (BP_MUL <= minBp) break
                        advance()
                        val right = parseExpr(BP_MUL + 1)
                        left = makeBinary(BinaryOp.DIV, left, right, tok.position)
                    }

                    TokenType.CARET -> {
                        if (BP_POW <= minBp) break
                        advance()
                        val exponent = parseExponent()
                        left = makeBinary(BinaryOp.POW, left, exponent, tok.position)
                    }

                    TokenType.BANG -> {
                        if (BP_POSTFIX <= minBp) break
                        advance()
                        left = makeFactorial(left, tok.position)
                    }

                    TokenType.IDENT -> {
                        when (tok.nameKind) {
                            NameKind.KEYWORD -> {
                                // `mod` ha stessa precedenza di `*` e `/` (v2.5 §5.2).
                                if (BP_MUL <= minBp) break
                                advance()
                                val right = parseExpr(BP_MUL + 1)
                                left = makeBinary(BinaryOp.MOD, left, right, tok.position)
                            }

                            NameKind.FUNCTION -> {
                                // D11: in contesto di argomento nudo una seconda funzione arresta l'argomento.
                                if (bareArg) break
                                if (BP_IMPLICIT_MUL <= minBp) break
                                val right = parseExpr(BP_IMPLICIT_MUL + 1)
                                left = makeBinary(BinaryOp.MUL, left, right, tok.position)
                            }

                            else -> {
                                if (BP_IMPLICIT_MUL <= minBp) break
                                val right = parseExpr(BP_IMPLICIT_MUL + 1)
                                left = makeBinary(BinaryOp.MUL, left, right, tok.position)
                            }
                        }
                    }

                    TokenType.PI, TokenType.LPAREN -> {
                        if (BP_IMPLICIT_MUL <= minBp) break
                        val right = parseExpr(BP_IMPLICIT_MUL + 1)
                        left = makeBinary(BinaryOp.MUL, left, right, tok.position)
                    }

                    else -> break
                }
            }

            return left
    }

    private fun parseNud(): SyntaxNode {
        val tok = peek()
        return when (tok.type) {
            TokenType.NUMBER -> {
                advance()
                makeNumber(tok.numberValue!!, tok.position)
            }

            TokenType.PI -> {
                advance()
                makePi(tok.position)
            }

            TokenType.IDENT -> when (tok.nameKind) {
                NameKind.FUNCTION -> parseFunction()
                NameKind.KEYWORD -> throw ParseAbort(
                    MathError.SyntaxError(SyntaxErrorCode.UnexpectedToken, tok.position, tok.text),
                )
                else -> {
                    advance()
                    makeIdentifier(tok.text, tok.nameKind ?: NameKind.UNKNOWN, tok.position)
                }
            }

            TokenType.LPAREN -> parseGroup()

            TokenType.MINUS -> {
                advance()
                val operand = parseExpr(BP_UNARY)
                makeUnary(UnaryOp.NEG, operand, tok.position)
            }

            TokenType.PLUS -> {
                advance()
                val operand = parseExpr(BP_UNARY)
                makeUnary(UnaryOp.POS, operand, tok.position)
            }

            TokenType.END -> throw ParseAbort(
                MathError.SyntaxError(SyntaxErrorCode.UnexpectedEndOfInput, tok.position),
            )

            else -> throw ParseAbort(
                MathError.SyntaxError(SyntaxErrorCode.UnexpectedToken, tok.position, tok.text),
            )
        }
    }

    private fun parseGroup(): SyntaxNode {
        val openPositions = ArrayDeque<Int>()
        val savedBareArg = bareArg
        val savedDepth = depth
        bareArg = false
        try {
            // Consuma iterativamente eventuali '(' consecutive evitando ~3 frame di stack per livello,
            // preservando esattamente il conteggio `depth` e le posizioni d'errore originali.
            while (peek().type == TokenType.LPAREN) {
                val openTok = advance()
                if (openPositions.isNotEmpty()) {
                    depth++
                    if (depth > context.budget.maxParserRecursionDepth) {
                        throw ParseAbort(
                            MathError.AstHeightExceeded(context.budget.maxParserRecursionDepth, openTok.position),
                        )
                    }
                }
                openPositions.addLast(openTok.position)
            }

            var expr = parseExpr(0)

            while (openPositions.isNotEmpty()) {
                val openPos = openPositions.removeLast()
                val closing = peek()
                if (closing.type == TokenType.RPAREN) {
                    advance()
                    if (openPositions.isNotEmpty()) {
                        depth--
                        expr = parseLedLoop(expr, 0)
                    }
                } else if (closing.type == TokenType.END) {
                    throw ParseAbort(
                        MathError.SyntaxError(SyntaxErrorCode.MissingClosingParenthesis, openPos),
                    )
                } else {
                    throw ParseAbort(
                        MathError.SyntaxError(SyntaxErrorCode.UnexpectedToken, closing.position, closing.text),
                    )
                }
            }
            return expr
        } finally {
            depth = savedDepth
            bareArg = savedBareArg
        }
    }

    private fun parseFunction(): SyntaxNode {
        val fnTok = advance() // IDENT(FUNCTION)
        var shorthandPower: SyntaxNode.NumberLiteral? = null

        if (peek().type == TokenType.CARET) {
            val caretTok = advance()
            if (!NameRegistry.supportsPowerShorthand(fnTok.text)) {
                throw ParseAbort(
                    MathError.SyntaxError(
                        code = SyntaxErrorCode.UnsupportedFunctionPowerShorthand,
                        position = caretTok.position,
                        detail = fnTok.text,
                    ),
                )
            }
            shorthandPower = parseFunctionShorthandExponent()
        }

        val call = if (peek().type == TokenType.LPAREN) {
            parseParenthesizedCallArgs(fnTok)
        } else {
            val savedBareArg = bareArg
            bareArg = true
            val arg = try {
                parseExpr(BP_UNARY)
            } finally {
                bareArg = savedBareArg
            }
            makeFunctionCall(fnTok.text, listOf(arg), fnTok.position)
        }

        return if (shorthandPower != null) {
            makeBinary(BinaryOp.POW, call, shorthandPower, fnTok.position)
        } else {
            call
        }
    }

    private fun parseFunctionShorthandExponent(): SyntaxNode.NumberLiteral {
        val tok = peek()
        return when (tok.type) {
            TokenType.MINUS -> {
                advance()
                val next = peek()
                if (next.type == TokenType.NUMBER && next.numberValue == ExactNumber.ONE) {
                    throw ParseAbort(
                        MathError.SyntaxError(
                            code = SyntaxErrorCode.AmbiguousInverseTrigNotation,
                            position = tok.position,
                            detail = "-1",
                        ),
                    )
                }
                throw ParseAbort(
                    MathError.SyntaxError(
                        code = SyntaxErrorCode.UnsupportedFunctionPowerShorthand,
                        position = tok.position,
                    ),
                )
            }

            TokenType.LPAREN -> {
                val inner = parseGroup()
                if (inner is SyntaxNode.Unary &&
                    inner.op == UnaryOp.NEG &&
                    inner.operand is SyntaxNode.NumberLiteral &&
                    inner.operand.value == ExactNumber.ONE
                ) {
                    throw ParseAbort(
                        MathError.SyntaxError(
                            code = SyntaxErrorCode.AmbiguousInverseTrigNotation,
                            position = tok.position,
                            detail = "(-1)",
                        ),
                    )
                }
                throw ParseAbort(
                    MathError.SyntaxError(
                        code = SyntaxErrorCode.UnsupportedFunctionPowerShorthand,
                        position = tok.position,
                    ),
                )
            }

            TokenType.NUMBER -> {
                val value = tok.numberValue!!
                if (isPlainDigits(tok.text) && value.isInteger && value.signum > 0) {
                    advance()
                    makeNumber(value, tok.position)
                } else {
                    throw ParseAbort(
                        MathError.SyntaxError(
                            code = SyntaxErrorCode.UnsupportedFunctionPowerShorthand,
                            position = tok.position,
                            detail = tok.text,
                        ),
                    )
                }
            }

            TokenType.END -> throw ParseAbort(
                MathError.SyntaxError(SyntaxErrorCode.UnexpectedEndOfInput, tok.position),
            )

            else -> throw ParseAbort(
                MathError.SyntaxError(
                    code = SyntaxErrorCode.UnsupportedFunctionPowerShorthand,
                    position = tok.position,
                    detail = tok.text,
                ),
            )
        }
    }

    private fun parseParenthesizedCallArgs(fnTok: Token): SyntaxNode.FunctionCall {
        val openTok = advance() // '('
        val savedBareArg = bareArg
        bareArg = false
        try {
            if (peek().type == TokenType.RPAREN) {
                throw ParseAbort(
                    MathError.SyntaxError(
                        code = SyntaxErrorCode.UnexpectedToken,
                        position = peek().position,
                        detail = ")",
                    ),
                )
            }
            val args = ArrayList<SyntaxNode>(2)
            args.add(parseExpr(0))
            while (peek().type == TokenType.COMMA) {
                advance()
                args.add(parseExpr(0))
            }
            val closing = peek()
            if (closing.type == TokenType.RPAREN) {
                advance()
                return makeFunctionCall(fnTok.text, args, fnTok.position)
            }
            if (closing.type == TokenType.END) {
                throw ParseAbort(
                    MathError.SyntaxError(SyntaxErrorCode.MissingClosingParenthesis, openTok.position),
                )
            }
            throw ParseAbort(
                MathError.SyntaxError(SyntaxErrorCode.UnexpectedToken, closing.position, closing.text),
            )
        } finally {
            bareArg = savedBareArg
        }
    }

    /**
     * Regola `parseExponent` conforme a v2.5 §5.4 (D17).
     */
    private fun parseExponent(): SyntaxNode {
        enterRecursion(peek().position)
        try {
            val tok = peek()
            return when {
                tok.type == TokenType.MINUS || tok.type == TokenType.PLUS -> {
                    advance()
                    val op = if (tok.type == TokenType.MINUS) UnaryOp.NEG else UnaryOp.POS
                    val atom = parseSignedExponentAtom()
                    val withPostfix = parsePostfixes(atom)
                    val next = peek()
                    if (isForbiddenAfterSignedExponent(next)) {
                        throw ParseAbort(
                            MathError.SyntaxError(
                                code = SyntaxErrorCode.ParenthesesRequiredInExponent,
                                position = next.position,
                                detail = next.text,
                            ),
                        )
                    }
                    makeUnary(op, withPostfix, tok.position)
                }

                tok.type == TokenType.IDENT && tok.nameKind == NameKind.FUNCTION -> {
                    // Solo `f( ... )` è ammesso dopo `^`; `f^n` e `f x` richiedono parentesi (D17).
                    if (peekAt(1).type != TokenType.LPAREN) {
                        throw ParseAbort(
                            MathError.SyntaxError(
                                code = SyntaxErrorCode.ParenthesesRequiredInExponent,
                                position = tok.position,
                                detail = tok.text,
                            ),
                        )
                    }
                    val fnTok = advance()
                    val call = parseParenthesizedCallArgs(fnTok)
                    val withPostfix = parsePostfixes(call)
                    parseExponentChain(withPostfix)
                }

                else -> {
                    val primary = parseUnsignedExponentPrimary()
                    val withPostfix = parsePostfixes(primary)
                    parseExponentChain(withPostfix)
                }
            }
        } finally {
            depth--
        }
    }

    private fun parseSignedExponentAtom(): SyntaxNode {
        val tok = peek()
        return when (tok.type) {
            TokenType.NUMBER -> {
                advance()
                makeNumber(tok.numberValue!!, tok.position)
            }

            TokenType.PI -> {
                advance()
                makePi(tok.position)
            }

            TokenType.LPAREN -> parseGroup()

            TokenType.IDENT -> when (tok.nameKind) {
                // Q1 non è ancora approvata: `2^-sin(x)` rifiutato in via provvisoria.
                NameKind.FUNCTION -> throw ParseAbort(
                    MathError.SyntaxError(
                        code = SyntaxErrorCode.ParenthesesRequiredInExponent,
                        position = tok.position,
                        detail = tok.text,
                    ),
                )
                NameKind.KEYWORD -> throw ParseAbort(
                    MathError.SyntaxError(SyntaxErrorCode.UnexpectedToken, tok.position, tok.text),
                )
                else -> {
                    advance()
                    makeIdentifier(tok.text, tok.nameKind ?: NameKind.UNKNOWN, tok.position)
                }
            }

            TokenType.PLUS, TokenType.MINUS -> throw ParseAbort(
                MathError.SyntaxError(
                    code = SyntaxErrorCode.ParenthesesRequiredInExponent,
                    position = tok.position,
                    detail = tok.text,
                ),
            )

            TokenType.END -> throw ParseAbort(
                MathError.SyntaxError(SyntaxErrorCode.UnexpectedEndOfInput, tok.position),
            )

            else -> throw ParseAbort(
                MathError.SyntaxError(SyntaxErrorCode.UnexpectedToken, tok.position, tok.text),
            )
        }
    }

    private fun parseUnsignedExponentPrimary(): SyntaxNode {
        val tok = peek()
        return when (tok.type) {
            TokenType.NUMBER -> {
                advance()
                makeNumber(tok.numberValue!!, tok.position)
            }

            TokenType.PI -> {
                advance()
                makePi(tok.position)
            }

            TokenType.LPAREN -> parseGroup()

            TokenType.IDENT -> when (tok.nameKind) {
                NameKind.KEYWORD -> throw ParseAbort(
                    MathError.SyntaxError(SyntaxErrorCode.UnexpectedToken, tok.position, tok.text),
                )
                else -> {
                    advance()
                    makeIdentifier(tok.text, tok.nameKind ?: NameKind.UNKNOWN, tok.position)
                }
            }

            TokenType.END -> throw ParseAbort(
                MathError.SyntaxError(SyntaxErrorCode.UnexpectedEndOfInput, tok.position),
            )

            else -> throw ParseAbort(
                MathError.SyntaxError(SyntaxErrorCode.UnexpectedToken, tok.position, tok.text),
            )
        }
    }

    private fun parsePostfixes(node: SyntaxNode): SyntaxNode {
        var current = node
        while (peek().type == TokenType.BANG) {
            val bangTok = advance()
            current = makeFactorial(current, bangTok.position)
        }
        return current
    }

    private fun parseExponentChain(base: SyntaxNode): SyntaxNode {
        if (peek().type == TokenType.CARET) {
            val caretTok = advance()
            val right = parseExponent()
            return makeBinary(BinaryOp.POW, base, right, caretTok.position)
        }
        return base
    }

    private fun isForbiddenAfterSignedExponent(tok: Token): Boolean = when (tok.type) {
        TokenType.CARET,
        TokenType.NUMBER,
        TokenType.PI,
        TokenType.LPAREN,
        -> true
        TokenType.IDENT -> tok.nameKind != NameKind.KEYWORD
        else -> false
    }

    private fun enterRecursion(position: Int) {
        depth++
        if (depth > budget.maxParserRecursionDepth) {
            throw ParseAbort(MathError.AstHeightExceeded(budget.maxAstHeight, position))
        }
    }

    private fun checkNewNode(prospectiveHeight: Int, position: Int) {
        if (prospectiveHeight > budget.maxAstHeight) {
            throw ParseAbort(MathError.AstHeightExceeded(budget.maxAstHeight, position))
        }
        context.registerAstNode(position)?.let { throw ParseAbort(it) }
    }

    private fun makeNumber(value: ExactNumber, position: Int): SyntaxNode.NumberLiteral {
        checkNewNode(1, position)
        return SyntaxNode.NumberLiteral(value)
    }

    private fun makeIdentifier(name: String, kind: NameKind, position: Int): SyntaxNode.Identifier {
        checkNewNode(1, position)
        return SyntaxNode.Identifier(name, kind)
    }

    private fun makePi(position: Int): SyntaxNode.PiConstant {
        checkNewNode(1, position)
        return SyntaxNode.PiConstant
    }

    private fun makeUnary(op: UnaryOp, operand: SyntaxNode, position: Int): SyntaxNode.Unary {
        checkNewNode(1 + operand.height, position)
        return SyntaxNode.Unary(op, operand)
    }

    private fun makeBinary(
        op: BinaryOp,
        left: SyntaxNode,
        right: SyntaxNode,
        position: Int,
    ): SyntaxNode.Binary {
        val h = 1 + if (left.height >= right.height) left.height else right.height
        checkNewNode(h, position)
        return SyntaxNode.Binary(op, left, right)
    }

    private fun makeFactorial(operand: SyntaxNode, position: Int): SyntaxNode.Factorial {
        checkNewNode(1 + operand.height, position)
        return SyntaxNode.Factorial(operand)
    }

    private fun makeFunctionCall(
        name: String,
        args: List<SyntaxNode>,
        position: Int,
    ): SyntaxNode.FunctionCall {
        var maxH = 0
        for (a in args) {
            if (a.height > maxH) maxH = a.height
        }
        checkNewNode(1 + maxH, position)
        return SyntaxNode.FunctionCall(name, args)
    }

    private fun peek(): Token = tokens[pos]

    private fun peekAt(offset: Int): Token {
        val idx = pos + offset
        return if (idx < tokens.size) tokens[idx] else tokens[tokens.lastIndex]
    }

    private fun advance(): Token {
        context.checkpoint()?.let { throw ParseAbort(it) }
        val tok = tokens[pos]
        if (pos < tokens.lastIndex) pos++
        return tok
    }

    private fun isPlainDigits(text: String): Boolean {
        if (text.isEmpty()) return false
        for (ch in text) {
            if (ch !in '0'..'9') return false
        }
        return true
    }

    private companion object {
        const val BP_ADD = 10
        const val BP_MUL = 20
        const val BP_UNARY = 25
        const val BP_IMPLICIT_MUL = 30
        const val BP_POW = 50
        const val BP_POSTFIX = 60
    }
}
