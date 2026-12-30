package io.github.otrynosys.calcolatrice.kernel

/**
 * Errori tipizzati del motore (specifica v2.5, Sezioni 7.2 e 9).
 *
 * Contiene solo le categorie necessarie al lexer, al parser e alla lettura dei letterali
 * (Incarico 004). Le categorie della valutazione (dominio, errori numerici, ecc.) verranno
 * aggiunte con il valutatore.
 *
 * Le posizioni sono indici 0-based nel testo di ingresso, quando applicabili.
 */
sealed class MathError {
    abstract val position: Int?

    /** Errore sintattico con codice, posizione ed eventuale dettaglio (es. il carattere rifiutato). */
    data class SyntaxError(
        val code: SyntaxErrorCode,
        override val position: Int,
        val detail: String? = null,
    ) : MathError()

    /** Esponente di un letterale oltre `maxAbsExponent` (v2.5 §9.3). */
    data class ExponentLimitExceeded(
        val limit: Int,
        override val position: Int? = null,
    ) : MathError()

    /** Scala decimale di un letterale oltre `maxDecimalScale` (v2.5 §9.3). */
    data class NumberScaleExceeded(
        val limit: Int,
        override val position: Int? = null,
    ) : MathError()

    /** Limite del calcolo esatto superato (D7, `STRICT_ERROR`). */
    data class ExactLimitExceeded(
        val resource: ExactResource,
        val limit: Int,
        val approximationAvailable: Boolean,
        override val position: Int? = null,
    ) : MathError()

    /** Altezza dell'AST (o profondità di annidamento del parser) oltre il limite (v2.5 §6.1). */
    data class AstHeightExceeded(
        val limit: Int,
        override val position: Int?,
    ) : MathError()

    /** Risorsa del budget esaurita (v2.5 §9.1). */
    data class BudgetExceeded(
        val resource: BudgetResource,
        val limit: Long,
        override val position: Int?,
    ) : MathError()

    /** Tempo di calcolo superato (v2.5 §9.2). */
    data class TimeoutExceeded(val limitMillis: Long) : MathError() {
        override val position: Int? get() = null
    }

    /** Esecuzione annullata: l'interfaccia non la mostra come errore (v2.5 §7.2). */
    data object Cancelled : MathError() {
        override val position: Int? get() = null
    }

    /** Restituisce lo stesso errore con la posizione indicata, se la categoria la prevede. */
    fun withPosition(position: Int): MathError = when (this) {
        is ExponentLimitExceeded -> copy(position = position)
        is NumberScaleExceeded -> copy(position = position)
        is ExactLimitExceeded -> copy(position = position)
        is AstHeightExceeded -> copy(position = position)
        is BudgetExceeded -> copy(position = position)
        else -> this
    }
}

/** Codici degli errori sintattici (nomi della v2.5 §5 più codici generici necessari al parser). */
enum class SyntaxErrorCode {
    UnexpectedCharacter,
    UnsupportedDelimiter,
    MalformedScientificLiteral,
    NumberAfterOperand,
    ParenthesesRequiredInExponent,
    AmbiguousInverseTrigNotation,
    UnsupportedFunctionPowerShorthand,

    // Codici generici non nominati nella v2.5, necessari per input incompleti o malformati.
    UnexpectedToken,
    UnexpectedEndOfInput,
    MissingClosingParenthesis,
    EmptyExpression,
}

/** Risorse del calcolo esatto. */
enum class ExactResource { RATIONAL_BITS }

/** Risorse del budget. */
enum class BudgetResource { INPUT_CHARS, TOKENS, AST_NODES }
