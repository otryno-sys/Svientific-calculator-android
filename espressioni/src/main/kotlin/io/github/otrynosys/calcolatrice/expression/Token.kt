package io.github.otrynosys.calcolatrice.expression

import io.github.otrynosys.calcolatrice.number.ExactRational

/** Classificazione statica di un identificatore (v2.5 §5.1, allegato decisioni B1/B3). */
enum class NameKind {
    FUNCTION,
    CONSTANT,
    KEYWORD,
    SESSION_NAME,
    UNKNOWN,
}

internal enum class TokenType {
    NUMBER,
    IDENT,
    PI,
    PLUS,
    MINUS,
    STAR,
    SLASH,
    CARET,
    BANG,
    LPAREN,
    RPAREN,
    COMMA,
    END,
}

internal class Token(
    val type: TokenType,
    val text: String,
    val position: Int,
    val numberValue: ExactRational? = null,
    val nameKind: NameKind? = null,
)
