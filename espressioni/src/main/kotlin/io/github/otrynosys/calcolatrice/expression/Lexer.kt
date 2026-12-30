package io.github.otrynosys.calcolatrice.expression

import io.github.otrynosys.calcolatrice.kernel.BudgetResource
import io.github.otrynosys.calcolatrice.kernel.ExecutionContext
import io.github.otrynosys.calcolatrice.kernel.MathError
import io.github.otrynosys.calcolatrice.kernel.MathResult
import io.github.otrynosys.calcolatrice.kernel.SyntaxErrorCode
import io.github.otrynosys.calcolatrice.number.DecimalLiteralParser

internal class ParseAbort(val error: MathError) : RuntimeException(null, null, false, false)

/**
 * Lexer conforme a v2.5 §5.1.
 *
 * Produce una lista indicizzata (`ArrayList<Token>`) terminata da `TokenType.END`,
 * rispettando i limiti di lunghezza, numero di token, scala/esponente e annullamento.
 */
internal class Lexer(
    private val input: String,
    private val context: ExecutionContext,
) {
    private val len = input.length

    fun tokenize(): ArrayList<Token> {
        val budget = context.budget
        if (len > budget.maxInputChars) {
            throw ParseAbort(
                MathError.BudgetExceeded(
                    resource = BudgetResource.INPUT_CHARS,
                    limit = budget.maxInputChars.toLong(),
                    position = budget.maxInputChars,
                ),
            )
        }

        val tokens = ArrayList<Token>()
        var i = 0

        while (i < len) {
            context.checkpoint()?.let { throw ParseAbort(it) }

            val ch = input[i]
            if (isWhitespace(ch)) {
                i++
                continue
            }

            if (isAsciiDigit(ch) || (ch == '.' && i + 1 < len && isAsciiDigit(input[i + 1]))) {
                val start = i
                i = readNumberEnd(start)
                val raw = input.substring(start, i)
                val value = when (val parsed = DecimalLiteralParser.parse(raw, budget)) {
                    is MathResult.Success -> parsed.value
                    is MathResult.Failure -> throw ParseAbort(parsed.error.withPosition(start))
                }
                addToken(tokens, Token(TokenType.NUMBER, raw, start, numberValue = value))
                continue
            }

            if (ch == 'π') {
                addToken(tokens, Token(TokenType.PI, "π", i))
                i++
                continue
            }

            if (ch == '√') {
                addToken(tokens, Token(TokenType.IDENT, "sqrt", i, nameKind = NameKind.FUNCTION))
                i++
                continue
            }

            if (isIdentStart(ch)) {
                val start = i
                i++
                while (i < len && isIdentPart(input[i])) {
                    i++
                }
                val text = input.substring(start, i)
                val kind = NameRegistry.classify(text)
                addToken(tokens, Token(TokenType.IDENT, text, start, nameKind = kind))
                continue
            }

            val singleType = when (ch) {
                '+' -> TokenType.PLUS
                '-', '−' -> TokenType.MINUS
                '*', '×' -> TokenType.STAR
                '/', '÷' -> TokenType.SLASH
                '^' -> TokenType.CARET
                '!' -> TokenType.BANG
                '(' -> TokenType.LPAREN
                ')' -> TokenType.RPAREN
                ',' -> TokenType.COMMA
                '|' -> throw ParseAbort(
                    MathError.SyntaxError(SyntaxErrorCode.UnsupportedDelimiter, i, "|"),
                )
                else -> throw ParseAbort(
                    MathError.SyntaxError(SyntaxErrorCode.UnexpectedCharacter, i, ch.toString()),
                )
            }
            addToken(tokens, Token(singleType, ch.toString(), i))
            i++
        }

        context.checkpoint()?.let { throw ParseAbort(it) }
        tokens.add(Token(TokenType.END, "", len))
        return tokens
    }

    private fun readNumberEnd(start: Int): Int {
        var i = start
        while (i < len && isAsciiDigit(input[i])) {
            i++
        }
        if (i < len && input[i] == '.' && i + 1 < len && isAsciiDigit(input[i + 1])) {
            i++ // '.'
            while (i < len && isAsciiDigit(input[i])) {
                i++
            }
        }
        if (i < len && (input[i] == 'e' || input[i] == 'E')) {
            val expStart = i
            var j = i + 1
            if (j < len && (input[j] == '+' || input[j] == '-')) {
                j++
            }
            if (j < len && isAsciiDigit(input[j])) {
                while (j < len && isAsciiDigit(input[j])) {
                    j++
                }
                return j
            }
            // Non è un esponente valido: verifica la sequenza massima di caratteri identificatore (D15).
            var k = expStart + 1
            while (k < len && isIdentPart(input[k])) {
                k++
            }
            val identRunLength = k - expStart
            if (identRunLength == 1) {
                throw ParseAbort(
                    MathError.SyntaxError(
                        code = SyntaxErrorCode.MalformedScientificLiteral,
                        position = expStart,
                        detail = input[expStart].toString(),
                    ),
                )
            }
            // Run > 1: il numero termina prima di 'e'/'E' e segue un identificatore (es. 2exp, 2ex).
        }
        return i
    }

    private fun addToken(tokens: ArrayList<Token>, token: Token) {
        context.registerToken(token.position)?.let { throw ParseAbort(it) }
        tokens.add(token)
    }

    private fun isWhitespace(ch: Char): Boolean =
        ch == ' ' || ch == '\t' || ch == '\r' || ch == '\n' || ch == '\u00A0'

    private fun isAsciiDigit(ch: Char): Boolean = ch in '0'..'9'

    private fun isIdentStart(ch: Char): Boolean =
        ch in 'A'..'Z' || ch in 'a'..'z' || ch == '_'

    private fun isIdentPart(ch: Char): Boolean =
        isIdentStart(ch) || isAsciiDigit(ch)
}
