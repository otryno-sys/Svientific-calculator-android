package io.github.otrynosys.calcolatrice.kernel

/**
 * Errori tipizzati del motore (specifica v2.5, Sezioni 7.2 e 9).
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

    /** Identificatore non riconosciuto in fase di valutazione (v2.5 §5.1, §7.2). */
    data class UnknownSymbol(
        val name: String,
        override val position: Int? = null,
    ) : MathError()

    /** Funzionalità non ancora supportata dal valutatore corrente (mai sostituita da approssimazioni). */
    data class UnsupportedOperation(
        val feature: UnsupportedFeature,
        val detail: String? = null,
        override val position: Int? = null,
    ) : MathError()

    /** Divisione per zero, `mod 0`, oppure `0^k` con `k < 0` (v2.5 §7.2, §7.3.2). */
    data class DivisionByZero(
        override val position: Int? = null,
    ) : MathError()

    /** Argomento fuori dominio o arità non valida (v2.5 §7.2, §7.3.2). */
    data class DomainError(
        val kind: DomainErrorKind,
        override val position: Int? = null,
    ) : MathError()

    /** Errore numerico: overflow, underflow, mancata convergenza o limite di precisione (v2.5 §7.2). */
    data class NumericalError(
        val kind: NumericalErrorKind,
        override val position: Int? = null,
    ) : MathError()

    /** Argomento trigonometrico in radianti oltre il limite `|x| <= 1e200` (Incarico 010). */
    data class TrigArgumentRangeExceeded(
        val limit: String,
        val functionName: String? = null,
        val argumentValue: String? = null,
        override val position: Int? = null,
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
        is UnknownSymbol -> copy(position = position)
        is UnsupportedOperation -> copy(position = position)
        is DivisionByZero -> copy(position = position)
        is DomainError -> copy(position = position)
        is NumericalError -> copy(position = position)
        is TrigArgumentRangeExceeded -> copy(position = position)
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

/** Funzionalità non ancora supportate dal valutatore esatto. */
enum class UnsupportedFeature {
    FUNCTION,
    CONSTANT,
    NON_INTEGER_EXPONENT,
    SESSION_NAME,
}

/** Categorie di errore di dominio (v2.5 §7.2, §7.3.2). */
enum class DomainErrorKind {
    NEGATIVE_FACTORIAL,
    NON_INTEGER_FACTORIAL,
    INVALID_ARITY,
    NEGATIVE_EVEN_ROOT,
    NON_POSITIVE_LOGARITHM,
    TRIG_OUT_OF_DOMAIN,
    HYPERBOLIC_OUT_OF_DOMAIN,
    INVALID_COMBINATORICS,
    NEGATIVE_BASE_NON_INTEGER_EXPONENT,
}

/** Categorie di errore numerico (v2.5 §7.2). */
enum class NumericalErrorKind {
    OVERFLOW,
    UNDERFLOW,
    NON_CONVERGENCE,
    PRECISION_LIMIT,
}

/** Risorse del calcolo esatto (v2.5 §7.1). */
enum class ExactResource { INTEGER_BITS, RATIONAL_BITS }

/** Risorse del budget. */
enum class BudgetResource { INPUT_CHARS, TOKENS, AST_NODES }
